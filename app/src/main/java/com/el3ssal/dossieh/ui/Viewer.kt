package com.el3ssal.dossieh.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.el3ssal.dossieh.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class ViewerTarget(val uri: Uri, val name: String, val mimeType: String?)

/** A playlist of same-kind files so the viewer can swipe between them. */
data class ViewerSession(val items: List<ViewerTarget>, val index: Int)

enum class ViewerKind { IMAGE, VIDEO, AUDIO, PDF, TEXT, OTHER }

fun viewerKind(mimeType: String?, name: String): ViewerKind {
    val ext = name.substringAfterLast('.', "").lowercase()
    return when {
        mimeType?.startsWith("image/") == true -> ViewerKind.IMAGE
        mimeType?.startsWith("video/") == true -> ViewerKind.VIDEO
        mimeType?.startsWith("audio/") == true -> ViewerKind.AUDIO
        mimeType == "application/pdf" || ext == "pdf" -> ViewerKind.PDF
        mimeType?.startsWith("text/") == true ||
            ext in setOf(
                "txt", "md", "log", "json", "xml", "csv", "kt", "java",
                "py", "cpp", "c", "h", "js", "html", "css",
            ) -> ViewerKind.TEXT
        else -> ViewerKind.OTHER
    }
}

/** True when Dossieh can open the file itself instead of another app. */
fun isViewable(mimeType: String?, name: String): Boolean =
    viewerKind(mimeType, name) != ViewerKind.OTHER

/** Build a swipeable session from the visible list, same kind only. */
fun viewerSession(all: List<ViewerTarget>, tapped: ViewerTarget): ViewerSession {
    val kind = viewerKind(tapped.mimeType, tapped.name)
    val same = all.filter { viewerKind(it.mimeType, it.name) == kind }
    val index = same.indexOfFirst { it.uri == tapped.uri }.coerceAtLeast(0)
    return ViewerSession(if (same.isEmpty()) listOf(tapped) else same, index)
}

@Composable
fun ViewerScreen(session: ViewerSession, onBack: () -> Unit) {
    val first = session.items[session.index.coerceIn(0, session.items.lastIndex)]
    val kind = viewerKind(first.mimeType, first.name)
    var currentIndex by remember(session) { mutableIntStateOf(session.index) }
    val current = session.items[currentIndex.coerceIn(0, session.items.lastIndex)]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (kind) {
            ViewerKind.IMAGE -> ImagePager(session) { currentIndex = it }
            ViewerKind.VIDEO, ViewerKind.AUDIO -> PlayerViewer(
                session = session,
                audioOnly = kind == ViewerKind.AUDIO,
                onIndexChanged = { currentIndex = it },
            )
            ViewerKind.PDF -> PdfViewer(first)
            else -> TextViewer(first)
        }
        // Top bar sits below the status bar, over a readable gradient.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent),
                    ),
                )
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = Color.White,
                )
            }
            Text(
                text = current.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (session.items.size > 1) {
                Text(
                    text = "${currentIndex + 1} / ${session.items.size}",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun ImagePager(session: ViewerSession, onIndexChanged: (Int) -> Unit) {
    val pagerState = rememberPagerState(
        initialPage = session.index,
        pageCount = { session.items.size },
    )
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(pagerState.currentPage) {
        zoomed = false
        onIndexChanged(pagerState.currentPage)
    }
    HorizontalPager(
        state = pagerState,
        userScrollEnabled = !zoomed,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        ImagePage(session.items[page]) { isZoomed ->
            if (page == pagerState.currentPage) zoomed = isZoomed
        }
    }
}

@Composable
private fun ImagePage(target: ViewerTarget, onZoomChanged: (Boolean) -> Unit) {
    var scale by remember(target.uri) { mutableFloatStateOf(1f) }
    var offset by remember(target.uri) { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 6f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
        onZoomChanged(scale > 1.01f)
    }
    AsyncImage(
        model = target.uri,
        contentDescription = target.name,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(target.uri) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1.01f) 1f else 2.5f
                        if (scale == 1f) offset = Offset.Zero
                        onZoomChanged(scale > 1.01f)
                    },
                )
            }
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y,
            )
            .transformable(state),
    )
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

private fun formatTime(millis: Long): String {
    if (millis < 0) return "00:00"
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

@Composable
private fun PlayerViewer(
    session: ViewerSession,
    audioOnly: Boolean,
    onIndexChanged: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember(session) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItems(
                session.items.map { ExoMediaItem.fromUri(it.uri) },
                session.index,
                0L,
            )
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var speedIndex by remember { mutableIntStateOf(SPEEDS.indexOf(1f)) }
    var controlsVisible by remember { mutableStateOf(true) }
    var indicator by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableLongStateOf(0L) }
    var widthPx by remember { mutableIntStateOf(1) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(
                mediaItem: ExoMediaItem?,
                reason: Int,
            ) {
                onIndexChanged(player.currentMediaItemIndex)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            if (!scrubbing) position = player.currentPosition
            duration = player.duration.coerceAtLeast(0L)
            delay(250)
        }
    }
    LaunchedEffect(indicator) {
        if (indicator != null) {
            delay(700)
            indicator = null
        }
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs)
            .coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        indicator = if (deltaMs > 0) "+10s" else "−10s"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) },
    ) {
        if (audioOnly) {
            val current =
                session.items[player.currentMediaItemIndex.coerceIn(0, session.items.lastIndex)]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(40.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFF59E0B), Color(0xFFDB2777)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.LibraryMusic,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(104.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    text = current.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.weight(1.4f))
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        useController = false
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Gesture layer: swipe = next/previous, double-tap sides = ±10s,
        // double-tap center / single tap = play-pause / controls,
        // press-and-hold = 2x while held.
        var dragTotal by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(player) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            dragTotal += dragAmount
                            change.consume()
                        },
                        onDragEnd = {
                            if (abs(dragTotal) > 110f) {
                                if (dragTotal < 0) {
                                    if (player.hasNextMediaItem()) {
                                        player.seekToNextMediaItem()
                                    }
                                } else if (player.hasPreviousMediaItem()) {
                                    player.seekToPreviousMediaItem()
                                }
                            }
                            dragTotal = 0f
                        },
                    )
                }
                .pointerInput(player) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { offset ->
                            val rel = offset.x / widthPx
                            when {
                                rel < 0.4f -> seekBy(-10_000)
                                rel > 0.6f -> seekBy(10_000)
                                else -> {
                                    if (player.isPlaying) player.pause()
                                    else player.play()
                                }
                            }
                        },
                        onPress = {
                            val holdJob = scope.launch {
                                delay(450)
                                player.setPlaybackSpeed(2f)
                                indicator = "2×"
                            }
                            tryAwaitRelease()
                            holdJob.cancel()
                            player.setPlaybackSpeed(SPEEDS[speedIndex])
                            if (indicator == "2×") indicator = null
                        },
                    )
                },
        )

        indicator?.let { text ->
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            ) {
                Text(
                    text = text,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                        ),
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatTime(if (scrubbing) scrubPosition else position),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Slider(
                        value = if (duration > 0) {
                            ((if (scrubbing) scrubPosition else position)
                                .toFloat() / duration).coerceIn(0f, 1f)
                        } else {
                            0f
                        },
                        onValueChange = { fraction ->
                            scrubbing = true
                            scrubPosition = (fraction * duration).toLong()
                        },
                        onValueChangeFinished = {
                            player.seekTo(scrubPosition)
                            scrubbing = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF38BDF8),
                            activeTrackColor = Color(0xFF38BDF8),
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp),
                    )
                    Text(
                        text = "-" + formatTime(
                            (duration - if (scrubbing) scrubPosition else position)
                                .coerceAtLeast(0L),
                        ),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            speedIndex = (speedIndex + 1) % SPEEDS.size
                            player.setPlaybackSpeed(SPEEDS[speedIndex])
                            indicator = "${SPEEDS[speedIndex]}×"
                                .replace(".0×", "×")
                        },
                    ) {
                        Text(
                            text = "${SPEEDS[speedIndex]}×".replace(".0×", "×"),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            if (player.hasPreviousMediaItem()) {
                                player.seekToPreviousMediaItem()
                            }
                        },
                    ) {
                        Icon(
                            Icons.Filled.SkipPrevious,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0E7490)),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(
                            onClick = {
                                if (player.isPlaying) player.pause()
                                else player.play()
                            },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause
                                else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (player.hasNextMediaItem()) {
                                player.seekToNextMediaItem()
                            }
                        },
                    ) {
                        Icon(
                            Icons.Filled.SkipNext,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    // Keeps the transport centered opposite the speed button.
                    Spacer(Modifier.size(64.dp))
                }
            }
        }
    }
}

@Composable
private fun PdfViewer(target: ViewerTarget) {
    val context = LocalContext.current
    var pages by remember { mutableStateOf<List<Bitmap>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(target.uri) {
        pages = withContext(Dispatchers.IO) {
            runCatching {
                val descriptor: ParcelFileDescriptor =
                    context.contentResolver.openFileDescriptor(target.uri, "r")
                        ?: error("no descriptor")
                descriptor.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        (0 until renderer.pageCount).map { index ->
                            renderer.openPage(index).use { page ->
                                val width = 1080
                                val height = (width.toFloat() * page.height / page.width).toInt()
                                val bitmap = Bitmap.createBitmap(
                                    width, height, Bitmap.Config.ARGB_8888,
                                )
                                bitmap.eraseColor(android.graphics.Color.WHITE)
                                page.render(
                                    bitmap, null, null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                                )
                                bitmap
                            }
                        }
                    }
                }
            }.getOrElse {
                failed = true
                emptyList()
            }
        }
    }
    when {
        failed -> ViewerError()
        pages == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        else -> LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 64.dp),
        ) {
            itemsIndexed(pages.orEmpty()) { index, bitmap ->
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Text(
                    text = stringResource(
                        R.string.viewer_page, index + 1, pages?.size ?: 0,
                    ),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun TextViewer(target: ViewerTarget) {
    val context = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(target.uri) {
        text = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(target.uri)?.use { input ->
                    val buffer = ByteArray(512 * 1024)
                    val read = input.read(buffer)
                    if (read <= 0) "" else String(buffer, 0, read, Charsets.UTF_8)
                } ?: error("no stream")
            }.getOrElse {
                failed = true
                ""
            }
        }
    }
    when {
        failed -> ViewerError()
        text == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        else -> Text(
            text = text.orEmpty(),
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 64.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        )
    }
}

@Composable
private fun ViewerError() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.viewer_error),
            color = Color.White,
        )
    }
}
