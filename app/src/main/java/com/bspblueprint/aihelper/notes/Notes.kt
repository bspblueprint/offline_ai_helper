package com.bspblueprint.aihelper.notes

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.IOException

data class NoteDoc(val id: Long, val name: String, val chunks: Int, val chars: Long)
data class Hit(val doc: String, val part: Int, val text: String, val score: Double)

/**
 * Text and PDF files the user adds, split into pieces and kept in a search index on the phone.
 * Before the model answers, the pieces that best match the question are put in front of it.
 */
class Notes(private val context: Context) : SQLiteOpenHelper(context, "notes.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE docs (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, added INTEGER NOT NULL, chunks INTEGER NOT NULL, chars INTEGER NOT NULL)")
        db.execSQL("CREATE VIRTUAL TABLE chunks USING fts4(doc_id, part, body)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun docs(): List<NoteDoc> = readableDatabase.rawQuery("SELECT id, name, chunks, chars FROM docs ORDER BY added DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(NoteDoc(c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3))) }
    }

    fun delete(id: Long) {
        writableDatabase.apply {
            beginTransaction()
            try {
                execSQL("DELETE FROM chunks WHERE doc_id = ?", arrayOf(id.toString()))
                execSQL("DELETE FROM docs WHERE id = ?", arrayOf(id))
                setTransactionSuccessful()
            } finally { endTransaction() }
        }
    }

    /** Reads a file the user picked and adds it. Slow for big PDFs: run it off the main thread. */
    fun add(uri: Uri, progress: (String) -> Unit): NoteDoc {
        val name = displayName(uri)
        val text = if (name.endsWith(".pdf", true) || context.contentResolver.getType(uri) == "application/pdf") pdfText(uri, name, progress) else plainText(uri)
        if (text.isBlank()) throw IOException("No text found in $name. A scanned PDF holds only pictures of text.")
        progress("Indexing $name")
        val pieces = Chunks.split(text)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = db.insertOrThrow("docs", null, ContentValues().apply {
                put("name", name); put("added", System.currentTimeMillis()); put("chunks", pieces.size); put("chars", text.length.toLong())
            })
            pieces.forEachIndexed { i, p ->
                db.insertOrThrow("chunks", null, ContentValues().apply { put("doc_id", id.toString()); put("part", i + 1); put("body", p) })
            }
            db.setTransactionSuccessful()
            return NoteDoc(id, name, pieces.size, text.length.toLong())
        } finally { db.endTransaction() }
    }

    /** The best matching pieces for a question, best first, at most [limit]. */
    fun search(question: String, limit: Int = 3): List<Hit> {
        val terms = Chunks.terms(question)
        if (terms.isEmpty()) return emptyList()
        val db = readableDatabase
        val total = db.rawQuery("SELECT count(*) FROM chunks", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        if (total == 0) return emptyList()
        val df = terms.associateWith { t -> db.rawQuery("SELECT count(*) FROM chunks WHERE body MATCH ?", arrayOf(t)).use { if (it.moveToFirst()) it.getInt(0) else 0 } }
        val used = terms.filter { (df[it] ?: 0) > 0 }
        if (used.isEmpty()) return emptyList()
        val names = docs().associate { it.id.toString() to it.name }
        val rows = db.rawQuery("SELECT doc_id, part, body FROM chunks WHERE body MATCH ? LIMIT 300", arrayOf(used.joinToString(" OR "))).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getString(0), c.getInt(1), c.getString(2))) }
        }
        val avg = rows.map { it.third.length / 6.0 }.average().takeIf { !it.isNaN() } ?: 150.0
        return rows.map { (doc, part, body) -> Hit(names[doc] ?: "note", part, body, Chunks.score(body, used, df, total, avg)) }
            .filter { it.score > 0.5 }.sortedByDescending { it.score }.take(limit)
    }

    private fun displayName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "note"

    private fun plainText(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The file couldn't be opened.")
        return input.use { s ->
            val bytes = s.readNBytesCompat(MAX_TEXT_BYTES)
            String(bytes, Charsets.UTF_8)
        }
    }

    private fun pdfText(uri: Uri, name: String, progress: (String) -> Unit): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The file couldn't be opened.")
        input.use { s ->
            PDDocument.load(s).use { doc ->
                val pages = doc.numberOfPages
                val sb = StringBuilder()
                val strip = PDFTextStripper()
                for (p in 1..pages) {
                    if (p == 1 || p % 5 == 0) progress("Reading $name, page $p of $pages")
                    strip.startPage = p; strip.endPage = p
                    sb.append(strip.getText(doc)).append("\n\n")
                }
                return sb.toString()
            }
        }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object { private const val MAX_TEXT_BYTES = 8 * 1024 * 1024 }
}
