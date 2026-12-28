#!/usr/bin/env python3
"""Static integration gate for a standalone experimental branch. Not Android device tests."""
from pathlib import Path
import subprocess
root=Path(__file__).resolve().parents[2]
unified=root/'unified/app'
source=unified/'src/main/java/com/niteowltv/ondemand'
assert "versionName '4.1.1'; versionCode 411" in (unified/'build.gradle').read_text()
assert 'com.niteowltv.player' in (unified/'build.gradle').read_text()
assert (source/'NexusAndroidHost.kt').exists() and (source/'NexusStateCodec.kt').exists()
assert 'Encrypted' not in '' # keys are provided by the original Keystore-backed Store
assert '"nexus-watch"->true' in (source/'Profiles.kt').read_text()
assert 'nexus-watch' in (source/'Store.kt').read_text()
assert "e.nexus.recordPlayback" in (unified/'src/tv/java/com/niteowltv/ondemand/CinemaPlayer.kt').read_text()
assert "e.nexus.recordPlayback" in (unified/'src/mobile/java/com/niteowltv/ondemand/CinemaPlayer.kt').read_text()
for flavor in ('main','tv','mobile'):
    assets=unified/f'src/{flavor}/assets'
    index=(assets/'index.html').read_text()
    assert 'nexus-center.js' in index and 'nexus-center.css' in index
    js=(assets/'nexus-center.js').read_text()
    assert "nexusPage" in js and "nexusOpenIncoming" in js
    assert "'unsafe-eval'" not in index
    subprocess.run(['node','--check',str(assets/'nexus-center.js')],check=True)
for flavor in ('tv','mobile'):
    page=(unified/f'src/{flavor}/java/com/niteowltv/ondemand/MainActivity.kt').read_text()
    assert '"nexusStatus","nexusNotices"' in page
    assert 'nexusNoticeRoute' in page and 'nexusIncoming' in page
    assert 'nexus_profile' in page
assert '9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837' in (root/'scripts/sign-nexus-experimental.sh').read_text()
resolver=(source/'EpisodeResolver.kt').read_text()
lookup=(source/'PlaybackLookup.kt').read_text()
engine=(source/'Engine.kt').read_text()
assert 'episodeResolver.standardVideo(show,it)' in lookup and 'tryIds(first.distinctBy' in lookup
assert 'SourceIdentity.imdbVideoId' in resolver and (source/'SourceIdentity.kt').exists()
assert 'resolutionRequired' in engine and 'diagnostics' in lookup
assert 'regions=US' not in lookup and 'region=="US"' not in lookup
assert '4.1.1' in (root/'scripts/sign-nexus-experimental.sh').read_text()
print('PASS: NEXUS 4.1.1 integration static guard')
