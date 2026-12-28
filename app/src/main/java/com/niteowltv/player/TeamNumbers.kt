package com.niteowltv.player

import java.util.Locale
import java.math.RoundingMode

internal object TeamNumbers{
    private const val separator="  •  "
    private val names=mapOf(
        "otlosses" to "Overtime Losses","otwins" to "Overtime Wins",
        "avgpointsagainst" to "Points Allowed Per Game","avgpointsfor" to "Points Per Game",
        "avgpoints" to "Points Per Game","avggoalsagainst" to "Goals Allowed Per Game",
        "avggoalsfor" to "Goals Per Game","winpercent" to "Winning Percentage",
        "winpercentage" to "Winning Percentage","fieldgoalpct" to "Field Goal Percentage",
        "threepointfieldgoalpct" to "Three-Point Percentage","avgplayeryards" to "Yards Per Player")
    private val split=Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|[_-]+")
    private val priority=mapOf(
        "Football" to listOf("points per game","points allowed","passing yards","rushing yards","total yards","turnover"),
        "Basketball" to listOf("points per game","points allowed","rebounds","assists","field goal"),
        "Hockey" to listOf("goals per game","goals allowed","overtime","power play","save percentage"),
        "Soccer" to listOf("goals","assists","shots","saves"),
        "Baseball" to listOf("batting average","home runs","runs","earned run","strikeouts"))
    fun format(league:String,rows:List<String>):List<String>{
        val order=priority[Scoreboards.sport(league)].orEmpty()
        return rows.map{entry->
            val code=entry.substringBefore(separator).trim()
            val value=entry.substringAfter(separator,"").trim()
            val label=names[code.lowercase(Locale.ROOT)]?:code.split(split).joinToString(" "){
                when(it.lowercase(Locale.ROOT)){"ot"->"Overtime";"avg"->"Average";"pct"->"Percentage"
                    else->it.replaceFirstChar{c->c.uppercaseChar()}}
            }
            val n=value.removeSuffix("%").toBigDecimalOrNull()
            val key=label.lowercase(Locale.ROOT)
            val shown=when{
                n==null->value
                value.endsWith("%")->n.setScale(1,RoundingMode.HALF_UP).toPlainString()+"%"
                "batting average" in key || "percentage" in key || "on base" in key || "slugging" in key->
                    n.setScale(if(n.abs()<=java.math.BigDecimal.ONE)3 else 1,RoundingMode.HALF_UP).toPlainString()
                "earned run average" in key || key=="era"->n.setScale(2,RoundingMode.HALF_UP).toPlainString()
                "average" in key || "per game" in key || " per " in key->n.setScale(1,RoundingMode.HALF_UP).toPlainString()
                else->n.stripTrailingZeros().toPlainString()
            }
            if(shown.isBlank())label else label+separator+shown
        }.distinct().sortedBy{row->order.indexOfFirst{row.startsWith(it,true)}.takeIf{it>=0}?:Int.MAX_VALUE}
    }
}
