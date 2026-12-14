# Twistgrip API

Accounts and ride backup, one Rust binary. The plan is [docs/BACKEND-PLAN.md](../../docs/BACKEND-PLAN.md), the contract is [openapi.yaml](openapi.yaml), and the sample format is [spec/ride-blob.md](spec/ride-blob.md).

## Functional tests

They run the real router over HTTP against a real Postgres. Google is replaced only by a local key server, so token checks run unchanged.  Every test makes its own database in that tmpfs, so recreate the container now and then: it gets killed when it runs out of memory, and the tests then fail with `UnexpectedEof`.

```bash
docker run -d --name tg-pg --tmpfs /var/lib/postgresql/data -e POSTGRES_PASSWORD=test -p 127.0.0.1:55433:5432 --memory 768m postgres:16-alpine
```

```bash
TEST_DATABASE_URL=postgres://postgres:test@127.0.0.1:55433/postgres cargo test
```

The Android group flows also run against this server. Start `cargo run --example e2e_server` with `DATABASE_URL` set, which prints `TWISTGRIP_E2E_URL`, `TWISTGRIP_E2E_TOKEN` and `TWISTGRIP_E2E_TOKEN2` for two riders. Export them and run `./gradlew :app:testDebugUnitTest --tests '*Group*FlowTest*'` in `apps/android`. Without them those tests skip.

## Running it

The `Dockerfile` here builds one small image. The binary reads its settings from the environment:

| Variable | Required | What it is |
|---|---|---|
| `DATABASE_URL` | yes | Postgres 16 connection string. Migrations run at start. |
| `MASTER_KEY` | yes | 32 random bytes in base64, e.g. `openssl rand -base64 32`. Encrypts ride data at rest. **Losing it makes every stored ride unreadable, so keep a copy somewhere other than the server.** |
| `GOOGLE_CLIENT_IDS` | yes | Comma-separated Google OAuth client IDs whose ID tokens are accepted (your own Web client ID). |
| `PORT` | no | Listen port, default 8080. |
| `GOOGLE_JWKS_URL` | no | **Tests only.** Points token checks at a local key server. Never set it in production. |

Put it behind a TLS-terminating reverse proxy that routes `/api/*` to it. WebSockets for live rides need the proxy to allow upgrades.

## Reports and takedowns

Filing a report logs a line ("a report was filed"). Read them, and take something down, in the database:

```sql
SELECT r.created_at, r.subject_group, r.subject_user, r.reason FROM reports r ORDER BY r.created_at DESC LIMIT 20;
UPDATE groups SET removed_at = now() WHERE id = '<group>';            -- answers 404 to everyone from now on
UPDATE groups SET avatar = NULL, avatar_type = NULL WHERE id = '<group>';  -- just the picture
UPDATE users SET display_name = 'Rider' WHERE id = '<user>';          -- just a name
DELETE FROM users WHERE id = '<user>';                                -- closes the account, and everything under it
```

## Backups

Back up the database off the server, encrypted, and test a restore now and then. Keep `MASTER_KEY` with the backups' own key in a password manager: without it, a restored database is unreadable.
