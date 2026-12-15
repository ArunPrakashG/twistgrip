---
paths:
  - "apps/site/**"
---

# Website

- Plain HTML and one stylesheet. No build step, no JavaScript, no third-party requests: fonts and images are served from the site itself.
- Use the Night palette and fonts from `docs/DESIGN-SYSTEM.md`.
- When a page changes, update its `<lastmod>` in `sitemap.xml`, and `dateModified` in its JSON-LD where it has one.
- When the app changes what it collects or shares, update `privacy/index.html` and its date in the same pull request.
- The site states the minimum Android version. Change it only when that version is live in production on Play.
- Every page keeps the line that Twistgrip is not made by or affiliated with TVS Motor Company.
- Preview with `python3 -m http.server 8767 --directory apps/site` and check it at phone width.
