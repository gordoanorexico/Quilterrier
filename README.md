# Quilterrier — sitio web

Static site (no build step) published with GitHub Pages from a separate public repository: copy the
**contents** of this folder to the root of that repository (this README can stay out).

| Page | Spanish (default) | English |
|---|---|---|
| Landing | `index.html` | `en/index.html` |
| Privacy policy | `privacidad.html` | `en/privacy.html` |
| Terms of service | `terminos.html` | `en/terms.html` |
| Delete account / data | `eliminar-cuenta.html` (`#cuenta`, `#datos`) | `en/delete-account.html` (`#account`, `#data`) |

Play Console (with `https://<user>.github.io/<repo>/` as the base):

- Privacy policy → `privacidad.html`
- Data safety → account deletion URL → `eliminar-cuenta.html`
- Data safety → partial data deletion URL → `eliminar-cuenta.html#datos`

## Keeping it in step with the app

- The landing's tagline, features and screenshots come from the Play Store listing in
  `fastlane/metadata/android/{es-419,en-US}/` (`short_description.txt`, `full_description.txt`,
  `images/phoneScreenshots/`). `scripts/check-store-listing.sh` refreshes them (it runs
  `scripts/build-web.py`), so edit the listing, not the generated blocks between the
  `<!-- …:start -->` / `<!-- …:end -->` markers.
- The privacy policy and the deletion page describe what the app really collects and how deleting
  works. Update both languages (and the "last updated" date) when that changes: a new kind of
  synced data, a new third-party SDK, new retention periods, a new deletion path. The Play Console
  Data safety form must say the same.
- The hero (title, the illustrative phone — plain HTML, not a screenshot — and the highlights) is
  hand-written in each `index.html`; keep both languages in step.
- Colors follow the app's static theme (`ui/theme/Color.kt`), light and dark.
