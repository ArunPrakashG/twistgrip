//! End-to-end flows over real HTTP against a real Postgres. Google is replaced only by a local key server,
//! so token verification runs unchanged. Needs TEST_DATABASE_URL (see `services/api/README.md`).

use std::io::Write;
use std::sync::Arc;

use flate2::Compression;
use flate2::write::DeflateEncoder;
use jsonwebtoken::{Algorithm, EncodingKey, Header};
use futures_util::{SinkExt, StreamExt};
use reqwest::{Client, Method, StatusCode};
use serde_json::{Value, json};
use sqlx::{Connection, Executor, PgConnection, PgPool};
use twistgrip_api::{AppState, auth::GoogleKeys, blob, crypto::Crypto, now_s, router, score};
use uuid::Uuid;

const CLIENT_ID: &str = "web-client.apps.googleusercontent.com";

struct App {
    url: String,
    http: Client,
    db: PgPool,
    state: AppState,
}

async fn app() -> App {
    let base = std::env::var("TEST_DATABASE_URL").expect("TEST_DATABASE_URL");
    let name = format!("t_{}", Uuid::new_v4().simple());
    let mut admin = PgConnection::connect(&base).await.unwrap();
    admin.execute(format!("CREATE DATABASE {name}").as_str()).await.unwrap();
    let db_url = format!("{}/{name}", base.rsplit_once('/').unwrap().0);
    let db = PgPool::connect(&db_url).await.unwrap();
    sqlx::migrate!().run(&db).await.unwrap();

    let jwks = axum::Router::new().route("/certs", axum::routing::get(|| async { include_str!("fixtures/fake-google-jwks.json") }));
    let jwks_l = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let jwks_url = format!("http://{}/certs", jwks_l.local_addr().unwrap());
    tokio::spawn(async move { axum::serve(jwks_l, jwks).await });

    let mut state = AppState::new(db.clone(), Crypto::new(&[7u8; 32]), Arc::new(GoogleKeys::new(jwks_url, vec![CLIENT_ID.into()])));
    state.decode_wait = std::time::Duration::from_millis(500);
    let l = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let url = format!("http://{}/api/v1", l.local_addr().unwrap());
    let served = state.clone();
    tokio::spawn(async move { axum::serve(l, router(served)).await });
    App { url, http: Client::new(), db, state }
}

fn id_token(sub: &str, email: &str, nonce: &str, aud: &str, exp: i64) -> String {
    let mut h = Header::new(Algorithm::RS256);
    h.kid = Some("test-key".into());
    let key = EncodingKey::from_rsa_pem(include_bytes!("fixtures/fake-google-test-key.pem")).unwrap();
    let claims = json!({"iss": "https://accounts.google.com", "aud": aud, "sub": sub, "exp": exp, "iat": now_s(),
        "email": email, "email_verified": true, "name": "Asha Menon", "given_name": "Asha", "nonce": nonce});
    jsonwebtoken::encode(&h, &claims, &key).unwrap()
}

impl App {
    async fn nonce(&self) -> String {
        let r: Value = self.http.post(format!("{}/auth/nonce", self.url)).send().await.unwrap().json().await.unwrap();
        r["nonce"].as_str().unwrap().to_owned()
    }

    async fn sign_in_raw(&self, id_token: &str, nonce: &str) -> reqwest::Response {
        self.http.post(format!("{}/auth/google", self.url)).json(&json!({"id_token": id_token, "nonce": nonce})).send().await.unwrap()
    }

    async fn sign_in(&self, sub: &str) -> (String, Value) {
        let nonce = self.nonce().await;
        let t = id_token(sub, &format!("{sub}@example.com"), &nonce, CLIENT_ID, now_s() + 600);
        let r = self.sign_in_raw(&t, &nonce).await;
        assert_eq!(r.status(), StatusCode::OK);
        let v: Value = r.json().await.unwrap();
        (v["token"].as_str().unwrap().to_owned(), v)
    }

    fn req(&self, m: reqwest::Method, path: &str, token: &str) -> reqwest::RequestBuilder {
        self.http.request(m, format!("{}{path}", self.url)).bearer_auth(token)
    }

    async fn put_ride(&self, token: &str, id: Uuid, rev: i64, km: f64) -> reqwest::Response {
        self.req(reqwest::Method::PUT, &format!("/rides/{id}"), token)
            .json(&json!({"rev": rev, "origin": "bike", "start_ms": 1000, "end_ms": 61000, "duration_s": 60, "distance_km": km, "meta": {"max_speed_kmh": 88}}))
            .send()
            .await
            .unwrap()
    }

    async fn changes(&self, token: &str, since: i64) -> Value {
        self.req(reqwest::Method::GET, &format!("/changes?since={since}"), token).send().await.unwrap().json().await.unwrap()
    }
}

/// A two-sample blob, written by the same rules as the phone. Text a test can look for in the raw database
/// would be compressed away, so "plaintext absent" is checked on the exact bytes uploaded.
fn sample_blob() -> Vec<u8> {
    fn var(out: &mut Vec<u8>, mut v: u64) {
        while v >= 0x80 {
            out.push((v as u8) | 0x80);
            v >>= 7;
        }
        out.push(v as u8);
    }
    fn col(out: &mut Vec<u8>, xs: &[Option<i64>]) {
        let mut last = 0;
        for x in xs {
            match x {
                None => var(out, 0),
                Some(v) => {
                    let d = v - last;
                    last = *v;
                    var(out, (((d << 1) ^ (d >> 63)) as u64) + 1);
                }
            }
        }
    }
    let mut b = Vec::new();
    var(&mut b, 2);
    col(&mut b, &[Some(1_700_000_000_000), Some(1_700_000_001_000)]); // t
    col(&mut b, &[Some(40), Some(42)]); // speed
    col(&mut b, &[Some(4000), None]); // rpm
    col(&mut b, &[Some(20), Some(22)]); // throttle
    col(&mut b, &[Some(3), Some(3)]); // gear
    col(&mut b, &[Some(0), Some(1)]); // brake
    col(&mut b, &[Some(80), Some(80)]); // fuel
    col(&mut b, &[Some(12_345_100), Some(12_345_200)]); // odo
    col(&mut b, &[Some(95_000_000), None]); // lat
    col(&mut b, &[Some(767_000_000), None]); // lon
    col(&mut b, &[Some(120), None]); // alt
    col(&mut b, &[Some(13), Some(13)]); // battery
    col(&mut b, &[None, None]); // temp
    let mut out = blob::MAGIC.to_vec();
    let mut z = DeflateEncoder::new(&mut out, Compression::default());
    z.write_all(&b).unwrap();
    z.finish().unwrap();
    out
}

#[tokio::test]
async fn signing_in_twice_reaches_the_same_account() {
    let a = app().await;
    let (t1, v1) = a.sign_in("g-1").await;
    let (_t2, v2) = a.sign_in("g-1").await;
    assert_eq!(v1["created"], true);
    assert_eq!(v2["created"], false);
    assert_eq!(v1["user"]["id"], v2["user"]["id"]);
    assert_eq!(v1["user"]["display_name"], "Asha");
    let me: Value = a.req(reqwest::Method::GET, "/me", &t1).send().await.unwrap().json().await.unwrap();
    assert_eq!(me["email"], "g-1@example.com");
}

#[tokio::test]
async fn bad_google_tokens_are_refused() {
    let a = app().await;
    let n = a.nonce().await;
    let wrong_aud = id_token("g", "g@example.com", &n, "someone-else", now_s() + 600);
    assert_eq!(a.sign_in_raw(&wrong_aud, &n).await.status(), StatusCode::UNAUTHORIZED);
    let expired = id_token("g", "g@example.com", &n, CLIENT_ID, now_s() - 600);
    assert_eq!(a.sign_in_raw(&expired, &n).await.status(), StatusCode::UNAUTHORIZED);
    let other_nonce = id_token("g", "g@example.com", "another", CLIENT_ID, now_s() + 600);
    assert_eq!(a.sign_in_raw(&other_nonce, &n).await.status(), StatusCode::UNAUTHORIZED);
    let forged_nonce = id_token("g", "g@example.com", "forged", CLIENT_ID, now_s() + 600);
    assert_eq!(a.sign_in_raw(&forged_nonce, "forged").await.status(), StatusCode::UNAUTHORIZED);
    // A good token works once, and replaying it fails.
    let good = id_token("g", "g@example.com", &n, CLIENT_ID, now_s() + 600);
    assert_eq!(a.sign_in_raw(&good, &n).await.status(), StatusCode::OK);
    assert_eq!(a.sign_in_raw(&good, &n).await.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn no_reply_may_be_cached() {
    let a = app().await;
    let (t, _) = a.sign_in("g-1").await;
    for r in [a.req(reqwest::Method::GET, "/me", &t), a.req(reqwest::Method::GET, "/changes?since=0", &t), a.req(reqwest::Method::GET, "/me", "nonsense")] {
        assert_eq!(r.send().await.unwrap().headers()["cache-control"], "no-store");
    }
}

#[tokio::test]
async fn requests_need_a_live_token() {
    let a = app().await;
    assert_eq!(a.req(reqwest::Method::GET, "/me", "nonsense").send().await.unwrap().status(), StatusCode::UNAUTHORIZED);
    let (t, _) = a.sign_in("g-1").await;
    assert_eq!(a.req(reqwest::Method::POST, "/auth/logout", &t).send().await.unwrap().status(), StatusCode::NO_CONTENT);
    assert_eq!(a.req(reqwest::Method::GET, "/me", &t).send().await.unwrap().status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn a_refreshed_token_leaves_the_old_one_working_briefly() {
    let a = app().await;
    let (old, _) = a.sign_in("g-1").await;
    let r: Value = a.req(reqwest::Method::POST, "/auth/refresh", &old).send().await.unwrap().json().await.unwrap();
    let new = r["token"].as_str().unwrap();
    assert_eq!(a.req(reqwest::Method::GET, "/me", new).send().await.unwrap().status(), StatusCode::OK);
    assert_eq!(a.req(reqwest::Method::GET, "/me", &old).send().await.unwrap().status(), StatusCode::OK);
    let (left,): (f64,) = sqlx::query_as("SELECT extract(epoch FROM max(expires_at) - now())::float8 FROM sessions WHERE replaced").fetch_one(&a.db).await.unwrap();
    assert!(left < 24.0 * 3600.0 + 1.0, "the old token must not stay alive past the grace period");
    sqlx::query("UPDATE sessions SET expires_at = now() - interval '1 second' WHERE replaced").execute(&a.db).await.unwrap();
    assert_eq!(a.req(reqwest::Method::GET, "/me", &old).send().await.unwrap().status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn a_replaced_token_cannot_refresh_again() {
    let a = app().await;
    let (old, _) = a.sign_in("g-1").await;
    let refresh = |t: String| {
        let req = a.req(reqwest::Method::POST, "/auth/refresh", &t);
        async move { req.send().await.unwrap() }
    };
    let r = refresh(old.clone()).await;
    assert_eq!(r.status(), StatusCode::OK);
    let new = r.json::<Value>().await.unwrap()["token"].as_str().unwrap().to_owned();
    // Still good for ordinary calls during the grace period, but it can't mint another token.
    assert_eq!(a.req(reqwest::Method::GET, "/me", &old).send().await.unwrap().status(), StatusCode::OK);
    assert_eq!(refresh(old.clone()).await.status(), StatusCode::UNAUTHORIZED);
    let (live,): (i64,) = sqlx::query_as("SELECT count(*) FROM sessions WHERE NOT replaced").fetch_one(&a.db).await.unwrap();
    assert_eq!(live, 1, "the failed refresh must not leave a new session behind");
    // The new token refreshes as usual.
    assert_eq!(refresh(new).await.status(), StatusCode::OK);
}

#[tokio::test]
async fn a_busy_upload_slot_says_come_back_later() {
    let a = app().await;
    let (phone, me) = a.sign_in("g-busy").await;
    let me = Uuid::parse_str(me["user"]["id"].as_str().unwrap()).unwrap();
    let (other, _) = a.sign_in("g-other").await;
    let (mine, theirs) = (Uuid::new_v4(), Uuid::new_v4());
    assert_eq!(a.put_ride(&phone, mine, 1, 12.5).await.status(), StatusCode::OK);
    assert_eq!(a.put_ride(&other, theirs, 1, 8.0).await.status(), StatusCode::OK);
    let upload = |t: &str, id: Uuid| a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), t).body(sample_blob()).send();
    let busy = |r: &reqwest::Response| r.status() == StatusCode::SERVICE_UNAVAILABLE && r.headers().get("retry-after").is_some_and(|v| v == "30");

    // This rider already has an upload in flight: a second waits its turn, and nobody else is held up.
    let held = a.state.uploads.claim(me).unwrap();
    let r = upload(&phone, mine).await.unwrap();
    assert!(busy(&r), "got {}", r.status());
    assert_eq!(r.json::<Value>().await.unwrap()["error"], "busy");
    drop(held);
    assert_eq!(upload(&phone, mine).await.unwrap().status(), StatusCode::OK);

    // Someone else holds the decoding slot for too long: come back later, not an endless wait.
    let slot = a.state.decoding.acquire().await.unwrap();
    let r = upload(&other, theirs).await.unwrap();
    assert!(busy(&r), "got {}", r.status());
    drop(slot);
    assert_eq!(upload(&other, theirs).await.unwrap().status(), StatusCode::OK);
    let (scores,): (i64,) = sqlx::query_as("SELECT count(*) FROM ride_scores").fetch_one(&a.db).await.unwrap();
    assert_eq!(scores, 2, "both rides are scored once their upload goes through");
}

#[tokio::test]
async fn ride_details_and_items_count_toward_the_quota() {
    let a = app().await;
    let (t, me) = a.sign_in("g-quota").await;
    let me = Uuid::parse_str(me["user"]["id"].as_str().unwrap()).unwrap();
    let used = || async { sqlx::query_as::<_, (i64,)>("SELECT storage_bytes FROM users WHERE id = $1").bind(me).fetch_one(&a.db).await.unwrap().0 };
    // What the rider's rows really take, worked out from scratch.
    let real = || async {
        sqlx::query_as::<_, (i64,)>(
            "SELECT (SELECT coalesce(sum(record_bytes + samples_bytes), 0) FROM rides WHERE user_id = $1)::bigint
                  + (SELECT coalesce(sum(record_bytes), 0) FROM items WHERE user_id = $1)::bigint",
        )
        .bind(me)
        .fetch_one(&a.db)
        .await
        .unwrap()
        .0
    };
    let item = |id: Uuid, rev: i64, note: &str| a.req(reqwest::Method::PUT, &format!("/items/fill_up/{id}"), &t).json(&json!({"rev": rev, "body": {"litres": 9.5, "note": note}})).send();
    let del = |path: String| a.req(reqwest::Method::DELETE, &path, &t).send();

    let (ride, fuel) = (Uuid::new_v4(), Uuid::new_v4());
    assert_eq!(a.put_ride(&t, ride, 1, 12.5).await.status(), StatusCode::OK);
    let after_ride = used().await;
    assert!(after_ride > 256, "a ride's details take space: {after_ride}");
    assert_eq!(item(fuel, 1, &"x".repeat(4000)).await.unwrap().status(), StatusCode::OK);
    assert!(used().await > after_ride + 4000);
    assert_eq!(a.req(reqwest::Method::PUT, &format!("/rides/{ride}/samples?rev=1"), &t).body(sample_blob()).send().await.unwrap().status(), StatusCode::OK);
    assert_eq!(used().await, real().await);
    assert_eq!(del(format!("/items/fill_up/{fuel}")).await.unwrap().status(), StatusCode::NO_CONTENT);
    assert_eq!(used().await, real().await);
    assert_eq!(del(format!("/rides/{ride}")).await.unwrap().status(), StatusCode::NO_CONTENT);
    assert_eq!(used().await, real().await);
    assert_eq!(used().await, 258 + 256, "two deleted rows are left: a ride marker keeps its empty details, an item marker keeps nothing");

    // Nearly full: anything new is refused with the answer the app shows as "Your backup is full", and nothing is kept.
    let kept = Uuid::new_v4();
    assert_eq!(a.put_ride(&t, kept, 1, 3.0).await.status(), StatusCode::OK);
    sqlx::query("UPDATE users SET storage_bytes = 512 * 1024 * 1024 - 10 WHERE id = $1").bind(me).execute(&a.db).await.unwrap();
    let full = |r: reqwest::Response| async move { r.status() == StatusCode::INSUFFICIENT_STORAGE && r.json::<Value>().await.unwrap()["error"] == "quota" };
    assert!(full(a.put_ride(&t, Uuid::new_v4(), 1, 5.0).await).await);
    assert!(full(item(Uuid::new_v4(), 1, "hi").await.unwrap()).await);
    let (rides, items): (i64, i64) = sqlx::query_as("SELECT (SELECT count(*) FROM rides WHERE user_id = $1), (SELECT count(*) FROM items WHERE user_id = $1)").bind(me).fetch_one(&a.db).await.unwrap();
    assert_eq!((rides, items), (2, 1));
    // Deletes always go through, or a full backup could never be cleared. Markers for rows never seen run a
    // little past the quota, and once that's used up none are kept.
    let gone = |r: reqwest::Response| r.status() == StatusCode::NO_CONTENT;
    assert!(gone(del(format!("/rides/{}", Uuid::new_v4())).await.unwrap()));
    assert!(gone(del(format!("/items/parking_spot/{}", Uuid::new_v4())).await.unwrap()));
    assert_eq!(used().await, 512 * 1024 * 1024 - 10 + 258 + 256);
    sqlx::query("UPDATE users SET storage_bytes = 513 * 1024 * 1024 WHERE id = $1").bind(me).execute(&a.db).await.unwrap();
    assert!(gone(del(format!("/rides/{}", Uuid::new_v4())).await.unwrap()));
    assert!(gone(del(format!("/items/parking_spot/{}", Uuid::new_v4())).await.unwrap()));
    assert_eq!(used().await, 513 * 1024 * 1024, "no marker kept past the headroom");
    // An edit that doesn't grow, and a delete that frees space, still go through.
    assert_eq!(a.put_ride(&t, kept, 2, 3.0).await.status(), StatusCode::OK);
    assert_eq!(del(format!("/rides/{kept}")).await.unwrap().status(), StatusCode::NO_CONTENT);
}

#[tokio::test]
async fn reinstalling_brings_back_rides_and_samples() {
    let a = app().await;
    let blob = sample_blob();
    let id = Uuid::new_v4();
    let (phone, _) = a.sign_in("g-1").await;
    assert_eq!(a.put_ride(&phone, id, 1, 12.5).await.status(), StatusCode::OK);
    let up = a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &phone).body(blob.clone()).send().await.unwrap();
    assert_eq!(up.status(), StatusCode::OK);
    let fuel = Uuid::new_v4();
    let r = a.req(reqwest::Method::PUT, &format!("/items/fill_up/{fuel}"), &phone).json(&json!({"rev": 1, "body": {"litres": 9.5}})).send().await.unwrap();
    assert_eq!(r.status(), StatusCode::OK);

    // A fresh install signs in with nothing local.
    let (fresh, _) = a.sign_in("g-1").await;
    let c = a.changes(&fresh, 0).await;
    assert_eq!(c["rides"][0]["uuid"], id.to_string());
    assert_eq!(c["rides"][0]["distance_km"], 12.5);
    assert_eq!(c["rides"][0]["meta"]["max_speed_kmh"], 88);
    assert_eq!(c["rides"][0]["samples_rev"], 1);
    assert_eq!(c["items"][0]["body"]["litres"], 9.5);
    let got = a.req(reqwest::Method::GET, &format!("/rides/{id}/samples"), &fresh).send().await.unwrap().bytes().await.unwrap();
    assert_eq!(got.as_ref(), blob.as_slice());
    assert_eq!(blob::decode(&got).unwrap()[1].odo_km, Some(12345.2));
}

#[tokio::test]
async fn higher_rev_wins_and_retries_are_harmless() {
    let a = app().await;
    let id = Uuid::new_v4();
    let (t, _) = a.sign_in("g-1").await;
    a.put_ride(&t, id, 2, 20.0).await;
    let stale: Value = a.put_ride(&t, id, 1, 1.0).await.json().await.unwrap();
    assert_eq!(stale["applied"], false);
    let retry: Value = a.put_ride(&t, id, 2, 20.0).await.json().await.unwrap();
    assert_eq!(retry["applied"], false);
    assert_eq!(a.changes(&t, 0).await["rides"][0]["distance_km"], 20.0);
    let cursor = a.changes(&t, 0).await["cursor"].as_i64().unwrap();
    assert!(a.changes(&t, cursor).await["rides"].as_array().unwrap().is_empty(), "a retry must not show up as a change");
    let newer: Value = a.put_ride(&t, id, 3, 30.0).await.json().await.unwrap();
    assert_eq!(newer["applied"], true);
    assert_eq!(a.changes(&t, cursor).await["rides"][0]["distance_km"], 30.0);
}

#[tokio::test]
async fn a_deleted_ride_stays_deleted() {
    let a = app().await;
    let id = Uuid::new_v4();
    let (t, _) = a.sign_in("g-1").await;
    a.put_ride(&t, id, 1, 5.0).await;
    a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &t).body(sample_blob()).send().await.unwrap();
    assert_eq!(a.req(reqwest::Method::DELETE, &format!("/rides/{id}"), &t).send().await.unwrap().status(), StatusCode::NO_CONTENT);
    assert_eq!(a.put_ride(&t, id, 99, 5.0).await.status(), StatusCode::CONFLICT, "an older phone can't bring it back");
    let c = a.changes(&t, 0).await;
    assert_eq!(c["rides"][0]["deleted"], true);
    assert_eq!(a.req(reqwest::Method::GET, &format!("/rides/{id}/samples"), &t).send().await.unwrap().status(), StatusCode::NOT_FOUND);
    let (bytes,): (i64,) = sqlx::query_as("SELECT storage_bytes FROM users").fetch_one(&a.db).await.unwrap();
    assert_eq!(bytes, 258, "only the marker's fixed cost is left");
    // Deleted before its first upload arrived, then the upload turns up.
    let late = Uuid::new_v4();
    a.req(reqwest::Method::DELETE, &format!("/rides/{late}"), &t).send().await.unwrap();
    assert_eq!(a.put_ride(&t, late, 1, 5.0).await.status(), StatusCode::CONFLICT);
}

#[tokio::test]
async fn demo_rides_and_broken_blobs_are_refused() {
    let a = app().await;
    let id = Uuid::new_v4();
    let (t, _) = a.sign_in("g-1").await;
    let demo = a.req(reqwest::Method::PUT, &format!("/rides/{id}"), &t).json(&json!({"rev": 1, "origin": "demo", "start_ms": 0, "end_ms": 1, "duration_s": 1, "distance_km": 1.0})).send().await.unwrap();
    assert_eq!(demo.status(), StatusCode::BAD_REQUEST);
    a.put_ride(&t, id, 1, 5.0).await;
    let bad = a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &t).body(b"TGS1 not deflate".to_vec()).send().await.unwrap();
    assert_eq!(bad.status(), StatusCode::BAD_REQUEST);
    let early = a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=2"), &t).body(sample_blob()).send().await.unwrap();
    assert_eq!(early.status(), StatusCode::CONFLICT);
}

#[tokio::test]
async fn one_rider_cannot_touch_anothers_data() {
    let a = app().await;
    let id = Uuid::new_v4();
    let (asha, _) = a.sign_in("asha").await;
    let (bala, _) = a.sign_in("bala").await;
    a.put_ride(&asha, id, 1, 5.0).await;
    a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &asha).body(sample_blob()).send().await.unwrap();
    assert_eq!(a.req(reqwest::Method::GET, &format!("/rides/{id}/samples"), &bala).send().await.unwrap().status(), StatusCode::NOT_FOUND);
    assert!(a.changes(&bala, 0).await["rides"].as_array().unwrap().is_empty());
    // The same ride ID under another account is that account's own row.
    a.put_ride(&bala, id, 5, 99.0).await;
    a.req(reqwest::Method::DELETE, &format!("/rides/{id}"), &bala).send().await.unwrap();
    assert_eq!(a.changes(&asha, 0).await["rides"][0]["distance_km"], 5.0);
    assert_eq!(a.req(reqwest::Method::GET, &format!("/rides/{id}/samples"), &asha).send().await.unwrap().status(), StatusCode::OK);
}

#[tokio::test]
async fn the_database_holds_no_readable_blob_or_email() {
    let a = app().await;
    let id = Uuid::new_v4();
    let blob = sample_blob();
    let (t, _) = a.sign_in("g-1").await;
    a.put_ride(&t, id, 1, 5.0).await;
    a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &t).body(blob.clone()).send().await.unwrap();
    let spot = Uuid::new_v4();
    a.req(reqwest::Method::PUT, &format!("/items/parking_spot/{spot}"), &t).json(&json!({"rev": 1, "body": {"lat": 9.5}})).send().await.unwrap();
    let (sealed,): (Vec<u8>,) = sqlx::query_as("SELECT samples_enc FROM rides").fetch_one(&a.db).await.unwrap();
    assert!(!sealed.windows(blob.len()).any(|w| w == blob.as_slice()));
    assert!(!sealed.windows(4).any(|w| w == blob::MAGIC));
    let (email,): (Vec<u8>,) = sqlx::query_as("SELECT email_enc FROM users").fetch_one(&a.db).await.unwrap();
    assert!(!String::from_utf8_lossy(&email).contains("example.com"));
    let (item,): (Vec<u8>,) = sqlx::query_as("SELECT body_enc FROM items").fetch_one(&a.db).await.unwrap();
    assert!(!String::from_utf8_lossy(&item).contains("lat"));
}

#[tokio::test]
async fn deleting_the_account_removes_every_row() {
    let a = app().await;
    let id = Uuid::new_v4();
    let (t, _) = a.sign_in("g-1").await;
    a.put_ride(&t, id, 1, 5.0).await;
    a.req(reqwest::Method::PUT, &format!("/items/fill_up/{}", Uuid::new_v4()), &t).json(&json!({"rev": 1, "body": {"litres": 1}})).send().await.unwrap();
    assert_eq!(a.req(reqwest::Method::DELETE, "/me", &t).send().await.unwrap().status(), StatusCode::NO_CONTENT);
    assert_eq!(a.req(reqwest::Method::GET, "/me", &t).send().await.unwrap().status(), StatusCode::UNAUTHORIZED);
    for table in ["users", "identities", "sessions", "rides", "items"] {
        let (n,): (i64,) = sqlx::query_as(&format!("SELECT count(*) FROM {table}")).fetch_one(&a.db).await.unwrap();
        assert_eq!(n, 0, "{table} still has rows");
    }
    // Signing in again starts a new, empty account.
    let (_, v) = a.sign_in("g-1").await;
    assert_eq!(v["created"], true);
}

#[tokio::test]
async fn changes_page_without_skipping_anything() {
    let a = app().await;
    let (t, _) = a.sign_in("g-1").await;
    let mut want = Vec::new();
    for i in 0..7 {
        let id = Uuid::new_v4();
        want.push(id.to_string());
        a.put_ride(&t, id, 1, i as f64).await;
        a.req(reqwest::Method::PUT, &format!("/items/fill_up/{}", Uuid::new_v4()), &t).json(&json!({"rev": 1, "body": {"n": i}})).send().await.unwrap();
    }
    let (mut since, mut rides, mut items) = (0, Vec::new(), 0);
    loop {
        let c: Value = a.req(reqwest::Method::GET, &format!("/changes?since={since}&limit=3"), &t).send().await.unwrap().json().await.unwrap();
        rides.extend(c["rides"].as_array().unwrap().iter().map(|r| r["uuid"].as_str().unwrap().to_owned()));
        items += c["items"].as_array().unwrap().len();
        since = c["cursor"].as_i64().unwrap();
        if c["more"] == false {
            break;
        }
    }
    assert_eq!(rides, want);
    assert_eq!(items, 7);
}

#[test]
fn the_shared_test_vector_decodes_as_documented() {
    let xs = blob::decode(include_bytes!("../spec/vectors/ride-1.tgs")).unwrap();
    assert_eq!(xs.len(), 3);
    assert_eq!(xs[1].t_ms, 1_700_000_001_000);
    assert_eq!(xs[1].speed_kmh, Some(42));
    assert_eq!(xs[1].rpm, None);
    assert_eq!(xs[1].brake, Some(true));
    assert_eq!(xs[1].odo_km, Some(12345.2));
    assert_eq!(xs[0].lat, Some(9.5));
    assert_eq!(xs[2].speed_kmh, None);
    assert_eq!(xs[2].engine_temp_raw, Some(90));
}

/// One simulated second: (speed, rpm, throttle, gear, brake).
type Sec = (i64, i64, i64, i64, i64);

fn blob_of(secs: &[Sec]) -> Vec<u8> {
    fn var(out: &mut Vec<u8>, mut v: u64) {
        while v >= 0x80 {
            out.push((v as u8) | 0x80);
            v >>= 7;
        }
        out.push(v as u8);
    }
    fn col(out: &mut Vec<u8>, xs: impl Iterator<Item = i64>) {
        let mut last = 0;
        for v in xs {
            let d = v - last;
            last = v;
            var(out, (((d << 1) ^ (d >> 63)) as u64) + 1);
        }
    }
    let mut b = Vec::new();
    var(&mut b, secs.len() as u64);
    col(&mut b, (0..secs.len() as i64).map(|i| 1_700_000_000_000 + i * 1000));
    col(&mut b, secs.iter().map(|s| s.0));
    col(&mut b, secs.iter().map(|s| s.1));
    col(&mut b, secs.iter().map(|s| s.2));
    col(&mut b, secs.iter().map(|s| s.3));
    col(&mut b, secs.iter().map(|s| s.4));
    for _ in 0..7 {
        for _ in secs {
            var(&mut b, 0);
        }
    }
    let mut out = blob::MAGIC.to_vec();
    let mut z = DeflateEncoder::new(&mut out, Compression::default());
    z.write_all(&b).unwrap();
    z.finish().unwrap();
    out
}

/// A cruise at `kmh`, with a little wander, and the same gentle slow-downs whatever the speed.
fn cruise(kmh: i64, rpm: i64, throttle: i64, minutes: usize) -> Vec<Sec> {
    let mut out = Vec::new();
    for i in 0..minutes * 60 {
        out.push(if i % 120 < 110 {
            (kmh + (i as i64 % 7 == 0) as i64, rpm, throttle, 6, 0)
        } else {
            (kmh - (i % 120 - 109) as i64 * 2, rpm - 200, 0, 6, 0)
        });
    }
    out
}

fn overall(secs: &[Sec]) -> i32 {
    let m = score::metrics(&blob::decode(&blob_of(secs)).unwrap(), &score::limits("rtr310"));
    let parts = serde_json::json!({"eco": m.eco, "smooth": m.smooth, "throttle": m.throttle, "steady": m.steady, "anticipation": m.anticipation,
        "stop_smooth": m.stop_smooth, "engine_braking": m.engine_braking, "gear_fit": m.gear_fit, "shifts": m.shifts});
    score::overall(&[(parts, m.moving_s)], 0, 100.0).unwrap().0
}

#[test]
fn the_server_scores_a_ride_exactly_as_the_app_does() {
    let samples = blob::decode(include_bytes!("../spec/vectors/score-1.tgs")).unwrap();
    let want: Value = serde_json::from_str(include_str!("../spec/vectors/score-1.json")).unwrap();
    let m = score::metrics(&samples, &score::limits("rtr310"));
    let got = json!({"moving_s": m.moving_s, "hard_brakes": m.hard_brakes, "smooth": m.smooth, "throttle": m.throttle, "anticipation": m.anticipation,
        "steady": m.steady, "gear_fit": m.gear_fit, "eco": m.eco_share, "stop_smooth": m.stop_smooth, "grip": m.grip});
    assert_eq!(got, want);
    assert!(m.engine_braking.is_some() && m.shifts.is_some(), "the vector should exercise the server-only parts too");
}

/// The efficiency score's own parts and the overall, which the app now works out on the phone too:
/// `score-1.efficiency.json` holds both sides to these figures. Set WRITE_SCORE_VECTOR to rewrite it.
#[test]
fn the_efficiency_score_of_the_shared_ride_is_pinned() {
    let samples = blob::decode(include_bytes!("../spec/vectors/score-1.tgs")).unwrap();
    let m = score::metrics(&samples, &score::limits("rtr310"));
    let parts = json!({"eco": m.eco, "smooth": m.smooth, "throttle": m.throttle, "steady": m.steady, "anticipation": m.anticipation,
        "stop_smooth": m.stop_smooth, "engine_braking": m.engine_braking, "gear_fit": m.gear_fit, "shifts": m.shifts});
    // Five of the same ride at 70 km each: past the 300 km and 5 ride thresholds, with the brake penalty in play.
    let five: Vec<(Value, i64)> = (0..5).map(|_| (parts.clone(), m.moving_s)).collect();
    let (overall, _) = score::overall(&five, 5 * i64::from(m.hard_brakes), 350.0).unwrap();
    let got = json!({"moving_s": m.moving_s, "hard_brakes": m.hard_brakes, "parts": parts, "five_rides_350_km": overall});
    let path = concat!(env!("CARGO_MANIFEST_DIR"), "/spec/vectors/score-1.efficiency.json");
    if std::env::var("WRITE_SCORE_VECTOR").is_ok() {
        std::fs::write(path, serde_json::to_string_pretty(&got).unwrap() + "\n").unwrap();
    }
    let want: Value = serde_json::from_str(&std::fs::read_to_string(path).unwrap()).unwrap();
    assert_eq!(got, want);
}

/// The RTR 310's throttle sensor reads 5 to 7 % with the grip shut, never 0. The vector ride uses 0; the same
/// ride as the real sensor reports it must score the same.
#[test]
fn the_sensor_idle_reading_counts_as_a_shut_throttle() {
    let zero = blob::decode(include_bytes!("../spec/vectors/score-1.tgs")).unwrap();
    let mut real = zero.clone();
    for s in &mut real {
        if s.throttle_pct == Some(0) {
            s.throttle_pct = Some(6);
        }
    }
    let (a, b) = (score::metrics(&zero, &score::limits("rtr310")), score::metrics(&real, &score::limits("rtr310")));
    assert!(a.anticipation.is_some_and(|v| v > 0));
    assert_eq!(b.anticipation, a.anticipation);
    assert_eq!(b.engine_braking, a.engine_braking);
    assert_eq!(b.eco_share, a.eco_share);
}

/// Stops in town, firm but ordinary, cost nothing; only 0.5 g and more counts as hard. The app's test has the same figures.
#[test]
fn only_hard_stops_count_against_a_rider() {
    // A minute at 50 km/h, then a stop that loses `step` km/h a second, ten times over.
    let hard = |step: i64| {
        let mut secs: Vec<Sec> = Vec::new();
        for _ in 0..10 {
            secs.extend((0..60).map(|_| (50, 5_000, 25, 4, 0)));
            secs.extend((1..=5).map(|s| ((50 - s * step).max(0), 2_000, 0, 2, 1)));
        }
        score::metrics(&blob::decode(&blob_of(&secs)).unwrap(), &score::limits("rtr310")).hard_brakes
    };
    assert_eq!(hard(12), 0); // 0.34 g
    assert_eq!(hard(16), 0); // 0.45 g
    assert_eq!(hard(18), 10); // 0.51 g
}

/// Holding one speed and then another is steady riding; drifting up and down isn't. The app's test has the same figures.
#[test]
fn a_new_cruising_speed_is_still_a_steady_cruise() {
    let steady = |kmh: &dyn Fn(i64) -> i64| {
        let secs: Vec<Sec> = (0..600).map(|s| (kmh(s), 5_000, 25, 6, 0)).collect();
        score::metrics(&blob::decode(&blob_of(&secs)).unwrap(), &score::limits("rtr310")).steady
    };
    assert_eq!(steady(&|_| 60), Some(100));
    assert_eq!(steady(&|s| if s < 300 { 60 } else { 70 }), Some(96));
    assert_eq!(steady(&|s| if s < 300 { 60 } else { 90 }), Some(90));
    // Between 60 and 80 and back, once a minute and once in two.
    assert_eq!(steady(&|s| 60 + 20 * (s % 60 - 30).abs() / 30), Some(43));
    assert_eq!(steady(&|s| 60 + 20 * (s % 120 - 60).abs() / 60), Some(57));
}

#[test]
fn fast_riding_costs_points_only_through_fuel() {
    let (at80, at100, at150) = (overall(&cruise(80, 5_000, 30, 30)), overall(&cruise(100, 6_000, 35, 30)), overall(&cruise(150, 9_000, 85, 30)));
    assert!(at150 < at100 && at100 < at80, "{at80} {at100} {at150}");
    assert!(at100 >= 70, "a steady highway cruise shouldn't be punished hard: {at100}");
    assert!(at150 >= 40, "there's no speed penalty beyond what the revs and throttle cost: {at150}");
}

#[test]
fn slowing_on_the_engine_beats_coasting_with_the_clutch_in() {
    let slow = |rpm| {
        let mut out = vec![(60, 4_000, 20, 4, 0); 60];
        for _ in 0..12 {
            out.extend((0..10).map(|i| (60 - i * 3, rpm, 0, 4, 0)));
            out.extend((0..10).map(|i| (33 + i * 3, 4_000, 30, 4, 0)));
        }
        out
    };
    let part = |secs: &[Sec]| score::metrics(&blob::decode(&blob_of(secs)).unwrap(), &score::limits("rtr310")).engine_braking.unwrap();
    assert_eq!(part(&slow(3_500)), 100);
    assert_eq!(part(&slow(1_200)), 0);
}

#[tokio::test]
async fn the_score_waits_for_enough_riding_and_stays_private() {
    let a = app().await;
    let (t, _) = a.sign_in("g-1").await;
    let (other, _) = a.sign_in("g-2").await;
    let blob = blob_of(&cruise(80, 5_000, 30, 30));
    let start = now_s() * 1000 - 86_400_000;
    let mut last = Uuid::nil();
    for i in 0..4 {
        last = Uuid::new_v4();
        let r = a.req(reqwest::Method::PUT, &format!("/rides/{last}"), &t)
            .json(&json!({"rev": 1, "origin": "bike", "start_ms": start + i, "end_ms": start + i + 1_800_000, "duration_s": 1800, "distance_km": 70.0, "meta": {"model": "rtr310"}}))
            .send().await.unwrap();
        assert_eq!(r.status(), StatusCode::OK);
        let r = a.req(reqwest::Method::PUT, &format!("/rides/{last}/samples?rev=1"), &t).body(blob.clone()).send().await.unwrap();
        assert_eq!(r.status(), StatusCode::OK);
        let s: Value = a.req(reqwest::Method::GET, "/me/score", &t).send().await.unwrap().json().await.unwrap();
        let bike = &s["bikes"][0];
        assert_eq!(bike["rides"], i + 1);
        assert!(bike["score"].is_null(), "under 300 km and 5 rides: {bike}");
    }
    // The fifth ride crosses both lines.
    let id = Uuid::new_v4();
    a.req(reqwest::Method::PUT, &format!("/rides/{id}"), &t)
        .json(&json!({"rev": 1, "origin": "bike", "start_ms": start + 9, "end_ms": start + 1_800_009, "duration_s": 1800, "distance_km": 70.0, "meta": {"model": "rtr310"}}))
        .send().await.unwrap();
    a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &t).body(blob.clone()).send().await.unwrap();
    let s: Value = a.req(reqwest::Method::GET, "/me/score", &t).send().await.unwrap().json().await.unwrap();
    let bike = &s["bikes"][0];
    assert_eq!(bike["provisional"], false);
    assert!(bike["score"].as_i64().unwrap() > 50, "{bike}");
    assert!(bike["parts"]["eco"].as_i64().is_some(), "{bike}");

    let o: Value = a.req(reqwest::Method::GET, "/me/score", &other).send().await.unwrap().json().await.unwrap();
    assert_eq!(o["bikes"], json!([]));

    // Rides scored by an older formula are scored again when the server starts.
    sqlx::query("UPDATE ride_scores SET formula = formula - 1, parts = jsonb_set(parts, '{steady}', '1')").execute(&a.db).await.unwrap();
    let old: Value = a.req(reqwest::Method::GET, "/me/score", &t).send().await.unwrap().json().await.unwrap();
    assert_eq!(old["bikes"][0]["parts"]["steady"], 1);
    score::spawn_backfill(a.db.clone(), Crypto::new(&[7u8; 32]));
    for _ in 0..100 {
        let (stale,): (i64,) = sqlx::query_as("SELECT count(*) FROM ride_scores WHERE formula <> $1").bind(score::FORMULA).fetch_one(&a.db).await.unwrap();
        if stale == 0 {
            break;
        }
        tokio::time::sleep(std::time::Duration::from_millis(50)).await;
    }
    let again: Value = a.req(reqwest::Method::GET, "/me/score", &t).send().await.unwrap().json().await.unwrap();
    assert_eq!(again, s);

    // Deleting a ride takes it out, and the score goes back to waiting.
    a.req(reqwest::Method::DELETE, &format!("/rides/{last}"), &t).send().await.unwrap();
    let s: Value = a.req(reqwest::Method::GET, "/me/score", &t).send().await.unwrap().json().await.unwrap();
    assert_eq!(s["bikes"][0]["rides"], 4);
    assert!(s["bikes"][0]["score"].is_null());
}

#[tokio::test]
async fn a_compressed_bomb_is_refused_before_it_can_fill_the_container() {
    let a = app().await;
    let (t, _) = a.sign_in("g-1").await;
    let id = Uuid::new_v4();
    assert_eq!(a.put_ride(&t, id, 1, 1.0).await.status(), StatusCode::OK);
    let mut bomb = blob::MAGIC.to_vec();
    let mut z = DeflateEncoder::new(&mut bomb, Compression::best());
    z.write_all(&vec![0u8; 64 * 1024 * 1024]).unwrap();
    z.finish().unwrap();
    let r = a.req(reqwest::Method::PUT, &format!("/rides/{id}/samples?rev=1"), &t).body(bomb).send().await.unwrap();
    assert_eq!(r.status(), StatusCode::BAD_REQUEST);
}

impl App {
    async fn call(&self, m: Method, path: &str, token: &str, body: Option<Value>) -> (StatusCode, Value) {
        let mut r = self.req(m, path, token);
        if let Some(b) = body {
            r = r.json(&b);
        }
        let r = r.send().await.unwrap();
        let status = r.status();
        (status, r.json().await.unwrap_or(Value::Null))
    }

    async fn ok(&self, m: Method, path: &str, token: &str, body: Option<Value>) -> Value {
        let (status, v) = self.call(m.clone(), path, token, body).await;
        assert!(status.is_success(), "{m} {path}: {status} {v}");
        v
    }

    /// Signs in and returns the token and user id.
    async fn rider(&self, sub: &str) -> (String, String) {
        let (t, v) = self.sign_in(sub).await;
        (t, v["user"]["id"].as_str().unwrap().to_owned())
    }

    /// A group with `owner` and everyone else joined through a share link.
    async fn group_of(&self, owner: &str, others: &[&str]) -> String {
        let g = self.ok(Method::POST, "/groups", owner, Some(json!({"title": "Sunday Riders", "description": "Slow and steady"}))).await;
        let id = g["id"].as_str().unwrap().to_owned();
        let link = self.ok(Method::POST, &format!("/groups/{id}/link"), owner, None).await;
        for t in others {
            self.ok(Method::POST, &format!("/join/{}", link["token"].as_str().unwrap()), t, None).await;
        }
        id
    }

    async fn start_session(&self, group: &str, token: &str) -> String {
        self.ok(Method::POST, &format!("/groups/{group}/sessions"), token, None).await["id"].as_str().unwrap().to_owned()
    }
}

const PNG: &[u8] = &[0x89, b'P', b'N', b'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0];

#[tokio::test]
async fn only_members_can_see_anything_of_a_group() {
    let a = app().await;
    let (owner, owner_id) = a.rider("g-owner").await;
    let (member, _) = a.rider("g-member").await;
    let (outsider, _) = a.rider("g-outsider").await;
    let group = a.group_of(&owner, &[&member]).await;
    let session = a.start_session(&group, &owner).await;
    let ride = Uuid::new_v4();
    let r = a.req(Method::PUT, &format!("/groups/{group}/avatar"), &owner).body(PNG.to_vec()).send().await.unwrap();
    assert_eq!(r.status(), StatusCode::NO_CONTENT);

    let reads = [
        (Method::GET, format!("/groups/{group}")),
        (Method::GET, format!("/groups/{group}/avatar")),
        (Method::GET, format!("/groups/{group}/leaderboard")),
        (Method::GET, format!("/groups/{group}/rides")),
        (Method::GET, format!("/groups/{group}/rides/{session}/{owner_id}/{ride}/route")),
        (Method::GET, format!("/sessions/{session}")),
        (Method::POST, format!("/sessions/{session}/join")),
        (Method::POST, format!("/groups/{group}/sessions")),
        (Method::POST, format!("/groups/{group}/leave")),
    ];
    for (m, path) in &reads {
        let (status, _) = a.call(m.clone(), path, &outsider, None).await;
        assert_eq!(status, StatusCode::NOT_FOUND, "{m} {path} as an outsider");
    }
    assert_eq!(a.ok(Method::GET, "/groups", &outsider, None).await["groups"], json!([]));

    // Members read but don't manage.
    let d = a.ok(Method::GET, &format!("/groups/{group}"), &member, None).await;
    assert_eq!(d["member_count"], 2);
    assert_eq!(d["role"], "member");
    assert_eq!(d["live_session"].as_str().unwrap(), session);
    assert!(d["members"].to_string().find("@example.com").is_none(), "emails must not reach other riders");
    let r = a.req(Method::GET, &format!("/groups/{group}/avatar"), &member).send().await.unwrap();
    assert_eq!(r.headers()["content-type"], "image/png");
    assert_eq!(r.bytes().await.unwrap().as_ref(), PNG);
    for (m, path, body) in [
        (Method::PATCH, format!("/groups/{group}"), Some(json!({"title": "Mine now"}))),
        (Method::POST, format!("/groups/{group}/link"), None),
        (Method::POST, format!("/groups/{group}/code"), None),
        (Method::DELETE, format!("/groups/{group}/members/{owner_id}"), None),
        (Method::DELETE, format!("/groups/{group}"), None),
        (Method::POST, format!("/sessions/{session}/end"), None),
    ] {
        let (status, _) = a.call(m.clone(), &path, &member, body).await;
        assert_eq!(status, StatusCode::FORBIDDEN, "{m} {path} as a member");
    }

    // A bad avatar is refused, and taking a group down hides it from everyone.
    let r = a.req(Method::PUT, &format!("/groups/{group}/avatar"), &owner).body(b"<svg onload=x>".to_vec()).send().await.unwrap();
    assert_eq!(r.status(), StatusCode::BAD_REQUEST);
    sqlx::query("UPDATE groups SET removed_at = now() WHERE id = $1").bind(Uuid::parse_str(&group).unwrap()).execute(&a.db).await.unwrap();
    assert_eq!(a.call(Method::GET, &format!("/groups/{group}"), &owner, None).await.0, StatusCode::NOT_FOUND);
    assert_eq!(a.ok(Method::GET, "/groups", &member, None).await["groups"], json!([]));
}

#[tokio::test]
async fn a_share_link_joins_a_group_until_it_is_revoked() {
    let a = app().await;
    let (owner, _) = a.rider("l-owner").await;
    let (first, _) = a.rider("l-first").await;
    let (second, _) = a.rider("l-second").await;
    let group = a.group_of(&owner, &[]).await;
    let link = a.ok(Method::POST, &format!("/groups/{group}/link"), &owner, None).await;
    let token = link["token"].as_str().unwrap();
    assert!(link["url"].as_str().unwrap().contains("/join/#"), "the token stays out of server logs");
    assert_eq!(a.ok(Method::GET, &format!("/join/{token}"), &first, None).await["title"], "Sunday Riders");
    assert_eq!(a.ok(Method::POST, &format!("/join/{token}"), &first, None).await["member_count"], 2);
    a.ok(Method::DELETE, &format!("/groups/{group}/link"), &owner, None).await;
    assert_eq!(a.call(Method::POST, &format!("/join/{token}"), &second, None).await.0, StatusCode::NOT_FOUND);
    assert_eq!(a.call(Method::GET, &format!("/join/nonsense"), &second, None).await.0, StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn a_short_code_joins_a_group_however_it_is_typed_until_it_ends() {
    let a = app().await;
    let (owner, _) = a.rider("c-owner").await;
    let group = a.group_of(&owner, &[]).await;
    let (outsider, outsider_id) = a.rider("c-outsider").await;
    assert_eq!(a.call(Method::POST, &format!("/groups/{group}/code"), &outsider, None).await.0, StatusCode::NOT_FOUND);

    let made = a.ok(Method::POST, &format!("/groups/{group}/code"), &owner, None).await;
    let code = made["code"].as_str().unwrap().to_owned();
    assert_eq!(made["hours"], 24);
    assert_eq!((code.len(), &code[3..4]), (7, "-"), "{code}");
    let bare = code.replace('-', "");

    // The database holds neither the code nor a plain hash of it, which trying them all would undo.
    for plain in [code.as_str(), bare.as_str()] {
        let (n,): (i64,) = sqlx::query_as("SELECT count(*) FROM group_links WHERE token_hash IN ($1, sha256($1))").bind(plain.as_bytes()).fetch_one(&a.db).await.unwrap();
        assert_eq!(n, 0);
    }

    let typed = [code.clone(), code.to_lowercase(), bare.clone(), format!("{}%20{}", &bare[..3], bare[3..].to_lowercase())];
    for (i, t) in typed.iter().enumerate() {
        let (rider, _) = a.rider(&format!("c-{i}")).await;
        assert_eq!(a.ok(Method::GET, &format!("/join/{t}"), &rider, None).await["title"], "Sunday Riders");
        assert_eq!(a.ok(Method::POST, &format!("/join/{t}"), &rider, None).await["member_count"], i + 2, "typed as {t}");
    }

    // Removing a rider ends the code they know, as it does a link.
    let (kicked, kicked_id) = a.rider("c-kicked").await;
    a.ok(Method::POST, &format!("/join/{code}"), &kicked, None).await;
    a.ok(Method::DELETE, &format!("/groups/{group}/members/{kicked_id}"), &owner, None).await;
    assert_eq!(a.call(Method::POST, &format!("/join/{code}"), &kicked, None).await.0, StatusCode::NOT_FOUND);

    // So do turning invites off, and a day going by.
    let new = || async { a.ok(Method::POST, &format!("/groups/{group}/code"), &owner, None).await["code"].as_str().unwrap().to_owned() };
    let off = new().await;
    a.ok(Method::DELETE, &format!("/groups/{group}/link"), &owner, None).await;
    assert_eq!(a.call(Method::POST, &format!("/join/{off}"), &outsider, None).await.0, StatusCode::NOT_FOUND);
    let old = new().await;
    sqlx::query("UPDATE group_links SET expires_at = expires_at - interval '24 hours' WHERE NOT revoked").execute(&a.db).await.unwrap();
    assert_eq!(a.call(Method::POST, &format!("/join/{old}"), &outsider, None).await.0, StatusCode::NOT_FOUND);

    // Someone the owner has blocked finds a live code dead.
    let live = new().await;
    a.ok(Method::PUT, &format!("/blocks/{outsider_id}"), &owner, None).await;
    assert_eq!(a.call(Method::POST, &format!("/join/{live}"), &outsider, None).await.0, StatusCode::NOT_FOUND);
}

#[tokio::test]
async fn guessing_codes_is_cut_off_and_links_still_work() {
    let a = app().await;
    let (owner, _) = a.rider("w-owner").await;
    let (guesser, _) = a.rider("w-guesser").await;
    let (friend, _) = a.rider("w-friend").await;
    let group = a.group_of(&owner, &[]).await;
    let code = a.ok(Method::POST, &format!("/groups/{group}/code"), &owner, None).await["code"].as_str().unwrap().to_owned();
    let link = a.ok(Method::POST, &format!("/groups/{group}/link"), &owner, None).await["token"].as_str().unwrap().to_owned();
    let wrong = if code == "222-222" { "333333" } else { "222222" };

    // Right codes don't use up tries.
    for _ in 0..30 {
        a.ok(Method::GET, &format!("/join/{code}"), &friend, None).await;
    }
    // Sent all at once, no more than the limit are looked up.
    let path = format!("/join/{wrong}");
    let sent = futures_util::future::join_all((0..40).map(|_| a.call(Method::GET, &path, &guesser, None))).await;
    assert_eq!(sent.iter().filter(|r| r.0 == StatusCode::NOT_FOUND).count(), 20);
    assert_eq!(sent.iter().filter(|r| r.0 == StatusCode::TOO_MANY_REQUESTS).count(), 20);
    // Even the right one is refused now, or the answer would give it away. Others aren't held up.
    let (status, body) = a.call(Method::POST, &format!("/join/{code}"), &guesser, None).await;
    assert_eq!((status, body["error"].as_str().unwrap()), (StatusCode::TOO_MANY_REQUESTS, "too_many_tries"));
    assert_eq!(a.ok(Method::POST, &format!("/join/{code}"), &friend, None).await["member_count"], 2);
    assert_eq!(a.ok(Method::POST, &format!("/join/{link}"), &guesser, None).await["member_count"], 3);
}

#[tokio::test]
async fn kicked_and_blocked_riders_cannot_come_back_through_a_link() {
    let a = app().await;
    let (owner, _) = a.rider("k-owner").await;
    let (kicked, kicked_id) = a.rider("k-kicked").await;
    let (pest, pest_id) = a.rider("k-pest").await;
    let (friend, _) = a.rider("k-friend").await;
    let group = a.group_of(&owner, &[&kicked]).await;
    let link = a.ok(Method::POST, &format!("/groups/{group}/link"), &owner, None).await;
    let token = link["token"].as_str().unwrap().to_owned();

    // Kicked: the link they had is dead. A fresh one still works for someone else.
    a.ok(Method::DELETE, &format!("/groups/{group}/members/{kicked_id}"), &owner, None).await;
    assert_eq!(a.call(Method::POST, &format!("/join/{token}"), &kicked, None).await.0, StatusCode::NOT_FOUND);
    let fresh = a.ok(Method::POST, &format!("/groups/{group}/link"), &owner, None).await;
    let fresh = fresh["token"].as_str().unwrap().to_owned();
    assert_eq!(a.ok(Method::POST, &format!("/join/{fresh}"), &friend, None).await["member_count"], 2);

    // Blocked by the owner: even a live link reads as dead, until they're unblocked.
    a.ok(Method::PUT, &format!("/blocks/{pest_id}"), &owner, None).await;
    assert_eq!(a.call(Method::POST, &format!("/join/{fresh}"), &pest, None).await.0, StatusCode::NOT_FOUND);
    a.ok(Method::DELETE, &format!("/blocks/{pest_id}"), &owner, None).await;
    assert_eq!(a.ok(Method::POST, &format!("/join/{fresh}"), &pest, None).await["member_count"], 3);
}

#[tokio::test]
async fn joining_through_a_link_respects_the_group_limit() {
    let a = app().await;
    let (owner, _) = a.rider("n-owner").await;
    let (busy, busy_id) = a.rider("n-busy").await;
    let group = a.group_of(&owner, &[]).await;
    let link = a.ok(Method::POST, &format!("/groups/{group}/link"), &owner, None).await;
    let token = link["token"].as_str().unwrap().to_owned();
    for i in 0..50 {
        a.ok(Method::POST, "/groups", &busy, Some(json!({"title": format!("Mine {i}"), "description": ""}))).await;
    }
    let (n,): (i64,) = sqlx::query_as("SELECT count(*) FROM group_members WHERE user_id = $1::uuid").bind(&busy_id).fetch_one(&a.db).await.unwrap();
    assert_eq!(n, 50);
    assert_eq!(a.call(Method::POST, &format!("/join/{token}"), &busy, None).await.0, StatusCode::CONFLICT);
}

#[tokio::test]
async fn ownership_passes_on_and_the_last_one_out_ends_the_group() {
    let a = app().await;
    let (owner, owner_id) = a.rider("o-owner").await;
    let (admin, admin_id) = a.rider("o-admin").await;
    let (member, member_id) = a.rider("o-member").await;
    let group = a.group_of(&owner, &[&member, &admin]).await;
    let path = format!("/groups/{group}");
    a.ok(Method::PUT, &format!("{path}/members/{admin_id}"), &owner, Some(json!({"role": "admin"}))).await;

    // An admin removes members but not the owner.
    assert_eq!(a.call(Method::DELETE, &format!("{path}/members/{owner_id}"), &admin, None).await.0, StatusCode::FORBIDDEN);
    a.ok(Method::DELETE, &format!("{path}/members/{member_id}"), &admin, None).await;
    assert_eq!(a.call(Method::GET, &path, &member, None).await.0, StatusCode::NOT_FOUND);

    // Deleting an account hands the group over instead of orphaning it.
    a.ok(Method::DELETE, "/me", &owner, None).await;
    assert_eq!(a.ok(Method::GET, &path, &admin, None).await["role"], "owner");
    a.ok(Method::POST, &format!("{path}/leave"), &admin, None).await;
    let (left,): (i64,) = sqlx::query_as("SELECT count(*) FROM groups").fetch_one(&a.db).await.unwrap();
    assert_eq!(left, 0);
}

/// A ride heading north at 72 km/h, one sample a second, starting at `t0_ms`, with a bike's worth of data so it scores.
fn gps_blob(t0_ms: i64, secs: i64) -> Vec<u8> {
    fn var(out: &mut Vec<u8>, mut v: u64) {
        while v >= 0x80 {
            out.push((v as u8) | 0x80);
            v >>= 7;
        }
        out.push(v as u8);
    }
    fn col(out: &mut Vec<u8>, xs: impl Iterator<Item = i64>) {
        let mut last = 0;
        for v in xs {
            let d = v - last;
            last = v;
            var(out, (((d << 1) ^ (d >> 63)) as u64) + 1);
        }
    }
    let mut b = Vec::new();
    var(&mut b, secs as u64);
    col(&mut b, (0..secs).map(|i| t0_ms + i * 1000));
    col(&mut b, (0..secs).map(|_| 72)); // speed
    col(&mut b, (0..secs).map(|_| 5000)); // rpm
    col(&mut b, (0..secs).map(|_| 20)); // throttle
    col(&mut b, (0..secs).map(|_| 6)); // gear
    col(&mut b, (0..secs).map(|_| 0)); // brake
    col(&mut b, (0..secs).map(|_| 80)); // fuel
    col(&mut b, (0..secs).map(|i| 12_345_000 + i * 20)); // odo
    col(&mut b, (0..secs).map(|i| 95_000_000 + i * 1810)); // lat: 20 m a second
    col(&mut b, (0..secs).map(|_| 767_000_000)); // lon
    col(&mut b, (0..secs).map(|_| 120)); // alt
    col(&mut b, (0..secs).map(|_| 13)); // battery
    for _ in 0..secs {
        var(&mut b, 0); // temp
    }
    let mut out = blob::MAGIC.to_vec();
    let mut z = DeflateEncoder::new(&mut out, Compression::default());
    z.write_all(&b).unwrap();
    z.finish().unwrap();
    out
}

async fn upload_ride(a: &App, token: &str, id: Uuid, session: Option<&str>, t0_ms: i64, secs: i64) {
    let meta = match session {
        Some(s) => json!({"model": "rtr310", "session": s}),
        None => json!({"model": "rtr310"}),
    };
    let body = json!({"rev": 1, "origin": "bike", "start_ms": t0_ms, "end_ms": t0_ms + secs * 1000, "duration_s": secs, "distance_km": secs as f64 * 0.02, "meta": meta});
    a.ok(Method::PUT, &format!("/rides/{id}"), token, Some(body)).await;
    let r = a.req(Method::PUT, &format!("/rides/{id}/samples?rev=1"), token).body(gps_blob(t0_ms, secs)).send().await.unwrap();
    assert_eq!(r.status(), StatusCode::OK);
}

#[tokio::test]
async fn only_the_group_ride_reaches_the_group_and_its_ends_stay_private() {
    let a = app().await;
    let (owner, owner_id) = a.rider("r-owner").await;
    let (rider, rider_id) = a.rider("r-rider").await;
    let (absent, _) = a.rider("r-absent").await;
    let group = a.group_of(&owner, &[&rider, &absent]).await;
    let session = a.start_session(&group, &owner).await;
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &rider, None).await;
    // The clock for this test: joined 5 minutes into the recording, ended 15 minutes in, ride runs 20.
    let t0 = (now_s() - 3600) * 1000;
    let sid = Uuid::parse_str(&session).unwrap();
    sqlx::query("UPDATE session_riders SET joined_at = to_timestamp($2) WHERE session_id = $1").bind(sid).bind((t0 / 1000 + 300) as f64).execute(&a.db).await.unwrap();
    sqlx::query("UPDATE group_sessions SET ended_at = to_timestamp($2) WHERE id = $1").bind(sid).bind((t0 / 1000 + 900) as f64).execute(&a.db).await.unwrap();

    let (solo, shared, mine, sneaky) = (Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4(), Uuid::new_v4());
    upload_ride(&a, &rider, solo, None, t0 - 86_400_000, 1200).await;
    upload_ride(&a, &rider, shared, Some(&session), t0, 1200).await;
    upload_ride(&a, &owner, mine, Some(&session), t0, 1200).await;
    // Claiming a session they never joined does nothing.
    upload_ride(&a, &absent, sneaky, Some(&session), t0, 1200).await;

    let rides = a.ok(Method::GET, &format!("/groups/{group}/rides"), &absent, None).await;
    let listed = rides["sessions"][0]["riders"].as_array().unwrap();
    assert_eq!(rides["sessions"].as_array().unwrap().len(), 1);
    assert_eq!(listed.len(), 2);
    let text = rides.to_string();
    assert!(!text.contains(&solo.to_string()), "a solo ride reached the group");
    assert!(!text.contains(&sneaky.to_string()), "a ride from someone not in the session reached the group");
    assert!(text.contains(&shared.to_string()));

    // The route covers the session only, less a kilometre at each end, and never the start of the recording.
    let path = format!("/groups/{group}/rides/{session}/{rider_id}/{shared}/route");
    let route = a.ok(Method::GET, &path, &absent, None).await;
    let pts = route["route"].as_array().unwrap();
    assert!(!pts.is_empty());
    let lat = |p: &Value| p[0].as_f64().unwrap();
    let start_of_session = 9.5 + 300.0 * 0.000181;
    let end_of_session = 9.5 + 900.0 * 0.000181;
    let km = 1.0 / 110.54;
    assert!(lat(&pts[0]) >= start_of_session + km * 0.95, "first point {} is inside the hidden start", lat(&pts[0]));
    assert!(lat(pts.last().unwrap()) <= end_of_session - km * 0.95, "last point {} is inside the hidden end", lat(pts.last().unwrap()));
    assert!(pts.len() < 300, "route isn't thinned: {}", pts.len());

    // A leaderboard from those rides, with the owner's and rider's rides scored the same.
    let board = a.ok(Method::GET, &format!("/groups/{group}/leaderboard"), &absent, None).await;
    assert_eq!(board["riders"].as_array().unwrap().len(), 2);
    assert!(board["riders"][0]["score"].is_i64(), "{board}");
    assert!(!board.to_string().to_lowercase().contains("speed"));

    // Removing a ride is final: syncing it again doesn't bring it back.
    a.ok(Method::DELETE, &format!("/groups/{group}/rides/{session}"), &rider, None).await;
    assert_eq!(a.call(Method::GET, &path, &absent, None).await.0, StatusCode::NOT_FOUND);
    let body = json!({"rev": 2, "origin": "bike", "start_ms": t0, "end_ms": t0 + 1_200_000, "duration_s": 1200, "distance_km": 24.0, "meta": {"model": "rtr310", "session": session}});
    a.ok(Method::PUT, &format!("/rides/{shared}"), &rider, Some(body)).await;
    let again = a.ok(Method::GET, &format!("/groups/{group}/rides"), &absent, None).await;
    assert_eq!(again["sessions"][0]["riders"].as_array().unwrap().len(), 1);

    // Blocking hides the rider from the one who blocked them.
    a.ok(Method::PUT, &format!("/blocks/{owner_id}"), &absent, None).await;
    assert_eq!(a.ok(Method::GET, &format!("/groups/{group}/rides"), &absent, None).await["sessions"], json!([]));
    assert_eq!(a.ok(Method::GET, &format!("/groups/{group}/leaderboard"), &absent, None).await["riders"], json!([]));
    assert_eq!(a.ok(Method::GET, &format!("/groups/{group}"), &absent, None).await["members"].as_array().unwrap().len(), 2);
    a.ok(Method::DELETE, &format!("/blocks/{owner_id}"), &absent, None).await;

    // Leaving takes the rest of a rider's rides out; deleting a ride does too.
    a.ok(Method::POST, &format!("/groups/{group}/leave"), &owner, None).await;
    assert_eq!(a.ok(Method::GET, &format!("/groups/{group}/rides"), &absent, None).await["sessions"], json!([]));
}

#[tokio::test]
async fn a_report_is_kept_and_limited() {
    let a = app().await;
    let (owner, owner_id) = a.rider("x-owner").await;
    let (other, _) = a.rider("x-other").await;
    let group = a.group_of(&owner, &[&other]).await;
    assert_eq!(a.call(Method::POST, "/reports", &other, Some(json!({"reason": "no subject"}))).await.0, StatusCode::BAD_REQUEST);
    a.ok(Method::POST, "/reports", &other, Some(json!({"group": group, "user": owner_id, "reason": "abusive group name"}))).await;
    let (n,): (i64,) = sqlx::query_as("SELECT count(*) FROM reports").fetch_one(&a.db).await.unwrap();
    assert_eq!(n, 1);
}

type Ws = tokio_tungstenite::WebSocketStream<tokio_tungstenite::MaybeTlsStream<tokio::net::TcpStream>>;

async fn dial(base: &str, session: &str, token: &str) -> Result<Ws, u16> {
    use tokio_tungstenite::tungstenite::{Error, client::IntoClientRequest};
    let mut req = format!("{}/live/{session}", base.replace("http://", "ws://")).into_client_request().unwrap();
    req.headers_mut().insert("authorization", format!("Bearer {token}").parse().unwrap());
    match tokio_tungstenite::connect_async(req).await {
        Ok((ws, _)) => Ok(ws),
        Err(Error::Http(r)) => Err(r.status().as_u16()),
        Err(e) => panic!("{e}"),
    }
}

/// The next frame of this kind.
async fn frame(ws: &mut Ws, kind: u8) -> Vec<u8> {
    use tokio_tungstenite::tungstenite::Message;
    tokio::time::timeout(std::time::Duration::from_secs(8), async {
        loop {
            match ws.next().await.expect("socket open").expect("frame") {
                Message::Binary(b) if b[0] == kind => return b.to_vec(),
                _ => {}
            }
        }
    })
    .await
    .unwrap_or_else(|_| panic!("no frame of kind {kind:#x}"))
}

/// short id -> (speed, status, flags, age, gap)
fn room(f: &[u8]) -> std::collections::BTreeMap<u8, (u8, u8, u8, u16, i32)> {
    assert_eq!(f[0], 0x13);
    f[2..].chunks_exact(10).map(|r| (r[0], (r[1], r[2], r[3], u16::from_be_bytes([r[4], r[5]]), i32::from_be_bytes([r[6], r[7], r[8], r[9]])))).collect()
}

fn roster(f: &[u8]) -> Vec<(u8, u8, String)> {
    let mut out = vec![];
    let mut at = 2;
    for _ in 0..f[1] {
        let len = usize::from(f[at + 18]);
        out.push((f[at], f[at + 1], String::from_utf8(f[at + 19..at + 19 + len].to_vec()).unwrap()));
        at += 19 + len;
    }
    out
}

fn e7(deg: f64) -> i32 {
    (deg * 1e7).round() as i32
}

fn trail(points: &[(u32, f64, f64)]) -> Vec<u8> {
    let mut out = vec![0x03, points.len() as u8];
    for (seq, lat, lon) in points {
        out.extend(seq.to_be_bytes());
        out.extend(e7(*lat).to_be_bytes());
        out.extend(e7(*lon).to_be_bytes());
    }
    out
}

fn state(speed: u8, status: u8, flags: u8, fix: Option<(f64, f64)>) -> Vec<u8> {
    let mut out = vec![0x02, speed, status, flags | if fix.is_some() { 0x80 } else { 0 }];
    if let Some((lat, lon)) = fix {
        out.extend(e7(lat).to_be_bytes());
        out.extend(e7(lon).to_be_bytes());
    }
    out
}

async fn send(ws: &mut Ws, f: Vec<u8>) {
    ws.send(tokio_tungstenite::tungstenite::Message::Binary(f.into())).await.unwrap();
}

/// Waits for a room frame that passes the check.
async fn room_until(ws: &mut Ws, check: impl Fn(&std::collections::BTreeMap<u8, (u8, u8, u8, u16, i32)>) -> bool) -> std::collections::BTreeMap<u8, (u8, u8, u8, u16, i32)> {
    for _ in 0..6 {
        let r = room(&frame(ws, 0x13).await);
        if check(&r) {
            return r;
        }
    }
    panic!("the room never reached the expected state");
}

#[tokio::test]
async fn a_live_ride_survives_lost_connections_and_a_server_restart() {
    let a = app().await;
    let (t_a, _) = a.rider("w-a").await;
    let (t_b, id_b) = a.rider("w-b").await;
    let (t_c, _) = a.rider("w-c").await;
    let (t_d, _) = a.rider("w-d").await;
    let group = a.group_of(&t_a, &[&t_b, &t_c]).await;
    let session = a.start_session(&group, &t_a).await;
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &t_b, None).await;

    // A member not riding, and a stranger, don't get in. No token doesn't either.
    assert_eq!(dial(&a.url, &session, &t_c).await.err(), Some(403));
    assert_eq!(dial(&a.url, &session, &t_d).await.err(), Some(404));
    assert_eq!(dial(&a.url, &session, "nonsense").await.err(), Some(401));

    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    let w = frame(&mut wa, 0x10).await;
    assert_eq!(&w[1..5], &0u32.to_be_bytes(), "a new room has nothing from this rider");
    let (short_a, short_b) = (w[5], 1);
    let names = roster(&frame(&mut wa, 0x12).await);
    assert_eq!(names.len(), 2);
    assert_eq!(names[0], (short_a, 1, "Asha".to_owned()), "the starter leads");
    // Connected to nothing yet: no signal, never "stopped".
    let r = room_until(&mut wa, |_| true).await;
    assert_eq!(r[&short_b].1, 3);
    assert_eq!(r[&short_b].3, u16::MAX);

    // A's trail, about 111 m a point, with one batch sent twice. Duplicates don't move anything.
    let road: Vec<(u32, f64, f64)> = (1..=10u32).map(|i| (i, 9.5 + f64::from(i) * 0.001, 76.7)).collect();
    send(&mut wa, trail(&road[..6])).await;
    assert_eq!(&frame(&mut wa, 0x11).await[1..], &6u32.to_be_bytes());
    send(&mut wa, trail(&road[..6])).await;
    assert_eq!(&frame(&mut wa, 0x11).await[1..], &6u32.to_be_bytes());
    send(&mut wa, state(48, 0, 1, None)).await;

    // B joins part way along it. The gap follows from the line, signed from the viewer.
    let mut wb = dial(&a.url, &session, &t_b).await.unwrap();
    assert_eq!(frame(&mut wb, 0x10).await[5], short_b);
    send(&mut wb, state(61, 0, 0, Some((9.502, 76.7)))).await;
    let from_b = room_until(&mut wb, |r| r[&short_b].1 == 0 && r[&short_a].4.abs() < 1000 && r[&short_a].4 != 0).await;
    assert!((from_b[&short_a].4 - 442).abs() < 30, "gap from B to A: {}", from_b[&short_a].4);
    assert_eq!(from_b[&short_a].0, 50, "speed is rounded to 5 km/h");
    assert_eq!(from_b[&short_a].2 & 1, 1, "fuel low passes through");
    assert_eq!(from_b[&short_b].4, 0);
    let from_a = room_until(&mut wa, |r| r[&short_b].1 == 0).await;
    assert!((from_a[&short_b].4 + 442).abs() < 30, "gap from A to B: {}", from_a[&short_b].4);
    assert_eq!(from_a[&short_b].0, 60);

    // Nothing sent to another rider carries a coordinate.
    let seen = frame(&mut wb, 0x13).await;
    for (_, lat, lon) in &road {
        let (x, y) = (e7(*lat).to_be_bytes(), e7(*lon).to_be_bytes());
        assert!(!seen.windows(4).any(|w| w == x || w == y), "a coordinate reached another rider");
    }

    // A's signal drops. On reconnect the room says what it has and A sends only the rest.
    drop(wa);
    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    assert_eq!(&frame(&mut wa, 0x10).await[1..5], &6u32.to_be_bytes());
    send(&mut wa, trail(&road[6..])).await;
    assert_eq!(&frame(&mut wa, 0x11).await[1..], &10u32.to_be_bytes());

    // A second connection from one rider replaces the first.
    let mut wa2 = dial(&a.url, &session, &t_a).await.unwrap();
    frame(&mut wa2, 0x10).await;
    let old_closed = tokio::time::timeout(std::time::Duration::from_secs(5), async {
        while let Some(Ok(_)) = wa.next().await {}
    });
    assert!(old_closed.await.is_ok(), "the old connection stayed open");

    // A restart loses the room. The phones are told it has nothing, resend, and the gap comes back.
    let fresh = AppState { live: Default::default(), ..a.state.clone() };
    let l = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
    let base = format!("http://{}/api/v1", l.local_addr().unwrap());
    tokio::spawn(async move { axum::serve(l, router(fresh)).await });
    let mut ra = dial(&base, &session, &t_a).await.unwrap();
    assert_eq!(&frame(&mut ra, 0x10).await[1..5], &0u32.to_be_bytes());
    send(&mut ra, trail(&road)).await;
    assert_eq!(&frame(&mut ra, 0x11).await[1..], &10u32.to_be_bytes());
    let mut rb = dial(&base, &session, &t_b).await.unwrap();
    send(&mut rb, state(40, 1, 0, Some((9.502, 76.7)))).await;
    let back = room_until(&mut rb, |r| r[&0].4.abs() > 100 && r[&0].4 != i32::MAX).await;
    assert!((back[&0].4 - 887).abs() < 30, "gap after restart: {}", back[&0].4);
    assert_eq!(back[&1].1, 1, "stopped is stopped");

    // A wrong turn shows as another road, with only a rough distance.
    send(&mut rb, state(40, 0, 0, Some((9.9, 76.7)))).await;
    let apart = room_until(&mut rb, |r| r[&0].2 & 2 != 0).await;
    assert_eq!(apart[&0].4 % 1000, 0, "{}", apart[&0].4);
    assert!(apart[&0].4 > 40_000);

    // Handing over the lead reaches everyone. Only a rider in the session can take it.
    assert_eq!(a.call(Method::PATCH, &format!("/sessions/{session}"), &t_b, Some(json!({"lead": id_b}))).await.0, StatusCode::FORBIDDEN);
    assert_eq!(a.call(Method::PATCH, &format!("/sessions/{session}"), &t_a, Some(json!({"lead": Uuid::new_v4().to_string()}))).await.0, StatusCode::BAD_REQUEST);

    // Junk closes the socket. It doesn't take the room with it.
    let mut junk = dial(&base, &session, &t_b).await.unwrap();
    send(&mut junk, vec![0x7f, 1, 2, 3]).await;
    let closed = tokio::time::timeout(std::time::Duration::from_secs(5), async {
        while let Some(Ok(_)) = junk.next().await {}
    });
    assert!(closed.await.is_ok());
    frame(&mut ra, 0x13).await;

    // Ending it tells everyone, and nobody can come back in.
    a.ok(Method::POST, &format!("/sessions/{session}/end"), &t_a, None).await;
    a.state.live.end(Uuid::parse_str(&session).unwrap());
    assert_eq!(dial(&base, &session, &t_a).await.err(), Some(409));
    assert_eq!(a.call(Method::POST, &format!("/sessions/{session}/join"), &t_c, None).await.0, StatusCode::CONFLICT);
    // And the group can ride again.
    a.start_session(&group, &t_c).await;
}

#[tokio::test]
async fn lead_changes_and_blocks_reach_the_room() {
    let a = app().await;
    let (t_a, id_a) = a.rider("v-a").await;
    let (t_b, id_b) = a.rider("v-b").await;
    let (t_c, _) = a.rider("v-c").await;
    let group = a.group_of(&t_a, &[&t_b, &t_c]).await;
    let session = a.start_session(&group, &t_a).await;
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &t_b, None).await;
    a.ok(Method::PUT, &format!("/blocks/{id_a}"), &t_c, None).await;

    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    frame(&mut wa, 0x12).await;
    // Only one live ride at a time for a group.
    assert_eq!(a.call(Method::POST, &format!("/groups/{group}/sessions"), &t_b, None).await.0, StatusCode::CONFLICT);

    a.ok(Method::PATCH, &format!("/sessions/{session}"), &t_a, Some(json!({"lead": id_b, "sweep": id_a}))).await;
    let names = roster(&frame(&mut wa, 0x12).await);
    assert_eq!(names.iter().map(|n| n.1).collect::<Vec<_>>(), vec![2, 1], "A sweeps, B leads");

    // C joins. C blocked A, so neither sees the other; B is still there for both.
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &t_c, None).await;
    assert_eq!(roster(&frame(&mut wa, 0x12).await).len(), 2);
    let mut wc = dial(&a.url, &session, &t_c).await.unwrap();
    assert_eq!(roster(&frame(&mut wc, 0x12).await).len(), 2);
    assert_eq!(room(&frame(&mut wc, 0x13).await).len(), 2);

    // Leaving drops the role and the rider; the last one out ends the ride.
    a.ok(Method::POST, &format!("/sessions/{session}/leave"), &t_b, None).await;
    let names = roster(&frame(&mut wa, 0x12).await);
    assert_eq!(names.len(), 1, "only A: C stays hidden from A");
    assert!(names.iter().all(|n| n.1 & 1 == 0));
    a.ok(Method::POST, &format!("/sessions/{session}/leave"), &t_c, None).await;
    a.ok(Method::POST, &format!("/sessions/{session}/leave"), &t_a, None).await;
    frame(&mut wa, 0x14).await;
    let s = a.ok(Method::GET, &format!("/sessions/{session}"), &t_a, None).await;
    assert!(s["ended_ms"].is_i64());
}

fn signal(kind: u8, id: u32, age_s: u16) -> Vec<u8> {
    let mut out = vec![0x04, kind];
    out.extend(id.to_be_bytes());
    out.extend(age_s.to_be_bytes());
    out
}

/// The number to answer with, and per signal: short id, kind, id, age, phones that have it, other riders.
async fn signals(ws: &mut Ws) -> (u32, Vec<(u8, u8, u32, u16, u8, u8)>) {
    let f = frame(ws, 0x15).await;
    let u32_at = |b: &[u8]| u32::from_be_bytes([b[0], b[1], b[2], b[3]]);
    assert_eq!(f.len(), 6 + usize::from(f[5]) * 10);
    (u32_at(&f[1..]), f[6..].chunks_exact(10).map(|r| (r[0], r[1], u32_at(&r[2..]), u16::from_be_bytes([r[6], r[7]]), r[8], r[9])).collect())
}

fn got(upto: u32) -> Vec<u8> {
    let mut out = vec![0x05];
    out.extend(upto.to_be_bytes());
    out
}

#[tokio::test]
async fn a_signal_reaches_the_group_and_says_how_many_phones_have_it() {
    let a = app().await;
    let (t_a, id_a) = a.rider("s-a").await;
    let (t_b, _) = a.rider("s-b").await;
    let (t_c, _) = a.rider("s-c").await;
    let group = a.group_of(&t_a, &[&t_b, &t_c]).await;
    let session = a.start_session(&group, &t_a).await;
    a.ok(Method::PUT, &format!("/blocks/{id_a}"), &t_c, None).await;
    for t in [&t_b, &t_c] {
        a.ok(Method::POST, &format!("/sessions/{session}/join"), t, None).await;
    }
    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    let short_a = frame(&mut wa, 0x10).await[5];
    let mut wb = dial(&a.url, &session, &t_b).await.unwrap();
    // The empty list is what tells the app it can send one.
    assert_eq!(signals(&mut wa).await, (0, vec![]));
    assert_eq!(signals(&mut wb).await, (0, vec![]));

    // A wants a break. C, who blocked A, is not among the riders it could reach.
    send(&mut wa, signal(2, 7, 0)).await;
    let (_, mine) = signals(&mut wa).await;
    assert_eq!((mine[0].0, mine[0].1, mine[0].2, mine[0].4, mine[0].5), (short_a, 2, 7, 0, 1));
    let (upto, theirs) = signals(&mut wb).await;
    assert_eq!((theirs[0].0, theirs[0].1, theirs[0].2, theirs[0].4, theirs[0].5), (short_a, 2, 7, 0, 0), "the count is the sender's");
    send(&mut wb, got(upto)).await;
    assert_eq!(signals(&mut wa).await.1[0].4, 1, "B's phone has it");
    let mut wc = dial(&a.url, &session, &t_c).await.unwrap();
    assert_eq!(signals(&mut wc).await.1, vec![]);

    // Back after a lost connection: it still stands, and sending it again doesn't make it new.
    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    let back = signals(&mut wa).await;
    assert_eq!((back.0, back.1[0].2, back.1[0].4), (upto, 7, 1));
    send(&mut wa, signal(2, 7, 30)).await;
    // Only its own id takes it back.
    send(&mut wa, signal(0, 6, 0)).await;
    frame(&mut wa, 0x13).await;
    send(&mut wa, signal(0, 7, 0)).await;
    assert_eq!(signals(&mut wa).await, (upto, vec![]));
    assert_eq!(signals(&mut wb).await.1, vec![]);

    // Kept offline for five minutes, "Fuel" is no longer worth saying. A call for help is, however late.
    send(&mut wa, signal(1, 8, 300)).await;
    send(&mut wa, signal(4, 9, 1_000)).await;
    let (_, help) = signals(&mut wb).await;
    assert_eq!((help.len(), help[0].1, help[0].2), (1, 4, 9));
    assert!(help[0].3 >= 1_000);
    // A new one takes its place.
    send(&mut wa, signal(3, 10, 0)).await;
    assert_eq!(signals(&mut wb).await.1.iter().map(|s| (s.1, s.2)).collect::<Vec<_>>(), vec![(3, 10)]);
    // Leaving takes it along.
    a.ok(Method::POST, &format!("/sessions/{session}/leave"), &t_a, None).await;
    assert_eq!(signals(&mut wb).await.1, vec![]);

    send(&mut wb, signal(5, 1, 0)).await;
    assert!(closes(&mut wb).await, "a kind there isn't");
}

#[tokio::test]
async fn a_signal_clears_by_itself_but_a_call_for_help_stays() {
    let a = app().await;
    let (t_a, _) = a.rider("t-a").await;
    let (t_b, _) = a.rider("t-b").await;
    let group = a.group_of(&t_a, &[&t_b]).await;
    let session = a.start_session(&group, &t_a).await;
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &t_b, None).await;
    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    let mut wb = dial(&a.url, &session, &t_b).await.unwrap();
    signals(&mut wa).await;
    signals(&mut wb).await;
    // Sent four seconds short of the five minutes, so the end of it comes while the test watches.
    send(&mut wa, signal(3, 1, 296)).await;
    send(&mut wb, signal(4, 2, 296)).await;
    let mut kinds = vec![];
    while kinds != [4] {
        kinds = signals(&mut wa).await.1.iter().map(|s| s.1).collect::<Vec<_>>();
    }
}

#[tokio::test]
async fn a_block_hides_group_riders_from_each_other_both_ways() {
    let a = app().await;
    let (x, x_id) = a.rider("b-x").await;
    let (y, y_id) = a.rider("b-y").await;
    let group = a.group_of(&x, &[&y]).await;
    a.ok(Method::PUT, &format!("/blocks/{y_id}"), &x, None).await;
    assert!(!a.ok(Method::GET, &format!("/groups/{group}"), &x, None).await.to_string().contains(&y_id));
    assert!(!a.ok(Method::GET, &format!("/groups/{group}"), &y, None).await.to_string().contains(&x_id));
}

#[tokio::test]
async fn a_device_account_needs_only_a_name_and_its_secret_brings_it_back() {
    let a = app().await;
    let make = |name: &str, ip: &str| a.http.post(format!("{}/auth/device", a.url)).header("cf-connecting-ip", ip).json(&json!({"display_name": name}));
    assert_eq!(make("   ", "10.0.0.1").send().await.unwrap().status(), StatusCode::BAD_REQUEST);
    let v: Value = make("Asha", "10.0.0.1").send().await.unwrap().json().await.unwrap();
    let (token, secret) = (v["token"].as_str().unwrap().to_owned(), v["secret"].as_str().unwrap().to_owned());
    assert_eq!(v["user"]["display_name"], "Asha");
    assert!(v["user"]["email"].is_null());
    let id = v["user"]["id"].as_str().unwrap().to_owned();
    assert_eq!(a.ok(Method::GET, "/me", &token, None).await["id"], id.as_str());

    // Only a hash of the secret is stored.
    let (subject,): (String,) = sqlx::query_as("SELECT subject FROM identities WHERE provider = 'device'").fetch_one(&a.db).await.unwrap();
    assert_ne!(subject, secret);

    // A new phone restored from backup has the secret but not the session.
    let swap = |s: &str| a.http.post(format!("{}/auth/device/session", a.url)).json(&json!({"secret": s}));
    let back: Value = swap(&secret).send().await.unwrap().json().await.unwrap();
    assert_eq!(back["user"]["id"], id.as_str());
    let fresh = back["token"].as_str().unwrap().to_owned();
    assert_eq!(a.ok(Method::GET, "/me", &fresh, None).await["display_name"], "Asha");
    assert_eq!(swap("not-the-secret").send().await.unwrap().status(), StatusCode::UNAUTHORIZED);

    // It can do everything a group rider needs: here, join by share link.
    let (owner, _) = a.rider("d-owner").await;
    let group = a.group_of(&owner, &[&fresh]).await;
    assert_eq!(a.ok(Method::GET, &format!("/groups/{group}"), &fresh, None).await["members"].as_array().unwrap().len(), 2);

    // Deleting the account takes the secret with it.
    a.ok(Method::DELETE, "/me", &fresh, None).await;
    assert_eq!(swap(&secret).send().await.unwrap().status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn device_accounts_are_made_at_a_limited_rate() {
    let a = app().await;
    let make = |ip: &str| a.http.post(format!("{}/auth/device", a.url)).header("cf-connecting-ip", ip).json(&json!({"display_name": "Rider"}));
    for _ in 0..20 {
        assert_eq!(make("10.0.0.2").send().await.unwrap().status(), StatusCode::OK);
    }
    assert_eq!(make("10.0.0.2").send().await.unwrap().status(), StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(make("10.0.0.3").send().await.unwrap().status(), StatusCode::OK, "another address has its own allowance");
}

#[tokio::test]
async fn a_google_account_moves_to_a_device_secret_and_keeps_its_groups() {
    let a = app().await;
    let (asha, asha_id) = a.rider("g-asha").await;
    let (owner, _) = a.rider("g-owner").await;
    let group = a.group_of(&owner, &[&asha]).await;
    let first = a.ok(Method::POST, "/auth/device/attach", &asha, None).await["secret"].as_str().unwrap().to_owned();
    let secret = a.ok(Method::POST, "/auth/device/attach", &asha, None).await["secret"].as_str().unwrap().to_owned();
    let swap = |s: &str| a.http.post(format!("{}/auth/device/session", a.url)).json(&json!({"secret": s}));
    assert_eq!(swap(&first).send().await.unwrap().status(), StatusCode::UNAUTHORIZED, "a new secret replaces the old one");
    let v: Value = swap(&secret).send().await.unwrap().json().await.unwrap();
    assert_eq!(v["user"]["id"], asha_id.as_str());
    let t = v["token"].as_str().unwrap();
    a.ok(Method::GET, &format!("/groups/{group}"), t, None).await;
    let r = a.http.post(format!("{}/auth/device/attach", a.url)).send().await.unwrap();
    assert_eq!(r.status(), StatusCode::UNAUTHORIZED);
}

/// True if the server closes the socket within a few seconds.
async fn closes(ws: &mut Ws) -> bool {
    use tokio_tungstenite::tungstenite::Message;
    tokio::time::timeout(std::time::Duration::from_secs(5), async {
        loop {
            match ws.next().await {
                None | Some(Err(_)) | Some(Ok(Message::Close(_))) => return,
                Some(Ok(_)) => {}
            }
        }
    })
    .await
    .is_ok()
}

#[tokio::test]
async fn a_live_rider_is_paced_and_held_to_the_app_limits() {
    let a = app().await;
    let (t_a, _) = a.rider("p-a").await;
    let (t_b, _) = a.rider("p-b").await;
    let group = a.group_of(&t_a, &[&t_b]).await;
    let session = a.start_session(&group, &t_a).await;
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &t_b, None).await;
    let road: Vec<(u32, f64, f64)> = (1..=200u32).map(|i| (i, 9.5 + f64::from(i) * 0.001, 76.7)).collect();
    let ack = |f: Vec<u8>| u32::from_be_bytes([f[1], f[2], f[3], f[4]]);

    let mut ws = dial(&a.url, &session, &t_a).await.unwrap();
    frame(&mut ws, 0x10).await;
    // Just after a tick, so the next one is about two seconds away.
    frame(&mut ws, 0x13).await;
    let sent = std::time::Instant::now();
    send(&mut ws, trail(&road[..10])).await;
    assert_eq!(ack(frame(&mut ws, 0x11).await), 10);
    assert!(sent.elapsed().as_millis() < 1000, "a normal batch is acknowledged straight away");
    // A full batch spends the tick's budget: its acknowledgement waits for the next tick.
    send(&mut ws, trail(&road[10..74])).await;
    assert_eq!(ack(frame(&mut ws, 0x11).await), 74);
    assert!(sent.elapsed().as_millis() > 1000, "acknowledged after {} ms", sent.elapsed().as_millis());

    // More trail before that acknowledgement is something the app never does.
    frame(&mut ws, 0x13).await;
    send(&mut ws, trail(&road[74..138])).await;
    send(&mut ws, trail(&road[138..140])).await;
    assert!(closes(&mut ws).await);

    // Back in, nothing taken is lost.
    let mut ws = dial(&a.url, &session, &t_a).await.unwrap();
    assert_eq!(&frame(&mut ws, 0x10).await[1..5], &138u32.to_be_bytes());
    // A batch bigger than the app ever sends.
    let big: Vec<(u32, f64, f64)> = (139..=203u32).map(|i| (i, 9.6, 76.7 + f64::from(i) * 0.001)).collect();
    send(&mut ws, trail(&big)).await;
    assert!(closes(&mut ws).await);

    // A flood of frames in one tick.
    let mut ws = dial(&a.url, &session, &t_a).await.unwrap();
    frame(&mut ws, 0x10).await;
    frame(&mut ws, 0x13).await;
    for _ in 0..11 {
        send(&mut ws, state(40, 0, 0, Some((9.6, 76.8)))).await;
    }
    assert!(closes(&mut ws).await);

    // An ordinary rider is unaffected throughout.
    let mut wb = dial(&a.url, &session, &t_b).await.unwrap();
    frame(&mut wb, 0x10).await;
    send(&mut wb, state(30, 0, 0, Some((9.55, 76.7)))).await;
    send(&mut wb, trail(&road[..3])).await;
    assert_eq!(ack(frame(&mut wb, 0x11).await), 3);
    assert!(!closes(&mut wb).await);
}

#[tokio::test]
async fn made_up_positions_cannot_pin_down_a_rider_off_the_route() {
    let a = app().await;
    let (t_a, _) = a.rider("q-a").await;
    let (t_b, _) = a.rider("q-b").await;
    let group = a.group_of(&t_a, &[&t_b]).await;
    let session = a.start_session(&group, &t_a).await;
    a.ok(Method::POST, &format!("/sessions/{session}/join"), &t_b, None).await;
    // Positions given in metres east and north of A's first one, which the room measures from.
    let (lat0, lon0) = (9.5_f64, 76.7_f64);
    let at = |x: f64, y: f64| (lat0 + y / 110_540.0, lon0 + x / (111_320.0 * lat0.to_radians().cos()));

    let mut wa = dial(&a.url, &session, &t_a).await.unwrap();
    let short_a = frame(&mut wa, 0x10).await[5];
    send(&mut wa, state(40, 0, 0, Some(at(0.0, 0.0)))).await;
    room_until(&mut wa, |r| r[&short_a].1 == 0).await;
    let mut wb = dial(&a.url, &session, &t_b).await.unwrap();
    let short_b = frame(&mut wb, 0x10).await[5];
    let gap_to_b = |r: &std::collections::BTreeMap<u8, (u8, u8, u8, u16, i32)>| r.get(&short_b).filter(|v| v.2 & 2 != 0 && v.4 != i32::MAX).map(|v| v.4);

    // B, off the route, moves 2 km inside one grid square: A sees the same distance both times.
    send(&mut wb, state(40, 0, 0, Some(at(10_300.0, 10_300.0)))).await;
    let first = gap_to_b(&room_until(&mut wa, |r| gap_to_b(r).is_some()).await).unwrap();
    send(&mut wb, state(40, 0, 0, Some(at(11_700.0, 11_700.0)))).await;
    room_until(&mut wa, |_| true).await;
    let second = gap_to_b(&room_until(&mut wa, |r| gap_to_b(r).is_some()).await).unwrap();
    assert_eq!(first, second, "the distance says which square B is in, nothing finer");
    assert_eq!(first % 1000, 0);

    // A long trail resent in one go, as after a restart or a long loss of signal, is taken in full: the room
    // ends up where the rider really is. 600 points, 800 m apart, paced by the server.
    let long: Vec<(u32, f64, f64)> = (1..=600u32).map(|i| (i, lat0 + f64::from(i) * 800.0 / 110_540.0, lon0)).collect();
    let mut wc = dial(&a.url, &session, &t_a).await.unwrap();
    assert_eq!(&frame(&mut wc, 0x10).await[1..5], &0u32.to_be_bytes());
    for batch in long.chunks(64) {
        send(&mut wc, trail(batch)).await;
        let f = frame(&mut wc, 0x11).await;
        assert_eq!(u32::from_be_bytes([f[1], f[2], f[3], f[4]]), batch.last().unwrap().0);
    }
    let gap_to_a = |r: &std::collections::BTreeMap<u8, (u8, u8, u8, u16, i32)>| r.get(&short_a).map(|v| v.4).filter(|g| *g != i32::MAX);
    // B's socket has room frames queued from the whole resend: read through to a current one.
    let mut seen = None;
    for _ in 0..30 {
        seen = gap_to_a(&room(&frame(&mut wb, 0x13).await)).filter(|g| *g > 400_000);
        if seen.is_some() {
            break;
        }
    }
    let seen = seen.expect("the room never caught up with the whole trail");
    assert!(seen < 500_000, "{seen}");
}
