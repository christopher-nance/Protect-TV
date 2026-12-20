package io.github.jezdd.protecttv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where a D-pad list was left: scroll position and the row that had focus. Kept above the sections. */
@Stable
open class ListUi {
    var lastKey by mutableStateOf<String?>(null)

    /** Position of the row that had focus last: where to land if that row disappears. */
    @Volatile
    var lastIndex: Int = 0
    val listState = LazyListState()

    /** Attached to the row that should take focus when the list is entered. */
    val entry = FocusRequester()

    /** True while a control above the list (Sort, Show) has focus: the list must not take it away. */
    @Volatile
    var controlsFocused: Boolean = false
}

@Stable
class NetworkUi : ListUi() {
    /** Key of the device whose detail screen is open, or null for the overview. */
    var detailKey by mutableStateOf<String?>(null)
}

/**
 * The row that had focus has left the list: make the row now at its position the entry row,
 * bring it on screen if needed (an unattached row can't take focus) and, with [takeFocus], focus it.
 */
internal suspend fun refocusNearestRow(ui: ListUi, keys: List<String>, takeFocus: Boolean) {
    if (keys.isEmpty()) return
    val index = clampIndex(ui.lastIndex, keys.size)
    ui.lastIndex = index
    ui.lastKey = keys[index]
    if (!takeFocus) return
    if (ui.listState.layoutInfo.visibleItemsInfo.none { it.index == index }) ui.listState.scrollToItem(index)
    withFrameNanos { } // let the row be composed before asking it to take focus
    runCatching { ui.entry.requestFocus() }
}

private val UploadColor = Color.White
private val DownloadColor = TvColors.Accent

/** A device's key in lists: its id, or its position when the console gave it none. */
internal fun deviceKey(device: DeviceStatus, index: Int): String = device.id ?: "device-$index"

/**
 * The Network section. Overview states: loading, live, stale (last data with its age), console
 * unreachable, no Network API access, and console certificate changed. OK on a device opens
 * [DeviceDetailScreen]; Back there returns here with focus on the same row.
 */
@Composable
fun NetworkScreen(
    network: NetworkState,
    ui: NetworkUi,
    focus: ContentFocus,
    onRetry: () -> Unit,
    onReviewCertificate: (ConsoleCertificateChangedException) -> Unit,
) {
    val snapshot = network.snapshot
    if (snapshot == null || network.status is NetworkStatus.CertificateChanged || network.status is NetworkStatus.NoAccess) {
        NetworkUnavailable(network, focus, onRetry, onReviewCertificate)
        return
    }
    val detailKey = ui.detailKey
    val detailIndex = if (detailKey == null) -1 else snapshot.devices.indices.firstOrNull { deviceKey(snapshot.devices[it], it) == detailKey } ?: -1
    if (detailKey != null && detailIndex < 0) {
        // The device left the network while its details were open: back to the list.
        LaunchedEffect(detailKey) { ui.detailKey = null }
    }
    if (detailIndex >= 0) {
        DeviceDetailScreen(
            device = snapshot.devices[detailIndex],
            snapshot = snapshot,
            issues = network.issues,
            focus = focus,
            onBack = { ui.detailKey = null },
        )
        return
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(320.dp).fillMaxHeight()) {
            NetworkStatusBlock(network, sentenceSize = 22.sp)
            Spacer(Modifier.height(12.dp))
            UplinkNumbers(snapshot, numberSize = 30.sp)
            Spacer(Modifier.height(8.dp))
            UplinkTrend(network.trend, Modifier.fillMaxWidth().height(64.dp))
            Text("Gateway uplink, last 30 min", color = TvColors.TextDim, fontSize = 16.sp)
            trendPeakBps(network.trend)?.takeIf { network.trend.size >= 2 }?.let {
                Text("Peak ${formatRate(it)}", color = TvColors.TextDim, fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            ClientTotal(snapshot, numberSize = 30.sp)
            Spacer(Modifier.height(10.dp))
            networkCountLines(snapshot).forEach {
                Text(it, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (network.issues.isNotEmpty()) {
                IssueLines(network.issues, maxLines = 3)
                Spacer(Modifier.height(8.dp))
            }
            Text(
                if (snapshot.devices.size == 1) "1 device  ·  OK opens details" else "${snapshot.devices.size} devices  ·  OK opens details",
                color = TvColors.TextDim,
                fontSize = 16.sp,
            )
            Spacer(Modifier.height(6.dp))
            DeviceList(snapshot, ui, focus)
        }
    }
}

@Composable
private fun DeviceList(snapshot: NetworkSnapshot, ui: NetworkUi, focus: ContentFocus) {
    val devices = snapshot.devices
    if (devices.isEmpty()) {
        MessagePanel(title = "No devices found", body = "The console lists no adopted UniFi devices for this site.")
        return
    }
    val keys = remember(devices) { devices.mapIndexed { i, d -> deviceKey(d, i) } }
    val keySet = remember(keys) { keys.toSet() }
    val entryKey = remember(keys) {
        derivedStateOf { ui.lastKey?.takeIf { it in keySet } ?: keys.getOrNull(clampIndex(ui.lastIndex, keys.size)) }
    }
    ContentEntry(focus, "network-list") { ui.entry.requestFocus() }
    // If the focused device disappears from the list, move focus to the nearest row that still exists.
    LaunchedEffect(keys) {
        val last = ui.lastKey
        if (last != null && last !in keySet) {
            refocusNearestRow(ui, keys, takeFocus = !focus.tabsFocused)
        }
    }
    LazyColumn(
        state = ui.listState,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        // Room for the focus outline of the first and last row.
        contentPadding = PaddingValues(vertical = 2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(devices.size, key = { keys[it] }) { i ->
            val key = keys[i]
            val isEntry by remember(key, entryKey) { derivedStateOf { entryKey.value == key } }
            DeviceRow(
                device = devices[i],
                isEntry = isEntry,
                entry = ui.entry,
                onFocused = {
                    ui.lastKey = key
                    ui.lastIndex = i
                },
                onClick = {
                    ui.lastKey = key
                    ui.lastIndex = i
                    ui.detailKey = key
                },
            )
        }
    }
}

@Composable
private fun DeviceRow(device: DeviceStatus, isEntry: Boolean, entry: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    val state = device.device.state
    TvListRow(isEntry = isEntry, entry = entry, onFocused = onFocused, onClick = onClick) { focused ->
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    device.name,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    deviceStateWord(state),
                    color = deviceStateLevel(state).color(),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    deviceSummaryLine(device),
                    color = if (focused) Color.White else TvColors.TextDim,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (device.device.firmwareUpdatable == true) {
                    Spacer(Modifier.width(12.dp))
                    Text("Update available", color = TvColors.Warning, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pieces shared with the Wall, the Clients list and the device detail screen
// ---------------------------------------------------------------------------------------------

/** The status sentence, plus "Updated 3 min ago" and the reason when the data is stale. */
@Composable
internal fun NetworkStatusBlock(network: NetworkState, sentenceSize: TextUnit) {
    val snapshot = network.snapshot ?: return
    val sentence = remember(snapshot, network.issues) { networkStatusSentence(snapshot, network.issues) }
    Text(
        sentence.text,
        color = sentence.level.color(),
        fontSize = sentenceSize,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    val status = network.status
    if (status is NetworkStatus.Stale) {
        Text(formatAge(status.ageSec), color = TvColors.Warning, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(status.reason, color = TvColors.TextDim, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Gateway download and upload right now, as large numbers with their units. */
@Composable
internal fun UplinkNumbers(snapshot: NetworkSnapshot, numberSize: TextUnit, modifier: Modifier = Modifier) {
    val stats = snapshot.gateway?.stats
    Row(modifier.fillMaxWidth()) {
        RateNumber("Download", stats?.uplinkRxBps, DownloadColor, dashed = false, numberSize = numberSize, modifier = Modifier.weight(1f))
        RateNumber("Upload", stats?.uplinkTxBps, UploadColor, dashed = true, numberSize = numberSize, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun RateNumber(label: String, bps: Long?, lineColor: Color, dashed: Boolean, numberSize: TextUnit, modifier: Modifier = Modifier) {
    val (number, unit) = rateParts(bps)
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A sample of the trend line this number belongs to: solid for download, dashed for upload.
            Canvas(Modifier.width(22.dp).height(4.dp)) {
                drawLine(
                    color = lineColor,
                    start = Offset(0f, size.height / 2),
                    end = Offset(size.width, size.height / 2),
                    strokeWidth = size.height,
                    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(size.width / 4, size.width / 8)) else null,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(label, color = TvColors.TextDim, fontSize = 16.sp)
        }
        Row {
            Text(number, color = Color.White, fontSize = numberSize, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.alignByBaseline())
            if (unit.isNotEmpty()) {
                Text(" $unit", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
        }
    }
}

/** Total clients as a large number, with the wireless / wired split below it. */
@Composable
internal fun ClientTotal(snapshot: NetworkSnapshot, numberSize: TextUnit) {
    if (snapshot.clientsFetchedAt == null) {
        // The client list hasn't been read yet (or every attempt so far failed): an empty list
        // here means "unknown", not "nobody connected".
        Row {
            Text("–", color = Color.White, fontSize = numberSize, fontWeight = FontWeight.Bold, modifier = Modifier.alignByBaseline())
            Text(" clients", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.alignByBaseline())
        }
        Text("Reading clients…", color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val count = snapshot.clients.size
    Row {
        Text("$count", color = Color.White, fontSize = numberSize, fontWeight = FontWeight.Bold, modifier = Modifier.alignByBaseline())
        Text(if (count == 1) " client" else " clients", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.alignByBaseline())
    }
    val split = remember(snapshot.clients) { clientSplitText(snapshot.clients) }
    if (split.isNotEmpty()) Text(split, color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Health issues, worst first: "Problem: Garage AP is offline". Shows [maxLines], then how many more. */
@Composable
internal fun IssueLines(
    issues: List<HealthIssue>,
    maxLines: Int,
    modifier: Modifier = Modifier,
    moreText: String = "more – open a device for details",
    /** Lines each issue may take before it is cut with an ellipsis. */
    linesPerIssue: Int = 2,
) {
    Column(modifier) {
        val hasMore = issues.size > maxLines
        val shown = if (hasMore) issues.take(maxLines - 1) else issues
        shown.forEach { issue ->
            Text(
                "${issue.severity.label}: ${issue.message}",
                color = if (issue.severity == IssueSeverity.INFO) Color.White else issue.severity.color(),
                fontSize = 16.sp,
                fontWeight = if (issue.severity == IssueSeverity.INFO) FontWeight.Normal else FontWeight.Medium,
                maxLines = linesPerIssue,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasMore) {
            val rest = issues.size - shown.size
            Text("and $rest $moreText", color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Download (solid) and upload (dashed) over the last 30 minutes. Samples are placed by time, so
 * a short history sits at the right-hand edge; with fewer than two samples it says so in words.
 */
@Composable
internal fun UplinkTrend(trend: List<RateSample>, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).background(TvColors.Panel),
        contentAlignment = Alignment.Center,
    ) {
        if (trend.size < 2) {
            Text("Trend appears after a minute", color = TvColors.TextDim, fontSize = 16.sp)
        } else Canvas(Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 6.dp)) {
            val peak = (trendPeakBps(trend) ?: 0L).coerceAtLeast(1L).toFloat()
            val end = trend.last().at
            val windowMs = (NetworkMonitor.TREND_SAMPLES * NetworkMonitor.DEVICES_INTERVAL_MS).toFloat()
            fun x(sample: RateSample): Float = size.width * (1f - ((end - sample.at) / windowMs).coerceIn(0f, 1f))
            fun y(bps: Long): Float = size.height * (1f - (bps / peak).coerceIn(0f, 1f))
            fun line(value: (RateSample) -> Long?): Path {
                val path = Path()
                var open = false
                for (sample in trend) {
                    val v = value(sample)
                    if (v == null) {
                        open = false // a missing reading leaves a gap rather than a made-up value
                        continue
                    }
                    if (open) path.lineTo(x(sample), y(v)) else path.moveTo(x(sample), y(v))
                    open = true
                }
                return path
            }
            // Baseline, so an idle link doesn't look like an empty chart.
            drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2.dp.toPx())
            drawPath(
                line { it.txBps },
                UploadColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Butt,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                ),
            )
            drawPath(line { it.rxBps }, DownloadColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A short description of why there is no network data, for places with no room for buttons. */
internal fun networkUnavailableText(network: NetworkState): Pair<String, String> = when (val status = network.status) {
    is NetworkStatus.NoAccess -> "Network status unavailable" to
        "The API key needs access to the UniFi Network application. Cameras still work."
    is NetworkStatus.CertificateChanged -> "Console identity changed" to
        "Network readings are paused until the new certificate is reviewed."
    is NetworkStatus.Error -> "Can't reach the console" to status.text
    is NetworkStatus.Stale -> "Can't reach the console" to status.reason
    else -> "Reading network status…" to "This can take a few seconds."
}

private enum class RetryFeedback { IDLE, CHECKING, NO_CHANGE }

/** Long enough for a connection attempt to an unreachable console to give up (8 s) and be reported. */
private const val RETRY_FEEDBACK_MS = 10_000L

/** Full-size loading / unreachable / no-access / certificate-changed state, with its buttons. */
@Composable
internal fun NetworkUnavailable(
    network: NetworkState,
    focus: ContentFocus,
    onRetry: () -> Unit,
    onReviewCertificate: (ConsoleCertificateChangedException) -> Unit,
) {
    val first = remember { FocusRequester() }
    // "Try again" / "Check again" must answer the press even when the result is the same as
    // before (the state then doesn't change at all): say "Checking…" until a new state arrives
    // or the check has had time to fail, then say that nothing changed.
    var checking by remember { mutableStateOf(RetryFeedback.IDLE) }
    var presses by remember { mutableStateOf(0) }
    LaunchedEffect(network) { if (checking == RetryFeedback.CHECKING) checking = RetryFeedback.IDLE }
    LaunchedEffect(presses) {
        if (presses > 0) {
            checking = RetryFeedback.CHECKING
            delay(RETRY_FEEDBACK_MS)
            if (checking == RetryFeedback.CHECKING) checking = RetryFeedback.NO_CHANGE
        }
    }
    val retry: () -> Unit = {
        presses++
        onRetry()
    }
    fun detail(normal: String): String = when (checking) {
        RetryFeedback.CHECKING -> "Checking…"
        RetryFeedback.NO_CHANGE -> "Checked just now: no change. $normal"
        RetryFeedback.IDLE -> normal
    }
    when (val status = network.status) {
        is NetworkStatus.NoAccess -> {
            ContentEntry(focus, "network-no-access") { first.requestFocus() }
            MessagePanel(
                title = "Network status needs UniFi Network access",
                body = "This API key can't read the UniFi Network application, or the console doesn't run it. " +
                    "Create a key with Network access in UniFi OS: Settings, Control Plane, Integrations.",
                detail = detail("Cameras still work. Network status can be switched off in Settings."),
            ) {
                TvButton("Check again", primary = true, onClick = retry, focusRequester = first)
            }
        }
        is NetworkStatus.CertificateChanged -> {
            ContentEntry(focus, "network-certificate") { first.requestFocus() }
            MessagePanel(
                title = "Console identity changed",
                body = SafeErrors.CERT_CHANGED.substringBefore(" Open Settings"),
                bodyColor = TvColors.Error,
                detail = detail("Network readings are paused until you review the new certificate."),
            ) {
                TvButton("Review certificate", primary = true, onClick = { onReviewCertificate(status.change) }, focusRequester = first)
                TvButton("Check again", onClick = retry)
            }
        }
        is NetworkStatus.Error -> {
            ContentEntry(focus, "network-error") { first.requestFocus() }
            MessagePanel(
                title = "Can't reach the console",
                body = status.text,
                bodyColor = TvColors.Error,
                detail = detail("Trying again automatically."),
            ) {
                TvButton("Try again now", primary = true, onClick = retry, focusRequester = first)
            }
        }
        else -> MessagePanel(title = "Reading network status…", body = "This can take a few seconds.")
    }
}
