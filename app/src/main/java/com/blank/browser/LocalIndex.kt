package com.blank.browser

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.Closeable
import java.net.IDN
import java.net.MalformedURLException
import java.net.URI
import java.net.URISyntaxException
import java.text.Normalizer
import java.util.Locale

private const val MAX_QUERY_TERMS = 16
private val marks = Regex("\\p{M}+")
private val words = Regex("[\\p{L}\\p{N}]+")

internal fun localIndexWords(text: String): List<String> {
    val folded = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(marks, "")
    return words.findAll(folded).map { it.value }.toList()
}

internal fun localIndexUrl(text: String): String? {
    val candidate = text.trim()
    try {
        val uri = URI(candidate)
        if (!uri.scheme.equals("http", ignoreCase = true) && !uri.scheme.equals("https", ignoreCase = true)) return null
        val authority = uri.rawAuthority ?: return null
        if ('@' in authority) return null
        val url = uri.toURL()
        if (url.host.isEmpty() || (url.port != -1 && url.port !in 1..65535)) return null
        if (uri.host == null && IDN.toASCII(url.host, IDN.USE_STD3_ASCII_RULES).isEmpty()) return null
        return candidate
    } catch (_: IllegalArgumentException) {
        return null
    } catch (_: URISyntaxException) {
        return null
    } catch (_: MalformedURLException) {
        return null
    }
}

internal class LocalIndex(context: Context) : Closeable {
    private val database = object : SQLiteOpenHelper(context.applicationContext, "local_index.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE saved_pages (
                    url TEXT NOT NULL PRIMARY KEY,
                    title TEXT NOT NULL,
                    snippet TEXT NOT NULL,
                    source TEXT NOT NULL,
                    search_text TEXT NOT NULL
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            error("No local index migration from version $oldVersion to $newVersion")
        }
    }

    fun save(hit: Hit) {
        val url = requireNotNull(localIndexUrl(hit.url)) { "La dirección debe ser HTTP o HTTPS." }
        val searchableText = localIndexWords("${hit.title} $url ${hit.snippet}")
            .joinToString(separator = " ", prefix = " ")
        val values = ContentValues().apply {
            put("url", url)
            put("title", hit.title)
            put("snippet", hit.snippet)
            put("source", hit.source)
            put("search_text", searchableText)
        }
        database.writableDatabase.insertWithOnConflict("saved_pages", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun remove(url: String) {
        database.writableDatabase.delete("saved_pages", "url = ?", arrayOf(url.trim()))
    }

    fun list(query: String = ""): List<Hit> {
        val terms = localIndexWords(query).distinct().take(MAX_QUERY_TERMS)
        if (query.isNotBlank() && terms.isEmpty()) return emptyList()
        // The leading space pins every match to the start of a stored word.
        val selection = terms.takeIf { it.isNotEmpty() }?.joinToString(" AND ") { "instr(search_text, ?) > 0" }
        val arguments = terms.takeIf { it.isNotEmpty() }?.map { " $it" }?.toTypedArray()
        return database.readableDatabase.query(
            "saved_pages", arrayOf("title", "url", "snippet", "source"),
            selection, arguments, null, null, "rowid DESC"
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(Hit(cursor.getString(0), cursor.getString(1), cursor.getString(2), cursor.getString(3)))
                }
            }
        }
    }

    fun count(): Int = DatabaseUtils.longForQuery(database.readableDatabase, "SELECT COUNT(*) FROM saved_pages", null).toInt()

    override fun close() = database.close()
}
