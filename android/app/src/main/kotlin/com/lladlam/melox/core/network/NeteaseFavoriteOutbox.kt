package com.lladlam.melox.core.network

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Persists the latest intent per song and authenticated session. */
internal object NeteaseFavoriteOutbox {
    data class Intent(val session: String, val songId: Long, val liked: Boolean, val revision: String = UUID.randomUUID().toString())
    private lateinit var prefs: android.content.SharedPreferences

    fun install(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("melox_netease_favorite_outbox", Context.MODE_PRIVATE)
    }

    @Synchronized fun enqueue(intent: Intent): Boolean = write(
        (read().filterNot { it.session == intent.session && it.songId == intent.songId } + intent).takeLast(500),
    )

    @Synchronized fun peek(session: String): Intent? = read().firstOrNull { it.session == session }

    @Synchronized fun current(intent: Intent): Boolean = intent in read()

    @Synchronized fun clear(intent: Intent) {
        write(read().filterNot { it == intent })
    }

    private fun read(): List<Intent> = runCatching {
        val array = JSONArray(prefs.getString("scoped_queue", "[]") ?: "[]")
        List(array.length()) { index ->
            val row = array.getJSONObject(index)
            Intent(row.getString("session"), row.getLong("songId"), row.getBoolean("liked"), row.getString("revision"))
        }
    }.getOrDefault(emptyList())

    private fun write(queue: List<Intent>): Boolean {
        val array = JSONArray()
        queue.forEach { intent ->
            array.put(JSONObject().put("session", intent.session).put("songId", intent.songId)
                .put("liked", intent.liked).put("revision", intent.revision))
        }
        return prefs.edit().putString("scoped_queue", array.toString()).commit()
    }
}
