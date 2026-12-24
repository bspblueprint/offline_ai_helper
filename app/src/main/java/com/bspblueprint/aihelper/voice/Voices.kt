package com.bspblueprint.aihelper.voice

/** What makes the sound: Piper and Kokoro run inside the app, [Phone] is Android's own text-to-speech. */
enum class Engine { Piper, Kokoro, Phone }

/** A voice that can read answers aloud. [pack] is what has to be downloaded for it, [speaker] its number when a pack holds many voices. */
class VoiceChoice(val id: String, val name: String, val about: String, val engine: Engine, val pack: VoicePack? = null, val speaker: Int = 0) {
    /** The file with the voice itself. */
    val model: String get() = pack!!.files.keys.first { it.endsWith(".onnx") }
}

/**
 * The voices to pick from. The Piper ones are made from public domain recordings (LibriVox, the LJ Speech set, and Bryce Beattie's own
 * voice), so a public app can use them; each pack's MODEL_CARD says so. Other Piper voices, like Lessac, Ryan or HFC, don't allow every use.
 */
object Voices {
    private const val FROM = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"

    private fun piper(id: String, name: String, about: String, file: String, bytes: Long, readTo: Long, model: Long, card: Long) = VoiceChoice(
        id, name, about, Engine.Piper,
        VoicePack("piper-$id", "Voice ($name)", "$FROM/vits-piper-$file.tar.bz2", bytes, readTo, mapOf("$file.onnx" to model, "tokens.txt" to 940L, "MODEL_CARD" to card)),
    )

    val CORI = piper("cori", "Cori", "UK, woman", "en_GB-cori-medium", 67_257_412, 67_257_412, 63_531_507, 474)
    val PHONE = VoiceChoice("phone", "Phone's own voice", "Android's voice, no download. Also the backup.", Engine.Phone)

    private fun kokoro(id: String, name: String, about: String, speaker: Int) = VoiceChoice(id, name, about, Engine.Kokoro, VoiceFiles.kokoro, speaker)

    val piper = listOf(
        CORI,
        piper("kristin", "Kristin", "US, woman", "en_US-kristin-medium", 67_259_230, 67_259_230, 63_531_507, 479),
        piper("linda", "Linda", "US, woman", "en_US-ljspeech-medium", 67_169_893, 67_169_893, 63_531_507, 517),
        piper("norman", "Norman", "US, man", "en_US-norman-medium", 67_203_672, 60_096_512, 63_531_507, 528),
        piper("john", "John", "US, man", "en_US-john-medium", 67_249_181, 60_235_776, 63_152_970, 498),
        piper("bryce", "Bryce", "US, man", "en_US-bryce-medium", 67_278_133, 67_278_133, 63_152_970, 405),
    )
    val kokoro = listOf(
        kokoro("heart", "Heart", "US, woman", 3), kokoro("emma", "Emma", "UK, woman", 21), kokoro("michael", "Michael", "US, man", 16),
        kokoro("george", "George", "UK, man", 26), kokoro("nicole", "Nicole", "US, woman, soft", 6),
    )
    val all = piper + PHONE + kokoro

    /** To change the voice that new installs start with, change this line. */
    val DEFAULT = CORI

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: DEFAULT
}
