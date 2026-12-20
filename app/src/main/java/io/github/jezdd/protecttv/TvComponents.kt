package io.github.jezdd.protecttv

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object TvColors {
    val Background = Color(0xFF0B0E14)
    val Panel = Color(0xFF151A23)
    val Accent = Color(0xFF1F8FFF)
    val TextDim = Color(0xFF8A94A6)
    val Error = Color(0xFFFF6B6B)
    val Live = Color(0xFFFF4D4F)
    val Online = Color(0xFF3DDC84)
    val Warning = Color(0xFFFFB020)
}

/** The colour that goes with a status word. Never used without the word itself. */
fun StatusLevel.color(): Color = when (this) {
    StatusLevel.OK -> TvColors.Online
    StatusLevel.WARNING -> TvColors.Warning
    StatusLevel.CRITICAL -> TvColors.Error
}

fun IssueSeverity.color(): Color = when (this) {
    IssueSeverity.CRITICAL -> TvColors.Error
    IssueSeverity.WARNING -> TvColors.Warning
    IssueSeverity.INFO -> TvColors.TextDim
}

/**
 * Links the tab bar and the section below it. The tab bar never moves focus by itself: Down on
 * a tab calls [enterContent], which focuses whatever the section registered (normally the item
 * that had focus last), and sections only take focus on their own while no tab has it.
 */
@Stable
class ContentFocus {
    /** True while a tab has focus. Plain field: read in event handlers, never drawn. */
    @Volatile
    var tabsFocused: Boolean = false

    internal var enter: (() -> Unit)? = null

    /** Focuses the section's entry item. False if there is none on screen (nothing was consumed). */
    fun enterContent(): Boolean {
        val action = enter ?: return false
        return try {
            action()
            true
        } catch (e: IllegalStateException) {
            // The entry item isn't on screen (its FocusRequester is unattached): let the
            // ordinary focus search handle the key press.
            false
        }
    }
}

/**
 * Registers [enter] as the way into the current section, and runs it once whenever [key] changes
 * (first appearance, list replaced by a detail screen, …) unless a tab has focus or [autoFocus]
 * says focus is already somewhere it should stay.
 */
@Composable
fun ContentEntry(focus: ContentFocus, key: Any?, autoFocus: () -> Boolean = { true }, enter: () -> Unit) {
    val current by rememberUpdatedState(enter)
    DisposableEffect(focus) {
        val action: () -> Unit = { current() }
        focus.enter = action
        onDispose { if (focus.enter === action) focus.enter = null }
    }
    LaunchedEffect(focus, key) {
        // Give lazy lists a moment to compose the item that will take focus.
        delay(100)
        if (!focus.tabsFocused && autoFocus()) runCatching { current() }
    }
}

/** A remote-friendly button with an obvious focus state. */
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    val background = when {
        focused -> TvColors.Accent
        primary -> TvColors.Accent.copy(alpha = 0.30f)
        else -> Color.White.copy(alpha = 0.08f)
    }
    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .scale(if (focused) 1.06f else 1f)
            .clip(shape)
            .background(background)
            .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** A full-width settings row that toggles with the remote's centre button. */
@Composable
fun TvToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = if (focused) 0.12f else 0.05f))
            .border(2.dp, if (focused) TvColors.Accent else Color.Transparent, shape)
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                onValueChange = onChange,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TvColors.TextDim, fontSize = 16.sp)
        }
        // The word carries the state; the switch only repeats it.
        Text(
            if (checked) "On" else "Off",
            color = if (checked) Color.White else TvColors.TextDim,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = TvColors.Accent),
        )
    }
}

/**
 * A full-width settings row showing a value; OK on the remote steps to the next option.
 * Cycling with OK is far easier on a TV remote than a dropdown or typed number.
 */
@Composable
fun TvChoiceRow(
    title: String,
    subtitle: String,
    value: String,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = if (focused) 0.12f else 0.05f))
            .border(2.dp, if (focused) TvColors.Accent else Color.Transparent, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onNext)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TvColors.TextDim, fontSize = 16.sp)
        }
        Text(
            "$value  ›",
            color = if (focused) Color.White else TvColors.Accent,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * One row of a D-pad list. Focusable so the list scrolls with the remote; clickable when
 * [onClick] is given. Focused rows get a filled background and a white 2dp outline.
 *
 * @param entry attached to this row when [isEntry] is true, so focus can be sent back to it.
 */
@Composable
fun TvListRow(
    isEntry: Boolean,
    entry: FocusRequester,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isEntry) Modifier.focusRequester(entry) else Modifier)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clip(shape)
            .background(if (focused) TvColors.Accent.copy(alpha = 0.40f) else Color.White.copy(alpha = 0.05f))
            .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                else Modifier.focusable(interactionSource = interaction)
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content(focused)
    }
}

/** A centred title, explanation and optional buttons: loading, empty and error states. */
@Composable
fun MessagePanel(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    detail: String? = null,
    bodyColor: Color = TvColors.TextDim,
    buttons: @Composable RowScope.() -> Unit = {},
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 640.dp)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            if (body != null) {
                Spacer(Modifier.height(8.dp))
                Text(body, color = bodyColor, fontSize = 16.sp, textAlign = TextAlign.Center)
            }
            if (detail != null) {
                Spacer(Modifier.height(8.dp))
                Text(detail, color = TvColors.TextDim, fontSize = 16.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), content = buttons)
        }
    }
}

@Composable
fun Clock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val formatter = remember {
        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a")
    }
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(1_000)
        }
    }
    Text(now.format(formatter), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Normal, modifier = modifier)
}
