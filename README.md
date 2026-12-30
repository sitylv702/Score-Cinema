# Score Cinema v1.1.2 (Build 482 — Optimized)

Your private Termux signing key only lives on your phone (not on GitHub). These are the pre-built, 16 KB page-aligned unsigned release APKs (no Gradle build needed) plus a 10-second Termux signing script.

## Sign with your Termux key (1 command)
Run this in Termux:

```bash
curl -fsSL https://github.com/sitylv702/Score-Cinema/raw/apks/v1.1.2-opt482/sign-on-termux.sh | bash
```

It signs both APKs using `/data/data/com.termux/files/home/scorecinema/keystore/keystore.properties` and saves them to `~/scorecinema-482/` (and your `Downloads` folder):
- `ScoreCinema-TV-1.1.2-opt482-signed.apk`
- `ScoreCinema-Mobile-1.1.2-opt482-signed.apk`

Install directly over build 481 — no uninstall or lost settings.

## Direct files
- [sign-on-termux.sh](https://github.com/sitylv702/Score-Cinema/raw/apks/v1.1.2-opt482/sign-on-termux.sh)
- [ScoreCinema-TV-1.1.2-opt482-unsigned.apk](https://github.com/sitylv702/Score-Cinema/raw/apks/v1.1.2-opt482/ScoreCinema-TV-1.1.2-opt482-unsigned.apk)
- [ScoreCinema-Mobile-1.1.2-opt482-unsigned.apk](https://github.com/sitylv702/Score-Cinema/raw/apks/v1.1.2-opt482/ScoreCinema-Mobile-1.1.2-opt482-unsigned.apk)
