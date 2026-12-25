package com.bspblueprint.aihelper

import android.content.Context
import com.bspblueprint.aihelper.voice.Voices

/** The app's settings, kept on the phone. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("aihelper", Context.MODE_PRIVATE)

    /** How many processor cores write the answer. 0 picks the phone's fast ones. */
    var threads: Int
        get() = p.getInt("threads", 0)
        set(v) = p.edit().putInt("threads", v).apply()
    /** The model for all that isn't a short correction, by its id. */
    var bigModel: String?
        get() = p.getString("bigModel", null)
        set(v) = p.edit().putString("bigModel", v).apply()
    /** How often in a row a picked model was being loaded when the app ended. Written at once: Android may end the app the next moment. */
    var loadsCutShort: Int
        get() = p.getInt("loadsCutShort", 0)
        set(v) { p.edit().putInt("loadsCutShort", v).commit() }
    /** What trying the graphics chip gave with the model [id] in this version of the app, see [com.bspblueprint.aihelper.llm.GpuResult]. */
    fun gpu(id: String): String? = p.getString("gpu.$id", null)?.takeIf { it.substringBefore('\n') == "${BuildConfig.VERSION_CODE}" }?.substringAfter('\n')
    fun setGpu(id: String, v: String) = p.edit().putString("gpu.$id", "${BuildConfig.VERSION_CODE}\n$v").apply()
    fun clearGpu(id: String) = p.edit().remove("gpu.$id").apply()
    /** True while the graphics chip works for Thunai. Still true at the next start means that the app ended in the middle of it. */
    var gpuAtWork: Boolean
        get() = p.getBoolean("gpuAtWork", false)
        set(v) { p.edit().putBoolean("gpuAtWork", v).commit() }
    /** What trying the ways to answer gave on this phone, see [com.bspblueprint.aihelper.llm.Tried]. Only on Pixel 9 phones. [TRIED] counts up when another version must look again. */
    var tried: String?
        get() = p.getString("tried.$TRIED", null)
        set(v) = p.edit().putString("tried.$TRIED", v).apply()
    /** True once all that is worth trying with the models on this phone has been tried: 1 without Gemma, 2 with it. */
    var triedAll: Int
        get() = p.getInt("triedAll.$TRIED", 0)
        set(v) = p.edit().putInt("triedAll.$TRIED", v).apply()
    /** True once the model for a Pixel 9 has been offered in the chat, and turned down. */
    var gemmaOffered: Boolean
        get() = p.getBoolean("gemmaOffered", false)
        set(v) = p.edit().putBoolean("gemmaOffered", v).apply()
    /** The way that is at work, and how often in a row the app ended while it was. Written at once, see [gpuAtWork]. */
    var wayAtWork: String?
        get() = p.getString("wayAtWork", null)
        set(v) { p.edit().putString("wayAtWork", v).commit() }
    var wayCutShort: Int
        get() = p.getInt("wayCutShort", 0)
        set(v) { p.edit().putInt("wayCutShort", v).commit() }
    /** The test APK only: how far its comparison is. 0 not begun, 1 begun, 2 done or left. */
    var comparison: Int
        get() = p.getInt("comparison", 0)
        set(v) = p.edit().putInt("comparison", v).apply()
    /** Keep the models in memory while another app is in front. */
    var keepReady: Boolean
        get() = p.getBoolean("keepReady", true)
        set(v) = p.edit().putBoolean("keepReady", v).apply()
    /** What was measured on this phone with the model [id], see [com.bspblueprint.aihelper.llm.Measured]. */
    fun measured(id: String): String? = p.getString("measured.$id", null)
    fun setMeasured(id: String, v: String?) = p.edit().putString("measured.$id", v).apply()
    var useNotes: Boolean
        get() = p.getBoolean("useNotes", true)
        set(v) = p.edit().putBoolean("useNotes", v).apply()
    /** The town of the last weather question, for "what is the temperature". */
    var town: String?
        get() = p.getString("town", null)
        set(v) = p.edit().putString("town", v).apply()
    /** Look small things up online when the phone has internet. */
    var useWeb: Boolean
        get() = p.getBoolean("useWeb", true)
        set(v) = p.edit().putBoolean("useWeb", v).apply()
    /** Read answers aloud. */
    var speak: Boolean
        get() = p.getBoolean("speak", false)
        set(v) = p.edit().putBoolean("speak", v).apply()
    /** The voice that reads answers aloud, by its id in Voices. */
    var voiceId: String
        get() = p.getString("voiceId", Voices.DEFAULT.id) ?: Voices.DEFAULT.id
        set(v) = p.edit().putString("voiceId", v).apply()
    /** True once the main voice was fetched for someone who had voice on before there was a Piper voice. */
    var mainVoiceFetched: Boolean
        get() = p.getBoolean("mainVoiceFetched", false)
        set(v) = p.edit().putBoolean("mainVoiceFetched", v).apply()
    /** "system", "light" or "dark". */
    var theme: String
        get() = p.getString("theme", "system") ?: "system"
        set(v) = p.edit().putString("theme", v).apply()
    var currentChat: String?
        get() = p.getString("chat", null)
        set(v) = p.edit().putString("chat", v).apply()
    var updateCheck: Boolean
        get() = p.getBoolean("updateCheck", true)
        set(v) = p.edit().putBoolean("updateCheck", v).apply()
    var updateCheckedAt: Long
        get() = p.getLong("updateCheckedAt", 0)
        set(v) = p.edit().putLong("updateCheckedAt", v).apply()

    /** The system download that is fetching [key], if one is running. */
    fun downloadId(key: String): Long = p.getLong("dl.$key", -1)
    fun setDownloadId(key: String, id: Long) = p.edit().putLong("dl.$key", id).apply()

    private companion object { const val TRIED = 1 }
}
