package com.bspblueprint.aihelper

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bspblueprint.aihelper.web.StockCard
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One message. [sent] is the text the model was given, which can hold notes as well as the question. */
class Msg(val role: String, text: String, var sent: String? = null, sources: List<String> = emptyList(), stats: String = "", model: String = "", web: String = "", /** The commands that were given to the model from the list, see [com.bspblueprint.aihelper.commands.CommandList]. */ commands: List<String> = emptyList(), /** The name of the photo's file that goes with a question, see [Photos]. */ val photo: String? = null, /** The numbers and charts of companies, shown under the answer. */ val cards: List<StockCard> = emptyList()) {
    var text by mutableStateOf(text)
    /** Which model wrote this answer: the model can be switched in the middle of a chat. */
    var model by mutableStateOf(model)
    var sources by mutableStateOf(sources)
    var stats by mutableStateOf(stats)
    /** Where the answer was looked up online, and the words that were sent for that. */
    var web by mutableStateOf(web)
    var commands by mutableStateOf(commands)
    /** How long it took until the first word was said aloud. Only shown, not kept. */
    var voice by mutableStateOf("")

    fun toJson() = JSONObject().put("role", role).put("text", text).put("sent", sent).put("sources", JSONArray(sources)).put("stats", stats).put("model", model).put("web", web).put("photo", photo).apply { if (commands.isNotEmpty()) put("commands", JSONArray(commands)); if (cards.isNotEmpty()) put("cards", JSONArray().apply { cards.forEach { put(it.toJson()) } }) }

    companion object {
        fun fromJson(o: JSONObject) = Msg(
            o.getString("role"), o.optString("text"), o.optString("sent").takeIf { o.has("sent") && !o.isNull("sent") },
            o.strings("sources"), o.optString("stats"), o.optString("model"), o.optString("web"), o.strings("commands"), o.optString("photo").takeIf { o.has("photo") && !o.isNull("photo") },
            o.optJSONArray("cards")?.let { a -> (0 until a.length()).mapNotNull { runCatching { StockCard.fromJson(a.getJSONObject(it)) }.getOrNull() } }.orEmpty(),
        )
        private fun JSONObject.strings(name: String) = optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
    }
}

data class ChatInfo(val id: String, val title: String, val updated: Long)

/** Past chats, one small file each in the app's private folder. */
class Chats(dir: File) {
    private val dir = File(dir, "chats").apply { mkdirs() }

    fun list(): List<ChatInfo> = dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { f ->
        runCatching { val o = JSONObject(f.readText()); ChatInfo(o.getString("id"), o.optString("title", "Chat"), o.optLong("updated")) }.getOrNull()
    }.sortedByDescending { it.updated }

    fun load(id: String): List<Msg> = runCatching {
        val a = JSONObject(File(dir, "$id.json").readText()).getJSONArray("messages")
        (0 until a.length()).map { Msg.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun save(id: String, messages: List<Msg>) {
        if (messages.isEmpty()) return
        val title = messages.firstOrNull { it.role == "user" }?.text?.lineSequence()?.firstOrNull()?.take(60) ?: "Chat"
        val o = JSONObject().put("id", id).put("title", title).put("updated", System.currentTimeMillis())
            .put("messages", JSONArray().apply { messages.forEach { put(it.toJson()) } })
        val tmp = File(dir, "$id.tmp"); tmp.writeText(o.toString()); tmp.renameTo(File(dir, "$id.json"))
    }

    fun delete(id: String) { File(dir, "$id.json").delete() }

    fun newId(): String = UUID.randomUUID().toString()
}
