package de.hotelremote.ui.learn

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hotelremote.R
import de.hotelremote.learn.CameraProblem
import de.hotelremote.learn.LearnLive
import de.hotelremote.learn.LearnMachine
import de.hotelremote.learn.LearnProgress
import de.hotelremote.learn.LearnResult
import de.hotelremote.learn.LearnStep
import de.hotelremote.ui.LearnSession
import de.hotelremote.ui.automation.keyName
import de.hotelremote.ui.remote.KeyBrush
import de.hotelremote.ui.remote.SourceBrush
import de.hotelremote.ui.remote.nameRes
import de.hotelremote.ui.theme.RemoteColors
import de.hotelremote.ui.wizard.AddingTo
import de.hotelremote.ui.wizard.FieldColor
import de.hotelremote.ui.wizard.Label
import de.hotelremote.ui.wizard.NameField
import de.hotelremote.ui.wizard.RowColor
import de.hotelremote.ui.wizard.Sub
import de.hotelremote.ui.wizard.Title
import de.hotelremote.ui.wizard.WizardFrame
import de.hotelremote.ui.wizard.YesBrush

/** [permanent]: Android fragt nicht mehr nach, erlauben geht nur noch in den App-Einstellungen. */
data class CameraAccess(val granted: Boolean, val denied: Boolean = false, val permanent: Boolean = false)

class LearnActions(
    val onStep: (LearnMachine.() -> Unit) -> Unit,
    /** Kamera erlauben lassen und beginnen. */
    val onStart: () -> Unit,
    val onSettings: () -> Unit,
    val onRetry: () -> Unit,
    val onTest: () -> Unit,
    val onSave: (name: String?, brand: String, codeLabel: String, addToExisting: Boolean) -> Unit,
    val onClose: () -> Unit,
    val onBrand: (String) -> Unit,
)

/** Darunter ist meist nur ein Teil des Bildes hell; dann dauert es viel länger. */
private const val LOW_COVERAGE = 40

/** So viele Drücke ohne Ergebnis: Da stimmt etwas mit Papier, Haltung oder Licht nicht. */
private const val MANY_PRESSES = 12

/**
 * Lernmodus; [roomTitle] ist der vorhandene Raum, in den gespeichert wird (null = neuer Raum). [replacedKeys]: so viele
 * Tasten hat dort das Gerät, das ein neu angelerntes ersetzen würde (0 = keins).
 */
@Composable
fun LearnScreen(
    session: LearnSession,
    live: LearnLive,
    camera: CameraAccess,
    irAvailable: Boolean,
    roomTitle: String?,
    actions: LearnActions,
    replacedKeys: Int = 0,
) {
    val progress = session.progress
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    // Taste, deren Ersetzen noch bestätigt werden muss.
    var replace by rememberSaveable { mutableStateOf<String?>(null) }
    val choose = { key: String ->
        if (key in progress.existing || key in progress.learned) replace = key else actions.onStep { pick(key) }
    }
    BackHandler {
        actions.onStep {
            if (!back()) {
                if (progress.learned.isEmpty()) actions.onClose() else confirmLeave = true
            }
        }
    }
    WizardFrame(irAvailable) {
        when (val step = progress.step) {
            LearnStep.Intro -> Intro(session, camera, actions)
            is LearnStep.Pick -> Pick(progress, choose, actions)
            is LearnStep.Listen -> Listen(step.key, session, live, camera, actions)
            is LearnStep.Learned -> Learned(step.key, progress, actions)
            is LearnStep.Duplicate -> Duplicate(step, progress, actions)
            LearnStep.Save -> Save(session, roomTitle, replacedKeys, actions)
        }
    }
    replace?.let { key ->
        AlertDialog(
            onDismissRequest = { replace = null },
            text = { Text(stringResource(R.string.learn_replace_confirm, keyText(key))) },
            confirmButton = {
                TextButton(
                    onClick = {
                        replace = null
                        actions.onStep { pick(key) }
                    },
                    modifier = Modifier.testTag("learn_replace"),
                ) { Text(stringResource(R.string.device_replace)) }
            },
            dismissButton = { TextButton(onClick = { replace = null }) { Text(stringResource(R.string.list_cancel)) } },
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            text = { Text(stringResource(R.string.learn_discard_confirm)) },
            confirmButton = {
                TextButton(onClick = actions.onClose, modifier = Modifier.testTag("learn_discard")) {
                    Text(stringResource(R.string.rec_discard))
                }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.learn_continue)) } },
        )
    }
}

// ---- Bausteine ----

@Composable
private fun keyText(key: String): String = keyName(LocalResources.current, key)

/** Scrollt, wenn Schrift oder Bildschirm es brauchen; sonst steht der Inhalt bei [bottom] unten. */
@Composable
private fun Page(bottom: Boolean = false, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp, if (bottom) Alignment.Bottom else Alignment.Top),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

/** Wie die Knöpfe des Assistenten, aber bei großer Schrift auch zweizeilig. */
@Composable
private fun Action(text: String, tag: String, brush: Brush = KeyBrush, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(brush)
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Hinweis, der auch vorgelesen wird, wenn er erscheint. */
@Composable
private fun Notice(text: String, tag: String) {
    Text(
        text,
        color = RemoteColors.KeyText,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        modifier = Modifier
            .testTag(tag)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(RowColor)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun BigKey(key: String) = Text(
    keyText(key),
    color = RemoteColors.KeyText,
    fontSize = 36.sp,
    lineHeight = 42.sp,
    fontWeight = FontWeight.Bold,
    textAlign = TextAlign.Center,
    modifier = Modifier.testTag("learn_key").fillMaxWidth().padding(vertical = 6.dp).semantics { heading() },
)

// ---- Schritte ----

@Composable
private fun Intro(session: LearnSession, camera: CameraAccess, actions: LearnActions) = Page {
    Box(Modifier.fillMaxWidth()) { Title(stringResource(if (session.roomId == null) R.string.learn_entry else R.string.menu_learn)) }
    if (session.supported == false) {
        Notice(stringResource(R.string.learn_unsupported_device), "learn_unsupported_device")
        Action(stringResource(R.string.cd_back), "learn_close", onClick = actions.onClose)
        return@Page
    }
    Sub(stringResource(R.string.learn_intro), Modifier.fillMaxWidth())
    LearnSketch()
    listOf(R.string.learn_step_paper, R.string.learn_step_remote, R.string.learn_step_press).forEachIndexed { i, text ->
        Text("${i + 1}. " + stringResource(text), color = RemoteColors.KeyText, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.fillMaxWidth())
    }
    Sub(stringResource(R.string.learn_privacy), Modifier.fillMaxWidth().testTag("learn_privacy"))
    if (camera.denied) CameraDenied(camera, actions)
    // Erst wenn feststeht, dass die Kamera taugt, wird nach der Erlaubnis gefragt.
    if (session.supported == true) Action(stringResource(R.string.learn_start), "learn_start", YesBrush, actions.onStart)
}

@Composable
private fun CameraDenied(camera: CameraAccess, actions: LearnActions) {
    Notice(
        stringResource(if (camera.permanent) R.string.learn_permission_settings else R.string.learn_permission_denied),
        "learn_permission_denied",
    )
    if (camera.permanent) Action(stringResource(R.string.learn_open_settings), "learn_settings", SourceBrush, actions.onSettings)
}

/** Unten auf dem Bildschirm, weil oben das Papier über der Kamera liegt. */
@Composable
private fun Listen(key: String, session: LearnSession, live: LearnLive, camera: CameraAccess, actions: LearnActions) = Page(bottom = true) {
    val progress = session.progress
    // Bis die Kamera die neue Taste übernommen hat, gehört das Ergebnis noch zur vorigen.
    val state = live.state.takeIf { live.request == progress.request }
    Sub(stringResource(R.string.learn_press_title))
    BigKey(key)
    val problem = live.problem
    when {
        !camera.granted || problem == CameraProblem.NO_PERMISSION -> {
            if (camera.denied) CameraDenied(camera, actions) else Notice(stringResource(R.string.learn_permission_denied), "learn_permission_denied")
            Action(stringResource(R.string.learn_allow), "learn_allow", YesBrush, actions.onStart)
        }
        problem != null -> {
            Notice(stringResource(problem.text), "learn_problem")
            if (problem != CameraProblem.UNSUPPORTED) Action(stringResource(R.string.learn_retry), "learn_retry", YesBrush, actions.onRetry)
        }
        else -> {
            Sub(stringResource(R.string.learn_press_hint), Modifier.testTag("learn_press_hint"))
            Signal(progress.request, live.state.coverage)
            Text(
                stringResource(R.string.learn_presses, state?.presses ?: 0),
                color = RemoteColors.KeyText,
                fontSize = 16.sp,
                modifier = Modifier.testTag("learn_presses").fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (state?.result == LearnResult.Unsupported) {
                Notice(stringResource(R.string.learn_unsupported), "learn_unsupported")
                Action(stringResource(R.string.learn_retry), "learn_again", YesBrush) { actions.onStep { pick(key) } }
            } else if ((state?.presses ?: 0) >= MANY_PRESSES) {
                Notice(stringResource(R.string.learn_more_presses), "learn_more_presses")
            }
            if ((state?.presses ?: 0) > 0 && state?.result != LearnResult.Unsupported) {
                Action(stringResource(R.string.learn_restart), "learn_restart") { actions.onStep { pick(key) } }
            }
            if (progress.known != null) {
                Action(stringResource(R.string.learn_other_remote), "learn_other_remote") { actions.onStep { otherRemote() } }
            }
        }
    }
    Action(stringResource(R.string.learn_skip), "learn_skip") { actions.onStep { skip() } }
    ListAndFinish(progress, actions)
}

@Composable
private fun ListAndFinish(progress: LearnProgress, actions: LearnActions) {
    Action(stringResource(R.string.learn_choose), "learn_choose") { actions.onStep { openList() } }
    if (progress.learned.isNotEmpty()) Action(stringResource(R.string.rec_done), "learn_finish", SourceBrush) { actions.onStep { finish() } }
}

/** Balken mit dem Anteil des Bildes, den die Fernbedienung erreicht; war der letzte Druck schwach, mit Hinweis. */
@Composable
private fun Signal(request: Int, coverage: Int) {
    // Stärkster Wert des letzten Drucks: Zwischen den Drücken fällt die Anzeige auf 0, der Hinweis bleibt.
    var peak by remember(request) { mutableIntStateOf(0) }
    var idle by remember(request) { mutableStateOf(true) }
    LaunchedEffect(request, coverage) {
        peak = if (coverage > 0 && idle) coverage else maxOf(peak, coverage)
        idle = coverage == 0
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.learn_signal, coverage), color = RemoteColors.KeyText, fontSize = 16.sp)
        Box(
            Modifier
                .testTag("learn_signal")
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(FieldColor)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(coverage.toFloat(), 0f..100f) },
        ) {
            Box(
                Modifier
                    .fillMaxWidth(coverage.coerceIn(0, 100) / 100f)
                    .height(16.dp)
                    .background(if (coverage >= LOW_COVERAGE) RemoteColors.YesTop else RemoteColors.ColorYellow),
            )
        }
        if (peak in 1 until LOW_COVERAGE) Sub(stringResource(R.string.learn_signal_low), Modifier.testTag("learn_signal_low"))
    }
}

private val CameraProblem.text: Int
    get() = when (this) {
        CameraProblem.UNSUPPORTED -> R.string.learn_unsupported_device
        CameraProblem.NO_PERMISSION -> R.string.learn_permission_denied
        CameraProblem.IN_USE -> R.string.learn_camera_busy
        CameraProblem.DISABLED -> R.string.learn_camera_disabled
        CameraProblem.FAILED -> R.string.learn_camera_failed
    }

@Composable
private fun Learned(key: String, progress: LearnProgress, actions: LearnActions) = Page(bottom = true) {
    Box(Modifier.fillMaxWidth().testTag("learn_learned").semantics { liveRegion = LiveRegionMode.Polite }) {
        Title("✔ " + stringResource(R.string.learn_learned, keyText(key)))
    }
    Sub(stringResource(R.string.learn_test_hint), Modifier.fillMaxWidth())
    Action(stringResource(R.string.auto_test), "learn_test", SourceBrush, actions.onTest)
    progress.next?.let { next ->
        Action(stringResource(R.string.learn_next, keyText(next)), "learn_next", YesBrush) { actions.onStep { next() } }
    }
    Action(stringResource(R.string.learn_again), "learn_again") { actions.onStep { again() } }
    ListAndFinish(progress, actions)
}

@Composable
private fun Duplicate(step: LearnStep.Duplicate, progress: LearnProgress, actions: LearnActions) = Page(bottom = true) {
    val question = stringResource(R.string.learn_duplicate, keyText(step.other), keyText(step.key))
    // Nur in dieser Sitzung gelernte Tasten geben ihr Signal ab; gespeicherte bleiben, wie sie sind.
    val loses = if (step.other in progress.learned) "\n\n" + stringResource(R.string.learn_duplicate_loses, keyText(step.other)) else ""
    Notice(question + loses, "learn_duplicate")
    Action(stringResource(R.string.learn_again), "learn_again", YesBrush) { actions.onStep { again() } }
    Action(stringResource(R.string.learn_duplicate_use, keyText(step.key)), "learn_duplicate_use") { actions.onStep { useDuplicate() } }
    Action(stringResource(R.string.learn_skip), "learn_skip") { actions.onStep { skip() } }
}

@Composable
private fun Pick(progress: LearnProgress, onPick: (String) -> Unit, actions: LearnActions) {
    var name by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyColumn(Modifier.weight(1f).testTag("learn_list"), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            item { Title(stringResource(R.string.learn_pick_title)) }
            items(progress.keys, key = { it }) { key -> KeyRow(key, progress) { onPick(key) } }
            item {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        name, { name = it },
                        label = { Text(stringResource(R.string.learn_custom)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("learn_custom"),
                    )
                    if (name.isNotBlank()) {
                        Action(stringResource(R.string.learn_custom_add), "learn_custom_add") {
                            actions.onStep { keyNamed(name)?.let(onPick) }
                        }
                    }
                }
            }
        }
        if (progress.learned.isNotEmpty()) Action(stringResource(R.string.rec_done), "learn_finish", SourceBrush) { actions.onStep { finish() } }
    }
}

@Composable
private fun KeyRow(key: String, progress: LearnProgress, onClick: () -> Unit) {
    val status = when (key) {
        in progress.learned -> R.string.learn_key_learned
        in progress.existing -> R.string.learn_key_present
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(RowColor)
            .testTag("learn_pick_$key")
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(keyText(key), color = RemoteColors.KeyText, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (status != null) {
            Text(
                stringResource(status),
                color = if (key in progress.learned) RemoteColors.KeyText else RemoteColors.KeyText.copy(alpha = 0.6f),
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun Save(session: LearnSession, roomTitle: String?, replacedKeys: Int, actions: LearnActions) = Page {
    var brand by rememberSaveable { mutableStateOf(session.brand) }
    var askReplace by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val learned = session.progress.learned
    val deviceName = stringResource(session.device.page.nameRes)
    val label = stringResource(R.string.learn_code_label)
    Box(Modifier.fillMaxWidth()) { Title(stringResource(R.string.learn_save_title, learned.size)) }
    learned.keys.forEach { key ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(RowColor).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(keyText(key), color = RemoteColors.KeyText, fontSize = 16.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { actions.onStep { forget(key) } }, modifier = Modifier.testTag("learn_forget_$key")) {
                Text(stringResource(R.string.list_remove))
            }
        }
    }
    if (session.roomId == null) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label(stringResource(R.string.wiz_field_brand))
            OutlinedTextField(
                brand,
                {
                    brand = it
                    actions.onBrand(it)
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("learn_brand"),
            )
            if (roomTitle == null) NameField(name) { name = it }
        }
    }
    val save = { add: Boolean -> actions.onSave(name.ifBlank { null }, brand.ifBlank { deviceName }, label, add) }
    if (roomTitle != null) {
        Box(Modifier.fillMaxWidth()) {
            if (replacedKeys > 0) Sub(stringResource(R.string.learn_replaces, roomTitle), Modifier.testTag("learn_replaces")) else AddingTo(roomTitle)
        }
    }
    Action(stringResource(R.string.list_save), "learn_save", YesBrush) {
        if (replacedKeys > learned.size) askReplace = true else save(false)
    }
    Action(stringResource(R.string.learn_more_keys), "learn_choose") { actions.onStep { openList() } }
    if (askReplace) {
        AlertDialog(
            onDismissRequest = { askReplace = false },
            text = { Text(stringResource(R.string.learn_replace_fewer, roomTitle.orEmpty(), replacedKeys, learned.size)) },
            confirmButton = {
                TextButton(onClick = { save(true) }, modifier = Modifier.testTag("learn_save_add")) { Text(stringResource(R.string.device_add)) }
            },
            dismissButton = {
                TextButton(onClick = { save(false) }, modifier = Modifier.testTag("learn_save_replace")) {
                    Text(stringResource(R.string.device_replace))
                }
                TextButton(onClick = { askReplace = false }) { Text(stringResource(R.string.list_cancel)) }
            },
        )
    }
}
