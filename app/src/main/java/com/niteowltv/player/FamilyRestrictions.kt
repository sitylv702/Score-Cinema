package com.niteowltv.player

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.util.Base64
import android.widget.EditText
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal class FamilyRestrictions(ctx:Context){
    private val db=ctx.getSharedPreferences("family-policy-v1",0)
    val enabled get()=db.contains("hash")
    private fun keys(k:String)=db.getStringSet(k,emptySet()).orEmpty()
    private fun stable(s:Station)=s.streamId.ifBlank{s.id.ifBlank{s.name}}.trim().lowercase(java.util.Locale.ROOT)
    fun blocked(s:Station)=enabled && (s.key in keys("urls") || stable(s) in keys("channels") || s.group in keys("groups"))
    fun blockedGroup(name:String)=name in keys("groups")
    fun channelLocked(s:Station)=s.key in keys("urls") || stable(s) in keys("channels")
    fun restrict(s:Station,on:Boolean){
        fun set(k:String,v:String)=if(on)keys(k)+v else keys(k)-v
        db.edit().putStringSet("urls",set("urls",s.key)).putStringSet("channels",set("channels",stable(s))).apply()
    }
    fun restrictGroup(name:String,on:Boolean){db.edit().putStringSet("groups",if(on)keys("groups")+name else keys("groups")-name).apply()}
    private fun key(pin:CharArray,salt:ByteArray):ByteArray{
        val spec=PBEKeySpec(pin,salt,180000,256)
        return try{SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded}finally{spec.clearPassword();pin.fill('\u0000')}
    }
    private fun enc(data:ByteArray)=Base64.encodeToString(data,Base64.NO_WRAP)
    fun enroll(pin:CharArray){val salt=ByteArray(24).also{SecureRandom().nextBytes(it)};db.edit().putString("salt",enc(salt)).putString("hash",enc(key(pin,salt))).commit()}
    @Synchronized fun verify(pin:CharArray):Boolean{
        val now=System.currentTimeMillis();if(now<db.getLong("until",0)){pin.fill('\u0000');return false}
        val valid=MessageDigest.isEqual(Base64.decode(db.getString("hash",""),0),key(pin,Base64.decode(db.getString("salt",""),0)))
        val count=if(valid)0 else db.getInt("attempts",0)+1
        db.edit().putInt("attempts",count).putLong("until",if(count>=5)now+60000L else 0L).commit();return valid
    }
    private fun prompt(a:PlayerActivity,title:String,next:(CharArray)->Unit){
        val input=EditText(a).apply{inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD}
        val dialog=AlertDialog.Builder(a).setTitle(title).setView(input).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create()
        dialog.setOnShowListener{dialog.getButton(-1).setOnClickListener{
            val chars=input.text.toString().toCharArray()
            if(chars.size !in 6..12 || chars.any{it !in '0'..'9'}){chars.fill('\u0000');input.error="Use 6–12 digits"}
            else{input.text.clear();dialog.dismiss();next(chars)}
        }};dialog.show()
    }
    fun authorize(a:PlayerActivity,next:()->Unit){
        if(!enabled){next();return}
        prompt(a,"Parent PIN"){pin->a.scope.launch{
            if(withContext(Dispatchers.Default){verify(pin)})next() else a.message("Incorrect PIN or retry delay. After five attempts, wait one minute.")
        }}
    }
    fun manage(a:PlayerActivity,select:(Boolean)->Unit){
        if(!enabled){prompt(a,"Create parent PIN"){first->prompt(a,"Confirm parent PIN"){second->
            if(!first.contentEquals(second)){first.fill('\u0000');a.message("PINs did not match")}
            else a.scope.launch{withContext(Dispatchers.Default){enroll(first)};a.message("PIN saved");select(false)}
            second.fill('\u0000')
        }};return}
        authorize(a){a.choices("Parental Control",listOf("Restrict channels","Restrict provider categories","Remove PIN and restrictions")){i->
            if(i<2)select(i==1) else AlertDialog.Builder(a).setMessage("Remove the PIN and all channel restrictions?").setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->db.edit().clear().apply()}.show()
        }}
    }
}
