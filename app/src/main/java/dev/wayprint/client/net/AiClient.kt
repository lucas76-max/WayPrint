package dev.wayprint.client.net

import dev.wayprint.client.data.AiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Small client for any OpenAI-compatible chat completion endpoint. */
class AiClient {

    suspend fun improve(text: String, config: AiConfig): String = withContext(Dispatchers.IO) {
        val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
        val payload = JSONObject()
            .put("model", config.model)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
                    .put(JSONObject().put("role", "user").put("content", text))
            )
            .put("temperature", 0.4)

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray()) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val message = connection.errorStream?.bufferedReader()?.use { it.readText() }
                throw IOException("AI error $code: ${message?.take(160) ?: "no details"}")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val content = JSONObject(body)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .optString("content")
            content.ifBlank { throw IOException("AI returned an empty answer") }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val SYSTEM_PROMPT =
            "You format text for a small thermal printer. Keep the text short, " +
                "keep the meaning, fix spelling and punctuation. Reply with the text only."
    }
}
