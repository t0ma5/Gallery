// Small parts that several screens use, the same as in NoteSync
package gallery.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import gallery.app.R
import gallery.app.data.FileJob
import kotlinx.coroutines.delay

val SidePadding = 20.dp

// Lines get too long to read on a tablet
fun Modifier.page() = this.widthIn(max = 720.dp).fillMaxWidth()

// Not under the camera when the phone is held sideways
@Composable
fun Modifier.besideCutout() = this.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

@Composable
fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = 22.dp) {
    IconButton(onClick, modifier, enabled) {
        Icon(painterResource(icon), label, Modifier.size(size))
    }
}

@Composable
fun Caps(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelMedium, color: Color = Color.Unspecified) =
    // A screen reader gets the text as it was written: it may spell out capitals
    Text(text.uppercase(), modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }, color, style = style)

// A square button with a thin border; strong = the one that is meant to be pressed
@Composable
fun LineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, strong: Boolean = false, danger: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier
            .heightIn(min = 48.dp)
            .border(BorderStroke(1.dp, if (strong) colors.onSurface else colors.outlineVariant))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        Alignment.Center,
    ) {
        Caps(text, color = if (danger) colors.error else colors.onSurface)
    }
}

@Composable
fun PlainField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
) {
    val style = MaterialTheme.typography.bodyLarge
    BasicTextField(
        value,
        onChange,
        // Once there is text, a screen reader should read that
        if (value.isEmpty()) modifier.semantics { contentDescription = label } else modifier,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        keyboardOptions = keyboard,
        keyboardActions = actions,
        singleLine = true,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) {
                    Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant, style = style)
                }
                field()
            }
        },
    )
}

// An entry of a menu; checked: null = it can't be on or off
class Choice(@param:StringRes val text: Int, val checked: Boolean? = null, val divider: Boolean = false, val action: () -> Unit)

@Composable
fun MenuAction(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, choices: () -> List<Choice>) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconAction(icon, label, { open = true })
        ChoiceMenu(open, { open = false }, choices)
    }
}

@Composable
fun ChoiceMenu(open: Boolean, onClose: () -> Unit, choices: () -> List<Choice>) {
    DropdownMenu(
        open,
        onClose,
        containerColor = MaterialTheme.colorScheme.background,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        for (choice in if (open) choices() else emptyList()) {
            if (choice.divider) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            // Not a DropdownMenuItem: that one has a least width, which leaves short menus empty on one side
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        onClose()
                        choice.action()
                    }
                    .semantics { if (choice.checked != null) toggleableState = ToggleableState(choice.checked) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 20.dp),
                Alignment.CenterStart,
            ) {
                Text(
                    stringResource(choice.text) + if (choice.checked == true) "  •" else "",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// A short message at the bottom. The one of Material has more space on the right than on the left.
@Composable
fun Banner(data: SnackbarData) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.padding(12.dp).widthIn(max = 600.dp).fillMaxWidth(), color = colors.inverseSurface, contentColor = colors.inverseOnSurface) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.bodyMedium)
            data.visuals.actionLabel?.let { label ->
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { data.performAction() }.padding(horizontal = 16.dp), Alignment.Center) {
                    // The space between letters is for capitals
                    Text(label, style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.sp))
                }
            }
        }
    }
}

// Below the top row while many files are changed. Not a message: those go away and replace each other.
@Composable
fun JobRows(jobs: List<FileJob>) {
    for (job in jobs) key(job) { JobRow(job) }
}

@Composable
private fun JobRow(job: FileJob) {
    // Most are done at once, and it would only flash
    var isLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(500)
        isLong = true
    }
    if (!isLong) return
    val colors = MaterialTheme.colorScheme
    val part = if (job.total > 0) job.done.toFloat() / job.total else 0f
    // With a single file nobody knows how far it is
    val progress = if (job.total > 1) ProgressBarRangeInfo(part, 0f..1f) else ProgressBarRangeInfo.Indeterminate
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = SidePadding, end = SidePadding - 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (job.isStopping) stringResource(R.string.stopping) else pluralStringResource(job.text, job.total, (job.done + 1).coerceAtMost(job.total), job.total),
                Modifier.weight(1f).semantics {
                    progressBarRangeInfo = progress
                    // Said once, as the button that was tapped is gone. Not with each file.
                    if (job.isStopping) liveRegion = LiveRegionMode.Polite
                },
                colors.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (job.canStop && job.total > 1 && !job.isStopping) {
                Box(Modifier.clickable(role = Role.Button, onClick = job::stop).heightIn(min = 48.dp).padding(horizontal = 12.dp), Alignment.Center) {
                    Caps(stringResource(R.string.cancel))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(colors.outlineVariant)) {
            Box(Modifier.fillMaxWidth(part).height(2.dp).background(colors.onSurface))
        }
    }
}

// danger: something is lost for good
class Action(val text: String, val strong: Boolean = false, val danger: Boolean = false, val onClick: () -> Unit)

@Composable
fun ActionBox(title: String, text: String?, onClose: () -> Unit, actions: List<Action>, scroll: Boolean = true, content: @Composable () -> Unit = {}) {
    // scroll = false: the content scrolls by itself
    val scrolling = if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Dialog(onClose) {
        Column(
            Modifier
                // Android measures a dialog at 320 dp first and then wider. If the box followed that,
                // a text field in it would ask for a new layout without end.
                .widthIn(max = 320.dp)
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                .then(scrolling)
                .padding(24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            if (text != null) {
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            content()
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp, Alignment.End), Arrangement.spacedBy(8.dp)) {
                actions.forEach { LineButton(it.text, it.onClick, strong = it.strong, danger = it.danger) }
            }
        }
    }
}

@Composable
fun Question(title: String, text: String?, action: String, onCancel: () -> Unit, onConfirm: () -> Unit, danger: Boolean = false, content: @Composable () -> Unit = {}) =
    ActionBox(title, text, onCancel, listOf(Action(stringResource(R.string.cancel), onClick = onCancel), Action(action, strong = true, danger = danger, onClick = onConfirm)), content = content)

@Composable
fun TopRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

// A row of words in capitals, one of them chosen
@Composable
fun <T> Tabs(tabs: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = SidePadding - 8.dp)) {
        for ((tab, name) in tabs) {
            Box(
                Modifier.selectable(tab == chosen, role = Role.Tab) { onChoose(tab) }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                Alignment.Center,
            ) {
                // A line too: the two grays alone are hard to tell apart for some
                val line = Modifier.drawBehind {
                    if (tab == chosen) drawRect(colors.onSurface, Offset(0f, size.height + 4.dp.toPx()), Size(size.width, 2.dp.toPx()))
                }
                Caps(name, line, color = if (tab == chosen) colors.onSurface else colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(SidePadding).padding(top = 140.dp), Alignment.TopCenter) {
        Caps(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
