package com.example

import android.annotation.SuppressLint
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

// Representation of Recommended YouTube track presets
data class PresetTrack(val id: String, val title: String, val author: String)

// Core State and Navigation/Playback Logic Model
class PlayerViewModel(application: android.app.Application) : androidx.lifecycle.AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val repository = PlaylistRepository(database.playlistDao())

    val videoId = MutableStateFlow("jfKfPfyJRdk") // Default relaxed Lo-fi track
    val isPlaying = MutableStateFlow(false)
    val currentTime = MutableStateFlow(0.0) // In seconds
    val duration = MutableStateFlow(180.0) // In seconds, dynamic default
    val trackTitle = MutableStateFlow("ألحان هادئة للاسترخاء والتركيز")
    val trackAuthor = MutableStateFlow("ريمكس لوفاي")
    
    // Commands to trigger Javascript executions
    val seekSeconds = MutableStateFlow<Double?>(null)
    val volume = MutableStateFlow(100f) // 0 to 100
    val isMuted = MutableStateFlow(false)
    val savedVolume = MutableStateFlow(100f)
    val isLooping = MutableStateFlow(false)
    val searchInput = MutableStateFlow("")

    // Audio Only pure mode configuration
    val isAudioOnlyMode = MutableStateFlow(false)

    // Playlists persistence subscriptions
    val allPlaylists = repository.allPlaylists.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val selectedPlaylistId = MutableStateFlow<Long?>(null)
    val playlistTracks = MutableStateFlow<List<PlaylistTrack>>(emptyList())

    private var tracksCollectJob: kotlinx.coroutines.Job? = null

    fun selectPlaylist(playlistId: Long?) {
        selectedPlaylistId.value = playlistId
        tracksCollectJob?.cancel()
        if (playlistId != null) {
            tracksCollectJob = viewModelScope.launch {
                repository.getTracksForPlaylist(playlistId).collect {
                    playlistTracks.value = it
                }
            }
        } else {
            playlistTracks.value = emptyList()
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            if (name.isNotBlank()) {
                repository.insertPlaylist(Playlist(name = name.trim()))
            }
        }
    }

    fun deletePlaylist(playlist: Playlist) {
        viewModelScope.launch {
            if (selectedPlaylistId.value == playlist.id) {
                selectPlaylist(null)
            }
            repository.deletePlaylist(playlist)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, youtubeId: String, title: String, author: String) {
        viewModelScope.launch {
            repository.insertTrack(
                PlaylistTrack(
                    playlistId = playlistId,
                    youtubeId = youtubeId,
                    title = title,
                    author = author
                )
            )
        }
    }

    fun removeTrackFromPlaylist(track: PlaylistTrack) {
        viewModelScope.launch {
            repository.deleteTrack(track)
        }
    }

    // Collection of high-quality premium Arabic lo-fi tracks to prevent empty/dead end experience
    val presets = listOf(
        PresetTrack("jfKfPfyJRdk", "موسيقى لو فاي ريمكس - سفر وهدوء مريح", "ريمكس لوفاي"),
        PresetTrack("5qap5aO4i9A", "ألحان البيانو لمنتصف الليل - هدوء تام", "عازف الليل"),
        PresetTrack("DWvZIF-y7pg", "أغاني استرخاء وتركيز فائق للدراسة", "طاقة إيجابية"),
        PresetTrack("K5Ld79F_8-8", "جيتار قهوة الصباح - صفاء ونقاء الذهن", "نسمات دافئة")
    )

    fun playTrack(id: String, title: String = "جاري التحميل...", author: String = "أنغام ريمكس") {
        videoId.value = id
        trackTitle.value = title
        trackAuthor.value = author
        isPlaying.value = true
        currentTime.value = 0.0
        duration.value = 180.0 // reset to placeholder until loaded
    }

    fun togglePlay() {
        isPlaying.value = !isPlaying.value
    }

    fun playNext() {
        val activePlaylistTracks = playlistTracks.value
        if (selectedPlaylistId.value != null && activePlaylistTracks.isNotEmpty()) {
            val currentIdx = activePlaylistTracks.indexOfFirst { it.youtubeId == videoId.value }
            val nextIdx = if (currentIdx != -1) (currentIdx + 1) % activePlaylistTracks.size else 0
            val nextTrack = activePlaylistTracks[nextIdx]
            playTrack(nextTrack.youtubeId, nextTrack.title, nextTrack.author)
        } else {
            val currentIdx = presets.indexOfFirst { it.id == videoId.value }
            if (currentIdx != -1) {
                val nextIdx = (currentIdx + 1) % presets.size
                val nextTrack = presets[nextIdx]
                playTrack(nextTrack.id, nextTrack.title, nextTrack.author)
            } else {
                val track = presets.first()
                playTrack(track.id, track.title, track.author)
            }
        }
    }

    fun playPrevious() {
        val activePlaylistTracks = playlistTracks.value
        if (selectedPlaylistId.value != null && activePlaylistTracks.isNotEmpty()) {
            val currentIdx = activePlaylistTracks.indexOfFirst { it.youtubeId == videoId.value }
            val prevIdx = if (currentIdx != -1) {
                if (currentIdx - 1 < 0) activePlaylistTracks.size - 1 else currentIdx - 1
            } else {
                activePlaylistTracks.size - 1
            }
            val prevTrack = activePlaylistTracks[prevIdx]
            playTrack(prevTrack.youtubeId, prevTrack.title, prevTrack.author)
        } else {
            val currentIdx = presets.indexOfFirst { it.id == videoId.value }
            if (currentIdx != -1) {
                val prevIdx = if (currentIdx - 1 < 0) presets.size - 1 else currentIdx - 1
                val prevTrack = presets[prevIdx]
                playTrack(prevTrack.id, prevTrack.title, prevTrack.author)
            } else {
                val track = presets.last()
                playTrack(track.id, track.title, track.author)
            }
        }
    }

    fun toggleMute() {
        if (isMuted.value) {
            isMuted.value = false
            volume.value = if (savedVolume.value == 0f) 100f else savedVolume.value
        } else {
            savedVolume.value = volume.value
            volume.value = 0f
            isMuted.value = true
        }
    }

    fun formatTime(seconds: Double): String {
        val totalSecs = seconds.toInt()
        val mins = totalSecs / 60
        val secs = totalSecs % 60
        return String.format("%02d:%02d", mins, secs)
    }

    // Extraction algorithm for YouTube Video ID from any standard or shorthand URL formats
    fun extractYoutubeVideoId(url: String): String? {
        val cleaned = url.trim()
        if (cleaned.length == 11 && !cleaned.contains("/") && !cleaned.contains("?")) {
            return cleaned
        }
        val patterns = listOf(
            Regex("(?i)youtu\\.be/([^?#/]+)"),
            Regex("(?i)youtube\\.com/watch\\?v=([^&#/]*)"),
            Regex("(?i)youtube\\.com/embed/([^?#/]+)"),
            Regex("(?i)youtube\\.com/shorts/([^?#/]+)"),
            Regex("(?i)youtube\\.com/v/([^?#/]+)"),
            Regex("(?i)youtube\\.com/.*?\\?.*?v=([^&#/]*)")
        )
        for (pattern in patterns) {
            val matchResult = pattern.find(cleaned)
            val id = matchResult?.groupValues?.getOrNull(1)
            if (id != null && id.length == 11) {
                return id
            }
        }
        return null
    }
}

class MainActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var mediaSession: MediaSession? = null
    private var playerViewModel: PlayerViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Set system media volume control stream to MUSIC by default
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC

        // Initialize Android Native MediaSession
        setupMediaSession()

        setContent {
            MyApplicationTheme {
                val windowInfo = LocalWindowInfo.current
                val defaultClipboardManager = LocalClipboardManager.current
                val safeClipboardManager = remember(defaultClipboardManager, windowInfo) {
                    object : ClipboardManager {
                        override fun getText(): AnnotatedString? {
                            return if (windowInfo.isWindowFocused) {
                                try {
                                    defaultClipboardManager.getText()
                                } catch (e: Exception) {
                                    null
                                }
                            } else {
                                null
                            }
                        }

                        override fun setText(annotatedString: AnnotatedString) {
                            if (windowInfo.isWindowFocused) {
                                try {
                                    defaultClipboardManager.setText(annotatedString)
                                } catch (e: Exception) {
                                }
                            }
                        }
                    }
                }
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalClipboardManager provides safeClipboardManager
                ) {
                    val viewModel: PlayerViewModel = viewModel()
                    playerViewModel = viewModel
                    
                    // State subscriptions
                    val videoId by viewModel.videoId.collectAsStateWithLifecycle()
                    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
                    val currentTime by viewModel.currentTime.collectAsStateWithLifecycle()
                    val duration by viewModel.duration.collectAsStateWithLifecycle()
                    val trackTitle by viewModel.trackTitle.collectAsStateWithLifecycle()
                    val trackAuthor by viewModel.trackAuthor.collectAsStateWithLifecycle()
                    val seekSeconds by viewModel.seekSeconds.collectAsStateWithLifecycle()
                    val volume by viewModel.volume.collectAsStateWithLifecycle()
                    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
                    val isLooping by viewModel.isLooping.collectAsStateWithLifecycle()
                    val searchInput by viewModel.searchInput.collectAsStateWithLifecycle()
                    val isAudioOnlyMode by viewModel.isAudioOnlyMode.collectAsStateWithLifecycle()
                    val allPlaylists by viewModel.allPlaylists.collectAsStateWithLifecycle()
                    val selectedPlaylistId by viewModel.selectedPlaylistId.collectAsStateWithLifecycle()
                    val playlistTracks by viewModel.playlistTracks.collectAsStateWithLifecycle()

                    // Sync state back to MediaSession for external control sync
                    LaunchedEffect(trackTitle, trackAuthor, videoId) {
                        updateMediaMetadata(trackTitle, trackAuthor, videoId)
                    }

                    LaunchedEffect(isPlaying, currentTime) {
                        updatePlaybackState(isPlaying, currentTime)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0F172A))
                    ) {
                        // Dynamic orbiting glowing colorful background grids (Cosmic Theme)
                        MeshBackground(isAudioOnly = isAudioOnlyMode)

                        // Embedded, completely hidden active WebView player
                        YouTubeHiddenPlayer(
                            videoId = videoId,
                            isPlaying = isPlaying,
                            seekSeconds = seekSeconds,
                            volume = volume,
                            isLooping = isLooping,
                            onProgress = { cur, dur ->
                                viewModel.currentTime.value = cur
                                if (dur > 0) viewModel.duration.value = dur
                            },
                            onTitleAndAuthor = { title, author ->
                                if (title.isNotEmpty()) {
                                    viewModel.trackTitle.value = title
                                    viewModel.trackAuthor.value = if (author.isEmpty()) "يوتيوب" else author
                                }
                            },
                            onStateChanged = { state ->
                                // YT API: 1 = playing, 2 = paused, 0 = ended, 3 = buffering
                                if (state == 1) {
                                    viewModel.isPlaying.value = true
                                } else if (state == 2) {
                                    viewModel.isPlaying.value = false
                                } else if (state == 0) { // ended
                                    if (isLooping) {
                                        // Seek to 0 and play again
                                        viewModel.seekSeconds.value = 0.0
                                    } else {
                                        viewModel.isPlaying.value = false
                                        viewModel.playNext()
                                    }
                                }
                            },
                            onWebViewCreated = { wv ->
                                webView = wv
                            }
                        )

                        // Glassmorphic Screen Content wrapped in Scaffold
                        Scaffold(
                            containerColor = Color.Transparent,
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(WindowInsets.safeDrawing)
                        ) { innerPadding ->
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                                    .padding(horizontal = 24.dp)
                                    .verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                // 1. App Header Layout
                                Spacer(modifier = Modifier.height(16.dp))
                                HeaderSection(
                                    isAudioOnlyMode = isAudioOnlyMode,
                                    onAudioOnlyToggle = { viewModel.isAudioOnlyMode.value = it }
                                )

                                // 2. Central Glassmorphic Music Player Card
                                Spacer(modifier = Modifier.height(16.dp))
                                GlassPlayerCard(
                                    videoId = videoId,
                                    isPlaying = isPlaying,
                                    currentTime = currentTime,
                                    duration = duration,
                                    trackTitle = trackTitle,
                                    trackAuthor = trackAuthor,
                                    volume = volume,
                                    isMuted = isMuted,
                                    isLooping = isLooping,
                                    isAudioOnlyMode = isAudioOnlyMode,
                                    onPlayPauseToggle = { viewModel.togglePlay() },
                                    onSeek = { percentage ->
                                        val targetSeconds = percentage * duration
                                        viewModel.currentTime.value = targetSeconds
                                        viewModel.seekSeconds.value = targetSeconds
                                    },
                                    onSkipNext = { viewModel.playNext() },
                                    onSkipPrevious = { viewModel.playPrevious() },
                                    onMuteToggle = { viewModel.toggleMute() },
                                    onLoopToggle = { viewModel.isLooping.value = !isLooping },
                                    onVolumeChange = { vol ->
                                        viewModel.volume.value = vol
                                        viewModel.isMuted.value = (vol == 0f)
                                    }
                                )

                                // 2.5 Custom Playlists Manager Module
                                Spacer(modifier = Modifier.height(20.dp))
                                PlaylistsSection(
                                    allPlaylists = allPlaylists,
                                    selectedPlaylistId = selectedPlaylistId,
                                    playlistTracks = playlistTracks,
                                    currentTrackId = videoId,
                                    currentTrackTitle = trackTitle,
                                    currentTrackAuthor = trackAuthor,
                                    onPlaylistSelect = { viewModel.selectPlaylist(it) },
                                    onPlaylistCreate = { viewModel.createPlaylist(it) },
                                    onPlaylistDelete = { viewModel.deletePlaylist(it) },
                                    onAddCurrentTrack = { viewModel.addTrackToPlaylist(it, videoId, trackTitle, trackAuthor) },
                                    onTrackSelect = { viewModel.playTrack(it.youtubeId, it.title, it.author) },
                                    onTrackRemove = { viewModel.removeTrackFromPlaylist(it) }
                                )

                                // 3. Recommendations Row & Smart URL Input Card at the bottom
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 24.dp, bottom = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    PresetsSection(
                                        presets = viewModel.presets,
                                        currentVideoId = videoId,
                                        onPresetClick = { track ->
                                            viewModel.playTrack(track.id, track.title, track.author)
                                        }
                                    )

                                    Spacer(modifier = Modifier.height(20.dp))

                                    InputSection(
                                        searchInput = searchInput,
                                        onSearchValueChange = { viewModel.searchInput.value = it },
                                        onPlayUrlSubmit = {
                                            val extractedId = viewModel.extractYoutubeVideoId(searchInput)
                                            if (extractedId != null) {
                                                viewModel.playTrack(extractedId, "جاري جلب تفاصيل الأغنية...", "تحميل الرابط")
                                                viewModel.searchInput.value = ""
                                            }
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun setupMediaSession() {
        mediaSession = MediaSession(this, "RemixAudioSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    super.onPlay()
                    runOnUiThread {
                        val activeViewModel = playerViewModel
                        if (activeViewModel != null) {
                            activeViewModel.isPlaying.value = true
                        } else {
                            webView?.evaluateJavascript("playVideo();", null)
                        }
                    }
                }

                override fun onPause() {
                    super.onPause()
                    runOnUiThread {
                        val activeViewModel = playerViewModel
                        if (activeViewModel != null) {
                            activeViewModel.isPlaying.value = false
                        } else {
                            webView?.evaluateJavascript("pauseVideo();", null)
                        }
                    }
                }

                override fun onSkipToNext() {
                    super.onSkipToNext()
                    runOnUiThread {
                        playerViewModel?.playNext()
                    }
                }

                override fun onSkipToPrevious() {
                    super.onSkipToPrevious()
                    runOnUiThread {
                        playerViewModel?.playPrevious()
                    }
                }

                override fun onSeekTo(pos: Long) {
                    super.onSeekTo(pos)
                    runOnUiThread {
                        val seconds = pos / 1000.0
                        playerViewModel?.currentTime?.value = seconds
                        playerViewModel?.seekSeconds?.value = seconds
                    }
                }
            })
            isActive = true
        }
    }

    private fun updateMediaMetadata(title: String, artist: String, videoId: String) {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "Remix Youtube Channel")
            .putString(MediaMetadata.METADATA_KEY_ART_URI, "https://img.youtube.com/vi/$videoId/hqdefault.jpg")
            .build()
        mediaSession?.setMetadata(metadata)
    }

    private fun updatePlaybackState(isPlaying: Boolean, currentTimeSeconds: Double) {
        val playbackState = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or
                PlaybackState.ACTION_PAUSE or
                PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SEEK_TO
            )
            .setState(
                if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                (currentTimeSeconds * 1000).toLong(),
                1.0f
            )
            .build()
        mediaSession?.setPlaybackState(playbackState)
    }

    override fun onDestroy() {
        mediaSession?.release()
        webView?.destroy()
        super.onDestroy()
    }
}

// ---------------------- COMPOSABLE UI WIDGETS ----------------------

@Composable
fun HeaderSection(
    isAudioOnlyMode: Boolean,
    onAudioOnlyToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFFEC4899), Color(0xFFA855F7))
                        )
                    )
                    .border(
                        1.dp,
                        Color(0x80FFFFFF),
                        RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "شعار ريمكس",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = "REMIX",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 2.sp,
                    color = Color.White,
                    fontFamily = FontFamily.SansSerif
                )
                Text(
                    text = "أنغام اليوتيوب",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFF472B6)
                )
            }
        }

        // Beautiful glassmorphic interactive audio-only toggle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (isAudioOnlyMode) Color(0x33EC4899) else Color(0x1AFFFFFF))
                .border(
                    1.dp,
                    if (isAudioOnlyMode) Color(0xFFEC4899) else Color(0x1AFFFFFF),
                    RoundedCornerShape(14.dp)
                )
                .clickable { onAudioOnlyToggle(!isAudioOnlyMode) }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = if (isAudioOnlyMode) Icons.Rounded.Headphones else Icons.Rounded.Headset,
                contentDescription = "استماع نقي واقتصادي",
                tint = if (isAudioOnlyMode) Color.White else Color(0xFFD0BCFF),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "استماع فقط",
                color = if (isAudioOnlyMode) Color.White else Color(0xFF94A3B8),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(4.dp))
            Switch(
                checked = isAudioOnlyMode,
                onCheckedChange = onAudioOnlyToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFFEC4899),
                    checkedTrackColor = Color(0x33EC4899),
                    uncheckedThumbColor = Color(0xFF94A3B8),
                    uncheckedTrackColor = Color(0x1AFFFFFF)
                ),
                modifier = Modifier.scale(0.75f)
            )
        }
    }
}

@Composable
fun GlassPlayerCard(
    videoId: String,
    isPlaying: Boolean,
    currentTime: Double,
    duration: Double,
    trackTitle: String,
    trackAuthor: String,
    volume: Float,
    isMuted: Boolean,
    isLooping: Boolean,
    isAudioOnlyMode: Boolean,
    onPlayPauseToggle: () -> Unit,
    onSeek: (Float) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onMuteToggle: () -> Unit,
    onLoopToggle: () -> Unit,
    onVolumeChange: (Float) -> Unit
) {
    // Dynamic floating album art rotation animation (disabled in Audio Only Mode)
    val infiniteTransition = rememberInfiniteTransition(label = "musicDisk")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )

    val currentRotation = if (isPlaying && !isAudioOnlyMode) rotation else 0f

    // Glassmorphic main panel boundary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 24.dp,
                shape = RoundedCornerShape(36.dp),
                clip = false,
                ambientColor = Color(0xFFEC4899),
                spotColor = Color(0xFFA855F7)
            )
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0x2E1E293B), // Translucent slate
                        Color(0x1F0F172A)
                    )
                ),
                shape = RoundedCornerShape(36.dp)
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0x40FFFFFF), // subtle glow edges
                        Color(0x0AFFFFFF)
                    )
                ),
                shape = RoundedCornerShape(36.dp)
            )
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isAudioOnlyMode) {
                // High-performance static indicator for Audio-Only Mode to save memory, bandwidth, and battery
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .shadow(16.dp, CircleShape)
                        .border(3.dp, Color(0x33FFFFFF), CircleShape)
                        .border(
                            width = 8.dp,
                            brush = Brush.sweepGradient(
                                colors = listOf(
                                    Color(0xFFEC4899),
                                    Color(0xFFA855F7),
                                    Color(0xFF3B82F6),
                                    Color(0xFFEC4899)
                                )
                            ),
                            shape = CircleShape
                        )
                        .clip(CircleShape)
                        .background(Color(0xFF0F172A)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = "وضع الاستماع فقط نشط",
                            tint = Color(0xFFA855F7),
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "وضع الاستماع فقط",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "توفير الموارد والأداء نقي",
                            color = Color(0xFFF472B6),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
                // High-Resolution Cover representation (using YouTube URL)
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .graphicsLayer { rotationZ = currentRotation }
                        .shadow(16.dp, CircleShape)
                        .border(3.dp, Color(0x33FFFFFF), CircleShape)
                        .border(
                            width = 8.dp,
                            brush = Brush.sweepGradient(
                                colors = listOf(
                                    Color(0xFFEC4899),
                                    Color(0xFFA855F7),
                                    Color(0xFF3B82F6),
                                    Color(0xFFEC4899)
                                )
                            ),
                            shape = CircleShape
                        )
                        .clip(CircleShape)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = "https://img.youtube.com/vi/$videoId/hqdefault.jpg",
                        contentDescription = "غلاف الفيديو من يوتيوب",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    
                    // Overlay center disc circle
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xE60F172A))
                            .border(1.5.dp, Color(0x33FFFFFF), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = Color(0xFFF472B6),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Video / Music Title
            Text(
                text = trackTitle,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag("track_title")
            )

            // Author / Channel
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = trackAuthor,
                color = Color(0xFF94A3B8),
                fontSize = 13.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Duration and Seek Slider Row
            val progressVal = if (duration > 0) (currentTime / duration).toFloat().coerceIn(0f, 1f) else 0f
            
            Slider(
                value = progressVal,
                onValueChange = { onSeek(it) },
                colors = SliderDefaults.colors(
                    activeTrackColor = Color(0xFFEC4899),
                    inactiveTrackColor = Color(0x33FFFFFF),
                    thumbColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .testTag("seek_slider")
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Formatting time display helpers
                val timeMins = (currentTime.toInt() / 60)
                val timeSecs = (currentTime.toInt() % 60)
                val totalMins = (duration.toInt() / 60)
                val totalSecs = (duration.toInt() % 60)

                Text(
                    text = String.format("%02d:%02d", timeMins, timeSecs),
                    color = Color(0xFF64748B),
                    fontSize = 11.sp
                )
                Text(
                    text = String.format("%02d:%02d", totalMins, totalSecs),
                    color = Color(0xFF64748B),
                    fontSize = 11.sp
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Core Music Player Playback Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Trigger repeat loop button
                IconButton(
                    onClick = onLoopToggle,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Loop,
                        contentDescription = "تكرار اللحن",
                        tint = if (isLooping) Color(0xFFEC4899) else Color(0xFF475569),
                        modifier = Modifier.size(22.dp)
                    )
                }

                // Previous
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "السابق",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // GIGANTIC GLOWING PLAY/PAUSE Button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(Color(0xFFEC4899), Color(0xFFA855F7))
                            )
                        )
                        .clickable { onPlayPauseToggle() }
                        .testTag("play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل الاستماع",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                }

                // Next
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "التالي",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Mute and speaker volume rocker
                IconButton(
                    onClick = onMuteToggle,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (isMuted || volume == 0f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                        contentDescription = "كتم الصوت",
                        tint = if (isMuted || volume == 0f) Color(0xFFEF4444) else Color(0xFF64748B),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Precise Volume Control Slider Inside Glass Card
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.VolumeDown,
                    contentDescription = null,
                    tint = Color(0xFF64748B),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Slider(
                    value = volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        activeTrackColor = Color(0xFFA855F7),
                        inactiveTrackColor = Color(0x1F94A3B8),
                        thumbColor = Color(0xFFD0BCFF)
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Icon(
                    imageVector = Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = Color(0xFFD0BCFF),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun PresetsSection(
    presets: List<PresetTrack>,
    currentVideoId: String,
    onPresetClick: (PresetTrack) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color(0xFFF472B6),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "مقتراحات استماع مميزة (Lo-Fi)",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
        
        Spacer(modifier = Modifier.height(12.dp))

        // Horizontally scrolling presets
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(presets) { track ->
                val isActive = track.id == currentVideoId
                
                Box(
                    modifier = Modifier
                        .width(160.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (isActive) Color(0x3BEC4899) else Color(0x1AFFFFFF)
                        )
                        .border(
                            1.dp,
                            if (isActive) Color(0xFFEC4899) else Color(0x1FFFFFFF),
                            RoundedCornerShape(20.dp)
                        )
                        .clickable { onPresetClick(track) }
                        .padding(12.dp)
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                        ) {
                            AsyncImage(
                                model = "https://img.youtube.com/vi/${track.id}/hqdefault.jpg",
                                contentDescription = track.title,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            
                            if (isActive) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0x66000000)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VolumeUp,
                                        contentDescription = "تعمل حالياً",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = track.title,
                            color = if (isActive) Color.White else Color(0xFFCBD5E1),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        
                        Text(
                            text = track.author,
                            color = Color(0xFF64748B),
                            fontSize = 10.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun InputSection(
    searchInput: String,
    onSearchValueChange: (String) -> Unit,
    onPlayUrlSubmit: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0x1F1E293B), RoundedCornerShape(26.dp))
            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(26.dp))
            .padding(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = Color(0xFFA855F7),
                modifier = Modifier
                    .padding(start = 12.dp, end = 8.dp)
                    .size(24.dp)
            )

            // Input field
            OutlinedTextField(
                value = searchInput,
                onValueChange = onSearchValueChange,
                placeholder = {
                    Text(
                        text = "ألصق رابط يوتيوب أو مُعرِّف الفيديو هنا...",
                        color = Color(0xFF64748B),
                        fontSize = 12.sp
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (searchInput.isNotEmpty()) onPlayUrlSubmit() }
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("url_input_field")
            )

            if (searchInput.isNotEmpty()) {
                IconButton(
                    onClick = { onSearchValueChange("") },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = "تفريغ النص",
                        tint = Color(0xFF64748B),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Giga Active Play Trigger button
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFFEC4899), Color(0xFFA855F7))
                        )
                    )
                    .clickable { if (searchInput.isNotEmpty()) onPlayUrlSubmit() }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "تشغيل",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

// Custom-animated planetary orbit radial mesh gradients (optimized for resource-saving in Audio-Only Mode)
@Composable
fun MeshBackground(isAudioOnly: Boolean = false) {
    if (isAudioOnly) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = Color(0xFF0F172A)) // Underlay Deep slate dark color
            
            val w = size.width
            val h = size.height
            
            // Stationary subtle ambiance instead of animating orbits
            val cx1 = w * 0.75f
            val cy1 = h * 0.25f
            val radius1 = (w * 0.65f) * 1.0f
            
            val cx2 = w * 0.25f
            val cy2 = h * 0.75f
            val radius2 = (w * 0.70f) * 1.0f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x1EA855F7), // slightly dimmer purple
                        Color(0x05A855F7),
                        Color.Transparent
                    ),
                    center = Offset(cx1, cy1),
                    radius = radius1
                ),
                radius = radius1,
                center = Offset(cx1, cy1)
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x18EC4899), // slightly dimmer pink
                        Color(0x03EC4899),
                        Color.Transparent
                    ),
                    center = Offset(cx2, cy2),
                    radius = radius2
                ),
                radius = radius2,
                center = Offset(cx2, cy2)
            )
        }
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "mesh")
    
    val angle1 = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = Math.PI.toFloat() * 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit1"
    )
    
    val angle2 = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = Math.PI.toFloat() * -2f,
        animationSpec = infiniteRepeatable(
            animation = tween(26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit2"
    )
    
    val pulseScale = infiniteTransition.animateFloat(
        initialValue = 0.9f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(7000, easing = SineIntensityEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(color = Color(0xFF0F172A)) // Underlay Deep slate dark color
        
        val w = size.width
        val h = size.height
        
        // Sphere 1 (Dynamic shifting Purple)
        val cx1 = w * 0.75f + (w * 0.12f) * cos(angle1.value)
        val cy1 = h * 0.25f + (h * 0.12f) * sin(angle1.value)
        val radius1 = (w * 0.65f) * pulseScale.value
        
        // Sphere 2 (Dynamic shifting Pink)
        val cx2 = w * 0.25f + (w * 0.12f) * cos(angle2.value)
        val cy2 = h * 0.75f + (h * 0.12f) * sin(angle2.value)
        val radius2 = (w * 0.70f) * pulseScale.value

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x28A855F7), // 16% opacity purple glow
                    Color(0x0BA855F7),
                    Color.Transparent
                ),
                center = Offset(cx1, cy1),
                radius = radius1
            ),
            radius = radius1,
            center = Offset(cx1, cy1)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0x24EC4899), // 14% opacity pink glow
                    Color(0x07EC4899),
                    Color.Transparent
                ),
                center = Offset(cx2, cy2),
                radius = radius2
            ),
            radius = radius2,
            center = Offset(cx2, cy2)
        )
    }
}

val SineIntensityEasing = Easing { fraction ->
    sin(fraction * Math.PI / 2).toFloat()
}

// Custom local playlists component, backed by ROOM Database
@Composable
fun PlaylistsSection(
    allPlaylists: List<Playlist>,
    selectedPlaylistId: Long?,
    playlistTracks: List<PlaylistTrack>,
    currentTrackId: String,
    currentTrackTitle: String,
    currentTrackAuthor: String,
    onPlaylistSelect: (Long?) -> Unit,
    onPlaylistCreate: (String) -> Unit,
    onPlaylistDelete: (Playlist) -> Unit,
    onAddCurrentTrack: (Long) -> Unit,
    onTrackSelect: (PlaylistTrack) -> Unit,
    onTrackRemove: (PlaylistTrack) -> Unit
) {
    var showCreateRow by remember { mutableStateOf(false) }
    var playlistNameInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0x1F1E293B))
            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(24.dp))
            .padding(16.dp)
            .testTag("playlists_section")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = Color(0xFFA855F7),
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "قوائم التشغيل الخاصة بك",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            IconButton(
                onClick = { showCreateRow = !showCreateRow },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color(0x1AFFFFFF)
                ),
                modifier = Modifier.size(36.dp).testTag("create_playlist_fab")
            ) {
                Icon(
                    imageVector = if (showCreateRow) Icons.Rounded.Close else Icons.Rounded.Add,
                    contentDescription = "إنشاء قائمة تشغيل",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        AnimatedVisibility(visible = showCreateRow) {
            Column {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = playlistNameInput,
                        onValueChange = { playlistNameInput = it },
                        placeholder = { Text("اسم قائمة التشغيل الجديدة...", color = Color.White.copy(alpha = 0.4f), fontSize = 12.sp) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFFEC4899),
                            unfocusedBorderColor = Color(0x33FFFFFF)
                        ),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("playlist_name_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (playlistNameInput.isNotBlank()) {
                                onPlaylistCreate(playlistNameInput)
                                playlistNameInput = ""
                                showCreateRow = false
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFEC4899)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(52.dp).testTag("save_playlist_button")
                    ) {
                        Text("حفظ", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (allPlaylists.isEmpty()) {
            Text(
                text = "لا توجد قوائم تشغيل حالياً. أضف قائمة جديدة للبدء!",
                color = Color.White.copy(alpha = 0.4f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            )
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth().testTag("playlists_carousel"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Option to play standard streams
                item {
                    val isPresetsActive = (selectedPlaylistId == null)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isPresetsActive) Color(0x4DE54090) else Color(0x1F0F172A))
                            .border(
                                1.dp,
                                if (isPresetsActive) Color(0xFFEC4899) else Color(0x1AFFFFFF),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { onPlaylistSelect(null) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("recommendations_playlist_tab")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Stars,
                                contentDescription = null,
                                tint = if (isPresetsActive) Color.White else Color(0xFF94A3B8),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "الترشيحات العامة",
                                color = if (isPresetsActive) Color.White else Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                items(allPlaylists) { playlist ->
                    val isActive = (selectedPlaylistId == playlist.id)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (isActive) Color(0x4D9A33FF) else Color(0x1F0F172A))
                            .border(
                                1.dp,
                                if (isActive) Color(0xFFA855F7) else Color(0x1AFFFFFF),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable { onPlaylistSelect(playlist.id) }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("playlist_tab_${playlist.id}")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = playlist.name,
                                color = if (isActive) Color.White else Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            IconButton(
                                onClick = { onPlaylistDelete(playlist) },
                                modifier = Modifier.size(20.dp).testTag("delete_playlist_${playlist.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "حذف القائمة",
                                    tint = if (isActive) Color.White.copy(alpha = 0.8f) else Color(0xFFEF4444).copy(alpha = 0.8f),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // If a playlist is selected, show its internal tracks
        if (selectedPlaylistId != null) {
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "الأغاني داخل هذه القائمة:",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )

                // Add Current playing video button to this playlist
                val alreadyAdded = playlistTracks.any { it.youtubeId == currentTrackId }
                if (!alreadyAdded) {
                    TextButton(
                        onClick = { onAddCurrentTrack(selectedPlaylistId) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("add_current_track_to_playlist")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistAdd,
                            contentDescription = null,
                            tint = Color(0xFFEC4899),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "إضافة الأغنية الحالية",
                            color = Color(0xFFEC4899),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    Text(
                        text = "مضافة بالفعل ✓",
                        color = Color(0xFF10B981),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (playlistTracks.isEmpty()) {
                Text(
                    text = "هذه القائمة فارغة حالياً. أضف الأغنية الحالية إليها بالضغط على الزر بالأعلى!",
                    color = Color.White.copy(alpha = 0.4f),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    playlistTracks.forEach { track ->
                        val isPlayingThis = (currentTrackId == track.youtubeId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isPlayingThis) Color(0x1F3B82F6) else Color(0x0AFFFFFF))
                                .border(
                                    1.dp,
                                    if (isPlayingThis) Color(0x333B82F6) else Color.Transparent,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { onTrackSelect(track) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("playlist_track_${track.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isPlayingThis) Icons.Rounded.PlayArrow else Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (isPlayingThis) Color(0xFFEC4899) else Color.White.copy(alpha = 0.5f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    color = if (isPlayingThis) Color(0xFFF472B6) else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.author,
                                    color = Color.White.copy(alpha = 0.4f),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onTrackRemove(track) },
                                modifier = Modifier.size(28.dp).testTag("remove_track_${track.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RemoveCircleOutline,
                                    contentDescription = "حذف الأغنية من القائمة",
                                    tint = Color(0xFFEF4444).copy(alpha = 0.8f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}



@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeHiddenPlayer(
    videoId: String,
    isPlaying: Boolean,
    seekSeconds: Double?,
    volume: Float,
    isLooping: Boolean,
    onProgress: (Double, Double) -> Unit,
    onTitleAndAuthor: (String, String) -> Unit,
    onStateChanged: (Int) -> Unit,
    onWebViewCreated: (WebView) -> Unit
) {
    val context = LocalContext.current
    var wvInstance by remember { mutableStateOf<WebView?>(null) }

    // Synchronize play state Flow triggers to execute WebView JS commands
    LaunchedEffect(videoId) {
        wvInstance?.evaluateJavascript("loadVideo('$videoId');", null)
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            wvInstance?.evaluateJavascript("playVideo();", null)
        } else {
            wvInstance?.evaluateJavascript("pauseVideo();", null)
        }
    }

    LaunchedEffect(volume) {
        wvInstance?.evaluateJavascript("setVolume(${volume.toInt()});", null)
    }

    LaunchedEffect(seekSeconds) {
        seekSeconds?.let {
            wvInstance?.evaluateJavascript("seekTo($it);", null)
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.apply {
                    javaScriptEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    domStorageEnabled = true
                    userAgentString = "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/100.0.0.0 Mobile Safari/537.36"
                }
                
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                    }
                }

                // JS bridging bridge mapping to JVM actions
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onPlayerReady() {
                            // Ready callback
                        }

                        @JavascriptInterface
                        fun onStateChanged(state: Int) {
                            onStateChanged(state)
                        }

                        @JavascriptInterface
                        fun onProgressUpdated(currentTime: Double, duration: Double) {
                            onProgress(currentTime, duration)
                        }

                        @JavascriptInterface
                        fun onTitleAndAuthor(title: String, author: String) {
                            onTitleAndAuthor(title, author)
                        }
                    },
                    "AndroidInterface"
                )

                val htmlContent = """
                    <!DOCTYPE html>
                    <html>
                    <head>
                        <meta name="viewport" content="width=device-width, initial-scale=1.0">
                        <script>
                            // Mock navigator.clipboard completely to bypass Android background focus clipboard errors
                            (function() {
                                try {
                                    var dummyClipboard = {
                                        readText: function() { return Promise.resolve(""); },
                                        writeText: function(text) { return Promise.resolve(); },
                                        read: function() { return Promise.resolve([]); },
                                        write: function(data) { return Promise.resolve(); }
                                    };
                                    Object.defineProperty(navigator, 'clipboard', {
                                        value: dummyClipboard,
                                        configurable: true,
                                        writable: true
                                    });
                                    if (navigator.permissions && navigator.permissions.query) {
                                        var originalQuery = navigator.permissions.query;
                                        navigator.permissions.query = function(descriptor) {
                                            if (descriptor && (descriptor.name === 'clipboard-read' || descriptor.name === 'clipboard-write')) {
                                                return Promise.resolve({ state: 'denied', onchange: null });
                                            }
                                            return originalQuery.apply(this, arguments);
                                        };
                                    }
                                } catch (e) {
                                    console.error("Failed to mock clipboard:", e);
                                }
                            })();
                        </script>
                        <script src="https://www.youtube.com/iframe_api"></script>
                    </head>
                    <body style="margin:0; padding:0; background:black;">
                        <div id="player" style="position:fixed; top:0; left:0; width:100%; height:100%;"></div>
                        <script>
                            var player;
                            var progressInterval;

                            function onYouTubeIframeAPIReady() {
                                player = new YT.Player('player', {
                                    height: '100%',
                                    width: '100%',
                                    videoId: '$videoId',
                                    playerVars: {
                                        'playsinline': 1,
                                        'controls': 0,
                                        'disablekb': 1,
                                        'fs': 0,
                                        'origin': 'https://www.youtube.com',
                                        'rel': 0,
                                        'modestbranding': 1,
                                        'autoplay': 1
                                    },
                                    events: {
                                        'onReady': onPlayerReady,
                                        'onStateChange': onPlayerStateChange
                                    }
                                });
                            }

                            function onPlayerReady(event) {
                                AndroidInterface.onPlayerReady();
                                startProgressLoop();
                                player.setVolume($volume);
                                player.playVideo();
                            }

                            function onPlayerStateChange(event) {
                                AndroidInterface.onStateChanged(event.data);
                                if (player && typeof player.getVideoData === 'function') {
                                    var data = player.getVideoData();
                                    if (data && data.title) {
                                        AndroidInterface.onTitleAndAuthor(data.title, data.author || "");
                                    }
                                }
                            }

                            function startProgressLoop() {
                                if (progressInterval) clearInterval(progressInterval);
                                progressInterval = setInterval(function() {
                                    if (player && typeof player.getCurrentTime === 'function' && typeof player.getDuration === 'function') {
                                        var cur = player.getCurrentTime();
                                        var dur = player.getDuration();
                                        AndroidInterface.onProgressUpdated(cur, dur);
                                    }
                                }, 500);
                            }

                            function playVideo() {
                                if (player && typeof player.playVideo === 'function') {
                                    player.playVideo();
                                }
                            }

                            function pauseVideo() {
                                if (player && typeof player.pauseVideo === 'function') {
                                    player.pauseVideo();
                                }
                            }

                            function seekTo(seconds) {
                                if (player && typeof player.seekTo === 'function') {
                                    player.seekTo(seconds, true);
                                }
                            }

                            function loadVideo(videoId) {
                                if (player && typeof player.loadVideoById === 'function') {
                                    player.loadVideoById(videoId);
                                }
                            }

                            function setVolume(v) {
                                if (player && typeof player.setVolume === 'function') {
                                    player.setVolume(v);
                                }
                            }
                        </script>
                    </body>
                    </html>
                """.trimIndent()

                loadDataWithBaseURL("https://www.youtube.com", htmlContent, "text/html", "UTF-8", null)
                wvInstance = this
                onWebViewCreated(this)
            }
        },
        modifier = Modifier
            .size(1.dp)
            .alpha(0f)
    )
}
