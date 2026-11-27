package de.jonny.disneyhits

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import java.text.Normalizer

data class Song(val title: String, val film: String, val year: Int) {
    val query: String get() = "$title $film"
}

object Songs {
    fun load(context: Context): List<Song> {
        val text = context.assets.open("songs.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(text)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Song(o.getString("t"), o.getString("f"), o.getInt("y"))
        }
    }

    fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFC).lowercase().replace(Regex("\\s+"), " ").trim()

    /** Liest den Text eines Karten-QR-Codes und gibt die Suchanfrage zurück. */
    fun queryFromQr(raw: String): String {
        val marker = "open.spotify.com/search/"
        val i = raw.indexOf(marker)
        if (i < 0) return raw.trim()
        val seg = raw.substring(i + marker.length).substringBefore('?').substringBefore('#')
        return Uri.decode(seg).trim()
    }

    fun find(all: List<Song>, query: String): Song? {
        val q = norm(query)
        return all.firstOrNull { norm(it.query) == q }
            ?: all.firstOrNull { q.startsWith(norm(it.title)) && q.contains(norm(it.film)) }
    }

    fun decadeColor(year: Int): Int = when (year / 10 * 10) {
        1940 -> 0xFFF6D6D6.toInt()
        1950 -> 0xFFFBE3C8.toInt()
        1960 -> 0xFFFFF1B8.toInt()
        1970 -> 0xFFE3F2C4.toInt()
        1980 -> 0xFFC9ECD9.toInt()
        1990 -> 0xFFC8E6F2.toInt()
        2000 -> 0xFFD4DBF7.toInt()
        2010 -> 0xFFE5D6F5.toInt()
        2020 -> 0xFFF5D3E6.toInt()
        else -> 0xFFEEEEEE.toInt()
    }
}
