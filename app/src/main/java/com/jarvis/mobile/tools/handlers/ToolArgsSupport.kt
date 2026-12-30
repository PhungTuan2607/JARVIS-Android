package com.jarvis.mobile.tools.handlers

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Shared argument hashing, canonicalization, and automation argument helpers extracted from ToolExecutor.
 */
object ToolArgsSupport {

    val AUTOMATION_TIME_REGEX = Regex("^([0-1]?[0-9]|2[0-3]):[0-5][0-9]$")

    fun computeArgsHash(toolName: String, args: JSONObject): String {
        val canonical = canonicalizeJson(args, excludeKeys = setOf("confirmed"))
        val payload = "$toolName:$canonical"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun canonicalizeJson(obj: JSONObject, excludeKeys: Set<String> = emptySet()): String {
        val sortedKeys = obj.keys().asSequence().filterNot { it in excludeKeys }.sorted().toList()
        return sortedKeys.joinToString(prefix = "{", postfix = "}", separator = ",") { k ->
            val v = obj.opt(k)
            val serialized = when (v) {
                is JSONObject -> canonicalizeJson(v)
                is JSONArray -> (0 until v.length()).joinToString(prefix = "[", postfix = "]", separator = ",") { idx ->
                    val item = v.opt(idx)
                    if (item is JSONObject) canonicalizeJson(item) else JSONObject.quote(item?.toString() ?: "null")
                }
                else -> JSONObject.quote(v?.toString() ?: "null")
            }
            "${JSONObject.quote(k)}:$serialized"
        }
    }

    fun normalizeAutomationToolArgs(
        toolName: String,
        rawToolArgs: String,
        fallbackName: String,
        fallbackTime: String
    ): String {
        val json = try {
            if (rawToolArgs.isNotBlank()) JSONObject(rawToolArgs) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        if (toolName == "set_reminder") {
            if (json.optString("title").isBlank() && json.optString("label").isBlank()) {
                json.put("title", fallbackName)
            }
            val mappedTime = json.optString("timeIso")
                .ifBlank { json.optString("time") }
                .ifBlank { json.optString("reminderTime") }
                .ifBlank { json.optString("triggerTime") }
                .ifBlank { json.optString("timeStr") }
                .ifBlank { json.optString("timeString") }
                .ifBlank { fallbackTime }
                .trim()
            if (json.optString("timeIso").isBlank() && json.optString("time").isBlank()) {
                json.put("time", mappedTime)
            }
            if (!json.has("reminderTime")) {
                json.put("reminderTime", mappedTime)
            }
        }
        return json.toString()
    }
}
