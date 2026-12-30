package com.jarvis.mobile.tools.handlers

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherToolHandlerTest {

    @Test
    fun describeWeather_mapsKnownAndUnknownCodes() {
        assertEquals("Trời quang", WeatherToolHandler.describeWeather(0))
        assertEquals("Có mưa", WeatherToolHandler.describeWeather(61))
        assertEquals("Có giông", WeatherToolHandler.describeWeather(95))
        assertEquals("Chưa xác định", WeatherToolHandler.describeWeather(999))
    }

    @Test
    fun getWeather_returnsFailureWhenLocationNotFound() {
        val handler = WeatherToolHandler { JSONObject().put("results", JSONArray()) }
        val result = handler.getWeather("NowhereCity")
        assertFalse(result.getBoolean("success"))
    }

    @Test
    fun getWeather_formatsForecastResponse() {
        var calls = 0
        val handler = WeatherToolHandler {
            calls++
            if (calls == 1) {
                JSONObject().put(
                    "results",
                    JSONArray().put(
                        JSONObject()
                            .put("name", "Hà Nội")
                            .put("country", "Việt Nam")
                            .put("latitude", 21.0285)
                            .put("longitude", 105.8542)
                    )
                )
            } else {
                JSONObject().put(
                    "current",
                    JSONObject()
                        .put("temperature_2m", 26.5)
                        .put("apparent_temperature", 28.0)
                        .put("relative_humidity_2m", 75.0)
                        .put("precipitation", 0.0)
                        .put("wind_speed_10m", 10.2)
                        .put("weather_code", 1)
                )
            }
        }

        val result = handler.getWeather("Hanoi")
        assertTrue(result.getBoolean("success"))
        assertEquals("Hà Nội, Việt Nam", result.getString("location"))
        assertEquals(26.5, result.getDouble("temperature_c"), 0.01)
        assertEquals("Ít mây", result.getString("weather_description"))
    }
}
