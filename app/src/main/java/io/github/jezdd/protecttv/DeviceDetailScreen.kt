package io.github.jezdd.protecttv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Everything known about one device: header numbers, a port map for devices with ports and a
 * card per radio for access points. The page is one focusable panel; Up and Down scroll it when
 * it is taller than the screen, Back returns to the device list.
 */
@Composable
fun DeviceDetailScreen(
    device: DeviceStatus,
    snapshot: NetworkSnapshot,
    issues: List<HealthIssue>,
    focus: ContentFocus,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val panel = remember { FocusRequester() }
    ContentEntry(focus, "device-detail") { panel.requestFocus() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val stepPx = with(LocalDensity.current) { 120.dp.toPx() }
    val shape = RoundedCornerShape(10.dp)

    val d = device.device
    val stats = device.stats
    val parentName = device.uplinkDeviceId?.let { id -> snapshot.devices.firstOrNull { it.id == id }?.name }
    val clientCount = snapshot.clientCount(device.id)
    val ownIssues = remember(issues, device.id) { issues.filter { device.id != null && it.deviceId == device.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(panel)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionDown -> {
                        // At the bottom there is nowhere further to go: swallow the key so focus stays put.
                        if (scroll.canScrollForward) scope.launch { scroll.scrollBy(stepPx) }
                        true
                    }
                    Key.DirectionUp -> if (scroll.canScrollBackward) {
                        scope.launch { scroll.scrollBy(-stepPx) }
                        true
                    } else {
                        false // at the top, Up moves on to the tab bar
                    }
                    else -> false
                }
            }
            .border(2.dp, if (focused) TvColors.Accent else Color.Transparent, shape)
            .focusable(interactionSource = interaction)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .verticalScroll(scroll),
    ) {
        // ---- header ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                device.name,
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                deviceStateWord(d.state),
                color = deviceStateLevel(d.state).color(),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text("Back returns to the list", color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1)
        }
        Row {
            val about = listOfNotNull(d.model, d.firmwareVersion?.let { "Firmware $it" }).joinToString("  ·  ")
            Text(about.ifEmpty { "Model unknown" }, color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (d.firmwareUpdatable == true) {
                Text("  ·  Update available", color = TvColors.Warning, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            if (d.supported == false) {
                Text("  ·  No longer supported", color = TvColors.Warning, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        val connection = listOfNotNull(
            parentName?.let { "Connected to $it" },
            when (clientCount) {
                0 -> "No clients connected through this device"
                1 -> "1 client connected through this device"
                else -> "$clientCount clients connected through this device"
            },
        ).joinToString("  ·  ")
        Text(connection, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Uptime", stats?.uptimeSec?.let { formatUptime(it) } ?: "–", Modifier.weight(1.2f))
            StatTile("CPU", percentText(stats?.cpuPct), Modifier.weight(0.8f))
            StatTile("Memory", percentText(stats?.memPct), Modifier.weight(0.8f))
            StatTile("Load 1 / 5 / 15 min", loadAverageText(stats) ?: "–", Modifier.weight(2f))
            val (down, downUnit) = rateParts(stats?.uplinkRxBps)
            val (up, upUnit) = rateParts(stats?.uplinkTxBps)
            StatTile("Uplink down", down, Modifier.weight(1.2f), unit = downUnit)
            StatTile("Uplink up", up, Modifier.weight(1.2f), unit = upUnit)
        }

        if (ownIssues.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            IssueLines(ownIssues, maxLines = 6)
        }

        // ---- ports ----
        val ports = device.ports
        if (ports.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            val up = ports.count { it.state == LinkState.UP }
            Text(
                if (ports.size == 1) "1 port  ·  ${if (up == 1) "up" else "down"}" else "${ports.size} ports  ·  $up up",
                color = TvColors.TextDim,
                fontSize = 16.sp,
            )
            Spacer(Modifier.height(4.dp))
            PortMap(ports)
            if (ports.any { isSlowPort(it) || it.poe?.state == PoeState.LIMITED }) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "\"!\" after a speed: linked far below the port's capability.  \"PoE!\": power limited.",
                    color = TvColors.TextDim,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // ---- radios ----
        val radios = device.radios
        if (radios.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(if (radios.size == 1) "1 radio" else "${radios.size} radios", color = TvColors.TextDim, fontSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            // Up to four cards per line; a device with more radios gets another line.
            radios.chunked(4).forEach { line ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.forEach { radio ->
                        val retries = stats?.radios?.firstOrNull { it.frequencyGHz != null && it.frequencyGHz == radio.frequencyGHz }?.txRetriesPct
                        RadioCard(radio, retries, Modifier.weight(1f))
                    }
                    repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        if (ports.isEmpty() && radios.isEmpty() && device.detail == null) {
            Spacer(Modifier.height(10.dp))
            Text("Ports and radios haven't been read yet.", color = TvColors.TextDim, fontSize = 16.sp)
        }
    }
}

/** A labelled key number (28sp), optionally with a smaller unit after it. */
@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier, unit: String = "") {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(TvColors.Panel)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label, color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            Text(
                value,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline().weight(1f, fill = false),
            )
            if (unit.isNotEmpty()) {
                Text(" $unit", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
            }
        }
    }
}

/**
 * One block per port, in rows of [portColumns]. Blocks share the row's width (up to 100dp each),
 * which keeps 16sp text legible from a single port up to a 48-port switch (4 rows of 12).
 */
@Composable
private fun PortMap(ports: List<NetPort>) {
    val columns = portColumns(ports.size)
    val gap = 4.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val blockWidth: Dp = minOf(100.dp, (maxWidth - gap * (columns - 1)) / columns)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            ports.chunked(columns).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    line.forEach { port -> PortBlock(port, Modifier.width(blockWidth)) }
                }
            }
        }
    }
}

@Composable
private fun PortBlock(port: NetPort, modifier: Modifier = Modifier) {
    val up = port.state == LinkState.UP
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier
            .clip(shape)
            .background(TvColors.Panel)
            .border(2.dp, if (up) TvColors.Online else Color.White.copy(alpha = 0.18f), shape)
            .padding(horizontal = 5.dp, vertical = 3.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(port.idx?.toString() ?: "?", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            // PoE marker: "PoE" while power is delivered, "PoE!" when the port is power-limited.
            when (port.poe?.state) {
                PoeState.UP -> Text("PoE", color = Color.White, fontSize = 16.sp, maxLines = 1, softWrap = false)
                PoeState.LIMITED -> Text("PoE!", color = TvColors.Warning, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                else -> Unit
            }
        }
        Text(
            when (port.state) {
                LinkState.UP -> "UP"
                LinkState.DOWN -> "DOWN"
                LinkState.UNKNOWN -> "?"
            },
            color = if (up) TvColors.Online else TvColors.TextDim,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            // A link running far below what the port can do is worth a second look: it gets a
            // "!" after the speed as well as the colour ("100!").
            portSpeedText(port),
            color = if (isSlowPort(port)) TvColors.Warning else Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun RadioCard(radio: NetRadio, retriesPct: Double?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(TvColors.Panel)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            radio.frequencyGHz?.let { formatBand(it) } ?: "Radio",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        val channel = listOfNotNull(
            radio.channel?.let { "Channel $it" } ?: "Channel auto",
            radio.channelWidthMHz?.let { "$it MHz" },
        ).joinToString("  ·  ")
        Text(channel, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        wifiStandardLabel(radio.wlanStandard)?.let {
            Text(it, color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (retriesPct == null) {
            Text("Retries not reported", color = TvColors.TextDim, fontSize = 16.sp, maxLines = 1)
        } else {
            val quality = retryQuality(retriesPct)
            val color = when (quality) {
                RetryQuality.GOOD -> TvColors.Online
                RetryQuality.FAIR -> TvColors.Warning
                RetryQuality.POOR -> TvColors.Error
            }
            Text(
                "Retries ${percentText(retriesPct)}  ·  ${quality.word}",
                color = color,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
