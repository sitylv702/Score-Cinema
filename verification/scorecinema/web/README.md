# On Demand verification for Score Cinema 1.0

These checks exercise HTML, CSS, JavaScript and images from the application source. Chromium 131.0.6778.0 ran locally with Playwright. Android WebView, device launchers, physical remotes, network providers and decoders need separate testing.

## Reproduction

Run from the extracted source directory with Node.js, Playwright and Chromium available. Set `CHROMIUM` to the browser executable, `PREVIOUS` to the extracted M08.4.5 source directory and `OUT` to an empty temporary folder.

```sh
node verification/scorecinema/web/CheckBrand.cjs "$OUT/brand"
node verification/scorecinema/web/CheckReuse.cjs "$PREVIOUS" "$OUT/cache"
node verification/m0845/CheckShieldResume.cjs "$OUT/resume"
```

## Test coverage

- `brand-results.json` contains 42 observations. Two isolated sessions per display exercise direct entry into On Demand and the profile chooser. TV uses 1920 × 1080 CSS pixels at 1× and 2×, with mobile at 432 × 936 CSS pixels and 3×. Local assets are served in Android flavor order. The bridge returns test profiles and empty catalogs. No user input is sent before the initial brand checks. The same sessions then receive the existing background and foreground events, followed by a page reload. Checks include the menu, Settings, My List, a legacy popularity label, the profile chooser and editor, accessible labels and clipping. The 24 locations in the previous release's original CheckBrand fixture matched their earlier dimensions exactly on this host.
- `cache-results.json` compares four raster images at unchanged paths on a local HTTP server. The browser opened a new page in the same context after the content changed. No cache reset, routing override, version suffix, explicit expiry or validators were used. Each decoded image digest matched a new 1.0 context and differed from M08.4.5. This model does not measure Android launcher or WebView caching.
- `shield-resume-results.json` records 48 simulated TV and mobile actions using the original M08.4.5 fixture. These cover movies and episodes from three entry paths, prompt focus, restart and saved progress, cancellation, and returning to the original card. The mock bridge captures playback requests.
