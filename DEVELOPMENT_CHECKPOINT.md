# NITEOWL TV v2.2.14 development

The source starts from the owner-approved v2.2.13 Live TV development archive. Its SHA-256 is `1e57a7459cb071cec660d5bbfcc9f4cd1b79c269ce6cb1bbb44fed3ee38625d4`. The target application ID is `com.niteowltv.player`, version code 62. Both Android flavors use the original release identity. The owner retains private signing material separately.

## Build and verification

Use the official build environment with Android platform 35, Build Tools 35.0.0, JDK 17, Gradle 8.9 and the archived dependencies. With the restored Gradle executable available on PATH, run the release unit suites, compile both APKs, then run the repository signing script with the private environment variables it requires.

```sh
gradle --offline :app:testTvReleaseUnitTest :app:testMobileReleaseUnitTest
gradle --offline :app:assembleTvRelease :app:assembleMobileRelease
bash scripts/sign-classic-release.sh
```

The signing script checks package identity, version and pinned certificate and verifies APK alignment. The two flavors share one Android package ID. Use the TV flavor on NVIDIA Shield and the mobile flavor on an Android phone.

The tests/performance directory contains the controlled device fixture, instrumentation sources and physical Shield log capture. The v2.2.14 release report records which tests ran and which measurements require a physical Shield. Earlier documents and historical test outputs in this project describe their own versions.
