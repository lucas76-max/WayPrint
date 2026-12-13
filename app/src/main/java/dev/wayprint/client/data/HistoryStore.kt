package dev.wayprint.client.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class HistoryEntry(
    val id: String,
    val title: String,
    val kind: String,
    val width: Int,
    val density: Int,
    val copies: Int,
    val time: Long,
    val file: String,
)

/** Last prints, saved as small PNG files so they can be reprinted in one tap. */
class HistoryStore(context: Context) {

    private val dir = File(context.filesDir, "history").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("wayprint_history", Context.MODE_PRIVATE)

    fun add(
        bitmap: Bitmap,
        title: String,
        kind: String,
        width: Int,
        density: Int,
        copies: Int,
    ): HistoryEntry? {
        return runCatching {
            val id = UUID.randomUUID().toString()
            val file = File(dir, "$id.png")
            val stored = if (bitmap.width > 1664) {
                Bitmap.createScaledBitmap(bitmap, 1664, bitmap.height * 1664 / bitmap.width, true)
            } else {
                bitmap
            }
            file.outputStream().use { stored.compress(Bitmap.CompressFormat.PNG, 100, it) }

            val entry = HistoryEntry(
                id = id,
                title = title.take(80),
                kind = kind,
                width = width,
                density = density,
                copies = copies,
                time = System.currentTimeMillis(),
                file = file.name,
            )
            val list = list().toMutableList()
            list.add(0, entry)
            while (list.size > MAX_ENTRIES) {
                val old = list.removeAt(list.lastIndex)
                File(dir, old.file).delete()
            }
            save(list)
            entry
        }.getOrNull()
    }

    fun list(): List<HistoryEntry> {
        return runCatching {
            val array = JSONArray(prefs.getString(KEY, "[]"))
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    add(
                        HistoryEntry(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            kind = o.getString("kind"),
                            width = o.getInt("width"),
                            density = o.getInt("density"),
                            copies = o.getInt("copies"),
                            time = o.getLong("time"),
                            file = o.getString("file"),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun load(entry: HistoryEntry): Bitmap? {
        val file = File(dir, entry.file)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
        prefs.edit().remove(KEY).apply()
    }

    private fun save(list: List<HistoryEntry>) {
        val array = JSONArray()
        list.forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("title", entry.title)
                    .put("kind", entry.kind)
                    .put("width", entry.width)
                    .put("density", entry.density)
                    .put("copies", entry.copies)
                    .put("time", entry.time)
                    .put("file", entry.file)
            )
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "entries"
        const val MAX_ENTRIES = 12
    }
}
