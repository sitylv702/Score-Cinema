#!/usr/bin/env python3
"""Static guard for On Demand-only lifecycle and original Live TV preservation."""
from pathlib import Path
root=Path(__file__).resolve().parents[2]
a=root/'unified/app/src/main/java/com/niteowltv/ondemand'
g=(a/'NexusMasterGate.kt').read_text();n=(a/'NexusAndroidHost.kt').read_text()
assert 'getBoolean(KEY,true)' in g, 'NEXUS defaults active only WITHIN On Demand'
assert 'private val owners' in g and 'IdentityHashMap' in g
assert 'fun isOnDemandVisible()' in g and 'isOnDemandVisible(),LiveVisibility.active' in g
assert 'if(empty)pauseBackgroundWork(ctx)' in g and 'cancelUniqueWork(WORK_NAME)' in g
assert 'NexusMasterPolicy.mayOperate(isEnabled(ctx),isOnDemandVisible(),LiveVisibility.active)' in g
assert 'if(!NexusMasterGate.mayRun(applicationContext,false))return@withContext Result.success()' in n
assert 'if(!NexusMasterGate.mayRun(e.ctx,e.playing))return@withContext 0' in n
assert 'if(!NexusMasterGate.isOperational(e.ctx))return' in n
assert '"nexusMaster" ->' in n and '"onDemandActive"' in n
assert 'NexusMasterGate.pauseBackgroundWork(ctx)' in (a/'Engine.kt').read_text()
for flavor in ('main','tv','mobile'):
    s=(root/f'unified/app/src/{flavor}/assets/nexus-center.js').read_text()
    assert "call('nexusMaster',{enabled:!masterOn})" in s
    assert 'On Demand only' in s
for flavor in ('tv','mobile'):
    m=(root/f'unified/app/src/{flavor}/java/com/niteowltv/ondemand/MainActivity.kt').read_text()
    c=(root/f'unified/app/src/{flavor}/java/com/niteowltv/ondemand/CinemaPlayer.kt').read_text()
    assert 'override fun onStart(){super.onStart();NexusMasterGate.onDemandOpened(this)}' in m
    assert 'override fun onStop(){NexusMasterGate.onDemandClosed(this,this);' in m
    assert 'if(NexusMasterGate.isOperational(this))controls.execute' in m
    assert 'override fun onStart(){super.onStart();NexusMasterGate.onDemandOpened(this)}' in c
    assert 'override fun onStop(){NexusMasterGate.onDemandClosed(this,this);' in c
    assert 'NexusMasterGate.isOperational(this@CinemaPlayer) && setting' in c
    assert 'if(NexusMasterGate.isOperational(this))e.nexus.recordPlayback' in c
    assert 'NexusMasterGate.isOperational(this@CinemaPlayer))checkVideoHealth()' in c
    for screen in (m,c):
        assert "override fun onPause()" in screen
        assert "NexusMasterGate.onDemandClosed(this,this)" in screen.split("override fun onPause()",1)[1].split("override fun onStop()",1)[0]
        assert "onResume(){super.onResume();NexusMasterGate.onDemandOpened(this)" in screen
assert "enqueueUniquePeriodicWork" not in n and "enqueueUniqueWork" in n
assert "activeRequests.keys.forEach(::cancelRequest)" in (a/'Engine.kt').read_text()
assert (root/'unified/app/src/test/java/com/niteowltv/ondemand/NexusMasterPolicyTest.kt').exists()
assert 'versionCode 411' in (root/'unified/app/build.gradle').read_text()
assert '9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837' in (root/'scripts/sign-nexus-experimental.sh').read_text()
print('PASS: NEXUS only activates inside On Demand, cancels when closed, protects Live TV and preserves signing')
