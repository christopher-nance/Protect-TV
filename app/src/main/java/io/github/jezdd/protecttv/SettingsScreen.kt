package io.github.jezdd.protecttv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Console address, API key and options. Shown full screen for first-time setup, and as the
 * Settings section under the tab bar afterwards (pass [focus]); this is the only screen with
 * text entry.
 *
 * The two text boxes never take focus while moving around with the D-pad (that would pop up
 * Fire TV's full-screen keyboard on the way past): each sits in a focusable row, and OK on the
 * row starts editing. The saved API key is never loaded into its box, so it can't be revealed
 * from this screen; leaving the box empty keeps it.
 *
 * @param focus non-null when shown as a section: the screen then takes no focus by itself while
 *   a tab has it, Down from the tab bar lands on the first option, and Back returns to the
 *   section the user came from (discarding unsaved changes, like "Discard changes").
 * @param onReviewCertificate opens the "Console identity changed" screen for a pending mismatch.
 */
@Composable
fun SettingsScreen(
    initial: AppSettings,
    canCancel: Boolean,
    onSave: (AppSettings) -> Unit,
    onCancel: () -> Unit,
    focus: ContentFocus? = null,
    onReviewCertificate: ((ConsoleCertificateChangedException) -> Unit)? = null,
) {
    val embedded = focus != null
    var host by remember { mutableStateOf(initial.host) }
    // Only what is typed now. The saved key stays in storage and is never put on screen.
    var key by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    // First-time setup starts typing in the address box; otherwise a box is edited only after OK.
    var editingHost by remember { mutableStateOf(!embedded && !canCancel) }
    var editingKey by remember { mutableStateOf(false) }
    val hostRow = remember { FocusRequester() }
    val keyRow = remember { FocusRequester() }
    val keyField = remember { FocusRequester() }
    var liveGrid by remember { mutableStateOf(initial.liveGrid) }
    var snapshotSeconds by remember { mutableStateOf(initial.snapshotSeconds) }
    var useRtsps by remember { mutableStateOf(initial.useRtsps) }
    var audio by remember { mutableStateOf(initial.audio) }
    var showNetwork by remember { mutableStateOf(initial.showNetwork) }
    var startScreen by remember { mutableStateOf(initial.startScreen) }
    var hostError by remember { mutableStateOf<String?>(null) }
    var keyError by remember { mutableStateOf<String?>(null) }
    val firstField = remember { FocusRequester() }
    val firstSetting = remember { FocusRequester() }
    val certificateAlert by ConsoleHttp.certificateAlert.collectAsState()
    val pinned = remember(initial.host) { ConsoleHttp.pinnedFingerprint(initial.host) }
    val streamPinned = remember(initial.host) { ConsoleHttp.pinnedFingerprint(initial.host, Pins.RTSPS_PORT) }

    if (focus != null) {
        // Under the tab bar: enter on the first option.
        ContentEntry(focus, "settings") { firstSetting.requestFocus() }
        // As before the tabs existed: Back leaves Settings for the screen the user came from,
        // rather than closing the app with half-made changes.
        BackHandler { onCancel() }
    } else {
        // First-time setup starts in the IP box (its row asks for focus itself); otherwise on the first option.
        LaunchedEffect(Unit) { if (canCancel) runCatching { firstSetting.requestFocus() } }
        if (canCancel) BackHandler { onCancel() }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = TvColors.Accent,
        focusedLabelColor = TvColors.Accent,
        cursorColor = TvColors.Accent,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
    )

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .then(if (embedded) Modifier else Modifier.padding(horizontal = 48.dp, vertical = 27.dp)),
    ) {
        // Left: what this is and how to get a key.
        Column(
            modifier = Modifier.weight(0.8f).fillMaxHeight().padding(end = 32.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            if (!embedded) {
                Text("Protect TV", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text("Live view for your UniFi Protect cameras", color = TvColors.TextDim, fontSize = 18.sp)
                Spacer(Modifier.height(28.dp))
            }
            Text("How to get an API key", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            SetupStep(1, "Open your UniFi console in a web browser")
            SetupStep(2, "Go to Settings → Control Plane → Integrations")
            SetupStep(3, "Create an API key and enter it here")
            Spacer(Modifier.height(16.dp))
            Text(
                "This TV must be on the same network as the console. Requires UniFi Protect 5.3 or later. " +
                    "This app only reads from the console; it never changes it.",
                color = TvColors.TextDim, fontSize = 16.sp,
            )
            if (pinned != null) {
                Spacer(Modifier.height(16.dp))
                Text("Console certificate, first seen", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(shortFingerprint(pinned), color = TvColors.TextDim, fontSize = 16.sp)
            }
            if (streamPinned != null) {
                Spacer(Modifier.height(8.dp))
                Text("Video stream certificate, first seen", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(shortFingerprint(streamPinned), color = TvColors.TextDim, fontSize = 16.sp)
            }
        }

        // Right: the form.
        Column(
            modifier = Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            // Only a mismatch on this console, still current (it is dropped once the pinned
            // certificate is presented again).
            val alert = consoleCertificateChange(certificateAlert, initial.host, includeStream = true)
            if (alert != null && onReviewCertificate != null) {
                TvChoiceRow(
                    title = "Console identity changed",
                    subtitle = "The console is presenting a different security certificate. Review it before reconnecting.",
                    value = "Review",
                    onNext = { onReviewCertificate(alert) },
                )
            }
            TextEntryRow(
                hint = if (editingHost) "Press Up or Down when done." else "Press OK to change the address.",
                editing = editingHost,
                onEditingChange = { editingHost = it },
                rowRequester = hostRow,
                fieldRequester = firstField,
            ) { fieldModifier ->
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; hostError = null },
                    label = { Text("Console IP address") },
                    placeholder = { Text("192.168.1.1") },
                    singleLine = true,
                    isError = hostError != null,
                    colors = fieldColors,
                    textStyle = TextStyle(fontSize = 18.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    // Closing the keyboard hands focus back to the row, so the D-pad moves on from there.
                    keyboardActions = KeyboardActions(onDone = { runCatching { hostRow.requestFocus() } }),
                    modifier = fieldModifier,
                )
            }
            // Fixed sentences from the validator: they never repeat what was typed.
            hostError?.let { Text(it, color = TvColors.Error, fontSize = 16.sp) }
            TextEntryRow(
                hint = when {
                    editingKey -> "Press Up or Down when done."
                    key.isNotBlank() -> "New key typed. It replaces the saved key when you choose Save & connect."
                    else -> savedKeyHint(initial.apiKey) ?: "Press OK to enter the API key."
                },
                editing = editingKey,
                onEditingChange = { editingKey = it },
                rowRequester = keyRow,
                fieldRequester = keyField,
            ) { fieldModifier ->
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it; keyError = null },
                    label = { Text(if (initial.apiKey.isBlank()) "API key" else "New API key") },
                    singleLine = true,
                    isError = keyError != null,
                    colors = fieldColors,
                    textStyle = TextStyle(fontSize = 18.sp),
                    // Only ever holds what is being typed now. Hidden except for the last 4
                    // characters unless "Show key while typing" is on; the password keyboard type
                    // makes Fire TV's full-screen keyboard hide it as well.
                    visualTransformation = if (showKey) VisualTransformation.None else MaskAllButLast(4),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (showKey) KeyboardType.Ascii else KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { runCatching { keyRow.requestFocus() } }),
                    modifier = fieldModifier,
                )
            }
            keyError?.let { Text(it, color = TvColors.Error, fontSize = 16.sp) }
            TvToggleRow(
                title = "Show key while typing",
                subtitle = "Shows the key you are typing in full. A key that is already saved is never shown.",
                checked = showKey,
                onChange = { showKey = it },
            )
            TvToggleRow(
                title = "Live video in grid",
                subtitle = "Plays every tile live. Available with ${AppSettings.MAX_LIVE_GRID_CAMERAS} cameras or fewer; larger setups always show snapshots in the grid.",
                checked = liveGrid,
                onChange = { liveGrid = it },
                modifier = Modifier.focusRequester(firstSetting),
            )
            TvChoiceRow(
                title = "Snapshot refresh",
                subtitle = if (snapshotSeconds < 5) {
                    "How often snapshot tiles update. Faster refresh uses more network and console resources."
                } else {
                    "How often snapshot tiles update. Press OK to change."
                },
                value = if (snapshotSeconds == 1) "1 second" else "$snapshotSeconds seconds",
                onNext = {
                    val options = AppSettings.SNAPSHOT_INTERVALS
                    snapshotSeconds = options[(options.indexOf(snapshotSeconds) + 1) % options.size]
                },
            )
            TvToggleRow(
                title = "Show network status",
                subtitle = "Adds the Wall, Network and Clients screens and the console's load. Needs an API key with access to the UniFi Network app; read-only.",
                checked = showNetwork,
                onChange = { showNetwork = it },
            )
            TvChoiceRow(
                title = "Start screen",
                subtitle = if (!showNetwork && startScreen != StartScreen.CAMERAS) {
                    "Opens on Cameras while network status is off."
                } else {
                    "The screen shown when the app opens. Press OK to change."
                },
                value = startScreenLabel(startScreen),
                onNext = { startScreen = nextStartScreen(startScreen) },
            )
            TvToggleRow(
                title = "Camera audio in full screen",
                subtitle = "Plays sound from cameras with their microphone on. Can make full screen slower to start.",
                checked = audio,
                onChange = { audio = it },
            )
            TvToggleRow(
                title = "Encrypted stream (RTSPS)",
                subtitle = "Off uses the console's standard RTSP port 7447, which works on most devices. " +
                    "On uses port 7441; its certificate is remembered the first time a camera plays.",
                checked = useRtsps,
                onChange = { useRtsps = it },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) {
                TvButton(
                    text = "Save & connect",
                    primary = true,
                    onClick = {
                        val checkedHost = ConsoleInput.validateHost(host)
                        // An empty key box keeps the saved key, but only for the same console.
                        val hostChanged = checkedHost.value != null &&
                            checkedHost.value != ConsoleInput.validateHost(initial.host).value
                        val checkedKey = chooseApiKey(key, initial.apiKey, hostChanged)
                        hostError = checkedHost.error
                        keyError = checkedKey.error
                        val cleanHost = checkedHost.value
                        val cleanKey = checkedKey.value
                        if (cleanHost != null && cleanKey != null) {
                            onSave(
                                AppSettings(
                                    host = cleanHost,
                                    apiKey = cleanKey,
                                    liveGrid = liveGrid,
                                    snapshotSeconds = snapshotSeconds,
                                    useRtsps = useRtsps,
                                    audio = audio,
                                    showNetwork = showNetwork,
                                    startScreen = startScreen,
                                )
                            )
                        }
                    },
                )
                if (canCancel) TvButton(text = if (embedded) "Discard changes" else "Cancel", onClick = onCancel)
            }
            if (hostError != null || keyError != null) {
                Text("Check the fields marked above.", color = TvColors.Error, fontSize = 16.sp)
            }
        }
    }
}

/**
 * "Console identity changed": the console presented a different certificate from the one this
 * TV pinned on first use. Cancel has focus by default and Back does the same; only
 * "Trust new certificate" replaces the pin (the caller then retries).
 */
@Composable
fun ConsoleIdentityScreen(
    change: ConsoleCertificateChangedException,
    onCancel: () -> Unit,
    onTrust: (ConsoleCertificateChangedException) -> Unit,
) {
    val cancel = remember { FocusRequester() }
    BackHandler(onBack = onCancel)
    LaunchedEffect(change) { runCatching { cancel.requestFocus() } }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.Background)
            .padding(horizontal = 96.dp, vertical = 27.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Console identity changed", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        val where = if (change.port == Pins.HTTPS_PORT) "The console at ${change.host}" else "The video stream of the console at ${change.host} (port ${change.port})"
        Text(
            "$where is presenting a different security certificate from the one this TV saw the first time it connected.",
            color = Color.White, fontSize = 18.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "This is expected after a console update, a factory reset or a certificate renewal. " +
                "If none of those happened, another device may be answering at this address: choose Cancel and check your network.",
            color = TvColors.TextDim, fontSize = 16.sp,
        )
        Spacer(Modifier.height(20.dp))
        FingerprintLine("First seen", shortFingerprint(change.expected))
        Spacer(Modifier.height(6.dp))
        FingerprintLine("Presented now", shortFingerprint(change.presented))
        Spacer(Modifier.height(8.dp))
        Text(
            "Each is the start and end of the certificate's SHA-256 fingerprint. " +
                "You can compare \"Presented now\" with the certificate your browser shows for the console.",
            color = TvColors.TextDim, fontSize = 16.sp,
        )
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(start = 4.dp)) {
            TvButton("Cancel", primary = true, onClick = onCancel, focusRequester = cancel)
            TvButton("Trust new certificate", onClick = { onTrust(change) })
        }
    }
}

@Composable
private fun FingerprintLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TvColors.TextDim, fontSize = 18.sp, modifier = Modifier.width(170.dp))
        Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
    }
}

/**
 * A text box inside a focusable row. The D-pad stops on the row, never on the box: the box can
 * only take focus after OK on the row ([editing]), which is when the keyboard may appear. When
 * the box loses focus again, editing ends.
 */
@Composable
private fun TextEntryRow(
    hint: String,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    rowRequester: FocusRequester,
    fieldRequester: FocusRequester,
    field: @Composable (Modifier) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    var fieldHadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (editing) {
            withFrameNanos { } // let the box become focusable first
            runCatching { fieldRequester.requestFocus() }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(rowRequester)
            .clip(shape)
            .background(Color.White.copy(alpha = if (focused) 0.12f else 0.05f))
            .border(2.dp, if (focused) TvColors.Accent else Color.Transparent, shape)
            .clickable(interactionSource = interaction, indication = null) { onEditingChange(true) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        field(
            Modifier
                .fillMaxWidth()
                .focusProperties { canFocus = editing }
                .focusRequester(fieldRequester)
                .onFocusChanged {
                    if (it.isFocused) {
                        fieldHadFocus = true
                    } else if (fieldHadFocus) {
                        fieldHadFocus = false
                        onEditingChange(false)
                    }
                }
        )
        Spacer(Modifier.height(4.dp))
        Text(hint, color = if (focused) Color.White else TvColors.TextDim, fontSize = 16.sp)
    }
}

/** Shows a secret as dots except its last [visible] characters, e.g. "••••••••••CL_8". */
private class MaskAllButLast(private val visible: Int) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        // One masked character per original character, so cursor offsets map 1:1.
        return TransformedText(AnnotatedString(maskKey(text.text, visible)), OffsetMapping.Identity)
    }

    override fun equals(other: Any?): Boolean = other is MaskAllButLast && other.visible == visible
    override fun hashCode(): Int = visible
}

@Composable
private fun SetupStep(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).background(TvColors.Accent),
            contentAlignment = Alignment.Center,
        ) {
            Text("$number", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(start = 12.dp))
    }
}
