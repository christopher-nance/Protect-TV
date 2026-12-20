package io.github.jezdd.protecttv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Stable
class ClientsUi : ListUi() {
    var sort by mutableStateOf(ClientSort.NAME)
    var filter by mutableStateOf(ClientFilter())
}

private val TypeColumn = 110.dp
private val IpColumn = 150.dp
private val DurationColumn = 96.dp

/**
 * The Clients section: every connected client, one row each, with "Sort" and "Show" controls
 * above the list. States: loading, list, no clients, nothing matches the filter, stale, and the
 * same unreachable / no-access / certificate states as the Network section.
 *
 * Built for a couple of hundred rows: all strings are prepared once per refresh, rows have
 * stable keys, and the remote's rewind / fast-forward keys move a page at a time.
 */
@Composable
fun ClientsScreen(
    network: NetworkState,
    ui: ClientsUi,
    focus: ContentFocus,
    onRetry: () -> Unit,
    onReviewCertificate: (ConsoleCertificateChangedException) -> Unit,
) {
    val snapshot = network.snapshot
    if (snapshot == null || network.status is NetworkStatus.CertificateChanged || network.status is NetworkStatus.NoAccess) {
        NetworkUnavailable(network, focus, onRetry, onReviewCertificate)
        return
    }
    val clientsReadAt = snapshot.clientsFetchedAt
    val options = remember(snapshot.clients, snapshot.devices) { clientFilterOptions(snapshot) }
    val deviceNames = remember(snapshot.devices) {
        snapshot.devices.mapNotNull { d -> d.id?.let { it to d.name } }.toMap()
    }
    // A filter on a device that has gone (or has no clients left) falls back to All.
    val filter = ui.filter.takeIf { f -> options.any { it.filter == f } } ?: ClientFilter()
    val rows = remember(snapshot.clients, deviceNames, ui.sort, filter, clientsReadAt) {
        buildClientRows(snapshot.clients, deviceNames, ui.sort, filter, clientsReadAt ?: snapshot.fetchedAt)
    }
    val sortButton = remember { FocusRequester() }
    val listShown = clientsReadAt != null && rows.isNotEmpty()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Sort and Show sit in their own group so the list knows when one of them has focus.
            Row(
                Modifier
                    .onFocusChanged { ui.controlsFocused = it.hasFocus }
                    .onPreviewKeyEvent { event ->
                        // Down from Sort / Show returns to the row that had focus last, not
                        // merely the nearest one. (If that row isn't on screen, the ordinary
                        // focus search takes the key.)
                        if (!listShown || event.key != Key.DirectionDown) return@onPreviewKeyEvent false
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        runCatching { ui.entry.requestFocus() }.isSuccess
                    },
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            TvButton(
                "Sort: ${ui.sort.label}",
                onClick = { ui.sort = ui.sort.next() },
                focusRequester = sortButton,
            )
            TvButton(
                "Show: ${clientFilterLabel(filter, options)}",
                onClick = { ui.filter = nextClientFilter(filter, options) },
            )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                val total = snapshot.clients.size
                val shown = when {
                    clientsReadAt == null -> "" // not read yet: "0 clients" would be wrong
                    rows.size == total -> "$total client${if (total == 1) "" else "s"}"
                    else -> "${rows.size} of $total clients"
                }
                val split = clientSplitText(snapshot.clients)
                Text(
                    listOf(shown, split).filter { it.isNotEmpty() }.joinToString("  ·  "),
                    color = Color.White,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val status = network.status
                Text(
                    if (status is NetworkStatus.Stale) formatAge(status.ageSec) else "Rewind / fast-forward: page  ·  Left: Sort and Show",
                    color = if (status is NetworkStatus.Stale) TvColors.Warning else TvColors.TextDim,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        when {
            clientsReadAt == null -> {
                ContentEntry(focus, "clients-loading", autoFocus = { false }) { sortButton.requestFocus() }
                MessagePanel(title = "Reading clients…", body = "This can take a few seconds.")
            }
            snapshot.clients.isEmpty() -> {
                ContentEntry(focus, "clients-none", autoFocus = { false }) { sortButton.requestFocus() }
                MessagePanel(title = "No clients connected", body = "Nothing is connected to this network right now.")
            }
            rows.isEmpty() -> {
                ContentEntry(focus, "clients-no-match", autoFocus = { !ui.controlsFocused }) { sortButton.requestFocus() }
                MessagePanel(
                    title = "No clients match",
                    body = "Nothing fits \"${clientFilterLabel(filter, options)}\". Press OK on Show to change it.",
                )
            }
            else -> {
                ClientHeader()
                Spacer(Modifier.height(4.dp))
                ClientList(rows, ui, focus, sortButton)
            }
        }
    }
}

@Composable
private fun ClientHeader() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ClientCells(
            name = "Name", type = "Connection", ip = "IP address", parent = "Connected to", duration = "For",
            nameColor = TvColors.TextDim, typeColor = TvColors.TextDim, otherColor = TvColors.TextDim, bold = false,
        )
    }
}

@Composable
private fun ClientList(rows: List<ClientRow>, ui: ClientsUi, focus: ContentFocus, sortButton: FocusRequester) {
    val scope = rememberCoroutineScope()
    val keySet = remember(rows) { rows.mapTo(HashSet(rows.size * 2)) { it.key } }
    val entryKey = remember(rows) {
        derivedStateOf { ui.lastKey?.takeIf { it in keySet } ?: rows.getOrNull(clampIndex(ui.lastIndex, rows.size))?.key }
    }
    // Down from the tab bar lands on Sort, which is directly below it, so Sort and Show are one
    // press away however far down the list the user was; Down again returns to their row.
    // Coming back to this screen without the tab bar (after a certificate review, say) goes
    // straight to the row.
    ContentEntry(focus, "clients-list", autoFocus = { !ui.controlsFocused }) {
        if (focus.tabsFocused) sortButton.requestFocus() else ui.entry.requestFocus()
    }
    // If the focused client left the network, move focus to the nearest row that still exists
    // (the one now at its position), scrolling it into view first: a row that isn't composed
    // can't take focus, and focus would silently vanish.
    LaunchedEffect(rows) {
        val last = ui.lastKey
        if (last != null && last !in keySet) {
            refocusNearestRow(ui, rows.map { it.key }, takeFocus = !focus.tabsFocused && !ui.controlsFocused)
        }
    }

    /** Moves focus [pages] screens up or down: jump the list first, then focus the row it landed on. */
    fun jump(pages: Int) {
        val current = rows.indexOfFirst { it.key == entryKey.value }.coerceAtLeast(0)
        val pageSize = (ui.listState.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
        val target = (current + pages * pageSize).coerceIn(0, rows.lastIndex)
        if (target == current) return
        ui.lastKey = rows[target].key
        ui.lastIndex = target
        scope.launch {
            ui.listState.scrollToItem(target)
            withFrameNanos { } // let the row be composed before asking it to take focus
            runCatching { ui.entry.requestFocus() }
        }
    }

    LazyColumn(
        state = ui.listState,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionLeft) {
                    // Rows have nothing to their left: Left is the quick way to Sort and Show.
                    if (event.type == KeyEventType.KeyDown) runCatching { sortButton.requestFocus() }
                    return@onPreviewKeyEvent true
                }
                val pages = when (event.key) {
                    Key.MediaFastForward, Key.PageDown, Key.ChannelDown -> 1
                    Key.MediaRewind, Key.PageUp, Key.ChannelUp -> -1
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) jump(pages)
                true
            },
    ) {
        items(rows.size, key = { rows[it].key }, contentType = { "client" }) { i ->
            val row = rows[i]
            val isEntry by remember(row.key, entryKey) { derivedStateOf { entryKey.value == row.key } }
            TvListRow(
                isEntry = isEntry,
                entry = ui.entry,
                onFocused = {
                    ui.lastKey = row.key
                    ui.lastIndex = i
                },
            ) { focused ->
                ClientCells(
                    name = row.name, type = row.typeWord, ip = row.ip, parent = row.parent, duration = row.duration,
                    nameColor = Color.White,
                    // The word says which it is; the colour only helps the eye down the column.
                    typeColor = if (row.type == ClientType.WIRELESS && !focused) TvColors.Accent else Color.White,
                    otherColor = if (focused) Color.White else TvColors.TextDim,
                    bold = true,
                )
            }
        }
    }
}

/** The five columns, shared by the header and every row so they always line up. */
@Composable
private fun RowScope.ClientCells(
    name: String,
    type: String,
    ip: String,
    parent: String,
    duration: String,
    nameColor: Color,
    typeColor: Color,
    otherColor: Color,
    bold: Boolean,
) {
    Text(
        name, color = nameColor, fontSize = 16.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1.3f),
    )
    Text(
        type, color = typeColor, fontSize = 16.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(TypeColumn),
    )
    Text(ip, color = otherColor, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(IpColumn))
    Text(parent, color = otherColor, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    Text(duration, color = otherColor, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(DurationColumn))
}
