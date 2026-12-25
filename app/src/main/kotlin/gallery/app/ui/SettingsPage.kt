// What is set once and then left alone
package gallery.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings as SystemSettings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import gallery.app.GalleryApp
import gallery.app.R
import gallery.app.askForUnlock

@Composable
fun SettingsPage(app: GalleryApp, actions: PhotoActions, onClose: () -> Unit) {
    val settings = app.settings
    val library = app.library
    val lock = app.lock
    val activity = LocalActivity.current
    val lockOn = stringResource(R.string.lock_on)
    val lockOff = stringResource(R.string.lock_off)
    val lockImpossible = stringResource(R.string.lock_impossible)
    // Android has pages of its own for the last two, so look again after coming back
    var changesFreely by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        changesFreely = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MediaStore.canManageMedia(app)
        onPauseOrDispose { }
    }
    ToolScreen(stringResource(R.string.settings), onClose) {
        Column(Modifier.page().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp)) {
            Group(R.string.look)
            Setting(R.string.light_theme, null, settings.light) { settings.light = it }

            Group(R.string.folders)
            Setting(R.string.folder_tiles, R.string.folder_tiles_note, !settings.folderList) { settings.folderList = !it }
            Setting(R.string.no_media_folders, R.string.no_media_note, settings.noMedia && library.seesAll) {
                settings.noMedia = it
                // Taken back by the library when it is still not allowed then
                if (library.seesAll) library.refresh() else actions.askAllFiles()
            }

            Group(R.string.folder_info)
            Setting(R.string.name, null, settings.folderNames) { settings.folderNames = it }
            Setting(R.string.file_count, null, settings.folderCounts) { settings.folderCounts = it }
            Setting(R.string.folder_size, null, settings.folderSizes) { settings.folderSizes = it }

            Group(R.string.privacy)
            Setting(R.string.app_lock, R.string.app_lock_note, lock.isOn) {
                val turn = {
                    lock.turn(it)
                    actions.messages.show(if (it) lockOn else lockOff)
                }
                when {
                    // Without a screen lock on the phone there is nothing to ask for
                    !it && !lock.isPossible -> turn()
                    !lock.isPossible -> actions.messages.show(lockImpossible)
                    // Not everyone who holds the phone may turn it off
                    !it && activity != null -> askForUnlock(activity, turn)
                    else -> turn()
                }
            }

            Group(R.string.access)
            Setting(R.string.all_files, R.string.all_files_note, library.seesAll) { actions.askAllFiles() }
            // Access to all files includes it
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !library.seesAll) {
                Setting(R.string.without_asking, R.string.without_asking_note, changesFreely) {
                    actions.start(Intent(SystemSettings.ACTION_REQUEST_MANAGE_MEDIA, Uri.fromParts("package", app.packageName, null)))
                }
            }

            HorizontalDivider(Modifier.padding(top = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
            // The browser opens it: this app can't go online
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { actions.start(Intent(Intent.ACTION_VIEW, Uri.parse(REPOSITORY))) }
                    .heightIn(min = 56.dp).padding(horizontal = SidePadding, vertical = 10.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_github), null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurface)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.github), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                    Text(REPOSITORY.removePrefix("https://"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private const val REPOSITORY = "https://github.com/t0ma5/Gallery"

@Composable
private fun Group(name: Int) = Caps(
    stringResource(name),
    Modifier.padding(horizontal = SidePadding).padding(top = 24.dp, bottom = 4.dp).semantics { heading() },
    MaterialTheme.typography.labelSmall,
    MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun Setting(name: Int, note: Int?, isOn: Boolean, onChange: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().toggleable(isOn, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = SidePadding, vertical = 10.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(stringResource(name), color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
            if (note != null) {
                Text(stringResource(note), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        // Flat and square like the rest
        Box(
            Modifier.size(44.dp, 24.dp).background(if (isOn) colors.onSurface else colors.background).border(1.dp, if (isOn) colors.onSurface else colors.onSurfaceVariant).padding(5.dp),
            if (isOn) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(14.dp).background(if (isOn) colors.background else colors.onSurfaceVariant))
        }
    }
}
