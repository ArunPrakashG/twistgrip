# Backend plan

Status: approved 2026-11-08, being built. The code is the truth for anything already built: see `services/api`, its `openapi.yaml` and `spec/ride-blob.md`.

Changed 2026-12-13 (#133, #134): the app no longer signs in or backs up to this server. Android's own backup keeps rides, and groups use a device account (a display name and a random secret, `POST /auth/device`). Email invites, public profiles and the global leaderboard are gone. The sync and Google sign-in endpoints stay for older app versions until a later cleanup. The sections below on sign-in, backup and public ranking are history.

## Why

1. **Uninstalling deletes every ride.** History can't be recreated, and this comes first.
2. **Riding efficiently should count for something.** An efficiency score, never a speed ranking.
3. **Riders ride together.** Groups give friends one place for the rides they did together, and a live view during them.
4. **One account across Android and iOS.**

## Rules that shape everything

1. **The phone stays the source of truth.** Recording, the cluster and analytics never wait on the network. Everything live is a view, and the synced ride is what counts.
2. **Sign-in is optional.** Without an account the app works as it does today.
3. **Speed never earns points.** No top speed, acceleration or 0 to 60 board anywhere.
4. **Public means no location.** Public profiles and the global leaderboard carry numbers only. Routes are visible only inside a group, and only for rides done together in that group.
5. **Live group rides show no positions.** Coordinates reach the server for the distance maths and are never sent to other riders' phones.
6. **Raw BLE frames and the VIN never leave the phone.**

## What exists today

| Fact | Consequence |
|---|---|
| Room `pitwall.db` v5: `ride`, `sample` (1 per second), `fill_up`, `alert_event`, `parking_spot` | This is what gets synced |
| `ride.id` is a local auto-increment | Needs a stable `uuid` first |
| `RideJoin` and `recountFuel` change finished rides | Sync has to handle edits and merged-away rides |
| `analytics/RiderMetrics.kt` already scores a ride: smoothness, throttle, anticipation, steadiness, gear fit, eco, stops, hard brakes | The rating starts from this. Its comment says the scales are first guesses |
| Gear-fit limits are fixed at 2,800 and 8,000 rpm | Wrong for other models, so they must move into `ModelProfile` |
| Only the RTR 310 is tested on a real bike | Other models can't be ranked fairly until they are |
| Privacy page says no account and nothing sent to us. `allowBackup="false"` | All policy text changes in the same release as sync |

## Stack

| Part | Choice |
|---|---|
| API and live server | One Rust binary: axum, tokio, sqlx. Live rooms in memory, rating jobs on a small background queue |
| Storage | Postgres for rows and blobs, no PostGIS |
| Contract | `services/api/openapi.yaml`, plus `services/api/spec/` for the ride blob and live frames, so iOS and Android build to one definition |
| Rating tests | Recorded rides with expected scores, kept in the repo and checked by every implementation |
| Android | OkHttp, kotlinx.serialization, WorkManager. The live socket runs inside the existing riding foreground service |
| iOS | `apps/ios/`, later. `core/protocol` is plain Kotlin, so it may be shareable through Kotlin Multiplatform |
| Email | Resend free tier with its own key. Confirm limits before relying on it |

## Accounts

Store email and name. Email invites need the email, and a name is needed to show riders to each other.

```
users(id uuid, email_enc, email_hash, name, display_name, avatar, created_at, deleted_at)
identities(provider, subject, user_id)   -- primary key (provider, subject)
sessions(token_hash, user_id, expires_at)
```

- **The account is our own UUID.** Google and Apple are only ways into it, so nothing depends on their IDs or on an email staying the same.
- **Same account on iOS:** Google's user ID is the same on both platforms when both clients sit in one Google Cloud project, so a Google login reaches the same UUID.
- **Sign in with Apple is required on iOS.** Apple's guideline 4.8 expects an equivalent privacy-focused option when an app offers third-party login. Riders can hide their email behind a relay address, so an Apple account can't be matched to a Google one by email. `identities` is a separate table so one user can hold both, and a signed-in rider can link the other provider in Settings.
- **Display name** defaults to the first name and can be edited. Email is never shown to other riders. Group members see only what the rider chose as a display name.
- **Email at rest:** encrypted, with a keyed hash for invite matching.
- Google setup needs a Web client ID and an Android client ID per signing certificate, including **Play app signing**. Missing that one makes sign-in work locally and fail on Play.

## Sync

Each ride uploads as a snapshot, replaced whole when it changes.

- **Metadata** in a row. **Samples** in one blob: columnar, delta-encoded, DEFLATE-compressed by the phone (decided in M1 over zstd: both phones ship it, so neither carries a native library), in a documented format iOS can write too.
- **Estimate, not measured:** 50 to 100 KB per riding hour, so 20 to 40 MB per rider per year at an hour a day. Measure on real rides and set a quota.
- `PUT /rides/{uuid}` with `rev`, idempotent, higher `rev` wins. `GET /changes?since=` returns metadata and tombstones. Samples download separately, newest first.
- Deletes and merges write tombstones so a restore can't bring them back.
- Demo rides never upload. Imported rides upload but never count towards a rating.
- Room v6 adds `uuid`, `rev`, `syncedRev`, `deletedAt`. First upload runs on Wi-Fi by default.

## Efficiency score

An efficiency score, shown per bike, with a breakdown of what raised or lowered it. It says how efficiently someone rides, and must never be presented as a safety rating, because it can't see lanes, signals or traffic.

| Criterion | How it's measured | Confidence |
|---|---|---|
| Efficiency | `Eco`: speed, revs, throttle and acceleration against what suits the bike. Main weight in the score | Rule of thumb, not fuel flow. Constants are first guesses |
| Real mileage | Compared with the same model at similar speeds | Weak. The fuel gauge is coarse, so it needs many km and acts as a check |
| Smoothness, throttle, steadiness | Already in `RiderMetrics` | Measured, scales unproven |
| Braking | Hard brakes per 100 km, stop smoothness, and throttle closed before braking. Already in `RiderMetrics` | Measured. Front and rear share one bit, so balance can't be scored |
| Engine braking | **New.** Throttle closed, in gear, slowing with brake off, as a share of total slowing | Inferred, needs testing on real rides |
| Shifting | Revs too low under load, too high, and rev jumps on downshift. Gear fit exists; shift quality is new | Inferred. **The clutch sends no signal**, so clutch use can only be guessed |

**As built (formula 3, `services/api/src/score.rs`):** efficiency 40, smoothness 10, throttle 5, steadiness 5, anticipation 8, stop smoothness 7, engine braking 10, gear choice 10, shifts 5. The efficiency part is the meter's mean, not the share of seconds above 0.6, so the steady 100 km/h cruise noted below isn't marked as zero. Steadiness compares speed with its mean over the last 30 s, so moving to another steady speed costs little; formula 1 compared it with the mean of the whole cruise. Hard brakes, stops of 0.5 g or more, cost up to 10 points past an allowance of 1 per 100 km, or 2 when the average is under 35 km/h; formula 2 counted every stop from 0.3 g. **Real mileage isn't in yet:** it needs other riders of the same model to compare with, so it comes with public scores or not at all. Scores are private until M5.

**Speed has no direct term.** There's no speed limit data and highways legitimately allow high speeds. Riding fast is already expensive through revs, throttle and drag, so it lowers the efficiency part by itself. With today's weights and every other part held at 90, a hand calculation gives about 90 for riding at 80 km/h and 61 to 65 at 150 km/h. Efficiency needs to stay a heavy weight for this to hold, so check it on real rides.

**Check for the reverse problem:** `Eco` marks a steady 100 km/h at 6,000 rpm as just under "economical" (0.59 against 0.6), which may be too harsh on normal highway riding. Tune this per model.

**Worked out in two places, to one formula.** Since solo rides stopped going to the server (#147), the app works out the rider's own 90-day score on the phone (`analytics/EfficiencyScore.kt`, #148), and the server still scores group rides (`score.rs`). The Kotlin port follows the Rust number for number; `services/api/spec/vectors/score-1.efficiency.json` pins one ride's parts and a five-ride overall, and a test on each side must reach it. Change both together and bump `FORMULA` in both: the server then scores its stored rides again on its next start, and the app works out again the scores it has kept. A phone score is easy to fake, which is fine while it's private; anything ranked between riders stays on the server.

**Fairness**
- Limits are per model, in `ModelProfile`.
- Leaderboards rank within a model, because a 160 and a 310 aren't comparable. Models not tested on a bike show as provisional.
- City traffic forces more braking than a highway, so events are normalised by speed band and distance.
- A rider appears after 300 km and 5 rides, on a rolling 90 days.

**Limits to be open about**
- An emergency stop that avoided a crash shouldn't be punished much, so the hard-brake penalty is capped.
- It can be gamed. Riding very slowly scores well, and uploads can be faked because bike frames aren't signed. Plausibility checks (speed, odometer and GPS agreeing) catch lazy fakes only.
- Thresholds are guesses until tested. Tune on real rides before any public ranking.

## Public profiles and global leaderboard

Opt-in. Show display name, bike model, km covered, ride count, days ridden and efficiency score with its breakdown. No route, map, place, ride times or dates finer than a month, since timing patterns give away routines too.

## Groups

Any rider can create a group with a title, description and avatar. No chat for now. Roles: owner, admin, member.

**Invites**
- By email. A pending invite is stored as the keyed hash. The email links to the app, and the invite also appears in the app when a verified email matches.
- **Also a share link,** because a rider using Apple's relay address will never match an invite sent to their real email.
- The inviter sees "invited" either way, so nobody can test whether an email has an account. Rate limited.

**What members see**
- Group leaderboard from the rides done together, with more detail than the global one.
- Analytics and the history of those rides, including routes.

**Only group rides count.** A solo ride never appears in a group, and joining a group ride is the consent to share it. This removes any per-member sharing setting and most of the risk of a group being used to watch someone.

- **Only the session counts.** A rider's ride is clipped to the time they were in the session. If their recording started before they joined, the route from home stays private.
- **Trimmed ends.** If a rider joins from home or rides home in the session, the first and last 1 km of their route are hidden from others.
- A rider can remove their ride from a group afterwards. Leaving a group removes their rides from its history.

**Required once people can post content.** Group names, descriptions, avatars and display names count as user-generated content for Play and App Store: report, block, remove member, terms of use, and a way for me to take content down.

## Group rides (live)

As built, the frames and the small changes from this section are in `services/api/spec/live.md`.

A member starts a session, others join. Every phone keeps recording locally as normal, and afterwards each ride links to the session through normal sync.

**Ride lead:** optional and set per ride, not per group. It defaults to whoever started the session and can be handed over during the ride. An optional sweep rider can be set the same way. The lead is a human reference only: gaps can be read against them, and someone ahead shows as "1.2 km ahead of lead". The distance maths doesn't use it.

**Honest view of the load:** performance isn't the hard part. Twenty riders sending a small frame every 2 seconds is trivial, and one 64 MB container could hold far more. The hard part is bad mobile signal, sleeping phones and restarts, and that's what this design targets.

**Two kinds of data**

| | Live state | Ride trail |
|---|---|---|
| Content | Speed, moving or stopped, engine state, fuel low | Line points every 100 m, stops, distance |
| When a frame is lost | Ignored, newest wins, never replayed | Queued on the phone and resent until acknowledged |

**Connection**
- WebSocket through Cloudflare, with binary frames. Ping every 25 s, because Cloudflare drops idle sockets at about 100 s.
- Reconnect with backoff and jitter, immediately when the network returns.
- On reconnect the phone sends its last acknowledged sequence number and queued trail. The server replies with the full current state. Duplicates are ignored by rider and sequence number.
- **Server restart:** rooms are in memory. A new server epoch tells phones to resend the session's trail, which rebuilds the room with no database writes while riding.
- **After the ride:** the synced rides replace everything live, so the group's history is correct even if the socket was down the whole ride.
- **Estimate:** under 1 MB per hour per rider. Measure it, along with battery use.

**What other riders see:** name, speed, status, gap and how old the data is. Status values: moving, stopped, engine off, no signal for 40 s. "No signal" must never look like "stopped". Useful alerts: rider stopped for a while, falling behind, low fuel.

**Live speed is a risk to the rating's purpose.** Seeing a friend's speed while riding invites racing and looking at the phone. Two changes keep it useful:
- Round live speed to the nearest 5 km/h and show the full list when the bike is stopped.
- While riding, deliver only important alerts through the cluster line and helmet audio, such as "Asha stopped". The cluster route exists only on the RTR 310 today.

**Distance between riders: the ride line**

Straight-line distance is easy but wrong on a winding road, and a phone would need everyone's coordinates to work it out. Instead:

1. The server builds a shared line from **whoever is furthest along right now**, adding a point every 100 m. No lead rider is needed. A fast rider going ahead simply extends the line, and others are measured on the same line when they reach that point.
2. Each rider's position is projected onto the nearest segment, searching only just ahead of their last match so loops and hairpins don't jump. That gives one number: metres along the line.
3. Every rider receives the same small message of numbers. The gap is `|a - b|`, which each phone subtracts itself.

No coordinates reach other phones, no per-viewer maths is needed, and the distance follows the road.

**A wrong turn:** when someone more than 150 m off the line has passed the point where they last matched it, they start a new branch from there. So if a fast rider takes a wrong road, the line they laid doesn't drag everyone else off: the first rider to continue on the real road opens a branch, and the riders behind them join it. Riders on the same branch get a measured gap. Riders on different branches show "on another road" with a rounded straight-line distance, because the measured gap across branches wasn't reliable enough.

Simulated on one synthetic winding road with hairpins, 3 riders, position every 2 s, GPS noise of 5 to 15 m:

| Case | Typical error | Worst 5% |
|---|---|---|
| Ride line, group spread out at normal pace | 14 to 28 m | 82 to 90 m |
| Ride line, one rider sprinting ahead | 5 to 41 m | 16 to 92 m |
| Riders still together after another rider's wrong turn, 2 runs at 10 m noise | 6 to 10 m | 11 to 29 m |
| Straight line, on the same winding road | 70 to 74 m | about 540 m |
| Across a wrong turn, line distance | 14 to 518 m | 533 m to 5.5 km |

The last row is why gaps across branches aren't shown as measured. With 30% of updates lost at normal pace, typical error was 34 m and worst 5% was 117 m. Point spacing matters: 25 m points made it worse (129 m at 15 m noise), because GPS jitter adds false length.

These are simulated results, not real roads, and real GPS errors are correlated. Test on a real ride and show gaps rounded to 100 m. Two riders arriving from different places have no shared line until they meet it, so they get the straight-line fallback until then. Where GPS drops out, the phone continues using the bike's odometer.

## Security

| Layer | What |
|---|---|
| Encryption | Server-side: sample blobs, email and parking spots with AES-256-GCM, per-user keys wrapped by a master key in `.env`. End-to-end isn't possible, because rating and group analytics need the server to read rides |
| Backups | Nightly encrypted `pg_dump` to Cloudflare R2, scheduled restore test |
| Access | One function decides who can read a ride, with functional tests for group membership and session clipping. This is the riskiest code in the project |
| Live | Coordinates in memory only, discarded when the session ends. No coordinates or tokens in logs |
| Deletion | In-app and web. Rows go immediately, backups age out in 30 days |

**Limit:** this protects against a leaked database or backup, not a compromised running server, and whoever runs the server could technically read routes. The privacy page has to say so.

## Play, App Store and legal

- Data safety: name, email, location, shared with other users only when the rider joins a group ride.
- Account deletion in-app and at a public web URL.
- Privacy page and store listing rewritten. Background location disclosure and declaration updated, with a new video.
- User-generated content rules, as above.
- India's DPDP Act applies to names, emails and location. Get it checked before opening public features.
- Apple Developer account for iOS: **a paid cost, your call when the time comes.**
- Expect harder reviews. **Don't stack submissions while one is in review.**

## Milestones

1. **M1: Backup and restore, with accounts.** Off-site backups, API, Google sign-in, Room migration, sync, restore, account deletion, policy text. Done when, on a real phone, uninstall, reinstall and sign-in bring back every ride and its analytics.
2. **M2: Efficiency score, private.** Add engine braking, shifting and per-model limits on your own rides. Port to Rust and calculate on the server. Each rider sees only their own score, with its breakdown. Done when the scores match how you know you rode.
3. **M3: Groups.** Create, invite, group leaderboard, analytics and history of group rides, reporting and blocking. Useful only once M4 can create group rides, so M3 and M4 ship together.
4. **M4: Live group rides.** Sessions, per-ride lead, ride line. Done when a real ride with friends survives signal loss and the history afterwards is correct.
5. **M5: Public profiles and global leaderboard.** Last on purpose: Play shows 2 installs, so a global board would look empty, while groups work with a few friends. Also needs tuned scoring first.
6. **iOS:** after M2 at the earliest, once the blob format and rating are stable. Bluetooth behaviour on iOS is untested and could change this.

Not planned: TVS or partner data, until someone asks.

## Open decisions

1. **Live speed:** round it and hold the full list for stops, as above, or show exact speed at all times.
2. **Project framing:** the site says personal and non-commercial. Holding other people's identity and location for groups is a long-term duty. A shutdown path (export everything, notice period) should be written before public launch.
