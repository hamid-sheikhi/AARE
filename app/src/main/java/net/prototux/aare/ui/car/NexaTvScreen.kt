package net.prototux.aare.ui.car

import android.content.Context
import android.media.audiofx.LoudnessEnhancer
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.DiagLog
import net.prototux.aare.host.templates.CarKeyboard
import net.prototux.aare.host.templates.KeyboardMode
import net.prototux.aare.host.templates.KeyboardSink
import net.prototux.aare.media.Placeholder
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Built-in live IPTV player consuming Persian M3U playlists from itsyebekhe/nexa
 * (or any user-supplied .m3u URL). Uses AARE's existing Media3 ExoPlayer + HLS
 * dependencies and TextureView for safe compositing on Android 9 VirtualDisplay.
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

private enum class NexaPreset(val key: String, val label: String, val url: String) {
    SD("sd", "SD", "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist_sd.m3u"),
    HD("hd", "HD", "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist_hd.m3u"),
    ALL("all", "همه", "https://raw.githubusercontent.com/itsyebekhe/nexa/main/playlist.m3u"),
    CUSTOM("custom", "لینک", ""),
}

private const val NEXA_PREFS = "aare_nexa_tv"
private const val KEY_PRESET = "preset"
private const val KEY_CUSTOM_URL = "custom_url"
private const val KEY_FAVORITES = "favorites"
private const val KEY_LAST_URL = "last_url"
private const val KEY_RIGHT_MARGIN_MODE = "right_margin_mode_v2"
private const val KEY_BOOST_MODE = "boost_mode"
private const val KEY_CRASH_GUARD = "starting_url"
private const val KEY_CACHE_PREFIX = "cache_"
private const val FAVORITES_GROUP = "★ علاقه‌مندی"
private const val ALL_GROUP = "همه"

private val RIGHT_MARGINS_DP = intArrayOf(0, 140, 176, 104)
private val AUDIO_BOOST_DB = intArrayOf(0, 2, 4, 6)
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
    var customUrl by remember { mutableStateOf(prefs.getString(KEY_CUSTOM_URL, "") ?: "") }
    var favorites by remember { mutableStateOf(prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()) }
    // Default mode 1 = 140.dp clearance for TF790 floating right taskbar (cycles 140 -> 176 -> 104 -> 0).
    var rightMarginMode by remember { mutableIntStateOf(prefs.getInt(KEY_RIGHT_MARGIN_MODE, 1).coerceIn(0, RIGHT_MARGINS_DP.lastIndex)) }
    val rightMarginDp = RIGHT_MARGINS_DP[rightMarginMode]
    // Default 0dB for clean original audio (optional +2/+4/+6dB LoudnessEnhancer pill if a stream is very quiet).
    var boostMode by remember { mutableIntStateOf(prefs.getInt(KEY_BOOST_MODE, 0).coerceIn(0, AUDIO_BOOST_DB.lastIndex)) }
    val boostDb = AUDIO_BOOST_DB[boostMode]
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

    val player = remember(context) { createNexaPlayer(context) }
    val playerReleased = remember(player) { AtomicBoolean(false) }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }
    var audioSessionId by remember { mutableIntStateOf(C.AUDIO_SESSION_ID_UNSET) }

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
        if (ch.url.contains(".mpd", ignoreCase = true)) {
            isBuffering = false
            isPlaying = false
            savePref { remove(KEY_CRASH_GUARD) }
            streamError = "این شبکه با فرمت DASH (.mpd) است و پشتیبانی نمی‌شود"
            DiagLog.add("nexa-tv: skipped unsupported DASH stream ${ch.name} (${ch.url})")
            return
        }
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
            DiagLog.add("nexa-tv: play ${ch.name} (${ch.url})")
        }.onFailure { err ->
            isBuffering = false
            isPlaying = false
            savePref { remove(KEY_CRASH_GUARD) }
            streamError = "خطا در شروع پخش (${err.javaClass.simpleName})"
            DiagLog.add("nexa-tv: playChannel error ${err.javaClass.simpleName}: ${err.message}")
        }
    }

    fun loadPlaylist(targetPreset: NexaPreset, urlOverride: String? = null) {
        val url = (urlOverride ?: if (targetPreset == NexaPreset.CUSTOM) customUrl else targetPreset.url).trim()
        if (url.isBlank()) {
            channels = emptyList()
            loadError = "لینک لیست .m3u را وارد کنید"
            editTarget = NexaEditTarget.CUSTOM_URL
            urlDraft = customUrl
            return
        }
        val cacheKey = KEY_CACHE_PREFIX + targetPreset.key
        val cached = prefs.getString(cacheKey, null)
        if (!cached.isNullOrBlank()) {
            val parsed = runCatching { parseM3uPlaylist(cached) }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) {
                channels = parsed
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

            override fun onAudioSessionIdChanged(sessionId: Int) {
                audioSessionId = sessionId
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
        audioSessionId = player.audioSessionId
        onDispose {
            playerReleased.set(true)
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
            runCatching { player.removeListener(listener) }
            runCatching { player.release() }
        }
    }

    LaunchedEffect(presetKey) {
        DiagLog.add("nexa-tv: open preset=${preset.key} driving=$driving")
        selectedGroup = ALL_GROUP
        loadPlaylist(preset)
    }

    // Never allocate native LoudnessEnhancer at 0dB: Samsung Android 9 libaudioeffect can crash natively.
    LaunchedEffect(audioSessionId, boostDb) {
        if (boostDb <= 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0 || playerReleased.get()) {
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
            return@LaunchedEffect
        }
        val enh = runCatching {
            loudnessEnhancer?.release()
            LoudnessEnhancer(audioSessionId).apply {
                setTargetGain(boostDb * 100)
                enabled = true
            }
        }.onFailure {
            DiagLog.add("nexa-tv: loudness enhancer skipped: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
        loudnessEnhancer = enh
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

    fun cycleBoost() {
        val next = (boostMode + 1) % AUDIO_BOOST_DB.size
        boostMode = next
        savePref { putInt(KEY_BOOST_MODE, next) }
        val db = AUDIO_BOOST_DB[next]
        if (db <= 0) {
            runCatching { loudnessEnhancer?.release() }
            loudnessEnhancer = null
        } else {
            loudnessEnhancer?.let { enh ->
                runCatching {
                    enh.setTargetGain(db * 100)
                    enh.enabled = true
                }
            }
        }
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
                    boostDb = boostDb,
                    driving = driving,
                    passengerUnlocked = false,
                    loading = false,
                    onSelectPreset = {},
                    onRefresh = {},
                    onCycleMargin = ::cycleRightMargin,
                    onCycleBoost = ::cycleBoost,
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
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "فقط برای سرنشین کنار راننده — راننده نباید هنگام رانندگی به صفحه نگاه کند",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .carClickable(RoundedCornerShape(10.dp)) { passengerAllowed = true }
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Text(
                            "ادامه پخش (حالت سرنشین)",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelLarge,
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
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                activeChannel?.group?.takeIf { it.isNotBlank() }?.let { g ->
                                    Text(
                                        g,
                                        color = Color.White.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                if (rightMarginDp > 0) "◄ ${rightMarginDp}dp" else "► 0dp",
                                color = Color.White.copy(alpha = 0.9f),
                                style = MaterialTheme.typography.labelMedium,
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
                boostDb = boostDb,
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
                onCycleBoost = ::cycleBoost,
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
                    Column(Modifier.weight(0.38f).fillMaxHeight()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(36.dp)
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
                                    modifier = Modifier.size(16.dp),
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
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.weight(1f),
                                )
                                if (activeText.isNotEmpty()) {
                                    Box(
                                        Modifier
                                            .size(24.dp)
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
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                            Box(
                                Modifier
                                    .height(36.dp)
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
                                    .padding(horizontal = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (isUrl) "بارگذاری" else "تأیید (${filtered.size})",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        if (isUrl) {
                            Text(
                                "لینک کامل فایل .m3u را وارد کنید و روی بارگذاری بزنید.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(4.dp),
                            )
                        } else if (filtered.isEmpty()) {
                            Text(
                                "شبکه‌ای پیدا نشد",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.5.sp,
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
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            ch.name,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 13.sp,
                                            lineHeight = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (ch.group.isNotBlank()) "${ch.group} • $hostLabel" else hostLabel,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 10.5.sp,
                                            lineHeight = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        Modifier.weight(0.62f).fillMaxHeight().padding(end = 6.dp),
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
                // Left: balanced readable channel list (32%) so the video preview stays large (68%).
                Column(
                    Modifier
                        .weight(0.32f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                            .height(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .carClickable(RoundedCornerShape(8.dp)) { editTarget = NexaEditTarget.SEARCH }
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Search,
                            contentDescription = "جستجو",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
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
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .carClickable(CircleShape) { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "پاک کردن",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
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
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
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
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .carClickable(RoundedCornerShape(7.dp)) { loadPlaylist(preset) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("تلاش مجدد", fontSize = 10.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            itemsIndexed(filtered, key = { idx, ch -> "${idx}_${ch.url}" }) { _, ch ->
                                val selected = activeChannel?.url == ch.url
                                val fav = ch.url in favorites
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceContainer,
                                        )
                                        .then(
                                            if (selected) Modifier.border(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(8.dp),
                                            ) else Modifier,
                                        )
                                        .carClickable(RoundedCornerShape(8.dp)) {
                                            editTarget = NexaEditTarget.NONE
                                            playChannel(ch, forceReload = true)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            ch.name,
                                            fontSize = 13.5.sp,
                                            lineHeight = 17.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (ch.group.isNotBlank()) {
                                            Text(
                                                ch.group,
                                                fontSize = 11.sp,
                                                lineHeight = 14.sp,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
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
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .carClickable(CircleShape) { toggleFavorite(ch) }
                                            .padding(3.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Right: large live video preview (68%) + compact transport controls
                Column(Modifier.weight(0.68f).fillMaxHeight().background(Color.Black)) {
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
                                    style = MaterialTheme.typography.bodyMedium,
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
                        fullScreen = false,
                        onPrev = { stepChannel(-1) },
                        onTogglePlay = {
                            if (streamError != null) activeChannel?.let { playChannel(it, forceReload = true) }
                            else player.playWhenReady = !player.playWhenReady
                        },
                        onNext = { stepChannel(1) },
                        onToggleFavorite = { activeChannel?.let(::toggleFavorite) },
                        onToggleMute = { muted = !muted },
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
    boostDb: Int,
    driving: Boolean,
    passengerUnlocked: Boolean,
    loading: Boolean,
    onSelectPreset: (NexaPreset) -> Unit,
    onRefresh: () -> Unit,
    onCycleMargin: () -> Unit,
    onCycleBoost: () -> Unit,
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
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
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
                    fontSize = 10.sp,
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
            fontSize = 10.sp,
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
            if (boostDb > 0) "+${boostDb}dB" else "0dB",
            fontSize = 10.sp,
            color = if (boostDb > 0) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(if (boostDb > 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                .carClickable(RoundedCornerShape(7.dp), onClick = onCycleBoost)
                .padding(horizontal = 7.dp, vertical = 4.dp),
        )
        Text(
            if (rightMarginDp > 0) "◄ ${rightMarginDp}" else "► 0",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(7.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .carClickable(RoundedCornerShape(7.dp), onClick = onCycleMargin)
                .padding(horizontal = 7.dp, vertical = 4.dp),
        )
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
    fullScreen: Boolean,
    onPrev: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleMute: () -> Unit,
    onReload: () -> Unit,
    onToggleFullScreen: () -> Unit,
) {
    val btnSize = if (fullScreen) 38.dp else 32.dp
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (fullScreen) Color.Black.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = if (fullScreen) 6.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (!fullScreen) {
            Text(
                channel?.name ?: "—",
                fontSize = 11.5.sp,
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
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                streamError,
                color = Color(0xFFFFB4AB),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .carClickable(RoundedCornerShape(8.dp), onClick = onRetry)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("تلاش مجدد", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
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

@OptIn(UnstableApi::class)
private fun createNexaPlayer(context: Context): ExoPlayer {
    val appCtx = context.applicationContext
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(NEXA_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(12_000)
    val renderersFactory = DefaultRenderersFactory(appCtx)
        .setEnableDecoderFallback(true)
    val mediaSourceFactory = DefaultMediaSourceFactory(appCtx)
        .setDataSourceFactory(httpFactory)
    val attrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(appCtx, renderersFactory)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()
        .apply {
            setAudioAttributes(attrs, true)
            playWhenReady = true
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
            val isHttp = line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true)
            val isDash = line.contains(".mpd", ignoreCase = true)
            if (isHttp && !isDash) {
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
