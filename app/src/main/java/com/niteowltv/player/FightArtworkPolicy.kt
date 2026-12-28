package com.niteowltv.player

import java.net.URI
import java.text.Normalizer
import java.util.Locale

/** Only explicitly associated event/athlete artwork is eligible. No name-search guesses. */
internal object FightArtworkPolicy {
    private val generic=Regex("""(?i)(?:^|[/_.-])(?:logos?|placeholder|default|generic|silhouette|no[-_]?image|missing|blank|avatar|coming[-_]?soon|social[-_]sharing[-_]image)(?:[/_.-]|$)""")
    fun usable(value:String):Boolean {
        if(value.isBlank())return false
        val uri=runCatching{URI(value)}.getOrNull()?:return false
        return uri.scheme.equals("https",true) && !uri.host.isNullOrBlank() && uri.userInfo==null &&
            !uri.path.isNullOrBlank() && !generic.containsMatchIn(uri.path)
    }
    private val marks=Regex("\\p{M}+")
    private val separators=Regex("[^\\p{L}\\p{N}]+")
    fun name(value:String):String=Normalizer.normalize(value,Normalizer.Form.NFD).replace(marks,"")
        .lowercase(Locale.ROOT).replace(separators," ").trim()
    fun samePerson(a:String,b:String)=name(a).isNotBlank() && name(a)==name(b)
    fun eventTitleMatches(expected:String,observed:String):Boolean {
        val e=name(expected);val o=" "+name(observed)+" "
        return e.length>=8 && o.contains(" $e ")
    }
}
