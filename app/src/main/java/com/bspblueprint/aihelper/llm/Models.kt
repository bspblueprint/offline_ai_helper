package com.bspblueprint.aihelper.llm

/** A model the app can download. All are free to use: the Qwen2.5 models are Apache-2.0. */
data class ModelChoice(val id: String, val name: String, val file: String, val url: String, val bytes: Long, val about: String)

object Models {
    val QWEN_15B = ModelChoice(
        "qwen2.5-1.5b", "Qwen2.5 1.5B Instruct", "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        1_120_000_000L, "Better answers. About 1.1 GB, needs about 2 GB of memory while it runs.",
    )
    val QWEN_05B = ModelChoice(
        "qwen2.5-0.5b", "Qwen2.5 0.5B Instruct", "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        491_000_000L, "About 3 times faster, but makes more mistakes. About 490 MB.",
    )
    val CODER_15B = ModelChoice(
        "qwen2.5-coder-1.5b", "Qwen2.5 Coder 1.5B Instruct", "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
        1_120_000_000L, "Trained more on code: good for C, shell and device tree. Same size and speed as the 1.5B.",
    )
    val all = listOf(QWEN_15B, CODER_15B, QWEN_05B)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: QWEN_15B
}
