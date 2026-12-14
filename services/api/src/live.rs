//! Live group rides: sessions over HTTP and the room over a WebSocket. Rooms live in memory and hold no secrets
//! worth keeping: after a restart the phones resend their trail and the room comes back. The wire format is in
//! `spec/live.md`. Other riders only ever get names, rounded speed, status and a gap, never coordinates.

use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use axum::Json;
use axum::body::Bytes;
use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{Path, State};
use axum::http::StatusCode;
use axum::response::Response;
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::Auth;
use crate::error::{ApiError, ApiResult};
use crate::rideline::{Place, Point, RideLine};
use crate::{AppState, groups};

const TICK: Duration = Duration::from_secs(2);
/// Cloudflare drops idle sockets at about 100 s.
const PING: Duration = Duration::from_secs(25);
const CLIENT_SILENT: Duration = Duration::from_secs(90);
const NO_SIGNAL: Duration = Duration::from_secs(40);
const SEND_TIMEOUT: Duration = Duration::from_secs(10);
const ROOM_IDLE: Duration = Duration::from_secs(600);
const MAX_FRAME_BYTES: usize = 2048;
/// The app sends a state frame each tick and one trail frame per acknowledgement: two or three a tick.
const MAX_FRAMES_PER_TICK: u32 = 10;
/// The app's own trail batch size. Each point can mean a search of the whole line, so it's a hard limit.
const MAX_TRAIL_POINTS: u8 = 64;
/// Trail points taken from a rider each tick before their acknowledgement waits for the next one. A rider
/// makes about one point a tick at speed, so this only paces catching up after a reconnect.
const TRAIL_POINTS_PER_TICK: u32 = 64;
const SPEED_ROUNDING: u8 = 5;
/// Off the shared line, the gap is to the middle of the other rider's grid square, rounded: a rider probing
/// with made-up positions learns the square at best, never the spot.
const OTHER_ROAD_CELL_M: f64 = 2_000.0;
const OTHER_ROAD_ROUNDING_M: f64 = 1_000.0;

const STATE: u8 = 0x02;
const TRAIL: u8 = 0x03;
const WELCOME: u8 = 0x10;
const ACK: u8 = 0x11;
const ROSTER: u8 = 0x12;
const ROOM: u8 = 0x13;
const ENDED: u8 = 0x14;

const STATUS_NO_SIGNAL: u8 = 3;
const FLAG_FUEL_LOW: u8 = 1;
const FLAG_OTHER_ROAD: u8 = 2;
const STATE_HAS_FIX: u8 = 0x80;
const GAP_UNKNOWN: i32 = i32::MAX;
const ROLE_LEAD: u8 = 1;
const ROLE_SWEEP: u8 = 2;

struct Rider {
    user: Uuid,
    name: String,
    present: bool,
    speed: u8,
    status: u8,
    flags: u8,
    seen: Option<Instant>,
    /// Highest trail sequence number taken from this rider.
    acked: u32,
    place: Option<Place>,
    at: Option<Point>,
    conn: u64,
}

#[derive(Default)]
struct Room {
    origin: Option<(f64, f64)>,
    line: RideLine,
    riders: Vec<Rider>,
    lead: Option<Uuid>,
    sweep: Option<Uuid>,
    roster_version: u32,
    ended: bool,
    conns: usize,
    last_conn: u64,
    idle_since: Option<Instant>,
}

impl Room {
    fn short(&self, user: Uuid) -> Option<usize> {
        self.riders.iter().position(|r| r.user == user)
    }

    /// Metres on a flat plane around the first position: good enough for a ride, and much cheaper than geodesics.
    fn point(&mut self, lat: f64, lon: f64) -> Point {
        let (lat0, lon0) = *self.origin.get_or_insert((lat, lon));
        ((lon - lon0) * 111_320.0 * lat0.to_radians().cos(), (lat - lat0) * 110_540.0)
    }

    fn observe(&mut self, short: usize, lat: f64, lon: f64) {
        let q = self.point(lat, lon);
        let place = self.line.observe(self.riders[short].place, q);
        let rider = &mut self.riders[short];
        rider.place = place;
        rider.at = Some(q);
    }

    fn gap(&self, viewer: &Rider, other: &Rider) -> (i32, bool) {
        if let (Some(a), Some(b)) = (viewer.place, other.place)
            && a.branch == b.branch
        {
            return ((b.along - a.along).round() as i32, false);
        }
        match (viewer.at, other.at) {
            (Some(a), Some(b)) => {
                let cell = |v: f64| ((v / OTHER_ROAD_CELL_M).floor() + 0.5) * OTHER_ROAD_CELL_M;
                let d = (a.0 - cell(b.0)).hypot(a.1 - cell(b.1));
                let steps = (d / OTHER_ROAD_ROUNDING_M).round().max(1.0);
                (steps as i32 * OTHER_ROAD_ROUNDING_M as i32, true)
            }
            _ => (GAP_UNKNOWN, false),
        }
    }

    fn room_frame(&self, viewer: usize, hidden: &HashSet<Uuid>, now: Instant) -> Vec<u8> {
        let me = &self.riders[viewer];
        let list: Vec<(usize, &Rider)> = self.riders.iter().enumerate().filter(|(_, r)| r.present && !hidden.contains(&r.user)).collect();
        let mut out = Vec::with_capacity(2 + list.len() * 10);
        out.extend([ROOM, list.len() as u8]);
        for (short, r) in list {
            let age = r.seen.map(|s| now.duration_since(s));
            let silent = age.is_none_or(|a| a >= NO_SIGNAL);
            let (gap, other_road) = self.gap(me, r);
            let flags = r.flags & FLAG_FUEL_LOW | if other_road { FLAG_OTHER_ROAD } else { 0 };
            out.extend([short as u8, r.speed, if silent { STATUS_NO_SIGNAL } else { r.status }, flags]);
            out.extend(age.map_or(u16::MAX, |a| a.as_secs().min(u64::from(u16::MAX)) as u16).to_be_bytes());
            out.extend(gap.to_be_bytes());
        }
        out
    }

    fn roster_frame(&self, hidden: &HashSet<Uuid>) -> Vec<u8> {
        let list: Vec<(usize, &Rider)> = self.riders.iter().enumerate().filter(|(_, r)| r.present && !hidden.contains(&r.user)).collect();
        let mut out = vec![ROSTER, list.len() as u8];
        for (short, r) in list {
            let role = if self.lead == Some(r.user) { ROLE_LEAD } else { 0 } | if self.sweep == Some(r.user) { ROLE_SWEEP } else { 0 };
            out.extend([short as u8, role]);
            out.extend(r.user.as_bytes());
            let name = r.name.as_bytes();
            let len = name.len().min(255);
            out.push(len as u8);
            out.extend(&name[..len]);
        }
        out
    }
}

fn be_u32(b: &[u8]) -> u32 {
    u32::from_be_bytes([b[0], b[1], b[2], b[3]])
}

fn coords(b: &[u8]) -> Option<(f64, f64)> {
    let lat = f64::from(be_u32(&b[0..4]) as i32) / 1e7;
    let lon = f64::from(be_u32(&b[4..8]) as i32) / 1e7;
    ((-90.0..=90.0).contains(&lat) && (-180.0..=180.0).contains(&lon)).then_some((lat, lon))
}

/// Applies one frame from a rider. Returns an acknowledgement to send, or `Err` for a frame no client should
/// ever send.
fn take_frame(room: &mut Room, short: usize, f: &[u8], now: Instant) -> Result<Option<u32>, ()> {
    match f {
        [STATE, speed, status, flags, rest @ ..] => {
            if *status >= STATUS_NO_SIGNAL {
                return Err(());
            }
            let fix = match (flags & STATE_HAS_FIX != 0, rest.len()) {
                (true, 8) => Some(coords(rest).ok_or(())?),
                (false, 0) => None,
                _ => return Err(()),
            };
            let r = &mut room.riders[short];
            r.speed = speed.saturating_add(SPEED_ROUNDING / 2) / SPEED_ROUNDING * SPEED_ROUNDING;
            r.status = *status;
            r.flags = flags & FLAG_FUEL_LOW;
            r.seen = Some(now);
            if let Some((lat, lon)) = fix {
                room.observe(short, lat, lon);
            }
            Ok(None)
        }
        [TRAIL, count, points @ ..] => {
            if *count == 0 || *count > MAX_TRAIL_POINTS || points.len() != usize::from(*count) * 12 {
                return Err(());
            }
            room.riders[short].seen = Some(now);
            for p in points.chunks_exact(12) {
                let seq = be_u32(&p[0..4]);
                // Resent after a reconnect, already counted.
                if seq <= room.riders[short].acked {
                    continue;
                }
                let (lat, lon) = coords(&p[4..12]).ok_or(())?;
                room.observe(short, lat, lon);
                room.riders[short].acked = seq;
            }
            Ok(Some(room.riders[short].acked))
        }
        _ => Err(()),
    }
}

#[derive(Default)]
pub struct Rooms {
    rooms: Mutex<HashMap<Uuid, Arc<Mutex<Room>>>>,
}

type Who = (Uuid, String, Option<Uuid>, Option<Uuid>, bool);

impl Rooms {
    fn get(&self, session: Uuid) -> Option<Arc<Mutex<Room>>> {
        self.rooms.lock().expect("rooms lock").get(&session).cloned()
    }

    async fn load(db: &PgPool, session: Uuid) -> ApiResult<Vec<Who>> {
        let rows: Vec<Who> = sqlx::query_as(
            "SELECT u.id, u.display_name, x.lead_id, x.sweep_id, x.ended_at IS NOT NULL FROM group_sessions x
             JOIN session_riders r ON r.session_id = x.id JOIN users u ON u.id = r.user_id
             WHERE x.id = $1 AND r.left_at IS NULL ORDER BY r.joined_at",
        )
        .bind(session)
        .fetch_all(db)
        .await?;
        Ok(rows)
    }

    fn apply(room: &mut Room, rows: Vec<Who>) {
        for r in &mut room.riders {
            r.present = false;
        }
        for (user, name, lead, sweep, ended) in rows {
            room.lead = lead;
            room.sweep = sweep;
            room.ended |= ended;
            match room.short(user) {
                Some(i) => {
                    room.riders[i].present = true;
                    room.riders[i].name = name;
                }
                None if room.riders.len() < 255 => room.riders.push(Rider {
                    user,
                    name,
                    present: true,
                    speed: 0,
                    status: 0,
                    flags: 0,
                    seen: None,
                    acked: 0,
                    place: None,
                    at: None,
                    conn: 0,
                }),
                None => {}
            }
        }
        room.roster_version += 1;
    }

    /// Picks up a change to who's riding or who leads, for a room that exists.
    pub async fn refresh(&self, db: &PgPool, session: Uuid) -> ApiResult<()> {
        if let Some(room) = self.get(session) {
            let rows = Self::load(db, session).await?;
            Self::apply(&mut room.lock().expect("room lock"), rows);
        }
        Ok(())
    }

    pub fn end(&self, session: Uuid) {
        if let Some(room) = self.get(session) {
            room.lock().expect("room lock").ended = true;
        }
    }

    async fn open(&self, db: &PgPool, session: Uuid) -> ApiResult<Arc<Mutex<Room>>> {
        let rows = Self::load(db, session).await?;
        let room = self.rooms.lock().expect("rooms lock").entry(session).or_default().clone();
        let mut r = room.lock().expect("room lock");
        Self::apply(&mut r, rows);
        if r.conns == 0 {
            r.idle_since = Some(Instant::now());
        }
        drop(r);
        Ok(room)
    }

    /// Forgets rooms nobody has been connected to for a while. If they come back, their trail rebuilds it.
    pub fn sweep(&self) {
        let now = Instant::now();
        self.rooms.lock().expect("rooms lock").retain(|_, room| {
            let r = room.lock().expect("room lock");
            r.conns > 0 || (!r.ended && r.idle_since.is_some_and(|t| now.duration_since(t) < ROOM_IDLE))
        });
    }
}

pub fn spawn_sweeper(s: AppState) {
    tokio::spawn(async move {
        let mut n = 0u32;
        loop {
            tokio::time::sleep(Duration::from_secs(60)).await;
            s.live.sweep();
            n += 1;
            if n % 10 == 0 {
                // A session nobody ended: every phone is gone by now.
                let ended: Result<Vec<(Uuid,)>, _> =
                    sqlx::query_as("UPDATE group_sessions SET ended_at = now() WHERE ended_at IS NULL AND started_at < now() - interval '24 hours' RETURNING id")
                        .fetch_all(&s.db)
                        .await;
                match ended {
                    Ok(list) => list.into_iter().for_each(|(id,)| s.live.end(id)),
                    Err(e) => tracing::error!("ending old sessions: {e}"),
                }
            }
        }
    });
}

/// Counts this connection while it lives, however it ends.
struct Connected(Arc<Mutex<Room>>);

impl Drop for Connected {
    fn drop(&mut self) {
        let mut r = self.0.lock().expect("room lock");
        r.conns -= 1;
        if r.conns == 0 {
            r.idle_since = Some(Instant::now());
        }
    }
}

pub async fn socket(State(s): State<AppState>, auth: Auth, Path(session): Path<Uuid>, ws: WebSocketUpgrade) -> ApiResult<Response> {
    let (_, ended) = session_of(&s.db, session, auth.user).await?;
    if ended {
        return Err(ApiError::conflict("ended"));
    }
    let riding: Option<(Uuid,)> = sqlx::query_as("SELECT user_id FROM session_riders WHERE session_id = $1 AND user_id = $2 AND left_at IS NULL")
        .bind(session)
        .bind(auth.user)
        .fetch_optional(&s.db)
        .await?;
    riding.ok_or_else(ApiError::forbidden)?;
    let hidden = groups::hidden_from(&s.db, auth.user).await?;
    let room = s.live.open(&s.db, session).await?;
    let user = auth.user;
    Ok(ws.max_message_size(MAX_FRAME_BYTES).on_upgrade(move |sock| async move {
        if run(sock, room, user, hidden).await.is_none() {
            tracing::debug!("live socket closed");
        }
    }))
}

async fn send(sock: &mut WebSocket, frame: Message) -> Option<()> {
    tokio::time::timeout(SEND_TIMEOUT, sock.send(frame)).await.ok()?.ok()
}

fn ack_frame(seq: u32) -> Message {
    let mut out = vec![ACK];
    out.extend(seq.to_be_bytes());
    Message::Binary(Bytes::from(out))
}

async fn run(mut sock: WebSocket, room: Arc<Mutex<Room>>, user: Uuid, hidden: HashSet<Uuid>) -> Option<()> {
    let (short, conn, acked, roster, mut version) = {
        let mut r = room.lock().expect("room lock");
        let short = r.short(user)?;
        r.conns += 1;
        r.idle_since = None;
        r.last_conn += 1;
        let conn = r.last_conn;
        r.riders[short].conn = conn;
        (short, conn, r.riders[short].acked, r.roster_frame(&hidden), r.roster_version)
    };
    let _connected = Connected(room.clone());
    let mut welcome = vec![WELCOME];
    welcome.extend(acked.to_be_bytes());
    welcome.push(short as u8);
    send(&mut sock, Message::Binary(Bytes::from(welcome))).await?;
    send(&mut sock, Message::Binary(Bytes::from(roster))).await?;

    let mut tick = tokio::time::interval(TICK);
    let mut ping = tokio::time::interval(PING);
    ping.tick().await;
    let mut heard = Instant::now();
    let mut frames = 0u32;
    let mut budget = TRAIL_POINTS_PER_TICK;
    // An acknowledgement saved for the next tick once this one's budget is spent. The app sends no more trail
    // until it arrives.
    let mut held: Option<u32> = None;
    loop {
        tokio::select! {
            incoming = sock.recv() => match incoming?.ok()? {
                Message::Binary(f) => {
                    heard = Instant::now();
                    frames += 1;
                    let trail = f.first() == Some(&TRAIL);
                    if frames > MAX_FRAMES_PER_TICK || trail && held.is_some() {
                        return None;
                    }
                    let points = if trail { f.get(1).map_or(0, |c| u32::from(*c)) } else { 0 };
                    // Placing points on the line is CPU work under a lock: off the async threads.
                    let shared = room.clone();
                    let ack = tokio::task::spawn_blocking(move || {
                        let mut r = shared.lock().expect("room lock");
                        // A newer connection from this rider has taken over.
                        if r.riders[short].conn != conn {
                            return Err(());
                        }
                        take_frame(&mut r, short, &f, heard)
                    })
                    .await
                    .ok()?
                    .ok()?;
                    if let Some(seq) = ack {
                        budget = budget.saturating_sub(points);
                        if budget == 0 {
                            held = Some(seq);
                        } else {
                            send(&mut sock, ack_frame(seq)).await?;
                        }
                    }
                }
                Message::Close(_) => return None,
                Message::Pong(_) | Message::Ping(_) => heard = Instant::now(),
                Message::Text(_) => {}
            },
            _ = tick.tick() => {
                frames = 0;
                budget = TRAIL_POINTS_PER_TICK;
                if let Some(seq) = held.take() {
                    send(&mut sock, ack_frame(seq)).await?;
                }
                if heard.elapsed() > CLIENT_SILENT {
                    return None;
                }
                let (ended, stale, roster, frame) = {
                    let r = room.lock().expect("room lock");
                    let roster = (r.roster_version != version).then(|| (r.roster_version, r.roster_frame(&hidden)));
                    (r.ended, r.riders[short].conn != conn || !r.riders[short].present, roster, r.room_frame(short, &hidden, Instant::now()))
                };
                if ended {
                    send(&mut sock, Message::Binary(Bytes::from_static(&[ENDED]))).await?;
                    return None;
                }
                if stale {
                    return None;
                }
                if let Some((v, f)) = roster {
                    version = v;
                    send(&mut sock, Message::Binary(Bytes::from(f))).await?;
                }
                send(&mut sock, Message::Binary(Bytes::from(frame))).await?;
            },
            _ = ping.tick() => send(&mut sock, Message::Ping(Bytes::new())).await?,
        }
    }
}

/// The group a session belongs to and whether it's over, for a caller who's a member of that group.
async fn session_of(db: &PgPool, session: Uuid, user: Uuid) -> ApiResult<(Uuid, bool)> {
    let row: Option<(Uuid, bool)> = sqlx::query_as("SELECT group_id, ended_at IS NOT NULL FROM group_sessions WHERE id = $1").bind(session).fetch_optional(db).await?;
    let (group, ended) = row.ok_or_else(ApiError::not_found)?;
    groups::role_in(db, group, user).await?;
    Ok((group, ended))
}

async fn session_json(db: &PgPool, id: Uuid, viewer: Uuid) -> ApiResult<Value> {
    let (group, started_by, lead, sweep, started, ended): (Uuid, Option<Uuid>, Option<Uuid>, Option<Uuid>, i64, Option<i64>) = sqlx::query_as(
        "SELECT group_id, started_by, lead_id, sweep_id, (extract(epoch FROM started_at) * 1000)::bigint, (extract(epoch FROM ended_at) * 1000)::bigint
         FROM group_sessions WHERE id = $1",
    )
    .bind(id)
    .fetch_one(db)
    .await?;
    let hidden = groups::hidden_from(db, viewer).await?;
    let riders: Vec<(Uuid, String)> = sqlx::query_as(
        "SELECT u.id, u.display_name FROM session_riders r JOIN users u ON u.id = r.user_id WHERE r.session_id = $1 AND r.left_at IS NULL ORDER BY r.joined_at",
    )
    .bind(id)
    .fetch_all(db)
    .await?;
    let riders: Vec<Value> = riders.into_iter().filter(|r| !hidden.contains(&r.0)).map(|(u, n)| json!({"id": u, "name": n})).collect();
    Ok(json!({"id": id, "group": group, "started_by": started_by, "lead": lead, "sweep": sweep, "started_ms": started, "ended_ms": ended, "riders": riders}))
}

/// Starting a ride: the starter leads unless someone hands it over. A group has one live ride at a time.
pub async fn start(State(s): State<AppState>, auth: Auth, Path(group): Path<Uuid>) -> ApiResult<Json<Value>> {
    groups::role_in(&s.db, group, auth.user).await?;
    let id = Uuid::new_v4();
    let mut tx = s.db.begin().await?;
    let made: Option<(Uuid,)> = sqlx::query_as(
        "INSERT INTO group_sessions (id, group_id, started_by, lead_id) VALUES ($1, $2, $3, $3) ON CONFLICT (group_id) WHERE ended_at IS NULL DO NOTHING RETURNING id",
    )
    .bind(id)
    .bind(group)
    .bind(auth.user)
    .fetch_optional(&mut *tx)
    .await?;
    made.ok_or(ApiError::conflict("already_live"))?;
    sqlx::query("INSERT INTO session_riders (session_id, user_id) VALUES ($1, $2)").bind(id).bind(auth.user).execute(&mut *tx).await?;
    tx.commit().await?;
    Ok(Json(session_json(&s.db, id, auth.user).await?))
}

pub async fn get(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    session_of(&s.db, id, auth.user).await?;
    Ok(Json(session_json(&s.db, id, auth.user).await?))
}

async fn may_run(s: &AppState, id: Uuid, group: Uuid, user: Uuid) -> ApiResult<()> {
    let role = groups::role_in(&s.db, group, user).await?;
    let (started_by, lead): (Option<Uuid>, Option<Uuid>) = sqlx::query_as("SELECT started_by, lead_id FROM group_sessions WHERE id = $1").bind(id).fetch_one(&s.db).await?;
    if role.manages() || started_by == Some(user) || lead == Some(user) { Ok(()) } else { Err(ApiError::forbidden()) }
}

/// Hands over the lead or sweep; either can be nobody. `{"lead": "<id>"}`, `{"sweep": null}`.
pub async fn patch(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>, Json(b): Json<Value>) -> ApiResult<Json<Value>> {
    let (group, ended) = session_of(&s.db, id, auth.user).await?;
    if ended {
        return Err(ApiError::conflict("ended"));
    }
    may_run(&s, id, group, auth.user).await?;
    for (field, column) in [("lead", "lead_id"), ("sweep", "sweep_id")] {
        let Some(v) = b.get(field) else { continue };
        let rider = if v.is_null() { None } else { Some(v.as_str().and_then(|t| Uuid::parse_str(t).ok()).ok_or(ApiError::bad("bad_rider"))?) };
        if let Some(r) = rider {
            let riding: Option<(Uuid,)> = sqlx::query_as("SELECT user_id FROM session_riders WHERE session_id = $1 AND user_id = $2 AND left_at IS NULL").bind(id).bind(r).fetch_optional(&s.db).await?;
            riding.ok_or(ApiError::bad("not_riding"))?;
        }
        sqlx::query(&format!("UPDATE group_sessions SET {column} = $2 WHERE id = $1")).bind(id).bind(rider).execute(&s.db).await?;
    }
    s.live.refresh(&s.db, id).await?;
    Ok(Json(session_json(&s.db, id, auth.user).await?))
}

pub async fn join(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<Json<Value>> {
    let (_, ended) = session_of(&s.db, id, auth.user).await?;
    if ended {
        return Err(ApiError::conflict("ended"));
    }
    // Back after leaving: the clock still starts from the first join.
    sqlx::query("INSERT INTO session_riders (session_id, user_id) VALUES ($1, $2) ON CONFLICT (session_id, user_id) DO UPDATE SET left_at = NULL").bind(id).bind(auth.user).execute(&s.db).await?;
    s.live.refresh(&s.db, id).await?;
    Ok(Json(session_json(&s.db, id, auth.user).await?))
}

pub async fn leave(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<StatusCode> {
    session_of(&s.db, id, auth.user).await?;
    sqlx::query("UPDATE session_riders SET left_at = now() WHERE session_id = $1 AND user_id = $2 AND left_at IS NULL").bind(id).bind(auth.user).execute(&s.db).await?;
    sqlx::query("UPDATE group_sessions SET lead_id = NULL WHERE id = $1 AND lead_id = $2").bind(id).bind(auth.user).execute(&s.db).await?;
    sqlx::query("UPDATE group_sessions SET sweep_id = NULL WHERE id = $1 AND sweep_id = $2").bind(id).bind(auth.user).execute(&s.db).await?;
    // The last one out ends it.
    let over: Option<(Uuid,)> = sqlx::query_as(
        "UPDATE group_sessions x SET ended_at = now() WHERE x.id = $1 AND x.ended_at IS NULL
           AND NOT EXISTS (SELECT 1 FROM session_riders r WHERE r.session_id = x.id AND r.left_at IS NULL) RETURNING x.id",
    )
    .bind(id)
    .fetch_optional(&s.db)
    .await?;
    if over.is_some() {
        s.live.end(id);
    }
    s.live.refresh(&s.db, id).await?;
    Ok(StatusCode::NO_CONTENT)
}

pub async fn end(State(s): State<AppState>, auth: Auth, Path(id): Path<Uuid>) -> ApiResult<StatusCode> {
    let (group, _) = session_of(&s.db, id, auth.user).await?;
    may_run(&s, id, group, auth.user).await?;
    sqlx::query("UPDATE group_sessions SET ended_at = coalesce(ended_at, now()) WHERE id = $1").bind(id).execute(&s.db).await?;
    s.live.end(id);
    Ok(StatusCode::NO_CONTENT)
}
