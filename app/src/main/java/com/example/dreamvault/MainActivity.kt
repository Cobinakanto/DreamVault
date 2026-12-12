package com.example.dreamvault

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

object DreamColors {
    val Background = Color(0xFF1A1E2E)
    val CardDark = Color(0xFF252B3F)
    val CardDarkElevated = Color(0xFF2E364F)
    val BlueCardTop = Color(0xFF4F6EF7)
    val BlueCardBottom = Color(0xFF3A54D6)
    val CyanPill = Color(0xFF5DC4F0)
    val CyanText = Color(0xFF14213D)
    val AmberStart = Color(0xFFFFB703)
    val AmberEnd = Color(0xFFFB8500)
    val MintGlow = Color(0xFFA8E6CF)
    val TextPrimary = Color(0xFFF8F9FA)
    val TextSecondary = Color(0xFF9AA3B8)
    val TrackInactive = Color(0xFF343C54)
}

private val DarkColors = darkColorScheme(
    primary = DreamColors.BlueCardTop,
    secondary = DreamColors.CyanPill,
    background = DreamColors.Background,
    surface = DreamColors.CardDark,
    onBackground = DreamColors.TextPrimary,
    onSurface = DreamColors.TextPrimary
)

@Composable
fun DreamVaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}

enum class DreamMood(val label: String) {
    VIVID("Vivid"),
    LUCID("Lucid"),
    PEACEFUL("Peaceful"),
    NIGHTMARE("Nightmare")
}

data class DreamEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val clarityScore: Int = 80,
    val mood: DreamMood = DreamMood.VIVID,
    val audioFilePath: String? = null,
    val audioDurationMs: Long = 0L
)

class DreamRepository(context: Context) {
    private val jsonFile = File(context.filesDir, "dreams_db.json")
    private val audioDir = File(context.filesDir, "dream_audio").apply { mkdirs() }

    fun loadDreams(): List<DreamEntry> {
        if (!jsonFile.exists()) return emptyList()
        return try {
            val array = JSONArray(jsonFile.readText())
            val list = mutableListOf<DreamEntry>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val audioPath = obj.optString("audioFilePath", "").ifEmpty { null }
                list.add(
                    DreamEntry(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        content = obj.getString("content"),
                        timestampMillis = obj.getLong("timestampMillis"),
                        clarityScore = obj.optInt("clarityScore", 80),
                        mood = DreamMood.entries.firstOrNull {
                            it.name == obj.optString("mood", "VIVID")
                        } ?: DreamMood.VIVID,
                        audioFilePath = audioPath,
                        audioDurationMs = obj.optLong("audioDurationMs", 0L)
                    )
                )
            }
            list.sortedByDescending { it.timestampMillis }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveDreams(dreams: List<DreamEntry>) {
        val array = JSONArray()
        dreams.forEach { d ->
            val obj = JSONObject().apply {
                put("id", d.id)
                put("title", d.title)
                put("content", d.content)
                put("timestampMillis", d.timestampMillis)
                put("clarityScore", d.clarityScore)
                put("mood", d.mood.name)
                put("audioFilePath", d.audioFilePath ?: "")
                put("audioDurationMs", d.audioDurationMs)
            }
            array.put(obj)
        }
        jsonFile.writeText(array.toString())
    }

    fun createAudioFile(): File = File(audioDir, "dream_${System.currentTimeMillis()}.m4a")

    fun deleteDream(dream: DreamEntry, currentList: List<DreamEntry>): List<DreamEntry> {
        dream.audioFilePath?.let { runCatching { File(it).delete() } }
        val updated = currentList.filterNot { it.id == dream.id }
        saveDreams(updated)
        return updated
    }
}

class DreamAudioManager(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var currentRecordingFile: File? = null
    private var recordingStartTime: Long = 0L

    fun startRecording(outputFile: File) {
        stopPlayback()
        releaseRecorder()

        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(128000)
            setAudioSamplingRate(44100)
            setOutputFile(outputFile.absolutePath)
            prepare()
            start()
        }

        recorder = mr
        currentRecordingFile = outputFile
        recordingStartTime = System.currentTimeMillis()
    }

    fun stopRecording(): Pair<String?, Long> {
        val duration = System.currentTimeMillis() - recordingStartTime
        val path = currentRecordingFile?.absolutePath
        return try {
            recorder?.stop()
            releaseRecorder()
            if (duration < 400L) {
                currentRecordingFile?.delete()
                Pair(null, 0L)
            } else {
                Pair(path, duration)
            }
        } catch (e: Exception) {
            releaseRecorder()
            currentRecordingFile?.delete()
            Pair(null, 0L)
        }
    }

    fun startPlayback(filePath: String, onCompletion: () -> Unit) {
        stopPlayback()
        try {
            player = MediaPlayer().apply {
                setDataSource(filePath)
                prepare()
                setOnCompletionListener { onCompletion() }
                start()
            }
        } catch (e: Exception) {
            stopPlayback()
            onCompletion()
        }
    }

    fun seekTo(ms: Int) { runCatching { player?.seekTo(ms) } }
    fun currentPosition(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    fun duration(): Int = runCatching { player?.duration ?: 0 }.getOrDefault(0)
    fun isPlaying(): Boolean = runCatching { player?.isPlaying ?: false }.getOrDefault(false)

    fun stopPlayback() {
        runCatching {
            if (player?.isPlaying == true) player?.stop()
            player?.release()
        }
        player = null
    }

    private fun releaseRecorder() {
        runCatching { recorder?.release() }
        recorder = null
    }

    fun releaseAll() {
        releaseRecorder()
        stopPlayback()
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DreamVaultTheme {
                DreamVaultApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DreamVaultApp() {
    val context = LocalContext.current
    val repo = remember { DreamRepository(context) }
    val audioManager = remember { DreamAudioManager(context) }

    var dreams by remember { mutableStateOf(repo.loadDreams()) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var selectedDream by remember { mutableStateOf<DreamEntry?>(null) }
    var playingDreamId by remember { mutableStateOf<String?>(null) }
    var playbackProgress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        onDispose { audioManager.releaseAll() }
    }

    LaunchedEffect(playingDreamId) {
        while (playingDreamId != null && audioManager.isPlaying()) {
            val dur = audioManager.duration().coerceAtLeast(1)
            playbackProgress = (audioManager.currentPosition().toFloat() / dur).coerceIn(0f, 1f)
            delay(80)
        }
        if (playingDreamId != null && !audioManager.isPlaying()) {
            playingDreamId = null
            playbackProgress = 0f
        }
    }

    Scaffold(
        containerColor = DreamColors.Background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateSheet = true },
                containerColor = DreamColors.CyanPill,
                contentColor = DreamColors.CyanText,
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Log Dream")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp)
        ) {
            item {
                HeroDreamCard(
                    latestDream = dreams.firstOrNull(),
                    avgClarity = if (dreams.isEmpty()) 80 else dreams.map { it.clarityScore }.average().toInt(),
                    onNewDreamClick = { showCreateSheet = true }
                )
            }

            item { WeeklyClarityChartCard(dreams = dreams) }

            item {
                QuickSummarySplitRow(
                    totalDreams = dreams.size,
                    audioCount = dreams.count { it.audioFilePath != null },
                    onQuickRecord = { showCreateSheet = true }
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Dream Journal",
                        color = DreamColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${dreams.size} entries",
                        color = DreamColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            if (dreams.isEmpty()) {
                item { EmptyDreamsCard(onAdd = { showCreateSheet = true }) }
            } else {
                items(dreams, key = { it.id }) { dream ->
                    val isPlaying = playingDreamId == dream.id
                    DreamEntryCard(
                        dream = dream,
                        isPlaying = isPlaying,
                        progress = if (isPlaying) playbackProgress else 0f,
                        onTogglePlay = {
                            val path = dream.audioFilePath ?: return@DreamEntryCard
                            if (isPlaying) {
                                audioManager.stopPlayback()
                                playingDreamId = null
                                playbackProgress = 0f
                            } else {
                                playingDreamId = dream.id
                                audioManager.startPlayback(path) {
                                    playingDreamId = null
                                    playbackProgress = 0f
                                }
                            }
                        },
                        onSeek = { ratio ->
                            if (isPlaying) {
                                val dur = audioManager.duration()
                                audioManager.seekTo((dur * ratio).toInt())
                            }
                        },
                        onClick = { selectedDream = dream }
                    )
                }
            }
        }
    }

    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                audioManager.stopPlayback()
                showCreateSheet = false
            },
            containerColor = DreamColors.CardDark,
            contentColor = DreamColors.TextPrimary
        ) {
            CreateDreamSheet(
                repo = repo,
                audioManager = audioManager,
                onSave = { newDream ->
                    val updated = listOf(newDream) + dreams
                    dreams = updated
                    repo.saveDreams(updated)
                    showCreateSheet = false
                },
                onCancel = {
                    audioManager.stopPlayback()
                    showCreateSheet = false
                }
            )
        }
    }

    selectedDream?.let { dream ->
        ModalBottomSheet(
            onDismissRequest = { selectedDream = null },
            containerColor = DreamColors.CardDark,
            contentColor = DreamColors.TextPrimary
        ) {
            DreamDetailSheet(
                dream = dream,
                isPlaying = playingDreamId == dream.id,
                progress = if (playingDreamId == dream.id) playbackProgress else 0f,
                onTogglePlay = {
                    val path = dream.audioFilePath ?: return@DreamDetailSheet
                    if (playingDreamId == dream.id) {
                        audioManager.stopPlayback()
                        playingDreamId = null
                        playbackProgress = 0f
                    } else {
                        playingDreamId = dream.id
                        audioManager.startPlayback(path) {
                            playingDreamId = null
                            playbackProgress = 0f
                        }
                    }
                },
                onDelete = {
                    if (playingDreamId == dream.id) {
                        audioManager.stopPlayback()
                        playingDreamId = null
                    }
                    dreams = repo.deleteDream(dream, dreams)
                    selectedDream = null
                }
            )
        }
    }
}

@Composable
fun HeroDreamCard(latestDream: DreamEntry?, avgClarity: Int, onNewDreamClick: () -> Unit) {
    val timeText = remember(latestDream) {
        if (latestDream == null) "--:--"
        else SimpleDateFormat("hh:mm", Locale.getDefault()).format(Date(latestDream.timestampMillis))
    }
    val amPm = remember(latestDream) {
        if (latestDream == null) "AM"
        else SimpleDateFormat("a", Locale.getDefault()).format(Date(latestDream.timestampMillis))
    }
    val subtitle = if (latestDream == null) "No dreams logged yet" else "Last: ${latestDream.title}"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF283249), Color(0xFF202638))))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(24.dp))
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(timeText, color = DreamColors.TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text(amPm, color = DreamColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text(subtitle, color = DreamColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(DreamColors.CyanPill)
                        .clickable { onNewDreamClick() }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text("Record Dream", color = DreamColors.CyanText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }

            Box(
                modifier = Modifier
                    .width(126.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(DreamColors.BlueCardTop, DreamColors.BlueCardBottom)))
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Dream Clarity", color = Color.White.copy(alpha = 0.9f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    ClarityRing(score = avgClarity, size = 72.dp, strokeWidth = 8.dp)
                }
            }
        }
    }
}

@Composable
fun ClarityRing(score: Int, size: Dp, strokeWidth: Dp, ringColor: Color = Color(0xFFD6E4FF)) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.22f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * (score.coerceIn(0, 100) / 100f),
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
        Text("$score", color = Color.White, fontSize = (size.value * 0.28f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun WeeklyClarityChartCard(dreams: List<DreamEntry>) {
    var selectedDayIndex by remember { mutableIntStateOf(6) }

    val dayData = remember(dreams) {
        val cal = Calendar.getInstance()
        val labelFormat = SimpleDateFormat("dd", Locale.getDefault())
        (6 downTo 0).map { offset ->
            val dayCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val dayLabel = labelFormat.format(dayCal.time)
            val matching = dreams.filter {
                val entryCal = Calendar.getInstance().apply { timeInMillis = it.timestampMillis }
                entryCal.get(Calendar.YEAR) == dayCal.get(Calendar.YEAR) &&
                    entryCal.get(Calendar.DAY_OF_YEAR) == dayCal.get(Calendar.DAY_OF_YEAR)
            }
            val score = if (matching.isEmpty()) 25 else matching.map { it.clarityScore }.average().toInt()
            dayLabel to score
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(DreamColors.CardDark)
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(24.dp))
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Clarity Statistic", color = DreamColors.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Last 7 Days", color = DreamColors.TextSecondary, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(DreamColors.CardDarkElevated)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text("7 Days", color = DreamColors.TextPrimary, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth().height(120.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            dayData.forEachIndexed { idx, (label, score) ->
                val isSelected = idx == selectedDayIndex
                val barFraction = (score / 100f).coerceIn(0.2f, 1f)

                Column(
                    modifier = Modifier.weight(1f).clickable { selectedDayIndex = idx },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    Box(modifier = Modifier.width(18.dp).height(86.dp), contentAlignment = Alignment.BottomCenter) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(50))
                                .background(DreamColors.TrackInactive.copy(alpha = 0.45f))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(barFraction)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isSelected) Brush.verticalGradient(listOf(DreamColors.AmberStart, DreamColors.AmberEnd))
                                    else Brush.verticalGradient(listOf(Color(0xFF39425D), Color(0xFF2D354C)))
                                )
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = label,
                        color = if (isSelected) DreamColors.AmberStart else DreamColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
fun QuickSummarySplitRow(totalDreams: Int, audioCount: Int, onQuickRecord: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(DreamColors.CardDark).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(DreamColors.CardDarkElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = DreamColors.MintGlow, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Text Logs", color = DreamColors.TextSecondary, fontSize = 12.sp)
                Text("$totalDreams Dreams", color = DreamColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(DreamColors.BlueCardTop, DreamColors.BlueCardBottom)))
                .clickable { onQuickRecord() }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Voice Notes", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                Text("$audioCount Audio", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun DreamEntryCard(
    dream: DreamEntry,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onClick: () -> Unit
) {
    val dateStr = remember(dream.timestampMillis) {
        SimpleDateFormat("MMM dd • hh:mm a", Locale.getDefault()).format(Date(dream.timestampMillis))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DreamColors.CardDark)
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(22.dp))
            .clickable { onClick() }
            .padding(16.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ClarityRing(score = dream.clarityScore, size = 46.dp, strokeWidth = 5.dp, ringColor = DreamColors.CyanPill)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = dream.title.ifBlank { "Untitled Dream" },
                    color = DreamColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text("$dateStr • ${dream.mood.label}", color = DreamColors.TextSecondary, fontSize = 12.sp)
            }
        }

        if (dream.content.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(dream.content, color = DreamColors.TextSecondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        if (dream.audioFilePath != null) {
            Spacer(Modifier.height(12.dp))
            AmberAudioPlayerBar(isPlaying, progress, dream.audioDurationMs, onTogglePlay, onSeek)
        }
    }
}

@Composable
fun AmberAudioPlayerBar(
    isPlaying: Boolean,
    progress: Float,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DreamColors.CardDarkElevated)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onTogglePlay, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "Play Audio",
                tint = Color.White
            )
        }
        Slider(
            value = progress,
            onValueChange = onSeek,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = DreamColors.AmberStart,
                inactiveTrackColor = DreamColors.TrackInactive
            )
        )
        Spacer(Modifier.width(6.dp))
        Text(formatDuration(durationMs), color = DreamColors.TextSecondary, fontSize = 12.sp)
    }
}

@Composable
fun CreateDreamSheet(
    repo: DreamRepository,
    audioManager: DreamAudioManager,
    onSave: (DreamEntry) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current

    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var clarity by remember { mutableFloatStateOf(80f) }
    var mood by remember { mutableStateOf(DreamMood.VIVID) }

    var isRecording by remember { mutableStateOf(false) }
    var recordedSeconds by remember { mutableIntStateOf(0) }
    var audioPath by remember { mutableStateOf<String?>(null) }
    var audioDurationMs by remember { mutableLongStateOf(0L) }
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewProgress by remember { mutableFloatStateOf(0f) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            audioManager.startRecording(repo.createAudioFile())
            isRecording = true
            recordedSeconds = 0
        } else {
            Toast.makeText(context, "Microphone permission is needed to record dreams", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(1000)
            recordedSeconds += 1
        }
    }

    LaunchedEffect(isPreviewPlaying) {
        while (isPreviewPlaying && audioManager.isPlaying()) {
            val dur = audioManager.duration().coerceAtLeast(1)
            previewProgress = (audioManager.currentPosition().toFloat() / dur).coerceIn(0f, 1f)
            delay(80)
        }
        if (isPreviewPlaying && !audioManager.isPlaying()) {
            isPreviewPlaying = false
            previewProgress = 0f
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Log New Dream", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = {
                if (isRecording) audioManager.stopRecording()
                onCancel()
            }) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Dream Title") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        )

        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("Describe your dream...") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        )

        val recBg by animateColorAsState(
            targetValue = if (isRecording) Color(0xFF4A2535) else DreamColors.CardDarkElevated,
            label = "recBg"
        )
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(recBg).padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (isRecording) Color(0xFFFF6B6B) else DreamColors.CyanPill
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            isRecording -> "Recording... ${formatDuration(recordedSeconds * 1000L)}"
                            audioPath != null -> "Voice Memo Ready (${formatDuration(audioDurationMs)})"
                            else -> "Add Voice Recording"
                        },
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp
                    )
                }

                Button(
                    onClick = {
                        if (isRecording) {
                            val (path, dur) = audioManager.stopRecording()
                            isRecording = false
                            audioPath = path
                            audioDurationMs = dur
                        } else {
                            audioPath?.let { runCatching { File(it).delete() } }
                            audioPath = null
                            val hasPerm = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                audioManager.startRecording(repo.createAudioFile())
                                isRecording = true
                                recordedSeconds = 0
                            } else {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFFFF5A5F) else DreamColors.BlueCardTop
                    ),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isRecording) "Stop" else if (audioPath != null) "Redo" else "Record")
                }
            }

            if (audioPath != null && !isRecording) {
                Spacer(Modifier.height(10.dp))
                AmberAudioPlayerBar(
                    isPlaying = isPreviewPlaying,
                    progress = previewProgress,
                    durationMs = audioDurationMs,
                    onTogglePlay = {
                        if (isPreviewPlaying) {
                            audioManager.stopPlayback()
                            isPreviewPlaying = false
                            previewProgress = 0f
                        } else {
                            isPreviewPlaying = true
                            audioManager.startPlayback(audioPath!!) {
                                isPreviewPlaying = false
                                previewProgress = 0f
                            }
                        }
                    },
                    onSeek = { ratio ->
                        if (isPreviewPlaying) audioManager.seekTo((audioManager.duration() * ratio).toInt())
                    }
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DreamMood.entries.forEach { item ->
                FilterChip(
                    selected = item == mood,
                    onClick = { mood = item },
                    label = { Text(item.label, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = DreamColors.BlueCardTop,
                        selectedLabelColor = Color.White
                    )
                )
            }
        }

        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Dream Clarity", color = DreamColors.TextSecondary, fontSize = 13.sp)
                Text("${clarity.toInt()} / 100", color = DreamColors.AmberStart, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = clarity,
                onValueChange = { clarity = it },
                valueRange = 10f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = DreamColors.AmberStart,
                    inactiveTrackColor = DreamColors.TrackInactive
                )
            )
        }

        Button(
            onClick = {
                if (isRecording) {
                    val (path, dur) = audioManager.stopRecording()
                    isRecording = false
                    audioPath = path
                    audioDurationMs = dur
                }
                audioManager.stopPlayback()

                if (title.isBlank() && content.isBlank() && audioPath == null) {
                    Toast.makeText(context, "Write a note or record audio first", Toast.LENGTH_SHORT).show()
                    return@Button
                }

                onSave(
                    DreamEntry(
                        title = title.ifBlank { "Voice Dream" },
                        content = content,
                        clarityScore = clarity.toInt(),
                        mood = mood,
                        audioFilePath = audioPath,
                        audioDurationMs = audioDurationMs
                    )
                )
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = DreamColors.CyanPill,
                contentColor = DreamColors.CyanText
            )
        ) {
            Text("Save Dream", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
fun DreamDetailSheet(
    dream: DreamEntry,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = remember(dream.timestampMillis) {
        SimpleDateFormat("EEE, MMM dd yyyy • hh:mm a", Locale.getDefault()).format(Date(dream.timestampMillis))
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(dream.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("$dateStr • ${dream.mood.label}", color = DreamColors.TextSecondary, fontSize = 12.sp)
            }
            ClarityRing(score = dream.clarityScore, size = 48.dp, strokeWidth = 5.dp, ringColor = DreamColors.CyanPill)
        }

        if (dream.audioFilePath != null) {
            AmberAudioPlayerBar(isPlaying, progress, dream.audioDurationMs, onTogglePlay) {}
        }

        if (dream.content.isNotBlank()) {
            Text(dream.content, color = DreamColors.TextPrimary, fontSize = 15.sp, lineHeight = 22.sp)
        }

        OutlinedButton(
            onClick = onDelete,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF6B6B))
        ) {
            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Delete Dream")
        }
    }
}

@Composable
fun EmptyDreamsCard(onAdd: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DreamColors.CardDark)
            .clickable { onAdd() }
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = DreamColors.CyanPill, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(10.dp))
        Text("No dreams recorded yet", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            "Tap to write down a dream or record a voice memo right after waking up.",
            color = DreamColors.TextSecondary,
            fontSize = 13.sp
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.getDefault(), "%02d:%02d", min, sec)
}
