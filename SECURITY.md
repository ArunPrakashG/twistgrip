# Security

Please report security problems privately, by email to support@arunprakashg.com, not in a public issue. Include what you found, how to reproduce it, and what it lets someone do.

In scope:

- The server in `services/api/`, including sign-in, sessions, groups, live rides and backups.
- The Android, iPhone and Wear OS apps, including what they store on the phone and what they send.

Out of scope:

- The bike itself. The RTR 310's Bluetooth link has no authentication, so anyone in range who can connect can read its telemetry. That is how the bike is built, not something this project can fix. Report it to TVS Motor Company.
- Findings that need a rooted or already-compromised phone.
