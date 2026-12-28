package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class TeamHighlightsTest {
    private val pats=TeamHighlights("NFL","New England Patriots","NE")
    private fun clip(title:String,league:String="NFL",publisher:String?=null)=Highlight(
        "aBCd0123456",title,VideoSource(league,"Test","fixture",publisher),100L,"",null,1,HighlightCatalog.matchup(title),90L)

    @Test fun acceptsHomeAwayNicknamesAndCodes(){
        for(title in listOf("Minnesota Vikings vs. New England Patriots | Highlights","Bills @ Patriots",
            "Pats v. Jets","NE vs BUF","Patriots vs. Bills | Week 7","New England Patriots top plays"))
            assertTrue(title,pats.matches(clip(title)))
        assertFalse(pats.matches(clip("Bills vs Jets | Game Highlights")))
        assertFalse(pats.matches(clip("Patriotsville at Buffalo")))
        assertFalse(pats.matches(clip("NFL Week 7 top plays")))
    }
    @Test fun trustworthyParticipantsOverridePublisherAndHeadline(){
        val own=clip("Patriots vs Bills","NFL","New England Patriots")
        val other=HighlightGame("NFL/1","NFL","Buffalo Bills","New York Jets")
        assertFalse(pats.matches(own.copy(game=other)))
        assertFalse(pats.matches(own.copy(participants=listOf("Bills","Jets"))))
        assertFalse(pats.matches(clip("Jets vs Bills","NFL","New England Patriots")))
        assertTrue(pats.matches(clip("Last play","NFL","New England Patriots")))
        assertTrue(pats.matches(clip("Last play").copy(game=other.copy(second="New England Patriots"))))
        assertFalse(pats.matches(own.copy(participants=listOf("Patriots","Bills","Jets","Dolphins"))))
    }
    @Test fun matchingIsLeagueSpecificAndDoesNotUseSharedCities(){
        assertFalse(pats.matches(clip("George Mason Patriots vs VCU","NCAA")))
        assertFalse(pats.matches(clip("Patriots vs Vikings","NBA")))
        val vegas=TeamHighlights("NHL","Vegas Golden Knights","VGK")
        assertTrue(vegas.matches(clip("Sharks vs. Golden Knights","NHL")))
        assertFalse(vegas.matches(clip("Vegas Raiders vs Chiefs","NFL")))
        assertFalse(TeamHighlights("NFL","New York Jets","NYJ").matches(clip("New York Giants vs Bills")))
        assertFalse(TeamHighlights("MLB","Boston Red Sox","BOS").matches(clip("White Sox vs Astros","MLB")))
    }
    @Test fun mappedCompetitionsKeepTheirTeam(){
        val team=TeamHighlights("Premier League","Manchester United","MUN")
        assertTrue(team.matches(clip("Manchester United vs Chelsea","Soccer")))
        assertFalse(team.matches(clip("Manchester City vs Chelsea","Soccer")))
        val college=TeamHighlights("NCAA Football","Test Bears","TST")
        assertFalse(college.matches(clip("Test Bears vs Hawks","NCAA")
            .copy(game=HighlightGame("NCAA Men/7","NCAA","Test Bears","Test Hawks"))))
    }
}
