package com.el3ssal.dossieh.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.text.format.Formatter
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.activity.compose.BackHandler
import coil.compose.AsyncImage
import com.el3ssal.dossieh.R
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

data class ViewerTarget(
    val uri: Uri,
    val name: String,
    val mimeType: String?,
    val sizeBytes: Long = 0L,
)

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

/** file:// uris must go through FileProvider before leaving the app. */
internal fun shareableUri(context: Context, uri: Uri): Uri =
    if (uri.scheme == "file") {
        FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", File(uri.path.orEmpty()),
        )
    } else {
        uri
    }

/** Share any viewer file through the system chooser, with uri grants. */
private fun shareTarget(context: Context, target: ViewerTarget, fallbackMime: String) {
    runCatching {
        val uri = shareableUri(context, target.uri)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = target.mimeType ?: fallbackMime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(target.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, target.name).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(
            context, context.getString(R.string.open_failed), Toast.LENGTH_SHORT,
        ).show()
    }
}

/** Open any viewer file in another app, with uri grants. */
private fun openWithTarget(context: Context, target: ViewerTarget, fallbackMime: String) {
    runCatching {
        val uri = shareableUri(context, target.uri)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, target.mimeType ?: fallbackMime)
            clipData = ClipData.newRawUri(target.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, target.name).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(
            context, context.getString(R.string.open_failed), Toast.LENGTH_SHORT,
        ).show()
    }
}

/** "Set as" (wallpaper / contact photo) for an image. */
private fun setAsTarget(context: Context, target: ViewerTarget) {
    runCatching {
        val uri = shareableUri(context, target.uri)
        val intent = Intent(Intent.ACTION_ATTACH_DATA).apply {
            setDataAndType(uri, target.mimeType ?: "image/*")
            putExtra("mimeType", target.mimeType ?: "image/*")
            clipData = ClipData.newRawUri(target.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            intent, context.getString(R.string.action_set_as),
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
    }.onFailure {
        Toast.makeText(
            context, context.getString(R.string.open_failed), Toast.LENGTH_SHORT,
        ).show()
    }
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return ctx as? Activity
}

// ---------------------------------------------------------- video thumbnails

/**
 * Coil has no video decoder in this build, so video thumbnails come from
 * Android itself: ContentResolver.loadThumbnail on API 29+, otherwise a
 * MediaMetadataRetriever frame. Results are memory-cached; loading runs on
 * IO so grids stay smooth.
 */
private object VideoThumbCache {
    // Bounded by bytes (~32MB), not entry count: 240 full frames could
    // otherwise hold hundreds of MB on low-RAM phones.
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            value.allocationByteCount
    }

    private fun key(uri: Uri, targetSize: Int) = "$uri@$targetSize"
    fun get(uri: Uri, targetSize: Int): Bitmap? =
        synchronized(cache) { cache.get(key(uri, targetSize)) }
    fun put(uri: Uri, targetSize: Int, bitmap: Bitmap) {
        synchronized(cache) { cache.put(key(uri, targetSize), bitmap) }
    }
}

private fun loadVideoThumbnail(context: Context, uri: Uri, targetSize: Int): Bitmap? {
    VideoThumbCache.get(uri, targetSize)?.let { return it }
    val bitmap = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            uri.scheme == "content"
        ) {
            context.contentResolver.loadThumbnail(uri, Size(targetSize, targetSize), null)
        } else {
            null
        }
    }.getOrNull() ?: runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            if (uri.scheme == "file") {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            val frame = retriever.getFrameAtTime(
                1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            ) ?: retriever.frameAtTime
            frame?.let { scaleDown(it, targetSize) }
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()
    if (bitmap != null) VideoThumbCache.put(uri, targetSize, bitmap)
    return bitmap
}

private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
    val largest = maxOf(bitmap.width, bitmap.height)
    if (largest <= maxSide) return bitmap
    val ratio = maxSide.toFloat() / largest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * ratio).roundToInt().coerceAtLeast(1),
        (bitmap.height * ratio).roundToInt().coerceAtLeast(1),
        true,
    )
}

@Composable
fun VideoThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    // Grid/row thumbs are small on screen; only the preview asks for more.
    targetSize: Int = 256,
) {
    val context = LocalContext.current
    var bitmap by remember(uri, targetSize) {
        mutableStateOf(VideoThumbCache.get(uri, targetSize))
    }
    LaunchedEffect(uri, targetSize) {
        if (bitmap == null) {
            bitmap = withContext(Dispatchers.IO) {
                loadVideoThumbnail(context.applicationContext, uri, targetSize)
            }
        }
    }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Filled.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(36.dp),
            )
        }
    }
}

// ------------------------------------------------------------- audio control

/**
 * App-level audio player. It outlives the full-screen viewer so playback
 * continues in the mini-player bar; only the mini-player close button (or a
 * new audio session) stops it.
 */
object AudioPlayback {
    var session by mutableStateOf<ViewerSession?>(null)
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var speedIndex by mutableIntStateOf(SPEEDS.indexOf(1f))
    // Shuffle/repeat live here so the mini-player and next/previous
    // respect them too; they survive stop() for the next session.
    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set

    var player: ExoPlayer? by mutableStateOf(null)
        private set

    val isActive: Boolean get() = player != null && session != null
    val currentTarget: ViewerTarget?
        get() = session?.items?.getOrNull(currentIndex)

    fun start(context: Context, newSession: ViewerSession, resume: Boolean) {
        val existing = player
        val samePlaylist = session?.items?.map { it.uri } ==
            newSession.items.map { it.uri }
        if (existing != null && samePlaylist) {
            existing.shuffleModeEnabled = shuffleEnabled
            existing.repeatMode = repeatMode
            session = newSession
            if (newSession.index != currentIndex) {
                existing.seekTo(newSession.index, 0L)
                currentIndex = newSession.index
            }
            if (resume) existing.play()
            return
        }
        existing?.release()
        val created = ExoPlayer.Builder(context.applicationContext).build()
        created.addListener(object : Player.Listener {
            override fun onMediaItemTransition(
                mediaItem: ExoMediaItem?,
                reason: Int,
            ) {
                currentIndex = created.currentMediaItemIndex
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        })
        created.setMediaItems(
            newSession.items.map { ExoMediaItem.fromUri(it.uri) },
            newSession.index,
            0L,
        )
        created.shuffleModeEnabled = shuffleEnabled
        created.repeatMode = repeatMode
        created.setPlaybackSpeed(SPEEDS[speedIndex])
        created.prepare()
        created.playWhenReady = resume
        player = created
        session = newSession
        currentIndex = newSession.index
        isPlaying = resume
    }

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        player?.shuffleModeEnabled = shuffleEnabled
    }

    /** Cycles repeat: off -> all -> one -> off. */
    fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        player?.repeatMode = repeatMode
    }

    fun toggle() {
        val current = player ?: return
        if (current.isPlaying) current.pause() else current.play()
    }

    fun next() {
        val current = player ?: return
        if (current.hasNextMediaItem()) current.seekToNextMediaItem()
    }

    fun previous() {
        val current = player ?: return
        if (current.hasPreviousMediaItem()) current.seekToPreviousMediaItem()
    }

    fun stop() {
        player?.release()
        player = null
        session = null
        currentIndex = 0
        isPlaying = false
    }
}

/** Bottom bar shown while audio keeps playing outside the viewer. */
@Composable
fun AudioMiniPlayer(onOpen: (ViewerSession) -> Unit) {
    val target = AudioPlayback.currentTarget ?: return
    if (!AudioPlayback.isActive) return
    var swipeX by remember { mutableFloatStateOf(0f) }
    val closeThresholdPx = with(LocalDensity.current) { 96.dp.toPx() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer(translationX = swipeX)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (abs(swipeX) > closeThresholdPx) AudioPlayback.stop()
                        swipeX = 0f
                    },
                    onDragCancel = { swipeX = 0f },
                ) { change, dragAmount ->
                    swipeX += dragAmount
                    change.consume()
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    AudioPlayback.session?.let { session ->
                        onOpen(session.copy(index = AudioPlayback.currentIndex))
                    }
                }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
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
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.size(12.dp))
            Text(
                text = target.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { AudioPlayback.previous() }) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = null)
            }
            IconButton(onClick = { AudioPlayback.toggle() }) {
                Icon(
                    if (AudioPlayback.isPlaying) Icons.Filled.Pause
                    else Icons.Filled.PlayArrow,
                    contentDescription = null,
                )
            }
            IconButton(onClick = { AudioPlayback.next() }) {
                Icon(Icons.Filled.SkipNext, contentDescription = null)
            }
            IconButton(onClick = { AudioPlayback.stop() }) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.mini_close),
                )
            }
        }
    }
}

// ------------------------------------------------------------------- viewer

@Composable
fun ViewerScreen(
    session: ViewerSession,
    audioResume: Boolean = true,
    onBack: () -> Unit,
) {
    val first = session.items[session.index.coerceIn(0, session.items.lastIndex)]
    val kind = viewerKind(first.mimeType, first.name)
    var currentIndex by remember(session) { mutableIntStateOf(session.index) }
    var chromeVisible by remember(session) { mutableStateOf(true) }
    var locked by remember(session) { mutableStateOf(false) }
    val current = session.items[currentIndex.coerceIn(0, session.items.lastIndex)]
    val showChrome = chromeVisible && !locked
    // While locked, system back does nothing; only the unlock button works.
    BackHandler(enabled = locked) { }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when (kind) {
            ViewerKind.IMAGE -> ImagePager(
                session = session,
                chromeVisible = showChrome,
                onToggleChrome = { chromeVisible = !chromeVisible },
                onChromeVisibleChange = { chromeVisible = it },
                onIndexChanged = { currentIndex = it },
            )
            ViewerKind.VIDEO -> VideoViewer(
                session = session,
                chromeVisible = showChrome,
                locked = locked,
                onLockedChange = { locked = it },
                onToggleChrome = { chromeVisible = !chromeVisible },
                onIndexChanged = { currentIndex = it },
            )
            ViewerKind.AUDIO -> AudioViewer(
                session = session,
                resume = audioResume,
                chromeVisible = showChrome,
                locked = locked,
                onLockedChange = { locked = it },
                onToggleChrome = { chromeVisible = !chromeVisible },
                onIndexChanged = { currentIndex = it },
                onMinimize = onBack,
            )
            ViewerKind.PDF -> PdfViewer(first)
            ViewerKind.TEXT -> TextViewer(first)
            ViewerKind.OTHER -> ViewerError()
        }
        // Share / open-with for document-like viewers too.
        if (kind == ViewerKind.PDF || kind == ViewerKind.TEXT ||
            kind == ViewerKind.OTHER
        ) {
            FileActionsBar(
                target = current,
                fallbackMime = when (kind) {
                    ViewerKind.PDF -> "application/pdf"
                    ViewerKind.TEXT -> "text/plain"
                    else -> "*/*"
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        // Top bar sits below the status bar, over a readable gradient.
        // Images/players toggle it with a tap; PDF/text always show it.
        if (showChrome || kind == ViewerKind.PDF || kind == ViewerKind.TEXT ||
            kind == ViewerKind.OTHER
        ) {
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
}

// -------------------------------------------------------------------- image

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImagePager(
    session: ViewerSession,
    chromeVisible: Boolean,
    onToggleChrome: () -> Unit,
    onChromeVisibleChange: (Boolean) -> Unit,
    onIndexChanged: (Int) -> Unit,
) {
    val pagerState = rememberPagerState(
        initialPage = session.index,
        pageCount = { session.items.size },
    )
    var zoomed by remember { mutableStateOf(false) }
    // View rotation (degrees) for one page only; swiping to another image
    // starts it unrotated. The file itself is never modified.
    var rotationPage by remember { mutableIntStateOf(session.index) }
    var rotation by remember { mutableIntStateOf(0) }
    LaunchedEffect(pagerState.currentPage) {
        zoomed = false
        onIndexChanged(pagerState.currentPage)
    }
    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage != rotationPage) rotation = 0
    }
    // Slideshow: auto-advance every 3s, looping; a tap stops it.
    var slideshow by remember(session) { mutableStateOf(false) }
    LaunchedEffect(slideshow) {
        if (!slideshow || session.items.size < 2) return@LaunchedEffect
        while (true) {
            delay(3_000)
            val next = (pagerState.currentPage + 1) % session.items.size
            pagerState.animateScrollToPage(next)
        }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !zoomed,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            ImagePage(
                target = session.items[page],
                rotation = if (page == rotationPage) rotation else 0,
                onToggleChrome = {
                    if (slideshow) {
                        slideshow = false
                        onChromeVisibleChange(true)
                    } else {
                        onToggleChrome()
                    }
                },
            ) { isZoomed ->
                if (page == pagerState.currentPage) zoomed = isZoomed
            }
        }
        if (slideshow) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "▶ " + stringResource(R.string.action_slideshow),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        if (chromeVisible) {
            ImageActions(
                target = session.items[pagerState.currentPage],
                slideshow = slideshow,
                onSlideshow = {
                    if (session.items.size > 1) {
                        slideshow = true
                        onChromeVisibleChange(false)
                    }
                },
                onRotate = {
                    val base =
                        if (rotationPage == pagerState.currentPage) rotation
                        else 0
                    rotationPage = pagerState.currentPage
                    rotation = (base + 90) % 360
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ImagePage(
    target: ViewerTarget,
    rotation: Int,
    onToggleChrome: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    var scale by remember(target.uri) { mutableFloatStateOf(1f) }
    var offset by remember(target.uri) { mutableStateOf(Offset.Zero) }
    val state = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 6f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
        onZoomChanged(scale > 1.01f)
    }
    // Gestures live on the full-screen box so tap/pinch work everywhere,
    // even when the image box is dimension-swapped for 90/270 rotation.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(target.uri) {
                detectTapGestures(
                    onTap = { onToggleChrome() },
                    onDoubleTap = {
                        scale = if (scale > 1.01f) 1f else 2.5f
                        if (scale == 1f) offset = Offset.Zero
                        onZoomChanged(scale > 1.01f)
                    },
                )
            }
            // Pan only while zoomed; at 1x horizontal drags belong to the
            // pager so swiping between images always works.
            .transformable(state, canPan = { scale > 1.01f }),
        contentAlignment = Alignment.Center,
    ) {
        val sideways = rotation % 180 != 0
        AsyncImage(
            model = target.uri,
            contentDescription = target.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                // Rotating a W x H box by 90 degrees makes it H x W on
                // screen; laying the image out in an H x W box first means
                // the rotated result fits the screen exactly, unclipped.
                .then(
                    if (sideways) Modifier.size(maxHeight, maxWidth)
                    else Modifier.fillMaxSize(),
                )
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                    rotationZ = rotation.toFloat(),
                ),
        )
    }
}

@Composable
private fun ImageActions(
    target: ViewerTarget,
    slideshow: Boolean,
    onSlideshow: () -> Unit,
    onRotate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showDetails by remember(target.uri) { mutableStateOf(false) }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                ),
            )
            .navigationBarsPadding()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ImageAction(Icons.Filled.Share, R.string.action_share) {
            shareTarget(context, target, "image/*")
        }
        ImageAction(Icons.Filled.Wallpaper, R.string.action_set_as) {
            setAsTarget(context, target)
        }
        ImageAction(Icons.Filled.OpenInNew, R.string.action_open_with) {
            openWithTarget(context, target, "image/*")
        }
        ImageAction(
            Icons.Filled.Slideshow,
            R.string.action_slideshow,
            active = slideshow,
        ) {
            onSlideshow()
        }
        ImageAction(Icons.Filled.RotateRight, R.string.action_rotate) {
            onRotate()
        }
        ImageAction(Icons.Filled.Info, R.string.action_details) {
            showDetails = true
        }
    }
    if (showDetails) {
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text(target.name) },
            text = {
                Column {
                    if (target.sizeBytes > 0) {
                        Text(
                            stringResource(
                                R.string.details_size,
                                Formatter.formatFileSize(context, target.sizeBytes),
                            ),
                        )
                    }
                    target.mimeType?.let { mime ->
                        Text(stringResource(R.string.details_type, mime))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDetails = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

/** Bottom share / open-with bar for PDF, text and other files. */
@Composable
private fun FileActionsBar(
    target: ViewerTarget,
    fallbackMime: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                ),
            )
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ImageAction(Icons.Filled.Share, R.string.action_share) {
            shareTarget(context, target, fallbackMime)
        }
        ImageAction(Icons.Filled.OpenInNew, R.string.action_open_with) {
            openWithTarget(context, target, fallbackMime)
        }
    }
}

@Composable
private fun ImageAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    labelRes: Int,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = if (active) Color(0xFF38BDF8) else Color.White
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(labelRes),
            color = tint,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

// ------------------------------------------------------------------ players

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

private fun formatTime(millis: Long): String {
    if (millis < 0) return "00:00"
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(Locale.US, hours, minutes, seconds)
    } else {
        "%02d:%02d".format(Locale.US, minutes, seconds)
    }
}

private fun speedLabel(speed: Float): String =
    "${speed}×".replace(".0×", "×")

@Composable
private fun VideoViewer(
    session: ViewerSession,
    chromeVisible: Boolean,
    locked: Boolean,
    onLockedChange: (Boolean) -> Unit,
    onToggleChrome: () -> Unit,
    onIndexChanged: (Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Opens on the thumbnail preview; playback starts only on play.
    var started by remember(session) { mutableStateOf(false) }
    var currentPage by remember(session) { mutableIntStateOf(session.index) }
    var speedIndex by remember(session) { mutableIntStateOf(SPEEDS.indexOf(1f)) }
    val pagerState = rememberPagerState(
        initialPage = session.index,
        pageCount = { session.items.size },
    )
    val player = remember(session) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItems(
                session.items.map { ExoMediaItem.fromUri(it.uri) },
                session.index,
                0L,
            )
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(
                mediaItem: ExoMediaItem?,
                reason: Int,
            ) {
                currentPage = player.currentMediaItemIndex
                onIndexChanged(player.currentMediaItemIndex)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(pagerState.currentPage) {
        if (!started) {
            currentPage = pagerState.currentPage
            onIndexChanged(pagerState.currentPage)
        }
    }
    // Rotate button forces landscape/portrait; leaving the viewer always
    // restores the system default (unspecified) orientation.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    DisposableEffect(Unit) {
        onDispose {
            context.findActivity()?.requestedOrientation =
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    fun toggleOrientation() {
        val activity = context.findActivity() ?: return
        activity.requestedOrientation =
            if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
    }

    fun playPage(page: Int) {
        if (player.currentMediaItemIndex != page) player.seekTo(page, 0L)
        player.play()
        started = true
        currentPage = page
        onIndexChanged(page)
    }

    Box(Modifier.fillMaxSize()) {
        if (!started) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !locked,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTapGestures(onTap = { onToggleChrome() })
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    VideoThumbnail(
                        uri = session.items[page].uri,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                        targetSize = 720,
                    )
                    if (chromeVisible) {
                        Box(
                            modifier = Modifier
                                .size(84.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconButton(
                                onClick = { playPage(page) },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (chromeVisible) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.85f),
                                ),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            shareTarget(
                                context,
                                session.items[pagerState.currentPage],
                                "video/*",
                            )
                        },
                    ) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = stringResource(
                                R.string.action_share,
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            openWithTarget(
                                context,
                                session.items[pagerState.currentPage],
                                "video/*",
                            )
                        },
                    ) {
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = stringResource(
                                R.string.action_open_with,
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    (pagerState.currentPage - 1)
                                        .coerceAtLeast(0),
                                )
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
                    IconButton(
                        onClick = { playPage(pagerState.currentPage) },
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    (pagerState.currentPage + 1)
                                        .coerceAtMost(session.items.lastIndex),
                                )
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
                    IconButton(onClick = { toggleOrientation() }) {
                        Icon(
                            Icons.Filled.ScreenRotation,
                            contentDescription = stringResource(
                                R.string.rotate_screen,
                            ),
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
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
            PlayerChrome(
                player = player,
                chromeVisible = chromeVisible,
                locked = locked,
                speedIndex = speedIndex,
                onSpeedIndexChange = { speedIndex = it },
                onToggleChrome = onToggleChrome,
                onMinimize = null,
                onRotateScreen = { toggleOrientation() },
                extraActions = {
                    val target = session.items[
                        currentPage.coerceIn(0, session.items.lastIndex)
                    ]
                    IconButton(onClick = {
                        shareTarget(context, target, "video/*")
                    }) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = stringResource(
                                R.string.action_share,
                            ),
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = {
                        openWithTarget(context, target, "video/*")
                    }) {
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = stringResource(
                                R.string.action_open_with,
                            ),
                            tint = Color.White,
                        )
                    }
                },
            )
        }
        LockButton(
            locked = locked,
            onToggle = { onLockedChange(!locked) },
            modifier = Modifier.align(Alignment.TopEnd),
        )
        if (locked) {
            // Swallow every touch except the lock button above.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        // Consume taps AND drags so nothing underneath moves.
                        detectDragGestures { change, _ -> change.consume() }
                    }
                    .pointerInput(Unit) { detectTapGestures { } },
            )
            LockButton(
                locked = true,
                onToggle = { onLockedChange(false) },
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

@Composable
private fun AudioViewer(
    session: ViewerSession,
    resume: Boolean,
    chromeVisible: Boolean,
    locked: Boolean,
    onLockedChange: (Boolean) -> Unit,
    onToggleChrome: () -> Unit,
    onIndexChanged: (Int) -> Unit,
    onMinimize: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(session) {
        AudioPlayback.start(context, session, resume)
    }
    LaunchedEffect(AudioPlayback.currentIndex) {
        onIndexChanged(AudioPlayback.currentIndex)
    }
    // Art shrinks in landscape / on small screens so controls never overlap.
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val artSize = minOf(config.screenWidthDp, config.screenHeightDp)
        .times(0.55f).coerceIn(120f, 220f).dp
    val player = AudioPlayback.player
    val current = AudioPlayback.currentTarget
        ?: session.items[session.index.coerceIn(0, session.items.lastIndex)]

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(artSize)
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
        if (player != null) {
            PlayerChrome(
                player = player,
                chromeVisible = chromeVisible,
                locked = locked,
                speedIndex = AudioPlayback.speedIndex,
                onSpeedIndexChange = { AudioPlayback.speedIndex = it },
                onToggleChrome = onToggleChrome,
                onMinimize = onMinimize,
                onRotateScreen = null,
                extraActions = {
                    val accent = Color(0xFF38BDF8)
                    val inactive = Color.White.copy(alpha = 0.55f)
                    IconButton(onClick = { AudioPlayback.toggleShuffle() }) {
                        Icon(
                            Icons.Filled.Shuffle,
                            contentDescription = stringResource(
                                R.string.action_shuffle,
                            ),
                            tint = if (AudioPlayback.shuffleEnabled) {
                                accent
                            } else {
                                inactive
                            },
                        )
                    }
                    IconButton(onClick = { AudioPlayback.cycleRepeat() }) {
                        Icon(
                            if (AudioPlayback.repeatMode ==
                                Player.REPEAT_MODE_ONE
                            ) {
                                Icons.Filled.RepeatOne
                            } else {
                                Icons.Filled.Repeat
                            },
                            contentDescription = stringResource(
                                when (AudioPlayback.repeatMode) {
                                    Player.REPEAT_MODE_ALL ->
                                        R.string.repeat_all
                                    Player.REPEAT_MODE_ONE ->
                                        R.string.repeat_one
                                    else -> R.string.repeat_off
                                },
                            ),
                            tint = if (AudioPlayback.repeatMode ==
                                Player.REPEAT_MODE_OFF
                            ) {
                                inactive
                            } else {
                                accent
                            },
                        )
                    }
                    IconButton(onClick = {
                        shareTarget(context, current, "audio/*")
                    }) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = stringResource(
                                R.string.action_share,
                            ),
                            tint = Color.White,
                        )
                    }
                    IconButton(onClick = {
                        openWithTarget(context, current, "audio/*")
                    }) {
                        Icon(
                            Icons.Filled.OpenInNew,
                            contentDescription = stringResource(
                                R.string.action_open_with,
                            ),
                            tint = Color.White,
                        )
                    }
                },
            )
        }
        LockButton(
            locked = locked,
            onToggle = { onLockedChange(!locked) },
            modifier = Modifier.align(Alignment.TopEnd),
        )
        if (locked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        // Consume taps AND drags so nothing underneath moves.
                        detectDragGestures { change, _ -> change.consume() }
                    }
                    .pointerInput(Unit) { detectTapGestures { } },
            )
            LockButton(
                locked = true,
                onToggle = { onLockedChange(false) },
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }
    }
}

@Composable
private fun LockButton(
    locked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 64.dp, end = 14.dp)
            .size(46.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick = onToggle, modifier = Modifier.fillMaxSize()) {
            Icon(
                if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                contentDescription = stringResource(
                    if (locked) R.string.unlock else R.string.lock,
                ),
                tint = Color.White,
            )
        }
    }
}

private enum class DragMode { SEEK, VOLUME, BRIGHTNESS, MINIMIZE }

/**
 * Shared player gestures + bottom controls.
 * Horizontal drag seeks the timeline, vertical drag on the right half is
 * volume, on the left half brightness; audio also minimizes on a downward
 * drag from the center. Double-tap sides ±10s, center play/pause, single
 * tap toggles chrome, press-and-hold is 2x while held.
 */
@Composable
private fun PlayerChrome(
    player: ExoPlayer,
    chromeVisible: Boolean,
    locked: Boolean,
    speedIndex: Int,
    onSpeedIndexChange: (Int) -> Unit,
    onToggleChrome: () -> Unit,
    onMinimize: (() -> Unit)?,
    onRotateScreen: (() -> Unit)?,
    extraActions: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isPlaying by remember(player) { mutableStateOf(player.isPlaying) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var indicator by remember { mutableStateOf<String?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableLongStateOf(0L) }
    var widthPx by remember { mutableIntStateOf(1) }
    var heightPx by remember { mutableIntStateOf(1) }
    var dragMode by remember { mutableStateOf<DragMode?>(null) }
    var seekPreview by remember { mutableLongStateOf(-1L) }

    // Restore the window brightness we may have changed, on leaving.
    DisposableEffect(Unit) {
        val window = context.findActivity()?.window
        val original = window?.attributes?.screenBrightness ?: -1f
        onDispose {
            window?.let {
                val attrs = it.attributes
                attrs.screenBrightness = original
                it.attributes = attrs
            }
        }
    }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            if (!scrubbing && dragMode != DragMode.SEEK) {
                position = player.currentPosition
            }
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
            .onSizeChanged {
                widthPx = it.width.coerceAtLeast(1)
                heightPx = it.height.coerceAtLeast(1)
            },
    ) {
        if (!locked) {
            var startX by remember { mutableFloatStateOf(0f) }
            var totalDx by remember { mutableFloatStateOf(0f) }
            var totalDy by remember { mutableFloatStateOf(0f) }
            var startPosition by remember { mutableLongStateOf(0L) }
            var startVolume by remember { mutableFloatStateOf(0f) }
            var startBrightness by remember { mutableFloatStateOf(0.5f) }
            val audioManager = remember {
                context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(player, onMinimize) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                startX = offset.x
                                totalDx = 0f
                                totalDy = 0f
                                dragMode = null
                                startPosition = player.currentPosition
                                val maxVolume = audioManager
                                    ?.getStreamMaxVolume(
                                        AudioManager.STREAM_MUSIC,
                                    ) ?: 1
                                startVolume = (audioManager?.getStreamVolume(
                                    AudioManager.STREAM_MUSIC,
                                ) ?: 0).toFloat() / maxVolume.coerceAtLeast(1)
                                val windowBrightness = context.findActivity()
                                    ?.window?.attributes?.screenBrightness
                                    ?: -1f
                                startBrightness =
                                    if (windowBrightness in 0f..1f) {
                                        windowBrightness
                                    } else {
                                        0.5f
                                    }
                            },
                            onDragEnd = {
                                if (dragMode == DragMode.SEEK &&
                                    seekPreview >= 0
                                ) {
                                    player.seekTo(seekPreview)
                                    position = seekPreview
                                }
                                if (dragMode == DragMode.MINIMIZE &&
                                    totalDy > 140f
                                ) {
                                    onMinimize?.invoke()
                                }
                                seekPreview = -1L
                                dragMode = null
                            },
                            onDragCancel = {
                                seekPreview = -1L
                                dragMode = null
                            },
                            onDrag = { change, dragAmount ->
                                totalDx += dragAmount.x
                                totalDy += dragAmount.y
                                if (dragMode == null &&
                                    maxOf(abs(totalDx), abs(totalDy)) > 24f
                                ) {
                                    dragMode = when {
                                        abs(totalDx) > abs(totalDy) ->
                                            DragMode.SEEK
                                        onMinimize != null && totalDy > 0 &&
                                            startX > widthPx / 3f &&
                                            startX < widthPx * 2f / 3f ->
                                            DragMode.MINIMIZE
                                        startX > widthPx / 2f ->
                                            DragMode.VOLUME
                                        else -> DragMode.BRIGHTNESS
                                    }
                                }
                                when (dragMode) {
                                    DragMode.SEEK -> {
                                        val total = player.duration
                                            .coerceAtLeast(0L)
                                        if (total > 0) {
                                            val target = (startPosition +
                                                (totalDx / widthPx * total)
                                                    .toLong())
                                                .coerceIn(0L, total)
                                            // Preview only; the real seek
                                            // happens on release.
                                            seekPreview = target
                                            position = target
                                            indicator = formatTime(target) +
                                                " / " + formatTime(total)
                                        }
                                    }
                                    DragMode.VOLUME -> {
                                        val fraction = (startVolume -
                                            totalDy / heightPx)
                                            .coerceIn(0f, 1f)
                                        val maxVolume = audioManager
                                            ?.getStreamMaxVolume(
                                                AudioManager.STREAM_MUSIC,
                                            ) ?: 1
                                        audioManager?.setStreamVolume(
                                            AudioManager.STREAM_MUSIC,
                                            (fraction * maxVolume)
                                                .roundToInt()
                                                .coerceIn(0, maxVolume),
                                            0,
                                        )
                                        indicator = "🔊 " +
                                            "${(fraction * 100).roundToInt()}%"
                                    }
                                    DragMode.BRIGHTNESS -> {
                                        val fraction = (startBrightness -
                                            totalDy / heightPx)
                                            .coerceIn(0.01f, 1f)
                                        context.findActivity()?.window?.let {
                                            val attrs = it.attributes
                                            attrs.screenBrightness = fraction
                                            it.attributes = attrs
                                        }
                                        indicator = "☀️ " +
                                            "${(fraction * 100).roundToInt()}%"
                                    }
                                    else -> Unit
                                }
                                if (dragMode != null) change.consume()
                            },
                        )
                    }
                    .pointerInput(player) {
                        detectTapGestures(
                            onTap = { onToggleChrome() },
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
                                var holdApplied = false
                                val holdJob = scope.launch {
                                    delay(450)
                                    if (dragMode == null) {
                                        holdApplied = true
                                        player.setPlaybackSpeed(2f)
                                        indicator = "2×"
                                    }
                                }
                                tryAwaitRelease()
                                holdJob.cancel()
                                if (holdApplied) {
                                    player.setPlaybackSpeed(SPEEDS[speedIndex])
                                    if (indicator == "2×") indicator = null
                                }
                            },
                        )
                    },
            )
        }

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

        if (chromeVisible) {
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
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                if (extraActions != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.weight(1f))
                        extraActions()
                    }
                }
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
                            val next = (speedIndex + 1) % SPEEDS.size
                            onSpeedIndexChange(next)
                            player.setPlaybackSpeed(SPEEDS[next])
                            indicator = speedLabel(SPEEDS[next])
                        },
                    ) {
                        Text(
                            text = speedLabel(SPEEDS[speedIndex]),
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
                    // Rotate (video) opposite the speed button, keeping the
                    // transport centered; audio keeps a plain spacer.
                    if (onRotateScreen != null) {
                        IconButton(onClick = onRotateScreen) {
                            Icon(
                                Icons.Filled.ScreenRotation,
                                contentDescription = stringResource(
                                    R.string.rotate_screen,
                                ),
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.size(64.dp))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- pdf / text

/**
 * Lazy PDF: pages render on demand as they scroll into view, into a small
 * byte-bounded cache. A 500-page PDF no longer renders (or holds) every
 * page up front.
 */
private class PdfDocument(
    private val descriptor: ParcelFileDescriptor,
    val renderer: PdfRenderer,
) {
    val pageSizes: List<Pair<Int, Int>> = synchronized(renderer) {
        (0 until renderer.pageCount).map { index ->
            renderer.openPage(index).use { it.width to it.height }
        }
    }
    private val cache = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int =
            value.allocationByteCount
    }

    fun render(index: Int): Bitmap? {
        synchronized(cache) { cache.get(index)?.let { return it } }
        val bitmap = synchronized(renderer) {
            runCatching {
                renderer.openPage(index).use { page ->
                    val width = 1080
                    val height =
                        (width.toFloat() * page.height / page.width).toInt()
                            .coerceAtLeast(1)
                    Bitmap.createBitmap(
                        width, height, Bitmap.Config.ARGB_8888,
                    ).also { bmp ->
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(
                            bmp, null, null,
                            PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
                        )
                    }
                }
            }.getOrNull()
        }
        if (bitmap != null) synchronized(cache) { cache.put(index, bitmap) }
        return bitmap
    }

    fun close() {
        synchronized(renderer) { runCatching { renderer.close() } }
        runCatching { descriptor.close() }
    }
}

@Composable
private fun PdfViewer(target: ViewerTarget) {
    val context = LocalContext.current
    var document by remember(target.uri) { mutableStateOf<PdfDocument?>(null) }
    var failed by remember(target.uri) { mutableStateOf(false) }
    LaunchedEffect(target.uri) {
        document = withContext(Dispatchers.IO) {
            runCatching {
                val descriptor = context.contentResolver
                    .openFileDescriptor(target.uri, "r")
                    ?: error("no descriptor")
                PdfDocument(descriptor, PdfRenderer(descriptor))
            }.getOrElse {
                failed = true
                null
            }
        }
    }
    val openDocument = document
    DisposableEffect(openDocument) {
        onDispose { openDocument?.close() }
    }
    val doc = document
    when {
        failed -> ViewerError()
        doc == null -> Box(
            Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator(color = Color.White) }
        else -> LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 64.dp, bottom = 96.dp),
        ) {
            items(doc.pageSizes.size, key = { it }) { index ->
                PdfPage(doc, index)
                Text(
                    text = stringResource(
                        R.string.viewer_page, index + 1, doc.pageSizes.size,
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
private fun PdfPage(document: PdfDocument, index: Int) {
    var bitmap by remember(document, index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(document, index) {
        bitmap = withContext(Dispatchers.IO) { document.render(index) }
    }
    val (pageWidth, pageHeight) = document.pageSizes[index]
    val ratio = if (pageHeight > 0) {
        pageWidth.toFloat() / pageHeight
    } else {
        0.707f
    }
    val current = bitmap
    if (current != null) {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = Color.White)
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
                .padding(top = 64.dp, bottom = 96.dp)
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
