---
paths:
  - "releases/**"
  - "store/**"
---

# Releases and store text

- Each release has `releases/<version>/release-notes.txt`, wrapped in `<en-US>` and `</en-US>` tags for Play, under 500 characters, plus a `SHA256SUMS` for the signed bundle and APK. The bundles and APKs themselves are git-ignored.
- Bundle names: `twistgrip-phone-<version>-<code>.aab` and `.apk`.
- Release notes are written to riders: what they can do now, in plain words. No internal details, server or security specifics, or issue numbers.
- Store listing text follows the writing rules in `docs/DESIGN-SYSTEM.md`: no emoji, metric units, honest about what has been tested.
