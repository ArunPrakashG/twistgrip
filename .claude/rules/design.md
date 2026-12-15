---
paths:
  - "apps/android/core/designsystem/**"
  - "apps/android/app/src/main/java/com/arunprakashg/pitwall/ui/**"
  - "apps/android/app/src/main/java/com/arunprakashg/pitwall/widgets/**"
  - "apps/android/app/src/main/java/com/arunprakashg/pitwall/surfaces/**"
  - "apps/android/wear/**"
  - "apps/android/watchface/**"
  - "design/**"
---

# Design

- Follow `docs/DESIGN-SYSTEM.md`. When you change a token or component in `core/designsystem`, update that page in the same pull request.
- Read colours and type through `Pitwall.colors` and `Pitwall.type`, never `Palette` or hex literals, so Sunlight and the rider's accent apply.
- Reuse the components in `core/designsystem/.../component/` before writing new ones.
- Amber (`warn`) and red (`danger`) mean warnings only. They never stand in for the accent.
- Every number gets a label above it and a tabular numeral style (`numL`, `numM`).
- Controls used while riding are at least 56 dp (`Touch.cockpit`). Ending or deleting something uses `HoldButton`.
- Respect `ReduceMotion.on()` in any new animation.
- Give interactive elements and key text a `testTag` so flow tests can find them.
- Check new screens in Night and Sunlight, on a phone-sized screen, and at a large system font size.
- New features with a visible surface start as mockups in `design/mockups/<yyyy-mm-topic>/`. Once a board is agreed, build to it.
