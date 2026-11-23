package dev.karim.termuxchat.core

import org.json.JSONArray
import org.json.JSONObject

/** JSON (de)serialisation for user buttons. Kept separate from Android storage so it is testable. */
object ButtonJson {
    fun toJson(buttons: List<UserButton>): String {
        val arr = JSONArray()
        buttons.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("name", it.name)
                    .put("command", it.command)
                    .put("terminal", it.terminal)
            )
        }
        return arr.toString()
    }

    fun fromJson(json: String?): List<UserButton> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                UserButton(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    command = o.getString("command"),
                    terminal = o.optBoolean("terminal", false),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
