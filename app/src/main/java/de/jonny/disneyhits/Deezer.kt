package de.jonny.disneyhits

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Track(val title: String, val artist: String, val album: String, val preview: String)

class PlayerException(message: String) : Exception(message)

/**
 * Öffentliche Deezer-API: Suche ohne Konto, liefert 30-Sekunden-Vorschauen (MP3),
 * die direkt in der App abgespielt werden.
 */
object Deezer {

    /** Läuft im Hintergrund-Thread. Liefert Treffer, die beste Wahl zuerst. */
    fun find(song: Song?, query: String): List<Track> {
        val results = LinkedHashMap<String, Track>()
        fun add(q: String) = search(q).filterNot { isSpokenWord(it) }.forEach { results.putIfAbsent(it.preview, it) }

        add(query)
        if (song != null) {
            val title = Songs.norm(song.title)
            val hasTitleMatch = { results.values.any { Songs.norm(it.title).contains(title) } }
            if (song.isDisney) {
                // Gezielt nach dem Liedtitel suchen, bevorzugt im Film-Soundtrack
                if (!hasTitleMatch()) add("track:\"${song.title}\" album:\"soundtrack\"")
                if (!hasTitleMatch()) add("track:\"${song.title}\"")
                if (results.size < 3) add(song.title + " Disney")
            } else if (results.size < 3) {
                add(song.title)
            }
        }
        val list = results.values.toList()
        if (song == null) return list
        val title = Songs.norm(song.title)
        return list.sortedByDescending { score(it, title, song) }
    }

    private val spokenWords = listOf(
        "hörspiel", "hoerspiel", "hörbuch", "hoerbuch", "lesung", "erzählt", "kapitel",
        "folge ", "das original-hörspiel", "audiobook", "storyteller", "read-along", "gute-nacht-geschicht"
    )
    private val chapter = Regex("^(teil|track|kapitel|folge|chapter)\\s*\\d+|\\bteil \\d+\\b|^\\d+\\s*[-.:]")

    /** Hörspiele, Hörbücher und Kapitel-Tracks aussortieren. */
    private fun isSpokenWord(t: Track): Boolean {
        val name = Songs.norm(t.title)
        val album = Songs.norm(t.album)
        if (spokenWords.any { album.contains(it) || name.contains(it) }) return true
        return chapter.containsMatchIn(name)
    }

    private fun score(t: Track, wantedTitle: String, song: Song): Int {
        var s = 0
        val name = Songs.norm(t.title)
        val album = Songs.norm(t.album)
        if (name == wantedTitle) s += 6 else if (name.startsWith(wantedTitle) || name.contains(wantedTitle)) s += 4
        if (song.isDisney && album.contains("deutsch")) s += 3
        if (song.isDisney && (album.contains("soundtrack") || name.contains("soundtrack"))) s += 2
        if (!song.isDisney && Songs.norm(t.artist).contains(Songs.norm(song.film).substringBefore(" &").substringBefore(","))) s += 3
        if (name.contains("reprise") || name.contains("instrumental") || name.contains("karaoke")) s -= 4
        if (album.contains("karaoke") || album.contains("instrumental")) s -= 4
        return s
    }

    private fun search(q: String): List<Track> {
        val url = "https://api.deezer.com/search?limit=15&q=" + URLEncoder.encode(q, "UTF-8")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 12000
        val code = try { conn.responseCode } catch (e: IOException) {
            throw PlayerException("Keine Internetverbindung.")
        }
        if (code !in 200..299) throw PlayerException("Musiksuche fehlgeschlagen ($code).")
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        val json = JSONObject(text)
        if (json.has("error")) throw PlayerException("Musiksuche: " + json.getJSONObject("error").optString("message"))
        val data = json.optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Track>()
        for (i in 0 until data.length()) {
            val o = data.getJSONObject(i)
            val preview = o.optString("preview")
            if (preview.isNullOrEmpty()) continue
            out.add(
                Track(
                    o.optString("title"),
                    o.optJSONObject("artist")?.optString("name") ?: "",
                    o.optJSONObject("album")?.optString("title") ?: "",
                    preview
                )
            )
        }
        return out
    }
}
