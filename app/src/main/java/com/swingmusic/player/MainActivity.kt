package com.swingmusic.player

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private lateinit var status: TextView
    private lateinit var clientId: EditText
    private lateinit var query: EditText
    private lateinit var streamUrl: EditText
    private lateinit var streamName: EditText
    private lateinit var results: LinearLayout

    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        uris.forEachIndexed { index, uri ->
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }

            play(uri, "Local song ${index + 1}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        buildUi()
        connectController()
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 24, 22, 28)
            setBackgroundColor(0xFF100D1C.toInt())
        }
        fun heading(text: String, size: Float = 18f) = TextView(this).apply {
            this.text = text; textSize = size; setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 12, 0, 8)
        }
        fun field(hintText: String): EditText = EditText(this).apply {
            hint = hintText; setHintTextColor(0xFFAAA0BB.toInt()); setTextColor(0xFFFFFFFF.toInt())
            setSingleLine(true); setPadding(14, 8, 14, 8)
            setBackgroundColor(0xFF211A31.toInt())
        }
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label; setOnClickListener { action() }
        }

        page.addView(heading("♫  Swing Music", 28f))
        page.addView(heading("Offline + Online • Background playback", 13f))
        status = heading("Connecting to the music player…", 13f)
        page.addView(status)

        page.addView(heading("OFFLINE MUSIC"))
        page.addView(button("Choose audio from this phone") {
            pickAudio.launch(arrayOf("audio/*"))
        })

        page.addView(heading("DIRECT STREAM"))
        streamName = field("Song or stream name")
        streamUrl = field("HTTPS audio stream URL")
        page.addView(streamName); page.addView(streamUrl)
        page.addView(button("Play direct audio link") {
            val url = streamUrl.text.toString().trim()
            if (!url.startsWith("https://")) {
                toast("Please use a valid HTTPS audio link")
            } else {
                play(Uri.parse(url), streamName.text.toString().ifBlank { "Online stream" })
            }
        })

        page.addView(heading("JAMENDO MUSIC"))
        clientId = field("Your Jamendo Client ID")
        query = field("Search artist, song or keyword")
        page.addView(clientId); page.addView(query)
        page.addView(button("Search Jamendo") { searchJamendo() })
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(results)

        page.addView(heading("PLAYER CONTROLS"))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(button("Previous") { controller?.seekToPreviousMediaItem() })
        controls.addView(button("Play / Pause") {
            controller?.let { if (it.isPlaying) it.pause() else it.play() }
        })
        controls.addView(button("Next") { controller?.seekToNextMediaItem() })
        page.addView(controls)
        page.addView(button("Stop playback") { controller?.stop(); status.text = "Playback stopped" })

        val scroll = ScrollView(this).apply { addView(page) }
        setContentView(scroll)
    }

    private fun connectController() {
        val token = SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                controller = controllerFuture?.get()
                status.text = "Player ready • Lock-screen controls enabled"
            } catch (e: Exception) {
                status.text = "Player connection failed: ${e.localizedMessage}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun play(uri: Uri, title: String) {
        val player = controller
        if (player == null) {
            toast("Player is still starting. Try again in a moment.")
            return
        }

        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist("Swing Music")
                    .build()
            )
            .build()

        val wasEmpty = player.mediaItemCount == 0
        val wasEnded = player.playbackState == Player.STATE_ENDED

        player.addMediaItem(item)

        if (wasEmpty || wasEnded) {
            player.seekToDefaultPosition(player.mediaItemCount - 1)
            player.prepare()
            player.play()
        }

        status.text = "Added to queue: $title"
    }

    private fun searchJamendo() {
        val id = clientId.text.toString().trim()
        val term = query.text.toString().trim()
        if (id.isBlank() || term.isBlank()) {
            toast("Enter your Jamendo Client ID and a search term")
            return
        }
        status.text = "Searching Jamendo…"
        executor.execute {
            try {
                val encoded = URLEncoder.encode(term, "UTF-8")
                val endpoint = "https://api.jamendo.com/v3.0/tracks/?client_id=$id&format=json&limit=20&search=$encoded&audioformat=mp31"
                val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000; readTimeout = 15000; requestMethod = "GET"
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                val array = org.json.JSONObject(body).optJSONArray("results")
                runOnUiThread {
                    results.removeAllViews()
                    if (array == null || array.length() == 0) {
                        status.text = "No tracks found. Check the Client ID or search term."
                        return@runOnUiThread
                    }
                    for (i in 0 until array.length()) {
                        val track = array.getJSONObject(i)
                        val title = track.optString("name", "Jamendo track")
                        val artist = track.optString("artist_name", "Unknown artist")
                        val audio = track.optString("audio", "")
                        if (audio.startsWith("https://")) {
                            results.addView(Button(this).apply {
                                text = "$title — $artist"
                                setOnClickListener { play(Uri.parse(audio), title) }
                            })
                        }
                    }
                    status.text = "Jamendo results loaded • Tap a track to play"
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Jamendo search failed: ${e.localizedMessage}" }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 41)
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        executor.shutdown()
        super.onDestroy()
    }
}
