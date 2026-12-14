package de.hotelremote.ui.wizard

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hotelremote.Keys
import de.hotelremote.R
import de.hotelremote.data.Brand
import de.hotelremote.data.SavedRemote
import de.hotelremote.ui.DeviceKind
import de.hotelremote.ui.fan.iconOf as fanIconOf
import de.hotelremote.ui.remote.KeyBrush
import de.hotelremote.ui.remote.NoIrBanner
import de.hotelremote.ui.remote.PowerIcon
import de.hotelremote.ui.remote.SourceBrush
import de.hotelremote.ui.theme.HotelRemoteTheme
import de.hotelremote.ui.theme.RemoteColors
import de.hotelremote.wizard.WizardState

internal val YesBrush = Brush.verticalGradient(listOf(RemoteColors.YesTop, RemoteColors.YesBottom))
internal val FieldColor = Color(0xFF3A3C41)
internal val RowColor = Color(0xFF36383D)
internal val LinkColor = Color(0xFF7FA6E8)

@Composable
fun WizardScreen(
    state: WizardState,
    brands: List<Brand>,
    irAvailable: Boolean,
    savedRemotes: List<SavedRemote>,
    onPickBrand: (Long) -> Unit,
    onStartScan: () -> Unit,
    onTest: () -> Unit,
    onAnswer: (Boolean) -> Unit,
    onTvOff: () -> Unit,
    onStopScan: () -> Unit,
    onResumeScan: (Int) -> Unit,
    onSave: (name: String?, brandName: String) -> Unit,
    onBack: () -> Unit,
    /** Link „Sprache“ auf der Markenwahl; ohne Angabe kein Link. */
    onLanguage: (() -> Unit)? = null,
    /** Titel des Raums, zu dem das Gerät hinzugefügt wird (dann kein Namensfeld); null = neuer Raum. */
    addingTo: String? = null,
    /** Eingerichtetes Gerät: Fernseher, Receiver oder Ventilator (Texte, TV-aus-Modus, Prüfpunkte beim Speichern). */
    device: DeviceKind = DeviceKind.TV,
    /** Receiver und Ventilator: im Bestätigungsschritt einschalten, ohne den Schritt zu wechseln. */
    onTurnOn: () -> Unit = {},
    /** „Original-Fernbedienung kopieren“ bei der Markenwahl und ohne Treffer; null = nicht angeboten. */
    onLearn: (() -> Unit)? = null,
) {
    val texts = wizardTexts(device)
    // Hinweis vor dem Suchlauf: lokaler Zwischenschritt, kein Zustand des Automaten.
    var intro by rememberSaveable { mutableStateOf(false) }
    // Position, an der nach dem Hinweis fortgesetzt wird (null: von vorn).
    var introResumeAt by rememberSaveable { mutableStateOf<Int?>(null) }
    val showIntro = intro && (state is WizardState.PickBrand || state is WizardState.NoMatch)
    BackHandler {
        if (showIntro) intro = false else onBack()
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(RemoteColors.BackgroundTop, RemoteColors.BackgroundBottom)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!irAvailable) NoIrBanner()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (showIntro) {
                ScanIntro(texts, onStart = {
                    intro = false
                    val at = introResumeAt
                    if (at != null) onResumeScan(at) else onStartScan()
                })
            } else {
                when (state) {
                    WizardState.PickBrand -> PickBrand(texts, brands, onPickBrand, onLanguage, onLearn, onUnknown = {
                        introResumeAt = null
                        intro = true
                    })
                    is WizardState.TestCode -> TestCode(
                        state,
                        texts,
                        offFirst = texts.offFirst?.takeIf { device.wizardKeys.needsDeviceOff(state.testKey) },
                        brandName = brands.firstOrNull { it.id == state.brandId }?.name.orEmpty(),
                        onTest = onTest, onAnswer = onAnswer, onTvOff = onTvOff.takeIf { device == DeviceKind.TV },
                    )
                    is WizardState.Confirm -> Confirm(state, texts, onTest, onTurnOn, onAnswer)
                    is WizardState.Scanning -> Scanning(state, texts, onStopScan)
                    is WizardState.ScanVerify -> ScanVerify(state, texts, onTest, onAnswer)
                    is WizardState.TestInputs -> TestInputs(state, onTest, onAnswer)
                    is WizardState.Save -> Save(state, device, savedRemotes, addingTo, onSave)
                    is WizardState.NoMatch -> NoMatch(
                        state,
                        onOtherBrand = onBack,
                        onStartScan = {
                            introResumeAt = null
                            intro = true
                        },
                        onResume = { at ->
                            introResumeAt = at
                            intro = true
                        },
                        onLearn = onLearn,
                    )
                }
            }
        }
    }
}

/** Assistent ohne Code-Datenbank: nur der Hinweis und Zurück. */
@Composable
fun WizardDbError(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(RemoteColors.BackgroundTop, RemoteColors.BackgroundBottom)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.testTag("db_error")) { Title(stringResource(R.string.db_error)) }
        WizardButton(stringResource(R.string.cd_back), onBack, Modifier.fillMaxWidth())
    }
}

/** Code-Datenbank des Geräts wird noch geladen: kleine Fortschrittsanzeige; Zurück geht. */
@Composable
fun WizardLoading(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val loading = stringResource(R.string.wiz_loading)
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(RemoteColors.BackgroundTop, RemoteColors.BackgroundBottom))),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(
            Modifier.size(32.dp).testTag("wizard_loading").semantics { contentDescription = loading },
            color = RemoteColors.KeyText,
        )
    }
}

// ---- Bausteine ----

@Composable
internal fun Title(text: String) =
    Text(text, color = RemoteColors.KeyText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp)

@Composable
internal fun Sub(text: String, modifier: Modifier = Modifier) =
    Text(text, color = RemoteColors.KeyText.copy(alpha = 0.7f), fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier)

@Composable
internal fun Question(text: String) =
    Text(
        text,
        color = RemoteColors.KeyText, fontSize = 16.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )

@Composable
internal fun Label(text: String) =
    Text(
        text,
        color = RemoteColors.KeyText.copy(alpha = 0.5f), fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
    )

@Composable
internal fun WizardButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    brush: Brush = KeyBrush,
) {
    Box(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(brush)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun NoYes(onAnswer: (Boolean) -> Unit, noText: String = stringResource(R.string.wiz_no)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WizardButton(noText, { onAnswer(false) }, Modifier.weight(1f))
        WizardButton(stringResource(R.string.wiz_yes), { onAnswer(true) }, Modifier.weight(1f), brush = YesBrush)
    }
}

@Composable
internal fun Header(left: String, progress: Float? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(left, color = RemoteColors.KeyText.copy(alpha = 0.6f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (progress != null) {
            Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(FieldColor)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(5.dp).background(RemoteColors.SourceTop))
            }
        }
    }
}

/** Großer runder Testknopf in der Mitte des freien Platzes; mit [icon] zeigt er das Symbol, [label] beschreibt es. */
@Composable
internal fun ColumnScope.BigTestButton(label: String, onClick: () -> Unit, brush: Brush = KeyBrush, icon: ImageVector? = null) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .testTag("big_test_button")
                .size(140.dp)
                .clip(CircleShape)
                .background(brush)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Icon(icon, label, Modifier.size(56.dp), tint = Color.White)
            } else {
                Text(label, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * Testknopf für eine Taste aus [keyDisplay]; Ein/Aus erscheint als [PowerIcon], Ventilatortasten mit ihrem Symbol,
 * feste Stufen als Ziffer.
 */
@Composable
private fun ColumnScope.KeyTestButton(key: String, onClick: () -> Unit) {
    val speed = Keys.FAN_ABSOLUTE_SPEEDS.indexOf(key)
    when {
        isPower(key) -> BigTestButton(keyDisplay(key), onClick, icon = PowerIcon)
        speed >= 0 -> BigTestButton("${speed + 1}", onClick)
        else -> BigTestButton(keyDisplay(key), onClick, icon = fanIconOf(key))
    }
}

@Composable
private fun keyDisplay(key: String): String = when (key) {
    Keys.MUTE -> stringResource(R.string.wiz_key_mute)
    Keys.VOL_DOWN -> stringResource(R.string.wiz_key_vol_down)
    Keys.VOL_UP -> stringResource(R.string.wiz_key_vol_up)
    Keys.CH_UP -> stringResource(R.string.wiz_key_ch_up)
    Keys.POWER_OFF -> stringResource(R.string.key_power_off)
    Keys.FAN_OSC -> stringResource(R.string.fan_osc)
    Keys.FAN_SPEED -> stringResource(R.string.fan_speed)
    Keys.FAN_MODE -> stringResource(R.string.fan_mode)
    in Keys.FAN_ABSOLUTE_SPEEDS -> stringResource(R.string.fan_speed_n, Keys.FAN_ABSOLUTE_SPEEDS.indexOf(key) + 1)
    else -> stringResource(R.string.wiz_key_power)
}

private fun isPower(key: String) = key == Keys.POWER || key == Keys.POWER_ON || key == Keys.POWER_OFF

/** Gerätespezifische Texte des Assistenten. */
internal class WizardTexts(
    @StringRes val pickTitle: Int,
    @StringRes val sectionRanked: Int,
    @StringRes val testTitle: Int,
    @StringRes val questionPower: Int,
    @StringRes val questionSpeed: Int,
    @StringRes val confirmQuestion: Int,
    @StringRes val scanIntro: Int,
    @StringRes val scanTitle: Int,
    @StringRes val scanText: Int,
    @StringRes val verifyTitle: Int,
    @StringRes val confirmTitle: Int = R.string.wiz_confirm_title,
    /** Einschalten im Bestätigungsschritt; null = nicht angeboten. */
    @StringRes val turnOn: Int? = null,
    /** Hinweis „muss vorher aus sein“, wenn die Testtaste nur einschaltet. */
    @StringRes val offFirst: Int? = null,
)

internal fun wizardTexts(device: DeviceKind) = when (device) {
    DeviceKind.BOX -> WizardTexts(
        pickTitle = R.string.wiz_box_pick_title,
        sectionRanked = R.string.acwiz_section_common,
        testTitle = R.string.wiz_box_test_title,
        questionPower = R.string.wiz_box_q_reacted,
        questionSpeed = R.string.wiz_box_q_reacted,
        confirmQuestion = R.string.wiz_box_q_reacted,
        scanIntro = R.string.wiz_box_scan_intro,
        scanTitle = R.string.wiz_box_scan_title,
        scanText = R.string.wiz_box_scan_text,
        verifyTitle = R.string.wiz_box_verify_title,
        confirmTitle = R.string.wiz_box_confirm_title,
        turnOn = R.string.wiz_box_turn_on,
        offFirst = R.string.wiz_box_off_first,
    )
    DeviceKind.FAN -> WizardTexts(
        pickTitle = R.string.wiz_fan_pick_title,
        sectionRanked = R.string.acwiz_section_common,
        testTitle = R.string.wiz_fan_test_title,
        questionPower = R.string.wiz_fan_q_power,
        questionSpeed = R.string.wiz_fan_q_speed,
        confirmQuestion = R.string.wiz_fan_q_reacted,
        scanIntro = R.string.wiz_fan_scan_intro,
        scanTitle = R.string.wiz_fan_scan_title,
        scanText = R.string.wiz_fan_scan_text,
        verifyTitle = R.string.wiz_fan_verify_title,
        confirmTitle = R.string.wiz_fan_confirm_title,
        turnOn = R.string.wiz_fan_turn_on,
        offFirst = R.string.wiz_fan_off_first,
    )
    else -> WizardTexts(
        pickTitle = R.string.wiz_pick_title,
        sectionRanked = R.string.wiz_section_hotel,
        testTitle = R.string.wiz_test_title,
        questionPower = R.string.wiz_q_power,
        questionSpeed = R.string.wiz_q_power,
        confirmQuestion = R.string.wiz_confirm_question,
        scanIntro = R.string.wiz_scan_intro,
        scanTitle = R.string.wiz_scan_title,
        scanText = R.string.wiz_scan_text,
        verifyTitle = R.string.wiz_verify_title,
    )
}

// ---- Bildschirme ----

@Composable
private fun PickBrand(
    texts: WizardTexts,
    brands: List<Brand>,
    onPick: (Long) -> Unit,
    onLanguage: (() -> Unit)?,
    onLearn: (() -> Unit)?,
    onUnknown: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = brands.filter { it.name.contains(query.trim(), ignoreCase = true) }
    val hotel = filtered.filter { it.hotelRank != null }.sortedBy { it.hotelRank }
    val all = filtered.sortedBy { it.name.lowercase() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(stringResource(texts.pickTitle))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.wiz_search_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (hotel.isNotEmpty()) {
                item { Label(stringResource(texts.sectionRanked)) }
                items(hotel, key = { "h${it.id}" }) { BrandRow(it, onPick) }
            }
            if (all.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(4.dp))
                    Label(stringResource(R.string.wiz_section_all))
                }
                items(all, key = { "a${it.id}" }) { BrandRow(it, onPick) }
            }
        }
        WizardButton(stringResource(R.string.wiz_unknown_brand), onUnknown, Modifier.fillMaxWidth(), brush = SourceBrush)
        if (onLearn != null) LearnButton(onLearn)
        if (onLanguage != null) {
            Text(
                stringResource(R.string.menu_language),
                color = LinkColor, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wizard_language")
                    .clickable(role = Role.Button, onClick = onLanguage)
                    .padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun BrandRow(brand: Brand, onPick: (Long) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(RowColor)
            .clickable { onPick(brand.id) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(brand.name, color = RemoteColors.KeyText, fontSize = 16.sp)
        Text(
            stringResource(R.string.wiz_codes_count, brand.codeSetCount),
            color = RemoteColors.KeyText.copy(alpha = 0.45f),
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun TestCode(
    s: WizardState.TestCode,
    texts: WizardTexts,
    @StringRes offFirst: Int?,
    brandName: String,
    onTest: () -> Unit,
    onAnswer: (Boolean) -> Unit,
    /** „Fernseher ist aus“; null = kein solcher Modus. */
    onTvOff: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(
            stringResource(R.string.wiz_test_header, brandName, s.index + 1, s.total),
            progress = (s.index + 1).toFloat() / s.total,
        )
        Title(stringResource(texts.testTitle, keyDisplay(s.testKey)))
        if (offFirst != null) Sub(stringResource(offFirst), Modifier.testTag("test_off_first"))
        KeyTestButton(s.testKey, onTest)
        Question(
            stringResource(
                when (s.testKey) {
                    Keys.MUTE -> R.string.wiz_q_mute
                    Keys.VOL_DOWN -> R.string.wiz_q_vol_down
                    in Keys.FAN_ABSOLUTE_SPEEDS -> texts.questionSpeed
                    else -> texts.questionPower
                },
            ),
        )
        NoYes(onAnswer, stringResource(R.string.wiz_no_next))
        if (onTvOff != null && !isPower(s.testKey)) {
            Text(
                stringResource(R.string.wiz_tv_off_link),
                color = LinkColor, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onTvOff).padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun Confirm(
    s: WizardState.Confirm,
    texts: WizardTexts,
    onTest: () -> Unit,
    onTurnOn: () -> Unit,
    onAnswer: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(stringResource(texts.confirmTitle, keyDisplay(s.confirmKey)))
        texts.turnOn?.let { WizardButton(stringResource(it), onTurnOn, Modifier.fillMaxWidth().testTag("confirm_turn_on")) }
        KeyTestButton(s.confirmKey, onTest)
        Question(stringResource(texts.confirmQuestion))
        NoYes(onAnswer)
    }
}

@Composable
private fun ScanIntro(texts: WizardTexts, onStart: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Title(stringResource(texts.scanIntro))
        WizardButton(stringResource(R.string.wiz_scan_start), onStart, Modifier.fillMaxWidth(), brush = SourceBrush)
    }
}

@Composable
private fun Scanning(s: WizardState.Scanning, texts: WizardTexts, onStop: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(stringResource(texts.scanTitle))
        Sub(stringResource(texts.scanText))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(180.dp).border(BorderStroke(4.dp, RemoteColors.SourceTop), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.wiz_scan_progress, s.position + 1, s.total, s.brandLabel),
                    color = RemoteColors.KeyText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp),
                )
            }
        }
        WizardButton(stringResource(R.string.wiz_scan_stop), onStop, Modifier.fillMaxWidth().height(64.dp), brush = YesBrush)
    }
}

@Composable
private fun ScanVerify(s: WizardState.ScanVerify, texts: WizardTexts, onTest: () -> Unit, onAnswer: (Boolean) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header(stringResource(R.string.wiz_verify_header, s.index + 1, s.candidates.size))
        Title(stringResource(texts.verifyTitle))
        KeyTestButton(s.testKey, onTest)
        NoYes(onAnswer)
    }
}

@Composable
private fun TestInputs(s: WizardState.TestInputs, onTest: () -> Unit, onAnswer: (Boolean) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(stringResource(R.string.wiz_inputs_title))
        Sub(stringResource(R.string.wiz_inputs_text))
        BigTestButton(stringResource(R.string.wiz_hdmi1), onTest, brush = SourceBrush)
        NoYes(onAnswer)
        Sub(stringResource(R.string.wiz_inputs_footer, s.variantIndex + 1, s.variantCount))
    }
}

@Composable
private fun Save(
    s: WizardState.Save,
    device: DeviceKind,
    savedRemotes: List<SavedRemote>,
    addingTo: String?,
    onSave: (String?, String) -> Unit,
) {
    var brand by rememberSaveable(s.brandName) { mutableStateOf(s.brandName) }
    var name by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Title(stringResource(R.string.wiz_save_title, s.brandName, s.codeLabel))
        // Ton beim Fernseher und Receiver, HDMI direkt nur beim Fernseher.
        if (device != DeviceKind.FAN) {
            CheckLine(stringResource(R.string.wiz_save_sound), hasSoundKeys(s.keys), Modifier.testTag("check_sound"))
        }
        if (device == DeviceKind.TV) {
            CheckLine(stringResource(R.string.wiz_save_hdmi), s.hasInputs, Modifier.testTag("check_hdmi"))
        }
        Label(stringResource(R.string.wiz_field_brand))
        OutlinedTextField(brand, { brand = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (addingTo != null) {
            AddingTo(addingTo)
        } else {
            NameField(name) { name = it }
        }
        if (addingTo == null && savedRemotes.isNotEmpty()) {
            Label(stringResource(R.string.wiz_saved_remotes))
            savedRemotes.forEach { r ->
                Text(
                    r.title,
                    color = RemoteColors.KeyText.copy(alpha = 0.8f), fontSize = 15.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(RowColor)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        WizardButton(
            stringResource(R.string.wiz_to_remote),
            { onSave(name.ifBlank { null }, brand) },
            Modifier.fillMaxWidth(), brush = YesBrush,
        )
    }
}

/** Optionaler Name eines neuen Raums. */
@Composable
internal fun NameField(name: String, onName: (String) -> Unit) {
    Label(stringResource(R.string.wiz_field_name))
    OutlinedTextField(
        name, onName,
        placeholder = { Text(stringResource(R.string.wiz_name_hint)) },
        singleLine = true, modifier = Modifier.fillMaxWidth().testTag("wizard_name"),
    )
}

/** Hinweis statt Namensfeld: das Gerät kommt in den Raum [room]. */
@Composable
internal fun AddingTo(room: String) = Sub(stringResource(R.string.wiz_adding_to, room), Modifier.testTag("wizard_adding_to"))

private fun hasSoundKeys(keys: Map<String, *>) = listOf(Keys.MUTE, Keys.VOL_UP, Keys.VOL_DOWN).any { it in keys }

@Composable
private fun CheckLine(text: String, ok: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (ok) "✔" else "✕",
            color = if (ok) Color(0xFF5FD37A) else Color(0xFFE0675F),
            fontSize = 16.sp, fontWeight = FontWeight.Bold,
        )
        Text(text, color = RemoteColors.KeyText, fontSize = 15.sp)
    }
}

@Composable
private fun NoMatch(
    s: WizardState.NoMatch,
    onOtherBrand: () -> Unit,
    onStartScan: () -> Unit,
    onResume: (Int) -> Unit,
    onLearn: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Title(stringResource(R.string.wiz_nomatch_title))
        WizardButton(stringResource(R.string.wiz_other_brand), onOtherBrand, Modifier.fillMaxWidth())
        WizardButton(stringResource(R.string.wiz_scan_start), onStartScan, Modifier.fillMaxWidth(), brush = SourceBrush)
        s.canResumeScanAt?.let { at ->
            WizardButton(stringResource(R.string.wiz_scan_resume), { onResume(at) }, Modifier.fillMaxWidth())
        }
        if (onLearn != null) LearnButton(onLearn)
    }
}

@Composable
private fun LearnButton(onLearn: () -> Unit) =
    WizardButton(stringResource(R.string.learn_entry), onLearn, Modifier.fillMaxWidth().testTag("wizard_learn"))

@Preview(widthDp = 360, heightDp = 720)
@Composable
private fun WizardPreview() {
    HotelRemoteTheme {
        WizardScreen(
            state = WizardState.TestCode(1, 0, 12, 10, Keys.MUTE),
            brands = listOf(Brand(1, "Samsung", 1, 12), Brand(2, "Acme", null, 3)),
            irAvailable = true,
            savedRemotes = emptyList(),
            onPickBrand = {}, onStartScan = {}, onTest = {}, onAnswer = {}, onTvOff = {},
            onStopScan = {}, onResumeScan = {}, onSave = { _, _ -> }, onBack = {},
        )
    }
}
