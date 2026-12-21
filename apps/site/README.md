# twistgrip.arunprakashg.com

The Twistgrip website: plain HTML and one stylesheet, no build step and no JavaScript. Pages are `/`, `/why/`, `/privacy/`, `/delete-account/` and `/support/`, with `404.html` for anything else. The design follows the app's Night palette and its fonts, Archivo and Martian Mono, which are served from here, so the site makes no third-party requests.

Preview it locally from the repo root:

```bash
python3 -m http.server 8767 --directory apps/site
```

## Deploying

Any static host works: copy the folder, leaving out this README. Serve `404.html` for missing pages, and redirect `/download/` to the Google Play listing.

## After it's live

- Put `https://twistgrip.arunprakashg.com/privacy/` in Play Console as the privacy policy for both the app and the watch face, and the home page as the website.
- The home page links Google Play and the App Store. Other pages' "Get the app" goes to `/#get`, except `/join/`, which stays on Google Play because groups are Android only. There is no download page or APK on the site.
- When the app changes what it collects, update `privacy/index.html` and its date.
- When a page changes, update its `<lastmod>` in `sitemap.xml`, and `dateModified` in the page's JSON-LD where it has one.
- `.well-known/security.txt` expires on 19 October 2027. Move the date forward before then.
- Register the site with Google Search Console and Bing Webmaster Tools, and submit `sitemap.xml` to both.
