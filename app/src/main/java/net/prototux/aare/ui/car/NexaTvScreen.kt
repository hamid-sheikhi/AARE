package net.prototux.aare.ui.car

import android.content.Context
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.DiagLog
import net.prototux.aare.host.templates.CarKeyboard
import net.prototux.aare.host.templates.KeyboardMode
import net.prototux.aare.host.templates.KeyboardSink
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Built-in live IPTV player consuming Persian M3U playlists from itsyebekhe/nexa
 * (or any user-supplied .m3u URL). Uses AARE's existing Media3 ExoPlayer + HLS
 * dependencies and TextureView for safe compositing on Android 9 VirtualDisplay.
 *
 * Includes a crash-free pure-Kotlin PCM clarity processor (anti-hall M/S tightening,
 * dynamic de-esser for sibilance, muddy-band cut, hiss roll-off, gentle noise-floor
 * expander, and soft limiter) instead of native LoudnessEnhancer.
 *
 * Paused while driving, matching BrowserScreen and MediaVideoScreen.
 */
internal data class NexaChannel(
    val id: String,
    val name: String,
    val url: String,
    val group: String,
    val logo: String? = null,
)

private enum class NexaPreset(
    val key: String,
    val label: String,
    val url: String,
    val maxWidth: Int = 0,
    val maxHeight: Int = 0,
    val maxBitrate: Int = Int.MAX_VALUE,
    val maxFrameRate: Int = 0,
) {
    Q360(
        key = "360",
        label = "360p",
        url = "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist_sd.m3u",
        maxWidth = 640,
        maxHeight = 360,
        maxBitrate = 700_000,
        maxFrameRate = 30,
    ),
    Q480(
        key = "480",
        label = "480p",
        url = "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist_sd.m3u",
        maxWidth = 854,
        maxHeight = 480,
        maxBitrate = 1_350_000,
        maxFrameRate = 30,
    ),
    SD(
        key = "sd",
        label = "SD",
        url = "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist_sd.m3u",
    ),
    HD(
        key = "hd",
        label = "HD",
        url = "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist_hd.m3u",
    ),
    ALL(
        key = "all",
        label = "همه",
        url = "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist.m3u",
    ),
    CUSTOM(
        key = "custom",
        label = "لینک",
        url = "",
    ),
}

private enum class NexaAudioMode(
    val key: String,
    val label: String,
    val cleanDsp: Boolean,
) {
    CLEAN("clean", "شفاف", true),
    ORIGINAL("original", "اصل", false),
}

private const val NEXA_PREFS = "aare_nexa_tv"
private const val KEY_PRESET = "preset"
private const val KEY_CUSTOM_URL = "custom_url"
private const val KEY_FAVORITES = "favorites"
private const val KEY_LAST_URL = "last_url"
private const val KEY_RIGHT_MARGIN_MODE = "right_margin_mode"
private const val KEY_AUDIO_MODE = "audio_mode"
private const val KEY_VOLUME_PERCENT = "volume_percent"
private const val KEY_CRASH_GUARD = "starting_url"
private const val KEY_CACHE_PREFIX = "cache_"
private const val FAVORITES_GROUP = "★ علاقه‌مندی"
private const val ALL_GROUP = "همه"

private val RIGHT_MARGINS_DP = intArrayOf(0, 104, 156)
private val VOLUME_PERCENTS = intArrayOf(100, 150, 200, 250, 300)
private const val DEFAULT_VOLUME_PERCENT = 150
private const val NEXA_USER_AGENT = "Mozilla/5.0 (Linux; Android 9; AARE) AppleWebKit/537.36"

private enum class NexaEditTarget { NONE, SEARCH, CUSTOM_URL }

@Composable
internal fun NexaTvScreen(
    driving: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(NEXA_PREFS, Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    var presetKey by remember { mutableStateOf(prefs.getString(KEY_PRESET, NexaPreset.SD.key) ?: NexaPreset.SD.key) }
    val preset = NexaPreset.entries.firstOrNull { it.key == presetKey } ?: NexaPreset.SD
    var loadedPlaylistUrl by remember { mutableStateOf<String?>(null) }
    var customUrl by remember { mutableStateOf(prefs.getString(KEY_CUSTOM_URL, "") ?: "") }
    var favorites by remember { mutableStateOf(prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()) }
    // Default mode 1 = 104.dp clearance for TF790 built-in right taskbar (cycles 104 -> 156 -> 0).
    var rightMarginMode by remember { mutableIntStateOf(prefs.getInt(KEY_RIGHT_MARGIN_MODE, 1).coerceIn(0, RIGHT_MARGINS_DP.lastIndex)) }
    val rightMarginDp = RIGHT_MARGINS_DP[rightMarginMode]
    // Default "شفاف" (clean DSP: anti-hall M/S tightening + dynamic de-esser + mud cut + hiss roll-off + soft limiter).
    var audioModeKey by remember { mutableStateOf(prefs.getString(KEY_AUDIO_MODE, NexaAudioMode.CLEAN.key) ?: NexaAudioMode.CLEAN.key) }
    val audioMode = NexaAudioMode.entries.firstOrNull { it.key == audioModeKey } ?: NexaAudioMode.CLEAN
    // VLC-style separate software volume boost (100%..300%) protected by soft-knee limiting.
    var volumePercent by remember {
        val saved = prefs.getInt(KEY_VOLUME_PERCENT, DEFAULT_VOLUME_PERCENT)
        mutableIntStateOf(if (saved in VOLUME_PERCENTS) saved else DEFAULT_VOLUME_PERCENT)
    }
    var passengerAllowed by remember { mutableStateOf(false) }
    val pausedForDriving = driving && !passengerAllowed

    var channels by remember { mutableStateOf<List<NexaChannel>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedGroup by remember { mutableStateOf(ALL_GROUP) }
    var searchQuery by remember { mutableStateOf("") }
    var editTarget by remember { mutableStateOf(NexaEditTarget.NONE) }
    var urlDraft by remember { mutableStateOf(customUrl) }

    var activeChannel by remember { mutableStateOf<NexaChannel?>(null) }
    var fullScreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var muted by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(false) }
    var streamError by remember { mutableStateOf<String?>(null) }
    var videoAspect by remember { mutableFloatStateOf(16f / 9f) }

    val cleanProcessor = remember {
        createCleanAudioProcessor(enabled = audioMode.cleanDsp, gain = volumePercent / 100f)
    }
    val player = remember(context) { createNexaPlayer(context, cleanProcessor, preset) }
    val playerReleased = remember(player) { AtomicBoolean(false) }

    fun savePref(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
    }

    fun pickStartupChannel(parsed: List<NexaChannel>): NexaChannel {
        val last = prefs.getString(KEY_LAST_URL, null)
        val stuck = prefs.getString(KEY_CRASH_GUARD, null)
        if (!stuck.isNullOrBlank() && stuck == last) {
            DiagLog.add("nexa-tv: skipped channel that crashed last open ($stuck)")
            savePref {
                remove(KEY_CRASH_GUARD)
                remove(KEY_LAST_URL)
            }
            return parsed.first()
        }
        return parsed.firstOrNull { it.url == last } ?: parsed.first()
    }

    fun playChannel(ch: NexaChannel, forceReload: Boolean = false) {
        if (playerReleased.get()) return
        if (!forceReload && activeChannel?.url == ch.url && streamError == null) {
            runCatching { player.playWhenReady = !pausedForDriving }
            return
        }
        activeChannel = ch
        streamError = null
        isBuffering = !pausedForDriving
        savePref {
            putString(KEY_LAST_URL, ch.url)
            putString(KEY_CRASH_GUARD, ch.url)
        }
        runCatching {
            val mime = if (ch.url.contains(".m3u8", ignoreCase = true)) MimeTypes.APPLICATION_M3U8 else null
            val item = MediaItem.Builder()
                .setUri(ch.url)
                .apply { if (mime != null) setMimeType(mime) }
                .build()
            player.setMediaItem(item)
            player.prepare()
            player.playWhenReady = !pausedForDriving
            DiagLog.add("nexa-tv: play ${ch.name} (${ch.url}) preset=${preset.key}")
        }.onFailure { err ->
            isBuffering = false
            isPlaying = false
            savePref { remove(KEY_CRASH_GUARD) }
            streamError = "خطا در شروع پخش (${err.javaClass.simpleName})"
            DiagLog.add("nexa-tv: playChannel error ${err.javaClass.simpleName}: ${err.message}")
        }
    }

    fun cacheKeyFor(targetPreset: NexaPreset): String {
        val sharedSd = targetPreset.url.endsWith("playlist_sd.m3u")
        return KEY_CACHE_PREFIX + if (sharedSd) "sd" else targetPreset.key
    }

    fun loadPlaylist(targetPreset: NexaPreset, urlOverride: String? = null) {
        val url = (urlOverride ?: if (targetPreset == NexaPreset.CUSTOM) customUrl else targetPreset.url).trim()
        if (url.isBlank()) {
            channels = emptyList()
            loadedPlaylistUrl = null
            loadError = "لینک لیست .m3u را وارد کنید"
            editTarget = NexaEditTarget.CUSTOM_URL
            urlDraft = customUrl
            return
        }
        val cacheKey = cacheKeyFor(targetPreset)
        val cached = prefs.getString(cacheKey, null)
        if (!cached.isNullOrBlank()) {
            val parsed = runCatching { parseM3uPlaylist(cached) }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                channels = parsed
                loadedPlaylistUrl = url
                if (activeChannel == null) {
                    val match = pickStartupChannel(parsed)
                    if (!pausedForDriving) playChannel(match) else activeChannel = match
                }
            }
        }
        loading = true
        loadError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { fetchTextWithRedirects(url) }
            loading = false
            result.onSuccess { body ->
                val parsed = runCatching { parseM3uPlaylist(body) }.getOrDefault(emptyList())
                if (parsed.isEmpty()) {
                    loadError = "کانالی در این فایل .m3u پیدا نشد"
                } else {
                    channels = parsed
                    loadedPlaylistUrl = url
                    loadError = null
                    savePref { putString(cacheKey, body) }
                    DiagLog.add("nexa-tv: loaded ${parsed.size} channels from ${targetPreset.key}")
                    if (activeChannel == null) {
                        val match = pickStartupChannel(parsed)
                        if (!pausedForDriving) playChannel(match) else activeChannel = match
                    }
                }
            }.onFailure { err ->
                DiagLog.add("nexa-tv: playlist load failed: ${err.message}")
                if (channels.isEmpty()) {
                    loadError = "خطا در دریافت لیست (${err.javaClass.simpleName})"
                }
            }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    streamError = null
                    savePref { remove(KEY_CRASH_GUARD) }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val par = if (videoSize.pixelWidthHeightRatio > 0f) videoSize.pixelWidthHeightRatio else 1f
                    val ratio = (videoSize.width * par) / videoSize.height.toFloat()
                    if (ratio in 0.4f..4.0f) videoAspect = ratio
                    DiagLog.add("nexa-tv: video ${videoSize.width}x${videoSize.height} (preset=${preset.key})")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                isPlaying = false
                savePref { remove(KEY_CRASH_GUARD) }
                streamError = "پخش این شبکه ممکن نیست (${error.errorCodeName})"
                DiagLog.add("nexa-tv: error ${error.errorCodeName}: ${error.message}")
            }
        }
        player.addListener(listener)
        onDispose {
            playerReleased.set(true)
            runCatching { player.removeListener(listener) }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(presetKey) {
        if (!playerReleased.get()) {
            applyQualityPreset(player, preset)
        }
        val targetUrl = if (preset == NexaPreset.CUSTOM) customUrl.trim() else preset.url
        val alreadyLoadedSamePlaylist = targetUrl.isNotBlank() && targetUrl == loadedPlaylistUrl && channels.isNotEmpty()
        DiagLog.add("nexa-tv: open preset=${preset.key} driving=$driving reuseList=$alreadyLoadedSamePlaylist")
        if (!alreadyLoadedSamePlaylist) {
            selectedGroup = ALL_GROUP
            loadPlaylist(preset)
        }
    }

    LaunchedEffect(audioModeKey, volumePercent) {
        val gain = volumePercent / 100f
        cleanProcessor.configureMode(enabled = audioMode.cleanDsp, gain = gain)
        DiagLog.add("nexa-tv: audio mode=${audioMode.key} dsp=${audioMode.cleanDsp} volume=$volumePercent%")
    }

    LaunchedEffect(pausedForDriving) {
        if (playerReleased.get()) return@LaunchedEffect
        if (pausedForDriving) {
            runCatching { player.playWhenReady = false }
            editTarget = NexaEditTarget.NONE
            fullScreen = false
        } else if (activeChannel != null && streamError == null) {
            runCatching { player.playWhenReady = true }
        }
    }

    LaunchedEffect(muted) {
        if (!playerReleased.get()) runCatching { player.volume = if (muted) 0f else 1f }
    }

    // Auto-hide fullscreen controls after 5 seconds of active playback.
    LaunchedEffect(fullScreen, controlsVisible, isPlaying, streamError) {
        if (fullScreen && controlsVisible && isPlaying && streamError == null) {
            delay(5_000)
            controlsVisible = false
        }
    }

    val groups = remember(channels, favorites) {
        val list = mutableListOf(ALL_GROUP)
        if (favorites.isNotEmpty()) list.add(FAVORITES_GROUP)
        channels.map { it.group }.filter { it.isNotBlank() }.distinct().sorted().forEach { list.add(it) }
        list
    }

    val filtered = remember(channels, selectedGroup, searchQuery, favorites) {
        channels.filter { ch ->
            val groupOk = when (selectedGroup) {
                ALL_GROUP -> true
                FAVORITES_GROUP -> ch.url in favorites
                else -> ch.group == selectedGroup
            }
            val queryOk = searchQuery.isBlank() ||
                ch.name.contains(searchQuery.trim(), ignoreCase = true) ||
                ch.group.contains(searchQuery.trim(), ignoreCase = true)
            groupOk && queryOk
        }
    }

    fun stepChannel(delta: Int) {
        val pool = if (filtered.isNotEmpty()) filtered else channels
        if (pool.isEmpty()) return
        val idx = pool.indexOfFirst { it.url == activeChannel?.url }
        val next = if (idx < 0) 0 else (idx + delta + pool.size) % pool.size
        playChannel(pool[next], forceReload = true)
        controlsVisible = true
    }

    fun toggleFavorite(ch: NexaChannel) {
        val next = if (ch.url in favorites) favorites - ch.url else favorites + ch.url
        favorites = next
        savePref { putStringSet(KEY_FAVORITES, next) }
    }

    fun cycleRightMargin() {
        val next = (rightMarginMode + 1) % RIGHT_MARGINS_DP.size
        rightMarginMode = next
        savePref { putInt(KEY_RIGHT_MARGIN_MODE, next) }
    }

    fun cycleAudioMode() {
        val entries = NexaAudioMode.entries
        val idx = entries.indexOfFirst { it.key == audioModeKey }.coerceAtLeast(0)
        val next = entries[(idx + 1) % entries.size]
        audioModeKey = next.key
        savePref { putString(KEY_AUDIO_MODE, next.key) }
    }

    fun setVolumeBoost(percent: Int) {
        val clamped = if (percent in VOLUME_PERCENTS) percent else DEFAULT_VOLUME_PERCENT
        volumePercent = clamped
        if (muted) muted = false
        savePref { putInt(KEY_VOLUME_PERCENT, clamped) }
        controlsVisible = true
    }

    fun cycleVolumeBoost() {
        val idx = VOLUME_PERCENTS.indexOf(volumePercent).coerceAtLeast(0)
        setVolumeBoost(VOLUME_PERCENTS[(idx + 1) % VOLUME_PERCENTS.size])
    }

    fun stepVolumeBoost(delta: Int) {
        val idx = VOLUME_PERCENTS.indexOf(volumePercent).coerceAtLeast(0)
        val nextIdx = (idx + delta).coerceIn(0, VOLUME_PERCENTS.lastIndex)
        setVolumeBoost(VOLUME_PERCENTS[nextIdx])
    }

    BackHandler {
        when {
            editTarget != NexaEditTarget.NONE -> editTarget = NexaEditTarget.NONE
            fullScreen -> { fullScreen = false; controlsVisible = true }
            else -> onClose()
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(end = rightMarginDp.dp),
    ) {
        if (pausedForDriving) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                NexaTopBar(
                    preset = preset,
                    rightMarginDp = rightMarginDp,
                    audioMode = audioMode,
                    driving = driving,
                    passengerUnlocked = false,
                    loading = false,
                    onSelectPreset = {},
                    onRefresh = {},
                    onCycleMargin = ::cycleRightMargin,
                    onCycleAudioMode = ::cycleAudioMode,
                    onTogglePassenger = { passengerAllowed = true },
                    onClose = onClose,
                )
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Rounded.PauseCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "پخش ویدئو در حال حرکت متوقف شده است",
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "فقط برای سرنشین کنار راننده — راننده نباید هنگام رانندگی به صفحه نگاه کند",
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .carClickable(RoundedCornerShape(10.dp)) { passengerAllowed = true }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "ادامه پخش (حالت سرنشین)",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            return@Box
        }

        if (fullScreen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .carClickable(RectangleShape) { controlsVisible = !controlsVisible },
                contentAlignment = Alignment.Center,
            ) {
                NexaVideoSurface(player, playerReleased, videoAspect, Modifier.fillMaxSize())
                NexaStatusOverlay(isBuffering, streamError, activeChannel) {
                    activeChannel?.let { playChannel(it, forceReload = true) }
                }
                if (controlsVisible) {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            NexaCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "خروج از تمام‌صفحه") {
                                fullScreen = false
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    activeChannel?.name ?: "Nexa TV",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                activeChannel?.group?.takeIf { it.isNotBlank() }?.let { g ->
                                    Text(
                                        g,
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                if (rightMarginDp > 0) "◄ ${rightMarginDp}dp" else "► 0dp",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .carClickable(RoundedCornerShape(8.dp)) { cycleRightMargin() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            NexaCircleButton(Icons.Rounded.FullscreenExit, "خروج از تمام‌صفحه") {
                                fullScreen = false
                            }
                        }
                        NexaTransportBar(
                            channel = activeChannel,
                            isFavorite = activeChannel?.url in favorites,
                            isPlaying = isPlaying,
                            muted = muted,
                            volumePercent = volumePercent,
                            fullScreen = true,
                            onPrev = { stepChannel(-1) },
                            onTogglePlay = {
                                if (streamError != null) activeChannel?.let { playChannel(it, forceReload = true) }
                                else player.playWhenReady = !player.playWhenReady
                                controlsVisible = true
                            },
                            onNext = { stepChannel(1) },
                            onToggleFavorite = { activeChannel?.let(::toggleFavorite) },
                            onToggleMute = { muted = !muted },
                            onVolumeStep = ::stepVolumeBoost,
                            onVolumeCycle = ::cycleVolumeBoost,
                            onReload = { activeChannel?.let { playChannel(it, forceReload = true) } },
                            onToggleFullScreen = { fullScreen = false },
                        )
                    }
                }
            }
            return@Box
        }

        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            NexaTopBar(
                preset = preset,
                rightMarginDp = rightMarginDp,
                audioMode = audioMode,
                driving = driving,
                passengerUnlocked = passengerAllowed,
                loading = loading,
                onSelectPreset = { next ->
                    presetKey = next.key
                    savePref { putString(KEY_PRESET, next.key) }
                    if (next == NexaPreset.CUSTOM) {
                        urlDraft = customUrl
                        editTarget = NexaEditTarget.CUSTOM_URL
                    } else {
                        editTarget = NexaEditTarget.NONE
                    }
                },
                onRefresh = { loadPlaylist(preset) },
                onCycleMargin = ::cycleRightMargin,
                onCycleAudioMode = ::cycleAudioMode,
                onTogglePassenger = { passengerAllowed = !passengerAllowed },
                onClose = onClose,
            )

            if (editTarget != NexaEditTarget.NONE) {
                // Panoramic side-by-side layout for TF790 (1600×600):
                // Left 40% shows live typed query + matching channels & stream host/URL;
                // Right 60% shows compact Persian/EN keyboard pinned to the right (no double margin).
                val isUrl = editTarget == NexaEditTarget.CUSTOM_URL
                val activeText = if (isUrl) urlDraft else searchQuery
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(0.40f).fillMaxHeight()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (isUrl) Icons.Rounded.Public else Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    if (activeText.isEmpty()) {
                                        if (isUrl) "لینک .m3u ..." else "نام شبکه..."
                                    } else {
                                        activeText.takeLast(36) + "|"
                                    },
                                    color = if (activeText.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.weight(1f),
                                )
                                if (activeText.isNotEmpty()) {
                                    Box(
                                        Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .carClickable(CircleShape) {
                                                if (isUrl) urlDraft = "" else searchQuery = ""
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "پاک کردن",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                            Box(
                                Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .carClickable(RoundedCornerShape(8.dp)) {
                                        if (isUrl) {
                                            val trimmed = urlDraft.trim()
                                            customUrl = trimmed
                                            savePref { putString(KEY_CUSTOM_URL, trimmed) }
                                            editTarget = NexaEditTarget.NONE
                                            loadPlaylist(NexaPreset.CUSTOM, trimmed)
                                        } else {
                                            editTarget = NexaEditTarget.NONE
                                        }
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (isUrl) "بارگذاری" else "تأیید (${filtered.size})",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        if (isUrl) {
                            Text(
                                "لینک کامل فایل .m3u را وارد کنید و روی بارگذاری بزنید.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(4.dp),
                            )
                        } else if (filtered.isEmpty()) {
                            Text(
                                "شبکه‌ای پیدا نشد",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.5.sp,
                                modifier = Modifier.padding(8.dp),
                            )
                        } else {
                            LazyColumn(
                                Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                itemsIndexed(filtered.take(30), key = { idx, ch -> "s_${idx}_${ch.url}" }) { _, ch ->
                                    val hostLabel = remember(ch.url) {
                                        runCatching { URL(ch.url).host.ifBlank { ch.url } }.getOrDefault(ch.url)
                                    }
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .carClickable(RoundedCornerShape(7.dp)) {
                                                editTarget = NexaEditTarget.NONE
                                                playChannel(ch, forceReload = true)
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            ch.name,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.5.sp,
                                            lineHeight = 17.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (ch.group.isNotBlank()) "${ch.group} • $hostLabel" else hostLabel,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        Modifier.weight(0.60f).fillMaxHeight(),
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        val sink = object : KeyboardSink {
                            override fun type(text: String) {
                                if (isUrl) urlDraft += text else searchQuery += text
                            }

                            override fun backspace() {
                                if (isUrl) {
                                    if (urlDraft.isNotEmpty()) urlDraft = urlDraft.dropLast(1)
                                } else if (searchQuery.isNotEmpty()) {
                                    searchQuery = searchQuery.dropLast(1)
                                }
                            }

                            override fun submit() {
                                if (isUrl) {
                                    val trimmed = urlDraft.trim()
                                    customUrl = trimmed
                                    savePref { putString(KEY_CUSTOM_URL, trimmed) }
                                    editTarget = NexaEditTarget.NONE
                                    loadPlaylist(NexaPreset.CUSTOM, trimmed)
                                } else {
                                    editTarget = NexaEditTarget.NONE
                                }
                            }

                            override fun hide() {
                                editTarget = NexaEditTarget.NONE
                            }
                        }
                        CarKeyboard(
                            mode = KeyboardMode.Text,
                            sink = sink,
                            submitIcon = if (isUrl) Icons.Rounded.Public else Icons.Rounded.Search,
                            keyHeight = 36.dp,
                            applyRightMargin = false,
                        )
                    }
                }
            } else Row(Modifier.weight(1f).fillMaxWidth()) {
                // Left: compact channel list (30%) for larger readable fonts while keeping 70% video preview.
                Column(
                    Modifier
                        .weight(0.30f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 5.dp, vertical = 4.dp)
                            .height(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .carClickable(RoundedCornerShape(8.dp)) { editTarget = NexaEditTarget.SEARCH }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = "جستجو",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (searchQuery.isEmpty()) "جستجو..." else searchQuery,
                            color = if (searchQuery.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .carClickable(CircleShape) { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "پاک کردن",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        groups.forEach { g ->
                            val selected = g == selectedGroup
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    )
                                    .carClickable(RoundedCornerShape(6.dp)) { selectedGroup = g }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    g,
                                    fontSize = 11.sp,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    when {
                        loading && channels.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                        }
                        loadError != null && channels.isEmpty() -> Column(
                            Modifier.fillMaxSize().padding(10.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                loadError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .carClickable(RoundedCornerShape(7.dp)) { loadPlaylist(preset) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text("تلاش مجدد", fontSize = 12.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            itemsIndexed(filtered, key = { idx, ch -> "${idx}_${ch.url}" }) { _, ch ->
                                val selected = activeChannel?.url == ch.url
                                val fav = ch.url in favorites
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceContainer,
                                        )
                                        .then(
                                            if (selected) Modifier.border(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(7.dp),
                                            ) else Modifier,
                                        )
                                        .carClickable(RoundedCornerShape(7.dp)) {
                                            editTarget = NexaEditTarget.NONE
                                            playChannel(ch, forceReload = true)
                                        }
                                        .padding(horizontal = 7.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            ch.name,
                                            fontSize = 13.5.sp,
                                            lineHeight = 17.5.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (ch.group.isNotBlank()) {
                                            Text(
                                                ch.group,
                                                fontSize = 11.5.sp,
                                                lineHeight = 14.5.sp,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Icon(
                                        if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = "علاقه‌مندی",
                                        tint = if (fav) Color(0xFFFFC107) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .carClickable(CircleShape) { toggleFavorite(ch) }
                                            .padding(3.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Right: live video preview (70%) + compact transport controls with VLC-style 300% boost
                Column(Modifier.weight(0.70f).fillMaxHeight().background(Color.Black)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .carClickable(RectangleShape) {
                                if (activeChannel != null) {
                                    fullScreen = true
                                    controlsVisible = true
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activeChannel == null) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.LiveTv,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.size(52.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "یک شبکه انتخاب کنید",
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 16.sp,
                                )
                            }
                        } else {
                            NexaVideoSurface(player, playerReleased, videoAspect, Modifier.fillMaxSize())
                            NexaStatusOverlay(isBuffering, streamError, activeChannel) {
                                activeChannel?.let { playChannel(it, forceReload = true) }
                            }
                        }
                    }
                    NexaTransportBar(
                        channel = activeChannel,
                        isFavorite = activeChannel?.url in favorites,
                        isPlaying = isPlaying,
                        muted = muted,
                        volumePercent = volumePercent,
                        fullScreen = false,
                        onPrev = { stepChannel(-1) },
                        onTogglePlay = {
                            if (streamError != null) activeChannel?.let { playChannel(it, forceReload = true) }
                            else player.playWhenReady = !player.playWhenReady
                        },
                        onNext = { stepChannel(1) },
                        onToggleFavorite = { activeChannel?.let(::toggleFavorite) },
                        onToggleMute = { muted = !muted },
                        onVolumeStep = ::stepVolumeBoost,
                        onVolumeCycle = ::cycleVolumeBoost,
                        onReload = { activeChannel?.let { playChannel(it, forceReload = true) } },
                        onToggleFullScreen = {
                            fullScreen = true
                            controlsVisible = true
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NexaTopBar(
    preset: NexaPreset,
    rightMarginDp: Int,
    audioMode: NexaAudioMode,
    driving: Boolean,
    passengerUnlocked: Boolean,
    loading: Boolean,
    onSelectPreset: (NexaPreset) -> Unit,
    onRefresh: () -> Unit,
    onCycleMargin: () -> Unit,
    onCycleAudioMode: () -> Unit,
    onTogglePassenger: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        NexaCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "بازگشت", size = 34.dp, onClick = onClose)
        Icon(
            Icons.Rounded.LiveTv,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            "Nexa TV",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        // Horizontally scrollable pill strip so 15.sp labels + 360p/480p never wrap or clip on car screens.
        Box(
            Modifier.weight(1f),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NexaPreset.entries.forEach { p ->
                    val selected = p == preset
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            .carClickable(RoundedCornerShape(7.dp)) { onSelectPreset(p) }
                            .padding(horizontal = 7.dp, vertical = 4.dp),
                    ) {
                        Text(
                            p.label,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    when {
                        passengerUnlocked -> "سرنشین ✓"
                        driving -> "قفل حرکت"
                        else -> "سرنشین"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    color = when {
                        passengerUnlocked -> MaterialTheme.colorScheme.onTertiaryContainer
                        driving -> MaterialTheme.colorScheme.onErrorContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            when {
                                passengerUnlocked -> MaterialTheme.colorScheme.tertiaryContainer
                                driving -> MaterialTheme.colorScheme.errorContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                        )
                        .carClickable(RoundedCornerShape(7.dp), onClick = onTogglePassenger)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                )
                Text(
                    audioMode.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    color = if (audioMode.cleanDsp) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            if (audioMode.cleanDsp) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        .carClickable(RoundedCornerShape(7.dp), onClick = onCycleAudioMode)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                )
                Text(
                    if (rightMarginDp > 0) "◄ ${rightMarginDp}" else "► 0",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .carClickable(RoundedCornerShape(7.dp), onClick = onCycleMargin)
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                )
            }
        }
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp)
        } else {
            NexaCircleButton(Icons.Rounded.Refresh, "به‌روزرسانی لیست", size = 34.dp, onClick = onRefresh)
        }
    }
}

@Composable
private fun NexaTransportBar(
    channel: NexaChannel?,
    isFavorite: Boolean,
    isPlaying: Boolean,
    muted: Boolean,
    volumePercent: Int,
    fullScreen: Boolean,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleMute: () -> Unit,
    onVolumeStep: (Int) -> Unit,
    onVolumeCycle: () -> Unit,
    onReload: () -> Unit,
    onToggleFullScreen: () -> Unit,
) {
    val btnSize = if (fullScreen) 40.dp else 32.dp
    val boostBg = when {
        muted -> if (fullScreen) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh
        volumePercent >= 250 -> Color(0xFFE65100)
        volumePercent > 100 -> MaterialTheme.colorScheme.tertiaryContainer
        fullScreen -> Color.White.copy(alpha = 0.18f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val boostFg = when {
        muted -> if (fullScreen) Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant
        volumePercent >= 250 -> Color.White
        volumePercent > 100 -> MaterialTheme.colorScheme.onTertiaryContainer
        fullScreen -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    val canDecrease = volumePercent > VOLUME_PERCENTS.first()
    val canIncrease = volumePercent < VOLUME_PERCENTS.last()

    Row(
        Modifier
            .fillMaxWidth()
            .background(if (fullScreen) Color.Black.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = if (fullScreen) 6.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!fullScreen) {
            Text(
                channel?.name ?: "—",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        NexaCircleButton(Icons.Rounded.SkipPrevious, "قبلی", onDark = fullScreen, size = btnSize, onClick = onPrev)
        NexaCircleButton(
            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (isPlaying) "توقف" else "پخش",
            filled = true,
            onDark = fullScreen,
            size = btnSize,
            onClick = onTogglePlay,
        )
        NexaCircleButton(Icons.Rounded.SkipNext, "بعدی", onDark = fullScreen, size = btnSize, onClick = onNext)
        NexaCircleButton(
            if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            "علاقه‌مندی",
            tint = if (isFavorite) Color(0xFFFFC107) else null,
            onDark = fullScreen,
            size = btnSize,
            onClick = onToggleFavorite,
        )
        NexaCircleButton(
            if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
            if (muted) "وصل صدا" else "بی‌صدا",
            onDark = fullScreen,
            size = btnSize,
            onClick = onToggleMute,
        )
        // VLC-style separate volume boost control (100% -> 300%) with soft limiter protection
        Row(
            Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(boostBg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(if (fullScreen) 32.dp else 26.dp)
                    .carClickable(RoundedCornerShape(topStart = 9.dp, bottomStart = 9.dp)) {
                        if (canDecrease) onVolumeStep(-1)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "−",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canDecrease) boostFg else boostFg.copy(alpha = 0.35f),
                )
            }
            Text(
                "${volumePercent}%",
                fontSize = if (fullScreen) 15.sp else 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = boostFg,
                maxLines = 1,
                modifier = Modifier
                    .carClickable(RectangleShape, onClick = onVolumeCycle)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Box(
                Modifier
                    .size(if (fullScreen) 32.dp else 26.dp)
                    .carClickable(RoundedCornerShape(topEnd = 9.dp, bottomEnd = 9.dp)) {
                        if (canIncrease) onVolumeStep(1)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canIncrease) boostFg else boostFg.copy(alpha = 0.35f),
                )
            }
        }
        NexaCircleButton(Icons.Rounded.Refresh, "اتصال مجدد", onDark = fullScreen, size = btnSize, onClick = onReload)
        NexaCircleButton(
            if (fullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
            if (fullScreen) "خروج از تمام‌صفحه" else "تمام‌صفحه",
            onDark = fullScreen,
            size = btnSize,
            onClick = onToggleFullScreen,
        )
        if (fullScreen) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun NexaCircleButton(
    icon: ImageVector,
    contentDescription: String,
    filled: Boolean = false,
    onDark: Boolean = false,
    tint: Color? = null,
    size: androidx.compose.ui.unit.Dp = 36.dp,
    onClick: () -> Unit,
) {
    val bg = when {
        filled -> MaterialTheme.colorScheme.primary
        onDark -> Color.White.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val fg = tint ?: when {
        filled -> MaterialTheme.colorScheme.onPrimary
        onDark -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .carClickable(CircleShape, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = fg, modifier = Modifier.size(size * 0.56f))
    }
}

@Composable
private fun NexaVideoSurface(
    player: ExoPlayer,
    playerReleased: AtomicBoolean,
    videoAspect: Float,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val safeAspect = videoAspect.coerceIn(0.4f, 4.0f)
        val boxAspect = if (maxHeight > 0.dp) maxWidth / maxHeight else safeAspect
        val sizeMod = if (boxAspect > safeAspect) {
            Modifier.fillMaxHeight().aspectRatio(safeAspect, matchHeightConstraintsFirst = true)
        } else {
            Modifier.fillMaxWidth().aspectRatio(safeAspect, matchHeightConstraintsFirst = false)
        }
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    if (!playerReleased.get()) {
                        runCatching {
                            player.setVideoTextureView(this)
                            tag = player
                        }
                    }
                }
            },
            update = { view ->
                if (!playerReleased.get() && view.tag !== player) {
                    runCatching {
                        player.setVideoTextureView(view)
                        view.tag = player
                    }
                }
            },
            onRelease = { view ->
                view.tag = null
                if (!playerReleased.get()) {
                    runCatching { player.clearVideoTextureView(view) }
                }
            },
            modifier = sizeMod,
        )
    }
}

@Composable
private fun NexaStatusOverlay(
    isBuffering: Boolean,
    streamError: String?,
    channel: NexaChannel?,
    onRetry: () -> Unit,
) {
    when {
        streamError != null -> Column(
            Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                channel?.name ?: "",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                streamError,
                color = Color(0xFFFFB4AB),
                fontSize = 14.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .carClickable(RoundedCornerShape(8.dp), onClick = onRetry)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text("تلاش مجدد", color = MaterialTheme.colorScheme.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
        isBuffering -> Box(
            Modifier
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f))
                .padding(12.dp),
        ) {
            CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
        }
    }
}

private fun applyQualityPreset(player: ExoPlayer, preset: NexaPreset) {
    runCatching {
        val builder = player.trackSelectionParameters.buildUpon()
        if (preset.maxWidth > 0 && preset.maxHeight > 0) {
            builder
                .setMaxVideoSize(preset.maxWidth, preset.maxHeight)
                .setViewportSize(preset.maxWidth, preset.maxHeight, false)
                .setMaxVideoBitrate(preset.maxBitrate)
                .setMaxVideoFrameRate(preset.maxFrameRate)
        } else {
            builder
                .clearVideoSizeConstraints()
                .clearViewportSizeConstraints()
                .setMaxVideoBitrate(Int.MAX_VALUE)
                .setMaxVideoFrameRate(Int.MAX_VALUE)
        }
        player.trackSelectionParameters = builder.build()
    }.onFailure {
        DiagLog.add("nexa-tv: quality cap skipped: ${it.javaClass.simpleName}: ${it.message}")
    }
}

@OptIn(UnstableApi::class)
private fun createCleanAudioProcessor(enabled: Boolean, gain: Float): NexaCleanAudioProcessor =
    NexaCleanAudioProcessor().apply {
        configureMode(enabled = enabled, gain = gain)
    }

@OptIn(UnstableApi::class)
private fun createNexaPlayer(
    context: Context,
    cleanProcessor: NexaCleanAudioProcessor,
    initialPreset: NexaPreset,
): ExoPlayer {
    val appCtx = context.applicationContext
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(NEXA_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(12_000)
    val renderersFactory = object : DefaultRenderersFactory(appCtx) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf<AudioProcessor>(cleanProcessor))
            // Keep 16-bit PCM so the pure-Kotlin clarity/de-esser processor always runs.
            .setEnableFloatOutput(false)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
    }.setEnableDecoderFallback(true)
    val mediaSourceFactory = DefaultMediaSourceFactory(appCtx)
        .setDataSourceFactory(httpFactory)
    // MUSIC + SPATIALIZATION_BEHAVIOR_NEVER prevents Samsung SoundAlive/Dolby hall reverb & harsh exciter.
    val attrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
        .build()
    return ExoPlayer.Builder(appCtx, renderersFactory)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()
        .apply {
            setAudioAttributes(attrs, true)
            applyQualityPreset(this, initialPreset)
            playWhenReady = true
        }
}

/**
 * Pure-Kotlin 16-bit PCM audio clarity processor (zero native libaudioeffect risk on Android 9):
 * 1. 75 Hz high-pass filter to remove sub-bass rumble & DC offset.
 * 2. -2.5 dB peaking cut at 290 Hz to remove hollow/hall-like boxiness.
 * 3. Mild Mid-Side tightening (side × 0.72) on stereo to dry up excessive ambient/reverb width.
 * 4. +1.0 dB peaking lift at 1.9 kHz for vocal clarity without boosting sibilance.
 * 5. Dynamic split-band de-esser above 4.8 kHz to tame harsh "س/ش" vocal spikes.
 * 6. Gentle 13.8 kHz low-pass roll-off to reduce streaming hiss & aliasing.
 * 7. Subtle downward noise expander below -52 dBFS + soft-knee limiter (-0.5 dBFS ceiling).
 */
@OptIn(UnstableApi::class)
private class NexaCleanAudioProcessor : BaseAudioProcessor() {

    @Volatile private var dspEnabled = true
    @Volatile private var makeupGain = 1.0f

    private var sampleRate = 48_000
    private var channels = 2

    // Filter coefficients
    private var hpAlpha = 0.99f
    private var sibAlpha = 0.55f
    private var lpAlpha = 0.78f
    private var sibAtk = 0.05f
    private var sibRel = 0.002f
    private var broadAtk = 0.02f
    private var broadRel = 0.001f
    private var gainAtk = 0.04f
    private var gainRel = 0.003f
    private var expAtk = 0.02f
    private var expRel = 0.002f

    // RBJ peaking biquads: mud cut (290 Hz) and mild vocal presence (1.9 kHz)
    private var mudB0 = 1f; private var mudB1 = 0f; private var mudB2 = 0f; private var mudA1 = 0f; private var mudA2 = 0f
    private var presB0 = 1f; private var presB1 = 0f; private var presB2 = 0f; private var presA1 = 0f; private var presA2 = 0f

    // Per-channel state (up to stereo)
    private val hpPrevX = FloatArray(2)
    private val hpPrevY = FloatArray(2)
    private val sibPrevX = FloatArray(2)
    private val sibPrevY = FloatArray(2)
    private val lpPrevY = FloatArray(2)
    private val mudX1 = FloatArray(2); private val mudX2 = FloatArray(2)
    private val mudY1 = FloatArray(2); private val mudY2 = FloatArray(2)
    private val presX1 = FloatArray(2); private val presX2 = FloatArray(2)
    private val presY1 = FloatArray(2); private val presY2 = FloatArray(2)

    // Linked envelope state for smooth stereo de-esser & expander
    private var sibEnv = 0f
    private var broadEnv = 0f
    private var deEssGain = 1f
    private var expEnv = 0f
    private var expGain = 1f

    fun configureMode(enabled: Boolean, gain: Float) {
        dspEnabled = enabled
        // Allow VLC-style software boost up to 300% (3.0x); soft limiter protects output from clipping.
        makeupGain = gain.coerceIn(0.5f, 3.2f)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.channelCount !in 1..2 ||
            inputAudioFormat.sampleRate <= 0
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        recomputeCoefficients(sampleRate)
        resetState()
        return inputAudioFormat
    }

    override fun onReset() {
        resetState()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val out = replaceOutputBuffer(remaining)
        out.order(ByteOrder.LITTLE_ENDIAN)
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

        val enabled = dspEnabled
        val gain = makeupGain
        if (!enabled && abs(gain - 1.0f) < 0.001f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val frameSize = channels * 2
        val frames = remaining / frameSize
        val startPos = inputBuffer.position()

        for (i in 0 until frames) {
            if (channels == 2) {
                val idx = startPos + i * 4
                var l = inputBuffer.getShort(idx) * INV_32768
                var r = inputBuffer.getShort(idx + 2) * INV_32768
                if (enabled) {
                    l = processChannelFilters(0, l)
                    r = processChannelFilters(1, r)
                    // Anti-hall: gently tighten overly wide stereo reverb while keeping natural stereo image.
                    val mid = (l + r) * 0.5f
                    val side = (l - r) * 0.5f * SIDE_WIDTH_SCALE
                    l = mid + side
                    r = mid - side
                    // Linked split-band dynamic de-esser to eliminate harsh "س/ش" sibilance peaks.
                    val sibL = extractSibilance(0, l)
                    val sibR = extractSibilance(1, r)
                    val dGain = updateDeEsserGain(
                        sibAbs = maxOf(abs(sibL), abs(sibR)),
                        broadAbs = maxOf(abs(l), abs(r)),
                    )
                    l = (l - sibL) + sibL * dGain
                    r = (r - sibR) + sibR * dGain
                    // Gentle low-pass hiss roll-off above ~13.8 kHz.
                    l = lowPass(0, l)
                    r = lowPass(1, r)
                    // Subtle noise-floor downward expander for quiet gaps.
                    val eGain = updateExpanderGain(maxOf(abs(l), abs(r)))
                    l *= eGain
                    r *= eGain
                }
                l = softLimit(l * gain)
                r = softLimit(r * gain)
                out.putShort((l * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                out.putShort((r * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            } else {
                val idx = startPos + i * 2
                var s = inputBuffer.getShort(idx) * INV_32768
                if (enabled) {
                    s = processChannelFilters(0, s)
                    val sib = extractSibilance(0, s)
                    val dGain = updateDeEsserGain(abs(sib), abs(s))
                    s = (s - sib) + sib * dGain
                    s = lowPass(0, s)
                    s *= updateExpanderGain(abs(s))
                }
                s = softLimit(s * gain)
                out.putShort((s * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            }
        }

        val consumed = frames * frameSize
        inputBuffer.position(startPos + consumed)
        val leftover = remaining - consumed
        repeat(leftover) { out.put(inputBuffer.get()) }
        out.flip()
    }

    private fun processChannelFilters(ch: Int, x: Float): Float {
        // 1) 75 Hz high-pass
        val hp = hpAlpha * (hpPrevY[ch] + x - hpPrevX[ch])
        hpPrevX[ch] = x
        hpPrevY[ch] = hp
        // 2) 290 Hz mud / hall-boxiness cut (-2.5 dB)
        val mud = mudB0 * hp + mudB1 * mudX1[ch] + mudB2 * mudX2[ch] - mudA1 * mudY1[ch] - mudA2 * mudY2[ch]
        mudX2[ch] = mudX1[ch]; mudX1[ch] = hp
        mudY2[ch] = mudY1[ch]; mudY1[ch] = mud
        // 3) 1.9 kHz gentle vocal clarity lift (+1.0 dB)
        val pres = presB0 * mud + presB1 * presX1[ch] + presB2 * presX2[ch] - presA1 * presY1[ch] - presA2 * presY2[ch]
        presX2[ch] = presX1[ch]; presX1[ch] = mud
        presY2[ch] = presY1[ch]; presY1[ch] = pres
        return pres
    }

    private fun extractSibilance(ch: Int, x: Float): Float {
        val sib = sibAlpha * (sibPrevY[ch] + x - sibPrevX[ch])
        sibPrevX[ch] = x
        sibPrevY[ch] = sib
        return sib
    }

    private fun lowPass(ch: Int, x: Float): Float {
        val y = lpPrevY[ch] + lpAlpha * (x - lpPrevY[ch])
        lpPrevY[ch] = y
        return y
    }

    private fun updateDeEsserGain(sibAbs: Float, broadAbs: Float): Float {
        sibEnv += (if (sibAbs > sibEnv) sibAtk else sibRel) * (sibAbs - sibEnv)
        broadEnv += (if (broadAbs > broadEnv) broadAtk else broadRel) * (broadAbs - broadEnv)

        // Trigger smoothly only when high-frequency sibilance stands out strongly over vocal body.
        var target = 1.0f
        if (sibEnv > SIB_FLOOR) {
            val ratio = sibEnv / maxOf(broadEnv, 0.001f)
            val excessRatio = (ratio - SIB_RATIO_THRESHOLD).coerceAtLeast(0f)
            val excessLevel = ((sibEnv - SIB_FLOOR) / 0.16f).coerceIn(0f, 1f)
            if (excessRatio > 0f) {
                val reduction = (excessRatio * 1.45f * (0.45f + 0.55f * excessLevel)).coerceIn(0f, MAX_DEESS_REDUCTION)
                target = 1.0f - reduction
            }
        }
        deEssGain += (if (target < deEssGain) gainAtk else gainRel) * (target - deEssGain)
        return deEssGain
    }

    private fun updateExpanderGain(level: Float): Float {
        expEnv += (if (level > expEnv) expAtk else expRel) * (level - expEnv)
        val target = if (expEnv >= NOISE_FLOOR) {
            1.0f
        } else {
            val r = (expEnv / NOISE_FLOOR).coerceIn(0f, 1f)
            MIN_EXPANDER_GAIN + (1.0f - MIN_EXPANDER_GAIN) * r * r
        }
        expGain += (if (target > expGain) expAtk else expRel) * (target - expGain)
        return expGain
    }

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= LIMIT_KNEE) return x
        val sign = if (x >= 0f) 1f else -1f
        val over = (ax - LIMIT_KNEE) / (LIMIT_CEILING - LIMIT_KNEE)
        return sign * (LIMIT_KNEE + (LIMIT_CEILING - LIMIT_KNEE) * tanh(over.toDouble()).toFloat())
    }

    private fun recomputeCoefficients(sr: Int) {
        val fs = sr.toDouble().coerceAtLeast(8_000.0)
        hpAlpha = exp(-2.0 * PI * 75.0 / fs).toFloat()
        sibAlpha = exp(-2.0 * PI * 4_800.0 / fs).toFloat()
        lpAlpha = (1.0 - exp(-2.0 * PI * minOf(13_800.0, fs * 0.44) / fs)).toFloat().coerceIn(0.05f, 1.0f)

        sibAtk = timeCoeff(fs, 0.0012)
        sibRel = timeCoeff(fs, 0.035)
        broadAtk = timeCoeff(fs, 0.004)
        broadRel = timeCoeff(fs, 0.085)
        gainAtk = timeCoeff(fs, 0.0018)
        gainRel = timeCoeff(fs, 0.045)
        expAtk = timeCoeff(fs, 0.006)
        expRel = timeCoeff(fs, 0.140)

        // RBJ Audio EQ Cookbook peaking filters
        val mud = rbjPeaking(fs, freq = 290.0, q = 1.0, gainDb = -2.5)
        mudB0 = mud[0]; mudB1 = mud[1]; mudB2 = mud[2]; mudA1 = mud[3]; mudA2 = mud[4]

        val pres = rbjPeaking(fs, freq = 1_900.0, q = 0.9, gainDb = 1.0)
        presB0 = pres[0]; presB1 = pres[1]; presB2 = pres[2]; presA1 = pres[3]; presA2 = pres[4]
    }

    private fun rbjPeaking(fs: Double, freq: Double, q: Double, gainDb: Double): FloatArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freq.coerceIn(20.0, fs * 0.45) / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a
        return floatArrayOf(
            (b0 / a0).toFloat(),
            (b1 / a0).toFloat(),
            (b2 / a0).toFloat(),
            (a1 / a0).toFloat(),
            (a2 / a0).toFloat(),
        )
    }

    private fun timeCoeff(fs: Double, seconds: Double): Float =
        (1.0 - exp(-1.0 / (fs * seconds).coerceAtLeast(1.0))).toFloat()

    private fun resetState() {
        hpPrevX.fill(0f); hpPrevY.fill(0f)
        sibPrevX.fill(0f); sibPrevY.fill(0f)
        lpPrevY.fill(0f)
        mudX1.fill(0f); mudX2.fill(0f); mudY1.fill(0f); mudY2.fill(0f)
        presX1.fill(0f); presX2.fill(0f); presY1.fill(0f); presY2.fill(0f)
        sibEnv = 0f; broadEnv = 0f; deEssGain = 1f
        expEnv = 0f; expGain = 1f
    }

    private companion object {
        const val INV_32768 = 1f / 32768f
        const val SIDE_WIDTH_SCALE = 0.72f
        const val SIB_FLOOR = 0.042f
        const val SIB_RATIO_THRESHOLD = 0.30f
        const val MAX_DEESS_REDUCTION = 0.62f // up to ~ -8.4 dB on harsh sibilance peaks
        const val NOISE_FLOOR = 0.0028f // ~ -51 dBFS
        const val MIN_EXPANDER_GAIN = 0.25f // ~ -12 dB max attenuation during silence/hiss
        const val LIMIT_KNEE = 0.72f
        const val LIMIT_CEILING = 0.94f // -0.5 dBFS headroom prevents Bluetooth A2DP clipping
    }
}

/** Downloads an M3U file following up to 5 HTTP/HTTPS redirects (including cross-protocol). */
private fun fetchTextWithRedirects(startUrl: String): Result<String> = runCatching {
    var current = startUrl
    repeat(6) {
        val conn = (URL(current).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", NEXA_USER_AGENT)
            setRequestProperty("Accept", "*/*")
        }
        try {
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: error("Redirect without Location ($code)")
                current = URL(URL(current), loc).toString()
            } else if (code in 200..299) {
                return@runCatching conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                error("HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }
    error("Too many redirects")
}

private val ATTR_REGEX = Regex("([a-zA-Z0-9_-]+)\\s*=\\s*\"([^\"]*)\"")

/** Parses standard #EXTM3U / #EXTINF playlists (supports tvg-name, tvg-logo, group-title). */
internal fun parseM3uPlaylist(text: String): List<NexaChannel> {
    val lines = text.removePrefix("\uFEFF").lineSequence()
    val out = ArrayList<NexaChannel>()
    var pendingName: String? = null
    var pendingGroup = ""
    var pendingLogo: String? = null

    for (raw in lines) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("#EXTINF", ignoreCase = true)) {
            val attrs = HashMap<String, String>()
            ATTR_REGEX.findAll(line).forEach { m ->
                attrs[m.groupValues[1].lowercase()] = m.groupValues[2].trim()
            }
            val commaIdx = line.lastIndexOf(',')
            val display = if (commaIdx >= 0 && commaIdx < line.lastIndex) line.substring(commaIdx + 1).trim() else ""
            pendingName = display.ifBlank { attrs["tvg-name"].orEmpty() }
            pendingGroup = attrs["group-title"].orEmpty().ifBlank { "عمومی" }
            pendingLogo = attrs["tvg-logo"]?.takeIf { it.startsWith("http") }
        } else if (!line.startsWith("#")) {
            if (line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true)) {
                val name = pendingName?.takeIf { it.isNotBlank() } ?: line.substringAfterLast('/').substringBefore('?').ifBlank { "Channel ${out.size + 1}" }
                out.add(
                    NexaChannel(
                        id = "${out.size}_${line.hashCode()}",
                        name = name,
                        url = line,
                        group = pendingGroup.ifBlank { "عمومی" },
                        logo = pendingLogo,
                    ),
                )
            }
            pendingName = null
            pendingGroup = ""
            pendingLogo = null
        }
    }
    return out
}
