package com.swingmusic.player

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.content.ContentUris
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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
    private lateinit var currentTrack: TextView
    private lateinit var localResults: LinearLayout
    private lateinit var localSearch: EditText
    private lateinit var sortButton: Button
    private val localTracks = mutableListOf<LocalTrack>()
    private val sortModes = listOf("Recently added", "Title A-Z", "Artist A-Z", "Longest", "Largest")
    private var sortIndex = 0

    private data class LocalTrack(
        val uri: Uri,
        val title: String,
        val artist: String,
        val album: String,
        val duration: Long,
        val size: Long,
        val dateAdded: Long
    )

    private val pickAudio = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        uris.forEachIndexed { index, uri ->
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }

            val (title, artist) = readSongInfo(uri)
            play(uri, title, artist)
        }
    }

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) scanLocalMusic()
            else toast("Allow audio access to scan your music.")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        buildUi()
        connectController()
    }


    private fun buildUi() {
        fun dp(value: Int): Int =
            (value * resources.displayMetrics.density).toInt()

        fun panel(color: Int = 0xFF171322.toInt()): GradientDrawable =
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), 0xFF34264A.toInt())
            }

        fun label(value: String, size: Float, color: Int = Color.WHITE) =
            TextView(this).apply {
                text = value
                textSize = size
                setTextColor(color)
            }

        fun heading(value: String) = label(value, 20f).apply {
            setPadding(0, dp(22), 0, dp(12))
        }

        fun button(value: String, action: () -> Unit) =
            Button(this).apply {
                text = value
                textSize = 13f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = panel(0xFF7028D8.toInt())
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { action() }
            }

        fun field(hintText: String) = EditText(this).apply {
            hint = hintText
            textSize = 14f
            setHintTextColor(0xFF9A91A8.toInt())
            setTextColor(Color.WHITE)
            setSingleLine(true)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = panel()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            setBackgroundColor(0xFF09070F.toInt())
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(24))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }

        // Brand header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(18))
        }

        val logo = label("♫", 30f).apply {
            gravity = Gravity.CENTER
            background = panel(0xFF7028D8.toInt())
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(label("Swing Music", 23f))
            addView(label("YOUR MUSIC. YOUR WORLD.", 9f, 0xFFB9A6D5.toInt()))
        }

        header.addView(logo)
        header.addView(brand)
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(label("●", 15f, 0xFFB65CFF.toInt()))
        content.addView(header)

        // Hero panel
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(20))
            background = panel(0xFF211039.toInt())
        }

        hero.addView(label("FEEL EVERY BEAT", 11f, 0xFFD6A9FF.toInt()))
        hero.addView(label("Feel the Music.", 30f).apply {
            setPadding(0, dp(8), 0, dp(4))
        })
        hero.addView(label("Discover your sound. Play it your way.", 13f, 0xFFD0C5DC.toInt()))
        hero.addView(button("♫   Choose Music") {
            pickAudio.launch(arrayOf("audio/*"))
        }.apply {
            setPadding(dp(12), dp(4), dp(12), dp(4))
        })
        content.addView(hero)

        // Status
        status = label("Connecting to your music player…", 12f, 0xFFBFA8D8.toInt()).apply {
            setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        content.addView(status)

        // Library section
        val librarySection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        librarySection.addView(heading("Your Library"))
        librarySection.addView(label(
            "Find and play music stored on your phone.",
            13f, 0xFFB8AEC5.toInt()
        ))

        localSearch = field("Search songs, artists or albums")
        librarySection.addView(localSearch)

        librarySection.addView(button("⌕   Search my library") {
            renderLocalTracks()
        })

        sortButton = button("Sort: Recently added") {
            sortIndex = (sortIndex + 1) % sortModes.size
            sortButton.text = "Sort: ${sortModes[sortIndex]}"
            renderLocalTracks()
        }
        librarySection.addView(sortButton)

        librarySection.addView(button("↻   Scan phone music") {
            ensureAudioPermission()
        })

        localResults = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        librarySection.addView(localResults)

        librarySection.addView(button("＋   Select songs manually") {
            pickAudio.launch(arrayOf("audio/*"))
        })
        content.addView(librarySection)

        // Search section
        val searchSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        searchSection.addView(heading("Explore Music"))
        searchSection.addView(label("Search online music", 14f, 0xFFBFA8D8.toInt()))
        clientId = field("Jamendo Client ID")
        query = field("Search song, artist or keyword")
        searchSection.addView(clientId)
        searchSection.addView(query)
        searchSection.addView(button("⌕   Search Jamendo") { searchJamendo() })
        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        searchSection.addView(results)

        searchSection.addView(heading("Play from a link"))
        streamName = field("Song or stream name")
        streamUrl = field("HTTPS audio stream URL")
        searchSection.addView(streamName)
        searchSection.addView(streamUrl)
        searchSection.addView(button("▶   Play audio link") {
            val url = streamUrl.text.toString().trim()
            if (!url.startsWith("https://")) {
                toast("Please use a valid HTTPS audio link")
            } else {
                play(
                    Uri.parse(url),
                    streamName.text.toString().ifBlank { "Online stream" }
                )
            }
        })
        content.addView(searchSection)

        // Honest empty state until songs are selected
        content.addView(heading("Recently Played"))
        content.addView(label(
            "Your listening history will appear here as you play music.",
            13f, 0xFFB8AEC5.toInt()
        ))

        // Mini player
        val mini = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
            background = panel(0xFF171020.toInt())
        }

        currentTrack = label("♫   No song playing", 14f)
        mini.addView(currentTrack)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(button("|◀") { controller?.seekToPreviousMediaItem() })
        controls.addView(button("▶ / ❚❚") {
            controller?.let { if (it.isPlaying) it.pause() else it.play() }
        })
        controls.addView(button("▶|") { controller?.seekToNextMediaItem() })
        controls.addView(button("■") {
            controller?.stop()
            currentTrack.text = "♫   Playback stopped"
            status.text = "Playback stopped"
        })
        mini.addView(controls)

        // Bottom navigation
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }

        fun navButton(name: String, target: View) {
            nav.addView(button(name) {
                scroll.post {
                    scroll.smoothScrollTo(0, target.top)
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginEnd = dp(3)
            })
        }

        navButton("⌂ Home", content)
        navButton("⌕ Search", searchSection)
        navButton("♫ Library", librarySection)
        navButton("♥ Likes", librarySection)

        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(mini)
        root.addView(nav)
        setContentView(root)
    }

    private fun ensureAudioPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (ContextCompat.checkSelfPermission(this, permission) ==
            PackageManager.PERMISSION_GRANTED) {
            scanLocalMusic()
        } else {
            requestAudioPermission.launch(permission)
        }
    }

    private fun scanLocalMusic() {
        status.text = "Scanning music on your phone…"
        executor.execute {
            val found = mutableListOf<LocalTrack>()
            try {
                val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.SIZE,
                    MediaStore.Audio.Media.DATE_ADDED
                )

                contentResolver.query(
                    collection,
                    projection,
                    "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                    null,
                    "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        found.add(
                            LocalTrack(
                                ContentUris.withAppendedId(collection, id),
                                cursor.getString(titleCol) ?: "Unknown song",
                                cursor.getString(artistCol) ?: "Unknown artist",
                                cursor.getString(albumCol) ?: "Unknown album",
                                cursor.getLong(durationCol),
                                cursor.getLong(sizeCol),
                                cursor.getLong(dateCol)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "Music scan failed: ${e.localizedMessage}"
                }
                return@execute
            }

            runOnUiThread {
                localTracks.clear()
                localTracks.addAll(found)
                renderLocalTracks()
                status.text = "Found ${found.size} music tracks on your phone."
            }
        }
    }

    private fun renderLocalTracks() {
        if (!::localResults.isInitialized) return

        val term = if (::localSearch.isInitialized)
            localSearch.text.toString().trim().lowercase() else ""

        val filtered = localTracks.filter {
            it.title.lowercase().contains(term) ||
            it.artist.lowercase().contains(term) ||
            it.album.lowercase().contains(term)
        }

        val sorted = when (sortModes[sortIndex]) {
            "Title A-Z" -> filtered.sortedBy { it.title.lowercase() }
            "Artist A-Z" -> filtered.sortedBy { it.artist.lowercase() }
            "Longest" -> filtered.sortedByDescending { it.duration }
            "Largest" -> filtered.sortedByDescending { it.size }
            else -> filtered.sortedByDescending { it.dateAdded }
        }

        localResults.removeAllViews()

        val count = TextView(this).apply {
            text = "${sorted.size} songs"
            textSize = 12f
            setTextColor(0xFFBFA8D8.toInt())
            setPadding(4, 12, 4, 8)
        }
        localResults.addView(count)

        sorted.take(150).forEach { track ->
            val minutes = track.duration / 60000
            val seconds = (track.duration / 1000) % 60
            val sizeMb = track.size / (1024.0 * 1024.0)

            val item = Button(this).apply {
                text = "${track.title}\n${track.artist} • ${track.album}\n${minutes}:${seconds.toString().padStart(2, '0')} • ${"%.1f".format(sizeMb)} MB"
                isAllCaps = false
                textSize = 12f
                setTextColor(Color.WHITE)
                setOnClickListener {
                    play(track.uri, track.title, track.artist)
                }
            }
            localResults.addView(item)
        }

        if (sorted.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (localTracks.isEmpty())
                    "No music scanned yet. Tap Scan phone music."
                else "No matching songs. Try another search."
                setTextColor(0xFFB8AEC5.toInt())
                setPadding(4, 12, 4, 12)
            }
            localResults.addView(empty)
        }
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


    private fun readSongInfo(uri: Uri): Pair<String, String> {
        var fileName = "Unknown song"

        try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && column >= 0) {
                    fileName = cursor.getString(column)
                        ?.substringBeforeLast(".")
                        ?.takeIf { it.isNotBlank() } ?: fileName
                }
            }
        } catch (_: Exception) { }

        var title = fileName
        var artist = "Unknown artist"
        val retriever = MediaMetadataRetriever()

        try {
            retriever.setDataSource(this, uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fileName
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: artist
        } catch (_: Exception) {
        } finally {
            try { retriever.release() } catch (_: Exception) { }
        }

        return Pair(title, artist)
    }

    private fun play(uri: Uri, title: String, artist: String = "Unknown artist") {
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
                    .setArtist(artist)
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

        currentTrack.text = "♫   $title • $artist"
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
                                setOnClickListener { play(Uri.parse(audio), title, artist) }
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
