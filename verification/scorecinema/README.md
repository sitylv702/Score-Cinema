# Score Cinema 1.0 verification

The starting point was the complete M08.4.5 checkpoint, Git revision
`2aecb7c6edef69252d76b4eab0148ae108777c2a`. All 1,273 tracked files matched
the saved source ZIP. No APK or private signing material is required to
inspect the source. The signed release and its predecessor are needed to
repeat the upgrade checks.

## Scope

Android build 463 follows 462. The visible label is Score Cinema and the
package remains `com.niteowltv.player`. Old names retained inside the bridge,
database, file names, resource IDs, backup format, discovery protocols,
external client headers, lock tags and historical documentation do not
identify the current app in its screens. The raw preference keys and default
profile identifiers were preserved. Cached legacy ranking labels are translated
only at display time. No migration, data clearing or automatic downgrade was
introduced.

The approved Option C file is 1536 × 864. The standalone 3840 × 2160 PNG
is a Lanczos enlargement. The runtime uses local density variants and
separate aspect-fitted logo regions for existing horizontal slots. The full
master is kept outside the runtime. `artwork-sha256.txt` lists the 48 replaced
images and two supplied or exported design files. From the project root, run
`sha256sum -c verification/scorecinema/artwork-sha256.txt`.

## Build and verification approach

See the root README for the two-stage clean build and signing setup.
The delivered builds used the M08.4.5 compiled class trees as incremental
inputs. Changed Kotlin source groups were recompiled with the corresponding
release flavor and module versions. Android resource processing, Java
compilation, AAR packaging, DEX generation and APK assembly ran through
the matching Android Gradle projects. Both generated Room implementations
and their nested classes matched the original libraries. The release
comparison checks class coverage and finds no other changed class families.
The source archive includes the project, wrappers, inputs and tests. It
excludes local build caches and signing secrets.

## Targeted test fixtures

The Android checks use JDK 17, JUnit 4.13.2, Robolectric 4.14.1 and
Android API 35 with native graphics. These are host checks. They do not
install an APK on a physical TV or phone. The test classes are separate
from the production source sets.

* Use the matching native release unit-test runtime and resources with
  the matching unified release Kotlin and Java output directories.
  Use both production Kotlin modules as friend paths. Include
  `providers.json` and `art/compact-owl.webp` from the unified assets in the
  resource APK along with the native module assets. Compile HomeLaunch
  with the unified Kotlin compiler. Set `-Ddevice=tv` with `-Duhd=false`
  or `-Duhd=true`, or use `-Ddevice=mobile -Duhd=false`. Run each in a fresh
  JVM. Set environment variable `D` to an empty scratch directory for captures.
* `HomeLaunch.kt` observes the first permitted draw, checks the local
  masthead, background and all four card images with connectivity disabled,
  then repeats after stopping and restarting the activity. No remote input
  is sent. Blocked network attempts in the logs are test proxy interceptions.
  Counts vary with host scheduling and are not network throughput measurements.
* `BrandSurfaces.kt` renders release views with offline sports fixtures.
  It checks visible labels, accessible text, button fit, presence of silver
  artwork and launcher, splash, TV banner and notification resources.
  The fixture records the header areas of full-size views.
* `../m0844/CinemaProTest.kt` renders the production controls for a movie
  and episode over a synthetic background and checks actions, layout and
  overlay transparency. Include TvCinemaRemote from the TV Java output.
  The initial TV test classpath omitted this class. Both affected tests
  passed on the corrected runtime without an application change.
* `Decode.c` uses the host libwebp decoder and per-thread CPU time.
  See `decode-times.txt` for matched old and new files. Timing figures
  cover full-size decode only, not a launch or physical rendering benchmark.
* `UpgradeGate.java` uses apksig 8.13.2 and the native release test runtime.
  Pass `-Dprevious` and `-Dcurrent` as absolute directories containing the
  two signed releases. Set `-Dvariant=Shield` or `-Dvariant=Phone` and an
  absolute `-Devidence` directory. The test opens each APK as a resource
  archive, reads its binary manifest, renders the three referenced launcher
  resources, compares them to the intended artwork and exercises the app's
  update checks. Run with each variant's corresponding test resources.
* The `web` folder contains Chromium fixtures and results for profiles, menus,
  cached artwork, legacy label display and Continue Watching.

## Physical checks still required

Install the corresponding APK using Update while preserving app storage.
Check the installed launcher icon, splash, TV banner and initial Home after
a cold start, including with networking disabled. Confirm the same profiles,
history, resume points and saved providers. Check the remote, live tuning,
alerts, video and audio on Shield at 1080p and 4K, and on a phone. None of
these hardware or live-provider outcomes were inferred from the simulations.

The pre-existing release feed compares human-readable version numbers
and may surface a legacy tag above 1.0. The APK acceptance check still uses
the package ID, signature and version code. Existing notifications or cached
system labels may retain old text until refreshed. The previous release is
a retained rollback checkpoint, not an in-place downgrade package.
