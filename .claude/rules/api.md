---
paths:
  - "services/api/**"
---

# Group-ride server

- One Rust binary on Postgres 16. Migrations are in `migrations/` and run at start; add a new numbered file, never edit one that has shipped.
- `openapi.yaml` describes the API. Update it with any change to a route, request or response.
- **Released apps must keep working.** Before changing a response shape or a status code, check what the oldest app version still in use sends and expects (the client code is under `apps/android/app/src/main/java/com/arunprakashg/pitwall/groups/`, tagged by release). Add fields; don't remove or rename them.
- Tests are functional: the real router over HTTP against a real Postgres (see `README.md`). Each test makes its own database named `t_…` and doesn't drop it, so drop them or recreate the container between full runs.
- Store as little as possible about riders. Group routes are visible to that group only. Anything new the server keeps must be described in `apps/site/privacy/`.
- Never log tokens, secrets or exact locations.
- The server is AGPL-3.0-or-later; the rest of the repo is GPL-3.0-or-later.
