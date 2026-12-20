package io.github.jezdd.protecttv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The Wall: cameras on two-thirds of the screen, a network rail on the rest. Meant to be read
 * from across the room with no interaction; the only focusable things are the camera tiles
 * (OK opens a camera full screen, exactly as in the Cameras section).
 */
@Composable
fun WallScreen(
    cameraState: CameraListState,
    settings: AppSettings,
    network: NetworkState,
    ui: CameraGridUi,
    focus: ContentFocus,
    onOpenCamera: (Int) -> Unit,
    onRetryCameras: () -> Unit,
    onOpenSettings: () -> Unit,
    onReviewCertificate: (ConsoleCertificateChangedException) -> Unit,
) {
    Row(Modifier.fillMaxSize()) {
        CameraArea(
            state = cameraState,
            settings = settings,
            ui = ui,
            focus = focus,
            onOpenCamera = onOpenCamera,
            onRetry = onRetryCameras,
            onOpenSettings = onOpenSettings,
            onReviewCertificate = onReviewCertificate,
            modifier = Modifier.weight(2f).fillMaxHeight(),
        )
        Spacer(Modifier.width(16.dp))
        NetworkRail(network, Modifier.weight(1f).fillMaxHeight())
    }
}

/**
 * Status sentence, uplink, client count and issues in one narrow column. States: loading, live,
 * stale (with the data's age), unreachable, no access and certificate changed, each in words.
 */
@Composable
private fun NetworkRail(network: NetworkState, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(TvColors.Panel)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text("Network", color = TvColors.TextDim, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        val snapshot = network.snapshot
        if (snapshot == null || network.status is NetworkStatus.CertificateChanged || network.status is NetworkStatus.NoAccess) {
            val (title, body) = networkUnavailableText(network)
            val problem = network.status !is NetworkStatus.Loading
            Text(title, color = if (problem) TvColors.Warning else Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(body, color = Color.White, fontSize = 16.sp)
            if (network.status is NetworkStatus.CertificateChanged) {
                Spacer(Modifier.height(6.dp))
                Text("Open the Network tab to review it.", color = TvColors.TextDim, fontSize = 16.sp)
            }
        } else {
            NetworkStatusBlock(network, sentenceSize = 20.sp)
            Spacer(Modifier.height(12.dp))
            UplinkNumbers(snapshot, numberSize = 28.sp)
            Spacer(Modifier.height(12.dp))
            ClientTotal(snapshot, numberSize = 28.sp)
            if (network.issues.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    if (network.issues.size == 1) "1 thing to know" else "${network.issues.size} things to know",
                    color = TvColors.TextDim,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // The rail doesn't scroll, so what it lists must fit: one line per issue, and
                // fewer of them when the "last updated" lines are taking up room. The last line
                // always says how many more there are.
                val stale = network.status is NetworkStatus.Stale
                IssueLines(network.issues, maxLines = if (stale) 2 else 4, moreText = "more on the Network tab", linesPerIssue = 1)
            }
        }
    }
}
