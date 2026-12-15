---
paths:
  - "apps/android/core/protocol/**"
  - "apps/android/app/src/main/java/com/arunprakashg/pitwall/ble/**"
  - "apps/android/app/src/main/java/com/arunprakashg/pitwall/protocol/**"
  - "apps/android/app/src/main/java/com/arunprakashg/pitwall/cluster/**"
  - "research/**"
  - "docs/RTR310-BLE-PROTOCOL.md"
---

# Bike protocol

- `docs/RTR310-BLE-PROTOCOL.md` is the reference. Fields are marked `[live]` (confirmed on a bike) or `[code]` (from reading the official app only). Keep those marks accurate when you add or change a field.
- **Writes are limited** to the `5B 4A` status frame and display frames (rider name, caller, music, navigation, short text). Other frames change settings stored on the bike. Don't add a new frame type to what the app sends.
- `core/protocol` is plain Kotlin with no Android imports, so it runs anywhere, including the replay tools and tests.
- A new field needs a capture that shows it. Put captures in `research/captures/` with the VIN, MAC address and Bluetooth name replaced by made-up values (`AA:BB:CC:…` style).
- The link can go quiet without disconnecting (ignition off keeps BLE up). Code that reads live data has to cope with silence and show stale data as stale.
- Other TVS models are listed in the model picker with how far each has been tested. Don't mark a model tested without a ride on that bike.
