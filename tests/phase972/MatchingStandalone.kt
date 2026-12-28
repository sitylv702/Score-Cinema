package com.niteowltv.player
fun main(){
 val names=listOf("NE @ BUF","Buffalo Bills vs Pats","NE BUF vs NYJ","NE @ BUF post-game","CBS HD","NE @ BUF Movie")
 val channels=names.map{Station(it,"Event feeds",it,it)}
 val g=Match("1","NFL",0,Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),"in","",emptyList())
 val teams=GameBroadcasts.Teams(g)
 check(GameBroadcasts.namedFeeds(channels).filter{teams.feed(it)}.map{it.station}==channels.take(2))
 val lineup=List(20000){i->Station(names[i%6]+" $i","Event feeds","$i","$i")}
 val index=GameBroadcasts.namedFeeds(lineup)
 check(lineup.filter{teams.feed(it)}==index.filter{teams.feed(it)}.map{it.station})
 println("PASS: expected matches, rejection cases and 20,000-channel indexed/direct parity (fixture URL keys).")
}
