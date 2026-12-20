package io.github.jezdd.protecttv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import kotlin.math.roundToInt
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** The camera list, loaded once above the sections so switching tabs doesn't fetch it again. */
@Stable
class CameraListState(val api: ProtectApiClient) {
    var cameras by mutableStateOf<List<ProtectCamera>>(emptyList())
        internal set
    var loading by mutableStateOf(true)
        internal set

    /** A fixed sentence from [SafeErrors], never raw exception text. */
    var error by mutableStateOf<String?>(null)
        internal set

    /** Set when loading failed because the console's certificate no longer matches the pinned one. */
    var certificateChange by mutableStateOf<ConsoleCertificateChangedException?>(null)
        internal set
    var consoleInfo by mutableStateOf<ConsoleInfo?>(null)
        internal set
}

/** Loads the cameras for this console; loads again whenever [reloadKey] changes. */
@Composable
fun rememberCameraListState(host: String, apiKey: String, reloadKey: Int): CameraListState {
    val state = remember(host, apiKey) { CameraListState(ProtectApiClient(host, apiKey)) }
    LaunchedEffect(state, reloadKey) {
        state.loading = true
        state.error = null
        state.certificateChange = null
        try {
            // The console's name is a nice-to-have: never let it block or fail the camera list.
            state.api.fetchConsoleInfo()?.let { state.consoleInfo = it }
            state.cameras = state.api.fetchCameras()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Always one of the app's own fixed sentences, never the raw error text.
            state.error = SafeErrors.userText(e)
            state.certificateChange = findCertificateChange(e)
            ConsoleHttp.logFailure("Couldn't load cameras", e)
        }
        state.loading = false
    }
    return state
}

/** Where a camera grid was left: kept above the sections so focus and scroll survive tab switches. */
@Stable
class CameraGridUi {
    var lastFocused by mutableIntStateOf(0)
    val gridState = LazyGridState()
}

/**
 * The Cameras section: a header line (console name, camera count, console load, advice) with a
 * Refresh button, above the camera grid.
 */
@Composable
fun CamerasScreen(
    state: CameraListState,
    settings: AppSettings,
    network: NetworkState,
    ui: CameraGridUi,
    focus: ContentFocus,
    onOpenCamera: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onReviewCertificate: (ConsoleCertificateChangedException) -> Unit,
) {
    val cameras = state.cameras
    val loading = state.loading
    val error = state.error
    val context = LocalContext.current
    val appVersion = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    }
    val consoleDevice = network.snapshot?.console?.takeIf { settings.showNetwork && network.status is NetworkStatus.Ok }
    val consoleStats = consoleDevice?.stats
    val consoleBusy = network.issues.any { it.kind == IssueKind.CPU_HIGH && it.deviceId != null && it.deviceId == consoleDevice?.id }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // e.g. "Home NVR · 3 cameras · 192.168.1.1 · v1.3.1"
                val cameraCount = if (loading) null else "${cameras.size} camera${if (cameras.size == 1) "" else "s"}"
                val subtitle = listOfNotNull(state.consoleInfo?.name, cameraCount, state.api.host.ifEmpty { null }, appVersion?.let { "v$it" })
                    .joinToString("  ·  ")
                Text(subtitle, color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val stats = consoleStats
                if (stats != null) Text(
                    buildAnnotatedString {
                        append("Console")
                        stats.cpuPct?.let {
                            append("  ·  ")
                            withStyle(SpanStyle(color = if (consoleBusy) TvColors.Warning else TvColors.TextDim)) {
                                append(if (consoleBusy) "CPU ${it.roundToInt()}% (busy)" else "CPU ${it.roundToInt()}%")
                            }
                        }
                        stats.memPct?.let {
                            val high = it >= HealthRules.MEMORY_HIGH_PCT
                            append("  ·  ")
                            withStyle(SpanStyle(color = if (high) TvColors.Warning else TvColors.TextDim)) {
                                append(if (high) "Mem ${it.roundToInt()}% (high)" else "Mem ${it.roundToInt()}%")
                            }
                        }
                        stats.uptimeSec?.let { append("  ·  Up ${formatUptime(it)}") }
                    },
                    color = TvColors.TextDim,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!loading && error == null) {
                    // Protect TV never changes Protect settings, so tell the user what to switch on themselves.
                    val liveGridActive = settings.liveGrid && cameras.size <= AppSettings.MAX_LIVE_GRID_CAMERAS
                    val offCount = cameras.count { it.rtspOff }
                    val highOnlyCount = if (liveGridActive) cameras.count { it.highOnly } else 0
                    val busyCpu = consoleStats?.cpuPct?.takeIf { consoleBusy }
                    val hints = listOfNotNull(
                        busyCpu?.let { "Console busy (CPU ${it.roundToInt()}%) – live video may stutter" },
                        if (offCount > 0) "${cameraWord(offCount)} RTSP off – turn it on in UniFi Protect for live video" else null,
                        if (highOnlyCount > 0) "${cameraWord(highOnlyCount)} only High quality on – turn on Medium in Protect for live video in the grid" else null,
                    )
                    hints.forEach { Text(it, color = TvColors.Warning, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            Spacer(Modifier.width(24.dp))
            // Kept clear of the focus scale so the enlarged button stays inside the safe margin.
            TvButton("Refresh", onClick = onRefresh, modifier = Modifier.padding(end = 4.dp))
        }
        Spacer(Modifier.height(10.dp))
        CameraArea(
            state = state,
            settings = settings,
            ui = ui,
            focus = focus,
            onOpenCamera = onOpenCamera,
            onRetry = onRefresh,
            onOpenSettings = onOpenSettings,
            onReviewCertificate = onReviewCertificate,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}

/**
 * The camera grid with its loading, error and empty states. Used by the Cameras section and,
 * at two-thirds width, by the Wall. OK on a tile calls [onOpenCamera] with the camera's index.
 */
@Composable
fun CameraArea(
    state: CameraListState,
    settings: AppSettings,
    ui: CameraGridUi,
    focus: ContentFocus,
    onOpenCamera: (Int) -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onReviewCertificate: (ConsoleCertificateChangedException) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cameras = state.cameras
    // A certificate mismatch met after the list was loaded (by a snapshot, or by an encrypted
    // live tile) never reaches the list's own error state, so it is picked up here: the grid is
    // replaced by the same panel, which also stops every tile from retrying the refused handshake.
    val certificateAlert by ConsoleHttp.certificateAlert.collectAsState()
    val liveChange = consoleCertificateChange(certificateAlert, state.api.host, includeStream = settings.useRtsps)
    val error = state.error ?: liveChange?.let { SafeErrors.CERT_CHANGED }
    val retry: () -> Unit = {
        // Drop the alert so the grid's connections are really tried again; a mismatch that is
        // still there raises it again at once.
        liveChange?.let { ConsoleHttp.dismissAlert(it) }
        onRetry()
    }
    // Unattended wall: look again by itself once a minute, in case the pinned certificate is back
    // (the mismatch may have been another device answering briefly at the console's address).
    val listChange = state.certificateChange
    val currentOnRetry by rememberUpdatedState(onRetry)
    if (!state.loading && listChange != null) {
        // The list itself failed to load: load it again.
        LaunchedEffect(listChange) {
            delay(CERTIFICATE_RECHECK_MS * 2)
            ConsoleHttp.dismissAlert(listChange)
            currentOnRetry()
        }
    } else if (!state.loading && state.error == null && liveChange != null) {
        // The list is fine; bring the tiles back. A mismatch that is still there raises the alert again.
        LaunchedEffect(liveChange) {
            delay(CERTIFICATE_RECHECK_MS * 2)
            ConsoleHttp.dismissAlert(liveChange)
        }
    }
    Box(modifier) {
        when {
            state.loading -> MessagePanel(title = "Connecting to ${state.api.host.ifEmpty { "the console" }}…")

            error != null -> {
                val change = state.certificateChange ?: liveChange
                val first = remember { FocusRequester() }
                ContentEntry(focus, "camera-error") { first.requestFocus() }
                MessagePanel(
                    title = if (change != null) "Console identity changed" else "Couldn't load cameras",
                    body = error,
                    bodyColor = TvColors.Error,
                    detail = if (change != null) "Cameras stay paused until you review the new certificate." else null,
                ) {
                    if (change != null) {
                        // The pinned certificate no longer matches. Only the user can decide to accept the new one.
                        TvButton("Review certificate", primary = true, onClick = { onReviewCertificate(change) }, focusRequester = first)
                        TvButton("Try again", onClick = retry)
                    } else {
                        TvButton("Try again", primary = true, onClick = onRetry, focusRequester = first)
                    }
                    TvButton("Open Settings", onClick = onOpenSettings)
                }
            }

            cameras.isEmpty() -> MessagePanel(
                title = "No connected cameras found",
                body = "Cameras that are offline or still adopting are hidden.",
            )

            else -> CameraGrid(
                api = state.api,
                cameras = cameras,
                settings = settings,
                ui = ui,
                focus = focus,
                onOpenCamera = onOpenCamera,
            )
        }
    }
}

/** The grid itself: live tiles for up to [AppSettings.MAX_LIVE_GRID_CAMERAS] cameras, snapshots otherwise. */
@Composable
fun CameraGrid(
    api: ProtectApiClient,
    cameras: List<ProtectCamera>,
    settings: AppSettings,
    ui: CameraGridUi,
    focus: ContentFocus,
    onOpenCamera: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val requesters = remember(cameras) { List(cameras.size) { FocusRequester() } }
    // Bring the tile that had focus last back on screen (after full screen, or a tab switch).
    LaunchedEffect(requesters) { ui.gridState.scrollToItem(ui.lastFocused.coerceIn(0, cameras.lastIndex)) }
    ContentEntry(focus, requesters) { requesters[ui.lastFocused.coerceIn(0, cameras.lastIndex)].requestFocus() }
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Size tiles so every row fits on screen (up to 3 rows; more than that scrolls), with the
        // column count that gives the largest tiles in this area: the Wall's camera area is much
        // narrower than the Cameras section's, and one camera gets the whole area.
        val spacing = 16.dp
        val pad = 8.dp
        val columns = cameraGridColumns(cameras.size, maxWidth.value, maxHeight.value, spacing.value, pad.value)
        val tileWidth = cameraTileWidthDp(cameras.size, columns, maxWidth.value, maxHeight.value, spacing.value, pad.value).dp
        val gridWidth = minOf(maxWidth, tileWidth * columns + spacing * (columns - 1) + pad * 2)
        // Too narrow for "RTSP OFF" next to a 12-hour time.
        val compactTiles = tileWidth < 210.dp
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = ui.gridState,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
            contentPadding = PaddingValues(pad),
            modifier = Modifier.width(gridWidth).fillMaxHeight(),
        ) {
            items(cameras.size, key = { cameras[it].id }) { i ->
                CameraTile(
                    api = api,
                    camera = cameras[i],
                    cameraCount = cameras.size,
                    // Live tiles only for small setups; bigger grids always use snapshots.
                    live = settings.liveGrid && cameras.size <= AppSettings.MAX_LIVE_GRID_CAMERAS,
                    snapshotSeconds = settings.snapshotSeconds,
                    useRtsps = settings.useRtsps,
                    compact = compactTiles,
                    focusRequester = requesters[i],
                    onFocused = { ui.lastFocused = i },
                    onClick = { onOpenCamera(i) },
                )
            }
        }
    }
}

/** "1 camera has" / "2 cameras have". */
private fun cameraWord(count: Int) = if (count == 1) "1 camera has" else "$count cameras have"

@Composable
private fun CameraTile(
    api: ProtectApiClient,
    camera: ProtectCamera,
    cameraCount: Int,
    live: Boolean,
    snapshotSeconds: Int,
    useRtsps: Boolean,
    compact: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "tileScale")
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(shape)
            .background(Color.Black)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        // Null if no light stream is on, or the console's stream address failed validation.
        val stream = camera.gridStream(cameraCount)?.let { api.playableUrl(it, useRtsps) }
        val isLive = live && stream != null
        var snapshotTime by remember(camera.id) { mutableStateOf<LocalTime?>(null) }
        if (isLive) {
            RtspVideoPlayer(
                url = stream,
                muted = true,
                fill = true,
                textureView = true,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            SnapshotImage(
                api = api,
                cameraId = camera.id,
                refreshSeconds = snapshotSeconds,
                onUpdated = { snapshotTime = LocalTime.now() },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Top-left badges: "LIVE" for live video, otherwise the time of the last snapshot,
        // plus "RTSP OFF" when the camera has no stream switched on in Protect.
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isLive) {
                TileBadge("LIVE", TvColors.Live)
            } else {
                if (camera.rtspOff) TileBadge("RTSP OFF", TvColors.Warning, textColor = Color.Black)
                // On a narrow tile the two badges don't fit side by side with "AM"/"PM": drop the marker.
                val formatter = timeFormatter(short = compact && camera.rtspOff)
                snapshotTime?.let { TileBadge(it.format(formatter), Color.Black.copy(alpha = 0.6f)) }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                camera.name,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Focus ring drawn on top of the video.
        Box(
            Modifier.fillMaxSize().border(
                width = if (focused) 4.dp else 2.dp,
                color = if (focused) TvColors.Accent else Color.White.copy(alpha = 0.10f),
                shape = shape,
            )
        )
    }
}

@Composable
private fun TileBadge(text: String, color: Color, modifier: Modifier = Modifier, textColor: Color = Color.White) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        // Never wraps: a two-line badge would cover a small tile's picture.
        Text(
            text, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
            maxLines = 1, softWrap = false,
        )
    }
}

/** The device's 12- or 24-hour time format; [short] leaves the AM/PM marker off. */
@Composable
internal fun timeFormatter(short: Boolean = false): DateTimeFormatter {
    val context = LocalContext.current
    return remember(short) {
        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else if (short) "h:mm" else "h:mm a")
    }
}

/**
 * Camera snapshot refreshed every [refreshSeconds] (a user setting, default 30). Requests are
 * sequential per tile, so a slow console simply refreshes less often rather than piling up.
 */
@Composable
internal fun SnapshotImage(
    api: ProtectApiClient,
    cameraId: String,
    refreshSeconds: Int,
    onUpdated: () -> Unit,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val currentOnUpdated by rememberUpdatedState(onUpdated)
    var image by remember(cameraId) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(cameraId) { mutableStateOf(false) }

    // A certificate mismatch on the console's web port pauses the refresh: repeating a refused
    // handshake every few seconds helps nobody. Whoever shows this picture explains why.
    val certificateAlert by ConsoleHttp.certificateAlert.collectAsState()
    val blockedBy = consoleCertificateChange(certificateAlert, api.host, includeStream = false)

    LaunchedEffect(api, cameraId, refreshSeconds, blockedBy) {
        if (blockedBy != null) {
            // Look once more after a while, in case the pinned certificate is back. Dropping the
            // alert restarts this effect; a mismatch that is still there raises it again.
            delay(CERTIFICATE_RECHECK_MS)
            ConsoleHttp.dismissAlert(blockedBy)
            return@LaunchedEffect
        }
        val intervalMs = refreshSeconds * 1_000L
        while (isActive) {
            val startedAt = System.currentTimeMillis()
            val bitmap = try {
                withContext(Dispatchers.IO) {
                    api.fetchSnapshot(cameraId)?.let { decodeScaled(it, targetWidth = 960) }
                }
            } catch (e: ConsoleCertificateChangedException) {
                // Not "no image": the console's identity is in question. The alert this raised
                // restarts the effect in its paused branch; should the alert already be gone
                // again, wait just as long before the next attempt.
                delay(CERTIFICATE_RECHECK_MS)
                continue
            }
            if (bitmap != null) {
                image = bitmap.asImageBitmap()
                failed = false
                currentOnUpdated()
            } else if (image == null) {
                failed = true
            }
            // Retry sooner if we have nothing to show yet; otherwise keep to the chosen interval,
            // counting the time the fetch itself took.
            val waitMs = if (image == null) minOf(5_000L, intervalMs) else intervalMs
            delay((waitMs - (System.currentTimeMillis() - startedAt)).coerceAtLeast(0L))
        }
    }

    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val current = image
        when {
            current != null -> Image(
                bitmap = current,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
            failed -> Text("No image", color = TvColors.TextDim, fontSize = 16.sp)
            else -> CircularProgressIndicator(color = TvColors.Accent, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
        }
    }
}

/** Decodes a JPEG at roughly [targetWidth] pixels to keep memory low on FireStick. */
private fun decodeScaled(bytes: ByteArray, targetWidth: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}
