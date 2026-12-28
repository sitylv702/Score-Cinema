# NITEOWL TV 2.2.2 testing
| Test environment | Result |
|---|---|
| TV release-flavor host tests | 133 passed |
| Mobile release-flavor host tests | 133 passed |
| Android package checks | Production manifest, version increase, alignment and matching certificates passed on both |
| Full Android emulator | Android booted. Installing the approved 2.2.1 baseline exceeded 90 seconds, before the candidate upgrade could run. |
| NVIDIA Shield and Galaxy S25 Ultra | Awaiting physical acceptance |

The source includes per-case results. JUnit and Robolectric exercised Android views, preferences and controlled schedule/EPG fixtures. Coverage includes the dashboard controls and Settings labels, PIN verification and restricted tuning, guide sorting and scrolling, Favorites, local caching, playback recovery, MultiView origin return and external highlights return. These results do not establish end-to-end parental protection against every provider alias or certify a real subscription.

The PNG files were drawn by the application views using Robolectric's native Android graphics renderer. Home uses a recorded Liga MX schedule response to exercise the real event mapping with network access excluded from the screenshot. The Guide uses controlled long channel numbers and titles. Before captures come from the approved source with the same capture geometry. TV captures are 1536 × 864 and mobile captures are 480 × 940. The captures show layout behavior. They do not record a Shield video surface or verify live provider service.
