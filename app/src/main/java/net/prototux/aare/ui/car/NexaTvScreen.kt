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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.DiagLog
import net.prototux.aare.host.templates.CarKeyboard
import net.prototux.aare.host.templates.CarTextField
import net.prototux.aare.host.templates.KeyboardMode
import net.prototux.aare.host.templates.KeyboardSink
import net.prototux.aare.media.Placeholder
import java.net.HttpURLConnection
import java.net.URL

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
private const val KEY_RIGHT_MARGIN_MODE = "right_margin_mode"
private const val KEY_CACHE_PREFIX = "cache_"
private const val FAVORITES_GROUP = "★ علاقه‌مندی"
private const val ALL_GROUP = "همه"

private val RIGHT_MARGINS_DP = intArrayOf(0, 104, 156)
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
    // Default mode 1 = 104.dp clearance for TF790 built-in right taskbar (cycles 104 -> 156 -> 0).
    var rightMarginMode by remember { mutableIntStateOf(prefs.getInt(KEY_RIGHT_MARGIN_MODE, 1).coerceIn(0, RIGHT_MARGINS_DP.lastIndex)) }
    val rightMarginDp = RIGHT_MARGINS_DP[rightMarginMode]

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

    fun savePref(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
    }

    fun playChannel(ch: NexaChannel, forceReload: Boolean = false) {
        if (!forceReload && activeChannel?.url == ch.url && streamError == null) {
            player.playWhenReady = !driving
            return
        }
        activeChannel = ch
        streamError = null
        isBuffering = !driving
        savePref { putString(KEY_LAST_URL, ch.url) }
        val mime = if (ch.url.contains(".m3u8", ignoreCase = true)) MimeTypes.APPLICATION_M3U8 else null
        val item = MediaItem.Builder()
            .setUri(ch.url)
            .apply { if (mime != null) setMimeType(mime) }
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = !driving
        DiagLog.add("nexa-tv: play ${ch.name} (${ch.url})")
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
            val parsed = parseM3uPlaylist(cached)
            if (parsed.isNotEmpty()) {
                channels = parsed
                if (activeChannel == null) {
                    val last = prefs.getString(KEY_LAST_URL, null)
                    val match = parsed.firstOrNull { it.url == last } ?: parsed.first()
                    if (!driving) playChannel(match) else activeChannel = match
                }
            }
        }
        loading = true
        loadError = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { fetchTextWithRedirects(url) }
            loading = false
            result.onSuccess { body ->
                val parsed = parseM3uPlaylist(body)
                if (parsed.isEmpty()) {
                    loadError = "کانالی در این فایل .m3u پیدا نشد"
                } else {
                    channels = parsed
                    loadError = null
                    savePref { putString(cacheKey, body) }
                    DiagLog.add("nexa-tv: loaded ${parsed.size} channels from ${targetPreset.key}")
                    val last = prefs.getString(KEY_LAST_URL, null)
                    if (activeChannel == null) {
                        val match = parsed.firstOrNull { it.url == last } ?: parsed.first()
                        if (!driving) playChannel(match) else activeChannel = match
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
                streamError = "پخش این شبکه ممکن نیست (${error.errorCodeName})"
                DiagLog.add("nexa-tv: error ${error.errorCodeName}: ${error.message}")
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(presetKey) {
        selectedGroup = ALL_GROUP
        loadPlaylist(preset)
    }

    LaunchedEffect(driving) {
        if (driving) {
            player.playWhenReady = false
            editTarget = NexaEditTarget.NONE
            fullScreen = false
        } else if (activeChannel != null && streamError == null) {
            player.playWhenReady = true
        }
    }

    LaunchedEffect(muted) {
        player.volume = if (muted) 0f else 1f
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
        if (driving) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                NexaTopBar(
                    preset = preset,
                    rightMarginDp = rightMarginDp,
                    loading = false,
                    onSelectPreset = {},
                    onRefresh = {},
                    onCycleMargin = ::cycleRightMargin,
                    onClose = onClose,
                )
                Placeholder(
                    "پخش زنده تلویزیون فقط در حالت پارک فعال است",
                    loading = false,
                    icon = Icons.Rounded.PauseCircle,
                )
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
                NexaVideoSurface(player, videoAspect, Modifier.fillMaxSize())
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
                onClose = onClose,
            )

            Row(Modifier.weight(1f).fillMaxWidth()) {
                // Left: channel list & search
                Column(
                    Modifier
                        .weight(0.44f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    CarTextField(
                        value = if (editTarget == NexaEditTarget.CUSTOM_URL) urlDraft else searchQuery,
                        hint = if (editTarget == NexaEditTarget.CUSTOM_URL) "لینک فایل .m3u ..." else "جستجوی شبکه...",
                        editing = editTarget != NexaEditTarget.NONE,
                        onFocus = {
                            if (editTarget != NexaEditTarget.CUSTOM_URL) editTarget = NexaEditTarget.SEARCH
                        },
                        onClear = {
                            if (editTarget == NexaEditTarget.CUSTOM_URL) urlDraft = "" else searchQuery = ""
                        },
                        leadingIcon = if (editTarget == NexaEditTarget.CUSTOM_URL) Icons.Rounded.Public else Icons.Rounded.Search,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        groups.forEach { g ->
                            val selected = g == selectedGroup
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    )
                                    .carClickable(RoundedCornerShape(8.dp)) { selectedGroup = g }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    g,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    when {
                        loading && channels.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                        }
                        loadError != null && channels.isEmpty() -> Column(
                            Modifier.fillMaxSize().padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                loadError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(10.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .carClickable(RoundedCornerShape(8.dp)) { loadPlaylist(preset) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text("تلاش مجدد", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(filtered, key = { idx, ch -> "${idx}_${ch.url}" }) { _, ch ->
                                val selected = activeChannel?.url == ch.url
                                val fav = ch.url in favorites
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceContainer,
                                        )
                                        .then(
                                            if (selected) Modifier.border(
                                                1.5.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(10.dp),
                                            ) else Modifier,
                                        )
                                        .carClickable(RoundedCornerShape(10.dp)) {
                                            editTarget = NexaEditTarget.NONE
                                            playChannel(ch, forceReload = true)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            ch.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (ch.group.isNotBlank()) {
                                            Text(
                                                ch.group,
                                                style = MaterialTheme.typography.labelSmall,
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
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .carClickable(CircleShape) { toggleFavorite(ch) }
                                            .padding(4.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Right: live video preview + transport controls
                Column(Modifier.weight(0.56f).fillMaxHeight().background(Color.Black)) {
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
                                    modifier = Modifier.size(56.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "یک شبکه انتخاب کنید",
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            NexaVideoSurface(player, videoAspect, Modifier.fillMaxSize())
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

            if (editTarget != NexaEditTarget.NONE) {
                val sink = object : KeyboardSink {
                    override fun type(text: String) {
                        if (editTarget == NexaEditTarget.CUSTOM_URL) urlDraft += text else searchQuery += text
                    }

                    override fun backspace() {
                        if (editTarget == NexaEditTarget.CUSTOM_URL) {
                            if (urlDraft.isNotEmpty()) urlDraft = urlDraft.dropLast(1)
                        } else if (searchQuery.isNotEmpty()) {
                            searchQuery = searchQuery.dropLast(1)
                        }
                    }

                    override fun submit() {
                        if (editTarget == NexaEditTarget.CUSTOM_URL) {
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
                    submitIcon = if (editTarget == NexaEditTarget.CUSTOM_URL) Icons.Rounded.Public else Icons.Rounded.Search,
                )
            }
        }
    }
}

@Composable
private fun NexaTopBar(
    preset: NexaPreset,
    rightMarginDp: Int,
    loading: Boolean,
    onSelectPreset: (NexaPreset) -> Unit,
    onRefresh: () -> Unit,
    onCycleMargin: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NexaCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "بازگشت", onClick = onClose)
        Icon(
            Icons.Rounded.LiveTv,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            "Nexa TV",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        NexaPreset.entries.forEach { p ->
            val selected = p == preset
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                    .carClickable(RoundedCornerShape(8.dp)) { onSelectPreset(p) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    p.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
        Text(
            if (rightMarginDp > 0) "◄ ${rightMarginDp}" else "► 0",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .carClickable(RoundedCornerShape(8.dp), onClick = onCycleMargin)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
        if (loading) {
            CircularProgressIndicator(Modifier.size(22.dp).padding(2.dp), strokeWidth = 2.dp)
        } else {
            NexaCircleButton(Icons.Rounded.Refresh, "به‌روزرسانی لیست", onClick = onRefresh)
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
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (fullScreen) Color.Black.copy(alpha = 0.72f) else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!fullScreen) {
            Text(
                channel?.name ?: "—",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        NexaCircleButton(Icons.Rounded.SkipPrevious, "قبلی", onDark = fullScreen, onClick = onPrev)
        NexaCircleButton(
            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (isPlaying) "توقف" else "پخش",
            filled = true,
            onDark = fullScreen,
            onClick = onTogglePlay,
        )
        NexaCircleButton(Icons.Rounded.SkipNext, "بعدی", onDark = fullScreen, onClick = onNext)
        NexaCircleButton(
            if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            "علاقه‌مندی",
            tint = if (isFavorite) Color(0xFFFFC107) else null,
            onDark = fullScreen,
            onClick = onToggleFavorite,
        )
        NexaCircleButton(
            if (muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
            if (muted) "وصل صدا" else "بی‌صدا",
            onDark = fullScreen,
            onClick = onToggleMute,
        )
        NexaCircleButton(Icons.Rounded.Refresh, "اتصال مجدد", onDark = fullScreen, onClick = onReload)
        NexaCircleButton(
            if (fullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
            if (fullScreen) "خروج از تمام‌صفحه" else "تمام‌صفحه",
            onDark = fullScreen,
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
            .size(40.dp)
            .clip(CircleShape)
            .background(bg)
            .carClickable(CircleShape, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = fg, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun NexaVideoSurface(
    player: ExoPlayer,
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
                    player.setVideoTextureView(this)
                }
            },
            update = { view ->
                player.setVideoTextureView(view)
            },
            onRelease = { view ->
                player.clearVideoTextureView(view)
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
    val httpFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(NEXA_USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(12_000)
    val mediaSourceFactory = DefaultMediaSourceFactory(context)
        .setDataSourceFactory(httpFactory)
    val attrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(context)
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
