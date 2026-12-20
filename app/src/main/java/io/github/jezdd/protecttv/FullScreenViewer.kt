package io.github.jezdd.protecttv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import java.time.LocalTime
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** "Console identity changed", why, and what OK does. Words first; the colour only supports them. */
@Composable
private fun CertificatePrompt(reason: String) {
    Text("Console identity changed", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(6.dp))
    Text(reason, color = TvColors.Warning, fontSize = 16.sp)
    Text("Press OK to review it.", color = Color.White, fontSize = 16.sp)
}

/** Full-screen high-quality playback with audio. Left/Right switches camera, Back returns to the grid. */
@Composable
fun FullScreenViewer(
    api: ProtectApiClient,
    cameras: List<ProtectCamera>,
    startIndex: Int,
    useRtsps: Boolean,
    audioEnabled: Boolean,
    snapshotSeconds: Int,
    onExit: (lastIndex: Int) -> Unit,
    /** Called when the user presses OK on a "certificate changed" playback failure. */
    onReviewCertificate: ((ConsoleCertificateChangedException) -> Unit)? = null,
    /** Told which camera is showing, so the viewer can be reopened on it (e.g. after a review). */
    onIndexChange: (Int) -> Unit = {},
) {
    if (cameras.isEmpty()) {
        // The list was reloaded and came back empty: there is nothing to show here any more.
        LaunchedEffect(Unit) { onExit(0) }
        return
    }
    var storedIndex by remember { mutableIntStateOf(clampIndex(startIndex, cameras.size)) }
    // The camera list can be reloaded (and come back shorter) while this screen is open, so the
    // remembered position is clamped every time it is read.
    val index = clampIndex(storedIndex, cameras.size)
    LaunchedEffect(index) { onIndexChange(index) }
    var overlayVisible by remember { mutableStateOf(true) }
    var overlayPing by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val camera = cameras[index]
    var status by remember(camera.id) { mutableStateOf(PlayerStatus.CONNECTING) }
    // Null if RTSP is off, or the console's stream address failed validation: snapshots instead.
    val stream = camera.liveStream?.let { api.playableUrl(it, useRtsps) }
    var snapshotTime by remember(camera.id) { mutableStateOf<LocalTime?>(null) }
    // A certificate mismatch on the encrypted stream port only reaches the player as a generic
    // failure; ConsoleHttp records it so the user can be asked what to do.
    // Only an alert for this console and this stream's own port counts: a plain RTSP stream, or an
    // alert left by some other connection, must never lead to a "trust new certificate" prompt.
    val certificateAlert by ConsoleHttp.certificateAlert.collectAsState()
    val certificateChange = when {
        onReviewCertificate == null -> null
        stream != null -> streamCertificateChange(certificateAlert, api.host, stream).takeIf { status == PlayerStatus.ERROR }
        // Snapshot mode reads from the console's web port.
        else -> consoleCertificateChange(certificateAlert, api.host, includeStream = false)
    }
    // Play without audio when the mic is off, or when the stream hasn't started after a few
    // seconds (an advertised-but-silent audio track stalls the player). Changing this recreates
    // the player rather than switching tracks mid-session, which Media3's RTSP client can't handle.
    var audioOff by remember(camera.id) { mutableStateOf(!audioEnabled || !camera.hasAudio) }
    var everPlayed by remember(camera.id) { mutableStateOf(false) }
    if (status == PlayerStatus.PLAYING) everPlayed = true
    // Restarts whenever status changes, so it only fires if we stay not-playing for the whole delay.
    LaunchedEffect(camera.id, audioOff, status) {
        if (!audioOff && status != PlayerStatus.PLAYING) {
            delay(if (everPlayed) 8_000 else 6_000)
            audioOff = true
        }
    }

    BackHandler { onExit(index) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(overlayPing) {
        overlayVisible = true
        delay(4_000)
        overlayVisible = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionRight, Key.MediaNext, Key.ChannelUp -> {
                        storedIndex = (index + 1) % cameras.size
                        overlayPing++
                        true
                    }
                    Key.DirectionLeft, Key.MediaPrevious, Key.ChannelDown -> {
                        storedIndex = (index - 1 + cameras.size) % cameras.size
                        overlayPing++
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        val change = certificateChange
                        if (change != null && onReviewCertificate != null) onReviewCertificate(change) else overlayPing++
                        true
                    }
                    Key.DirectionUp, Key.DirectionDown, Key.Menu -> {
                        overlayPing++
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        if (stream != null) {
            key(camera.id) {
                RtspVideoPlayer(
                    url = stream,
                    muted = audioOff,
                    fill = false,
                    textureView = false,
                    modifier = Modifier.fillMaxSize(),
                    onStatus = { s, _ -> status = s },
                )
            }
            when (status) {
                PlayerStatus.CONNECTING -> CircularProgressIndicator(
                    color = TvColors.Accent,
                    modifier = Modifier.align(Alignment.Center),
                )
                PlayerStatus.ERROR -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (certificateChange != null) {
                        CertificatePrompt("The console's video stream is presenting a different security certificate.")
                    } else {
                        Text("Can't play this stream. Retrying…", color = Color.White, fontSize = 20.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (useRtsps) "Try turning off \"Encrypted stream (RTSPS)\" in Settings."
                            else "Check the console allows RTSP on port 7447, or try \"Encrypted stream (RTSPS)\" in Settings.",
                            color = TvColors.TextDim, fontSize = 16.sp,
                        )
                    }
                }
                PlayerStatus.PLAYING -> Unit
            }
        } else {
            // No live stream: show the camera's snapshot, with what the user can do about it.
            // No live stream: show the camera's snapshot, refreshed at the snapshot setting, with a
            // small always-visible badge so it's clear this isn't live. (RTSP advice is on the grid.)
            SnapshotImage(
                api = api,
                cameraId = camera.id,
                refreshSeconds = snapshotSeconds,
                onUpdated = { snapshotTime = LocalTime.now() },
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (certificateChange != null) {
                // The picture (if any) is the last one read before the certificate changed.
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.85f))
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CertificatePrompt("The console is presenting a different security certificate. Pictures are paused.")
                }
            }
        }

        AnimatedVisibility(
            visible = overlayVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                    .padding(horizontal = 48.dp, vertical = 27.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(camera.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${index + 1} of ${cameras.size}   ·   ◀ ▶ switch camera   ·   Back for grid",
                        color = Color.White.copy(alpha = 0.75f), fontSize = 16.sp,
                    )
                }
                // Snapshot-only cameras show the snapshot badge here instead (below), so there's
                // never a "now" time and a "picture taken" time on screen together.
                if (stream != null) Clock()
            }
        }

        // Drawn last so the top bar's shading never dims it. Top right, in the clock's place,
        // and always visible (the top bar fades, this doesn't).
        if (stream == null) {
            val time = snapshotTime?.format(timeFormatter())
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 30.dp, end = 48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(TvColors.Warning)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    if (time != null) "SNAPSHOT MODE · $time" else "SNAPSHOT MODE",
                    color = Color.Black,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                )
            }
        }
    }
}
