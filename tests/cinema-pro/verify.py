#!/usr/bin/env python3
from pathlib import Path
r=Path(__file__).resolve().parents[2]
for kind in ('tv','mobile'):
 p=(r/f'unified/app/src/{kind}/java/com/niteowltv/ondemand/CinemaPlayer.kt').read_text()
 assert '.setEnableDecoderFallback(true)' in p
 assert 'checkVideoHealth()' in p and 'player.videoDecoderCounters' in p
 assert 'lastPositionAdvanceAt' in p and 'CinemaHealthPolicy' in p
 assert 'nexusAutoVideoRecovery' in p and 'nexusAutoSourceFailover' in p and 'setting("nexusAutoSourceFailover","on")' in p
 assert 'CinemaAutoFailoverPolicy.canSwitch' in p and 'playQueuedAlternative' in p and 'recordSourceResult' in p
 assert 'loadSource(next.source,position,automaticFailover=true)' in p
 assert 'CinemaAutoFailoverPolicy.canLookUp' in p and 'CinemaAutoFailoverPolicy.MAX_SOURCE_SWITCHES' in p
 assert 'setNexusStatus' in p and 'Typeface.create' in p
 assert 'recoverVideo(diagnosis,preferAlternate=true)' in p
 assert 'retainedCandidates(item,media,initialSourceToken)' in p and 'enqueueAlternatives(rows)' in p
 assert 'ensureEnglishAudio(tracks)' in p and 'manualAudioSelection' in p
 assert 'CinemaEnglishAudioPolicy.kind(f.language,f.label,secondaryRole)' in p
 assert 'C.ROLE_FLAG_DESCRIBES_VIDEO' in p and 'C.ROLE_FLAG_COMMENTARY' in p
 assert 'player.audioDecoderCounters' in p and 'audioHealth.sample(' in p
 assert 'if(active && videoOutputHealthy(now) && audioOutputHealthy(now))' in p
 assert 'val healthyAgain=!forceSwitch&&videoOutputHealthy(now)&&audioOutputHealthy(now)' in p
 assert 'ensureEnglishAudio(player.currentTracks,tryAnother=true)' in p
 assert 'recoverVideo(diagnosis,preferAlternate=true,allowDecoderRetry=' in p
 assert 'forceSwitch=true' in p and 'recoveryExhausted=true' in p
 assert 'if(next!=player.trackSelectionParameters)' in p
 assert 'if(menu.visibility==View.VISIBLE)return' in p
 assert 'NexusMasterGate.isOperational(e.ctx)' in p
 assert 'e.nexus.recordPlayback' in p, 'Watch Intelligence must remain intact'
 assert 'episodeMenu()' in p and 'remote.handle(event' in p if kind=='tv' else True
assert 'versionCode 411' in (r/'unified/app/build.gradle').read_text()
assert '9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837' in (r/'scripts/sign-nexus-experimental.sh').read_text()
assert (r/'unified/app/src/test/java/com/niteowltv/ondemand/CinemaHealthPolicyTest.kt').exists()
assert (r/'unified/app/src/main/java/com/niteowltv/ondemand/CinemaAutoFailoverPolicy.kt').exists()
assert (r/'unified/app/src/test/java/com/niteowltv/ondemand/CinemaAutoFailoverPolicyTest.kt').exists()
main=r/'unified/app/src/main/java/com/niteowltv/ondemand'
health=(main/'CinemaHealthPolicy.kt').read_text()
assert all(v in health for v in ('FIRST_FRAME_GRACE_MS=6_000L','FRAME_STALL_GRACE_MS=8_000L','AUDIO_ONLY_GRACE_MS=6_000L'))
lookup=(main/'PlaybackLookup.kt').read_text()
assert 'MatchKey(e.db.profileId()' in lookup and 'it.clean("token")==selectedToken' in lookup
assert (main/'CinemaEnglishAudioPolicy.kt').exists()
assert (main/'CinemaAudioHealthPolicy.kt').exists()
assert (r/'unified/app/src/test/java/com/niteowltv/ondemand/CinemaAudioHealthPolicyTest.kt').exists()
assert (r/'unified/app/src/test/java/com/niteowltv/ondemand/CinemaEnglishAudioPolicyTest.kt').exists()
profile=(main/'Profiles.kt').read_text()
assert 'nexusVideoSourceScores' in profile and 'nexusAutoSourceFailover' in profile
print('PASS: NEXUS Cinema Pro automatic failover integration for TV & Mobile (static only)')
