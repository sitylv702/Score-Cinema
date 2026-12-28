package com.niteowltv.player

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class FavoriteLibraryTest {
    private val a=Station("FOX","Local","fox","http://old/a")
    private val b=Station("NEWS","News","","http://old/b",streamId="25")
    private val c=Station("Cinema","Movies","","http://old/c")
    private val values=mutableMapOf<String,Any?>()
    private val prefs=Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences::class.java)){_,method,args->
        when(method.name){
            "getString","getStringSet"->values[args[0]]?:args[1]
            "edit"->Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences.Editor::class.java)){editor,m,params->
                when(m.name){"putString","putStringSet"->{values[params[0] as String]=params[1];editor};"apply"->null;else->error(m.name)}
            }
            else->error(method.name)
        }
    } as SharedPreferences
    private fun store(stations:List<Station>,key:String="source")=FavoriteLibrary(prefs,key,FavoriteIndex(stations))
    @Test fun migrateReorderAndResolveNewUrls(){
        val old=listOf(a,b,c);val lib=store(old)
        values["favorites"]=setOf(a.key,b.key,"another-source");lib.migrate();lib.toggle(c);lib.move(c,a)
        val rotated=old.map{it.copy(url=it.url.replace("old","new"))}
        assertEquals(listOf(rotated[2],rotated[0],rotated[1]),store(rotated).channels())
        assertEquals(setOf("another-source"),values["favorites"])
        assertTrue(store(rotated,"other").channels().isEmpty())
    }
    @Test fun disappearanceAndDuplicateRefresh(){
        val lib=store(listOf(a,b));lib.toggle(a);lib.toggle(b)
        assertEquals(listOf(b),store(listOf(b)).channels())
        val alias=a.copy(url="http://new/a")
        val refreshed=store(listOf(a,alias,b));assertEquals(listOf(alias,b),refreshed.channels())
        refreshed.toggle(alias);assertEquals(listOf(b),lib.channels())
    }
    @Test fun duplicateGuideIdKeepsDifferentChannels(){
        val west=a.copy(name="FOX West",url="http://old/west")
        val index=FavoriteIndex(listOf(a,west))
        assertNotEquals(index.identity(a),index.identity(west))
        assertEquals(index.identity(west),FavoriteIndex(listOf(west)).identity(west))
    }
    @Test fun categoryReuseFollowsFavoritesCustomMembershipAndSortChanges(){
        val index=FavoriteCategories()
        val list=listOf(a,b,c)
        val initial=index.resolve(list,0,listOf(setOf(a.key)))
        assertSame(initial,index.resolve(list,0,listOf(setOf(a.key))))
        val edited=index.resolve(list,0,listOf(setOf(b.key)))
        assertEquals(listOf(b),edited["Custom"])
        assertSame(initial["Sports Favorites"],edited["Sports Favorites"])
        assertEquals(listOf(c,a,b),index.resolve(list,1,emptyList())["All Favorites"])
        assertEquals(listOf(b),index.resolve(listOf(b),0,emptyList())["All Favorites"])
    }
    @Test fun sourceIdentitySurvivesEditedSubscriptionRoundTrip(){
        val before=Source("http://old/list")
        val edited=before.copy(url="http://new/list",favoritesId=sourceKey(before))
        assertEquals(sourceKey(before),Source.from(edited.json()).favoritesId)
    }
}
