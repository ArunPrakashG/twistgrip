//! Groups: joined by share link or short code only, no chat. What a group holds is only what its members rode together. Every read goes
//! through [`role_in`], so there's one place that decides who can see a group.

use std::collections::{BTreeMap, HashMap, HashSet};
use std::sync::Mutex;
use std::time::{Duration, Instant};

use axum::Json;
use axum::body::Bytes;
use axum::extract::{Path, State};
use axum::http::{StatusCode, header};
use axum::response::{IntoResponse, Response};
use serde::Deserialize;
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::Auth;
use crate::crypto::{self, new_token, sha256};
use crate::error::{ApiError, ApiResult};
use crate::{AppState, blob, score, sync};

const MAX_MEMBERS: i64 = 200;
const MAX_GROUPS_PER_USER: i64 = 50;
const REPORTS_PER_DAY: i64 = 20;
const LINK_DAYS: i32 = 30;
/// A code is read out on the spot, so it lives a day, not a month.
const CODE_HOURS: i32 = 24;
const WRONG_CODES_PER_HOUR: u32 = 20;
pub const MAX_AVATAR_BYTES: usize = 256 * 1024;
/// The ends of a shared route, hidden from others in case the ride starts or ends at home.
const ROUTE_TRIM_M: f64 = 1_000.0;
const ROUTE_SPACING_M: f64 = 50.0;
const ROUTE_MAX_POINTS: usize = 2_000;

#[derive(Clone, Copy, PartialEq)]
pub enum Role {
    Owner,
    Admin,
    Member,
}

impl Role {
    fn parse(s: &str) -> Self {
        match s {
            "owner" => Self::Owner,
            "admin" => Self::Admin,
            _ => Self::Member,
        }
    }
    pub fn manages(self) -> bool {
        self != Self::Member
    }
}

/// The caller's role in a group. Not a member, or a group that's been taken down, is 404: a group's existence
/// is private too.
pub async fn role_in(db: &PgPool, group: Uuid, user: Uuid) -> ApiResult<Role> {
    let row: Option<(String,)> = sqlx::query_as(
        "SELECT m.role FROM group_members m JOIN groups g ON g.id = m.group_id
         WHERE m.group_id = $1 AND m.user_id = $2 AND g.removed_at IS NULL",
    )
    .bind(group)
    .bind(user)
    .fetch_optional(db)
    .await?;
    row.map(|(r,)| Role::parse(&r)).ok_or_else(ApiError::not_found)
}

async fn manager_of(db: &PgPool, group: Uuid, user: Uuid) -> ApiResult<Role> {
    let role = role_in(db, group, user).await?;
    if role.manages() { Ok(role) } else { Err(ApiError::forbidden()) }
}

/// The riders this user has blocked, left out of everything they read.
/// Everyone this rider blocked or was blocked by: a block hides each from the other.
pub async fn hidden_from(db: &PgPool, user: Uuid) -> ApiResult<HashSet<Uuid>> {
    let rows: Vec<(Uuid,)> = sqlx::query_as("SELECT blocked FROM blocks WHERE blocker = $1 UNION SELECT blocker FROM blocks WHERE blocked = $1").bind(user).fetch_all(db).await?;
    Ok(rows.into_iter().map(|r| r.0).collect())
}

fn clean_title(raw: &str) -> Option<String> {
    let t = raw.trim();
    ((1..=60).contains(&t.chars().count()) && !t.chars().any(char::is_control)).then(|| t.to_owned())
}

fn clean_description(raw: &str) -> Option<String> {
    let t = raw.trim();
    (t.chars().count() <= 500 && !t.chars().any(|c| c.is_control() && c != '\n')).then(|| t.to_owned())
}

#[derive(Deserialize)]
pub struct NewGroup {
    title: String,
    #[serde(default)]
    description: String,
}

pub async fn create(State(s): State<AppState>, auth: Auth, Json(b): Json<NewGroup>) -> ApiResult<Json<Value>> {
    let title = clean_title(&b.title).ok_or(ApiError::bad("bad_title"))?;
    let description = clean_description(&b.description).ok_or(ApiError::bad("bad_description"))?;
    let (count,): (i64,) = sqlx::query_as("SELECT count(*) FROM group_members WHERE user_id = $1").bind(auth.user).fetch_one(&s.db).await?;
    if count >= MAX_GROUPS_PER_USER {
        return Err(ApiError::conflict("too_many_groups"));
    }
    let id = Uuid::new_v4();
    let mut tx = s.db.begin().await?;
    sqlx::query("INSERT INTO groups (id, title, description, created_by) VALUES ($1, $2, $3, $4)")
        .bind(id)
        .bind(&title)
        .bind(&description)
        .bind(auth.user)
        .execute(&mut *tx)
        .await?;
    sqlx::query("INSERT INTO group_members (group_id, user_id, role) VALUES ($1, $2, 'owner')")
        .bind(id)
        .bind(auth.user)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(Json(detail(&s, id, auth.user).await?))
}

pub async fn list(State(s): State<AppState>, auth: Auth) -> ApiResult<Json<Value>> {
    let rows: Vec<(Uuid, String, String, bool, String, i64, Option<Uuid>)> = sqlx::query_as(
        "SELECT g.id, g.title, g.description, g.avatar IS NOT NULL, m.role,
                (SELECT count(*) FROM group_members c WHERE c.group_id = g.id),
                (SELECT x.id FROM group_sessions x WHERE x.group_id = g.id AND x.ended_at IS NULL)
         FROM group_members m JOIN groups g ON g.id = m.group_id
         WHERE m.user_id = $1 AND g.removed_at IS NULL ORDER BY g.title",
    )
    .bind(auth.user)
    .fetch_all(&s.db)
    .await?;
    let groups: Vec<Value> = rows
        .into_iter()
        .map(|(id, title, description, avatar, role, members, live)| {
            json!({"id": id, "title": title, "description": description, "has_avatar": avatar, "role": role, "member_count": members, "live_session": live})
        })
        .collect();
    Ok(Json(json!({"groups": groups})))
}

async fn detail(s: &AppState, id: Uuid, viewer: Uuid) -> ApiResult<Value> {
    let role = role_in(&s.db, id, viewer).await?;
    let (title, description, avatar): (String, String, bool) =
        sqlx::query_as("SELECT title, description, avatar IS NOT NULL FROM groups WHERE id = $1").bind(id).fetch_one(&s.db).await?;
    let blocked = hidden_from(&s.db, viewer).await?;
    let members: Vec<(Uuid, String, String)> = sqlx::query_as(
        "SELECT u.id, u.display_name, m.role FROM group_members m JOIN users u ON u.id = m.user_id
         WHERE m.group_id = $1 ORDER BY m.joined_at",
    )
    .bind(id)
    .fetch_all(&s.db)
    .await?;
    let count = members.len();
    let members: Vec<Value> = members
        .into_iter()
        .filter(|m| !blocked.contains(&m.0))
        .map(|(u, name, role)| json!({"id": u, "name": name, "role": role}))
        .collect();
    let live: Option<(Uuid,)> = sqlx::query_as("SELECT id FROM group_sessions WHERE group_id = $1 AND ended_at IS NULL").bind(id).fetch_optional(&s.db).await?;
    Ok(json!({
        "id": id, "title": title, "description": description, "has_avatar": avatar,
        "role": match role { Role::Owner => "owner", Role::Admin => "admin", Role::Member => "member" },
        "member_count": count, "members": members, "live_session": live.map(|l| l.0),
    }))
}

pub async fn get(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    Ok(Json(detail(&s, id, auth.user).await?))
}

#[derive(Deserialize)]
pub struct GroupPatch {
    title: Option<String>,
    description: Option<String>,
}

pub async fn patch(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>, Json(b): Json<GroupPatch>) -> ApiResult<Json<Value>> {
    manager_of(&s.db, id, auth.user).await?;
    if let Some(t) = b.title {
        let t = clean_title(&t).ok_or(ApiError::bad("bad_title"))?;
        sqlx::query("UPDATE groups SET title = $2 WHERE id = $1").bind(id).bind(t).execute(&s.db).await?;
    }
    if let Some(d) = b.description {
        let d = clean_description(&d).ok_or(ApiError::bad("bad_description"))?;
        sqlx::query("UPDATE groups SET description = $2 WHERE id = $1").bind(id).bind(d).execute(&s.db).await?;
    }
    Ok(Json(detail(&s, id, auth.user).await?))
}

pub async fn delete(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<StatusCode> {
    if role_in(&s.db, id, auth.user).await? != Role::Owner {
        return Err(ApiError::forbidden());
    }
    let live: Option<(Uuid,)> = sqlx::query_as("SELECT id FROM group_sessions WHERE group_id = $1 AND ended_at IS NULL").bind(id).fetch_optional(&s.db).await?;
    sqlx::query("DELETE FROM groups WHERE id = $1").bind(id).execute(&s.db).await?;
    if let Some((session,)) = live {
        s.live.end(session);
    }
    Ok(StatusCode::NO_CONTENT)
}

fn image_type(b: &[u8]) -> Option<&'static str> {
    if b.starts_with(&[0x89, b'P', b'N', b'G', 0x0d, 0x0a, 0x1a, 0x0a]) {
        Some("image/png")
    } else if b.starts_with(&[0xff, 0xd8, 0xff]) {
        Some("image/jpeg")
    } else if b.len() > 12 && &b[..4] == b"RIFF" && &b[8..12] == b"WEBP" {
        Some("image/webp")
    } else {
        None
    }
}

pub async fn put_avatar(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>, body: Bytes) -> ApiResult<StatusCode> {
    manager_of(&s.db, id, auth.user).await?;
    let kind = image_type(&body).ok_or(ApiError::bad("bad_image"))?;
    sqlx::query("UPDATE groups SET avatar = $2, avatar_type = $3 WHERE id = $1").bind(id).bind(&body[..]).bind(kind).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

pub async fn get_avatar(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Response> {
    role_in(&s.db, id, auth.user).await?;
    let (bytes, kind): (Option<Vec<u8>>, Option<String>) =
        sqlx::query_as("SELECT avatar, avatar_type FROM groups WHERE id = $1").bind(id).fetch_one(&s.db).await?;
    match (bytes, kind) {
        (Some(b), Some(k)) => Ok(([(header::CONTENT_TYPE, k), (header::X_CONTENT_TYPE_OPTIONS, "nosniff".into())], b).into_response()),
        _ => Err(ApiError::not_found()),
    }
}

/// Takes a rider out of a group and its history, and passes the group on if they owned it. The last one out
/// takes the group with them.
async fn remove_member(s: &AppState, group: Uuid, user: Uuid) -> ApiResult<()> {
    let mut tx = s.db.begin().await?;
    sqlx::query("UPDATE group_rides SET removed_at = now() WHERE group_id = $1 AND user_id = $2 AND removed_at IS NULL").bind(group).bind(user).execute(&mut *tx).await?;
    sqlx::query("UPDATE session_riders r SET left_at = now() FROM group_sessions g WHERE g.id = r.session_id AND g.group_id = $1 AND g.ended_at IS NULL AND r.user_id = $2 AND r.left_at IS NULL").bind(group).bind(user).execute(&mut *tx).await?;
    // So a ride still waiting to sync can't link back in.
    sqlx::query("DELETE FROM session_riders r USING group_sessions g WHERE g.id = r.session_id AND g.group_id = $1 AND g.ended_at IS NOT NULL AND r.user_id = $2").bind(group).bind(user).execute(&mut *tx).await?;
    let gone: Option<(String,)> = sqlx::query_as("DELETE FROM group_members WHERE group_id = $1 AND user_id = $2 RETURNING role").bind(group).bind(user).fetch_optional(&mut *tx).await?;
    if gone.is_some_and(|(r,)| r == "owner") {
        hand_over(&mut tx, group).await?;
    }
    tx.commit().await?;
    let live: Option<(Uuid,)> = sqlx::query_as("SELECT id FROM group_sessions WHERE group_id = $1 AND ended_at IS NULL").bind(group).fetch_optional(&s.db).await?;
    if let Some((session,)) = live {
        s.live.refresh(&s.db, session).await?;
    }
    Ok(())
}

/// The longest-serving admin, otherwise the longest-serving member, becomes owner. No one left: the group goes.
async fn hand_over(c: &mut sqlx::PgConnection, group: Uuid) -> Result<(), sqlx::Error> {
    let next: Option<(Uuid,)> = sqlx::query_as("SELECT user_id FROM group_members WHERE group_id = $1 ORDER BY role = 'admin' DESC, joined_at LIMIT 1").bind(group).fetch_optional(&mut *c).await?;
    match next {
        Some((user,)) => sqlx::query("UPDATE group_members SET role = 'owner' WHERE group_id = $1 AND user_id = $2").bind(group).bind(user).execute(c).await?,
        None => sqlx::query("DELETE FROM groups WHERE id = $1").bind(group).execute(c).await?,
    };
    Ok(())
}

/// Run before an account goes: membership rows cascade away, and nobody would be left owning its groups.
pub async fn hand_over_all(db: &PgPool, user: Uuid) -> Result<(), sqlx::Error> {
    let mut tx = db.begin().await?;
    let owned: Vec<(Uuid,)> = sqlx::query_as("DELETE FROM group_members WHERE user_id = $1 AND role = 'owner' RETURNING group_id").bind(user).fetch_all(&mut *tx).await?;
    for (group,) in owned {
        hand_over(&mut tx, group).await?;
    }
    tx.commit().await
}

pub async fn leave(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<StatusCode> {
    role_in(&s.db, id, auth.user).await?;
    remove_member(&s, id, auth.user).await?;
    Ok(StatusCode::NO_CONTENT)
}

pub async fn kick(State(s): State<AppState>, auth: Auth, Path((id, member)): Path<(Uuid, Uuid)>) -> ApiResult<StatusCode> {
    let mine = manager_of(&s.db, id, auth.user).await?;
    let theirs = role_in(&s.db, id, member).await?;
    // Admins can't remove each other or the owner.
    if theirs == Role::Owner || (mine != Role::Owner && theirs.manages()) {
        return Err(ApiError::forbidden());
    }
    remove_member(&s, id, member).await?;
    // Any link they still hold would let them straight back in. Sharing again makes a fresh one.
    sqlx::query("UPDATE group_links SET revoked = true WHERE group_id = $1").bind(id).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Deserialize)]
pub struct RoleSet {
    role: String,
}

pub async fn set_role(State(s): State<AppState>, auth: Auth, Path((id, member)): Path<(Uuid, Uuid)>, Json(b): Json<RoleSet>) -> ApiResult<StatusCode> {
    if role_in(&s.db, id, auth.user).await? != Role::Owner {
        return Err(ApiError::forbidden());
    }
    if !matches!(b.role.as_str(), "admin" | "member") {
        return Err(ApiError::bad("bad_role"));
    }
    if role_in(&s.db, id, member).await? == Role::Owner {
        return Err(ApiError::forbidden());
    }
    sqlx::query("UPDATE group_members SET role = $3 WHERE group_id = $1 AND user_id = $2").bind(id).bind(member).bind(b.role).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

async fn add_member(s: &AppState, group: Uuid, user: Uuid) -> ApiResult<()> {
    if role_in(&s.db, group, user).await.is_ok() {
        return Ok(());
    }
    // Someone a manager has blocked finds the link dead, as if it had been revoked.
    let (blocked,): (bool,) = sqlx::query_as(
        "SELECT EXISTS (SELECT 1 FROM blocks k JOIN group_members m ON m.user_id = k.blocker
         WHERE m.group_id = $1 AND m.role IN ('owner', 'admin') AND k.blocked = $2)",
    )
    .bind(group)
    .bind(user)
    .fetch_one(&s.db)
    .await?;
    if blocked {
        return Err(ApiError::not_found());
    }
    let (count,): (i64,) = sqlx::query_as("SELECT count(*) FROM group_members WHERE group_id = $1").bind(group).fetch_one(&s.db).await?;
    if count >= MAX_MEMBERS {
        return Err(ApiError::conflict("group_full"));
    }
    let (mine,): (i64,) = sqlx::query_as("SELECT count(*) FROM group_members WHERE user_id = $1").bind(user).fetch_one(&s.db).await?;
    if mine >= MAX_GROUPS_PER_USER {
        return Err(ApiError::conflict("too_many_groups"));
    }
    sqlx::query("INSERT INTO group_members (group_id, user_id, role) VALUES ($1, $2, 'member') ON CONFLICT DO NOTHING").bind(group).bind(user).execute(&s.db).await?;
    Ok(())
}

/// A share link: one of the two ways into a group.
pub async fn new_link(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    manager_of(&s.db, id, auth.user).await?;
    let token = new_token();
    sqlx::query("INSERT INTO group_links (token_hash, group_id, created_by, expires_at) VALUES ($1, $2, $3, now() + make_interval(days => $4))")
        .bind(sha256(token.as_bytes()))
        .bind(id)
        .bind(auth.user)
        .bind(LINK_DAYS)
        .execute(&s.db)
        .await?;
    Ok(Json(json!({"token": token, "url": format!("https://twistgrip.arunprakashg.com/join/#{token}"), "days": LINK_DAYS})))
}

/// A short code to read out, such as K7M-42Q. It's kept with the links, so whatever turns those off turns it off too.
pub async fn new_code(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    manager_of(&s.db, id, auth.user).await?;
    // Another group can already hold the same code, very rarely.
    for _ in 0..5 {
        let code = crypto::new_code();
        let made = sqlx::query(
            "INSERT INTO group_links (token_hash, group_id, created_by, expires_at) VALUES ($1, $2, $3, now() + make_interval(hours => $4))
             ON CONFLICT DO NOTHING",
        )
        .bind(s.crypto.code_hash(&code))
        .bind(id)
        .bind(auth.user)
        .bind(CODE_HOURS)
        .execute(&s.db)
        .await?;
        if made.rows_affected() == 1 {
            return Ok(Json(json!({"code": format!("{}-{}", &code[..3], &code[3..]), "hours": CODE_HOURS})));
        }
    }
    Err(ApiError::busy())
}

/// Wrong codes each rider has tried this hour. In memory: a restart forgives them, which does no harm.
#[derive(Default)]
pub struct CodeTries(Mutex<(Option<Instant>, HashMap<Uuid, u32>)>);

impl CodeTries {
    /// Counts a try before it's looked up, so many sent at once can't slip past the limit.
    fn take(&self, user: Uuid) -> ApiResult<()> {
        let mut g = self.0.lock().unwrap_or_else(|e| e.into_inner());
        if g.0.is_none_or(|at| at.elapsed() >= Duration::from_secs(3600)) {
            *g = (Some(Instant::now()), HashMap::new());
        }
        let n = g.1.entry(user).or_default();
        if *n >= WRONG_CODES_PER_HOUR {
            return Err(ApiError::too_many_tries());
        }
        *n += 1;
        Ok(())
    }

    /// The code was right, so it doesn't count.
    fn give_back(&self, user: Uuid) {
        let mut g = self.0.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(n) = g.1.get_mut(&user) {
            *n = n.saturating_sub(1);
        }
    }
}

pub async fn revoke_links(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<StatusCode> {
    manager_of(&s.db, id, auth.user).await?;
    sqlx::query("UPDATE group_links SET revoked = true WHERE group_id = $1").bind(id).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

/// The group a link's token or a typed code leads to.
async fn link_group(s: &AppState, user: Uuid, token: &str) -> ApiResult<(Uuid, String, String, i64)> {
    let Some(code) = crypto::typed_code(token) else { return group_by_hash(s, sha256(token.as_bytes())).await };
    s.code_tries.take(user)?;
    let found = group_by_hash(s, s.crypto.code_hash(&code)).await?;
    s.code_tries.give_back(user);
    Ok(found)
}

async fn group_by_hash(s: &AppState, hash: Vec<u8>) -> ApiResult<(Uuid, String, String, i64)> {
    let row: Option<(Uuid, String, String, i64)> = sqlx::query_as(
        "SELECT g.id, g.title, g.description, (SELECT count(*) FROM group_members m WHERE m.group_id = g.id)
         FROM group_links l JOIN groups g ON g.id = l.group_id
         WHERE l.token_hash = $1 AND NOT l.revoked AND l.expires_at > now() AND g.removed_at IS NULL",
    )
    .bind(hash)
    .fetch_optional(&s.db)
    .await?;
    row.ok_or_else(ApiError::not_found)
}

pub async fn preview_link(State(s): State<AppState>, auth: Auth, Path(token): Path<String>) -> ApiResult<Json<Value>> {
    let (id, title, description, members) = link_group(&s, auth.user, &token).await?;
    Ok(Json(json!({"group": id, "title": title, "description": description, "member_count": members})))
}

pub async fn join_link(State(s): State<AppState>, auth: Auth, Path(token): Path<String>) -> ApiResult<Json<Value>> {
    let (id, ..) = link_group(&s, auth.user, &token).await?;
    add_member(&s, id, auth.user).await?;
    Ok(Json(detail(&s, id, auth.user).await?))
}

/// Who rode most efficiently together, from group rides only. Nothing here rewards speed.
pub async fn leaderboard(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    role_in(&s.db, id, auth.user).await?;
    let blocked = hidden_from(&s.db, auth.user).await?;
    let rows: Vec<(Uuid, String, Option<String>, f64, i64, i32, sqlx::types::Json<Value>)> = sqlx::query_as(
        "SELECT u.id, u.display_name, r.meta->>'model', r.distance_km, s.moving_s, s.hard_brakes, s.parts
         FROM group_rides g
         JOIN group_members m ON m.group_id = g.group_id AND m.user_id = g.user_id
         JOIN rides r ON r.user_id = g.user_id AND r.uuid = g.ride_uuid AND NOT r.deleted
         JOIN ride_scores s ON s.user_id = g.user_id AND s.uuid = g.ride_uuid
         JOIN users u ON u.id = g.user_id
         WHERE g.group_id = $1 AND g.removed_at IS NULL",
    )
    .bind(id)
    .fetch_all(&s.db)
    .await?;
    let mut by_rider: BTreeMap<(Uuid, String), (String, Vec<(f64, i64, i32, Value)>)> = BTreeMap::new();
    for (user, name, model, km, moving, hard, parts) in rows {
        if !blocked.contains(&user) {
            by_rider.entry((user, model.unwrap_or_default())).or_insert_with(|| (name, vec![])).1.push((km, moving, hard, parts.0));
        }
    }
    let mut riders: Vec<Value> = by_rider
        .into_iter()
        .map(|((user, model), (name, rides))| {
            let km: f64 = rides.iter().map(|r| r.0).sum();
            let moving: i64 = rides.iter().map(|r| r.1).sum();
            let hard: i64 = rides.iter().map(|r| i64::from(r.2)).sum();
            let parts: Vec<(Value, i64)> = rides.iter().map(|r| (r.3.clone(), r.1)).collect();
            let scored = score::overall(&parts, hard, km);
            json!({
                "user": user, "name": name, "model": model, "provisional": !score::limits(&model).tested, "rides": rides.len(), "km": km,
                "moving_s": moving, "score": scored.as_ref().map(|x| x.0), "parts": scored.as_ref().map(|x| &x.1),
                "hard_brakes_per_100km": (km > 0.0).then(|| hard as f64 * 100.0 / km),
            })
        })
        .collect();
    riders.sort_by_key(|r| std::cmp::Reverse(r["score"].as_i64().unwrap_or(-1)));
    Ok(Json(json!({"riders": riders})))
}

/// The history of rides done together.
pub async fn rides(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    role_in(&s.db, id, auth.user).await?;
    let blocked = hidden_from(&s.db, auth.user).await?;
    let rows: Vec<(Uuid, i64, Option<i64>, Uuid, String, Uuid, f64, i64)> = sqlx::query_as(
        "SELECT x.id, (extract(epoch FROM x.started_at) * 1000)::bigint, (extract(epoch FROM x.ended_at) * 1000)::bigint,
                u.id, u.display_name, g.ride_uuid, r.distance_km, r.duration_s
         FROM group_rides g
         JOIN group_sessions x ON x.id = g.session_id
         JOIN group_members m ON m.group_id = g.group_id AND m.user_id = g.user_id
         JOIN rides r ON r.user_id = g.user_id AND r.uuid = g.ride_uuid AND NOT r.deleted
         JOIN users u ON u.id = g.user_id
         WHERE g.group_id = $1 AND g.removed_at IS NULL ORDER BY x.started_at DESC, u.display_name",
    )
    .bind(id)
    .fetch_all(&s.db)
    .await?;
    let mut sessions: Vec<(Uuid, i64, Option<i64>, Vec<Value>)> = vec![];
    for (session, started, ended, user, name, ride, km, duration) in rows {
        if blocked.contains(&user) {
            continue;
        }
        if sessions.last().is_none_or(|l| l.0 != session) {
            sessions.push((session, started, ended, vec![]));
        }
        if let Some(l) = sessions.last_mut() {
            l.3.push(json!({"user": user, "name": name, "ride": ride, "km": km, "duration_s": duration}));
        }
    }
    let list: Vec<Value> = sessions.into_iter().map(|(id, started, ended, riders)| json!({"session": id, "started_ms": started, "ended_ms": ended, "riders": riders})).collect();
    Ok(Json(json!({"sessions": list})))
}

/// The part of a ride others may see: only while in the session, without the first and last kilometre.
fn shared_route(samples: &[blob::Sample], from_ms: i64, to_ms: i64) -> Vec<[f64; 2]> {
    let fixes: Vec<(f64, f64)> = samples.iter().filter(|p| p.t_ms >= from_ms && p.t_ms <= to_ms).filter_map(|p| Some((p.lat?, p.lon?))).collect();
    let metres = |a: (f64, f64), b: (f64, f64)| {
        let k = a.0.to_radians().cos();
        ((a.0 - b.0) * 110_540.0).hypot((a.1 - b.1) * 111_320.0 * k)
    };
    let mut along = Vec::with_capacity(fixes.len());
    let mut total = 0.0;
    for (i, f) in fixes.iter().enumerate() {
        if i > 0 {
            total += metres(fixes[i - 1], *f);
        }
        along.push(total);
    }
    let mut route = vec![];
    let mut last_kept = f64::MIN;
    for (i, f) in fixes.iter().enumerate() {
        if along[i] >= ROUTE_TRIM_M && total - along[i] >= ROUTE_TRIM_M && along[i] - last_kept >= ROUTE_SPACING_M {
            route.push([f.0, f.1]);
            last_kept = along[i];
        }
    }
    if route.len() > ROUTE_MAX_POINTS {
        let step = route.len().div_ceil(ROUTE_MAX_POINTS);
        route = route.into_iter().step_by(step).collect();
    }
    route
}

pub async fn route(State(s): State<AppState>, auth: Auth, Path((id, session, user, ride)): Path<(Uuid, Uuid, Uuid, Uuid)>) -> ApiResult<Json<Value>> {
    role_in(&s.db, id, auth.user).await?;
    if hidden_from(&s.db, auth.user).await?.contains(&user) {
        return Err(ApiError::not_found());
    }
    let row: Option<(Option<Vec<u8>>, Vec<u8>, i64, Option<i64>, Option<i64>)> = sqlx::query_as(
        "SELECT r.samples_enc, u.dek_wrapped, (extract(epoch FROM sr.joined_at) * 1000)::bigint,
                (extract(epoch FROM sr.left_at) * 1000)::bigint, (extract(epoch FROM x.ended_at) * 1000)::bigint
         FROM group_rides g
         JOIN group_sessions x ON x.id = g.session_id
         JOIN session_riders sr ON sr.session_id = g.session_id AND sr.user_id = g.user_id
         JOIN group_members m ON m.group_id = g.group_id AND m.user_id = g.user_id
         JOIN rides r ON r.user_id = g.user_id AND r.uuid = g.ride_uuid AND NOT r.deleted
         JOIN users u ON u.id = g.user_id
         WHERE g.group_id = $1 AND g.session_id = $2 AND g.user_id = $3 AND g.ride_uuid = $4 AND g.removed_at IS NULL",
    )
    .bind(id)
    .bind(session)
    .bind(user)
    .bind(ride)
    .fetch_optional(&s.db)
    .await?;
    let (sealed, wrapped, joined, left, ended) = row.ok_or_else(ApiError::not_found)?;
    let Some(sealed) = sealed else {
        return Ok(Json(json!({"route": []})));
    };
    let dek = s.crypto.unwrap_dek(user, &wrapped).ok_or_else(ApiError::internal)?;
    let body = dek.open(&sync::samples_aad(user, ride), &sealed).ok_or_else(ApiError::internal)?;
    let _permit = s.decode_slot().await?;
    let samples = blob::decode(&body).ok_or_else(ApiError::internal)?;
    let route = shared_route(&samples, joined, left.or(ended).unwrap_or(i64::MAX));
    Ok(Json(json!({"route": route})))
}

/// Takes the caller's own ride out of a group for good; a later sync won't put it back.
pub async fn remove_ride(State(s): State<AppState>, auth: Auth, Path((id, session)): Path<(Uuid, Uuid)>) -> ApiResult<StatusCode> {
    role_in(&s.db, id, auth.user).await?;
    sqlx::query("UPDATE group_rides SET removed_at = now() WHERE group_id = $1 AND session_id = $2 AND user_id = $3 AND removed_at IS NULL")
        .bind(id)
        .bind(session)
        .bind(auth.user)
        .execute(&s.db)
        .await?;
    Ok(StatusCode::NO_CONTENT)
}

/// Links a synced ride to the session it says it belongs to, if the rider was really in it and it overlaps.
/// A ride already linked or removed stays as it is.
pub async fn link_ride(c: &mut sqlx::PgConnection, user: Uuid, ride: Uuid, session: Uuid, start_ms: i64, end_ms: i64) -> Result<(), sqlx::Error> {
    sqlx::query(
        "INSERT INTO group_rides (session_id, user_id, ride_uuid, group_id)
         SELECT x.id, $2, $3, x.group_id FROM group_sessions x
         JOIN session_riders sr ON sr.session_id = x.id AND sr.user_id = $2
         JOIN group_members m ON m.group_id = x.group_id AND m.user_id = $2
         WHERE x.id = $1 AND $5 >= (extract(epoch FROM sr.joined_at) * 1000)::bigint
           AND $4 <= (extract(epoch FROM coalesce(sr.left_at, x.ended_at, now())) * 1000)::bigint
         ON CONFLICT DO NOTHING",
    )
    .bind(session)
    .bind(user)
    .bind(ride)
    .bind(start_ms)
    .bind(end_ms)
    .execute(c)
    .await?;
    Ok(())
}

#[derive(Deserialize)]
pub struct NewReport {
    group: Option<Uuid>,
    user: Option<Uuid>,
    reason: String,
}

pub async fn report(State(s): State<AppState>, auth: Auth, Json(b): Json<NewReport>) -> ApiResult<StatusCode> {
    let reason = b.reason.trim();
    if (b.group.is_none() && b.user.is_none()) || !(1..=500).contains(&reason.chars().count()) {
        return Err(ApiError::bad("bad_report"));
    }
    let (sent,): (i64,) = sqlx::query_as("SELECT count(*) FROM reports WHERE reporter = $1 AND created_at > now() - interval '1 day'").bind(auth.user).fetch_one(&s.db).await?;
    if sent >= REPORTS_PER_DAY {
        return Err(ApiError(StatusCode::TOO_MANY_REQUESTS, "too_many_reports"));
    }
    sqlx::query("INSERT INTO reports (id, reporter, subject_group, subject_user, reason) VALUES ($1, $2, $3, $4, $5)")
        .bind(Uuid::new_v4())
        .bind(auth.user)
        .bind(b.group)
        .bind(b.user)
        .bind(reason)
        .execute(&s.db)
        .await?;
    tracing::warn!("a report was filed; see the reports table");
    Ok(StatusCode::NO_CONTENT)
}

pub async fn block(State(s): State<AppState>, auth: Auth, Path(user): Path<Uuid>) -> ApiResult<StatusCode> {
    if user == auth.user {
        return Err(ApiError::bad("bad_user"));
    }
    let known: Option<(Uuid,)> = sqlx::query_as("SELECT id FROM users WHERE id = $1").bind(user).fetch_optional(&s.db).await?;
    if known.is_some() {
        sqlx::query("INSERT INTO blocks (blocker, blocked) VALUES ($1, $2) ON CONFLICT DO NOTHING").bind(auth.user).bind(user).execute(&s.db).await?;
    }
    Ok(StatusCode::NO_CONTENT)
}

pub async fn unblock(State(s): State<AppState>, auth: Auth, Path(user): Path<Uuid>) -> ApiResult<StatusCode> {
    sqlx::query("DELETE FROM blocks WHERE blocker = $1 AND blocked = $2").bind(auth.user).bind(user).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

pub async fn blocks(State(s): State<AppState>, auth: Auth) -> ApiResult<Json<Value>> {
    let rows: Vec<(Uuid, String)> = sqlx::query_as("SELECT u.id, u.display_name FROM blocks k JOIN users u ON u.id = k.blocked WHERE k.blocker = $1 ORDER BY u.display_name").bind(auth.user).fetch_all(&s.db).await?;
    let list: Vec<Value> = rows.into_iter().map(|(id, name)| json!({"id": id, "name": name})).collect();
    Ok(Json(json!({"blocked": list})))
}
