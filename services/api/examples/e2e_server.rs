//! The real router with two ready-made riders, for the Android end-to-end tests (see README). Never deployed:
//! examples aren't in the release image.

use std::sync::Arc;

use sqlx::postgres::PgPoolOptions;
use twistgrip_api::{AppState, auth::GoogleKeys, crypto::{Crypto, new_token, sha256}, router};
use uuid::Uuid;

#[tokio::main]
async fn main() {
    let db = PgPoolOptions::new().connect(&std::env::var("DATABASE_URL").expect("DATABASE_URL")).await.expect("Postgres");
    sqlx::migrate!().run(&db).await.expect("migrations");
    let crypto = Crypto::new(&[9u8; 32]);
    let port = std::env::var("PORT").unwrap_or_else(|_| "18080".into());
    println!("TWISTGRIP_E2E_URL=http://127.0.0.1:{port}/api/v1");
    for (name, var) in [("E2E", "TWISTGRIP_E2E_TOKEN"), ("Second", "TWISTGRIP_E2E_TOKEN2")] {
        let user = Uuid::new_v4();
        sqlx::query("INSERT INTO users (id, display_name, dek_wrapped) VALUES ($1, $2, $3)").bind(user).bind(name).bind(crypto.new_wrapped_dek(user)).execute(&db).await.unwrap();
        let token = new_token();
        sqlx::query("INSERT INTO sessions (token_hash, user_id, expires_at) VALUES ($1, $2, now() + interval '1 day')").bind(sha256(token.as_bytes())).bind(user).execute(&db).await.unwrap();
        println!("{var}={token}");
    }
    let state = AppState::new(db, crypto, Arc::new(GoogleKeys::new("http://127.0.0.1:1/none".into(), vec![])));
    let l = tokio::net::TcpListener::bind(format!("127.0.0.1:{port}")).await.unwrap();
    axum::serve(l, router(state)).await.unwrap();
}
