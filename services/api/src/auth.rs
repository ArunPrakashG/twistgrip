//! Sign-in and sessions. A provider proves who someone is; after that the app holds our own opaque token,
//! stored here only as a hash.

use std::collections::HashMap;
use std::time::{Duration, Instant};

use axum::extract::{FromRequestParts, State};
use axum::http::request::Parts;
use axum::http::{HeaderMap, StatusCode, header};
use axum::Json;
use jsonwebtoken::{Algorithm, DecodingKey, Validation};
use serde::{Deserialize, Serialize};
use tokio::sync::RwLock;
use uuid::Uuid;

use base64::Engine;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;

use crate::crypto::{new_token, sha256};
use crate::error::{ApiError, ApiResult};
use crate::me::{self, Me};
use crate::{AppState, now_s};

const NONCE_LIFE_S: i64 = 600;
/// The token keeps working this long after its last use.
const SESSION_DAYS: i32 = 90;
/// After a refresh the old token lasts this long, in case the reply never reached the phone.
const REFRESH_GRACE_HOURS: i32 = 24;

/// Google's signing keys, fetched when an unknown key ID shows up, at most once a minute.
pub struct GoogleKeys {
    url: String,
    client_ids: Vec<String>,
    http: reqwest::Client,
    cache: RwLock<(HashMap<String, (String, String)>, Option<Instant>)>,
}

#[derive(Deserialize)]
struct Jwks {
    keys: Vec<Jwk>,
}

#[derive(Deserialize)]
struct Jwk {
    kid: String,
    n: String,
    e: String,
}

#[derive(Deserialize)]
struct GoogleClaims {
    sub: String,
    email: Option<String>,
    email_verified: Option<bool>,
    name: Option<String>,
    given_name: Option<String>,
    nonce: Option<String>,
}

impl GoogleKeys {
    pub fn new(url: String, client_ids: Vec<String>) -> Self {
        let http = reqwest::Client::builder().timeout(Duration::from_secs(10)).build().expect("HTTP client");
        Self { url, client_ids, http, cache: RwLock::new((HashMap::new(), None)) }
    }

    async fn key(&self, kid: &str) -> ApiResult<DecodingKey> {
        let found = self.cache.read().await.0.get(kid).cloned();
        let parts = match found {
            Some(p) => p,
            None => {
                self.refresh().await;
                self.cache.read().await.0.get(kid).cloned().ok_or_else(ApiError::unauthorized)?
            }
        };
        DecodingKey::from_rsa_components(&parts.0, &parts.1).map_err(|_| ApiError::internal())
    }

    async fn refresh(&self) {
        let mut cache = self.cache.write().await;
        if cache.1.is_some_and(|at| at.elapsed() < Duration::from_secs(60)) {
            return;
        }
        cache.1 = Some(Instant::now());
        let keys = async { self.http.get(&self.url).send().await?.error_for_status()?.json::<Jwks>().await }.await;
        match keys {
            Ok(k) => cache.0 = k.keys.into_iter().map(|k| (k.kid, (k.n, k.e))).collect(),
            Err(e) => tracing::error!("fetching Google keys: {e}"),
        }
    }

    async fn verify(&self, id_token: &str) -> ApiResult<GoogleClaims> {
        let header = jsonwebtoken::decode_header(id_token).map_err(|_| ApiError::unauthorized())?;
        let kid = header.kid.ok_or_else(ApiError::unauthorized)?;
        let key = self.key(&kid).await?;
        let mut v = Validation::new(Algorithm::RS256);
        v.set_audience(&self.client_ids);
        v.set_issuer(&["https://accounts.google.com", "accounts.google.com"]);
        v.set_required_spec_claims(&["exp", "aud", "iss", "sub"]);
        jsonwebtoken::decode::<GoogleClaims>(id_token, &key, &v).map(|d| d.claims).map_err(|_| ApiError::unauthorized())
    }
}

#[derive(Serialize)]
pub struct NonceReply {
    nonce: String,
}

pub async fn nonce(State(s): State<AppState>) -> Json<NonceReply> {
    Json(NonceReply { nonce: s.crypto.new_nonce(now_s()) })
}

#[derive(Deserialize)]
pub struct GoogleSignIn {
    id_token: String,
    nonce: String,
}

#[derive(Serialize)]
pub struct SignedIn {
    token: String,
    created: bool,
    user: Me,
}

pub async fn google(State(s): State<AppState>, Json(body): Json<GoogleSignIn>) -> ApiResult<Json<SignedIn>> {
    let made = s.crypto.check_nonce(&body.nonce).ok_or_else(ApiError::unauthorized)?;
    if !(0..NONCE_LIFE_S).contains(&(now_s() - made)) {
        return Err(ApiError::unauthorized());
    }
    let claims = s.google.verify(&body.id_token).await?;
    if claims.nonce.as_deref() != Some(body.nonce.as_str()) {
        return Err(ApiError::unauthorized());
    }
    let first_use = sqlx::query("INSERT INTO used_nonces (nonce_hash, expires_at) VALUES ($1, now() + make_interval(secs => $2)) ON CONFLICT DO NOTHING")
        .bind(sha256(body.nonce.as_bytes()))
        .bind((NONCE_LIFE_S * 2) as f64)
        .execute(&s.db)
        .await?
        .rows_affected();
    if first_use == 0 {
        return Err(ApiError::unauthorized());
    }

    // An unverified address must never end up matching someone else's group invite.
    let email = claims.email.filter(|_| claims.email_verified == Some(true));
    let email_hash = email.as_deref().map(|e| s.crypto.email_hash(e));
    let name = claims.name.unwrap_or_default();

    let mut tx = s.db.begin().await?;
    let existing: Option<(Uuid,)> = sqlx::query_as("SELECT user_id FROM identities WHERE provider = 'google' AND subject = $1")
        .bind(&claims.sub)
        .fetch_optional(&mut *tx)
        .await?;
    let (id, created) = match existing {
        Some((id,)) => (id, false),
        None => {
            let id = Uuid::new_v4();
            let display = claims.given_name.as_deref().map(str::trim).filter(|n| !n.is_empty()).map(str::to_owned)
                .or_else(|| name.split_whitespace().next().map(str::to_owned))
                .unwrap_or_else(|| "Rider".to_owned());
            sqlx::query("INSERT INTO users (id, display_name, dek_wrapped) VALUES ($1, $2, $3)")
                .bind(id)
                .bind(display)
                .bind(s.crypto.new_wrapped_dek(id))
                .execute(&mut *tx)
                .await?;
            sqlx::query("INSERT INTO identities (provider, subject, user_id) VALUES ('google', $1, $2)")
                .bind(&claims.sub)
                .bind(id)
                .execute(&mut *tx)
                .await?;
            (id, true)
        }
    };
    let (wrapped,): (Vec<u8>,) = sqlx::query_as("SELECT dek_wrapped FROM users WHERE id = $1").bind(id).fetch_one(&mut *tx).await?;
    let dek = s.crypto.unwrap_dek(id, &wrapped).ok_or_else(ApiError::internal)?;
    if let Some(e) = &email {
        sqlx::query("UPDATE users SET email_enc = $2, email_hash = $3, name = $4 WHERE id = $1")
            .bind(id)
            .bind(dek.seal(id.as_bytes(), e.as_bytes()))
            .bind(&email_hash)
            .bind(&name)
            .execute(&mut *tx)
            .await?;
    }
    let token = insert_session(&mut tx, id).await?;
    let user = me::load(&mut tx, &s.crypto, id).await?;
    tx.commit().await?;
    Ok(Json(SignedIn { token, created, user }))
}

/// Device accounts: no email and no provider. The app keeps a random secret, backed up with its other settings
/// by Android; we keep only its hash, as an identity, and the secret buys a fresh session whenever one lapses.
const DEVICE: &str = "device";
/// New device accounts, at most this many an hour from one address and from everyone.
const SIGNUPS_PER_ADDRESS: u32 = 20;
const SIGNUPS_PER_HOUR: u32 = 500;

#[derive(Default)]
pub struct Signups(tokio::sync::Mutex<(Option<Instant>, u32, HashMap<String, u32>)>);

impl Signups {
    async fn take(&self, address: &str) -> ApiResult<()> {
        let mut g = self.0.lock().await;
        if g.0.is_none_or(|at| at.elapsed() >= Duration::from_secs(3600)) {
            *g = (Some(Instant::now()), 0, HashMap::new());
        }
        let mine = g.2.get(address).copied().unwrap_or(0);
        if g.1 >= SIGNUPS_PER_HOUR || mine >= SIGNUPS_PER_ADDRESS {
            return Err(ApiError::too_many());
        }
        g.1 += 1;
        g.2.insert(address.to_owned(), mine + 1);
        Ok(())
    }
}

fn device_subject(secret: &str) -> String {
    URL_SAFE_NO_PAD.encode(sha256(secret.as_bytes()))
}

#[derive(Deserialize)]
pub struct NewDevice {
    display_name: String,
}

#[derive(Serialize)]
pub struct DeviceAccount {
    token: String,
    secret: String,
    user: Me,
}

/// `POST /auth/device`: a new account that needs nothing but a name.
pub async fn device(State(s): State<AppState>, headers: HeaderMap, Json(body): Json<NewDevice>) -> ApiResult<Json<DeviceAccount>> {
    let name = me::clean_name(&body.display_name).ok_or(ApiError::bad("bad_display_name"))?;
    // Cloudflare sets this; without it every caller shares one allowance.
    let address = headers.get("cf-connecting-ip").and_then(|v| v.to_str().ok()).unwrap_or("-");
    s.signups.take(address).await?;
    let id = Uuid::new_v4();
    let secret = new_token();
    let mut tx = s.db.begin().await?;
    sqlx::query("INSERT INTO users (id, display_name, dek_wrapped) VALUES ($1, $2, $3)")
        .bind(id)
        .bind(name)
        .bind(s.crypto.new_wrapped_dek(id))
        .execute(&mut *tx)
        .await?;
    sqlx::query("INSERT INTO identities (provider, subject, user_id) VALUES ($1, $2, $3)")
        .bind(DEVICE)
        .bind(device_subject(&secret))
        .bind(id)
        .execute(&mut *tx)
        .await?;
    let token = insert_session(&mut tx, id).await?;
    let user = me::load(&mut tx, &s.crypto, id).await?;
    tx.commit().await?;
    Ok(Json(DeviceAccount { token, secret, user }))
}

#[derive(Deserialize)]
pub struct DeviceKey {
    secret: String,
}

/// `POST /auth/device/session`: a session for the account the secret belongs to.
pub async fn device_session(State(s): State<AppState>, Json(body): Json<DeviceKey>) -> ApiResult<Json<SignedIn>> {
    let mut tx = s.db.begin().await?;
    let (id,): (Uuid,) = sqlx::query_as("SELECT user_id FROM identities WHERE provider = $1 AND subject = $2")
        .bind(DEVICE)
        .bind(device_subject(&body.secret))
        .fetch_optional(&mut *tx)
        .await?
        .ok_or_else(ApiError::unauthorized)?;
    let token = insert_session(&mut tx, id).await?;
    let user = me::load(&mut tx, &s.crypto, id).await?;
    tx.commit().await?;
    Ok(Json(SignedIn { token, created: false, user }))
}

#[derive(Serialize)]
pub struct DeviceSecret {
    secret: String,
}

/// `POST /auth/device/attach`: a device secret for the account this session belongs to, so a rider who signed
/// in with Google keeps their groups once the app stops using it. A new secret replaces any earlier one.
pub async fn device_attach(State(s): State<AppState>, auth: Auth) -> ApiResult<Json<DeviceSecret>> {
    let secret = new_token();
    let mut tx = s.db.begin().await?;
    sqlx::query("DELETE FROM identities WHERE provider = $1 AND user_id = $2").bind(DEVICE).bind(auth.user).execute(&mut *tx).await?;
    sqlx::query("INSERT INTO identities (provider, subject, user_id) VALUES ($1, $2, $3)")
        .bind(DEVICE)
        .bind(device_subject(&secret))
        .bind(auth.user)
        .execute(&mut *tx)
        .await?;
    tx.commit().await?;
    Ok(Json(DeviceSecret { secret }))
}

async fn insert_session(tx: &mut sqlx::PgConnection, user: Uuid) -> ApiResult<String> {
    let token = new_token();
    sqlx::query("INSERT INTO sessions (token_hash, user_id, expires_at) VALUES ($1, $2, now() + make_interval(days => $3))")
        .bind(sha256(token.as_bytes()))
        .bind(user)
        .bind(SESSION_DAYS)
        .execute(tx)
        .await?;
    Ok(token)
}

#[derive(Serialize)]
pub struct Refreshed {
    token: String,
}

/// `POST /auth/refresh`: a new token for this one, which then lasts only the grace period. A token that was
/// already replaced can't refresh again, or a stolen one could keep minting new 90-day tokens.
pub async fn refresh(State(s): State<AppState>, auth: Auth) -> ApiResult<Json<Refreshed>> {
    let mut tx = s.db.begin().await?;
    let replaced = sqlx::query(
        "UPDATE sessions SET replaced = true, expires_at = LEAST(expires_at, now() + make_interval(hours => $2)) WHERE token_hash = $1 AND NOT replaced",
    )
    .bind(&auth.token_hash)
    .bind(REFRESH_GRACE_HOURS)
    .execute(&mut *tx)
    .await?;
    if replaced.rows_affected() != 1 {
        return Err(ApiError::unauthorized());
    }
    let token = insert_session(&mut tx, auth.user).await?;
    tx.commit().await?;
    Ok(Json(Refreshed { token }))
}

pub async fn logout(State(s): State<AppState>, auth: Auth) -> ApiResult<StatusCode> {
    sqlx::query("DELETE FROM sessions WHERE token_hash = $1").bind(&auth.token_hash).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}

/// A signed-in request.
pub struct Auth {
    pub user: Uuid,
    token_hash: Vec<u8>,
}

impl FromRequestParts<AppState> for Auth {
    type Rejection = ApiError;

    async fn from_request_parts(parts: &mut Parts, s: &AppState) -> Result<Self, ApiError> {
        let token = parts.headers.get(header::AUTHORIZATION).and_then(|v| v.to_str().ok()).and_then(|v| v.strip_prefix("Bearer "));
        let token = token.ok_or_else(ApiError::unauthorized)?;
        Self::from_token(token, s).await
    }
}

impl Auth {
    pub async fn from_token(token: &str, s: &AppState) -> Result<Self, ApiError> {
        let hash = sha256(token.as_bytes());
        // Sliding expiry, written at most once a day so reads stay reads.
        let row: Option<(Uuid, bool)> = sqlx::query_as(
            "SELECT user_id, NOT replaced AND expires_at < now() + make_interval(days => $2 - 1) FROM sessions WHERE token_hash = $1 AND expires_at > now()",
        )
        .bind(&hash)
        .bind(SESSION_DAYS)
        .fetch_optional(&s.db)
        .await?;
        let (user, extend) = row.ok_or_else(ApiError::unauthorized)?;
        if extend {
            sqlx::query("UPDATE sessions SET expires_at = now() + make_interval(days => $2) WHERE token_hash = $1")
                .bind(&hash)
                .bind(SESSION_DAYS)
                .execute(&s.db)
                .await?;
        }
        Ok(Self { user, token_hash: hash })
    }
}
