# NITEOWL TV 2.2.13
Native Android TV and mobile IPTV player. Customers supply their own authorized provider. The TV and mobile applications use the package com.niteowltv.player and version code 61. Use the corresponding device APK.

## Build and verify
Use JDK 17, the supplied Gradle wrapper (8.9), Android SDK 35 and Build Tools 35.0.0. From the root run:

```sh
./gradlew :app:assembleTvRelease :app:assembleMobileRelease :app:testTvReleaseUnitTest :app:testMobileReleaseUnitTest
```

Both release artifacts are initially unsigned. From the same directory run `scripts/sign-classic-release.sh` in the trusted signing environment. It expects ANDROID_HOME, NITEOWL_OUTPUT, NITEOWL_KEYSTORE, NITEOWL_KEY_ALIAS and the secret environment variables NITEOWL_STORE_PASSWORD and NITEOWL_KEY_PASSWORD. Do not commit these values. The script checks the approved signing fingerprint before delivering either APK. End users do not need any build tools or signing keys.

The original development signer is retained for in-place private testing. Review the commercial readiness report before publishing. CI debug artifacts are for development only. The approved 2.2.4 package, signing identity, premium interface, existing user data and provider connection rules are preserved. The new encrypted playlist cache is optional and can be regenerated from the provider.

## Release records
The 2.2.5 release contains the three-card Home, the dated sports and fight schedule, and the continuous skyline headers. The verification report and device captures accompany the signed APKs. The performance baseline is in the 2.2.4 release archive. Reproducible fixture sources are in tests/performance. The dependency inventory and commercial infrastructure roadmap remain in tests/classic20. Earlier phase documents are historical. DEVELOPMENT_CHECKPOINT.md identifies the current release and next approval.
