package com.niteowltv.player

import android.content.SharedPreferences
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal object HomeWeather {
    const val PERIOD=30*60_000L
    const val RETRY=10*60_000L
    private val client by lazy { OkHttpClient.Builder().callTimeout(8,TimeUnit.SECONDS).build() }
    fun condition(code:Int)=when(code){
        0->"Clear";1->"Mostly clear";2->"Partly cloudy";3->"Overcast"
        45,48->"Fog";51,53,55,56,57->"Drizzle";61,63,65,66,67->"Rain"
        71,73,75,77,85,86->"Snow";80,81,82->"Showers";95,96,99->"Thunderstorms"
        else->""
    }
    fun read():String {
        val url="https://api.open-meteo.com/v1/forecast?latitude=36.17&longitude=-115.14&current=temperature_2m,weather_code,is_day&temperature_unit=fahrenheit"
        val request=Request.Builder().url(url).build()
        return client.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            format(response.body!!.string())
        }
    }
    fun format(response:String):String {
            val current=JSONObject(response).getJSONObject("current")
            val temp=current.getDouble("temperature_2m");require(temp.isFinite())
            val code=current.getInt("weather_code")
            val icon=when(code){0,1->if(current.optInt("is_day")==1)"☀" else "☾";in 2..48->"☁";in 51..67,in 80..82->"☂";in 71..77,85,86->"❄";else->"•"}
            return "$icon   Las Vegas, NV   ${temp.roundToInt()}°F   ${condition(code)}".trimEnd()
    }
    fun display(p:SharedPreferences,now:Long):String {
        val age=now-p.getLong("weatherAt",0)
        val text=p.getString("weatherText",null)?:return "Las Vegas, NV   ·   Weather unavailable"
        return when(age){in 0 until PERIOD->text;in PERIOD..(2*60*60_000L)->"$text   ·   Cached";else->"Las Vegas, NV   ·   Weather unavailable"}
    }
}
