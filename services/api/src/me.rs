//! The signed-in rider's own account.

use axum::Json;
use axum::extract::State;
use axum::http::StatusCode;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use crate::AppState;
use crate::auth::Auth;
use crate::crypto::Crypto;
use crate::error::{ApiError, ApiResult};
use crate::groups;

#[derive(Serialize)]
pub struct Me {
    id: Uuid,
    email: Option<String>,
    name: String,
    display_name: String,
    storage_bytes: i64,
}

pub async fn load(db: &mut sqlx::PgConnection, crypto: &Crypto, id: Uuid) -> ApiResult<Me> {
    let (email_enc, name, display_name, storage_bytes, wrapped): (Option<Vec<u8>>, String, String, i64, Vec<u8>) =
        sqlx::query_as("SELECT email_enc, name, display_name, storage_bytes, dek_wrapped FROM users WHERE id = $1").bind(id).fetch_one(db).await?;
    let dek = crypto.unwrap_dek(id, &wrapped).ok_or_else(ApiError::internal)?;
    let email = email_enc.and_then(|e| dek.open(id.as_bytes(), &e)).and_then(|b| String::from_utf8(b).ok());
    Ok(Me { id, email, name, display_name, storage_bytes })
}

pub async fn get(State(s): State<AppState>, auth: Auth) -> ApiResult<Json<Me>> {
    let mut c = s.db.acquire().await?;
    Ok(Json(load(&mut c, &s.crypto, auth.user).await?))
}

#[derive(Deserialize)]
pub struct Patch {
    display_name: String,
}

/// A name other riders may see: 1 to 40 characters, no control characters.
pub fn clean_name(raw: &str) -> Option<String> {
    let name = raw.trim();
    let count = name.chars().count();
    ((1..=40).contains(&count) && !name.chars().any(char::is_control)).then(|| name.to_owned())
}

pub async fn patch(State(s): State<AppState>, auth: Auth, Json(body): Json<Patch>) -> ApiResult<Json<Me>> {
    let name = clean_name(&body.display_name).ok_or(ApiError::bad("bad_display_name"))?;
    sqlx::query("UPDATE users SET display_name = $2 WHERE id = $1").bind(auth.user).bind(name).execute(&s.db).await?;
    let mut c = s.db.acquire().await?;
    Ok(Json(load(&mut c, &s.crypto, auth.user).await?))
}

/// Deletes the account and everything under it, straight away. Backups age out within 30 days.
pub async fn delete(State(s): State<AppState>, auth: Auth) -> ApiResult<StatusCode> {
    groups::hand_over_all(&s.db, auth.user).await?;
    sqlx::query("DELETE FROM users WHERE id = $1").bind(auth.user).execute(&s.db).await?;
    Ok(StatusCode::NO_CONTENT)
}
