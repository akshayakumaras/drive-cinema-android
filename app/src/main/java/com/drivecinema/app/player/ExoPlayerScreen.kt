package com.drivecinema.app.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.drivecinema.app.drive.VideoItem
import kotlinx.coroutines.delay

data class TrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
)

@OptIn(UnstableApi::class)
@Composable
fun ExoPlayerBox(
    video: VideoItem,
    resumeTimeSec: Long = 0L,
    isFullscreen: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {},
    hasNext: Boolean,
    hasPrev: Boolean,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onOpenVideoSwitcher: () -> Unit,
    onProgress: (Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showControls by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var showUnlockPill by remember { mutableStateOf(false) }
    var seekBadge by remember { mutableStateOf<String?>(null) }
    var playerError by remember { mutableStateOf<String?>(null) }

    // Track lists populated natively by ExoPlayer from MKV/MP4
    var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var dataSaver144p by remember { mutableStateOf(false) }

    // Dialog states
    var showAudioDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }

    val exoPlayer = remember(video.id, video.streamUrl, video.accessToken) {
        playerError = null
        val headers = mutableMapOf<String, String>()
        if (!video.accessToken.isNullOrBlank()) {
            headers["Authorization"] = "Bearer ${video.accessToken}"
        }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(video.streamUrl))
                prepare()
                if (resumeTimeSec > 2) {
                    seekTo(resumeTimeSec * 1000L)
                }
                playWhenReady = true
            }
    }

    fun refreshTracks(tracks: Tracks) {
        val audios = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { gIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lang = fmt.language ?: "und"
                        val label = fmt.label ?: "Audio ${audios.size + 1} (${lang.uppercase()})"
                        audios.add(TrackOption(gIdx, tIdx, label, group.isTrackSelected(tIdx)))
                    }
                }
                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val lang = fmt.language ?: "und"
                        val label = fmt.label ?: "Subtitle ${subs.size + 1} (${lang.uppercase()})"
                        subs.add(TrackOption(gIdx, tIdx, label, group.isTrackSelected(tIdx)))
                    }
                }
            }
        }
        audioTracks = audios
        subtitleTracks = subs
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED && hasNext) {
                    onNext()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playerError = "Unable to play this video (${error.errorCodeName}). Ensure Drive sharing is set to 'Anyone with the link'."
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onProgress(exoPlayer.currentPosition / 1000L, exoPlayer.duration.coerceAtLeast(0L) / 1000L)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Periodic progress & UI timer
    LaunchedEffect(exoPlayer) {
        var tick = 0
        while (true) {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            tick++
            if (tick % 5 == 0 && exoPlayer.isPlaying) {
                onProgress(currentPosMs / 1000L, durationMs / 1000L)
            }
            delay(1000)
        }
    }

    // Auto-hide controls & unlock pill
    LaunchedEffect(showControls, isPlaying, isLocked) {
        if (showControls && isPlaying && !isLocked) {
            delay(3500)
            showControls = false
        }
    }

    LaunchedEffect(showUnlockPill) {
        if (showUnlockPill) {
            delay(2500)
            showUnlockPill = false
        }
    }

    LaunchedEffect(seekBadge) {
        if (seekBadge != null) {
            delay(650)
            seekBadge = null
        }
    }

    fun toggleLandscape() {
        val act = activity ?: return
        val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
        if (!isFullscreen) {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            onFullscreenChange(true)
        } else {
            act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controller.show(WindowInsetsCompat.Type.systemBars())
            onFullscreenChange(false)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isFullscreen) Modifier.fillMaxSize() else Modifier.aspectRatio(16f / 9f))
            .background(Color.Black)
            .pointerInput(isLocked) {
                detectTapGestures(
                    onTap = {
                        if (isLocked) {
                            showUnlockPill = true
                        } else {
                            showControls = !showControls
                        }
                    },
                    onDoubleTap = { offset ->
                        if (isLocked) {
                            showUnlockPill = true
                            return@detectTapGestures
                        }
                        val relX = offset.x / size.width.toFloat()
                        when {
                            relX < 0.4f -> {
                                exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                seekBadge = "-10s"
                            }
                            relX > 0.6f -> {
                                exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(exoPlayer.duration.coerceAtLeast(0L)))
                                seekBadge = "+10s"
                            }
                            else -> {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view -> view.player = exoPlayer },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                color = Color(0xFF6366F1),
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (playerError != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.85f))
                    .padding(16.dp)
            ) {
                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Color(0xFFF43F5E), modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(8.dp))
                Text(playerError ?: "", color = Color.White, fontSize = 12.sp)
            }
        }

        // Double-tap seek feedback
        if (seekBadge != null) {
            Box(
                modifier = Modifier
                    .align(if (seekBadge == "-10s") Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 36.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = seekBadge ?: "",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        // Locked Screen Floating Unlock Pill
        if (isLocked && showUnlockPill) {
            Button(
                onClick = {
                    isLocked = false
                    showUnlockPill = false
                    showControls = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE618181B)),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
            ) {
                Icon(Icons.Default.LockOpen, contentDescription = null, tint = Color(0xFF818CF8), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Screen Locked • Tap to Unlock", color = Color.White, fontSize = 12.sp)
            }
        }

        // Player Controls Overlay
        if (!isLocked && showControls) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.75f),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.85f)
                            )
                        )
                    )
                    .padding(12.dp)
            ) {
                // Top Row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = video.title,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenVideoSwitcher) {
                        Icon(Icons.Default.PlaylistPlay, contentDescription = null, tint = Color(0xFF818CF8), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Switch Video", color = Color.White, fontSize = 12.sp)
                    }
                }

                // Bottom Controls
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Seekbar
                    val sliderVal = if (durationMs > 0) currentPosMs.toFloat() / durationMs.toFloat() else 0f
                    Slider(
                        value = sliderVal,
                        onValueChange = { frac ->
                            if (durationMs > 0) {
                                exoPlayer.seekTo((frac * durationMs).toLong())
                            }
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF6366F1),
                            activeTrackColor = Color(0xFF6366F1),
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.height(28.dp)
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hasPrev) {
                                IconButton(onClick = onPrev, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = "Prev", tint = Color.White)
                                }
                            }
                            IconButton(
                                onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF4F46E5))
                            ) {
                                Icon(
                                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = Color.White
                                )
                            }
                            if (hasNext) {
                                IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = Color.White)
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${formatMs(currentPosMs)} / ${formatMs(durationMs)}",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 11.sp
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { showAudioDialog = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Audiotrack, contentDescription = "Audio", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { showSubtitleDialog = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Subtitles, contentDescription = "Subtitles", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { showQualityDialog = true }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Settings, contentDescription = "Quality", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            IconButton(
                                onClick = {
                                    isLocked = true
                                    showControls = false
                                    showUnlockPill = true
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = "Lock Screen", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { toggleLandscape() }, modifier = Modifier.size(34.dp)) {
                                Icon(
                                    if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                    contentDescription = "Fullscreen",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Audio Track Picker Dialog (Native ExoPlayer Multi-Language Audio)
    if (showAudioDialog) {
        AlertDialog(
            onDismissRequest = { showAudioDialog = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Audio Track (${audioTracks.size})", color = Color.White, fontSize = 16.sp) },
            text = {
                Column {
                    if (audioTracks.isEmpty()) {
                        Text("Only default audio track detected.", color = Color.Gray, fontSize = 13.sp)
                    } else {
                        audioTracks.forEach { track ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val group = exoPlayer.currentTracks.groups[track.groupIndex].mediaTrackGroup
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .setOverrideForType(TrackSelectionOverride(group, track.trackIndex))
                                            .build()
                                        showAudioDialog = false
                                    }
                                    .padding(vertical = 10.dp)
                            ) {
                                RadioButton(selected = track.isSelected, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(track.label, color = Color.White, fontSize = 14.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioDialog = false }) { Text("Close") }
            }
        )
    }

    // Subtitle Picker Dialog
    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Subtitles / CC", color = Color.White, fontSize = 16.sp) },
            text = {
                Column {
                    val noneSelected = subtitleTracks.none { it.isSelected }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        RadioButton(selected = noneSelected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Off", color = Color.White, fontSize = 14.sp)
                    }
                    subtitleTracks.forEach { track ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val group = exoPlayer.currentTracks.groups[track.groupIndex].mediaTrackGroup
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        .setOverrideForType(TrackSelectionOverride(group, track.trackIndex))
                                        .build()
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            RadioButton(selected = track.isSelected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(track.label, color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) { Text("Close") }
            }
        )
    }

    // Quality / 144p Data Saver Dialog
    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Video Quality", color = Color.White, fontSize = 16.sp) },
            text = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                dataSaver144p = false
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .clearVideoSizeConstraints()
                                    .setMaxVideoBitrate(Int.MAX_VALUE)
                                    .build()
                                showQualityDialog = false
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        RadioButton(selected = !dataSaver144p, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Original / Auto", color = Color.White, fontSize = 14.sp)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                dataSaver144p = true
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setMaxVideoSize(256, 144)
                                    .setMaxVideoBitrate(250_000)
                                    .build()
                                showQualityDialog = false
                            }
                            .padding(vertical = 10.dp)
                    ) {
                        RadioButton(selected = dataSaver144p, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text("144p (Data Saver)", color = Color.White, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("Close") }
            }
        )
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = ms / 1000L
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
