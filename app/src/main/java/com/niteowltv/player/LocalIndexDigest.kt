package com.niteowltv.player

import java.security.MessageDigest

/** Length-prefixed fields preserve the existing on-disk index identity. */
internal class LocalIndexDigest {
    private val digest=MessageDigest.getInstance("SHA-256")
    private val length=ByteArray(4)
    fun add(value:String){
        val bytes=value.toByteArray(Charsets.UTF_8)
        val n=bytes.size
        for(i in 0..3)length[i]=(n ushr (24-8*i)).toByte()
        digest.update(length);digest.update(bytes)
    }
    fun finish():String {
        val alphabet="0123456789abcdef"
        return buildString(64){for(b in digest.digest()){val n=b.toInt() and 255;append(alphabet[n ushr 4]);append(alphabet[n and 15])}}
    }
}
