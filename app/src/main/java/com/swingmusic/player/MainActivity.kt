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
        val bg = Color.parseColor("#0B0B14")
        val cardColor = Color.parseColor("#171724")
        val accent = Color.parseColor("#8B5CF6")
        val white = Color.parseColor("#F5F3FF")
        val muted = Color.parseColor("#AAA5B8")

        fun dp(value: Int): Int =
            (value * resources.displayMetrics.density).toInt()

        fun rounded(color: Int, radius: Int = 18): GradientDrawable =
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(radius).toFloat()
            }

        fun text(
            value: String,
            size: Float = 15f,
            color: Int = white,
            bold: Boolean = false
        ): TextView = TextView(this).apply {
            this.text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(4), dp(7), dp(4), dp(7))
        }

        fun makeButton(value: String, action: () -> Unit): Button =
            Button(this).apply {
                text = value
                textSize = 13f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = rounded(accent, 14)
                backgroundTintList = null
                setPadding(dp(12), dp(7), dp(12), dp(7))
                setOnClickListener { action() }
            }

        fun makeField(hintText: String): EditText =
            EditText(this).apply {
                hint = hintText
                textSize = 14f
                setTextColor(white)
                setHintTextColor(muted)
                setSingleLine(true)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = rounded(cardColor, 12)
            }

        fun addGap(layout: LinearLayout, height: Int = 12) {
            layout.addView(View(this), LinearLayout.LayoutParams(
                1, dp(height)
            ))
        }

        fun addHeading(layout: LinearLayout, value: String) {
            val heading = text(value, 21f, white, true)
            layout.addView(heading)
            addGap(layout, 5)
        }

        fun addInfoCard(layout: LinearLayout, title: String, message: String) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                background = rounded(cardColor)
            }
            card.addView(text(title, 16f, white, true))
            card.addView(text(message, 13f, muted))
            layout.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addGap(layout)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(15), dp(8), dp(15), dp(5))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(8), dp(5), dp(12))
        }
        val brand = text("♫  SWING MUSIC", 21f, white, true)
        header.addView(brand, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        header.addView(text("MUSIC PLAYER", 10f, muted, true))
        root.addView(header)

        val screenHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(screenHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // These views are used by the existing music functions.
        status = text("Ready to scan your music", 13f, muted)
        clientId = makeField("Jamendo Client ID")
        query = makeField("Search songs or artists")
        streamUrl = makeField("Paste audio stream URL")
        streamName = makeField("Song name")
        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        currentTrack = text("Nothing playing", 13f, white, true)
        localResults = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        localSearch = makeField("Search songs on your phone")
        sortButton = makeButton("Sort: Recently added") {
            sortIndex = (sortIndex + 1) % sortModes.size
            sortButton.text = "Sort: ${sortModes[sortIndex]}"
            renderLocalTracks()
        }

        val pages = linkedMapOf<String, ScrollView>()
        val navButtons = linkedMapOf<String, Button>()
        var navigateTo: (String) -> Unit = {}

        fun makePage(): Pair<ScrollView, LinearLayout> {
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(2), dp(8), dp(2), dp(20))
            }
            val scroll = ScrollView(this).apply {
                setFillViewport(true)
                isVerticalScrollBarEnabled = false
                addView(content)
            }
            return Pair(scroll, content)
        }

        // HOME PAGE
        run {
            val (page, content) = makePage()
            pages["Home"] = page

            content.addView(text("YOUR MUSIC. YOUR WORLD.", 11f, accent, true))
            addHeading(content, "Welcome to Swing Music")
            addInfoCard(
                content,
                "Your music space",
                "Listen to music stored on your phone or explore available online tracks."
            )

            content.addView(makeButton("Explore Online Music") {
                navigateTo("Online")
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ))
            addGap(content)

            content.addView(makeButton("Play Offline Music") {
                navigateTo("Offline")
                ensureAudioPermission()
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ))
            addGap(content, 22)

            addHeading(content, "Discover Swing Music")
            addInfoCard(
                content,
                "Offline music",
                "Find and play audio files saved on your device."
            )
            addInfoCard(
                content,
                "Online music",
                "Search the currently connected Jamendo music catalogue."
            )
            addInfoCard(
                content,
                "Your library",
                "Your saved favourites, playlists and downloads will be developed in the next stages."
            )
        }

        // ONLINE PAGE
        run {
            val (page, content) = makePage()
            pages["Online"] = page

            addHeading(content, "Online Music")
            content.addView(text(
                "Search and stream music available through Jamendo.",
                13f, muted
            ))
            addGap(content)
            content.addView(clientId, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ))
            addGap(content)
            content.addView(query, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ))
            addGap(content)
            content.addView(makeButton("Search Jamendo") {
                searchJamendo()
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ))
            addGap(content, 16)
            content.addView(text("SEARCH RESULTS", 12f, accent, true))
            content.addView(results)

            addGap(content, 22)
            addHeading(content, "Play from a link")
            content.addView(text(
                "Paste a direct audio stream URL that you are allowed to access.",
                12f, muted
            ))
            addGap(content)
            content.addView(streamName, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ))
            addGap(content)
            content.addView(streamUrl, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ))
            addGap(content)
            content.addView(makeButton("Play stream") {
                val url = streamUrl.text.toString().trim()
                if (url.startsWith("https://") || url.startsWith("http://")) {
                    try {
                        val name = streamName.text.toString().trim()
                            .ifBlank { "Online stream" }
                        controller?.setMediaItem(MediaItem.fromUri(url))
                        controller?.prepare()
                        controller?.play()
                        currentTrack.text = name
                    } catch (e: Exception) {
                        Toast.makeText(
                            this, "Could not play this stream",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } else {
                    Toast.makeText(
                        this, "Enter a valid audio URL",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ))
        }

        // OFFLINE PAGE
        run {
            val (page, content) = makePage()
            pages["Offline"] = page

            addHeading(content, "Offline Music")
            content.addView(text(
                "Play audio files stored on your phone.",
                13f, muted
            ))
            addGap(content)
            content.addView(status)
            addGap(content)
            content.addView(makeButton("Scan phone for music") {
                ensureAudioPermission()
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ))
            addGap(content)
            content.addView(localSearch, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ))
            localSearch.addTextChangedListener(object :
                android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int, after: Int
                ) {}
                override fun onTextChanged(
                    s: CharSequence?, start: Int, before: Int, count: Int
                ) {
                    renderLocalTracks()
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
            addGap(content)
            content.addView(sortButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(45)
            ))
            addGap(content, 14)
            content.addView(text("SONGS ON YOUR DEVICE", 12f, accent, true))
            content.addView(localResults)
        }

        // LIBRARY PAGE
        run {
            val (page, content) = makePage()
            pages["Library"] = page

            addHeading(content, "Your Library")
            content.addView(text(
                "Your personal music collection.",
                13f, muted
            ))
            addGap(content, 15)
            addInfoCard(
                content,
                "♥  Favourites",
                "A proper saved-favourites feature is planned. Songs will need to remain saved after closing the app."
            )
            addInfoCard(
                content,
                "♫  Playlists",
                "Create and manage your own playlists in a future update."
            )
            addInfoCard(
                content,
                "↓  Downloads",
                "Offline downloads are not enabled yet. We will add this only for music that is licensed for downloading."
            )
            addInfoCard(
                content,
                "On your phone",
                "Your existing phone music is available from the Offline page."
            )
        }

        // PREMIUM PAGE
        run {
            val (page, content) = makePage()
            pages["Premium"] = page

            content.addView(text("SWING MUSIC PLUS", 11f, Color.parseColor("#E9C46A"), true))
            addHeading(content, "Premium")
            addInfoCard(
                content,
                "More ways to enjoy music",
                "Premium features are planned, including eligible offline downloads and additional player features."
            )
            addInfoCard(
                content,
                "Free online listening",
                "Online tracks available in the catalogue can be streamed without purchasing a subscription."
            )
            addInfoCard(
                content,
                "Coming soon",
                "Subscriptions and payments are not active yet. We will add secure billing after the features and licensing are ready."
            )
        }

        // MINI PLAYER — stays visible on every page.
        val miniPlayer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(7), dp(8), dp(7))
            background = rounded(cardColor, 16)
        }
        val trackColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        trackColumn.addView(currentTrack)
        trackColumn.addView(text("SWING MUSIC PLAYER", 9f, muted))
        miniPlayer.addView(trackColumn, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))

        val playPause = Button(this).apply {
            text = "Play"
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(accent, 14)
            backgroundTintList = null
        }
        playPause.setOnClickListener {
            val player = controller
            if (player != null) {
                if (player.isPlaying) {
                    player.pause()
                    playPause.text = "Play"
                } else {
                    player.play()
                    playPause.text = "Pause"
                }
            } else {
                Toast.makeText(this, "Player is connecting", Toast.LENGTH_SHORT).show()
            }
        }
        miniPlayer.addView(playPause, LinearLayout.LayoutParams(
            dp(75), dp(43)
        ))
        miniPlayer.addView(makeButton("Next") {
            controller?.seekToNextMediaItem()
        }, LinearLayout.LayoutParams(dp(70), dp(43)))

        root.addView(miniPlayer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(62)
        ))
        addGap(root, 7)

        // BOTTOM NAVIGATION
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(4))
        }

        val navNames = listOf("Home", "Online", "Offline", "Library", "Premium")
        navNames.forEach { name ->
            val navButton = Button(this).apply {
                text = name
                textSize = 10f
                isAllCaps = false
                setTextColor(muted)
                background = rounded(bg, 12)
                backgroundTintList = null
                setPadding(dp(2), dp(5), dp(2), dp(5))
                setOnClickListener { navigateTo(name) }
            }
            navButtons[name] = navButton
            nav.addView(navButton, LinearLayout.LayoutParams(
                0, dp(48), 1f
            ))
        }

        navigateTo = { name ->
            val selectedPage = pages[name]
            if (selectedPage != null) {
                screenHost.removeAllViews()
                screenHost.addView(selectedPage, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.MATCH_PARENT
                ))
                navButtons.forEach { (pageName, navButton) ->
                    val selected = pageName == name
                    navButton.setTextColor(if (selected) accent else muted)
                    navButton.background = rounded(
                        if (selected) cardColor else bg, 12
                    )
                }
            }
        }

        root.addView(nav)
        setContentView(root)
        navigateTo("Home")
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

        try {
            val item = MediaItem.Builder()
                .setUri(uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(artist)
                        .build()
                )
                .build()

            val nextIndex = player.mediaItemCount
            player.addMediaItem(item)
            player.seekTo(nextIndex, 0)
            player.prepare()
            player.play()

            currentTrack.text = "♫   $title • $artist"
            status.text = "Now playing: $title"
        } catch (e: Exception) {
            status.text = "Playback failed: ${e.localizedMessage}"
            toast("Could not play this song")
        }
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
