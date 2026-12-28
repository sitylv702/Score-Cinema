package com.niteowltv.player
import org.junit.Assert.*
import org.junit.Test
class HomeWeatherTest {
    @Test fun formatsCurrentVegasConditions() {
        val day=HomeWeather.format("""{"current":{"temperature_2m":52.4,"weather_code":0,"is_day":1}}""")
        assertEquals("☀   Las Vegas, NV   52°F   Clear",day)
        val night=HomeWeather.format("""{"current":{"temperature_2m":43.6,"weather_code":1,"is_day":0}}""")
        assertTrue(night.startsWith("☾"));assertTrue(night.endsWith("44°F   Mostly clear"))
    }
    @Test fun rejectsMissingWeatherInsteadOfInventingConditions() {
        assertThrows(org.json.JSONException::class.java){HomeWeather.format("""{"current":{}}""")}
    }
}
