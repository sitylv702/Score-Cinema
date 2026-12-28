package com.niteowltv.player

/** Synthetic fixture checks only. No claim about current publisher feeds or Android rendering. */
fun main(){
    val now=HighlightFreshness.instant("2026-12-07T08:02:00Z")!!
    val recent=now-60*60*1000L
    val game=Match("game","NBA",recent,Side("Boston Celtics","BOS"),Side("Los Angeles Lakers","LAL"),"post","Final",emptyList())
    val src=HighlightCatalog.sources.first{it.league=="NBA"}
    fun verify(title:String,description:String="",recorded:String="",games:List<Match> = listOf(game))=HighlightFreshness.verify(title,description,recorded,now,now,"NBA",games)
    fun feed(title:String,channel:String?=src.channel,published:String?="2026-12-07T08:01:00.123456Z",recorded:String?=null,description:String="")="""<feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/"><yt:channelId>${src.channel.drop(2)}</yt:channelId><entry>${channel?.let{"<yt:channelId>$it</yt:channelId>"}.orEmpty()}<yt:videoId>abcdefghijk</yt:videoId><title>$title</title>${published?.let{"<published>$it</published>"}.orEmpty()}${recorded?.let{"<yt:recorded>$it</yt:recorded>"}.orEmpty()}<media:group><media:description>$description</media:description></media:group></entry></feed>"""
    var passed=0
    fun test(name:String,block:()->Boolean){check(block()){name};println("PASS $name");passed++}
    test("fractional Atom timestamp"){HighlightFreshness.instant("2026-12-07T08:02:00.123456Z")==now+123}
    test("missing seconds Atom timestamp"){HighlightFreshness.instant("2026-12-07T08:02Z")==now}
    test("undated title uses matching recent schedule"){verify("Celtics vs Lakers | Full Game Highlights")==recent}
    test("official description after promotional line supplies participants"){verify("Game Highlights","Subscribe for more replays\nhttps://example.invalid\nCeltics vs Lakers | Game Highlights")==recent}
    test("unmatched title rejected"){verify("Knicks vs Lakers Highlights")==null}
    test("old event title rejected"){verify("Celtics vs Lakers | December 1, 2026 | Highlights")==null}
    test("upload date alone rejected"){verify("Game Highlights",games=emptyList())==null}
    test("archived clip rejected even with fresh recorded date"){verify("Classic Celtics vs Lakers Highlights",recorded="2026-12-07T08:00Z")==null}
    test("ambiguous same-team schedule rejected"){verify("Celtics vs Lakers Highlights",games=listOf(game,game.copy(id="two",start=recent-1)))==null}
    test("72-hour boundary excluded"){!HighlightFreshness.eligible(now-HighlightFreshness.WINDOW,now)}
    test("one millisecond inside 72 hours included"){HighlightFreshness.eligible(now-HighlightFreshness.WINDOW+1,now)}
    test("future event excluded"){!HighlightFreshness.eligible(now+1,now)}
    test("missing repeated channel ID accepted from authenticated feed with explicit event proof"){HighlightCatalog.parse(feed("Celtics vs Lakers Highlights",channel=null),src,now,listOf(game)).single().eventAt==recent}
    test("conflicting channel ID rejected"){HighlightCatalog.parse(feed("Celtics vs Lakers Highlights",channel="wrong"),src,now,listOf(game)).isEmpty()}
    test("missing published date allowed with independent recorded event time"){HighlightCatalog.parse(feed("Celtics vs Lakers Highlights",published=null,recorded="2026-12-07T07:02Z"),src,now,listOf(game)).single().eventAt==recent}
    test("missing published date and no independently dated identity rejected"){HighlightCatalog.parse(feed("Celtics vs Lakers Highlights",published=null),src,now,listOf(game)).isEmpty()}
    test("recorded-date freshness supersedes upload freshness"){HighlightCatalog.parse(feed("Celtics vs Lakers Highlights",recorded="2026-11-20T09:00Z"),src,now,listOf(game)).isEmpty()}
    val ufc=Match("ufc1","UFC",recent,Side("Fighter One","ONE"),Side("Fighter Two","TWO"),"post","Final",emptyList(),eventTitle="UFC 335: Fighter One vs Fighter Two")
    test("numbered UFC card resolves several verified bout times"){HighlightFreshness.verify("UFC 335 Highlights","","",now,now,"UFC",listOf(ufc,ufc.copy(id="ufc2",start=recent-1000,first=Side("Other One","O1"),second=Side("Other Two","O2"))))==recent-1000}
    test("old UFC number cannot match new rematch"){HighlightFreshness.verify("UFC 300 | Fighter One vs Fighter Two Highlights","","",now,now,"UFC",listOf(ufc))==null}
    val today=Highlight("today","Today Highlights",src,now,"",null,0,eventAt=now-60000)
    val yesterday=today.copy(id="yesterday",title="Yesterday Highlights",eventAt=recent)
    test("Pacific today and recent grouping"){HighlightCatalog.catalog(listOf(today,yesterday),"NBA",now)==HighlightSections(listOf(today),listOf(yesterday),false)}
    test("sports filter excludes other league"){HighlightCatalog.catalog(listOf(today,yesterday),"NFL",now)==HighlightSections(emptyList(),emptyList(),false)}
    test("valid official portrait URL accepted"){FightArtworkPolicy.usable("https://a.espncdn.com/i/headshots/mma/players/full/12345.png")}
    test("placeholder and generic logos rejected"){listOf("https://example.invalid/default-fighter.png","https://example.invalid/logo.png","https://example.invalid/logos/ufc.png","https://example.invalid/no_image.png").none(FightArtworkPolicy::usable)}
    test("insecure and non-host URLs rejected"){listOf("http://example.invalid/photo.jpg","file:///tmp/photo.jpg","https://user@example.invalid/photo.jpg").none(FightArtworkPolicy::usable)}
    test("full name identity does not match just surname"){!FightArtworkPolicy.samePerson("John Smith","Smith") && !FightArtworkPolicy.samePerson("John Smith","Jack Smith") && FightArtworkPolicy.samePerson("José Aldo","Jose Aldo")}
    test("poster must be tied to exact event title"){FightArtworkPolicy.eventTitleMatches("Jones vs Smith","Jones vs Smith - Official event") && !FightArtworkPolicy.eventTitleMatches("Jones vs Smith","Jones vs Brown")}
    val a=Station("One","Sports","1","https://example.invalid/1");val b=a.copy(name="Two",url="https://example.invalid/2")
    test("Quick Switch preserves order and deduplicates streams"){QuickChannels.resolve(listOf("b","missing","a","alias","b"),mapOf("a" to a,"b" to b,"alias" to a.copy(name="Alias")))==listOf(b,a)}
    test("Quick Switch preserves empty favorites"){QuickChannels.resolve(emptyList(),mapOf("a" to a)).isEmpty()}
    test("Quick Switch swipe rules unchanged"){QuickChannels.swipe(4f,-60f,42)&&!QuickChannels.swipe(90f,-50f,42)&&!QuickChannels.swipe(0f,80f,42)}
    println("$passed standalone fixture assertions passed")
}
