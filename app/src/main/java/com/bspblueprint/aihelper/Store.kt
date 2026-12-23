package com.bspblueprint.aihelper

import android.content.Context
import com.bspblueprint.aihelper.llm.Models

/** The app's settings, kept on the phone. */
class Store(context: Context) {
    private val p = context.getSharedPreferences("aihelper", Context.MODE_PRIVATE)

    var model: String
        get() = p.getString("model", Models.QWEN_15B.id) ?: Models.QWEN_15B.id
        set(v) = p.edit().putString("model", v).apply()
    /** How many processor cores write the answer. Phones like the Realme X have 2 fast ones and 6 slow ones. */
    var threads: Int
        get() = p.getInt("threads", 4)
        set(v) = p.edit().putInt("threads", v).apply()
    var useNotes: Boolean
        get() = p.getBoolean("useNotes", true)
        set(v) = p.edit().putBoolean("useNotes", v).apply()
    /** Read answers aloud. */
    var speak: Boolean
        get() = p.getBoolean("speak", false)
        set(v) = p.edit().putBoolean("speak", v).apply()
    /** Kokoro's speaker number; 3 is "Heart". */
    var voice: Int
        get() = p.getInt("voice", 3)
        set(v) = p.edit().putInt("voice", v).apply()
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
}
