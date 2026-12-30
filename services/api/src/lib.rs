//! The Twistgrip API: accounts, groups and live group rides. The phone stays the source of truth; see `docs/BACKEND-PLAN.md`.

pub mod auth;
pub mod blob;
pub mod crypto;
pub mod error;
pub mod groups;
pub mod live;
pub mod me;
pub mod rideline;
pub mod score;
pub mod sync;

use std::sync::Arc;

use crate::error::{ApiError, ApiResult};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use axum::http::{HeaderValue, header};
use axum::middleware::map_response;
use axum::response::Response;
use axum::Router;
use axum::extract::DefaultBodyLimit;
use axum::routing::{delete, get, post, put};
use sqlx::PgPool;

const MAX_JSON_BYTES: usize = 256 * 1024;
const MAX_BLOB_BYTES: usize = 8 * 1024 * 1024;
pub const MAX_ITEM_BYTES: usize = 16 * 1024;

#[derive(Clone)]
pub struct AppState {
    pub db: PgPool,
    pub crypto: crypto::Crypto,
    pub google: Arc<auth::GoogleKeys>,
    /// Decoding a blob is the one memory-hungry job here, and the container is small: one at a time.
    pub decoding: Arc<tokio::sync::Semaphore>,
    /// How long a request waits for [decoding] before it's told to come back later.
    pub decode_wait: Duration,
    /// Riders with a sample upload in flight: one each, so nobody can queue up everyone else's.
    pub uploads: Arc<sync::Uploads>,
    pub live: Arc<live::Rooms>,
    /// Caps how fast device accounts can be made.
    pub signups: Arc<auth::Signups>,
    /// Caps how many wrong join codes a rider can try.
    pub code_tries: Arc<groups::CodeTries>,
}

impl AppState {
    pub fn new(db: PgPool, crypto: crypto::Crypto, google: Arc<auth::GoogleKeys>) -> Self {
        Self {
            db,
            crypto,
            google,
            decoding: Arc::new(tokio::sync::Semaphore::new(1)),
            decode_wait: Duration::from_secs(15),
            uploads: Arc::default(),
            live: Arc::default(),
            signups: Arc::default(),
            code_tries: Arc::default(),
        }
    }

    /// The decoding slot, or 503 with Retry-After if it stays busy past [decode_wait].
    pub async fn decode_slot(&self) -> ApiResult<tokio::sync::SemaphorePermit<'_>> {
        match tokio::time::timeout(self.decode_wait, self.decoding.acquire()).await {
            Ok(Ok(permit)) => Ok(permit),
            Ok(Err(_)) => Err(ApiError::internal()),
            Err(_) => Err(ApiError::busy()),
        }
    }
}

pub fn now_s() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_secs() as i64)
}

pub fn router(state: AppState) -> Router {
    let blobs = Router::new()
        .route("/rides/{id}/samples", put(sync::put_samples).get(sync::get_samples))
        .layer(DefaultBodyLimit::max(MAX_BLOB_BYTES));
    let avatars = Router::new()
        .route("/groups/{id}/avatar", put(groups::put_avatar).get(groups::get_avatar))
        .layer(DefaultBodyLimit::max(groups::MAX_AVATAR_BYTES));
    let v1 = Router::new()
        .route("/auth/nonce", post(auth::nonce))
        .route("/auth/google", post(auth::google))
        .route("/auth/device", post(auth::device))
        .route("/auth/device/session", post(auth::device_session))
        .route("/auth/device/attach", post(auth::device_attach))
        .route("/auth/refresh", post(auth::refresh))
        .route("/auth/logout", post(auth::logout))
        .route("/me", get(me::get).patch(me::patch).delete(me::delete))
        .route("/me/score", get(score::get))
        .route("/rides/{id}", put(sync::put_ride).delete(sync::delete_ride))
        .route("/items/{kind}/{id}", put(sync::put_item).delete(sync::delete_item))
        .route("/changes", get(sync::changes))
        .route("/groups", get(groups::list).post(groups::create))
        .route("/groups/{id}", get(groups::get).patch(groups::patch).delete(groups::delete))
        .route("/groups/{id}/leave", post(groups::leave))
        .route("/groups/{id}/members/{user}", delete(groups::kick).put(groups::set_role))
        .route("/groups/{id}/link", post(groups::new_link).delete(groups::revoke_links))
        .route("/groups/{id}/code", post(groups::new_code))
        .route("/groups/{id}/leaderboard", get(groups::leaderboard))
        .route("/groups/{id}/rides", get(groups::rides))
        .route("/groups/{id}/rides/{session}", delete(groups::remove_ride))
        .route("/groups/{id}/rides/{session}/{user}/{ride}/route", get(groups::route))
        .route("/groups/{id}/sessions", post(live::start))
        .route("/join/{token}", get(groups::preview_link).post(groups::join_link))
        .route("/reports", post(groups::report))
        .route("/blocks", get(groups::blocks))
        .route("/blocks/{user}", put(groups::block).delete(groups::unblock))
        .route("/sessions/{id}", get(live::get).patch(live::patch))
        .route("/sessions/{id}/join", post(live::join))
        .route("/sessions/{id}/leave", post(live::leave))
        .route("/sessions/{id}/end", post(live::end))
        .route("/live/{id}", get(live::socket))
        .layer(DefaultBodyLimit::max(MAX_JSON_BYTES))
        .merge(blobs)
        .merge(avatars);
    Router::new()
        .route("/api/healthz", get(|| async { "ok" }))
        .nest("/api/v1", v1)
        .layer(map_response(no_store))
        .with_state(state)
}

/// Every reply here is private, and the zone's Cloudflare rule caches anything that doesn't say otherwise.
async fn no_store(mut reply: Response) -> Response {
    reply.headers_mut().insert(header::CACHE_CONTROL, HeaderValue::from_static("no-store"));
    reply
}

/// Clears expired sessions, used nonces, and links and codes that have run out, once an hour.
pub fn spawn_sweeper(db: PgPool) {
    tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_secs(3600)).await;
            for table in ["sessions", "used_nonces", "group_links"] {
                let q = format!("DELETE FROM {table} WHERE expires_at < now()");
                if let Err(e) = sqlx::query(&q).execute(&db).await {
                    tracing::error!("sweeping {table}: {e}");
                }
            }
        }
    });
}
