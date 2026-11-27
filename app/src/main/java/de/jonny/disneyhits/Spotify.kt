package de.jonny.disneyhits

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class SpotifyException(message: String) : Exception(message)

data class Track(val uri: String, val name: String, val artist: String)
data class Device(val id: String, val name: String, val type: String, val active: Boolean)

/**
 * Spotify Web API mit Authorization Code + PKCE.
 * Kein Client-Secret nötig. Die Client-ID gibt der Nutzer in der App ein.
 */
class Spotify(context: Context) {
    companion object {
        const val REDIRECT_URI = "disneyhits://callback"
        private const val SCOPES = "user-read-playback-state user-modify-playback-state"
        private const val API = "https://api.spotify.com/v1"
    }

    private val prefs = context.getSharedPreferences("spotify", Context.MODE_PRIVATE)

    var clientId: String
        get() = prefs.getString("client_id", "") ?: ""
        set(v) { prefs.edit().putString("client_id", v.trim()).apply() }

    val isLoggedIn: Boolean
        get() = (prefs.getString("refresh_token", null) ?: "").isNotEmpty()

    fun logout() {
        prefs.edit().remove("access_token").remove("refresh_token").remove("expires_at").apply()
    }

    // ---------- Login ----------

    fun buildAuthUrl(): Uri {
        val verifier = randomString(64)
        prefs.edit().putString("verifier", verifier).apply()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
        return Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .build()
    }

    /** Läuft im Hintergrund-Thread. */
    fun exchangeCode(code: String) {
        val verifier = prefs.getString("verifier", null) ?: throw SpotifyException("Login abgelaufen, bitte nochmal verbinden.")
        tokenRequest(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "client_id" to clientId,
                "code_verifier" to verifier
            )
        )
    }

    private fun refresh() {
        val rt = prefs.getString("refresh_token", null) ?: throw SpotifyException("Bitte zuerst mit Spotify verbinden.")
        tokenRequest(mapOf("grant_type" to "refresh_token", "refresh_token" to rt, "client_id" to clientId))
    }

    private fun tokenRequest(params: Map<String, String>) {
        val body = params.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
        val conn = URL("https://accounts.spotify.com/api/token").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val text = readBody(conn)
        if (code !in 200..299) {
            if (params["grant_type"] == "refresh_token") logout()
            throw SpotifyException("Spotify-Login fehlgeschlagen ($code): " + errorText(text))
        }
        val j = JSONObject(text)
        val e = prefs.edit()
            .putString("access_token", j.getString("access_token"))
            .putLong("expires_at", System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000 - 60_000)
        if (j.has("refresh_token")) e.putString("refresh_token", j.getString("refresh_token"))
        e.apply()
    }

    private fun token(): String {
        val exp = prefs.getLong("expires_at", 0)
        if (System.currentTimeMillis() > exp) refresh()
        return prefs.getString("access_token", null) ?: throw SpotifyException("Bitte zuerst mit Spotify verbinden.")
    }

    // ---------- Web API ----------

    fun search(query: String): List<Track> {
        val q = enc(query)
        val res = call("GET", "/search?type=track&limit=10&market=DE&q=$q", null)
        val items = JSONObject(res).getJSONObject("tracks").getJSONArray("items")
        val out = ArrayList<Track>()
        for (i in 0 until items.length()) {
            val t = items.getJSONObject(i)
            val artists = t.getJSONArray("artists")
            val a = if (artists.length() > 0) artists.getJSONObject(0).optString("name") else ""
            out.add(Track(t.getString("uri"), t.optString("name"), a))
        }
        return out
    }

    fun devices(): List<Device> {
        val res = call("GET", "/me/player/devices", null)
        val arr = JSONObject(res).optJSONArray("devices") ?: JSONArray()
        val out = ArrayList<Device>()
        for (i in 0 until arr.length()) {
            val d = arr.getJSONObject(i)
            if (d.isNull("id")) continue
            out.add(Device(d.getString("id"), d.optString("name"), d.optString("type"), d.optBoolean("is_active")))
        }
        return out
    }

    /** Gibt false zurück, wenn kein Spotify-Gerät gefunden wurde. */
    fun play(uri: String): Boolean {
        val list = devices()
        val dev = list.firstOrNull { it.active }
            ?: list.firstOrNull { it.type.equals("Smartphone", true) }
            ?: list.firstOrNull()
            ?: return false
        val body = JSONObject().put("uris", JSONArray().put(uri)).toString()
        call("PUT", "/me/player/play?device_id=" + enc(dev.id), body)
        return true
    }

    fun pause() {
        try {
            call("PUT", "/me/player/pause", null)
        } catch (e: SpotifyException) {
            // Schon pausiert -> egal
        }
    }

    private fun call(method: String, path: String, body: String?, retried: Boolean = false): String {
        val conn = URL(API + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("Authorization", "Bearer " + token())
        if (method == "PUT" || method == "POST") {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write((body ?: "").toByteArray()) }
        }
        val code = try { conn.responseCode } catch (e: IOException) {
            throw SpotifyException("Keine Verbindung zu Spotify. Internet prüfen.")
        }
        val text = readBody(conn)
        if (code == 401 && !retried) {
            refresh()
            return call(method, path, body, true)
        }
        if (code !in 200..299) {
            val msg = errorText(text)
            throw SpotifyException(
                when {
                    msg.contains("PREMIUM", true) || msg.contains("premium", true) ->
                        "Spotify Premium wird zum Abspielen benötigt."
                    code == 403 -> "Spotify verweigert den Zugriff (403): $msg. Ist dein Spotify-Konto im Developer-Dashboard unter „User Management“ eingetragen?"
                    code == 404 -> "Kein aktives Spotify-Gerät. Öffne einmal kurz die Spotify-App."
                    code == 429 -> "Zu viele Anfragen an Spotify. Kurz warten."
                    else -> "Spotify-Fehler ($code): $msg"
                }
            )
        }
        return text
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = try { conn.inputStream } catch (e: IOException) { conn.errorStream } ?: return ""
        return stream.bufferedReader().use { it.readText() }
    }

    private fun errorText(text: String): String = try {
        val j = JSONObject(text)
        val e = j.opt("error")
        when (e) {
            is JSONObject -> (e.optString("message") + " " + e.optString("reason")).trim()
            is String -> (e + " " + j.optString("error_description")).trim()
            else -> text.take(200)
        }
    } catch (ex: Exception) {
        text.take(200)
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun randomString(len: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val r = SecureRandom()
        return (1..len).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }
}
