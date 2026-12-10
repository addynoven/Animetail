package eu.kanade.tachiyomi.ui.reader

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.novel.NovelSource
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import org.jsoup.Jsoup
import tachiyomi.domain.history.manga.model.MangaHistoryUpdate
import tachiyomi.domain.items.chapter.model.Chapter
import tachiyomi.domain.items.chapter.model.ChapterUpdate
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class NovelReaderActivity : BaseActivity() {

    private val graph: AppGraph by lazy { metroGraph() }

    companion object {
        private const val EXTRA_MANGA_ID = "manga"
        private const val EXTRA_CHAPTER_ID = "chapter"

        fun newIntent(context: Context, mangaId: Long, chapterId: Long): Intent {
            return Intent(context, NovelReaderActivity::class.java).apply {
                putExtra(EXTRA_MANGA_ID, mangaId)
                putExtra(EXTRA_CHAPTER_ID, chapterId)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        }
    }

    private enum class NovelTheme(
        val label: String,
        val background: Color,
        val text: Color,
        val barSurface: Color,
        val barText: Color,
        val ttsHighlight: Color,
    ) {
        LIGHT(
            label = "Light",
            background = Color(0xFFFAFAFA),
            text = Color(0xFF1A1A1A),
            barSurface = Color(0xFFF0F0F0),
            barText = Color(0xFF1A1A1A),
            ttsHighlight = Color(0x223B82F6),
        ),
        SEPIA(
            label = "Sepia",
            background = Color(0xFFF4ECD8),
            text = Color(0xFF3E3121),
            barSurface = Color(0xFFE9DEC4),
            barText = Color(0xFF3E3121),
            ttsHighlight = Color(0x28B45309),
        ),
        DARK(
            label = "Dark",
            background = Color(0xFF18181B),
            text = Color(0xFFE4E4E7),
            barSurface = Color(0xFF27272A),
            barText = Color(0xFFF4F4F5),
            ttsHighlight = Color(0x3360A5FA),
        ),
        AMOLED(
            label = "AMOLED",
            background = Color(0xFF000000),
            text = Color(0xFFD4D4D8),
            barSurface = Color(0xFF121212),
            barText = Color(0xFFF4F4F5),
            ttsHighlight = Color(0x3360A5FA),
        ),
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val mangaId = intent.getLongExtra(EXTRA_MANGA_ID, -1L)
        val initialChapterId = intent.getLongExtra(EXTRA_CHAPTER_ID, -1L)
        if (mangaId == -1L) {
            finish()
            return
        }

        val prefs = graph.preferenceStore
        val themePref = prefs.getString("novel_reader_theme", NovelTheme.DARK.name)
        val fontSizePref = prefs.getFloat("novel_reader_font_size", 18f)
        val lineHeightPref = prefs.getFloat("novel_reader_line_height", 1.6f)
        val ttsSpeedPref = prefs.getFloat("novel_reader_tts_speed", 1.0f)
        val ttsPitchPref = prefs.getFloat("novel_reader_tts_pitch", 1.0f)

        setComposeContent {
            NovelReaderScreen(
                mangaId = mangaId,
                initialChapterId = initialChapterId,
                initialTheme = runCatching { NovelTheme.valueOf(themePref.get()) }.getOrDefault(NovelTheme.DARK),
                initialFontSize = fontSizePref.get(),
                initialLineHeight = lineHeightPref.get(),
                initialTtsSpeed = ttsSpeedPref.get(),
                initialTtsPitch = ttsPitchPref.get(),
                onSaveTheme = { themePref.set(it.name) },
                onSaveFontSize = { fontSizePref.set(it) },
                onSaveLineHeight = { lineHeightPref.set(it) },
                onSaveTtsSpeed = { ttsSpeedPref.set(it) },
                onSaveTtsPitch = { ttsPitchPref.set(it) },
                onBack = { finish() },
            )
        }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    @Composable
    private fun NovelReaderScreen(
        mangaId: Long,
        initialChapterId: Long,
        initialTheme: NovelTheme,
        initialFontSize: Float,
        initialLineHeight: Float,
        initialTtsSpeed: Float,
        initialTtsPitch: Float,
        onSaveTheme: (NovelTheme) -> Unit,
        onSaveFontSize: (Float) -> Unit,
        onSaveLineHeight: (Float) -> Unit,
        onSaveTtsSpeed: (Float) -> Unit,
        onSaveTtsPitch: (Float) -> Unit,
        onBack: () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val listState = rememberLazyListState()

        var mangaTitle by remember { mutableStateOf("") }
        var chapters by remember { mutableStateOf<List<Chapter>>(emptyList()) }
        var currentChapterIndex by remember { mutableIntStateOf(-1) }
        var novelSource by remember { mutableStateOf<NovelSource?>(null) }
        var incognito by remember { mutableStateOf(false) }

        var paragraphs by remember { mutableStateOf<List<String>>(emptyList()) }
        var isLoading by remember { mutableStateOf(true) }
        var errorMessage by remember { mutableStateOf<String?>(null) }

        var showBars by remember { mutableStateOf(false) }
        var showChaptersSheet by remember { mutableStateOf(false) }
        var showSettingsSheet by remember { mutableStateOf(false) }

        var theme by remember { mutableStateOf(initialTheme) }
        var fontSize by remember { mutableFloatStateOf(initialFontSize) }
        var lineHeight by remember { mutableFloatStateOf(initialLineHeight) }
        var ttsSpeed by remember { mutableFloatStateOf(initialTtsSpeed) }
        var ttsPitch by remember { mutableFloatStateOf(initialTtsPitch) }

        // TTS State
        var ttsReady by remember { mutableStateOf(false) }
        var isTtsActive by remember { mutableStateOf(false) }
        var isTtsPaused by remember { mutableStateOf(false) }
        var ttsParagraphIndex by remember { mutableIntStateOf(-1) }
        var sessionStartTime by remember { mutableStateOf(System.currentTimeMillis()) }

        var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }

        fun speakParagraph(index: Int, engine: TextToSpeech? = ttsEngine) {
            if (engine == null || !ttsReady || index !in paragraphs.indices) {
                isTtsActive = false
                isTtsPaused = false
                ttsParagraphIndex = -1
                return
            }
            ttsParagraphIndex = index
            isTtsActive = true
            isTtsPaused = false
            engine.setSpeechRate(ttsSpeed)
            engine.setPitch(ttsPitch)
            engine.speak(
                paragraphs[index],
                TextToSpeech.QUEUE_FLUSH,
                null,
                "para_$index",
            )
            scope.launch {
                listState.animateScrollToItem(index)
            }
        }

        fun stopTts() {
            ttsEngine?.stop()
            isTtsActive = false
            isTtsPaused = false
            ttsParagraphIndex = -1
        }

        DisposableEffect(Unit) {
            lateinit var tts: TextToSpeech
            tts = TextToSpeech(this@NovelReaderActivity) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts.language = Locale.getDefault()
                    ttsReady = true
                }
            }
            tts.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onError(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        val idx = utteranceId?.removePrefix("para_")?.toIntOrNull() ?: return
                        runOnUiThread {
                            if (isTtsActive && !isTtsPaused) {
                                val next = idx + 1
                                if (next < paragraphs.size) {
                                    speakParagraph(next, tts)
                                } else {
                                    stopTts()
                                }
                            }
                        }
                    }
                },
            )
            ttsEngine = tts
            onDispose {
                tts.stop()
                tts.shutdown()
            }
        }

        suspend fun markProgress(chapter: Chapter, paragraphIdx: Int, totalParagraphs: Int) {
            if (incognito) return
            val completed = totalParagraphs > 0 && paragraphIdx >= totalParagraphs - 2
            runCatching {
                graph.updateChapter.await(
                    ChapterUpdate(chapter.id) {
                        lastPageRead = paragraphIdx.toLong()
                        if (completed) read = true
                    },
                )
                val duration = (System.currentTimeMillis() - sessionStartTime).coerceAtLeast(0L)
                graph.upsertMangaHistory.await(
                    MangaHistoryUpdate(chapter.id, Date(), duration),
                )
            }
        }

        suspend fun loadChapterAt(index: Int) {
            val chapter = chapters.getOrNull(index) ?: return
            val source = novelSource ?: return
            stopTts()
            currentChapterIndex = index
            sessionStartTime = System.currentTimeMillis()
            isLoading = true
            errorMessage = null
            paragraphs = emptyList()

            runCatching {
                val sChapter = SChapter.create().apply {
                    url = chapter.url
                    name = chapter.name
                    chapter_number = chapter.chapterNumber.toFloat()
                }
                val html = source.getChapterText(sChapter)
                parseHtmlToParagraphs(html)
            }.onSuccess { parsed ->
                paragraphs = parsed
                isLoading = false
                val savedIdx = chapter.lastPageRead.toInt().coerceIn(0, (parsed.size - 1).coerceAtLeast(0))
                if (savedIdx > 0) {
                    listState.scrollToItem(savedIdx)
                } else {
                    listState.scrollToItem(0)
                }
            }.onFailure { err ->
                errorMessage = err.message ?: "Failed to load chapter"
                isLoading = false
            }
        }

        // Initial load
        LaunchedEffect(mangaId, initialChapterId) {
            val manga = graph.getManga.await(mangaId)
            if (manga == null) {
                errorMessage = "Novel not found"
                isLoading = false
                return@LaunchedEffect
            }
            mangaTitle = manga.title
            novelSource = graph.mangaSourceManager.get(manga.source) as? NovelSource
            incognito = graph.getMangaIncognitoState.await(manga.source)
            val allChapters = graph.getChaptersByMangaId.await(mangaId)
                .sortedWith(compareBy({ it.chapterNumber }, { it.sourceOrder }))
            chapters = allChapters

            if (novelSource == null || allChapters.isEmpty()) {
                errorMessage = if (novelSource == null) "Novel source not loaded" else "No chapters found"
                isLoading = false
                return@LaunchedEffect
            }

            val startIdx = allChapters.indexOfFirst { it.id == initialChapterId }
                .takeIf { it >= 0 } ?: 0
            loadChapterAt(startIdx)
        }

        // Save scroll progress
        LaunchedEffect(listState, currentChapterIndex, paragraphs) {
            snapshotFlow { listState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .collect { visibleIdx ->
                    val chapter = chapters.getOrNull(currentChapterIndex) ?: return@collect
                    if (paragraphs.isNotEmpty()) {
                        markProgress(chapter, visibleIdx, paragraphs.size)
                    }
                }
        }

        val currentChapter = chapters.getOrNull(currentChapterIndex)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(theme.background),
        ) {
            when {
                isLoading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = errorMessage ?: "Error",
                            color = theme.text,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { scope.launch { loadChapterAt(currentChapterIndex.coerceAtLeast(0)) } }) {
                            Text("Retry")
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 72.dp,
                            bottom = 140.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (currentChapter != null) {
                            item(key = "chapter_header") {
                                Text(
                                    text = currentChapter.name,
                                    color = theme.text,
                                    fontSize = (fontSize + 4f).sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = ((fontSize + 4f) * 1.3f).sp,
                                    modifier = Modifier.padding(bottom = 12.dp),
                                )
                            }
                        }

                        itemsIndexed(paragraphs) { index, paragraph ->
                            val isSpoken = isTtsActive && index == ttsParagraphIndex
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isSpoken) theme.ttsHighlight else Color.Transparent)
                                    .combinedClickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            if (isTtsActive) {
                                                // IReader signature UX: tap any paragraph to jump TTS there
                                                speakParagraph(index)
                                            } else {
                                                showBars = !showBars
                                            }
                                        },
                                        onLongClick = {
                                            // Long press starts TTS from this paragraph anytime
                                            speakParagraph(index)
                                        },
                                    )
                                    .padding(horizontal = if (isSpoken) 8.dp else 0.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = paragraph,
                                    color = theme.text,
                                    fontSize = fontSize.sp,
                                    lineHeight = (fontSize * lineHeight).sp,
                                )
                            }
                        }

                        item(key = "chapter_footer") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 24.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Button(
                                    enabled = currentChapterIndex > 0,
                                    onClick = { scope.launch { loadChapterAt(currentChapterIndex - 1) } },
                                ) {
                                    Text("Previous")
                                }
                                Button(
                                    enabled = currentChapterIndex in 0 until chapters.lastIndex,
                                    onClick = { scope.launch { loadChapterAt(currentChapterIndex + 1) } },
                                ) {
                                    Text("Next Chapter")
                                }
                            }
                        }
                    }
                }
            }

            // Top Bar
            AnimatedVisibility(
                visible = showBars,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Surface(
                    color = theme.barSurface.copy(alpha = 0.96f),
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = theme.barText,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mangaTitle,
                                color = theme.barText,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = currentChapter?.name ?: "",
                                color = theme.barText.copy(alpha = 0.75f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (paragraphs.isNotEmpty()) {
                            val pct = (((listState.firstVisibleItemIndex + 1).toFloat() / paragraphs.size) * 100)
                                .roundToInt().coerceIn(0, 100)
                            Text(
                                text = "$pct%",
                                color = theme.barText.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                        }
                    }
                }
            }

            // Clean LNReader + IReader Bottom Bar (no clutter, no floating TTS bubble)
            AnimatedVisibility(
                visible = showBars,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Surface(
                    color = theme.barSurface.copy(alpha = 0.96f),
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        // Prev / Progress Slider / Next
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                enabled = currentChapterIndex > 0,
                                onClick = { scope.launch { loadChapterAt(currentChapterIndex - 1) } },
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Previous chapter",
                                    tint = theme.barText,
                                )
                            }

                            val maxIdx = (paragraphs.size - 1).coerceAtLeast(1)
                            Slider(
                                value = listState.firstVisibleItemIndex.toFloat().coerceIn(0f, maxIdx.toFloat()),
                                onValueChange = { pos ->
                                    scope.launch { listState.scrollToItem(pos.roundToInt()) }
                                },
                                valueRange = 0f..maxIdx.toFloat(),
                                modifier = Modifier.weight(1f),
                            )

                            IconButton(
                                enabled = currentChapterIndex in 0 until chapters.lastIndex,
                                onClick = { scope.launch { loadChapterAt(currentChapterIndex + 1) } },
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Next chapter",
                                    tint = theme.barText,
                                )
                            }
                        }

                        // Clean 4-icon bar: Scroll Top, Chapters, TTS, Settings
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { scope.launch { listState.animateScrollToItem(0) } },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ArrowUpward,
                                    contentDescription = "Scroll to top",
                                    tint = theme.barText,
                                )
                            }

                            IconButton(onClick = { showChaptersSheet = true }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                                    contentDescription = "Chapters",
                                    tint = theme.barText,
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        if (!isTtsActive) {
                                            val startPara = listState.firstVisibleItemIndex.coerceIn(
                                                0,
                                                (paragraphs.size - 1).coerceAtLeast(0),
                                            )
                                            speakParagraph(startPara)
                                        } else if (isTtsPaused) {
                                            speakParagraph(ttsParagraphIndex.coerceAtLeast(0))
                                        } else {
                                            ttsEngine?.stop()
                                            isTtsPaused = true
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = when {
                                            !isTtsActive -> Icons.Default.RecordVoiceOver
                                            isTtsPaused -> Icons.Default.PlayArrow
                                            else -> Icons.Default.Pause
                                        },
                                        contentDescription = "TTS",
                                        tint = if (isTtsActive) MaterialTheme.colorScheme.primary else theme.barText,
                                    )
                                }
                                if (isTtsActive) {
                                    IconButton(onClick = { stopTts() }) {
                                        Icon(
                                            imageVector = Icons.Default.Stop,
                                            contentDescription = "Stop TTS",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }

                            IconButton(onClick = { showSettingsSheet = true }) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = "Reader settings",
                                    tint = theme.barText,
                                )
                            }
                        }
                    }
                }
            }

            // Chapters Bottom Sheet
            if (showChaptersSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showChaptersSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    Text(
                        text = "Chapters (${chapters.size})",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp),
                    ) {
                        itemsIndexed(chapters) { index, ch ->
                            val isCurrent = index == currentChapterIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showChaptersSheet = false
                                        scope.launch { loadChapterAt(index) }
                                    }
                                    .background(
                                        if (isCurrent) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = ch.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                    color = if (ch.read && !isCurrent) {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // Reader Settings Bottom Sheet (Typography, Theme, TTS)
            if (showSettingsSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showSettingsSheet = false },
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                            .navigationBarsPadding(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Reader Settings", style = MaterialTheme.typography.titleMedium)

                        Text("Theme", style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NovelTheme.entries.forEach { t ->
                                FilterChip(
                                    selected = theme == t,
                                    onClick = {
                                        theme = t
                                        onSaveTheme(t)
                                    },
                                    label = { Text(t.label) },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Font size", style = MaterialTheme.typography.labelLarge)
                            Text("${fontSize.roundToInt()} sp", style = MaterialTheme.typography.bodyMedium)
                        }
                        Slider(
                            value = fontSize,
                            onValueChange = {
                                fontSize = it
                                onSaveFontSize(it)
                            },
                            valueRange = 14f..28f,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Line height", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${((lineHeight * 10).roundToInt() / 10f)}x",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Slider(
                            value = lineHeight,
                            onValueChange = {
                                lineHeight = it
                                onSaveLineHeight(it)
                            },
                            valueRange = 1.2f..2.0f,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("TTS speed", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${((ttsSpeed * 10).roundToInt() / 10f)}x",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Slider(
                            value = ttsSpeed,
                            onValueChange = {
                                ttsSpeed = it
                                onSaveTtsSpeed(it)
                                ttsEngine?.setSpeechRate(it)
                            },
                            valueRange = 0.6f..2.0f,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("TTS pitch", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${((ttsPitch * 10).roundToInt() / 10f)}x",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Slider(
                            value = ttsPitch,
                            onValueChange = {
                                ttsPitch = it
                                onSaveTtsPitch(it)
                                ttsEngine?.setPitch(it)
                            },
                            valueRange = 0.7f..1.4f,
                        )

                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    private fun parseHtmlToParagraphs(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html)
        doc.select("script, style, noscript").remove()
        val blocks = doc.select("p, h1, h2, h3, h4, h5, h6, li, blockquote, pre")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
        if (blocks.isNotEmpty()) return blocks
        return doc.body().wholeText()
            .split(Regex("\\r?\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
