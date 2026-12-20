package io.github.jezdd.protecttv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Everything shown once the app is configured: a slim tab bar (Wall, Cameras, Network, Clients,
 * Settings) above the current section.
 *
 * The camera list and the one [NetworkMonitor] live here, above the sections, so switching tabs
 * never fetches anything again; so does each section's scroll position and last-focused item.
 * Nothing is drawn, played or polled while [inForeground] is false.
 *
 * Remote: Up from a section's top row reaches the tab bar (landing on the current tab), OK
 * switches section, Down returns to the item that had focus before; Menu jumps straight to the
 * tab bar. Back at a section's root is left to the system (exits), except in Settings, where it
 * returns to the previous section; Back in a device's details or full-screen video returns to
 * where it was opened.
 */
@Composable
fun AppRoot(settings: AppSettings, inForeground: Boolean, onSaveSettings: (AppSettings) -> Unit) {
    val sections = remember(settings.showNetwork) { availableSections(settings.showNetwork) }
    var chosen by remember { mutableStateOf(startSection(settings.startScreen, settings.showNetwork)) }
    var previous by remember { mutableStateOf(Section.CAMERAS) }
    // A section can disappear under the user (network status switched off in Settings).
    val section = if (chosen in sections) chosen else Section.CAMERAS

    // ---- shared data ----
    var reloadKey by remember { mutableIntStateOf(0) }
    val cameraState = rememberCameraListState(settings.host, settings.apiKey, reloadKey)
    // Read-only network monitoring; it only polls while its state is collected (below).
    val monitor = remember(settings.host, settings.apiKey) { NetworkMonitor(settings.host, settings.apiKey) }
    DisposableEffect(monitor) { onDispose { monitor.close() } }
    var network by remember(monitor) { mutableStateOf(NetworkState()) }
    val nvrMac = cameraState.consoleInfo?.mac
    LaunchedEffect(monitor, nvrMac) { monitor.protectNvrMac = nvrMac }

    // ---- per-section UI state that must survive tab switches ----
    val focus = remember { ContentFocus() }
    val camerasUi = remember(cameraState) { CameraGridUi() }
    val wallUi = remember(cameraState) { CameraGridUi() }
    val networkUi = remember(monitor) { NetworkUi() }
    val clientsUi = remember(monitor) { ClientsUi() }

    var fullScreenIndex by remember(cameraState) { mutableStateOf<Int?>(null) }
    var review by remember { mutableStateOf<ConsoleCertificateChangedException?>(null) }

    fun refreshAll() {
        reloadKey++
        monitor.refresh()
    }
    fun goTo(target: Section) {
        if (target != section) previous = section
        chosen = target
    }

    // A certificate alert belongs to the console it was raised for: drop it if the address changed.
    LaunchedEffect(settings.host) { ConsoleHttp.retainAlertFor(settings.host) }

    // Coming back to the app after a failed load: try again without being asked.
    LaunchedEffect(inForeground) { if (inForeground && cameraState.error != null) reloadKey++ }

    val fullScreen = fullScreenIndex?.takeIf { cameraState.cameras.isNotEmpty() }
    val reviewing = review

    // Polling follows the screen: it runs while the tabs are visible and stops in the
    // background, in full-screen video (where every bit of console and decoder capacity goes to
    // the stream) and when network status is switched off.
    if (inForeground && settings.showNetwork && fullScreen == null) {
        LaunchedEffect(monitor) { monitor.state.collect { network = it } }
    }

    when {
        // Leaving the app stops all video and polling; the loaded data is kept for the return.
        !inForeground -> Box(Modifier.fillMaxSize().background(TvColors.Background))

        reviewing != null -> ConsoleIdentityScreen(
            change = reviewing,
            onCancel = { review = null },
            onTrust = { change ->
                // Replaces the pin, then retries everything that was failing.
                ConsoleHttp.trustNewCertificate(change)
                review = null
                refreshAll()
            },
        )

        fullScreen != null -> FullScreenViewer(
            api = cameraState.api,
            cameras = cameraState.cameras,
            startIndex = fullScreen,
            useRtsps = settings.useRtsps,
            audioEnabled = settings.audio,
            snapshotSeconds = settings.snapshotSeconds,
            onExit = { last ->
                (if (section == Section.WALL) wallUi else camerasUi).lastFocused = last
                fullScreenIndex = null
            },
            onReviewCertificate = { review = it },
            // After a review (and the reload that follows trusting) reopen on the camera being watched.
            onIndexChange = { fullScreenIndex = it },
        )

        else -> {
            val selectedTab = remember { FocusRequester() }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(TvColors.Background)
                    // Overscan-safe margins: 5% of a 960x540dp screen.
                    .padding(horizontal = 48.dp, vertical = 27.dp)
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Menu && !focus.tabsFocused) {
                            if (event.type == KeyEventType.KeyDown) runCatching { selectedTab.requestFocus() }
                            true
                        } else {
                            false
                        }
                    },
            ) {
                TabBar(sections, section, focus, selectedTab, onSelect = { goTo(it) })
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (section) {
                        Section.WALL -> WallScreen(
                            cameraState = cameraState,
                            settings = settings,
                            network = network,
                            ui = wallUi,
                            focus = focus,
                            onOpenCamera = { fullScreenIndex = it },
                            onRetryCameras = { refreshAll() },
                            onOpenSettings = { goTo(Section.SETTINGS) },
                            onReviewCertificate = { review = it },
                        )
                        Section.CAMERAS -> CamerasScreen(
                            state = cameraState,
                            settings = settings,
                            network = network,
                            ui = camerasUi,
                            focus = focus,
                            onOpenCamera = { fullScreenIndex = it },
                            onRefresh = { refreshAll() },
                            onOpenSettings = { goTo(Section.SETTINGS) },
                            onReviewCertificate = { review = it },
                        )
                        Section.NETWORK -> NetworkScreen(
                            network = network,
                            ui = networkUi,
                            focus = focus,
                            onRetry = { monitor.refresh() },
                            onReviewCertificate = { review = it },
                        )
                        Section.CLIENTS -> ClientsScreen(
                            network = network,
                            ui = clientsUi,
                            focus = focus,
                            onRetry = { monitor.refresh() },
                            onReviewCertificate = { review = it },
                        )
                        Section.SETTINGS -> SettingsScreen(
                            initial = settings,
                            canCancel = true,
                            onSave = { saved ->
                                onSaveSettings(saved)
                                chosen = if (previous == Section.SETTINGS) Section.CAMERAS else previous
                            },
                            onCancel = { chosen = if (previous == Section.SETTINGS) Section.CAMERAS else previous },
                            focus = focus,
                            onReviewCertificate = { review = it },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The tab bar. It never takes focus by itself. When focus arrives from the content it is passed
 * to the current section's tab, so Up followed by Down always returns to the same place.
 */
@Composable
private fun TabBar(
    sections: List<Section>,
    current: Section,
    focus: ContentFocus,
    selectedTab: FocusRequester,
    onSelect: (Section) -> Unit,
) {
    val scope = rememberCoroutineScope()
    DisposableEffect(focus) { onDispose { focus.tabsFocused = false } }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                val has = state.hasFocus
                if (has && !focus.tabsFocused) {
                    // Arrived from outside the bar: hand focus to the current section's tab.
                    scope.launch { runCatching { selectedTab.requestFocus() } }
                }
                focus.tabsFocused = has
            }
            .onKeyEvent { event ->
                // Down goes to the item the section had focused last, not merely the nearest one.
                event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && focus.enterContent()
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        sections.forEach { s ->
            TabItem(
                label = s.label,
                selected = s == current,
                onClick = { onSelect(s) },
                modifier = if (s == current) Modifier.focusRequester(selectedTab) else Modifier,
            )
        }
        Spacer(Modifier.weight(1f))
        Clock()
    }
}

/**
 * One tab. The current section is marked three ways (bold label, underline, accent colour);
 * focus is marked separately with a filled background and a white outline, like [TvButton].
 */
@Composable
private fun TabItem(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (focused) TvColors.Accent else Color.Transparent)
            .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .width(IntrinsicSize.Max),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            color = when {
                focused -> Color.White
                selected -> TvColors.Accent
                else -> Color.White.copy(alpha = 0.85f)
            },
            fontSize = 18.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(
                    when {
                        !selected -> Color.Transparent
                        focused -> Color.White
                        else -> TvColors.Accent
                    }
                )
        )
    }
}
