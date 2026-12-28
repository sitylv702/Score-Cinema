package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class SportsFilteringTest {
    private fun channel(name:String,group:String="US | PPV")=Station(name,group,"","https://fixture.invalid/"+name)
    @Test fun mixedPpvRequiresIndependentSportsEvidence(){
        val keep=listOf("UFC_312","Boxing: Title Bout","WWE WrestleMania","AEW Collision","F1 Grand Prix","NASCAR Cup Series","UFC: Contender Series").map{channel(it)}
        val drop=listOf("PPV 03","Sports PPV 02","Movie Premiere","Entertainment HD","XXX 4K","18+ Feed","CNN","Sky News","UFC Movie","The Batman").map{channel(it)}
        val index=SportsCatalog.index(keep+drop)
        assertEquals(keep,index["PPV Events"]);assertEquals(keep,index["All Sports"])
        assertFalse(index.values.flatten().any{it in drop})
    }
    @Test fun networksAndProviderGroupsRemainOrderedAndUnique(){
        val a=channel("NESN","US Cable").copy(streamId="420")
        val b=channel("ESPN2","Cable");val c=channel("NHL Network","USA")
        val channels=listOf(a,b,a.copy(url="https://fixture.invalid/alias"),c,c)
        val index=SportsCatalog.index(channels)
        assertEquals(listOf(a,b,c),index["All Sports"]);assertEquals(listOf(a),index["› US Cable"])
        assertEquals(listOf(c),index["NHL"]);assertEquals(5,channels.size)
    }
    @Test fun currentGuideChangesMembershipWithoutRescanningPlaylist(){
        val feed=channel("PPV 08");val network=channel("NHL Network","Sports")
        val movies=Show(0,100,"Feature","Movie");val bout=Show(100,200,"World Title Boxing","Sport")
        val cache=SportsIndex(listOf(feed,network));val guide=mapOf(feed.key to listOf(movies,bout))
        val before=cache.update(guide,90);val during=cache.update(guide,100)
        assertTrue(before.getValue("PPV Events").isEmpty());assertEquals(listOf(feed),during["Boxing"])
        assertSame(before["NHL"],during["NHL"]);assertSame(during,cache.update(guide,101))
        assertTrue(cache.update(guide,201).getValue("PPV Events").isEmpty())
        val newGuide=mapOf(feed.key to listOf(bout.copy(end=300)))
        assertEquals(listOf(feed),cache.update(newGuide,210,setOf(feed.key))["PPV Events"])
    }
    @Test fun verifiedEventCanIdentifyAnUnlabelledFeedAndExpires(){
        val feed=channel("NE @ BUF","Special Events");val cache=SportsIndex(listOf(feed))
        val result=cache.update(emptyMap(),100,events=mapOf(feed.key to "NFL"))
        assertEquals(listOf(feed),result["NFL"])
        assertTrue(cache.update(emptyMap(),105).getValue("All Sports").isEmpty())
    }
    @Test fun falseGameDayChannelsNeverEnterAutomaticMatching(){
        val now=System.currentTimeMillis()
        val bad=listOf(channel("18+ NE @ BUF"),channel("Fox News NE @ BUF"),channel("Movie NE @ BUF"))
        val good=channel("CBS","Local")
        val show=Show(now,now+3600000,"NE @ BUF","NFL")
        val all=bad+good
        assertEquals(listOf(good),GameBroadcasts.candidates(all,all.associate{it.key to listOf(show)},now).map{it.station})
        val game=Match("id","NFL",now,Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),"in","",emptyList())
        assertFalse(bad.any(GameBroadcasts.Teams(game)::feed))
        assertTrue(GameBroadcasts.candidates(listOf(good),mapOf(good.key to listOf(show.copy(category="Drama"))),now).isEmpty())
    }
}
