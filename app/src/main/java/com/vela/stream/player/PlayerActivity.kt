package com.vela.stream.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.media.AudioManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.vela.stream.VelaApp
import com.vela.stream.core.AppContainer
import com.vela.stream.core.PlayRequest
import com.vela.stream.core.StreamType
import com.vela.stream.core.StreamSource
import com.vela.stream.core.SubtitleCandidate
import com.vela.stream.core.VelaJson
import com.vela.stream.subtitle.OnlineSubtitle
import com.vela.stream.subtitle.SubtitleManager
import com.vela.stream.ui.theme.VelaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class PlayerActivity : ComponentActivity() {
    private val pipMode = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val request = intent.getStringExtra(EXTRA_REQUEST)?.let {
            runCatching { VelaJson.decodeFromString(PlayRequest.serializer(), it) }.getOrNull()
        }
        if (request == null) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .setAutoEnterEnabled(true)
                        .build()
                )
            }
        }
        val container = (application as VelaApp).container
        setContent {
            VelaTheme(darkTheme = true, dynamicColor = false) {
                PlayerScreen(request, container, pipMode.value) { finish() }
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode.value = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onStop() {
        visible = false
        super.onStop()
    }

    companion object {
        private const val EXTRA_REQUEST = "play_request"

        @Volatile
        var visible: Boolean = false
            private set

        fun createIntent(context: Context, request: PlayRequest): Intent =
            Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_REQUEST, VelaJson.encodeToString(PlayRequest.serializer(), request))
    }
}

@Composable
private fun PlayerScreen(initial: PlayRequest, container: AppContainer, inPip: Boolean, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalConfiguration.current.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    var request by remember { mutableStateOf(initial) }
    var subConfigs by remember { mutableStateOf<List<ExoMediaItem.SubtitleConfiguration>>(emptyList()) }
    var currentSubLabel by remember { mutableStateOf<String?>(null) }
    var userPickedSubtitle by remember { mutableStateOf(false) }

    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    var buffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var nextLoading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var subtitleBusy by remember { mutableStateOf(false) }

    var speed by remember { mutableFloatStateOf(1f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    val settings by container.prefs.settings.collectAsStateWithLifecycle()
    var controlsVisible by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    val activity = context as? Activity
    var showSourceDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showAudioDialog by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<Tracks?>(null) }
    var audioOverrideActive by remember { mutableStateOf(false) }

    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }

    val player = remember { ExoPlayer.Builder(context).build() }

    fun startPositionFor(req: PlayRequest, episode: com.vela.stream.core.EpisodeItem?): Long {
        val saved = container.library.progressFor(req.item, episode)
        return if (saved > 0) saved else req.startPositionMs
    }

    fun rebuild(startMs: Long, play: Boolean) {
        val req = request
        val cleanUrl = req.source.url.substringBefore('?').substringBefore('#')
        val mime = when {
            req.source.type == StreamType.HLS || cleanUrl.endsWith(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
            req.source.type == StreamType.DASH || cleanUrl.endsWith(".mpd", true) -> MimeTypes.APPLICATION_MPD
            else -> null
        }
        val builder = ExoMediaItem.Builder()
            .setUri(Uri.parse(req.source.url))
            .setSubtitleConfigurations(subConfigs)
        if (mime != null) builder.setMimeType(mime)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(req.source.headers)
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("VelaStream/1.0 (Android)")
        val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
        player.setMediaSource(factory.createMediaSource(builder.build()))
        runCatching {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().build()
        }
        audioOverrideActive = false
        player.playbackParameters = player.playbackParameters.withSpeed(speed)
        player.prepare()
        if (startMs > 0) player.seekTo(startMs)
        player.playWhenReady = play
    }

    fun saveProgress() {
        val dur = player.duration
        if (dur <= 0 || dur == C.TIME_UNSET) return
        val pos = player.currentPosition
        if (pos < 1000) return
        container.library.recordProgress(request.item, request.episode, pos, dur)
    }

    fun togglePlayPause() {
        if (ended) {
            ended = false
            rebuild(0L, true)
            return
        }
        player.playWhenReady = !player.playWhenReady
        if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
            rebuild(player.currentPosition.coerceAtLeast(0), true)
        }
    }

    fun seekBy(deltaMs: Long) {
        val dur = if (durationMs > 0) durationMs else player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        val target = (player.currentPosition + deltaMs).coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
        player.seekTo(target)
        positionMs = target
        interactionTick++
    }

    fun showMessage(text: String) {
        message = text
        scope.launch {
            delay(3500)
            if (message == text) message = null
        }
    }

    fun enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            showMessage("Picture-in-Picture requires Android 8+")
            return
        }
        val activity = context as? Activity ?: return
        val size = player.videoSize
        val aspect = if (size.width > 0 && size.height > 0) {
            (size.width.toFloat() / size.height).coerceIn(0.5f, 2.39f)
        } else 16f / 9f
        runCatching {
            activity.enterPictureInPictureMode(
                PictureInPictureParams.Builder()
                    .setAspectRatio(Rational((aspect * 1000).toInt(), 1000))
                    .build()
            )
        }.onFailure { showMessage("Picture-in-Picture is not available here") }
    }

    fun openExternally() {
        val url = request.source.url
        val clean = url.substringBefore('?').substringBefore('#')
        val mime = when {
            request.source.type == StreamType.HLS || clean.endsWith(".m3u8", true) -> "application/x-mpegURL"
            request.source.type == StreamType.DASH || clean.endsWith(".mpd", true) -> "application/dash+xml"
            else -> "video/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), mime)
        runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
            .onFailure { showMessage("No external video player found") }
    }

    fun selectAudioTrack(group: Tracks.Group, index: Int) {
        runCatching {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                .build()
            audioOverrideActive = true
        }.onFailure { showMessage("Could not switch audio track") }
        interactionTick++
    }

    fun clearAudioOverride() {
        runCatching {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().build()
            audioOverrideActive = false
        }
        interactionTick++
    }

    fun switchSource(newSource: StreamSource) {
        if (newSource.url == request.source.url) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        request = request.copy(source = newSource)
        ended = false
        errorMessage = null
        buffering = true
        rebuild(pos, true)
        val desc = listOf(newSource.sourceName, newSource.quality).filter { it.isNotBlank() && it != "Auto" }.joinToString(" · ")
        showMessage(if (desc.isBlank()) "Source switched" else "Source: $desc")
    }

    suspend fun applySubtitleCandidate(candidate: SubtitleCandidate?, labelOverride: String? = null): Boolean {
        if (candidate == null) {
            subConfigs = emptyList()
            currentSubLabel = null
            rebuild(player.currentPosition.coerceAtLeast(0), player.playWhenReady)
            return true
        }
        val vtt = container.subtitles.toLocalVtt(candidate) ?: return false
        val code = container.subtitles.normalizeLang(candidate.lang)
        val label = labelOverride ?: candidate.label.ifBlank { container.subtitles.langName(code) }
        val config = ExoMediaItem.SubtitleConfiguration.Builder(Uri.fromFile(vtt))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage(code)
            .setLabel(label)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_AUTOSELECT)
            .build()
        subConfigs = listOf(config)
        currentSubLabel = "${container.subtitles.langName(code)} · $label"
        rebuild(player.currentPosition.coerceAtLeast(0), player.playWhenReady)
        return true
    }

    fun playNewRequest(newReq: PlayRequest) {
        saveProgress()
        request = newReq
        subConfigs = emptyList()
        currentSubLabel = null
        userPickedSubtitle = false
        ended = false
        errorMessage = null
        buffering = true
        rebuild(newReq.startPositionMs, true)
    }

    fun nextEpisodeOrNull(): com.vela.stream.core.EpisodeItem? {
        val idx = request.episodeIndex
        val list = request.episodes
        return if (idx >= 0 && idx + 1 < list.size) list[idx + 1] else null
    }

    fun playNextEpisode() {
        val idx = request.episodeIndex
        val next = nextEpisodeOrNull() ?: return
        val current = request
        scope.launch {
            nextLoading = true
            val resolved = withContext(Dispatchers.IO) {
                runCatching { container.resolveNext(current.item, next) }.getOrNull()
            }
            nextLoading = false
            if (resolved == null) {
                showMessage("Could not load the next episode")
                return@launch
            }
            val nextReq = current.copy(
                episode = next,
                episodeIndex = idx + 1,
                source = resolved.first,
                subtitles = resolved.second,
                subtitle = next.label,
                startPositionMs = container.library.progressFor(current.item, next)
            )
            playNewRequest(nextReq)
        }
    }

    fun handleEnded() {
        saveProgress()
        if (container.prefs.settings.value.autoPlayNext && nextEpisodeOrNull() != null) {
            playNextEpisode()
        }
    }

    fun showControls(focusPlayPause: Boolean) {
        controlsVisible = true
        interactionTick++
        if (focusPlayPause) {
            scope.launch {
                delay(60)
                runCatching { playPauseFocus.requestFocus() }
            }
        }
    }

    fun hideControls() {
        controlsVisible = false
        scope.launch {
            delay(60)
            runCatching { rootFocus.requestFocus() }
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) errorMessage = null
                if (state == Player.STATE_ENDED) {
                    ended = true
                    scope.launch { handleEnded() }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && player.playbackState == Player.STATE_READY) runCatching { saveProgress() }
            }

            override fun onTracksChanged(tracks: Tracks) {
                audioTracks = tracks
            }

            override fun onPlayerError(error: PlaybackException) {
                errorMessage = error.cause?.message ?: error.message ?: "Playback failed (${error.errorCodeName})"
                buffering = false
            }
        }
        player.addListener(listener)
        onDispose {
            runCatching { saveProgress() }
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(Unit) {
        rebuild(request.startPositionMs, true)
        runCatching { rootFocus.requestFocus() }
        var lastSave = 0L
        while (true) {
            delay(400)
            val dur = player.duration
            durationMs = if (dur > 0 && dur != C.TIME_UNSET) dur else 0L
            positionMs = player.currentPosition.coerceAtLeast(0L)
            val now = System.currentTimeMillis()
            if (now - lastSave > 5000 && player.playbackState == Player.STATE_READY) {
                lastSave = now
                runCatching { saveProgress() }
            }
        }
    }

    // Automatic subtitle selection: extension/bundled candidates first, then OpenSubtitles.
    LaunchedEffect(request) {
        val req = request
        if (!container.prefs.settings.value.autoDownloadSubtitles) return@LaunchedEffect
        val preferred = container.prefs.settings.value.subtitleLang
        val manager = container.subtitles
        val picked = manager.pickFromCandidates(req.subtitles, preferred)
        if (picked != null && (manager.langMatches(picked.lang, preferred) || manager.langMatches(picked.label, preferred))) {
            if (!userPickedSubtitle && applySubtitleCandidate(picked)) return@LaunchedEffect
        }
        if (userPickedSubtitle) return@LaunchedEffect
        if (manager.hasOnlineSearch) {
            val search = runCatching {
                manager.searchOnline(req.item.title, preferred, req.episode?.season, req.episode?.episode)
            }.getOrNull()
            val best = search?.subtitles?.firstOrNull { manager.langMatches(it.language, preferred) }
                ?: search?.subtitles?.firstOrNull()
            if (best != null && !userPickedSubtitle) {
                val cand = manager.downloadOnline(best).getOrNull()
                if (cand != null && !userPickedSubtitle) {
                    if (!applySubtitleCandidate(cand, "${best.release.ifBlank { manager.langName(best.language) }} (OpenSubtitles)")) {
                        // keep playing without subtitles
                    }
                }
            }
        }
    }

    // Auto-hide controls.
    LaunchedEffect(controlsVisible, interactionTick, isPlaying, showSubtitleDialog, showSourceDialog, showSpeedDialog, showAudioDialog, subtitleBusy) {
        if (controlsVisible && isPlaying && !showSubtitleDialog && !showSourceDialog && !showSpeedDialog && !showAudioDialog && !subtitleBusy) {
            delay(6000)
            hideControls()
        }
    }

    LaunchedEffect(inPip) {
        if (inPip) {
            controlsVisible = false
            showSubtitleDialog = false
            showSourceDialog = false
            showSpeedDialog = false
            showAudioDialog = false
        }
    }

    BackHandler(enabled = !inPip) {
        when {
            showSubtitleDialog -> showSubtitleDialog = false
            showSourceDialog -> showSourceDialog = false
            showSpeedDialog -> showSpeedDialog = false
            showAudioDialog -> showAudioDialog = false
            controlsVisible -> hideControls()
            else -> {
                runCatching { saveProgress() }
                onExit()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onKeyEvent { e ->
                if (inPip) return@onKeyEvent false
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (!controlsVisible) {
                            showControls(focusPlayPause = true)
                            true
                        } else if (showSubtitleDialog) false
                        else {
                            interactionTick++
                            true
                        }
                    }
                    Key.DirectionLeft -> {
                        if (!controlsVisible) { seekBy(-10_000); true } else false
                    }
                    Key.DirectionRight -> {
                        if (!controlsVisible) { seekBy(10_000); true } else false
                    }
                    Key.DirectionUp, Key.DirectionDown -> {
                        if (!controlsVisible) { showControls(focusPlayPause = true); true } else false
                    }
                    Key.MediaPlayPause -> { togglePlayPause(); interactionTick++; true }
                    Key.MediaPlay -> { player.playWhenReady = true; interactionTick++; true }
                    Key.MediaPause -> { player.playWhenReady = false; interactionTick++; true }
                    Key.MediaFastForward -> { seekBy(10_000); true }
                    Key.MediaRewind -> { seekBy(-10_000); true }
                    Key.Menu -> { showSubtitleDialog = true; true }
                    else -> false
                }
            }
    ) {
        val exoPlayer = player
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    this.player = exoPlayer
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = resizeMode
                view.subtitleView?.let { sv ->
                    val style = when (settings.subtitleStyle) {
                        1 -> CaptionStyleCompat(
                            android.graphics.Color.WHITE, 0xCC000000.toInt(), android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_NONE, android.graphics.Color.TRANSPARENT, null
                        )
                        2 -> CaptionStyleCompat(
                            android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_NONE, android.graphics.Color.TRANSPARENT, null
                        )
                        else -> CaptionStyleCompat(
                            android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null
                        )
                    }
                    sv.setStyle(style)
                    sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * settings.subtitleScale.coerceIn(0.5f, 2f))
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Touch layer above the SurfaceView.
        if (!inPip) Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (controlsVisible) hideControls() else showControls(focusPlayPause = false)
                        },
                        onDoubleTap = { togglePlayPause() }
                    )
                }
                .pointerInput(Unit) {
                    var mode = -1
                    var value = 0.5f
                    val audioManager = runCatching {
                        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    }.getOrNull()
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            mode = if (offset.x < size.width / 2f) 0 else 1
                            value = if (mode == 0) {
                                val cur = activity?.window?.attributes?.screenBrightness ?: -1f
                                if (cur < 0f) 0.5f else cur
                            } else {
                                val max = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1
                                (audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0).toFloat() / max
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val delta = -dragAmount / (size.height.coerceAtLeast(1).toFloat() * 0.8f)
                            value = (value + delta).coerceIn(0f, 1f)
                            if (mode == 0) {
                                runCatching {
                                    val window = activity?.window ?: return@runCatching
                                    val lp = window.attributes
                                    lp.screenBrightness = value.coerceAtLeast(0.01f)
                                    window.attributes = lp
                                }
                            } else if (mode == 1 && audioManager != null) {
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                runCatching {
                                    audioManager.setStreamVolume(
                                        AudioManager.STREAM_MUSIC,
                                        (value * max).roundToInt().coerceIn(0, max),
                                        0
                                    )
                                }
                            }
                            gestureHint = (if (mode == 0) "Brightness " else "Volume ") + "${(value * 100).roundToInt()}%"
                        },
                        onDragEnd = {
                            gestureHint?.let { showMessage(it) }
                            gestureHint = null
                        },
                        onDragCancel = { gestureHint = null }
                    )
                }
        )

        gestureHint?.let { hint ->
            Text(
                hint,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCC1A1D2B))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (buffering && errorMessage == null && !ended && !nextLoading && !inPip) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.Center))
        }

        if (nextLoading) {
            Column(
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(10.dp))
                Text("Loading next episode…", color = Color.White)
            }
        }

        errorMessage?.let { err ->
            Column(
                modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.86f).clip(RoundedCornerShape(16.dp)).background(Color(0xE6141620)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Playback error", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Text(err, color = Color(0xFFD0D4E0), maxLines = 5, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        errorMessage = null
                        buffering = true
                        rebuild(positionMs, true)
                    }) { Text("Retry") }
                    OutlinedButton(onClick = {
                        runCatching { saveProgress() }
                        onExit()
                    }) { Text("Back") }
                }
            }
        }

        if (ended && errorMessage == null && !nextLoading) {
            Column(
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color(0xCC141620)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Finished", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { ended = false; rebuild(0L, true) }) { Text("Replay") }
                    if (nextEpisodeOrNull() != null) {
                        Button(onClick = { ended = false; playNextEpisode() }) { Text("Next episode") }
                    }
                    OutlinedButton(onClick = {
                        runCatching { saveProgress() }
                        onExit()
                    }) { Text("Back") }
                }
            }
        }

        message?.let { msg ->
            Text(
                msg,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (controlsVisible) 132.dp else 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xDD1A1D2B))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color(0x00000000), Color(0xCC000000))))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    PlayerIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = {
                        runCatching { saveProgress() }
                        onExit()
                    })
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(request.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(request.subtitle, request.source.sourceName.takeIf { it.isNotBlank() }).joinToString(" · ")
                        if (sub.isNotBlank()) {
                            Text(sub, color = Color(0xFFC5C9D6), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    currentSubLabel?.let {
                        Text(it, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                val shownPos = dragPosition ?: positionMs.toFloat()
                if (!isTv) {
                    Slider(
                        value = shownPos.coerceIn(0f, maxOf(durationMs.toFloat(), 1f)),
                        onValueChange = { dragPosition = it; interactionTick++ },
                        onValueChangeFinished = {
                            dragPosition?.let { player.seekTo(it.toLong()) }
                            dragPosition = null
                            interactionTick++
                        },
                        valueRange = 0f..maxOf(durationMs.toFloat(), 1f),
                        modifier = Modifier.fillMaxWidth().focusProperties { canFocus = false }
                    )
                } else {
                    val fraction = if (durationMs > 0) (shownPos / durationMs).coerceIn(0f, 1f) else 0f
                    Box(
                        Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x55FFFFFF))
                    ) {
                        Box(Modifier.fillMaxWidth(fraction).height(6.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatTime(shownPos.toLong()), color = Color.White, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayerIconButton(Icons.Filled.Replay, "Restart from beginning", onClick = {
                        player.seekTo(0L)
                        positionMs = 0L
                        interactionTick++
                        showMessage("Restarted from beginning")
                    })
                    PlayerIconButton(Icons.Filled.Replay10, "Rewind 10 seconds", onClick = { seekBy(-10_000); interactionTick++ })
                    PlayerIconButton(
                        icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        onClick = { togglePlayPause(); interactionTick++ },
                        modifier = Modifier.focusRequester(playPauseFocus)
                    )
                    PlayerIconButton(Icons.Filled.Forward10, "Forward 10 seconds", onClick = { seekBy(10_000); interactionTick++ })
                    if (nextEpisodeOrNull() != null) {
                        PlayerIconButton(Icons.Filled.SkipNext, "Next episode", onClick = { interactionTick++; playNextEpisode() })
                    }
                    PlayerIconButton(Icons.Filled.Subtitles, "Subtitles", onClick = {
                        interactionTick++
                        showSubtitleDialog = true
                    })
                    PlayerTextButton("${trimSpeed(speed)}x", "Playback speed") {
                        interactionTick++
                        showSpeedDialog = true
                    }
                    val modes = listOf(
                        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
                        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill"
                    )
                    val currentMode = modes.firstOrNull { it.first == resizeMode }?.second ?: "Fit"
                    PlayerTextButton(currentMode, "Video aspect") {
                        val idx = modes.indexOfFirst { it.first == resizeMode }
                        resizeMode = modes[(idx + 1) % modes.size].first
                        interactionTick++
                        showMessage("Aspect ${modes.first { it.first == resizeMode }.second}")
                    }
                    if (request.sources.size > 1) {
                        PlayerIconButton(Icons.Filled.SwapHoriz, "Switch source", onClick = {
                            interactionTick++
                            showSourceDialog = true
                        })
                    }
                    PlayerIconButton(Icons.Filled.Audiotrack, "Audio track", onClick = {
                        interactionTick++
                        showAudioDialog = true
                    })
                    PlayerIconButton(Icons.AutoMirrored.Filled.OpenInNew, "Open in external player", onClick = {
                        interactionTick++
                        openExternally()
                    })
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        PlayerIconButton(Icons.Filled.PictureInPictureAlt, "Picture-in-Picture", onClick = {
                            interactionTick++
                            enterPip()
                        })
                    }
                }
                if (durationMs == 0L && !isPlaying) Spacer(Modifier.height(4.dp))
            }
        }

        if (showSubtitleDialog) {
            SubtitleDialog(
                request = request,
                container = container,
                currentLabel = currentSubLabel,
                onDismiss = { showSubtitleDialog = false },
                onSelect = { cand, label ->
                    showSubtitleDialog = false
                    userPickedSubtitle = true
                    scope.launch {
                        subtitleBusy = true
                        val ok = applySubtitleCandidate(cand, label)
                        subtitleBusy = false
                        if (!ok) showMessage("Could not load that subtitle")
                    }
                },
                onImport = { uri ->
                    showSubtitleDialog = false
                    userPickedSubtitle = true
                    scope.launch {
                        subtitleBusy = true
                        val cand = importLocalSubtitle(context, container, uri)
                        if (cand == null) {
                            showMessage("Unsupported or unreadable subtitle file")
                        } else if (!applySubtitleCandidate(cand)) {
                            showMessage("Could not read that subtitle file")
                        }
                        subtitleBusy = false
                    }
                },
                onNotify = { showMessage(it) }
            )
        }

        if (showSourceDialog) {
            SourceDialog(
                sources = request.sources,
                current = request.source,
                onDismiss = { showSourceDialog = false },
                onSelect = { src ->
                    showSourceDialog = false
                    switchSource(src)
                }
            )
        }

        if (showAudioDialog) {
            AudioTrackDialog(
                tracks = audioTracks,
                overrideActive = audioOverrideActive,
                onDismiss = { showAudioDialog = false },
                onSelect = { group, index -> selectAudioTrack(group, index) },
                onAuto = { clearAudioOverride() }
            )
        }

        if (showSpeedDialog) {
            SpeedDialog(
                current = speed,
                onDismiss = { showSpeedDialog = false },
                onSelect = { newSpeed ->
                    speed = newSpeed
                    player.playbackParameters = player.playbackParameters.withSpeed(newSpeed)
                    showSpeedDialog = false
                    interactionTick++
                    showMessage("Speed ${trimSpeed(newSpeed)}x")
                }
            )
        }

        if (subtitleBusy) {
            Column(
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text("Loading subtitle…", color = Color.White)
            }
        }
    }
}

private fun trimSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private suspend fun importLocalSubtitle(context: Context, container: AppContainer, uri: Uri): SubtitleCandidate? {
    return withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            if (bytes.isEmpty()) return@runCatching null
            var text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            val replacementRatio = text.count { it == '\uFFFD' }.toFloat() / text.length.coerceAtLeast(1)
            if (replacementRatio > 0.02) text = String(bytes, charset("windows-1256"))
            if (!text.contains("-->")) return@runCatching null
            val vtt = if (text.trimStart().startsWith("WEBVTT")) text
            else if (Regex("\\d{2}:\\d{2}:\\d{2},\\d{3}").containsMatchIn(text)) SubtitleManager.convertSrtToVtt(text)
            else "WEBVTT\n\n" + text.trimStart()
            val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            val out = File(dir, "imported-${System.currentTimeMillis()}.vtt")
            out.writeText(vtt)
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: out.name
            SubtitleCandidate(
                url = Uri.fromFile(out).toString(),
                lang = container.prefs.settings.value.subtitleLang,
                label = name,
                source = "Imported"
            )
        }.getOrNull()
    }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color(0x33FFFFFF))
            .border(width = if (focused) 2.dp else 0.dp, color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, shape = CircleShape)
            .clickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun PlayerTextButton(text: String, contentDescription: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color(0x33FFFFFF))
            .border(width = if (focused) 2.dp else 0.dp, color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, shape = RoundedCornerShape(24.dp))
            .clickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SubtitleDialog(
    request: PlayRequest,
    container: AppContainer,
    currentLabel: String?,
    onDismiss: () -> Unit,
    onSelect: (SubtitleCandidate?, String?) -> Unit,
    onImport: (Uri) -> Unit,
    onNotify: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val manager = container.subtitles
    val preferred = container.prefs.settings.value.subtitleLang
    var query by remember { mutableStateOf(request.item.title) }
    var results by remember { mutableStateOf<List<OnlineSubtitle>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImport(uri)
    }

    LaunchedEffect(Unit) {
        if (manager.hasOnlineSearch) {
            searching = true
            val res = manager.searchOnline(request.item.title, preferred, request.episode?.season, request.episode?.episode)
            results = res.subtitles
            error = res.error
            searched = true
            searching = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 600.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Subtitles", style = MaterialTheme.typography.titleLarge)
                if (currentLabel != null) {
                    Text("Now: $currentLabel", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        DialogRow("Off (no subtitles)", "Disable subtitle track", selected = currentLabel == null) {
                            onSelect(null, null)
                        }
                    }
                    if (request.subtitles.isNotEmpty()) {
                        item { DialogSectionTitle("From provider (${request.subtitles.size})") }
                        items(request.subtitles) { cand ->
                            val isMatch = manager.langMatches(cand.lang, preferred) || manager.langMatches(cand.label, preferred)
                            DialogRow(
                                title = (if (isMatch) "★ " else "") + cand.label.ifBlank { manager.langName(cand.lang) },
                                subtitle = "${manager.langName(cand.lang)} · ${cand.source.ifBlank { "Provider" }}",
                                selected = false
                            ) { onSelect(cand, null) }
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        DialogSectionTitle(if (manager.hasOnlineSearch) "OpenSubtitles" else "OpenSubtitles (API key required)")
                    }
                    if (manager.hasOnlineSearch) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    label = { Text("Search") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = {
                                        scope.launch {
                                            searching = true
                                            error = null
                                            val res = manager.searchOnline(query, preferred, request.episode?.season, request.episode?.episode)
                                            results = res.subtitles
                                            error = res.error
                                            searched = true
                                            searching = false
                                        }
                                    }),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Button(onClick = {
                                    scope.launch {
                                        searching = true
                                        error = null
                                        val res = manager.searchOnline(query, preferred, request.episode?.season, request.episode?.episode)
                                        results = res.subtitles
                                        error = res.error
                                        searched = true
                                        searching = false
                                    }
                                }, enabled = !searching && query.isNotBlank()) { Text(if (searching) "…" else "Search") }
                            }
                        }
                        if (searching) {
                            item {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text("Searching OpenSubtitles…", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        error?.let { err ->
                            item { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp)) }
                        }
                        if (searched && results.isEmpty() && error == null) {
                            item { Text("No subtitles found for your preferred language.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp)) }
                        }
                        items(results) { sub ->
                            DialogRow(
                                title = sub.release.ifBlank { sub.fileName.ifBlank { manager.langName(sub.language) } },
                                subtitle = "${manager.langName(sub.language)} · ${sub.downloads} downloads",
                                selected = false
                            ) {
                                scope.launch {
                                    val res = manager.downloadOnline(sub)
                                    val cand = res.getOrNull()
                                    if (cand != null) onSelect(cand, "${sub.release.ifBlank { manager.langName(sub.language) }} (OpenSubtitles)")
                                    else onNotify(res.exceptionOrNull()?.message ?: "Subtitle download failed")
                                }
                            }
                        }
                    } else {
                        item {
                            Text(
                                "Add your own OpenSubtitles API key in Settings → Subtitles to enable online subtitle search, or import a subtitle file from this device.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = {
                            runCatching { importLauncher.launch(arrayOf("*/*")) }
                                .onFailure { onNotify("No file picker available on this device") }
                        }) { Text("Import subtitle file from device") }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun SpeedDialog(
    current: Float,
    onDismiss: () -> Unit,
    onSelect: (Float) -> Unit
) {
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 600.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Playback speed", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(speeds) { s ->
                        val selected = s == current
                        DialogRow(
                            title = (if (selected) "✓ " else "") + "${trimSpeed(s)}x",
                            subtitle = when (s) {
                                1f -> "Normal speed"
                                in 0f..0.9f -> "Slow motion"
                                else -> "Faster than normal"
                            },
                            selected = selected
                        ) { onSelect(s) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun SourceDialog(
    sources: List<StreamSource>,
    current: StreamSource,
    onDismiss: () -> Unit,
    onSelect: (StreamSource) -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 600.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Sources", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Switch mirror or quality without leaving playback",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(sources, key = { it.url }) { src ->
                        val isCurrent = src.url == current.url || (src.sourceName == current.sourceName && src.quality == current.quality)
                        val title = listOf(src.quality, src.sourceName).filter { it.isNotBlank() && it != "Auto" }
                            .distinct().joinToString(" · ").ifBlank { "Stream" }
                        val typeLabel = when (src.type) {
                            StreamType.HLS -> "HLS"
                            StreamType.DASH -> "DASH"
                            StreamType.VIDEO -> "Direct"
                        }
                        DialogRow(
                            title = (if (isCurrent) "▶ " else "") + title,
                            subtitle = listOf(typeLabel, if (isCurrent) "Playing now" else "Tap to switch").joinToString(" · "),
                            selected = isCurrent
                        ) { onSelect(src) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

@Composable
private fun AudioTrackDialog(
    tracks: Tracks?,
    overrideActive: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Tracks.Group, Int) -> Unit,
    onAuto: () -> Unit
) {
    val audioGroups = tracks?.groups?.filter { it.type == C.TRACK_TYPE_AUDIO }.orEmpty()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).heightIn(max = 600.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Audio track", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        DialogRow(
                            title = "Auto",
                            subtitle = "Default track chosen by the player",
                            selected = !overrideActive,
                            onClick = onAuto
                        )
                    }
                    if (audioGroups.isEmpty()) {
                        item {
                            Text(
                                "No selectable audio tracks detected for this source.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    audioGroups.forEachIndexed { groupIndex, group ->
                        if (audioGroups.size > 1) {
                            item { DialogSectionTitle("Audio group ${groupIndex + 1}") }
                        }
                        items(group.length) { trackIndex ->
                            val format = group.getTrackFormat(trackIndex)
                            DialogRow(
                                title = audioTrackTitle(format, trackIndex),
                                subtitle = audioTrackSubtitle(format),
                                selected = group.isTrackSelected(trackIndex),
                                onClick = { onSelect(group, trackIndex) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

private fun audioTrackTitle(format: androidx.media3.common.Format, index: Int): String {
    val label = format.label?.takeIf { it.isNotBlank() }
    val lang = format.language?.takeIf { it.isNotBlank() && it != "und" }?.let { code ->
        runCatching { java.util.Locale.forLanguageTag(code).displayLanguage }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    return label ?: lang ?: "Track ${index + 1}"
}

private fun audioTrackSubtitle(format: androidx.media3.common.Format): String? {
    val parts = mutableListOf<String>()
    val lang = format.language?.takeIf { it.isNotBlank() && it != "und" }?.let { code ->
        runCatching { java.util.Locale.forLanguageTag(code).displayLanguage }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    if (format.label?.isNotBlank() == true && lang != null) parts += lang
    if (format.channelCount > 0) {
        parts += when (format.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1 surround"
            8 -> "7.1 surround"
            else -> "${format.channelCount} channels"
        }
    }
    format.codecs?.takeIf { it.isNotBlank() }?.let { parts += it.uppercase() }
    return parts.joinToString(" · ").takeIf { it.isNotBlank() }
}

@Composable
private fun DialogSectionTitle(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun DialogRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    focused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                    selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    else -> Color.Transparent
                }
            )
            .border(if (focused) 1.5.dp else 0.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
