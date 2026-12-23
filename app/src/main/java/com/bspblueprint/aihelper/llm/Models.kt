package com.bspblueprint.aihelper.llm

/** A model the app can download. All are free to use: Qwen2.5 is Apache-2.0, Llama 3.2 is under Meta's Llama 3.2 Community License. */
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
    val LLAMA_1B = ModelChoice(
        "llama3.2-1b", "Llama 3.2 1B Instruct", "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        808_000_000L, "Meta's small model. Quick, good at plain English. About 810 MB.",
    )
    val LLAMA_3B = ModelChoice(
        "llama3.2-3b", "Llama 3.2 3B Instruct", "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
        "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
        2_020_000_000L, "The strongest here, but about half as fast. About 2 GB, needs about 3 GB of memory.",
    )
    val all = listOf(QWEN_15B, CODER_15B, LLAMA_1B, QWEN_05B, LLAMA_3B)
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: QWEN_15B
}
