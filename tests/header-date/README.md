# Dashboard verification

Run this instrumentation on a disposable Android profile with its own test cache. The fixture writes scoreboard and fight cache records for Pacific calendar dates relative to the time of the test. The production APK contains the original sports repositories. The probe is an independent test package.

Build the production APK for the relevant device and install it. Run `tests/header-date/build-probe.sh PRIVATE_OUTPUT_DIRECTORY` in the trusted signing environment described in the project README. Install the generated QA package on the disposable profile. For tests that enter a playlist-backed screen, start the local fixture and seed its markers using the existing instructions in `tests/performance`.

Run `adb shell am instrument -w -e run home com.niteowl.headerdate.qa/.DashboardProbe` for TV remote navigation, selected-date event routing and return position. Substitute `sections` for further skyline screens, `mobile` for the portrait Home capture, or `4k` on a 3840 by 2160 app surface. A successful run returns `status=PASS`. The oracle for a 4K capture checks the window dimensions before taking the picture.

The probe captures the installed production window using Android PixelCopy at its measured pixel dimensions. Retrieve original PNGs with `adb pull /sdcard/Android/data/com.niteowltv.player/files/dashboard-shots`. The scores, sample schedule dates and provider lineup are controlled verification inputs. Live provider availability depends on the signed-in provider and its guide.

The MultiView Pro card uses the four-panel artwork in `design/multiview-pro-sports-showcase.png`. The owner confirmed distribution rights to the pictured athletes and marks. The photo region is 1300 by 406 at (100, 376). The lettering region is 1300 by 104 at (100, 785). Both WebP resources reproduce the corresponding source pixels losslessly. The view preserves their proportions. The decorative and focused card borders come from the same component as the other two Home cards.


For the 2.2.9 release, `run performance` measures Home controls, sport filters, navigation frames, search and Quick Switch. `run guideCapture` captures the real Guide header. `run freshness` creates a controlled publisher cache for two recent events, an archive, an undated upload and a duplicate. It checks the shared shelves, filtered View All and removal of expired or rejected cache entries.
