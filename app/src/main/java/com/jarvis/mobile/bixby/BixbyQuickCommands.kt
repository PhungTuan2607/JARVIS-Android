package com.jarvis.mobile.bixby

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class QuickCommandStep(
    val tool: String,
    val argsJson: String
)

data class QuickCommandRoutine(
    val name: String,
    val triggerPhrase: String,
    val conditionEvent: String = "", // e.g. "", "BLUETOOTH_CONNECTED", "BATTERY_LOW", "POWER_CONNECTED"
    val steps: List<QuickCommandStep>,
    val enabled: Boolean = true
)

/**
 * Bixby-style Quick Commands & Conditional Routines store.
 * Persists user routines in SharedPreferences JSON and seeds sensible built-in presets.
 */
object BixbyQuickCommands {
    private const val TAG = "BixbyQuickCommands"
    private const val PREFS_NAME = "jarvis_quick_commands"
    private const val KEY_ROUTINES = "routines_v1"

    private fun defaultRoutines(): List<QuickCommandRoutine> = listOf(
        QuickCommandRoutine(
            name = "Về nhà",
            triggerPhrase = "về nhà",
            steps = listOf(
                QuickCommandStep("set_channel_volume", """{"channel":"media","percent":55}"""),
                QuickCommandStep("set_channel_volume", """{"channel":"ring","percent":70}"""),
                QuickCommandStep("get_weather", """{}"""),
                QuickCommandStep("read_notifications", """{"limit":3}""")
            )
        ),
        QuickCommandRoutine(
            name = "Đi ngủ",
            triggerPhrase = "đi ngủ",
            steps = listOf(
                QuickCommandStep("set_channel_volume", """{"channel":"media","percent":10}"""),
                QuickCommandStep("set_channel_volume", """{"channel":"ring","percent":20}"""),
                QuickCommandStep("set_channel_volume", """{"channel":"alarm","percent":85}"""),
                QuickCommandStep("bixby_system_action", """{"action":"lock_screen"}""")
            )
        ),
        QuickCommandRoutine(
            name = "Đi làm",
            triggerPhrase = "đi làm",
            steps = listOf(
                QuickCommandStep("set_channel_volume", """{"channel":"ring","percent":30}"""),
                QuickCommandStep("set_channel_volume", """{"channel":"media","percent":40}"""),
                QuickCommandStep("get_events", """{}""")
            )
        )
    )

    fun listAll(context: Context): List<QuickCommandRoutine> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ROUTINES, null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultRoutines()
            saveAll(context, defaults)
            return defaults
        }
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
                val steps = (0 until stepsArr.length()).mapNotNull { s ->
                    val so = stepsArr.optJSONObject(s) ?: return@mapNotNull null
                    QuickCommandStep(
                        tool = so.optString("tool"),
                        argsJson = so.optString("args", "{}")
                    )
                }
                QuickCommandRoutine(
                    name = obj.optString("name"),
                    triggerPhrase = obj.optString("triggerPhrase"),
                    conditionEvent = obj.optString("conditionEvent", ""),
                    steps = steps,
                    enabled = obj.optBoolean("enabled", true)
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse routines: ${e.message}")
            defaultRoutines()
        }
    }

    fun findByNameOrPhrase(context: Context, query: String): QuickCommandRoutine? {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return null
        return listAll(context).firstOrNull {
            it.enabled && (
                it.name.trim().lowercase(Locale.ROOT) == q ||
                    it.triggerPhrase.trim().lowercase(Locale.ROOT) == q ||
                    it.name.trim().lowercase(Locale.ROOT).contains(q) ||
                    it.triggerPhrase.trim().lowercase(Locale.ROOT).contains(q)
                )
        }
    }

    fun upsert(context: Context, routine: QuickCommandRoutine) {
        val current = listAll(context).toMutableList()
        val key = routine.name.trim().lowercase(Locale.ROOT)
        current.removeAll { it.name.trim().lowercase(Locale.ROOT) == key }
        current.add(routine)
        saveAll(context, current)
    }

    fun delete(context: Context, nameOrPhrase: String): Boolean {
        val q = nameOrPhrase.trim().lowercase(Locale.ROOT)
        val current = listAll(context).toMutableList()
        val removed = current.removeAll {
            it.name.trim().lowercase(Locale.ROOT) == q ||
                it.triggerPhrase.trim().lowercase(Locale.ROOT) == q
        }
        if (removed) saveAll(context, current)
        return removed
    }

    private fun saveAll(context: Context, routines: List<QuickCommandRoutine>) {
        val arr = JSONArray()
        routines.forEach { r ->
            val stepsArr = JSONArray()
            r.steps.forEach { s ->
                stepsArr.put(
                    JSONObject()
                        .put("tool", s.tool)
                        .put("args", s.argsJson)
                )
            }
            arr.put(
                JSONObject()
                    .put("name", r.name)
                    .put("triggerPhrase", r.triggerPhrase)
                    .put("conditionEvent", r.conditionEvent)
                    .put("enabled", r.enabled)
                    .put("steps", stepsArr)
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROUTINES, arr.toString())
            .apply()
    }
}
