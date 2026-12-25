package com.bspblueprint.aihelper.llm

/** A language model of the app. [slot] is its place in memory: those that answer the harder questions share one, so only the picked one is loaded. */
data class ModelChoice(val id: String, val name: String, val short: String, val file: String, val url: String, val bytes: Long, val slot: Int, val job: String)

object Models {
    /** LFM Open License 1.0: free, also for companies with less than 10 million dollars of revenue a year. */
    val LFM = ModelChoice(
        "lfm2.5-350m", "LFM2.5 350M", "LFM2.5", "LFM2.5-350M-Q4_K_M.gguf",
        "https://huggingface.co/LiquidAI/LFM2.5-350M-GGUF/resolve/main/LFM2.5-350M-Q4_K_M.gguf", 229_312_224L, 0, "Sorts requests, and answers short grammar fixes and rewordings.",
    )
    /**
     * Apache-2.0, as a file by bartowski. Q4_0 is the form that ARM processors work with best: on an ARM server it read about 24% and wrote 10% faster than
     * Q4_K_M with the instructions of a newer phone, at least 58% and 16% faster without them. Its answers were as good: 117 of 150 right, against 110.
     */
    val QWEN = ModelChoice(
        "qwen3.5-2b", "Qwen3.5 2B", "Qwen3.5", "Qwen_Qwen3.5-2B-Q4_0.gguf",
        "https://huggingface.co/bartowski/Qwen_Qwen3.5-2B-GGUF/resolve/main/Qwen_Qwen3.5-2B-Q4_0.gguf", 1_296_764_000L, 1, "Answers everything else: professional writing, Linux, code and explanations.",
    )
    /** The file of Qwen3.5 that versions before this one downloaded (Q4_K_M). It goes on answering until the faster one is there. */
    const val QWEN_BEFORE = "Qwen3.5-2B-Q4_K_M.gguf"
    /**
     * Apache-2.0. Google's Gemma 4 E2B from its 4-bit training, as a file by Unsloth. Text only: the parts for pictures and sound are other
     * files. Google's phone build comes in a form that llama.cpp can't read, and the 2-bit file that is offered in its place (2.19 GB) was
     * tried and left out: it didn't know what insmod is, and mixed other languages into its answers. This one answered like Google's own
     * 4-bit file, which is 3.35 GB.
     */
    val GEMMA = ModelChoice(
        "gemma-4-e2b", "Gemma 4 E2B", "Gemma 4", "gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf",
        "https://huggingface.co/unsloth/gemma-4-E2B-it-qat-GGUF/resolve/main/gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf", 2_620_370_976L, 1, "By Google. Can answer everything else in place of Qwen3.5. Needs more memory.",
    )
    /**
     * Apache-2.0. Gemma 4 E2B by Google in the form for Google's own engine, LiteRT-LM, with the part that guesses ahead and the part that looks at photos.
     * Only for Pixel 9 phones, where it takes the place of [GEMMA]. There are builds for the AI chip of the Tensor G5 and G6, but none for the G4.
     */
    val GEMMA_LITE = ModelChoice(
        "gemma-4-e2b-lite", "Gemma 4 E2B", "Gemma 4", "gemma-4-E2B-it.litertlm",
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm", 2_588_147_712L, 1, "By Google, in the form for this Pixel. Can answer everything else in place of Qwen3.5, and reads photos.",
    )
    /** One of these answers what isn't a short correction. */
    val big get() = if (Tensor.here) listOf(QWEN, GEMMA_LITE) else listOf(QWEN, GEMMA)
    val all get() = listOf(LFM) + big

    /** Models that older versions of the app could download, by id and file. They are no longer used, only offered for deletion. */
    val OLD = mapOf(
        "qwen2.5-1.5b" to "qwen2.5-1.5b-instruct-q4_k_m.gguf", "qwen2.5-0.5b" to "qwen2.5-0.5b-instruct-q4_k_m.gguf", "qwen2.5-coder-1.5b" to "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
        "llama3.2-1b" to "Llama-3.2-1B-Instruct-Q4_K_M.gguf", "llama3.2-3b" to "Llama-3.2-3B-Instruct-Q4_K_M.gguf", "phi-4-mini" to "microsoft_Phi-4-mini-instruct-Q4_K_M.gguf",
    )
}
