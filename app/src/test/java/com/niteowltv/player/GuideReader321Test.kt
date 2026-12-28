package com.niteowltv.player

import org.junit.Test
import org.kxml2.io.KXmlParser
import java.time.Instant
import java.util.TimeZone

class GuideReader321Test {
    private val at=Instant.parse("2026-12-08T19:30:00Z").toEpochMilli()
    private fun station(name:String="Example",id:String="fixture",url:String="https://fixture.invalid/live")=Station(name,"General",id,url)
    private fun event(id:String="fixture",title:String="Current",start:String="20261208190000 Z",end:String?="20261208200000 Z")=
        "<programme channel=\"$id\" start=\"$start\""+(end?.let{" stop=\"$it\""}?:"")+"><title>$title</title></programme>"
    private fun channel(id:String,name:String)="<channel id=\"$id\"><display-name>$name</display-name></channel>"
    private fun parse(xml:String,stations:List<Station>,options:GuideReader.Options=GuideReader.Options(),report:GuideReader.Report?=null)=
        GuideReader.parse(("<tv>"+xml+"</tv>").byteInputStream(),stations,at,KXmlParser(),options=options,report=report)
    private fun equal(expected:Any?,actual:Any?){check(expected==actual){"Expected $expected; got $actual"}}

    @Test fun explicitRegionConflictDoesNotWinById(){
        val s=station("HBO West","hbo")
        val report=GuideReader.Report()
        check(parse(channel("hbo","HBO East")+event("hbo"),listOf(s),report=report).isEmpty())
        equal("conflicting_feed",report.issues[s.key])
    }
    @Test fun explicitCountryConflictDoesNotWinById(){
        val s=station("US: Network","network")
        check(parse(channel("network","UK: Network")+event("network"),listOf(s)).isEmpty())
    }
    @Test fun callsignMustMatchTheActualLocalAffiliate(){
        val s=station("WABC HD","abc")
        check(parse(channel("abc","ABC KTNV Las Vegas")+event("abc"),listOf(s)).isEmpty())
        val local=station("KTNV HD","")
        equal("Current",parse(channel("abc","ABC KTNV Las Vegas")+event("abc"),listOf(local))[local.key]?.single()?.title)
    }
    @Test fun exactIdsRemainCaseSensitive(){
        val upper=station("Unknown upper","News","https://fixture.invalid/one")
        val lower=station("Unknown lower","news","https://fixture.invalid/two")
        val xml=channel("News","First feed")+channel("news","Second feed")+event("News","Upper")+event("news","Lower")
        val rows=parse(xml,listOf(upper,lower))
        equal("Upper",rows[upper.key]?.single()?.title);equal("Lower",rows[lower.key]?.single()?.title)
        check(parse(xml,listOf(station("Unrelated","NEWS"))).isEmpty())
    }
    @Test fun aUniqueFoldedIdCanRecoverCaseOnlyProviderMistakes(){
        val s=station("Example","FIXTURE")
        equal("Current",parse(event(),listOf(s))[s.key]?.single()?.title)
    }
    @Test fun programmeCaseVariantsAttachToTheUniqueDeclaredChannel(){
        val s=station("Example","news.us")
        val declaration=channel("news.us","Example")
        val programme=event("NEWS.US")
        // Resolution must use the complete declaration set, including declarations arriving late.
        for(xml in listOf(declaration+programme,programme+declaration)){
            val report=GuideReader.Report()
            equal("Current",parse(xml,listOf(s),report=report)[s.key]?.single()?.title)
            equal(setOf("news.us"),report.channels.keys)
            equal("news.us",report.matches[s.key])
            equal(1,report.programsSeen);equal(1,report.relevantPrograms);equal(1,report.usablePrograms)
        }
    }
    @Test fun caseRecoveryAlsoUsesADeclaredNameOrExplicitManualAssignment(){
        val s=station("Example","")
        val xml=channel("news.us","Example")+event("NEWS.US")
        equal("Current",parse(xml,listOf(s),GuideReader.Options(trustIds=false))[s.key]?.single()?.title)
        val manual=station("Unrelated","wrong")
        val options=GuideReader.Options(manualIds=mapOf(manual.key to "news.us"),trustIds=false)
        equal("Current",parse(xml,listOf(manual),options)[manual.key]?.single()?.title)
    }
    @Test fun anAmbiguousProgrammeCaseVariantNeverCombinesDeclaredFeeds(){
        val upper=station("First feed","News","https://fixture.invalid/one")
        val lower=station("Second feed","news","https://fixture.invalid/two")
        val declarations=channel("News","First feed")+channel("news","Second feed")
        for(xml in listOf(declarations+event("NEWS"),event("NEWS")+declarations)){
            val report=GuideReader.Report()
            check(parse(xml,listOf(upper,lower),report=report).isEmpty())
            equal(setOf("News","news"),report.channels.keys)
            equal(1,report.programsSeen);equal(1,report.relevantPrograms);equal(0,report.usablePrograms)
        }
    }
    @Test fun programmeOnlyFeedsWithDifferentCaseRemainDistinct(){
        val upper=station("Unknown upper","News","https://fixture.invalid/one")
        val lower=station("Unknown lower","news","https://fixture.invalid/two")
        val xml=event("News","Upper")+event("news","Lower")
        val rows=parse(xml,listOf(upper,lower))
        equal("Upper",rows[upper.key]?.single()?.title);equal("Lower",rows[lower.key]?.single()?.title)
        check(parse(xml,listOf(station("Unrelated","NEWS"))).isEmpty())
    }
    @Test fun aLateDistinctDeclarationPreventsPrematureCaseRecovery(){
        val upper=station("First feed","News","https://fixture.invalid/one")
        val lower=station("Second feed","news","https://fixture.invalid/two")
        val xml=channel("News","First feed")+event("news","Lower")+channel("news","Second feed")
        val rows=parse(xml,listOf(upper,lower))
        check(upper.key !in rows)
        equal("Lower",rows[lower.key]?.single()?.title)
    }
    @Test fun categoryCountryLabelsDoNotOverrideAnExactProviderFeed(){
        val s=Station("BBC One","US: Favorites","BBCOne.uk","https://fixture.invalid/live")
        equal("Current",parse(channel("BBCOne.uk","BBC One")+event("BBCOne.uk"),listOf(s))[s.key]?.single()?.title)
    }
    @Test fun geographicSuffixesDoNotContradictAnExplicitUsFeedId(){
        for((label,id) in listOf("NBC Los Angeles CA" to "KNBC.us","ABC Indianapolis IN" to "WRTV.us","CBS Dover DE" to "WBOC.us")){
            val s=station(label,id)
            equal("Current",parse(channel(id,id.substringBefore('.'))+event(id),listOf(s))[s.key]?.single()?.title)
        }
    }
    @Test fun structuredCountryConflictsStillRejectExactIds(){
        for(label in listOf("CA: Network","Network [CA]","Network (CA)")){
            val s=station(label,"network.us")
            check(parse(channel("network.us","US: Network")+event("network.us"),listOf(s)).isEmpty())
        }
    }
    @Test fun diagnosticsSeparateCandidateRecordsFromDeduplicatedUsableRows(){
        val one=station(url="https://fixture.invalid/one");val two=station(url="https://fixture.invalid/two")
        val xml=event()+event()+event(title="Invalid stop",end="bad value")+event("unrelated")+
            event(title="Next",start="20261208200000Z",end="20261208210000Z")
        val report=GuideReader.Report()
        val rows=parse(xml,listOf(one,two),report=report)
        equal(2,rows[one.key]?.size);check(rows[one.key]===rows[two.key])
        equal(5,report.programsSeen);equal(4,report.relevantPrograms);equal(2,report.usablePrograms)
    }
    @Test fun diagnosticsRemainAvailableWhenNoSchedulesMatch(){
        val unmatched=GuideReader.Report()
        check(parse(channel("other","Other channel")+event("other"),listOf(station()),report=unmatched).isEmpty())
        equal(1,unmatched.programsSeen);equal(0,unmatched.relevantPrograms);equal(0,unmatched.usablePrograms)
        val rejected=GuideReader.Report();val s=station("HBO West","hbo")
        check(parse(channel("hbo","HBO East")+event("hbo"),listOf(s),report=rejected).isEmpty())
        equal(1,rejected.programsSeen);equal(1,rejected.relevantPrograms);equal(0,rejected.usablePrograms)
    }
    @Test fun fallbackSourcesDoNotJoinCoincidentalNumericIds(){
        val s=station("HBO West","1")
        val xml=channel("1","Another network")+event("1","Wrong program")
        check(parse(xml,listOf(s),GuideReader.Options(trustIds=false)).isEmpty())
        check(parse(xml,listOf(station("1","different")),GuideReader.Options(trustIds=false)).isEmpty())
        val manual=GuideReader.Options(manualIds=mapOf(s.key to "1"),trustIds=false)
        equal("Wrong program",parse(xml,listOf(s),manual)[s.key]?.single()?.title)
    }
    @Test fun manualMappingIsExplicitAndCanOverrideMetadata(){
        val s=station("Wrong provider label West","old")
        val xml=channel("chosen","Verified East")+event("chosen","Chosen program")
        val report=GuideReader.Report()
        val options=GuideReader.Options(manualIds=mapOf(s.key to "chosen"))
        equal("Chosen program",parse(xml,listOf(s),options,report)[s.key]?.single()?.title)
        equal("manual",report.methods[s.key]);equal("chosen",report.matches[s.key])
        check(parse(xml,listOf(s),options.copy(manualIds=mapOf(s.key to "missing"))).isEmpty())
    }
    @Test fun ambiguousNameDoesNotPreferTheOnlyFeedWithEvents(){
        val s=station("Network","")
        val xml=channel("east","Network")+channel("west","Network")+event("east")
        val report=GuideReader.Report()
        check(parse(xml,listOf(s),report=report).isEmpty())
        equal("ambiguous_name",report.issues[s.key])
    }
    @Test fun countryTagsAndQualityCanBeNormalizedWithoutLosingFeedIdentity(){
        val s=station("US: News West HD","")
        val xml=channel("west.us","News West")+channel("east.us","News East")+event("west.us","West")+event("east.us","East")
        equal("West",parse(xml,listOf(s))[s.key]?.single()?.title)
    }
    @Test fun delayedFeedCannotUseTheOrdinaryFeedAutomatically(){
        val s=station("Network +1","network")
        check(parse(channel("network","Network")+event("network"),listOf(s)).isEmpty())
    }
    @Test fun utcDefaultAndUserOffsetsAreAppliedExactlyOnce(){
        val before=TimeZone.getDefault()
        try{
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
            val s=station()
            val xml=event(start="20261208190000",end="20261208200000")
            val options=GuideReader.Options(globalOffsetMinutes=60,offsetsMinutes=mapOf(s.key to -30))
            val show=parse(xml,listOf(s),options)[s.key]!!.single()
            equal(Instant.parse("2026-12-08T19:30:00Z").toEpochMilli(),show.start)
            equal(3600000L,show.end-show.start)
        }finally{TimeZone.setDefault(before)}
    }
    @Test fun duplicateChannelStreamsShareTheSameShiftedSchedule(){
        val one=station(url="https://fixture.invalid/one");val two=station(url="https://fixture.invalid/two")
        val rows=parse(event(),listOf(one,two),GuideReader.Options(globalOffsetMinutes=60))
        check(rows[one.key]===rows[two.key])
    }
    @Test fun duplicateProgramsCollapseAndConflictingOverlapsAreWithheld(){
        val a=Show(1000,3000,"One","","Short")
        val duplicate=a.copy(description="A longer description")
        val b=Show(2000,4000,"Two","")
        val c=Show(4000,5000,"Next","")
        equal(listOf(duplicate,c),GuideMatching.normalize(listOf(a,duplicate,c)))
        equal(listOf(c),GuideMatching.normalize(listOf(a,duplicate,b,c)))
        check(GuideMatching.normalize(listOf(a,a.copy(title="Conflicting title"))).isEmpty())
    }
    @Test fun missingStopsAreInferredOnlyFromNearbyKnownStarts(){
        val s=station()
        val xml=event(title="No stop",end=null)+event(title="Next",start="20261208200000Z",end="20261208210000Z")
        val rows=parse(xml,listOf(s))[s.key]!!
        equal(2,rows.size);equal(rows[1].start,rows[0].end)
        val distant=event(title="No stop",end=null)+event(title="Next day",start="20261209100000Z",end="20261209110000Z")
        equal(listOf("Next day"),parse(distant,listOf(s))[s.key]?.map{it.title})
    }
    @Test fun explicitInvalidStopsAreNeverInferred(){
        val s=station()
        val xml=event(title="Invalid",end="bad value")+event(title="Next",start="20261208200000Z",end="20261208210000Z")
        equal(listOf("Next"),parse(xml,listOf(s))[s.key]?.map{it.title})
        check(parse(event(start="20261232190000Z",end="20261232200000Z"),listOf(s)).isEmpty())
    }
    @Test fun manualSearchCatalogSurvivesWithoutMatchingListings(){
        val report=GuideReader.Report()
        check(parse(channel("other","Other channel"),listOf(station()),report=report).isEmpty())
        equal(listOf("Other channel"),report.channels["other"])
    }
    @Test fun exactPlaceholdersDoNotCountAsListings(){
        val s=station()
        for(title in listOf("No listing available"," NO EPG DATA ","TBA"))
            check(parse(event(title=title),listOf(s)).isEmpty())
        equal("The TBA Story",parse(event(title="The TBA Story"),listOf(s))[s.key]?.single()?.title)
    }
    @Test fun primaryEventsKeepTheirTimesAndOnlyWholeGapsAreFilled(){
        val primary=listOf(Show(1000,2000,"Primary one",""),Show(3000,4000,"Primary two",""))
        val fallback=listOf(Show(1500,2500,"Partial overlap",""),Show(2500,3000,"Whole gap",""),
            Show(3000,4000,"Wrong competing title",""),Show(4000,5000,"Following",""))
        val merged=GuideMerge.gaps(primary,fallback)
        equal(listOf("Primary one","Whole gap","Primary two","Following"),merged.map{it.title})
        check(merged[0]===primary[0] && merged[2]===primary[1])
        check(GuideMerge.gaps(primary,listOf(Show(1000,2000,"Overwrite", "")))===primary)
    }
    @Test fun currentProgramUsesExclusiveEndAndDoesNotFillUnscheduledGaps(){
        val list=listOf(Show(1000,2000,"One",""),Show(3000,4000,"Two",""))
        equal("One",GuideWindow.program(list,1999)?.title)
        equal(null,GuideWindow.program(list,2000));equal(null,GuideWindow.program(list,2999))
        equal("Two",GuideWindow.program(list,3000)?.title)
    }
    @Test fun offsetsCrossMidnightWithoutChangingRuntime(){
        val s=station()
        val source=event(start="20261208233000Z",end="20261209003000Z")
        val show=parse(source,listOf(s),GuideReader.Options(globalOffsetMinutes=90))[s.key]!!.single()
        equal(Instant.parse("2026-12-09T01:00:00Z").toEpochMilli(),show.start)
        equal(Instant.parse("2026-12-09T02:00:00Z").toEpochMilli(),show.end)
        val original=Show(Instant.parse("2026-12-08T23:30:00Z").toEpochMilli(),Instant.parse("2026-12-09T00:30:00Z").toEpochMilli(),"Short guide","")
        val shifted=GuideMerge.shifted(listOf(original),90).single()
        equal(show.start,shifted.start);equal(show.end,shifted.end)
    }
    @Test fun numericAndNamedZonesRespectTheActualInstantIncludingDst(){
        val s=station()
        val zone14=parse(event(start="20261209090000 +14:00",end="20261209100000 +1400"),listOf(s))[s.key]!!.single()
        equal(Instant.parse("2026-12-08T19:00:00Z").toEpochMilli(),zone14.start)
        val xml="<tv>"+event(start="202611010130 PDT",end="202611010130 PST")+"</tv>"
        val dst=GuideReader.parse(xml.byteInputStream(),listOf(s),Instant.parse("2026-11-01T09:00:00Z").toEpochMilli(),KXmlParser())[s.key]!!.single()
        equal(3600000L,dst.end-dst.start)
        check(parse(event(start="20261209090000 +14:99",end="20261209100000 +1400"),listOf(s)).isEmpty())
    }
    @Test fun nonXmltvAndTruncatedResponsesFailInsteadOfPublishingEmptySuccess(){
        for(xml in listOf("<html><body>Login</body></html>","<error>Unavailable</error>",
            "<tv>","<tv><channel id=\"x\">","<tv><channel id=\"x\"/>","<tv>"+event(),
            "<tv><tv></tv>","<tv/><tv/>","<tv/><channel id=\"x\">")){
            var failed=false
            try{GuideReader.parse(xml.byteInputStream(),listOf(station()),at,KXmlParser())}catch(_:Exception){failed=true}
            check(failed){"Non-guide or incomplete response must fail: $xml"}
        }
        check(parse("",listOf(station())).isEmpty())
        check(GuideReader.parse("<tv/>".byteInputStream(),listOf(station()),at,KXmlParser()).isEmpty())
    }
    @Test fun incompleteDownloadDoesNotPublishPartialListingsOrDiagnostics(){
        val s=station()
        val report=GuideReader.Report()
        val identities=mutableMapOf("existing" to "Cached identity")
        val xml="<tv>"+channel("fixture","Example")+event()
        val failure=runCatching{
            GuideReader.parse(xml.byteInputStream(),listOf(s),at,KXmlParser(),identities=identities,report=report)
        }.exceptionOrNull()
        check(failure!=null){"A complete programme inside an incomplete download must not be published"}
        equal(mapOf("existing" to "Cached identity"),identities)
        check(report.channels.isEmpty() && report.matches.isEmpty() && report.methods.isEmpty() && report.issues.isEmpty())
        equal(0,report.programsSeen);equal(0,report.relevantPrograms);equal(0,report.usablePrograms)
    }
}
