//! The efficiency score: how efficiently a rider uses a bike, never a safety rating. See docs/BACKEND-PLAN.md.
//!
//! The first half follows the app's `RiderMetrics`, `Eco` and `Braking` number for number, and
//! `spec/vectors/score-1.*` keeps the two equal. Engine braking and shift quality exist only here.
//! Speed has no direct term: riding fast costs revs and throttle, and that alone lowers the efficiency part.

use std::collections::BTreeMap;
use std::time::Duration;

use axum::Json;
use axum::extract::State;
use serde::Serialize;
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

use crate::auth::Auth;
use crate::blob::{self, Sample};
use crate::crypto::Crypto;
use crate::error::ApiResult;
use crate::{AppState, now_s};

/// Bump this when the sums change. The server then scores every stored ride again on its next start.
pub const FORMULA: i32 = 3;
pub const WINDOW_DAYS: i64 = 90;
const MIN_KM: f64 = 300.0;
const MIN_RIDES: usize = 5;
/// Below this share of the weights there's too little riding to call it a score.
const MIN_WEIGHT: i64 = 50;

/// First guesses for each model, to tune on real rides. Only the RTR 310 has been ridden with the app.
pub struct Limits {
    pub sweet_kmh: i32,
    pub lug_rpm: i32,
    pub over_rpm: i32,
    pub tested: bool,
}

pub fn limits(model: &str) -> Limits {
    match model {
        "rtr310" => Limits { sweet_kmh: 60, lug_rpm: 2_800, over_rpm: 8_000, tested: true },
        "rr310" | "apache-n597" => Limits { sweet_kmh: 60, lug_rpm: 2_800, over_rpm: 8_000, tested: false },
        "rtr160-180" | "apache-newer" => Limits { sweet_kmh: 50, lug_rpm: 2_500, over_rpm: 8_000, tested: false },
        _ => Limits { sweet_kmh: 60, lug_rpm: 2_800, over_rpm: 8_000, tested: false },
    }
}

const KMH_PER_S_PER_G: f64 = 3.6 * 9.81;
const REFERENCE_G: f64 = 0.8;

fn speed(s: &Sample) -> i32 {
    s.speed_kmh.unwrap_or(0)
}

/// `Math.round` in Kotlin. Rust's own rounds halves away from zero, which only differs below zero, but stay exact.
fn round(x: f64) -> i32 {
    (x + 0.5).floor() as i32
}

/// The highest throttle reading that still means shut. The RTR 310's sensor never reads 0: it sits at
/// 5 to 7 % with the grip fully closed. Same as the app's `THROTTLE_CLOSED_PCT`.
const THROTTLE_CLOSED_PCT: i32 = 8;

/// How far back a cruise's speed is compared. Same as the app's `STEADY_WINDOW_MS`.
const STEADY_WINDOW_MS: i64 = 30_000;

/// 100 at zero, easing down: 1.0 of `x` is about 37.
fn score(x: f64) -> i32 {
    round(100.0 * (-x).exp()).clamp(0, 100)
}

fn eco_instant(kmh: i32, rpm: i32, gear: i32, throttle: i32, brake: bool, accel: f32, sweet: i32) -> Option<f32> {
    if kmh < 5 {
        return None;
    }
    if brake {
        return Some(0.1);
    }
    if throttle <= THROTTLE_CLOSED_PCT && gear >= 1 && rpm > 1_500 && kmh >= 20 {
        return Some(1.0);
    }
    let sweet = sweet.clamp(35, 90);
    let z = (kmh - sweet) as f32 / 28.0;
    let speed_fit = 0.15f32.max(f64::from(-z * z).exp() as f32);
    let rpm_fit = match rpm {
        r if r < 1_500 => 0.3,
        r if r < 3_000 => 0.3 + 0.7 * (r - 1_500) as f32 / 1_500.0,
        r if r <= 5_500 => 1.0,
        r if r < 9_000 => 1.0 - 0.8 * (r - 5_500) as f32 / 3_500.0,
        _ => 0.2,
    };
    let throttle_fit = match throttle {
        t if t <= 25 => 1.0,
        t if t < 80 => 1.0 - 0.7 * (t - 25) as f32 / 55.0,
        _ => 0.3,
    };
    let pull = match accel {
        a if a > 10.0 => 0.4,
        a if a > 6.0 => 0.6,
        a if a < -9.0 => 0.3,
        _ => 1.0,
    };
    Some((0.4 * speed_fit + 0.3 * rpm_fit + 0.3 * throttle_fit) * pull)
}

/// (share of seconds at or above the app's "economical" line, in %; mean eco value, in %).
fn eco(list: &[Sample], sweet: i32) -> (Option<i32>, Option<i32>) {
    const ALPHA: f32 = 0.25;
    let mut value: Option<f32> = None;
    let (mut last_speed, mut last_ms) = (-1, 0i64);
    let (mut n, mut good, mut sum) = (0, 0, 0.0f64);
    for s in list {
        let kmh = speed(s);
        let dt = (s.t_ms - last_ms) as f32 / 1000.0;
        let accel = if last_speed >= 0 && (0.05..=1.5).contains(&dt) { (kmh - last_speed) as f32 / dt } else { 0.0 };
        last_speed = kmh;
        last_ms = s.t_ms;
        let x = eco_instant(kmh, s.rpm.unwrap_or(0), s.gear.unwrap_or(0), s.throttle_pct.unwrap_or(0), s.brake == Some(true), accel, sweet);
        value = match (x, value) {
            (None, _) => None,
            (Some(x), None) => Some(x),
            (Some(x), Some(v)) if (x - v).abs() < 1e-4 => Some(x),
            (Some(x), Some(v)) => Some(v + ALPHA * (x - v)),
        };
        if let Some(v) = value {
            n += 1;
            sum += f64::from(v);
            if v >= 0.6 {
                good += 1;
            }
        }
    }
    if n >= 60 { (Some(round(f64::from(good) * 100.0 / f64::from(n))), Some(round(sum * 100.0 / f64::from(n)))) } else { (None, None) }
}

/// The peak from which a stop is hard, in g. Same as the app's `BrakeLevel.HARD`; softer stops are ordinary riding.
const HARD_G: f64 = 0.50;

fn hard_brakes(list: &[Sample]) -> i32 {
    let g = |i: usize| -> f64 {
        let (a, b) = (&list[i - 1], &list[i]);
        let (Some(sa), Some(sb)) = (a.speed_kmh, b.speed_kmh) else { return 0.0 };
        let dt = (b.t_ms - a.t_ms) as f64 / 1000.0;
        if dt <= 0.0 || dt > 1.5 {
            return 0.0;
        }
        f64::from(sa - sb) / dt / KMH_PER_S_PER_G
    };
    let (mut out, mut i) = (0, 1);
    while i < list.len() {
        if g(i) < 0.30 {
            i += 1;
            continue;
        }
        let start = i - 1;
        let mut end = i;
        let mut peak = g(i);
        while end + 1 < list.len() && g(end + 1) >= 0.20 {
            end += 1;
            peak = peak.max(g(end));
        }
        let (from, to) = (speed(&list[start]), speed(&list[end]));
        let rebound = list.get(end + 1).and_then(|s| s.speed_kmh).is_some_and(|v| v > to + 8);
        if from >= 20 && from - to >= 12 && !rebound && peak >= HARD_G {
            out += 1;
        }
        i = end + 1;
    }
    out
}

struct Stop {
    avg_g: f64,
    peak_g: f64,
    jerk_g: Option<f64>,
}

fn stops(list: &[Sample]) -> Vec<Stop> {
    let braked = |i: usize| list[i].brake == Some(true);
    let mut out = Vec::new();
    for j in 1..list.len() {
        if list[j].speed_kmh.unwrap_or(99) > 5 || speed(&list[j - 1]) <= 5 {
            continue;
        }
        let mut last = j;
        while last > 0 && j - last <= 3 && !braked(last) {
            last -= 1;
        }
        if !braked(last) {
            continue;
        }
        let mut onset = last;
        while onset > 0 && (braked(onset - 1) || (onset > 1 && braked(onset - 2))) {
            onset -= 1;
        }
        if (onset..j).any(|a| speed(&list[a + 1]) > speed(&list[a]) + 1) {
            continue;
        }
        let v0 = list[onset].speed_kmh.unwrap_or(0);
        if v0 < 30 || onset >= j {
            continue;
        }
        let secs = (list[j].t_ms - list[onset].t_ms) as f64 / 1000.0;
        let mut dist = 0.0;
        for i in onset + 1..=j {
            let (Some(a), Some(b)) = (list[i - 1].speed_kmh, list[i].speed_kmh) else { continue };
            let dt = (list[i].t_ms - list[i - 1].t_ms) as f64 / 1000.0;
            if (0.0..=1.5).contains(&dt) {
                dist += f64::from(a + b) / 2.0 / 3.6 * dt;
            }
        }
        let per_sec: Vec<f64> = (onset + 1..=j)
            .map(|i| f64::from(speed(&list[i - 1]) - speed(&list[i])) / 3.6 / 9.81 / ((list[i].t_ms - list[i - 1].t_ms) as f64 / 1000.0).max(0.5))
            .collect();
        let jerk_g = (per_sec.len() >= 3).then(|| per_sec.windows(2).map(|w| (w[1] - w[0]).abs()).sum::<f64>() / (per_sec.len() - 1) as f64);
        if secs > 0.0 && dist > 0.0 {
            out.push(Stop { avg_g: (f64::from(v0) / 3.6 / 9.81) / secs, peak_g: per_sec.iter().copied().fold(f64::NEG_INFINITY, f64::max), jerk_g });
        }
    }
    out
}

/// One ride's measures, 0 to 100. `None` means too little of that kind of riding to judge.
#[derive(Debug, Default, Clone, Serialize)]
pub struct Metrics {
    pub moving_s: i64,
    pub hard_brakes: i32,
    pub smooth: Option<i32>,
    pub throttle: Option<i32>,
    pub anticipation: Option<i32>,
    pub steady: Option<i32>,
    pub gear_fit: Option<i32>,
    /// The app's figure, the share of seconds it calls economical. The score uses [Metrics::eco] instead.
    pub eco_share: Option<i32>,
    /// The mean of the same meter, so a steady highway cruise just under the line isn't marked as zero.
    pub eco: Option<i32>,
    pub stop_smooth: Option<i32>,
    pub grip: Option<i32>,
    pub engine_braking: Option<i32>,
    pub shifts: Option<i32>,
}

pub fn metrics(list: &[Sample], limits: &Limits) -> Metrics {
    let moving = list.iter().filter(|s| speed(s) > 5).count() as i64;
    let mut m = Metrics { moving_s: moving, hard_brakes: hard_brakes(list), ..Default::default() };
    if moving < 60 {
        return m;
    }

    let (mut jerk2, mut jerk_n, mut twitch, mut twitch_n) = (0.0, 0, 0.0, 0);
    let mut prev_a: Option<f64> = None;
    for w in list.windows(2) {
        let (a, b) = (&w[0], &w[1]);
        let dt = (b.t_ms - a.t_ms) as f64 / 1000.0;
        let (Some(sa), Some(sb)) = (a.speed_kmh, b.speed_kmh) else {
            prev_a = None;
            continue;
        };
        if dt <= 0.0 || dt > 1.5 || (sa <= 5 && sb <= 5) {
            prev_a = None;
            continue;
        }
        let acc = f64::from(sb - sa) / 3.6 / dt;
        if let Some(p) = prev_a {
            jerk2 += ((acc - p) / dt).powi(2);
            jerk_n += 1;
        }
        prev_a = Some(acc);
        if let (Some(ta), Some(tb)) = (a.throttle_pct, b.throttle_pct) {
            twitch += f64::from((tb - ta).abs()) / dt;
            twitch_n += 1;
        }
    }
    if jerk_n >= 30 {
        let rms = (jerk2 / f64::from(jerk_n)).sqrt();
        m.smooth = Some(score((rms - 0.35).max(0.0) / 1.5));
    }
    if twitch_n >= 30 {
        m.throttle = Some(score(twitch / f64::from(twitch_n) / 12.0));
    }

    let (mut presses, mut led) = (0, 0);
    for i in 1..list.len() {
        if list[i].brake == Some(true) && list[i - 1].brake != Some(true) && speed(&list[i]) > 15 {
            presses += 1;
            if (i.saturating_sub(2)..i).all(|k| list[k].throttle_pct.unwrap_or(0) <= THROTTLE_CLOSED_PCT) {
                led += 1;
            }
        }
    }
    if presses >= 3 {
        m.anticipation = Some(round(f64::from(led) * 100.0 / f64::from(presses)));
    }

    // On cruises of 20 s or more, how far speed strays from its mean over the last STEADY_WINDOW_MS. Moving to
    // another steady speed costs little, and wandering around one still counts.
    let (mut dev_sum, mut dev_n) = (0.0, 0usize);
    for run in list.split(|s| speed(s) < 40 || s.throttle_pct.unwrap_or(0) > 60).filter(|run| run.len() >= 20) {
        let (mut first, mut sum) = (0, 0i64);
        for (i, s) in run.iter().enumerate() {
            sum += i64::from(speed(s));
            while s.t_ms - run[first].t_ms >= STEADY_WINDOW_MS {
                sum -= i64::from(speed(&run[first]));
                first += 1;
            }
            let mean = sum as f64 / (i - first + 1) as f64;
            dev_sum += (f64::from(speed(s)) - mean).abs() / mean;
        }
        dev_n += run.len();
    }
    if dev_n >= 60 {
        m.steady = Some(score(dev_sum / dev_n as f64 / 0.10));
    }

    let (mut lug, mut over, mut in_gear) = (0, 0, 0);
    for s in list {
        let (Some(v), Some(r)) = (s.speed_kmh, s.rpm) else { continue };
        if v <= 5 || s.gear.unwrap_or(0) < 1 {
            continue;
        }
        in_gear += 1;
        if r < limits.lug_rpm && s.throttle_pct.unwrap_or(0) >= 35 {
            lug += 1;
        }
        if r > limits.over_rpm {
            over += 1;
        }
    }
    if in_gear >= 60 {
        let bad = 250.0 * f64::from(lug) / f64::from(in_gear) + 150.0 * f64::from(over) / f64::from(in_gear);
        m.gear_fit = Some((100.0 - bad).clamp(0.0, 100.0) as i32);
    }

    (m.eco_share, m.eco) = eco(list, limits.sweet_kmh);

    let all = stops(list);
    let calm: Vec<f64> = all.iter().filter(|s| s.peak_g < 0.5).filter_map(|s| s.jerk_g).collect();
    if calm.len() >= 3 {
        m.stop_smooth = Some(score(calm.iter().sum::<f64>() / calm.len() as f64 / 0.25));
    }
    let hard: Vec<f64> = all.iter().filter(|s| s.peak_g >= 0.5).map(|s| (s.avg_g / REFERENCE_G).clamp(0.0, 1.0)).collect();
    if !hard.is_empty() {
        m.grip = Some(round(hard.iter().sum::<f64>() / hard.len() as f64 * 100.0));
    }

    m.engine_braking = engine_braking(list);
    m.shifts = shifts(list, limits);
    m
}

/// Of all the slowing done with the throttle shut, the share done by the engine: in gear, brake off, revs up.
/// Revs near idle while slowing in gear mean the clutch is in, which the bike doesn't report directly.
/// Weighted by the energy each second took off. A share of 60% or more scores full marks, because a stop still
/// needs the brake. Inferred, and needs checking on real rides.
fn engine_braking(list: &[Sample]) -> Option<i32> {
    let (mut engine, mut total, mut secs) = (0.0, 0.0, 0);
    for w in list.windows(2) {
        let (a, b) = (&w[0], &w[1]);
        let (Some(sa), Some(sb)) = (a.speed_kmh, b.speed_kmh) else { continue };
        let dt = (b.t_ms - a.t_ms) as f64 / 1000.0;
        if dt <= 0.0 || dt > 1.5 || sb >= sa || sa < 15 || b.throttle_pct.unwrap_or(100) > THROTTLE_CLOSED_PCT {
            continue;
        }
        let energy = f64::from(sa * sa - sb * sb);
        total += energy;
        secs += 1;
        if b.brake != Some(true) && b.gear.unwrap_or(0) >= 1 && b.rpm.unwrap_or(0) >= 1_800 {
            engine += energy;
        }
    }
    (secs >= 30).then(|| round((engine / total / 0.6 * 100.0).min(100.0)))
}

/// Gear changes that landed badly: an upshift into lugging, or a downshift that sent the revs over the limit
/// or jumped them hard. One sample a second, so this sees where a shift ended up, not how it was done.
fn shifts(list: &[Sample], limits: &Limits) -> Option<i32> {
    let (mut all, mut bad) = (0, 0);
    for w in list.windows(2) {
        let (a, b) = (&w[0], &w[1]);
        let (Some(ga), Some(gb), Some(ra), Some(rb)) = (a.gear, b.gear, a.rpm, b.rpm) else { continue };
        if ga < 1 || gb < 1 || ga == gb || speed(a) <= 5 || speed(b) <= 5 || b.t_ms - a.t_ms > 1_500 {
            continue;
        }
        all += 1;
        let landed_badly = if gb > ga {
            rb < limits.lug_rpm && b.throttle_pct.unwrap_or(0) >= 35
        } else {
            rb > limits.over_rpm || rb - ra > 3_000
        };
        if landed_badly {
            bad += 1;
        }
    }
    (all >= 10).then(|| round(100.0 - 100.0 * f64::from(bad) / f64::from(all)))
}

/// Efficiency carries the score, and that's what makes fast riding cost points without a speed term.
/// Real mileage isn't here yet: it needs other riders of the same model to compare with.
const WEIGHTS: [(&str, i64); 9] = [
    ("eco", 40),
    ("smooth", 10),
    ("throttle", 5),
    ("steady", 5),
    ("anticipation", 8),
    ("stop_smooth", 7),
    ("engine_braking", 10),
    ("gear_fit", 10),
    ("shifts", 5),
];

fn parts_json(m: &Metrics) -> Value {
    json!({"eco": m.eco, "smooth": m.smooth, "throttle": m.throttle, "steady": m.steady, "anticipation": m.anticipation,
        "stop_smooth": m.stop_smooth, "engine_braking": m.engine_braking, "gear_fit": m.gear_fit, "shifts": m.shifts})
}

/// A city ride needs more hard stops than a highway one, so it gets more allowance. The penalty is capped,
/// because a stop that avoided a crash shouldn't cost much.
fn brake_penalty(hard_brakes: i64, km: f64, moving_s: i64) -> f64 {
    if km < 1.0 {
        return 0.0;
    }
    let avg_kmh = km / (moving_s.max(1) as f64 / 3600.0);
    let allowed = if avg_kmh < 35.0 { 2.0 } else { 1.0 };
    (hard_brakes as f64 * 100.0 / km - allowed).clamp(0.0, 10.0)
}

/// The score from `(parts, moving seconds)` per ride: each part's mean weighted by time ridden.
pub fn overall(rides: &[(Value, i64)], hard_brakes: i64, km: f64) -> Option<(i32, BTreeMap<&'static str, i32>)> {
    let moving_s: i64 = rides.iter().map(|r| r.1).sum();
    let mut parts = BTreeMap::new();
    let (mut sum, mut weight) = (0.0, 0);
    for (name, w) in WEIGHTS {
        let scored: Vec<(f64, i64)> = rides.iter().filter_map(|(p, s)| p[name].as_f64().map(|v| (v, *s))).collect();
        let time: i64 = scored.iter().map(|x| x.1).sum();
        if time == 0 {
            continue;
        }
        let mean = scored.iter().map(|(v, s)| v * *s as f64).sum::<f64>() / time as f64;
        parts.insert(name, round(mean));
        sum += mean * w as f64;
        weight += w;
    }
    if weight < MIN_WEIGHT {
        return None;
    }
    Some((round((sum / weight as f64 - brake_penalty(hard_brakes, km, moving_s)).clamp(0.0, 100.0)), parts))
}

/// Saves one ride's score, in the caller's transaction when there is one.
/// A ride's scored parts, worked out before any database work so the decoding slot isn't held through it.
pub struct Scored {
    moving_s: i64,
    hard_brakes: i32,
    parts: serde_json::Value,
}

pub fn scored(samples: &[Sample], model: &str) -> Scored {
    let m = metrics(samples, &limits(model));
    Scored { moving_s: m.moving_s, hard_brakes: m.hard_brakes, parts: parts_json(&m) }
}

pub async fn save(c: &mut sqlx::PgConnection, user: Uuid, ride: Uuid, samples: &[Sample], model: &str) -> Result<(), sqlx::Error> {
    store(c, user, ride, &scored(samples, model)).await
}

pub async fn store(c: &mut sqlx::PgConnection, user: Uuid, ride: Uuid, m: &Scored) -> Result<(), sqlx::Error> {
    sqlx::query(
        "INSERT INTO ride_scores (user_id, uuid, formula, moving_s, hard_brakes, parts) VALUES ($1, $2, $3, $4, $5, $6)
         ON CONFLICT (user_id, uuid) DO UPDATE SET formula = $3, moving_s = $4, hard_brakes = $5, parts = $6",
    )
    .bind(user)
    .bind(ride)
    .bind(FORMULA)
    .bind(m.moving_s)
    .bind(m.hard_brakes)
    .bind(sqlx::types::Json(&m.parts))
    .execute(c)
    .await?;
    Ok(())
}

/// After a formula change, and for rides from before scoring: one ride at a time, so riders don't notice.
pub fn spawn_backfill(db: PgPool, crypto: Crypto) {
    tokio::spawn(async move {
        let (mut user, mut ride) = (Uuid::nil(), Uuid::nil());
        loop {
            let next: Result<Option<(Uuid, Uuid, Option<String>, Vec<u8>, Vec<u8>)>, _> = sqlx::query_as(
                "SELECT r.user_id, r.uuid, r.meta->>'model', r.samples_enc, u.dek_wrapped
                 FROM rides r JOIN users u ON u.id = r.user_id LEFT JOIN ride_scores s ON s.user_id = r.user_id AND s.uuid = r.uuid
                 WHERE r.samples_enc IS NOT NULL AND NOT r.deleted AND (s.formula IS NULL OR s.formula <> $1) AND (r.user_id, r.uuid) > ($2, $3)
                 ORDER BY r.user_id, r.uuid LIMIT 1",
            )
            .bind(FORMULA)
            .bind(user)
            .bind(ride)
            .fetch_optional(&db)
            .await;
            let (u, r, model, sealed, wrapped) = match next {
                Ok(Some(row)) => row,
                Ok(None) => return,
                Err(e) => return tracing::error!("scoring old rides: {e}"),
            };
            (user, ride) = (u, r);
            let samples = crypto.unwrap_dek(u, &wrapped).and_then(|dek| dek.open(&crate::sync::samples_aad(u, r), &sealed)).and_then(|b| blob::decode(&b));
            let Some(samples) = samples else {
                tracing::error!("can't read samples to score ride {r}");
                continue;
            };
            let Ok(mut c) = db.acquire().await else { return };
            if let Err(e) = save(&mut c, u, r, &samples, model.as_deref().unwrap_or("")).await {
                tracing::error!("scoring ride {r}: {e}");
            }
            tokio::time::sleep(Duration::from_millis(50)).await;
        }
    });
}

/// Below this a score says more about one ride than about the rider.
pub fn enough_riding(km: f64, rides: usize) -> bool {
    km >= MIN_KM && rides >= MIN_RIDES
}

/// `GET /me/score`: per bike over the last 90 days. Private; only a rider who opts in shows it to anyone.
pub async fn get(State(s): State<AppState>, auth: Auth) -> ApiResult<Json<Value>> {
    let since = (now_s() - WINDOW_DAYS * 86_400) * 1_000;
    let rows: Vec<(Option<String>, f64, i64, i32, sqlx::types::Json<Value>)> = sqlx::query_as(
        "SELECT r.meta->>'model', r.distance_km, s.moving_s, s.hard_brakes, s.parts FROM ride_scores s
         JOIN rides r ON r.user_id = s.user_id AND r.uuid = s.uuid WHERE s.user_id = $1 AND NOT r.deleted AND r.start_ms >= $2",
    )
    .bind(auth.user)
    .bind(since)
    .fetch_all(&s.db)
    .await?;
    let mut by_model: BTreeMap<String, Vec<_>> = BTreeMap::new();
    for (model, km, moving, hard, parts) in rows {
        by_model.entry(model.unwrap_or_default()).or_default().push((km, moving, hard, parts.0));
    }
    let bikes: Vec<Value> = by_model
        .into_iter()
        .map(|(model, rides)| {
            let km: f64 = rides.iter().map(|r| r.0).sum();
            let hard: i64 = rides.iter().map(|r| i64::from(r.2)).sum();
            let ready = enough_riding(km, rides.len());
            let parts: Vec<(Value, i64)> = rides.iter().map(|r| (r.3.clone(), r.1)).collect();
            let scored = if ready { overall(&parts, hard, km) } else { None };
            json!({
                "model": model, "provisional": !limits(&model).tested, "km": km, "rides": rides.len(),
                "score": scored.as_ref().map(|x| x.0), "parts": scored.as_ref().map(|x| &x.1),
                "hard_brakes_per_100km": (scored.is_some() && km > 0.0).then(|| hard as f64 * 100.0 / km),
            })
        })
        .collect();
    Ok(Json(json!({"formula": FORMULA, "window_days": WINDOW_DAYS, "min_km": MIN_KM, "min_rides": MIN_RIDES, "bikes": bikes})))
}
