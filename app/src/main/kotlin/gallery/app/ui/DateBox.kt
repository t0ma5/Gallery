// Gives photos another date: the one in their names, or one that is typed
package gallery.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import gallery.app.R
import gallery.app.data.OldDates
import gallery.app.data.Photo
import gallery.app.data.canSetDate
import gallery.app.data.datesInNames
import gallery.app.data.movedDates
import gallery.app.data.sameDate
import gallery.app.data.typedDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class DateStep { WHAT, SAME, MOVE }

private val DayAndTime = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ENGLISH)
private val TypedDay = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH)
private val TypedTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

private fun Long.inWords(format: DateTimeFormatter) = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(format)

// onDates: the new ones, by the number of the photo. onUndo: photos that get the date back that they had before this app changed it.
@Composable
fun DateBox(photos: List<Photo>, oldDates: OldDates, onClose: () -> Unit, onUndo: (List<Photo>) -> Unit, onDates: (Map<Long, Long>) -> Unit) {
    val can = remember(photos) { photos.filter { it.canSetDate() } }
    val named = remember(can) { datesInNames(can) }
    val isOne = can.size == 1
    // By the number of the photo. null: still being read
    val before by produceState(remember { if (oldDates.isEmpty) emptyMap<Long, Long>() else null }, can) {
        if (value == null) value = withContext(Dispatchers.IO) { datesBefore(can, oldDates) }
    }
    val known = before ?: return
    val oldest = remember(can) { can.minOf { it.taken } }
    var step by rememberSaveable { mutableStateOf(if (isOne && named.isEmpty() && known.isEmpty()) DateStep.SAME else DateStep.WHAT) }
    var day by rememberSaveable { mutableStateOf(oldest.inWords(TypedDay)) }
    var time by rememberSaveable { mutableStateOf(oldest.inWords(TypedTime)) }
    val dates = remember(step, day, time, can) {
        typedDate(day, time)?.let {
            when (step) {
                DateStep.WHAT -> null
                DateStep.SAME -> sameDate(can, it)
                DateStep.MOVE -> movedDates(can, it)
            }
        }
    }
    val change = { if (dates != null) onDates(dates) }
    ActionBox(
        stringResource(R.string.change_date),
        when (step) {
            DateStep.WHAT -> null
            DateStep.SAME -> stringResource(R.string.date_text)
            DateStep.MOVE -> stringResource(R.string.date_text) + " " + stringResource(R.string.move_dates_text)
        },
        onClose,
        listOfNotNull(
            Action(stringResource(R.string.cancel), onClick = onClose),
            Action(stringResource(R.string.change), strong = true, onClick = change).takeIf { dates != null },
        ),
    ) {
        if (step == DateStep.WHAT) {
            Column {
                if (named.isNotEmpty()) {
                    val note = if (isOne) named.values.first().inWords(DayAndTime) else stringResource(R.string.from_name_note, named.size, photos.size)
                    BoxRow(stringResource(R.string.from_name), note, isSentence = true) { onDates(named) }
                }
                if (known.isNotEmpty()) {
                    val note = if (isOne) known.values.first().inWords(DayAndTime) else stringResource(R.string.from_name_note, known.size, photos.size)
                    BoxRow(stringResource(R.string.date_before), note, isSentence = true) { onUndo(can.filter { it.id in known }) }
                }
                if (isOne) {
                    BoxRow(stringResource(R.string.choose_date), null) { step = DateStep.SAME }
                } else {
                    BoxRow(stringResource(R.string.same_date), stringResource(R.string.same_date_note), isSentence = true) { step = DateStep.SAME }
                    BoxRow(stringResource(R.string.move_dates), stringResource(R.string.move_dates_note), isSentence = true) { step = DateStep.MOVE }
                }
            }
        } else {
            NumberField(stringResource(R.string.date), day, { day = it }, "2024-06-15", ImeAction.Next) { }
            NumberField(stringResource(R.string.time), time, { time = it }, "14:30", ImeAction.Done, change)
        }
    }
}

// Only of those that still have the date this app gave them
private fun datesBefore(photos: List<Photo>, oldDates: OldDates): Map<Long, Long> {
    val old = oldDates.find(photos.mapTo(HashSet()) { it.id })
    return photos.mapNotNull { photo -> old[photo.id]?.find { it.at / 1000 == photo.taken / 1000 }?.let { photo.id to it.before } }.toMap()
}

// Some keyboards for numbers have no line or colon, so 20240615 and 1430 are understood too
@Composable
private fun NumberField(name: String, value: String, onChange: (String) -> Unit, example: String, next: ImeAction, onDone: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Caps(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PlainField(
            value, { onChange(it.take(16)) }, name, Modifier.fillMaxWidth().padding(vertical = 8.dp), example,
            KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = next), KeyboardActions(onDone = { onDone() }),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
