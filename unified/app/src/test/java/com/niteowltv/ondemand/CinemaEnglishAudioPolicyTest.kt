package com.niteowltv.ondemand

import org.junit.Assert.*
import org.junit.Test

class CinemaEnglishAudioPolicyTest {
    private fun kind(language:String?,label:String?=null,role:Boolean=false)=CinemaEnglishAudioPolicy.kind(language,label,role)
    @Test fun englishTags(){for(tag in listOf("en","eng","en-US","EN_gb","english"))assertEquals(CinemaAudioKind.ENGLISH,kind(tag))}
    @Test fun englishLabels(){assertEquals(CinemaAudioKind.ENGLISH,kind("und","English 5.1"));assertEquals(CinemaAudioKind.ENGLISH,kind(null,"ENG AAC"))}
    @Test fun foreignTagWinsOverEnglishLabel(){assertEquals(CinemaAudioKind.FOREIGN,kind("es","English"));assertEquals(CinemaAudioKind.FOREIGN,kind("jpn","Japanese"))}
    @Test fun unknownDoesNotClaimEnglish(){assertEquals(CinemaAudioKind.UNKNOWN,kind(null,"AAC stereo"));assertEquals(CinemaAudioKind.UNKNOWN,kind("und","Bengali"))}
    @Test fun secondaryLabels(){for(label in listOf("English commentary","Audio Description","English AD","DVS","Narrator","English narrated","Descriptive Audio","Describes Video"))assertEquals(label,CinemaAudioKind.SECONDARY,kind("en",label))}
    @Test fun roleOverridesLanguage(){assertEquals(CinemaAudioKind.SECONDARY,kind("eng","English",true));assertEquals(CinemaAudioKind.SECONDARY,kind(null,null,true))}
    @Test fun narratorFlagRegardlessOfLanguage(){assertEquals(CinemaAudioKind.SECONDARY,kind("es","Narration"))}
    @Test fun normalEnglishAlwaysBeatsUnlabelledOrSecondary(){assertTrue(CinemaAudioKind.ENGLISH.rank>CinemaAudioKind.UNKNOWN.rank);assertTrue(CinemaAudioKind.UNKNOWN.automatic);assertFalse(CinemaAudioKind.SECONDARY.automatic);assertFalse(CinemaAudioKind.FOREIGN.automatic)}
    @Test fun normalAudioLabelsNotRejected(){for(label in listOf("English 5.1","English dubbed","English AAC","English original","English stereo"))assertEquals(CinemaAudioKind.ENGLISH,kind("en",label))}
}
