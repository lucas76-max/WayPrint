package dev.wayprint.client.data

import android.content.Context
import org.json.JSONObject

data class PrintPreset(val density: Int, val copies: Int)

data class AiConfig(
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
) {
    val isReady: Boolean
        get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()
}

/** Paper presets, AI settings and update banner state. */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("wayprint_settings", Context.MODE_PRIVATE)

    fun presetFor(width: Int): PrintPreset? {
        val json = prefs.getString(keyPreset(width), null) ?: return null
        return runCatching {
            val o = JSONObject(json)
            PrintPreset(o.getInt("density"), o.getInt("copies"))
        }.getOrNull()
    }

    fun savePreset(width: Int, density: Int, copies: Int) {
        prefs.edit()
            .putString(keyPreset(width), JSONObject().put("density", density).put("copies", copies).toString())
            .apply()
    }

    var aiConfig: AiConfig
        get() = AiConfig(
            baseUrl = prefs.getString("ai_base", "https://api.openai.com/v1") ?: "https://api.openai.com/v1",
            apiKey = prefs.getString("ai_key", "") ?: "",
            model = prefs.getString("ai_model", "gpt-4o-mini") ?: "gpt-4o-mini",
        )
        set(value) {
            prefs.edit()
                .putString("ai_base", value.baseUrl.trim())
                .putString("ai_key", value.apiKey.trim())
                .putString("ai_model", value.model.trim())
                .apply()
        }

    var dismissedUpdate: String?
        get() = prefs.getString("update_dismissed", null)
        set(value) {
            prefs.edit().putString("update_dismissed", value).apply()
        }

    private fun keyPreset(width: Int) = "preset_$width"
}
