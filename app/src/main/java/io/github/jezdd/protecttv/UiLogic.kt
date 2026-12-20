package io.github.jezdd.protecttv

import java.util.Locale

// Pure helpers behind the TV screens: wording, sorting, filtering and layout arithmetic.
// Nothing here touches Android or Compose, so it is all unit-tested on the JVM.

// ---------------------------------------------------------------------------------------------
// Navigation
// ---------------------------------------------------------------------------------------------

/** The top-level sections, in tab order. */
enum class Section(val label: String) {
    WALL("Wall"), CAMERAS("Cameras"), NETWORK("Network"), CLIENTS("Clients"), SETTINGS("Settings")
}

/** With network monitoring switched off, only the camera grid and the settings remain. */
fun availableSections(showNetwork: Boolean): List<Section> =
    if (showNetwork) Section.entries.toList() else listOf(Section.CAMERAS, Section.SETTINGS)

/** The section shown at launch: the user's choice if it is available, else the cameras. */
fun startSection(start: StartScreen, showNetwork: Boolean): Section {
    val wanted = when (start) {
        StartScreen.WALL -> Section.WALL
        StartScreen.CAMERAS -> Section.CAMERAS
        StartScreen.NETWORK -> Section.NETWORK
    }
    return if (wanted in availableSections(showNetwork)) wanted else Section.CAMERAS
}

fun startScreenLabel(start: StartScreen): String = when (start) {
    StartScreen.WALL -> "Wall"
    StartScreen.CAMERAS -> "Cameras"
    StartScreen.NETWORK -> "Network"
}

fun nextStartScreen(start: StartScreen): StartScreen =
    StartScreen.entries[(start.ordinal + 1) % StartScreen.entries.size]

// ---------------------------------------------------------------------------------------------
// Network summary wording
// ---------------------------------------------------------------------------------------------

enum class StatusLevel { OK, WARNING, CRITICAL }

/** One sentence describing the whole network, readable without colour. */
data class StatusSentence(val text: String, val level: StatusLevel)

/** "All 6 devices online" / "1 device offline: Garage AP" / "2 issues need attention". */
fun networkStatusSentence(snapshot: NetworkSnapshot, issues: List<HealthIssue>): StatusSentence {
    val devices = snapshot.devices
    val notOnline = devices.filter { it.device.state != DeviceState.ONLINE }
    if (notOnline.isNotEmpty()) {
        val allBusy = notOnline.all { it.device.state.isTransitional }
        val level = if (allBusy) StatusLevel.WARNING else StatusLevel.CRITICAL
        if (notOnline.size == 1) {
            val d = notOnline[0]
            val what = if (d.device.state == DeviceState.OFFLINE) "offline" else d.device.state.label
            return StatusSentence("1 device $what: ${d.name}", level)
        }
        val word = if (notOnline.all { it.device.state == DeviceState.OFFLINE }) "offline" else "not online"
        val shown = notOnline.take(2).joinToString(", ") { it.name }
        val rest = notOnline.size - 2
        val more = if (rest > 0) " and $rest more" else ""
        return StatusSentence("${notOnline.size} devices $word: $shown$more", level)
    }
    val attention = issues.count { it.severity != IssueSeverity.INFO }
    if (attention > 0) {
        val worst = if (issues.any { it.severity == IssueSeverity.CRITICAL }) StatusLevel.CRITICAL else StatusLevel.WARNING
        return StatusSentence(if (attention == 1) "1 issue needs attention" else "$attention issues need attention", worst)
    }
    return when (devices.size) {
        0 -> StatusSentence("No devices found", StatusLevel.WARNING)
        1 -> StatusSentence("1 device online", StatusLevel.OK)
        else -> StatusSentence("All ${devices.size} devices online", StatusLevel.OK)
    }
}

/** "15 wireless · 8 wired" (plus "· 2 other" for VPN and similar). Empty when there are no clients. */
fun clientSplitText(clients: List<NetClient>): String {
    if (clients.isEmpty()) return ""
    val wireless = clients.count { it.type == ClientType.WIRELESS }
    val wired = clients.count { it.type == ClientType.WIRED }
    val other = clients.size - wireless - wired
    return listOfNotNull("$wireless wireless", "$wired wired", if (other > 0) "$other other" else null).joinToString("  ·  ")
}

private fun plural(count: Int, one: String, many: String) = if (count == 1) "1 $one" else "$count $many"

/** Compact count lines: Wi-Fi networks and networks on one line, pending devices on the next. */
fun networkCountLines(snapshot: NetworkSnapshot): List<String> {
    val first = listOfNotNull(
        snapshot.wifi?.let { plural(it.size, "Wi-Fi network", "Wi-Fi networks") },
        snapshot.networks?.let { plural(it.size, "network", "networks") },
    ).joinToString("  ·  ")
    val pending = snapshot.pendingCount?.let {
        if (it == 0) "No devices waiting for adoption" else plural(it, "device", "devices") + " waiting for adoption"
    }
    return listOfNotNull(first.takeIf { it.isNotEmpty() }, pending)
}

/** "Updated just now", "Updated 3 min ago", "Updated 2 h ago". */
fun formatAge(ageSec: Long): String = when {
    ageSec < 60 -> "Updated just now"
    ageSec < 3_600 -> "Updated ${ageSec / 60} min ago"
    else -> "Updated ${ageSec / 3_600} h ago"
}

/** "12%", or a dash when the console didn't report it. */
fun percentText(value: Double?): String = if (value == null) "–" else "${Math.round(value)}%"

/** A rate split into number and unit, for showing the number large: ("24.5", "Mbps"). */
fun rateParts(bps: Long?): Pair<String, String> {
    if (bps == null) return "–" to ""
    val text = formatRate(bps)
    return text.substringBefore(' ') to text.substringAfter(' ', "")
}

/** "ONLINE", "OFFLINE", "UPDATING", …: the word shown next to a device. */
fun deviceStateWord(state: DeviceState): String = when (state) {
    DeviceState.UNKNOWN -> "UNKNOWN"
    else -> state.label.uppercase(Locale.US)
}

fun deviceStateLevel(state: DeviceState): StatusLevel = when {
    state == DeviceState.ONLINE -> StatusLevel.OK
    state.isTransitional -> StatusLevel.WARNING
    else -> StatusLevel.CRITICAL
}

/** "UDM Pro  ·  CPU 12%  ·  Mem 45%  ·  Up 2d 13h": the second line of a device row. */
fun deviceSummaryLine(device: DeviceStatus): String {
    val s = device.stats
    return listOfNotNull(
        device.device.model,
        s?.cpuPct?.let { "CPU ${percentText(it)}" },
        s?.memPct?.let { "Mem ${percentText(it)}" },
        s?.uptimeSec?.let { "Up ${formatUptime(it)}" },
    ).joinToString("  ·  ")
}

// ---------------------------------------------------------------------------------------------
// Device detail
// ---------------------------------------------------------------------------------------------

/** A port's speed as printed on a switch: 10, 100, 1G, 2.5G, 10G. A dash when the link is down. */
fun portSpeedLabel(mbps: Int?): String = when {
    mbps == null || mbps <= 0 -> "–"
    mbps < 1000 -> "$mbps"
    mbps % 1000 == 0 -> "${mbps / 1000}G"
    else -> String.format(Locale.US, "%.1fG", mbps / 1000.0)
}

/**
 * Columns of the port map, chosen so every block stays wide enough for 16sp text on a 960dp
 * screen: up to 12 ports sit in one row, 16 in two rows of 8, anything larger in rows of 12.
 */
fun portColumns(portCount: Int): Int = when {
    portCount <= 1 -> 1
    portCount <= 12 -> portCount
    portCount <= 16 -> 8
    else -> 12
}

enum class RetryQuality(val word: String) { GOOD("Good"), FAIR("Fair"), POOR("Poor") }

/** Wi-Fi retries judged in a word; Poor starts where the health rules raise an issue. */
fun retryQuality(pct: Double): RetryQuality = when {
    pct >= HealthRules.RETRIES_HIGH_PCT -> RetryQuality.POOR
    pct >= 10.0 -> RetryQuality.FAIR
    else -> RetryQuality.GOOD
}

/** "Wi-Fi 6 (802.11ax)"; the raw value when it isn't one this app knows. */
fun wifiStandardLabel(standard: String?): String? {
    val raw = standard?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val lower = raw.lowercase(Locale.US)
    val generation = when (lower) {
        "802.11be" -> "Wi-Fi 7"
        "802.11ax" -> "Wi-Fi 6"
        "802.11ac" -> "Wi-Fi 5"
        "802.11n" -> "Wi-Fi 4"
        else -> return raw
    }
    return "$generation ($lower)"
}

/** Load averages to one decimal: "0.5 / 0.6 / 0.7". Null when none was reported. */
fun loadAverageText(stats: NetDeviceStats?): String? {
    val values = listOf(stats?.loadAverage1Min, stats?.loadAverage5Min, stats?.loadAverage15Min)
    if (values.all { it == null }) return null
    return values.joinToString(" / ") { if (it == null) "–" else String.format(Locale.US, "%.1f", it) }
}

// ---------------------------------------------------------------------------------------------
// Secrets and fingerprints
// ---------------------------------------------------------------------------------------------

/** A secret as dots except its last [visible] characters. Same length as the input. */
fun maskKey(text: String, visible: Int = 4): String {
    val hidden = (text.length - visible).coerceAtLeast(0)
    return "•".repeat(hidden) + text.substring(hidden)
}

/** A certificate fingerprint cut to its first and last 8 hex characters: "AB12CD34 … 89EF0123". */
fun shortFingerprint(fingerprint: String?): String {
    val hex = fingerprint.orEmpty().filter { it.isLetterOrDigit() }.uppercase(Locale.US)
    if (hex.isEmpty()) return "unknown"
    if (hex.length <= 16) return hex
    return hex.take(8) + " … " + hex.takeLast(8)
}

// ---------------------------------------------------------------------------------------------
// Clients list
// ---------------------------------------------------------------------------------------------

enum class ClientSort(val label: String) {
    NAME("Name"), NEWEST("Newest"), TYPE("Type");

    fun next(): ClientSort = entries[(ordinal + 1) % entries.size]
}

/** What the clients list shows: everything, one connection type, or one parent device. */
data class ClientFilter(val kind: Kind = Kind.ALL, val deviceId: String? = null) {
    enum class Kind { ALL, WIRELESS, WIRED, DEVICE }
}

/** A choice of the "Show" control with the words to display for it. */
data class ClientFilterOption(val filter: ClientFilter, val label: String)

/** All / Wireless / Wired, then each device that has at least one client, by name. */
fun clientFilterOptions(snapshot: NetworkSnapshot?): List<ClientFilterOption> {
    val fixed = listOf(
        ClientFilterOption(ClientFilter(ClientFilter.Kind.ALL), "All"),
        ClientFilterOption(ClientFilter(ClientFilter.Kind.WIRELESS), "Wireless"),
        ClientFilterOption(ClientFilter(ClientFilter.Kind.WIRED), "Wired"),
    )
    if (snapshot == null) return fixed
    val parents = snapshot.clients.mapNotNull { it.uplinkDeviceId }.toSet()
    val devices = snapshot.devices
        .filter { it.id != null && it.id in parents }
        .sortedBy { it.name.lowercase(Locale.US) }
        .map { ClientFilterOption(ClientFilter(ClientFilter.Kind.DEVICE, it.id), it.name) }
    return fixed + devices
}

/** The option after [current]; a filter that no longer exists (its device went away) restarts at All. */
fun nextClientFilter(current: ClientFilter, options: List<ClientFilterOption>): ClientFilter {
    if (options.isEmpty()) return ClientFilter()
    val index = options.indexOfFirst { it.filter == current }
    return options[(index + 1) % options.size].filter
}

fun clientFilterLabel(current: ClientFilter, options: List<ClientFilterOption>): String =
    options.firstOrNull { it.filter == current }?.label ?: "All"

fun clientTypeWord(type: ClientType): String = when (type) {
    ClientType.WIRED -> "WIRED"
    ClientType.WIRELESS -> "WIRELESS"
    ClientType.VPN -> "VPN"
    ClientType.TELEPORT -> "TELEPORT"
    ClientType.UNKNOWN -> "OTHER"
}

/** One row of the clients list, with every string already built so drawing a row is cheap. */
data class ClientRow(
    /** Unique and stable across refreshes. */
    val key: String,
    val name: String,
    val type: ClientType,
    val typeWord: String,
    val ip: String,
    val parent: String,
    val duration: String,
)

/**
 * Filters, sorts and formats the clients for display.
 *
 * @param deviceNames device id to display name, for the "connected to" column.
 * @param nowMs the moment the client list was read, so durations don't tick between refreshes.
 */
fun buildClientRows(
    clients: List<NetClient>,
    deviceNames: Map<String, String>,
    sort: ClientSort,
    filter: ClientFilter,
    nowMs: Long,
): List<ClientRow> {
    fun displayName(c: NetClient) = c.name ?: c.mac ?: "Unnamed client"
    val filtered = clients.filter { c ->
        when (filter.kind) {
            ClientFilter.Kind.ALL -> true
            ClientFilter.Kind.WIRELESS -> c.type == ClientType.WIRELESS
            ClientFilter.Kind.WIRED -> c.type == ClientType.WIRED
            ClientFilter.Kind.DEVICE -> filter.deviceId != null && c.uplinkDeviceId == filter.deviceId
        }
    }
    val byName = compareBy<NetClient> { displayName(it).lowercase(Locale.US) }.thenBy { it.mac.orEmpty() }
    val sorted = when (sort) {
        ClientSort.NAME -> filtered.sortedWith(byName)
        // Most recently connected first; clients with no connection time go last.
        ClientSort.NEWEST -> filtered.sortedWith(compareByDescending<NetClient> { it.connectedAt ?: Long.MIN_VALUE }.then(byName))
        ClientSort.TYPE -> filtered.sortedWith(compareBy<NetClient> { typeOrder(it.type) }.then(byName))
    }
    val used = HashSet<String>(sorted.size * 2)
    return sorted.map { c ->
        var key = c.id ?: c.mac ?: "${displayName(c)}|${c.ip.orEmpty()}"
        if (!used.add(key)) {
            var n = 2
            while (!used.add("$key#$n")) n++
            key = "$key#$n"
        }
        ClientRow(
            key = key,
            name = displayName(c),
            type = c.type,
            typeWord = clientTypeWord(c.type),
            ip = c.ip ?: "–",
            parent = c.uplinkDeviceId?.let { deviceNames[it] } ?: "–",
            duration = c.connectedAt?.let { formatDuration(it, nowMs) } ?: "–",
        )
    }
}

private fun typeOrder(type: ClientType): Int = when (type) {
    ClientType.WIRELESS -> 0
    ClientType.WIRED -> 1
    ClientType.VPN -> 2
    ClientType.TELEPORT -> 3
    ClientType.UNKNOWN -> 4
}

// ---------------------------------------------------------------------------------------------
// Uplink trend
// ---------------------------------------------------------------------------------------------

/** The highest rate in the trend, in bits per second, or null if no sample has a value. */
fun trendPeakBps(trend: List<RateSample>): Long? =
    trend.flatMap { listOfNotNull(it.rxBps, it.txBps) }.maxOrNull()

// ---------------------------------------------------------------------------------------------
// Review fixes: indices, the API key field, port text and the camera grid's shape
// ---------------------------------------------------------------------------------------------

/**
 * An index that is always valid for a list of [size] (0 for an empty list). Lists are reloaded
 * while a screen that remembers a position is open, and may come back shorter.
 */
fun clampIndex(index: Int, size: Int): Int = if (size <= 0) 0 else index.coerceIn(0, size - 1)

const val KEY_NEEDED_FOR_NEW_ADDRESS = "Enter the API key again to use it with a different console address."

/**
 * The API key to save. The stored key is never put into the text field, so an empty field means
 * "keep the saved key" - but only for the same console: after the address is edited the key must
 * be typed again, so the saved key can't be sent to another device by changing the address.
 */
fun chooseApiKey(typed: String, stored: String, hostChanged: Boolean): Validated = when {
    typed.isNotBlank() -> ConsoleInput.validateApiKey(typed)
    stored.isBlank() -> Validated(null, ConsoleInput.KEY_EMPTY)
    hostChanged -> Validated(null, KEY_NEEDED_FOR_NEW_ADDRESS)
    else -> ConsoleInput.validateApiKey(stored)
}

/** What the key box says about the stored key. Shows its last 4 characters only when it is long. */
fun savedKeyHint(stored: String): String? = when {
    stored.isBlank() -> null
    stored.length >= 16 -> "Key saved (ends …${stored.takeLast(4)}). Press OK to enter a new key; leave it empty to keep this one."
    else -> "Key saved. Press OK to enter a new key; leave it empty to keep this one."
}

/**
 * The speed line of a port block: "–" when down, else the speed, with "!" added when the link
 * runs far below what the port can do, so a slow port is marked by more than its colour.
 */
fun portSpeedText(port: NetPort): String = when {
    port.state != LinkState.UP -> "–"
    isSlowPort(port) -> portSpeedLabel(port.speedMbps) + "!"
    else -> portSpeedLabel(port.speedMbps)
}

/** Width of one 16:9 tile when [count] cameras are laid out in [columns] inside the given area. */
fun cameraTileWidthDp(count: Int, columns: Int, widthDp: Float, heightDp: Float, spacingDp: Float = 16f, padDp: Float = 8f): Float {
    val rows = ((count + columns - 1) / columns).coerceIn(1, CAMERA_GRID_MAX_ROWS)
    val byHeight = (heightDp - padDp * 2 - spacingDp * (rows - 1)) / rows * (16f / 9f)
    val byWidth = (widthDp - padDp * 2 - spacingDp * (columns - 1)) / columns
    return minOf(byHeight, byWidth).coerceAtLeast(0f)
}

/** Rows of camera tiles shown at once; more than this scrolls. */
const val CAMERA_GRID_MAX_ROWS = 3

/**
 * How many columns give the largest tiles for [count] cameras in an area of the given size,
 * among the layouts that show every camera without scrolling (1 to 3 columns, up to 3 rows).
 * One camera fills the area; more than nine use 3 columns and scroll.
 */
fun cameraGridColumns(count: Int, widthDp: Float, heightDp: Float, spacingDp: Float = 16f, padDp: Float = 8f): Int {
    if (count <= 1) return 1
    var best = 3
    var bestWidth = -1f
    for (columns in 1..3) {
        if ((count + columns - 1) / columns > CAMERA_GRID_MAX_ROWS) continue
        val width = cameraTileWidthDp(count, columns, widthDp, heightDp, spacingDp, padDp)
        // A clear gain is needed to prefer more columns, so ties keep the squarer layout.
        if (width > bestWidth + 1f) {
            best = columns
            bestWidth = width
        }
    }
    return best
}
