package com.niteowltv.ondemand

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class PlaybackPin(private val store:Store) {
    private fun derive(pin:String,salt:ByteArray):ByteArray {
        val spec=PBEKeySpec(pin.toCharArray(),salt,90000,256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    fun set(pin:String) {
        require(store.read("settings","pin")==null){"A PIN is already set."}
        require(pin.matches(Regex("[0-9]{4,8}"))){"Use four to eight digits."}
        val salt=ByteArray(16).also(SecureRandom()::nextBytes)
        store.write("settings","pin", Base64.encodeToString(salt+derive(pin,salt),Base64.NO_WRAP))
        store.write("ui","parental","on")
    }
    @Synchronized fun verify(pin:String):Boolean {
        val until=store.read("settings","pinWait")?.second?.toLongOrNull()?:0
        require(System.currentTimeMillis()>=until){"Wait one minute before trying again."}
        val raw=store.read("settings","pin")?.second?:return false
        val bytes=Base64.decode(raw,Base64.DEFAULT)
        val match=pin.length in 4..8&&MessageDigest.isEqual(derive(pin,bytes.copyOfRange(0,16)),bytes.copyOfRange(16,bytes.size))
        val attempts=if(match)0 else (store.read("settings","pinAttempts")?.second?.toIntOrNull()?:0)+1
        if(attempts>=5)store.write("settings","pinWait",(System.currentTimeMillis()+60000).toString())
        store.write("settings","pinAttempts",(attempts%5).toString())
        return match
    }
    fun clear(pin:String){require(verify(pin)){"Incorrect playback PIN."};store.del("settings","pin");store.write("ui","parental","off")}
}
