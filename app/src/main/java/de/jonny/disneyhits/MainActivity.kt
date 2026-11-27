package de.jonny.disneyhits

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var spotify: Spotify
    private lateinit var songs: List<Song>

    private lateinit var card: View
    private lateinit var front: View
    private lateinit var back: View
    private lateinit var frontTitle: TextView
    private lateinit var frontHint: TextView
    private lateinit var bSong: TextView
    private lateinit var bYear: TextView
    private lateinit var bFilm: TextView
    private lateinit var bTrack: TextView
    private lateinit var btnPlay: Button
    private lateinit var btnReveal: Button
    private lateinit var btnOther: Button
    private lateinit var status: TextView
    private lateinit var spotifyState: TextView
    private lateinit var history: TextView
    private lateinit var autoReveal: CheckBox
    private lateinit var autoPlay: CheckBox

    private var current: Song? = null
    private var currentQuery: String = ""
    private var tracks: List<Track> = emptyList()
    private var trackIndex = 0
    private var playing = false
    private var revealed = false
    private var pendingPlay = false
    private val played = ArrayList<Song>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        spotify = Spotify(this)
        songs = Songs.load(this)

        card = findViewById(R.id.card)
        front = findViewById(R.id.front)
        back = findViewById(R.id.back)
        frontTitle = findViewById(R.id.frontTitle)
        frontHint = findViewById(R.id.frontHint)
        bSong = findViewById(R.id.bSong)
        bYear = findViewById(R.id.bYear)
        bFilm = findViewById(R.id.bFilm)
        bTrack = findViewById(R.id.bTrack)
        btnPlay = findViewById(R.id.btnPlay)
        btnReveal = findViewById(R.id.btnReveal)
        btnOther = findViewById(R.id.btnOther)
        status = findViewById(R.id.status)
        spotifyState = findViewById(R.id.spotifyState)
        history = findViewById(R.id.history)
        autoReveal = findViewById(R.id.autoReveal)
        autoPlay = findViewById(R.id.autoPlay)

        val prefs = getSharedPreferences("ui", Context.MODE_PRIVATE)
        autoReveal.isChecked = prefs.getBoolean("autoReveal", false)
        autoPlay.isChecked = prefs.getBoolean("autoPlay", true)
        autoReveal.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("autoReveal", c).apply()
            if (c && current != null && !revealed) flip(true)
        }
        autoPlay.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean("autoPlay", c).apply() }

        card.cameraDistance = 12000 * resources.displayMetrics.density

        findViewById<Button>(R.id.btnScan).setOnClickListener { scan() }
        findViewById<Button>(R.id.btnRandom).setOnClickListener { randomSong() }
        findViewById<Button>(R.id.btnSpotify).setOnClickListener { spotifyDialog() }
        btnReveal.setOnClickListener { if (current != null) flip(!revealed) }
        card.setOnClickListener { if (current != null) flip(!revealed) }
        btnPlay.setOnClickListener { togglePlay() }
        btnOther.setOnClickListener { nextMatch() }

        updateSpotifyState()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (pendingPlay) {
            pendingPlay = false
            status.text = "Versuche erneut abzuspielen …"
            card.postDelayed({ playCurrent() }, 1200)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdown()
    }

    // ---------- Spotify-Login ----------

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val data = intent.data ?: return
        if (data.scheme != "disneyhits") return
        val err = data.getQueryParameter("error")
        val code = data.getQueryParameter("code")
        intent.data = null
        if (err != null) {
            status.text = "Spotify-Login abgebrochen: $err"
            return
        }
        if (code == null) return
        status.text = "Verbinde mit Spotify …"
        io.execute {
            try {
                spotify.exchangeCode(code)
                runOnUiThread {
                    status.text = "Mit Spotify verbunden."
                    updateSpotifyState()
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = e.message ?: "Login fehlgeschlagen." }
            }
        }
    }

    private fun updateSpotifyState() {
        spotifyState.text = when {
            spotify.clientId.isEmpty() -> "Spotify noch nicht eingerichtet – oben rechts auf „Spotify“ tippen."
            !spotify.isLoggedIn -> "Spotify nicht verbunden – oben rechts auf „Spotify“ tippen."
            else -> "Spotify verbunden ✓"
        }
    }

    private fun spotifyDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val info = TextView(this).apply {
            text = "1. Auf developer.spotify.com/dashboard eine App anlegen (Web API anhaken).\n" +
                "2. Als Redirect URI eintragen:\n    ${Spotify.REDIRECT_URI}\n" +
                "3. Client-ID hier einfügen und „Verbinden“ tippen.\n\n" +
                "Zum Abspielen brauchst du Spotify Premium und die Spotify-App auf dem Handy."
            textSize = 14f
        }
        val input = EditText(this).apply {
            hint = "Client-ID"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(spotify.clientId)
            setSingleLine()
        }
        box.addView(info)
        box.addView(input)

        val dlg = AlertDialog.Builder(this)
            .setTitle("Spotify verbinden")
            .setView(box)
            .setPositiveButton("Verbinden") { _, _ ->
                val id = input.text.toString().trim()
                if (id.isEmpty()) {
                    Toast.makeText(this, "Bitte Client-ID eingeben.", Toast.LENGTH_SHORT).show()
                } else {
                    spotify.clientId = id
                    updateSpotifyState()
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, spotify.buildAuthUrl()))
                    } catch (e: Exception) {
                        status.text = "Kein Browser gefunden."
                    }
                }
            }
            .setNeutralButton("Redirect URI kopieren") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Redirect URI", Spotify.REDIRECT_URI))
                Toast.makeText(this, "Kopiert: ${Spotify.REDIRECT_URI}", Toast.LENGTH_SHORT).show()
            }
        if (spotify.isLoggedIn) {
            dlg.setNegativeButton("Abmelden") { _, _ ->
                spotify.logout()
                updateSpotifyState()
            }
        }
        dlg.show()
    }

    // ---------- Karten ----------

    private fun scan() {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue
                if (raw.isNullOrBlank()) {
                    status.text = "QR-Code leer – bitte nochmal scannen."
                } else {
                    onScanned(raw)
                }
            }
            .addOnFailureListener { e -> status.text = "Scanner-Fehler: ${e.message}" }
    }

    private fun onScanned(raw: String) {
        val query = Songs.queryFromQr(raw)
        val song = Songs.find(songs, query)
        if (song == null) {
            status.text = "Karte nicht in der Liste – spiele trotzdem die Suche ab."
        }
        load(song, query)
    }

    private fun randomSong() {
        val left = songs.filter { it !in played }
        val pool = if (left.isEmpty()) songs else left
        val s = pool.random()
        load(s, s.query)
    }

    private fun load(song: Song?, query: String) {
        if (playing) io.execute { runCatching { spotify.pause() } }
        playing = false
        current = song
        currentQuery = query
        tracks = emptyList()
        trackIndex = 0
        revealed = false
        showFace(false)
        card.rotationY = 0f

        frontTitle.text = "Karte erkannt!"
        frontHint.text = "Hör gut zu und rate das Jahr."
        bSong.text = song?.title ?: query
        bYear.text = song?.year?.toString() ?: "?"
        bFilm.text = song?.film ?: ""
        bTrack.text = ""
        val bg = GradientDrawable().apply {
            cornerRadius = 22 * resources.displayMetrics.density
            setColor(if (song != null) Songs.decadeColor(song.year) else 0xFFEEEEEE.toInt())
        }
        cardBack = bg
        btnReveal.isEnabled = true
        btnPlay.isEnabled = true
        btnOther.isEnabled = false
        btnPlay.text = "▶  Abspielen"
        if (song != null && song !in played) {
            played.add(0, song)
            renderHistory()
        }
        if (autoReveal.isChecked) flip(true)
        if (song != null || status.text.isNullOrEmpty()) status.text = ""
        if (autoPlay.isChecked) playCurrent()
    }

    private var cardBack: GradientDrawable? = null

    private fun showFace(open: Boolean) {
        front.visibility = if (open) View.GONE else View.VISIBLE
        back.visibility = if (open) View.VISIBLE else View.GONE
        if (open && cardBack != null) card.background = cardBack
        else card.setBackgroundResource(R.drawable.card_bg)
    }

    private fun flip(open: Boolean) {
        revealed = open
        btnReveal.text = if (open) "Verdecken" else "Auflösen"
        card.animate().cancel()
        card.animate().rotationY(90f).setDuration(180).withEndAction {
            showFace(open)
            card.rotationY = -90f
            card.animate().rotationY(0f).setDuration(180).start()
        }.start()
    }

    private fun renderHistory() {
        history.text = if (played.isEmpty()) "" else
            "Gespielt (${played.size}):\n" + played.joinToString("\n") { "• ${it.title} – ${it.film} (${it.year})" }
    }

    // ---------- Wiedergabe ----------

    private fun togglePlay() {
        if (playing) {
            playing = false
            btnPlay.text = "▶  Abspielen"
            io.execute {
                try {
                    spotify.pause()
                } catch (e: Exception) {
                    runOnUiThread { status.text = e.message }
                }
            }
        } else {
            playCurrent()
        }
    }

    private fun playCurrent() {
        if (current == null && currentQuery.isEmpty()) return
        if (spotify.clientId.isEmpty() || !spotify.isLoggedIn) {
            status.text = "Zum Abspielen erst mit Spotify verbinden (oben rechts)."
            return
        }
        val query = currentQuery
        val song = current
        btnPlay.isEnabled = false
        status.text = "Suche Song bei Spotify …"
        io.execute {
            try {
                if (tracks.isEmpty()) {
                    var found = spotify.search(query)
                    if (found.isEmpty() && song != null) found = spotify.search(song.title)
                    if (query != currentQuery) {
                        runOnUiThread { btnPlay.isEnabled = true }
                        return@execute
                    }
                    tracks = found
                    trackIndex = 0
                }
                if (tracks.isEmpty()) {
                    runOnUiThread {
                        status.text = "Bei Spotify nichts gefunden."
                        btnPlay.isEnabled = true
                    }
                    return@execute
                }
                val t = tracks[trackIndex]
                val ok = spotify.play(t.uri)
                runOnUiThread {
                    btnPlay.isEnabled = true
                    if (!ok) {
                        openSpotifyApp()
                    } else {
                        playing = true
                        btnPlay.text = "❚❚  Pause"
                        btnOther.isEnabled = tracks.size > 1
                        bTrack.text = "Spotify: ${t.name} – ${t.artist}"
                        status.text = if (tracks.size > 1) "Läuft. Falscher Song? Dann „Falscher Song?“ tippen." else "Läuft."
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    btnPlay.isEnabled = true
                    status.text = e.message ?: "Fehler beim Abspielen."
                }
            }
        }
    }

    private fun nextMatch() {
        if (tracks.size < 2) return
        trackIndex = (trackIndex + 1) % tracks.size
        status.text = "Spiele Treffer ${trackIndex + 1} von ${tracks.size} …"
        playCurrent()
    }

    private fun openSpotifyApp() {
        val launch = packageManager.getLaunchIntentForPackage("com.spotify.music")
        if (launch == null) {
            status.text = "Spotify-App nicht gefunden. Bitte installieren und anmelden."
            return
        }
        status.text = "Spotify wird kurz geöffnet. Danach zurück zu Disney Hits wechseln – das Lied startet dann."
        pendingPlay = true
        startActivity(launch)
    }
}
