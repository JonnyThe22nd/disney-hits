package de.jonny.disneyhits

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.TextView
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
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
    private lateinit var history: TextView
    private lateinit var progress: ProgressBar
    private lateinit var autoReveal: CheckBox
    private lateinit var autoPlay: CheckBox

    private var current: Song? = null
    private var currentQuery: String = ""
    private var loadId = 0
    private var tracks: List<Track> = emptyList()
    private var trackIndex = 0
    private var revealed = false
    private var cardBack: GradientDrawable? = null
    private val played = ArrayList<Song>()

    private var player: MediaPlayer? = null
    private var prepared = false

    private val tick = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && prepared) {
                try {
                    val d = p.duration
                    if (d > 0) progress.progress = (p.currentPosition * 1000L / d).toInt()
                } catch (e: IllegalStateException) {
                    // Player wurde gerade freigegeben
                }
            }
            ui.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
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
        history = findViewById(R.id.history)
        progress = findViewById(R.id.progress)
        autoReveal = findViewById(R.id.autoReveal)
        autoPlay = findViewById(R.id.autoPlay)

        val prefs = getSharedPreferences("ui", Context.MODE_PRIVATE)
        autoReveal.isChecked = prefs.getBoolean("autoReveal", false)
        autoPlay.isChecked = prefs.getBoolean("autoPlay", true)
        autoReveal.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("autoReveal", c).apply()
            if (c && currentQuery.isNotEmpty() && !revealed) flip(true)
        }
        autoPlay.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean("autoPlay", c).apply() }

        card.cameraDistance = 12000 * resources.displayMetrics.density

        findViewById<Button>(R.id.btnScan).setOnClickListener { scan() }
        findViewById<Button>(R.id.btnRandom).setOnClickListener { randomSong() }
        btnReveal.setOnClickListener { if (currentQuery.isNotEmpty()) flip(!revealed) }
        card.setOnClickListener { if (currentQuery.isNotEmpty()) flip(!revealed) }
        btnPlay.setOnClickListener { togglePlay() }
        btnOther.setOnClickListener { nextMatch() }

        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        val p = player
        if (p != null && prepared && p.isPlaying) p.pause()
        updatePlayButton()
    }

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacksAndMessages(null)
        releasePlayer()
        io.shutdown()
    }

    // ---------- Karten ----------

    private fun scan() {
        GmsBarcodeScanning.getClient(this).startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue
                if (raw.isNullOrBlank()) {
                    status.text = "QR-Code leer – bitte nochmal scannen."
                } else if (Songs.findHitster(this, raw) != null) {
                    val song = Songs.findHitster(this, raw)!!
                    load(song, song.query)
                } else if (isForeignLink(raw)) {
                    openLink(raw.trim())
                } else {
                    val query = Songs.queryFromQr(raw)
                    val song = Songs.find(songs, query)
                    load(song, query)
                    if (song == null) status.text = "Karte nicht in der Liste – ich suche das Lied trotzdem."
                }
            }
            .addOnFailureListener { e -> status.text = "Scanner-Fehler: ${e.message}" }
    }

    /** Ein Link, der keine Disney-Hits-Karte ist (z. B. eine Original-Hitster-Karte). */
    private fun isForeignLink(raw: String): Boolean {
        val t = raw.trim().lowercase()
        val isLink = t.startsWith("http://") || t.startsWith("https://") || t.startsWith("www.")
        return isLink && !t.contains("open.spotify.com/search/")
    }

    private fun openLink(raw: String) {
        val url = if (raw.lowercase().startsWith("www.")) "https://$raw" else raw
        releasePlayer()
        updatePlayButton()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            status.text = "Keine Disney-Hits-Karte – Link geöffnet:\n$url"
        } catch (e: ActivityNotFoundException) {
            status.text = "Keine App zum Öffnen gefunden:\n$url"
        }
    }

    private fun randomSong() {
        val left = songs.filter { it !in played }
        val pool = if (left.isEmpty()) songs else left
        val s = pool.random()
        load(s, s.query)
    }

    private fun load(song: Song?, query: String) {
        releasePlayer()
        loadId++
        current = song
        currentQuery = query
        tracks = emptyList()
        trackIndex = 0
        revealed = false
        card.animate().cancel()
        card.rotationY = 0f

        cardBack = GradientDrawable().apply {
            cornerRadius = 22 * resources.displayMetrics.density
            setColor(if (song != null) Songs.decadeColor(song.year) else 0xFFEEEEEE.toInt())
        }
        showFace(false)
        btnReveal.text = "Auflösen"

        frontTitle.text = "Karte erkannt!"
        frontHint.text = "Hör gut zu und rate das Jahr."
        bSong.text = song?.title ?: query
        bYear.text = song?.year?.toString() ?: "?"
        bFilm.text = song?.film ?: ""
        bTrack.text = ""
        status.text = ""
        btnReveal.isEnabled = true
        btnPlay.isEnabled = true
        btnOther.isEnabled = false
        updatePlayButton()

        if (song != null && song !in played) {
            played.add(0, song)
            renderHistory()
        }
        if (autoReveal.isChecked) flip(true)
        if (autoPlay.isChecked) startCurrent()
    }

    private fun showFace(open: Boolean) {
        front.visibility = if (open) View.GONE else View.VISIBLE
        back.visibility = if (open) View.VISIBLE else View.GONE
        val bg = cardBack
        if (open && bg != null) card.background = bg else card.setBackgroundResource(R.drawable.card_bg)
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

    // ---------- Wiedergabe in der App ----------

    private fun togglePlay() {
        val p = player
        if (p == null) {
            startCurrent()
        } else if (prepared) {
            if (p.isPlaying) p.pause() else p.start()
        }
        updatePlayButton()
    }

    private fun updatePlayButton() {
        val p = player
        btnPlay.text = if (p != null && prepared && p.isPlaying) "❚❚  Pause" else "▶  Abspielen"
    }

    /** Sucht (falls nötig) die Hörprobe und spielt sie ab. */
    private fun startCurrent() {
        if (currentQuery.isEmpty()) return
        if (tracks.isNotEmpty()) {
            playTrack(tracks[trackIndex])
            return
        }
        val id = loadId
        val song = current
        val query = currentQuery
        btnPlay.isEnabled = false
        status.text = "Lade Lied …"
        io.execute {
            try {
                val found = Deezer.find(song, query)
                runOnUiThread {
                    if (id == loadId) {
                        btnPlay.isEnabled = true
                        tracks = found
                        trackIndex = 0
                        if (found.isEmpty()) {
                            status.text = "Zu diesem Lied wurde leider keine Hörprobe gefunden."
                        } else {
                            playTrack(found[0])
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (id == loadId) {
                        btnPlay.isEnabled = true
                        status.text = e.message ?: "Fehler beim Laden."
                    }
                }
            }
        }
    }

    private fun playTrack(t: Track) {
        releasePlayer()
        val id = loadId
        status.text = "Lade Lied …"
        bTrack.text = "Gespielt: ${t.title} – ${t.artist}"
        btnOther.isEnabled = tracks.size > 1
        val mp = MediaPlayer()
        player = mp
        prepared = false
        mp.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        mp.setOnPreparedListener { m ->
            if (id == loadId && player === m) {
                prepared = true
                m.start()
                status.text = if (tracks.size > 1) "Läuft. Klingt falsch? „Falscher Song?“ tippen." else "Läuft."
                updatePlayButton()
            }
        }
        mp.setOnCompletionListener {
            progress.progress = 1000
            status.text = "Vorbei – „Abspielen“ für nochmal."
            updatePlayButton()
        }
        mp.setOnErrorListener { m, _, _ ->
            if (player === m) {
                releasePlayer()
                status.text = "Hörprobe konnte nicht geladen werden. „Falscher Song?“ versucht eine andere."
                updatePlayButton()
            }
            true
        }
        try {
            mp.setDataSource(t.preview)
            mp.prepareAsync()
        } catch (e: Exception) {
            releasePlayer()
            status.text = "Hörprobe konnte nicht geladen werden."
        }
        updatePlayButton()
    }

    private fun nextMatch() {
        if (tracks.size < 2) return
        trackIndex = (trackIndex + 1) % tracks.size
        playTrack(tracks[trackIndex])
        status.text = "Treffer ${trackIndex + 1} von ${tracks.size} …"
    }

    private fun releasePlayer() {
        val p = player ?: return
        player = null
        prepared = false
        try {
            p.reset()
            p.release()
        } catch (e: Exception) {
            // egal
        }
        progress.progress = 0
    }
}
