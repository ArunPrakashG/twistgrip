use std::sync::Arc;

use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use sqlx::postgres::PgPoolOptions;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use twistgrip_api::{AppState, auth::GoogleKeys, crypto::Crypto, live, router, score, spawn_sweeper};

const GOOGLE_JWKS: &str = "https://www.googleapis.com/oauth2/v3/certs";

fn env(name: &str) -> String {
    std::env::var(name).unwrap_or_else(|_| panic!("{name} is not set"))
}

#[tokio::main]
async fn main() {
    let port = std::env::var("PORT").unwrap_or_else(|_| "8080".into());
    if std::env::args().any(|a| a == "--health") {
        std::process::exit(health(&port).await);
    }
    tracing_subscriber::fmt().with_target(false).init();

    let master: [u8; 32] = STANDARD.decode(env("MASTER_KEY")).ok().and_then(|k| k.try_into().ok()).expect("MASTER_KEY must be 32 bytes of base64");
    let clients = env("GOOGLE_CLIENT_IDS").split(',').map(|s| s.trim().to_owned()).filter(|s| !s.is_empty()).collect();
    let jwks = std::env::var("GOOGLE_JWKS_URL").unwrap_or_else(|_| GOOGLE_JWKS.into());

    let db = PgPoolOptions::new().max_connections(5).connect(&env("DATABASE_URL")).await.expect("connecting to Postgres");
    sqlx::migrate!().run(&db).await.expect("running migrations");
    spawn_sweeper(db.clone());

    score::spawn_backfill(db.clone(), Crypto::new(&master));

    let state = AppState::new(db, Crypto::new(&master), Arc::new(GoogleKeys::new(jwks, clients)));
    live::spawn_sweeper(state.clone());
    let listener = tokio::net::TcpListener::bind(("0.0.0.0", port.parse::<u16>().expect("PORT"))).await.expect("binding the port");
    tracing::info!("listening on {port}");
    axum::serve(listener, router(state)).with_graceful_shutdown(shutdown()).await.expect("serving");
}

/// `docker stop` sends SIGTERM, and as PID 1 we'd ignore it until the kill.
async fn shutdown() {
    let mut term = tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()).expect("SIGTERM handler");
    tokio::select! { _ = term.recv() => {}, _ = tokio::signal::ctrl_c() => {} }
}

/// For the container health check: the image has no curl.
async fn health(port: &str) -> i32 {
    let check = async {
        let mut c = tokio::net::TcpStream::connect(format!("127.0.0.1:{port}")).await?;
        c.write_all(b"GET /api/healthz HTTP/1.0\r\n\r\n").await?;
        let mut reply = String::new();
        c.read_to_string(&mut reply).await?;
        Ok::<bool, std::io::Error>(reply.starts_with("HTTP/1.0 200") || reply.starts_with("HTTP/1.1 200"))
    };
    if matches!(check.await, Ok(true)) { 0 } else { 1 }
}
