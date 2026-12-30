package com.jarvis.mobile.tools.handlers

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Modular handler for weather lookup using Open-Meteo geocoding and forecast APIs.
 */
class WeatherToolHandler(
    private val jsonFetcher: (URL) -> JSONObject = ::defaultRequestJson
) {

    fun getWeather(location: String): JSONObject {
        val encodedLocation = URLEncoder.encode(location, "UTF-8")

        val geoUrl = URL(
            "https://geocoding-api.open-meteo.com/v1/search" +
                "?name=$encodedLocation" +
                "&count=1&language=vi&format=json"
        )

        val geo = jsonFetcher(geoUrl)
        val results = geo.optJSONArray("results")

        if (results == null || results.length() == 0) {
            return JSONObject()
                .put("success", false)
                .put("message", "Không tìm thấy địa điểm $location.")
        }

        val place = results.getJSONObject(0)

        val latitude = place.getDouble("latitude")
        val longitude = place.getDouble("longitude")
        val placeName = place.optString("name", location)
        val country = place.optString("country", "")

        val forecastUrl = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latitude" +
                "&longitude=$longitude" +
                "&current=temperature_2m,relative_humidity_2m," +
                "apparent_temperature,precipitation,weather_code," +
                "wind_speed_10m" +
                "&timezone=auto"
        )

        val forecast = jsonFetcher(forecastUrl)
        val current = forecast.optJSONObject("current")
            ?: throw IllegalStateException("Không có dữ liệu thời tiết hiện tại.")

        val weatherCode = current.optInt("weather_code", -1)

        return JSONObject()
            .put("success", true)
            .put("location", "$placeName, $country")
            .put("temperature_c", current.optDouble("temperature_2m"))
            .put("feels_like_c", current.optDouble("apparent_temperature"))
            .put("humidity_percent", current.optDouble("relative_humidity_2m"))
            .put("precipitation_mm", current.optDouble("precipitation"))
            .put("wind_speed_kmh", current.optDouble("wind_speed_10m"))
            .put("weather_code", weatherCode)
            .put("weather_description", describeWeather(weatherCode))
    }

    companion object {
        fun describeWeather(code: Int): String {
            return when (code) {
                0 -> "Trời quang"
                1, 2 -> "Ít mây"
                3 -> "Nhiều mây"
                45, 48 -> "Có sương mù"
                51, 53, 55 -> "Mưa phùn"
                56, 57 -> "Mưa phùn đóng băng"
                61, 63, 65 -> "Có mưa"
                66, 67 -> "Mưa đóng băng"
                71, 73, 75 -> "Có tuyết"
                77 -> "Có tuyết hạt"
                80, 81, 82 -> "Mưa rào"
                85, 86 -> "Mưa tuyết"
                95 -> "Có giông"
                96, 99 -> "Giông kèm mưa đá"
                else -> "Chưa xác định"
            }
        }

        internal fun defaultRequestJson(url: URL): JSONObject {
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "application/json")

                val status = connection.responseCode
                val stream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

                if (status !in 200..299) {
                    throw IllegalStateException("Weather API HTTP $status: $body")
                }

                return JSONObject(body)
            } finally {
                connection.disconnect()
            }
        }
    }
}
