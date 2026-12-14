//! Backup and restore. Rides and items are whole snapshots with a revision: a higher `rev` wins, and a
//! tombstone is final, so a merged or deleted ride can't come back from a phone with an older copy.
//!
//! Every change takes the next number from the user's own counter, in the same transaction, so a device
//! that reads `/changes` from its last cursor can't miss a write that committed late.

use axum::Json;
use axum::body::Bytes;
use axum::extract::{Path, Query, State};
use axum::http::{StatusCode, header};
use axum::response::IntoResponse;
use serde::{Deserialize, Serialize};
use sqlx::PgConnection;
use uuid::Uuid;

use crate::auth::Auth;
use crate::{blob, groups, score};
use crate::crypto::Dek;
use crate::error::{ApiError, ApiResult};
use crate::{AppState, MAX_ITEM_BYTES};

/// About 15 years of daily riding at the estimated rate. Raise it once real rides are measured.
const QUOTA_BYTES: i64 = 512 * 1024 * 1024;
const ORIGINS: [&str; 2] = ["bike", "import"];
const ITEM_KINDS: [&str; 3] = ["fill_up", "alert_event", "parking_spot"];

#[derive(Deserialize)]
pub struct RidePut {
    rev: i64,
    origin: String,
    start_ms: i64,
    end_ms: i64,
    duration_s: i64,
    distance_km: f64,
    #[serde(default)]
    meta: serde_json::Value,
}

#[derive(Serialize)]
pub struct PutReply {
    applied: bool,
    rev: i64,
    seq: i64,
}

async fn lock_user(c: &mut PgConnection, user: Uuid) -> ApiResult<(i64, i64)> {
    let row: (i64, i64) = sqlx::query_as("SELECT change_seq, storage_bytes FROM users WHERE id = $1 FOR UPDATE").bind(user).fetch_one(c).await?;
    Ok(row)
}

async fn next_seq(c: &mut PgConnection, user: Uuid) -> ApiResult<i64> {
    let (seq,): (i64,) = sqlx::query_as("UPDATE users SET change_seq = change_seq + 1 WHERE id = $1 RETURNING change_seq").bind(user).fetch_one(c).await?;
    Ok(seq)
}

/// Moves the rider's total by what a row's details now cost compared with before, refusing growth past the quota.
async fn charge(c: &mut PgConnection, user: Uuid, used: i64, before: i64, after: i64, limit: i64) -> ApiResult<()> {
    let grow = after - before;
    if grow > 0 && used + grow > limit {
        return Err(quota());
    }
    sqlx::query("UPDATE users SET storage_bytes = storage_bytes + $2 WHERE id = $1").bind(user).bind(grow).execute(c).await?;
    Ok(())
}

/// Deletes always go through, so a full backup can still be cleared: markers for rows never seen may run past
/// the quota by this much, and past that none is kept.
const MARKER_HEADROOM_BYTES: i64 = 1024 * 1024;
const RIDE_MARKER_BYTES: i64 = 258;
const ITEM_MARKER_BYTES: i64 = 256;

fn quota() -> ApiError {
    ApiError(StatusCode::INSUFFICIENT_STORAGE, "quota")
}

async fn user_dek(s: &AppState, c: &mut PgConnection, user: Uuid) -> ApiResult<Dek> {
    let (wrapped,): (Vec<u8>,) = sqlx::query_as("SELECT dek_wrapped FROM users WHERE id = $1").bind(user).fetch_one(c).await?;
    s.crypto.unwrap_dek(user, &wrapped).ok_or_else(ApiError::internal)
}

pub async fn put_ride(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>, Json(b): Json<RidePut>) -> ApiResult<Json<PutReply>> {
    if b.rev < 1 {
        return Err(ApiError::bad("bad_rev"));
    }
    // Demo rides are invented data and stay on the phone.
    if !ORIGINS.contains(&b.origin.as_str()) {
        return Err(ApiError::bad("bad_origin"));
    }
    if !b.distance_km.is_finite() || b.distance_km < 0.0 || b.duration_s < 0 || b.end_ms < b.start_ms {
        return Err(ApiError::bad("bad_ride"));
    }
    let meta = if b.meta.is_null() { serde_json::json!({}) } else { b.meta };
    if !meta.is_object() || meta.to_string().len() > MAX_ITEM_BYTES {
        return Err(ApiError::bad("bad_meta"));
    }

    let mut tx = s.db.begin().await?;
    let (_, used) = lock_user(&mut tx, auth.user).await?;
    let found: Option<(i64, i64, bool, i64)> =
        sqlx::query_as("SELECT rev, seq, deleted, record_bytes FROM rides WHERE user_id = $1 AND uuid = $2").bind(auth.user).bind(id).fetch_optional(&mut *tx).await?;
    let before = found.map_or(0, |f| f.3);
    if let Some((rev, seq, deleted, _)) = found {
        if deleted {
            return Err(ApiError::conflict("deleted"));
        }
        if rev >= b.rev {
            return Ok(Json(PutReply { applied: false, rev, seq }));
        }
    }
    let seq = next_seq(&mut tx, auth.user).await?;
    let (after,): (i64,) = sqlx::query_as(
        "INSERT INTO rides (user_id, uuid, rev, seq, origin, start_ms, end_ms, duration_s, distance_km, meta, record_bytes)
         VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, 256 + octet_length($10::jsonb::text))
         ON CONFLICT (user_id, uuid) DO UPDATE SET rev = $3, seq = $4, origin = $5, start_ms = $6, end_ms = $7, duration_s = $8, distance_km = $9, meta = $10,
             record_bytes = EXCLUDED.record_bytes
         RETURNING record_bytes",
    )
    .bind(auth.user)
    .bind(id)
    .bind(b.rev)
    .bind(seq)
    .bind(&b.origin)
    .bind(b.start_ms)
    .bind(b.end_ms)
    .bind(b.duration_s)
    .bind(b.distance_km)
    .bind(&meta)
    .fetch_one(&mut *tx)
    .await?;
    charge(&mut tx, auth.user, used, before, after, QUOTA_BYTES).await?;
    if let Some(session) = meta.get("session").and_then(serde_json::Value::as_str).and_then(|t| Uuid::parse_str(t).ok()) {
        groups::link_ride(&mut tx, auth.user, id, session, b.start_ms, b.end_ms).await?;
    }
    tx.commit().await?;
    Ok(Json(PutReply { applied: true, rev: b.rev, seq }))
}

#[derive(Deserialize)]
pub struct RevQuery {
    rev: i64,
}

pub(crate) fn samples_aad(user: Uuid, ride: Uuid) -> Vec<u8> {
    [user.as_bytes().as_slice(), ride.as_bytes().as_slice()].concat()
}

/// Riders with a sample upload in flight.
#[derive(Default)]
pub struct Uploads(std::sync::Mutex<std::collections::HashSet<Uuid>>);

/// Held for the length of one rider's upload; letting go frees their turn.
pub struct Upload<'a>(&'a Uploads, Uuid);

impl Uploads {
    pub fn claim(&self, user: Uuid) -> Option<Upload<'_>> {
        let fresh = self.0.lock().unwrap_or_else(std::sync::PoisonError::into_inner).insert(user);
        fresh.then(|| Upload(self, user))
    }
}

impl Drop for Upload<'_> {
    fn drop(&mut self) {
        self.0.0.lock().unwrap_or_else(std::sync::PoisonError::into_inner).remove(&self.1);
    }
}

pub async fn put_samples(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>, Query(q): Query<RevQuery>, body: Bytes) -> ApiResult<Json<PutReply>> {
    // One upload per rider at a time, and the shared decoding slot only for the CPU work, never the transaction.
    let _mine = s.uploads.claim(auth.user).ok_or_else(ApiError::busy)?;
    let model: Option<(Option<String>,)> =
        sqlx::query_as("SELECT meta->>'model' FROM rides WHERE user_id = $1 AND uuid = $2").bind(auth.user).bind(id).fetch_optional(&s.db).await?;
    let model = model.ok_or_else(ApiError::not_found)?.0.unwrap_or_default();
    let (samples, scored) = {
        let _slot = s.decode_slot().await?;
        let samples = blob::decode(&body).ok_or_else(|| ApiError::bad("bad_blob"))?;
        let scored = score::scored(&samples, &model);
        (samples, scored)
    };
    drop(samples);
    let mut tx = s.db.begin().await?;
    let (_, used) = lock_user(&mut tx, auth.user).await?;
    let found: Option<(i64, i64, bool, Option<i64>, i64)> =
        sqlx::query_as("SELECT rev, seq, deleted, samples_rev, samples_bytes FROM rides WHERE user_id = $1 AND uuid = $2").bind(auth.user).bind(id).fetch_optional(&mut *tx).await?;
    let (rev, seq, deleted, samples_rev, old_bytes) = found.ok_or_else(ApiError::not_found)?;
    if deleted {
        return Err(ApiError::conflict("deleted"));
    }
    if q.rev > rev {
        return Err(ApiError::conflict("metadata_first"));
    }
    if samples_rev.is_some_and(|r| r >= q.rev) {
        return Ok(Json(PutReply { applied: false, rev: samples_rev.unwrap_or(rev), seq }));
    }
    let new_bytes = body.len() as i64;
    if used - old_bytes + new_bytes > QUOTA_BYTES {
        return Err(quota());
    }
    let dek = user_dek(&s, &mut tx, auth.user).await?;
    let sealed = dek.seal(&samples_aad(auth.user, id), &body);
    let seq = next_seq(&mut tx, auth.user).await?;
    sqlx::query("UPDATE rides SET samples_rev = $3, samples_enc = $4, samples_bytes = $5, seq = $6 WHERE user_id = $1 AND uuid = $2")
        .bind(auth.user)
        .bind(id)
        .bind(q.rev)
        .bind(sealed)
        .bind(new_bytes)
        .bind(seq)
        .execute(&mut *tx)
        .await?;
    sqlx::query("UPDATE users SET storage_bytes = storage_bytes + $2 WHERE id = $1").bind(auth.user).bind(new_bytes - old_bytes).execute(&mut *tx).await?;
    score::store(&mut tx, auth.user, id, &scored).await?;
    tx.commit().await?;
    Ok(Json(PutReply { applied: true, rev: q.rev, seq }))
}

pub async fn get_samples(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<impl IntoResponse> {
    let row: Option<(Option<Vec<u8>>, Vec<u8>)> = sqlx::query_as(
        "SELECT r.samples_enc, u.dek_wrapped FROM rides r JOIN users u ON u.id = r.user_id WHERE r.user_id = $1 AND r.uuid = $2 AND NOT r.deleted",
    )
    .bind(auth.user)
    .bind(id)
    .fetch_optional(&s.db)
    .await?;
    let (sealed, wrapped) = row.ok_or_else(ApiError::not_found)?;
    let sealed = sealed.ok_or_else(ApiError::not_found)?;
    let dek = s.crypto.unwrap_dek(auth.user, &wrapped).ok_or_else(ApiError::internal)?;
    let plain = dek.open(&samples_aad(auth.user, id), &sealed).ok_or_else(ApiError::internal)?;
    Ok(([(header::CONTENT_TYPE, "application/octet-stream")], plain))
}

pub async fn delete_ride(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<StatusCode> {
    let mut tx = s.db.begin().await?;
    let (_, used) = lock_user(&mut tx, auth.user).await?;
    let found: Option<(bool, i64, i64)> =
        sqlx::query_as("SELECT deleted, samples_bytes, record_bytes FROM rides WHERE user_id = $1 AND uuid = $2").bind(auth.user).bind(id).fetch_optional(&mut *tx).await?;
    if matches!(found, Some((true, _, _))) || found.is_none() && used + RIDE_MARKER_BYTES > QUOTA_BYTES + MARKER_HEADROOM_BYTES {
        return Ok(StatusCode::NO_CONTENT);
    }
    let seq = next_seq(&mut tx, auth.user).await?;
    // Unknown rides get a tombstone too: a phone may delete a ride before its first upload landed.
    let (after,): (i64,) = sqlx::query_as(
        "INSERT INTO rides (user_id, uuid, rev, seq, deleted, record_bytes) VALUES ($1, $2, 0, $3, true, $4)
         ON CONFLICT (user_id, uuid) DO UPDATE SET seq = $3, deleted = true, meta = '{}', samples_enc = NULL, samples_rev = NULL, samples_bytes = 0,
             record_bytes = EXCLUDED.record_bytes
         RETURNING record_bytes",
    )
    .bind(auth.user)
    .bind(id)
    .bind(seq)
    .bind(RIDE_MARKER_BYTES)
    .fetch_one(&mut *tx)
    .await?;
    sqlx::query("DELETE FROM ride_scores WHERE user_id = $1 AND uuid = $2").bind(auth.user).bind(id).execute(&mut *tx).await?;
    // The samples go, and the row shrinks to a marker; a marker for a ride never seen costs a little.
    let (samples, before) = found.map_or((0, 0), |f| (f.1, f.2));
    charge(&mut tx, auth.user, used - samples, before + samples, after, QUOTA_BYTES + MARKER_HEADROOM_BYTES).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize)]
pub struct ItemPut {
    rev: i64,
    body: serde_json::Value,
}

fn item_aad(user: Uuid, kind: &str, id: Uuid) -> Vec<u8> {
    [user.as_bytes().as_slice(), kind.as_bytes(), id.as_bytes().as_slice()].concat()
}

pub async fn put_item(State(s): State<AppState>, auth: Auth, Path((kind, id)): Path<(String, Uuid)>, Json(b): Json<ItemPut>) -> ApiResult<Json<PutReply>> {
    if !ITEM_KINDS.contains(&kind.as_str()) {
        return Err(ApiError::not_found());
    }
    if b.rev < 1 {
        return Err(ApiError::bad("bad_rev"));
    }
    let plain = serde_json::to_vec(&b.body).map_err(|_| ApiError::bad("bad_body"))?;
    if !b.body.is_object() || plain.len() > MAX_ITEM_BYTES {
        return Err(ApiError::bad("bad_body"));
    }
    let mut tx = s.db.begin().await?;
    let (_, used) = lock_user(&mut tx, auth.user).await?;
    let found: Option<(i64, i64, bool, i64)> = sqlx::query_as("SELECT rev, seq, deleted, record_bytes FROM items WHERE user_id = $1 AND kind = $2 AND uuid = $3")
        .bind(auth.user)
        .bind(&kind)
        .bind(id)
        .fetch_optional(&mut *tx)
        .await?;
    let before = found.map_or(0, |f| f.3);
    if let Some((rev, seq, deleted, _)) = found {
        if deleted {
            return Err(ApiError::conflict("deleted"));
        }
        if rev >= b.rev {
            return Ok(Json(PutReply { applied: false, rev, seq }));
        }
    }
    let dek = user_dek(&s, &mut tx, auth.user).await?;
    let sealed = dek.seal(&item_aad(auth.user, &kind, id), &plain);
    let seq = next_seq(&mut tx, auth.user).await?;
    let (after,): (i64,) = sqlx::query_as(
        "INSERT INTO items (user_id, kind, uuid, rev, seq, body_enc, record_bytes) VALUES ($1, $2, $3, $4, $5, $6, 256 + octet_length($6))
         ON CONFLICT (user_id, kind, uuid) DO UPDATE SET rev = $4, seq = $5, body_enc = $6, record_bytes = EXCLUDED.record_bytes
         RETURNING record_bytes",
    )
    .bind(auth.user)
    .bind(&kind)
    .bind(id)
    .bind(b.rev)
    .bind(seq)
    .bind(sealed)
    .fetch_one(&mut *tx)
    .await?;
    charge(&mut tx, auth.user, used, before, after, QUOTA_BYTES).await?;
    tx.commit().await?;
    Ok(Json(PutReply { applied: true, rev: b.rev, seq }))
}

pub async fn delete_item(State(s): State<AppState>, auth: Auth, Path((kind, id)): Path<(String, Uuid)>) -> ApiResult<StatusCode> {
    if !ITEM_KINDS.contains(&kind.as_str()) {
        return Err(ApiError::not_found());
    }
    let mut tx = s.db.begin().await?;
    let (_, used) = lock_user(&mut tx, auth.user).await?;
    let before: Option<(i64,)> =
        sqlx::query_as("SELECT record_bytes FROM items WHERE user_id = $1 AND kind = $2 AND uuid = $3").bind(auth.user).bind(&kind).bind(id).fetch_optional(&mut *tx).await?;
    if before.is_none() && used + ITEM_MARKER_BYTES > QUOTA_BYTES + MARKER_HEADROOM_BYTES {
        return Ok(StatusCode::NO_CONTENT);
    }
    let seq = next_seq(&mut tx, auth.user).await?;
    let (after,): (i64,) = sqlx::query_as(
        "INSERT INTO items (user_id, kind, uuid, rev, seq, deleted, record_bytes) VALUES ($1, $2, $3, 0, $4, true, $5)
         ON CONFLICT (user_id, kind, uuid) DO UPDATE SET seq = $4, deleted = true, body_enc = NULL, record_bytes = EXCLUDED.record_bytes
         RETURNING record_bytes",
    )
    .bind(auth.user)
    .bind(&kind)
    .bind(id)
    .bind(seq)
    .bind(ITEM_MARKER_BYTES)
    .fetch_one(&mut *tx)
    .await?;
    charge(&mut tx, auth.user, used, before.map_or(0, |b| b.0), after, QUOTA_BYTES + MARKER_HEADROOM_BYTES).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize)]
pub struct ChangesQuery {
    #[serde(default)]
    since: i64,
    limit: Option<i64>,
}

#[derive(Serialize)]
pub struct RideChange {
    uuid: Uuid,
    rev: i64,
    seq: i64,
    deleted: bool,
    origin: String,
    start_ms: i64,
    end_ms: i64,
    duration_s: i64,
    distance_km: f64,
    meta: serde_json::Value,
    samples_rev: Option<i64>,
    samples_bytes: i64,
}

#[derive(Serialize)]
pub struct ItemChange {
    kind: String,
    uuid: Uuid,
    rev: i64,
    seq: i64,
    deleted: bool,
    body: Option<serde_json::Value>,
}

#[derive(Serialize)]
pub struct Changes {
    rides: Vec<RideChange>,
    items: Vec<ItemChange>,
    cursor: i64,
    more: bool,
}

type RideRow = (Uuid, i64, i64, bool, String, i64, i64, i64, f64, serde_json::Value, Option<i64>, i64);
type ItemRow = (String, Uuid, i64, i64, bool, Option<Vec<u8>>);

pub async fn changes(State(s): State<AppState>, auth: Auth, Query(q): Query<ChangesQuery>) -> ApiResult<Json<Changes>> {
    let limit = q.limit.unwrap_or(200).clamp(1, 500);
    let mut c = s.db.acquire().await?;
    let rides: Vec<RideRow> = sqlx::query_as(
        "SELECT uuid, rev, seq, deleted, origin, start_ms, end_ms, duration_s, distance_km, meta, samples_rev, samples_bytes
         FROM rides WHERE user_id = $1 AND seq > $2 ORDER BY seq LIMIT $3",
    )
    .bind(auth.user)
    .bind(q.since)
    .bind(limit + 1)
    .fetch_all(&mut *c)
    .await?;
    let items: Vec<ItemRow> = sqlx::query_as("SELECT kind, uuid, rev, seq, deleted, body_enc FROM items WHERE user_id = $1 AND seq > $2 ORDER BY seq LIMIT $3")
        .bind(auth.user)
        .bind(q.since)
        .bind(limit + 1)
        .fetch_all(&mut *c)
        .await?;

    // Both lists are in order; keep the lowest `limit` numbers across the two, so the cursor skips nothing.
    let mut seqs: Vec<i64> = rides.iter().map(|r| r.2).chain(items.iter().map(|i| i.3)).collect();
    seqs.sort_unstable();
    let more = seqs.len() as i64 > limit;
    let cursor = seqs.get(limit as usize - 1).or(seqs.last()).copied().unwrap_or(q.since);

    let dek = user_dek(&s, &mut c, auth.user).await?;
    let rides = rides
        .into_iter()
        .filter(|r| r.2 <= cursor)
        .map(|r| RideChange { uuid: r.0, rev: r.1, seq: r.2, deleted: r.3, origin: r.4, start_ms: r.5, end_ms: r.6, duration_s: r.7, distance_km: r.8, meta: r.9, samples_rev: r.10, samples_bytes: r.11 })
        .collect();
    let items = items
        .into_iter()
        .filter(|i| i.3 <= cursor)
        .map(|i| {
            let body = i.5.as_deref().map(|sealed| {
                let plain = dek.open(&item_aad(auth.user, &i.0, i.1), sealed).ok_or_else(ApiError::internal)?;
                serde_json::from_slice(&plain).map_err(|_| ApiError::internal())
            });
            Ok(ItemChange { kind: i.0, uuid: i.1, rev: i.2, seq: i.3, deleted: i.4, body: body.transpose()? })
        })
        .collect::<ApiResult<_>>()?;
    Ok(Json(Changes { rides, items, cursor, more }))
}
