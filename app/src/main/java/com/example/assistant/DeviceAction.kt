package com.example.assistant

import org.json.JSONObject

enum class DeviceActionType(val wireName: String, val badgeTitle: String) {
    NONE("NONE", ""),
    OPEN_APP("OPEN_APP", "OPEN APP"),
    TOGGLE_FLASHLIGHT("TOGGLE_FLASHLIGHT", "FLASHLIGHT"),
    SET_VOLUME("SET_VOLUME", "VOLUME"),
    BATTERY_STATUS("BATTERY_STATUS", "BATTERY"),
    DEVICE_TIME_DATE("DEVICE_TIME_DATE", "TIME & DATE"),
    SET_ALARM("SET_ALARM", "ALARM"),
    SET_TIMER("SET_TIMER", "TIMER"),
    DIAL_NUMBER("DIAL_NUMBER", "DIALER"),
    SEND_SMS("SEND_SMS", "SMS"),
    WHATSAPP_MESSAGE("WHATSAPP_MESSAGE", "WHATSAPP"),
    OPEN_CAMERA("OPEN_CAMERA", "CAMERA"),
    WEB_SEARCH("WEB_SEARCH", "WEB SEARCH"),
    OPEN_URL("OPEN_URL", "BROWSER"),
    NAVIGATE_MAPS("NAVIGATE_MAPS", "MAPS"),
    MEDIA_SEARCH("MEDIA_SEARCH", "MEDIA"),
    OPEN_SETTINGS("OPEN_SETTINGS", "SETTINGS"),
    SEND_EMAIL("SEND_EMAIL", "EMAIL"),
    SHARE_TEXT("SHARE_TEXT", "SHARE");

    companion object {
        val allWireNames: List<String> = entries.map { it.wireName }

        fun fromWireName(raw: String?): DeviceActionType =
            entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

data class DeviceAction(
    val type: DeviceActionType,
    val target: String? = null,
    val message: String? = null,
    val hour: Int? = null,
    val minute: Int? = null,
    val durationSeconds: Int? = null,
    val enabled: Boolean? = null,
    val level: Int? = null
)

data class DeviceActionResult(
    val executed: Boolean,
    val succeeded: Boolean,
    val summary: String,
    val liveDetail: String? = null
)

data class UltronAiReply(
    val spokenText: String,
    val action: DeviceAction? = null
)

object AssistantResponseParser {
    fun parseStructuredJson(rawJson: String): UltronAiReply {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return UltronAiReply(spokenText = "")

        val json = JSONObject(trimmed)
        val reply = json.optString("reply", "").trim()
        val actionType = DeviceActionType.fromWireName(json.optString("actionType", "NONE"))

        val action = if (actionType == DeviceActionType.NONE) {
            null
        } else {
            DeviceAction(
                type = actionType,
                target = json.optNullableString("target"),
                message = json.optNullableString("message"),
                hour = json.optNullableInt("hour"),
                minute = json.optNullableInt("minute"),
                durationSeconds = json.optNullableInt("durationSeconds"),
                enabled = json.optNullableBoolean("enabled"),
                level = json.optNullableInt("level")
            )
        }
        return UltronAiReply(spokenText = reply, action = action)
    }

    fun normalizeSafeWebUrl(raw: String?): String? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase()
        // Strictly block dangerous URI schemes
        if (lower.startsWith("javascript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("data:") ||
            lower.startsWith("intent:")
        ) {
            return null
        }
        val withScheme = when {
            lower.startsWith("https://") || lower.startsWith("http://") -> cleaned
            cleaned.contains(".") && !cleaned.contains(" ") -> "https://$cleaned"
            else -> return null
        }
        return withScheme
    }

    fun sanitizePhoneNumber(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return ""
        val sb = StringBuilder()
        cleaned.forEachIndexed { idx, ch ->
            if (ch.isDigit() || (ch == '+' && idx == 0)) {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "").trim()
        return v.ifEmpty { null }
    }

    private fun JSONObject.optNullableInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        return when (raw) {
            is Boolean -> raw
            is String -> when (raw.trim().lowercase()) {
                "true", "on", "yes", "1" -> true
                "false", "off", "no", "0" -> false
                else -> null
            }
            else -> null
        }
    }
}
