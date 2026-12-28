package com.niteowltv.ondemand

import java.util.Locale

/** Classify actual audio track metadata. Never infer dialogue language from a movie title. */
internal enum class CinemaAudioKind(val rank:Int, val automatic:Boolean) {
    SECONDARY(0,false), FOREIGN(1,false), UNKNOWN(2,true), ENGLISH(3,true)
}

internal object CinemaEnglishAudioPolicy {
    private val englishLabel=Regex("(?i)(?<![a-z])(english|eng)(?![a-z])")
    private val secondaryLabel=Regex("(?i)\\b(commentary|narrator|narration|narrated|descriptive(?:[ -]+audio)?|audio[ -]+descriptions?|describes[ -]+video|DVS|AD)\\b")
    private val unknownTags=setOf("","und","unknown","mul","zxx","mis")

    fun kind(language:String?,label:String?,secondaryRole:Boolean=false):CinemaAudioKind {
        if(secondaryRole || secondaryLabel.containsMatchIn(label.orEmpty()))return CinemaAudioKind.SECONDARY
        val base=language.orEmpty().trim().lowercase(Locale.ROOT).replace('_','-').substringBefore('-')
        if(base in setOf("en","eng","english") || (base in unknownTags && englishLabel.containsMatchIn(label.orEmpty())))return CinemaAudioKind.ENGLISH
        return if(base in unknownTags)CinemaAudioKind.UNKNOWN else CinemaAudioKind.FOREIGN
    }
}
