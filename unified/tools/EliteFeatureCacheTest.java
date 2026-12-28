package com.niteowltv.ondemand;

import com.niteowltv.player.CinemaTitle;
import java.util.*;
import javax.crypto.KeyGenerator;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Integration check for the assembled application's Store, with the native Robolectric
 * test classpath. No connected accounts, hardware keystore or provider requests. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class EliteFeatureCacheTest {
    private static JSONObject item(String id,String type,String owner) throws Exception {
        return new JSONObject().put("id",id).put("name","Fixture "+id).put("type",type).put("owner",owner)
            .put("background","https://example.invalid/test.jpg");
    }
    private static void inject(Object obj,String field,Object value) throws Exception {
        var f=obj.getClass().getDeclaredField(field+"$delegate");
        f.setAccessible(true);
        f.set(obj,kotlin.LazyKt.lazyOf(value));
    }
    private static long changes(Store db){
        return android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),"SELECT total_changes()",null);
    }
    @Test public void readOnlyFeaturesWithExactEpisodesAndProfileGates() throws Exception {
        try(Store db=new Store(RuntimeEnvironment.getApplication())){
            inject(db,"secret",KeyGenerator.getInstance("AES").generateKey());
            SignatureApplication app=new SignatureApplication();
            inject(app,"store",db);
            String user=db.getProfiles().active();
            String today=Store.Companion.day(System.currentTimeMillis());
            String tomorrow=ReleaseDates.INSTANCE.shift(today,1);
            String year=today.substring(0,4);
            assertTrue(app.featuredTitles(user).isEmpty());
            db.write("rank:all:movie",today,new JSONArray()
                .put(item("movie","movie","cinema"))
                .put(item("future","movie","cinema").put("releaseDate",tomorrow))
                .put(item("wrong","series","cinema")).toString());
            db.write("rank:all:series",today,new JSONArray().put(item("series","series","cinema")).toString());
            String releases="catalog|{\"owner\":\"cinema\",\"id\":\"year\",\"type\":\"movie\",\"extra\":{\"genre\":\""+year+"\"}}";
            db.write("cache:view",EngineKt.digest(releases),new JSONObject().put("items",new JSONArray()
                .put(item("released","movie","cinema").put("releaseDate",today))
                .put(item("unreleased","movie","cinema").put("releaseDate",tomorrow))).toString());
            db.write("cache:view",EngineKt.digest("airings|{\"day\":\""+today+"\"}"),new JSONArray()
                .put(item("episode","series","maze").put("episodeDate",today).put("episodeSeason",4).put("episodeNumber",3))
                .put(item("unknown","series","maze").put("episodeDate",today)).toString());
            db.write("cache:featured","sample",new JSONObject().put("items",new JSONArray()
                .put(new JSONObject().put("item",item("premiere","series","maze")).put("eventId","maze:45")
                    .put("season",3).put("number",1).put("day",today))
                .put(new JSONObject().put("item",item("upcoming","series","maze"))
                    .put("season",2).put("number",1).put("day",tomorrow))).toString());
            db.write("cache:release-days","bad","malformed");
            long before=changes(db);
            assertTrue(app.featuredTitles("different").isEmpty());
            List<CinemaTitle> titles=app.featuredTitles(user);
            Set<String> categories=new HashSet<>();
            assertEquals(5,titles.size());
            for(CinemaTitle t:titles){
                assertEquals(user,t.getProfile());
                categories.add(t.getRow());
                assertFalse(t.getResume());
                assertEquals("https://example.invalid/test.jpg",t.getArtwork());
                JSONObject entry=new JSONObject(t.getEntry());
                if(t.getRow().equals("Season premiere"))assertEquals("maze:45",entry.getString("episodeId"));
                if(t.getRow().equals("New episode"))assertEquals(3,entry.getInt("episodeNumber"));
            }
            assertEquals(Set.of("Season premiere","New episode","Trending movies","Trending TV series","New movie release"),categories);
            assertEquals(before,changes(db));
            db.write("provider","maze","{\"enabled\":false}");
            assertEquals(3,app.featuredTitles(user).size());
            db.write("settings","pin","locked");
            assertTrue(app.featuredTitles(user).isEmpty());
            db.del("settings","pin");
            db.expire();
            assertEquals(2,app.featuredTitles(user).size());
            db.write("settings","on:cinema","false");
            assertTrue(app.featuredTitles(user).isEmpty());
        }
    }
}
