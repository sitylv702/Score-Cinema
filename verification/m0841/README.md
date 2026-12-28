# NITEOWL TV M08.4.1 | Home artwork

Test build 4.1.13-M08.4.1, Android version code 458, package `com.niteowltv.player`.
The starting point was M08.4 revision `24d52b8f575dd1a6a3d246166ef9452eb3e79458`. All 1,192 source files matched the saved M08.4 archive before editing.

## Targeted fix

The M08.4 card views requested images inside onDraw. The header requested layers during size changes and drawing. Both depended on the shared bitmap cache. A memory trim could discard the waiting views and pending decode results. A completion while detached could also miss its redraw. The exact event sequence on the reported Shield was unavailable.

Home now requests the two banner layers and the three card images at view creation. Live TV and On Demand share their existing atlas. An independent local worker decodes the bundled resources at the same resolution tiers as M08.4. Each view retains its own result, even across a temporary window detach. Cross-view reuse is weak, so the loader cannot keep a closed activity alive. A later display tier supersedes an earlier request. Transient failures get bounded, automatic retries.

The UI thread invalidates the exact child on completion. After initial layout it also requests a layout pass when needed. In the delayed decode test, invalidation alone left all six bitmap bindings ready without a further observed pre-draw. The layout request corrected this case without changing measurement or geometry.

Catalog scheduling, card crops, layout parameters, navigation, sports tuning, player logic, storage, permissions and all artwork files remain as in M08.4. The module version fields were updated. No private signing material is included.

## Reading the evidence

Each ColdArt case runs the launch activity with release classes in a new JVM using Robolectric 4.14.1, Android API 35 and native graphics. No test sends navigation, focus or touch events. The harness does not call a bitmap loader, request layout or invalidate the app. At an automatically scheduled Android pre-draw, it mirrors the Home header and cards into a native software canvas. It checks both banner layers, the four card bindings, sharing of the atlas, visible bounds and image detail in the rendered pixels.

These are controlled framework checks. The host has no physical Android compositor. The images show the app's drawing code with a simulated clock and test data. They do not establish physical Shield timing, actual HDMI output, or installation over an existing account.

## Reproduction

Use the release unit-test classpath and resources described in ../m084/README.md with the M08.4.1 native and unified classes for the selected flavor. Compile ColdArt.kt as a separate test with the unified module's friend path. Run JUnitCore com.niteowltv.ondemand.ColdArt with a fresh process for each case. The test source is outside the APK. Use -Dcapture=PATH to retain the cropped frame.

- Use -Ddevice=tv -Dscenario=offline for a new offline TV process and add -Duhd=true for the 3840 by 2160 configuration. Offline cases disable the test network and reject outgoing connections, with no provider or catalog engine setup.
- Use -Ddevice=tv -Dscenario=held to hold both catalog responses until after the art check. This case uses the M08.4 public replay fixtures described in ../m084/README.md. After release it checks the movie and show cards and verifies that the local bindings remain intact.
- Use -Ddevice=tv -Dscenario=late to hold the decoder through first layout and trigger critical memory pressure before allowing completion.
- Use -Ddevice=tv -Dscenario=trim to deliver the same memory warning and temporarily detach Home until the images have finished decoding.
- Use -Ddevice=mobile -Dscenario=offline to check the portrait ribbon and mobile cards.

## Shield acceptance

Update the existing Shield installation with its matching APK, retaining app data. Force-stop the app and launch it without further remote input. Look for both the wordmark and full-width ribbon and the images on Live TV, Sports Center, MultiView Pro and On Demand. Repeat after disconnecting the network. The local images should appear even when the catalogs cannot refresh.

ShieldColdLaunch.py is an optional capture helper for an already authorized Shield. Review its usage before running it. It force-stops this app and launches it from a stopped process. It leaves data and connectivity settings alone. The image statistics are a blank-region check. Confirm the actual images by looking at the captures. A physical Shield and owner approval are still required for stable release.
