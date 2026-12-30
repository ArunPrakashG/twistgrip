# Contributing to Twistgrip

Thanks for helping. Twistgrip is a small project, so a focused issue or pull request goes a long way.

## Ways to help

- **Ride it and report.** Bugs, odd readings and rough edges are all useful. Say which bike, which phone and which Android or iOS version.
- **Captures from other TVS bikes.** The app was built on the Apache RTR 310. A capture from another model is the fastest way to support it. Replace the VIN, MAC address and Bluetooth name with made-up values before you share one. The tools are in `research/tools/`.
- **Code.** Pick an open issue, or open one first for anything bigger than a small fix, so we can agree on the approach before you spend time on it.
- **Design.** Mockups for open issues go in `design/mockups/`. The design language is in [docs/DESIGN-SYSTEM.md](docs/DESIGN-SYSTEM.md).

## Before you start

Read [AGENTS.md](AGENTS.md). It covers the layout, the build and test commands, how pull requests are written, and the rules every change has to keep: what the app may send to a bike, privacy, Android 12 support and old app versions. If you use a coding agent, it reads the same file, and Claude Code also reads the area rules in `.claude/rules/`.

## Pull requests

- One concern per pull request, branched from `main`.
- Title starts with the area: `App:` (Android), `iOS:`, `API:`, `Site:` or `Docs:`.
- The description has **Issue**, **Change**, **Impact area** and **Test area**. The template fills these in.
- Show it working: the flow tests you ran or added, and for anything visible, a screenshot in Night and Sunlight.
- Link the issue it fixes with `Fixes #<number>`.

## Security

Please don't open a public issue for a security problem. See [SECURITY.md](SECURITY.md).

## License

By contributing, you agree that your work is released under the repository's licenses: GPL-3.0-or-later for the app, tools, site and docs, and AGPL-3.0-or-later for `services/api`.
