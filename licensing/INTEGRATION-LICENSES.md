# NITEOWL TV v3.0.0 Beta licensing

The combined application source is distributed under GNU General Public License version 3. The release supplies the corresponding source alongside the APKs, both Gradle wrappers, build inputs and the build and installation instructions in README.md. Recipients can build, modify and redistribute under the terms of the included LICENSE. When passing on an APK, include its matching source and notices.

## Changes and attributions

On December 7, 2026 the integration added the fourth Home entry and adapted Android application packaging, activity return navigation and scheduling so On Demand can run inside Live TV. The On Demand implementation derives from standalone version 1.1.2. Its Nuvio Mobile parsing files retain their original notices and are included in unified/app/src/main/java/com/nuvio/app. Upstream Nuvio Mobile revision 3cfc311b494f25213f5b95a3afdfa619b83ceb50 is identified in the original notice. The On Demand HTML, JavaScript and CSS keep their existing interfaces. The complete GPL text and the combined distribution notice are also packaged in the APK assets.

The Live TV base is v2.2.14. The Sports Highlights banner retains its image credits and Creative Commons terms in SPORTS-BANNER-CREDITS.txt. The On Demand card illustration was taken from the owner's supplied four-card reference. Existing brand and provider marks identify their owners. Software license delivery does not grant rights to third-party trademarks, remote artwork, proprietary catalogs, accounts or streams.

## Runtime dependencies and data

The exact unified runtime inventory is in licensing/resolved-runtime.json. Published source archives, Maven POMs and available upstream notices are in unified/third-party-sources/. It also contains material preserved from the standalone build. The unified build uses stock AndroidX Media3, AndroidX Room, DataStore and WorkManager, Kotlin, kotlinx libraries, OkHttp, Okio, Gson, Guava, ZXing, jsoup and their transitive dependencies. Their license texts and authorship remain applicable. The Guava listenablefuture conflict-resolution artifact contains no implementation classes.

The desugared OpenJDK library uses GPL version 2 with the Classpath Exception. Its upstream source revision, license and configuration materials accompany this release. The R8 conversion configuration carries its upstream BSD license. Android platform APIs and the system WebView are provided by the operating system.

TVmaze credits and CC BY-SA terms, third-party metadata attributions, Trakt Development configuration, and distinctions between content entitlements and app licensing are documented in unified/licenses/NOTICES.md. The original On Demand legal notices and the Live TV artwork credits are preserved. The beta is configured for the owner's physical testing. Public provider access is subject to each provider's own terms.

Upstream references

- https://github.com/NuvioMedia/NuvioMobile
- https://github.com/NuvioMedia/NuvioTV
- https://www.gnu.org/licenses/gpl-3.0.html
- https://github.com/google/desugar_jdk_libs
- https://www.tvmaze.com/api

The desugar_jdk_libs source revision is 73170c345e6a762fc6a1f0301bb15218850023ef. The NIO version file in the supplied snapshot identifies version 2.1.5. The exact packaged desugar configuration is reproduced in licensing/r8-desugar-configuration.json. The configuration module's published BSD notice is in unified/third-party-sources/com.android.tools/desugar_jdk_libs_configuration_nio/2.1.5. Its upstream configuration and conversion sources are available at the following revision.

https://r8.googlesource.com/r8/+/c331a820ddae7dea41f41a04375b784486d0f705/src/library_desugar/
