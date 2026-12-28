package com.niteowltv.ondemand

fun main(){
    var count=0
    fun verify(name:String, condition:Boolean){check(condition){name};println("PASS: $name");count++}
    val p=CinemaAutoFailoverPolicy
    val first=p.sourceKey("https://cdn.example.com/video/file1?auth=first")
    verify("stable identity ignores expiring auth query",first==p.sourceKey("https://cdn.example.com/video/file1?auth=second"))
    verify("different file has different identity",first!=p.sourceKey("https://cdn.example.com/video/file2"))
    verify("different provider has different identity",first!=p.sourceKey("https://other.example.com/video/file1"))
    verify("file ID in query differentiates generic endpoint",p.sourceKey("https://cdn.example/stream?file=one&token=abc")!=p.sourceKey("https://cdn.example/stream?file=two&token=xyz"))
    verify("no secrets in identity",!first.contains("auth") && first.length==64)
    verify("empty source URL rejected",p.sourceKey("").isEmpty())
    verify("insecure URL rejected",p.sourceKey("http://cdn.example/video").isEmpty())
    verify("credentialed URL rejected",p.sourceKey("https://user:secret@cdn.example/video").isEmpty())
    verify("valid HTTPS URL allowed",p.sourceKey("https://cdn.example/video").isNotEmpty())
    verify("prefer AVC 1080 SDR over HEVC HDR 2160",p.candidateScore("1080p AVC SDR","WEB-DL")>p.candidateScore("2160p HEVC Dolby Vision 10bit","WEB-DL"))
    verify("prefer AVC over same quality HEVC",p.candidateScore("1080p AVC","WEB-DL")>p.candidateScore("1080p HEVC","WEB-DL"))
    verify("prefer SDR over same quality HDR",p.candidateScore("1080p AVC SDR","")>p.candidateScore("1080p AVC HDR", ""))
    verify("reputation influences ranking",p.candidateScore("1080p AVC","",40)>p.candidateScore("1080p AVC","",-40))
    verify("reputation bounded",p.candidateScore("", "",10000)==140)
    verify("no frame does not mean recovered",!p.videoConfirmed(false,0,8000,true,true))
    verify("first frame alone does not mean recovered",!p.videoConfirmed(true,1,8000,true,true))
    verify("several frames too early do not qualify",!p.videoConfirmed(true,10,300,true,true))
    verify("3 frames after time qualifies",p.videoConfirmed(true,3,1400,true,true))
    verify("no video track not recovered",!p.videoConfirmed(true,10,1400,true,false))
    verify("paused player not recovered",!p.videoConfirmed(true,10,1400,false,true))
    verify("failover enabled with budget",p.canSwitch(true,0,false))
    verify("failover disabled respects user",!p.canSwitch(false,0,false))
    verify("no switch while lookup in progress",!p.canSwitch(true,1,true))
    verify("switch cap enforced",!p.canSwitch(true,4,false))
    verify("last switch permitted",p.canSwitch(true,3,false))
    verify("first discovery allowed",p.canLookUp(0))
    verify("second discovery allowed",p.canLookUp(1))
    verify("third discovery denied",!p.canLookUp(2))
    println("PASS: $count NEXUS autonomous failover policy checks")
}
