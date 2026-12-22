package com.drivecinema.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivecinema.app.data.HistoryEntry
import com.drivecinema.app.data.HistoryRepository
import com.drivecinema.app.drive.DriveHelper
import com.drivecinema.app.drive.VideoItem
import com.drivecinema.app.player.ExoPlayerBox
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Color(0xFF09090B),
                    surface = Color(0xFF18181B),
                    primary = Color(0xFF6366F1)
                )
            ) {
                DriveCinemaApp()
            }
        }
    }
}

@Composable
fun DriveCinemaApp() {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val historyRepo = remember { HistoryRepository(context) }

    var serverUrl by remember { mutableStateOf("https://drive-cinema.onrender.com") }
    var driveToken by remember { mutableStateOf("") }
    var playlist by remember { mutableStateOf(DriveHelper.DEMO_VIDEOS) }
    var currentIdx by remember { mutableIntStateOf(0) }
    var resumeTimeSec by remember { mutableLongStateOf(0L) }
    var manualFullscreen by remember { mutableStateOf(false) }

    val isFullscreen = manualFullscreen || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var selectedTab by remember { mutableIntStateOf(0) } // 0: Videos, 1: History, 2: Drive
    var historyItems by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }

    var showAddLinkDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showVideoSwitcher by remember { mutableStateOf(false) }

    var linkInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var driveStatus by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        historyItems = historyRepo.fetchHistory(serverUrl)
    }

    val currentVideo = playlist.getOrElse(currentIdx) { playlist.first() }

    Scaffold(
        containerColor = Color(0xFF09090B),
        topBar = {
            if (!isFullscreen) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF09090B))
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PlayCircleFilled, contentDescription = null, tint = Color(0xFF6366F1))
                        Spacer(Modifier.width(8.dp))
                        Text("DriveCinema", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Row {
                        IconButton(onClick = { showAddLinkDialog = true }) {
                            Icon(Icons.Default.AddLink, contentDescription = "Paste Drive Link", tint = Color.White)
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "Server & Drive Settings", tint = Color.White)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isFullscreen) Modifier else Modifier.padding(padding))
        ) {
            ExoPlayerBox(
                video = currentVideo,
                resumeTimeSec = resumeTimeSec,
                isFullscreen = isFullscreen,
                onFullscreenChange = { manualFullscreen = it },
                hasNext = currentIdx < playlist.lastIndex,
                hasPrev = currentIdx > 0,
                onNext = {
                    if (currentIdx < playlist.lastIndex) {
                        resumeTimeSec = 0L
                        currentIdx++
                    }
                },
                onPrev = {
                    if (currentIdx > 0) {
                        resumeTimeSec = 0L
                        currentIdx--
                    }
                },
                onOpenVideoSwitcher = { showVideoSwitcher = true },
                onProgress = { posSec, durSec ->
                    scope.launch {
                        historyItems = historyRepo.saveProgress(
                            HistoryEntry(
                                id = currentVideo.id,
                                title = currentVideo.title,
                                subtitle = currentVideo.subtitle,
                                sourceType = currentVideo.sourceType,
                                src = currentVideo.streamUrl,
                                currentTimeSec = posSec,
                                durationSec = durSec,
                                updatedAt = System.currentTimeMillis()
                            ),
                            serverUrl
                        )
                    }
                }
            )

            // Tabs: Videos / History / Drive (hidden in fullscreen/landscape)
            if (!isFullscreen) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color(0xFF18181B),
                contentColor = Color.White
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Videos (${playlist.size})", fontSize = 12.sp) })
                Tab(
                    selected = selectedTab == 1,
                    onClick = {
                        selectedTab = 1
                        scope.launch { historyItems = historyRepo.fetchHistory(serverUrl) }
                    },
                    text = { Text("History (${historyItems.size})", fontSize = 12.sp) }
                )
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Drive", fontSize = 12.sp) })
            }

            when (selectedTab) {
                0 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(playlist) { idx, item ->
                            val isSelected = idx == currentIdx
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) Color(0xFF312E81) else Color(0xFF18181B)
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        resumeTimeSec = 0L
                                        currentIdx = idx
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Icon(
                                        if (isSelected) Icons.Default.PlayArrow else Icons.Default.Movie,
                                        contentDescription = null,
                                        tint = Color(0xFF818CF8)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.subtitle, color = Color.Gray, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                1 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (historyItems.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text("Synced across devices", color = Color.Gray, fontSize = 11.sp)
                                TextButton(onClick = {
                                    scope.launch { historyItems = historyRepo.clearAll(serverUrl) }
                                }) {
                                    Text("Clear All", color = Color(0xFFF43F5E), fontSize = 12.sp)
                                }
                            }
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(historyItems) { _, h ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch {
                                                val token = driveToken.ifBlank { null }
                                                val streamUrl = if (h.id.startsWith("drive-")) {
                                                    val fId = h.id.removePrefix("drive-")
                                                    DriveHelper.resolvePlayableUrl(fId, token, serverUrl)
                                                } else h.src
                                                val restored = VideoItem(h.id, h.title, h.subtitle, streamUrl, h.sourceType, token)
                                                playlist = listOf(restored) + playlist.filterNot { it.id == restored.id }
                                                resumeTimeSec = h.currentTimeSec
                                                currentIdx = 0
                                            }
                                        }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(12.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(h.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val pct = if (h.durationSec > 0) ((h.currentTimeSec * 100) / h.durationSec).coerceIn(0, 100) else 0
                                            Text("$pct% watched • Tap to resume", color = Color.Gray, fontSize = 11.sp)
                                        }
                                        IconButton(onClick = {
                                            scope.launch { historyItems = historyRepo.deleteItem(h.id, serverUrl) }
                                        }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFF43F5E))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Text("Load Videos from Google Drive", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        OutlinedTextField(
                            value = driveToken,
                            onValueChange = { driveToken = it },
                            label = { Text("Google Drive OAuth Access Token") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    try {
                                        driveStatus = "Loading Drive videos..."
                                        val vids = DriveHelper.listDriveVideos(driveToken.trim())
                                        if (vids.isNotEmpty()) {
                                            playlist = vids + DriveHelper.DEMO_VIDEOS
                                            currentIdx = 0
                                            selectedTab = 0
                                            driveStatus = "Loaded ${vids.size} Drive videos."
                                        } else {
                                            driveStatus = "No video files found."
                                        }
                                    } catch (e: Exception) {
                                        driveStatus = e.message ?: "Failed to load Drive."
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Fetch My Drive Videos")
                        }
                        if (driveStatus.isNotBlank()) {
                            Text(driveStatus, color = Color(0xFFA5B4FC), fontSize = 12.sp)
                        }
                    }
                }
            }
            }
        }
    }

    if (showAddLinkDialog) {
        AlertDialog(
            onDismissRequest = { showAddLinkDialog = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Paste Google Drive Link", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = linkInput,
                        onValueChange = { linkInput = it },
                        label = { Text("Drive URL or File ID") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Title (Optional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val fileId = DriveHelper.extractDriveFileId(linkInput)
                    if (fileId != null) {
                        val title = titleInput.ifBlank { "Drive Video (${fileId.take(8)})" }
                        val token = driveToken.ifBlank { null }
                        linkInput = ""
                        titleInput = ""
                        showAddLinkDialog = false
                        scope.launch {
                            val resolvedUrl = DriveHelper.resolvePlayableUrl(fileId, token, serverUrl)
                            val item = VideoItem(
                                id = "drive-$fileId",
                                title = title,
                                subtitle = "Google Drive Stream",
                                streamUrl = resolvedUrl,
                                sourceType = "drive",
                                accessToken = token
                            )
                            playlist = listOf(item) + playlist.filterNot { it.id == item.id }
                            resumeTimeSec = 0L
                            currentIdx = 0
                        }
                    }
                }) { Text("Play") }
            },
            dismissButton = {
                TextButton(onClick = { showAddLinkDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Backend Server URL", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("Render / Local Server URL") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = { showSettingsDialog = false }) { Text("Save") }
            }
        )
    }

    if (showVideoSwitcher) {
        AlertDialog(
            onDismissRequest = { showVideoSwitcher = false },
            containerColor = Color(0xFF18181B),
            title = { Text("Switch Video", color = Color.White) },
            text = {
                Column {
                    playlist.forEachIndexed { idx, item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    resumeTimeSec = 0L
                                    currentIdx = idx
                                    showVideoSwitcher = false
                                }
                                .padding(vertical = 8.dp)
                        ) {
                            RadioButton(selected = idx == currentIdx, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(item.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVideoSwitcher = false }) { Text("Close") }
            }
        )
    }
}
