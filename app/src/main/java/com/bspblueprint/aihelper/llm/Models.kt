package com.bspblueprint.aihelper.llm

/** A language model of the app. [slot] is its place in memory. */
data class ModelChoice(val id: String, val name: String, val short: String, val file: String, val url: String, val bytes: Long, val slot: Int, val job: String)

object Models {
    /** LFM Open License 1.0: free, also for companies with less than 10 million dollars of revenue a year. */
    val LFM = ModelChoice(
        "lfm2.5-350m", "LFM2.5 350M", "LFM2.5", "LFM2.5-350M-Q4_K_M.gguf",
        "https://huggingface.co/LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_K_M.gguf", 229_312_224L, 0, "Sorts requests, and answers short grammar fixes and rewordings.",
    )
    /** Apache-2.0. */
    val QWEN = ModelChoice(
        "qwen3.5-2b", "Qwen3.5 2B", "Qwen3.5", "Qwen3.5-2B-Q4_K_M.gguf",
        "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf", 1_280_835_840L, 1, "Answers everything else: professional writing, Linux, code and explanations.",
    )
    val all = listOf(LFM, QWEN)

    /** Models that older versions of the app could download, by id and file. They are no longer used, only offered for deletion. */
    val OLD = mapOf(
        "qwen2.5-1.5b" to "qwen2.5-1.5b-instruct-q4_k_m.gguf", "qwen2.5-0.5b" to "qwen2.5-0.5b-instruct-q4_k_m.gguf", "qwen2.5-coder-1.5b" to "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
        "llama3.2-1b" to "Llama-3.2-1B-Instruct-Q4_K_M.gguf", "llama3.2-3b" to "Llama-3.2-3B-Instruct-Q4_K_M.gguf", "phi-4-mini" to "microsoft_Phi-4-mini-instruct-Q4_K_M.gguf",
    )
}
