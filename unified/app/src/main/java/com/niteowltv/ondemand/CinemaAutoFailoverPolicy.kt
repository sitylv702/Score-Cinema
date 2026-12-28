package com.niteowltv.ondemand

import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** Pure playback failover policy. A source is never considered verified until video frames render.
 * The caller must obtain candidates through the existing authorized playback resolver.
 * This class does not obtain URLs or make network calls.
 */
internal object CinemaAutoFailoverPolicy {
    const val MAX_SOURCE_SWITCHES=4
    const val MAX_DISCOVERY_ATTEMPTS=2
    const val MAX_RETAINED_ALTERNATES=24
    const val RECOVERY_COOLDOWN_MS=2_500L
    const val MIN_RENDERED_FRAMES=3
    const val VERIFY_AFTER_MS=1_200L

    /** A hash of endpoint host/path, without credentials, query, fragments or userinfo. */
    fun sourceKey(url:String):String {
        val parsed=runCatching { URI(url) }.getOrNull() ?: return ""
        if(parsed.scheme?.lowercase(Locale.ROOT)!="https" || parsed.host.isNullOrBlank() || parsed.userInfo!=null) return ""
        // Keep stable file identifiers when a provider uses one generic /stream endpoint.
        // Ignore volatile auth, signature and expiry query parameters.
        val stableNames=setOf("id","file","fileid","hash","infohash","index","video","streamid")
        val stableQuery=parsed.rawQuery.orEmpty().split('&').mapNotNull{part->
            val name=part.substringBefore('=',"").lowercase(Locale.ROOT)
            if(name in stableNames) part.take(300) else null
        }.sorted().joinToString("&")
        val normalized=parsed.host.lowercase(Locale.ROOT)+":"+(if(parsed.port<0)443 else parsed.port)+parsed.rawPath.orEmpty()+"?"+stableQuery
        val digest=MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private val rxAvc=Regex("\\b(avc|h[.]?264|x264)\\b")
    private val rx1080=Regex("\\b(1080p|fhd)\\b")
    private val rx720=Regex("\\b(720p|hd)\\b")
    private val rxSdr=Regex("\\b(sdr|8[ -]?bit)\\b")
    private val rxHevc=Regex("\\b(hevc|h[.]?265|x265)\\b")
    private val rxHdr=Regex("\\b(dolby[ .-]?vision|dv|hdr10[+]?|hdr)\\b")
    private val rxHighBit=Regex("\\b(10[ -]?bit|12[ -]?bit|av1)\\b")
    private val rx4k=Regex("\\b(2160p|4k)\\b")
    private val rxEnglish=Regex("\\b(english|eng)\\b")

    /** Preference, not proof of compatibility. Provider's own 'ready' label isn't a verified video frame. */
    fun candidateScore(title:String,description:String,history:Int=0):Int {
        val text=(title+" "+description).lowercase(Locale.ROOT)
        var score=history.coerceIn(-140,140)
        if(rxAvc.containsMatchIn(text))score+=85
        if(rx1080.containsMatchIn(text))score+=30
        else if(rx720.containsMatchIn(text))score+=18
        if(rxSdr.containsMatchIn(text))score+=20
        if(rxHevc.containsMatchIn(text))score-=25
        if(rxHdr.containsMatchIn(text))score-=45
        if(rxHighBit.containsMatchIn(text))score-=20
        if(rx4k.containsMatchIn(text))score-=8
        // Source labels are only a preference; actual audio tracks are checked by the player.
        if(rxEnglish.containsMatchIn(text))score+=20
        return score
    }

    fun videoConfirmed(firstFrameSeen:Boolean, framesSinceFirst:Int, sinceFirstMs:Long,
                       playing:Boolean, videoTrackSelected:Boolean):Boolean {
        return playing && firstFrameSeen && videoTrackSelected &&
            framesSinceFirst>=MIN_RENDERED_FRAMES && sinceFirstMs>=VERIFY_AFTER_MS
    }

    fun canSwitch(enabled:Boolean,switches:Int,lookupPending:Boolean):Boolean =
        enabled && switches<MAX_SOURCE_SWITCHES && !lookupPending

    fun canLookUp(attempts:Int):Boolean=attempts<MAX_DISCOVERY_ATTEMPTS
}
