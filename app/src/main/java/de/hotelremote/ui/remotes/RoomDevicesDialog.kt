package de.hotelremote.ui.remotes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hotelremote.R
import de.hotelremote.data.SavedRemote
import de.hotelremote.ui.DeviceKind
import de.hotelremote.ui.wizard.nameRes

/** Rückfrage vor dem Ersetzen bzw. Entfernen eines Geräts. */
private enum class DeviceAction { REPLACE, REMOVE }

/**
 * Geräte eines Raums verwalten (aus ⋮ und der Raumliste): fehlende hinzufügen, vorhandene ersetzen (Rückfrage; ersetzt
 * wird erst beim Speichern des neuen) oder entfernen (Rückfrage; beim letzten Gerät wird der Raum gelöscht).
 * Nach jeder Aktion schließt der Dialog ([onDismiss]).
 */
@Composable
fun RoomDevicesDialog(
    room: SavedRemote,
    onAdd: (DeviceKind) -> Unit,
    onRemove: (DeviceKind) -> Unit,
    onDismiss: () -> Unit,
) {
    var confirm by rememberSaveable(room.id) { mutableStateOf<Pair<DeviceAction, DeviceKind>?>(null) }
    val present = room.devices.toSet()
    val pending = confirm
    if (pending == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.devices_title, room.title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    DeviceKind.entries.forEach { kind ->
                        DeviceRow(
                            kind,
                            title = room.titleOf(kind.page),
                            onAdd = {
                                onDismiss()
                                onAdd(kind)
                            },
                            onReplace = { confirm = DeviceAction.REPLACE to kind },
                            onRemove = { confirm = DeviceAction.REMOVE to kind },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        )
        return
    }
    val (action, kind) = pending
    val last = action == DeviceAction.REMOVE && present.all { it == kind.page }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Text(
                stringResource(
                    when {
                        action == DeviceAction.REPLACE -> kind.replaceConfirm
                        last -> R.string.list_remove_last_confirm
                        else -> kind.removeConfirm
                    },
                    room.title,
                ),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    if (action == DeviceAction.REPLACE) onAdd(kind) else onRemove(kind)
                },
                modifier = Modifier.testTag(if (action == DeviceAction.REPLACE) "replace_confirm" else "remove_confirm"),
            ) {
                Text(
                    stringResource(
                        when {
                            action == DeviceAction.REPLACE -> R.string.device_replace
                            last -> R.string.list_delete
                            else -> R.string.list_remove
                        },
                    ),
                )
            }
        },
        dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.list_cancel)) } },
    )
}

/** Name des Geräts mit Marke und Bezeichnung ([title], null = fehlt), rechts „Hinzufügen“ bzw. „Ersetzen“ und „Entfernen“. */
@Composable
private fun DeviceRow(kind: DeviceKind, title: String?, onAdd: () -> Unit, onReplace: () -> Unit, onRemove: () -> Unit) {
    val tag = kind.name.lowercase()
    Column(Modifier.fillMaxWidth().testTag("device_$tag")) {
        Text(
            stringResource(kind.nameRes),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (title != null) Text(title, fontSize = 13.sp, modifier = Modifier.testTag("device_title_$tag"))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (title != null) {
                TextButton(onClick = onReplace, modifier = Modifier.testTag("device_replace_$tag")) {
                    Text(stringResource(R.string.device_replace))
                }
                TextButton(onClick = onRemove, modifier = Modifier.testTag("device_remove_$tag")) {
                    Text(stringResource(R.string.list_remove))
                }
            } else {
                TextButton(onClick = onAdd, modifier = Modifier.testTag("device_add_$tag")) {
                    Text(stringResource(R.string.device_add))
                }
            }
        }
    }
}

private val DeviceKind.replaceConfirm: Int
    get() = when (this) {
        DeviceKind.TV -> R.string.replace_tv_confirm
        DeviceKind.BOX -> R.string.replace_box_confirm
        DeviceKind.AC -> R.string.replace_ac_confirm
        DeviceKind.FAN -> R.string.replace_fan_confirm
    }

private val DeviceKind.removeConfirm: Int
    get() = when (this) {
        DeviceKind.TV -> R.string.list_remove_tv_confirm
        DeviceKind.BOX -> R.string.list_remove_box_confirm
        DeviceKind.AC -> R.string.list_remove_ac_confirm
        DeviceKind.FAN -> R.string.list_remove_fan_confirm
    }
