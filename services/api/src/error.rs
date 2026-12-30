use axum::Json;
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};

/// An error a client can act on: a status and a stable code. Details of server faults go to the log.
#[derive(Debug)]
pub struct ApiError(pub StatusCode, pub &'static str);

pub type ApiResult<T> = Result<T, ApiError>;

impl ApiError {
    pub fn bad(code: &'static str) -> Self {
        Self(StatusCode::BAD_REQUEST, code)
    }
    pub fn unauthorized() -> Self {
        Self(StatusCode::UNAUTHORIZED, "unauthorized")
    }
    pub fn not_found() -> Self {
        Self(StatusCode::NOT_FOUND, "not_found")
    }
    pub fn forbidden() -> Self {
        Self(StatusCode::FORBIDDEN, "forbidden")
    }
    pub fn conflict(code: &'static str) -> Self {
        Self(StatusCode::CONFLICT, code)
    }
    pub fn too_many() -> Self {
        Self(StatusCode::TOO_MANY_REQUESTS, "too_many")
    }
    /// Too many wrong join codes: not `too_many`, which the apps read as too many new accounts.
    pub fn too_many_tries() -> Self {
        Self(StatusCode::TOO_MANY_REQUESTS, "too_many_tries")
    }
    /// Busy right now: the phone retries later, as it does for any 5xx.
    pub fn busy() -> Self {
        Self(StatusCode::SERVICE_UNAVAILABLE, "busy")
    }
    pub fn internal() -> Self {
        Self(StatusCode::INTERNAL_SERVER_ERROR, "internal")
    }
}

impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let mut r = (self.0, Json(serde_json::json!({ "error": self.1 }))).into_response();
        if self.0 == StatusCode::SERVICE_UNAVAILABLE {
            r.headers_mut().insert(axum::http::header::RETRY_AFTER, axum::http::HeaderValue::from_static("30"));
        }
        r
    }
}

impl From<sqlx::Error> for ApiError {
    fn from(e: sqlx::Error) -> Self {
        tracing::error!("database: {e}");
        Self::internal()
    }
}
