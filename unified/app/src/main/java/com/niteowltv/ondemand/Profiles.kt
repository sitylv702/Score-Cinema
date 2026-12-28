package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** The primary namespace keeps the exact v1.1.0 ciphertext and associated-data keys. */
class Profiles(private val db:Store){
    companion object {
        const val PRIMARY="primary"
        val avatars=listOf("owl","moon","star","sun","mountain","planet","wave","comet")
        fun personal(bucket:String,key:String)=when(bucket){
            "ui"->key in setOf("favorites","following","watchlist","progressIndex",
                "nexusAutoSourceFailover","nexusAutoVideoRecovery","nexusVideoSourceScores")||
                listOf("progress:","watched:","episode:").any{key.startsWith(it)}
            "trakt","release-reminders","episode-alert","nexus-watch"->true
            else->bucket.startsWith("trakt-data:")||bucket.startsWith("outbox:")
        }
    }
    private val state:JSONObject by lazy {
        val old=db.read("profile-control","registry")?.second
        if(old!=null)JSONObject(old) else obj("active" to PRIMARY,"remember" to true,"rows" to JSONArray().put(obj("id" to PRIMARY,"name" to "Primary","avatar" to "owl"))).also{db.write("profile-control","registry",it.toString())}
    }
    private fun rows()=arrayObjects(state.getJSONArray("rows"))
    @Synchronized fun ids()=rows().map{it.getString("id")}
    @Synchronized fun contains(id:String)=rows().any{it.optString("id")==id}
    @Synchronized fun active()=state.getString("active")
    @Synchronized fun name(id:String)=rows().find{it.optString("id")==id}?.optString("name").orEmpty()
    @Synchronized fun info()=JSONObject(state.toString()).put("avatars",JSONArray(avatars))
    private fun commit(){db.write("profile-control","registry",state.toString())}
    @Synchronized fun remember(value:Boolean){state.put("remember",value);commit()}
    @Synchronized fun select(id:String){require(contains(id)){"This profile was removed."};state.put("active",id);commit()}
    @Synchronized fun edit(args:JSONObject,create:Boolean):String{
        val name=args.getString("name").trim();val avatar=args.getString("avatar")
        require(name.isNotBlank()&&name.length<=32&&name.none{it.isISOControl()}){"Use a profile name of 1–32 characters."}
        require(avatar in avatars){"Select an available avatar."}
        val row=if(create){
            require(rows().size<6){"This device already has six profiles."}
            obj("id" to UUID.randomUUID().toString()).also{state.getJSONArray("rows").put(it)}
        }else rows().find{it.optString("id")==args.getString("id")}?:error("This profile was removed.")
        row.put("name",name).put("avatar",avatar);commit();return row.getString("id")
    }
    @Synchronized fun delete(id:String){
        require(contains(id)&&rows().size>1){"Keep at least one local profile."}
        val database=db.writableDatabase;val previous=JSONObject(state.toString())
        database.beginTransaction()
        try{
            db.deleteProfileRecords(id);val rest=rows().filter{it.getString("id")!=id}
            state.put("rows",JSONArray(rest));if(active()==id)state.put("active",rest.first().getString("id"));commit()
            database.setTransactionSuccessful()
        }catch(t:Exception){state.put("rows",previous.getJSONArray("rows")).put("active",previous.getString("active"));throw t}
        finally{database.endTransaction()}
    }
}
