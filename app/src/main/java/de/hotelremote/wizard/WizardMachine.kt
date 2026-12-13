package de.hotelremote.wizard

import de.hotelremote.Keys
import de.hotelremote.data.ScanEntry
import de.hotelremote.ir.IrSignal

sealed interface WizardState {
    data object PickBrand : WizardState
    data class TestCode(val brandId: Long, val index: Int, val total: Int, val codeSetId: Long, val testKey: String) : WizardState
    data class Confirm(val brandId: Long, val codeSetId: Long, val confirmKey: String, val fromScan: Boolean) : WizardState
    data class Scanning(val position: Int, val total: Int, val brandLabel: String) : WizardState
    data class ScanVerify(val candidates: List<ScanEntry>, val index: Int, val testKey: String) : WizardState
    data class TestInputs(val brandId: Long, val codeSetId: Long, val variantIndex: Int, val variantCount: Int) : WizardState
    data class Save(val brandName: String, val codeLabel: String, val keys: Map<String, IrSignal>, val hasInputs: Boolean) : WizardState
    data class NoMatch(val brandId: Long?, val canResumeScanAt: Int?) : WizardState
}

/**
 * Tasten, mit denen der Assistent ein Gerät prüft. Die Reihenfolge der Listen ist die Vorrangfolge; ein Code-Satz
 * ohne passende Taste wird übersprungen.
 */
class WizardKeys(
    /** Testtaste im Code-Test einer Marke. */
    val test: List<String>,
    /** Testtasten im „Fernseher ist aus“-Modus; null = kein solcher Modus. */
    val tvOff: List<String>?,
    /** Testtaste beim Prüfen der Suchlauf-Kandidaten (soll das Suchlauf-Signal sichtbar umkehren). */
    val verify: List<String>,
    /** Bestätigungstaste nach einem Treffer der Markenwahl bzw. des Suchlaufs. */
    val confirm: List<String>,
    val scanConfirm: List<String>,
    /** Eingangs-Schritt (HDMI direkt). */
    val inputs: Boolean,
    /**
     * Receiver und Ventilator: Tasten zum Einschalten im Bestätigungsschritt, weil der Test davor das Gerät
     * ausgeschaltet haben kann und es dann auf nichts anderes reagiert; leer = nicht angeboten (Fernseher).
     */
    val turnOn: List<String> = emptyList(),
    /** Auch einen Suchlauf-Treffer ohne Geschwister bestätigen; sonst genügen Suchlauf und Prüfung. */
    val confirmLoneScanHit: Boolean = true,
) {
    /** Die Testtaste schaltet nur ein: sichtbar wirkt sie nur, wenn das Gerät vorher aus ist (nur mit [turnOn]). */
    fun needsDeviceOff(testKey: String): Boolean = testKey in turnOn && testKey != Keys.POWER

    companion object {
        val TV = WizardKeys(
            test = listOf(Keys.MUTE, Keys.VOL_DOWN, Keys.POWER, Keys.POWER_ON),
            tvOff = listOf(Keys.POWER, Keys.POWER_ON),
            verify = listOf(Keys.POWER_ON, Keys.POWER),
            confirm = listOf(Keys.VOL_UP),
            scanConfirm = listOf(Keys.MUTE, Keys.VOL_UP),
            inputs = true,
        )

        /** Receiver: Test mit Ein/Aus (der Suchlauf schaltet ihn aus, die Prüfung wieder ein), Bestätigung mit CH+. */
        val BOX = WizardKeys(
            test = listOf(Keys.POWER, Keys.POWER_ON),
            tvOff = null,
            verify = listOf(Keys.POWER, Keys.POWER_OFF, Keys.POWER_ON),
            confirm = listOf(Keys.CH_UP, Keys.VOL_UP),
            scanConfirm = listOf(Keys.CH_UP, Keys.VOL_UP),
            inputs = false,
            turnOn = listOf(Keys.POWER_ON, Keys.POWER),
            confirmLoneScanHit = false,
        )

        /**
         * Ventilator: Test mit Ein/Aus, sonst Ein, sonst einer festen Stufe (wie die Suchlauf-Tabelle); der
         * Suchlauf schaltet ihn ein, die Prüfung mit Ein/Aus bzw. Aus wieder aus. Bestätigung mit Schwenken.
         */
        val FAN = WizardKeys(
            test = listOf(Keys.POWER, Keys.POWER_ON) + Keys.FAN_ABSOLUTE_SPEEDS,
            tvOff = null,
            verify = listOf(Keys.POWER, Keys.POWER_OFF, Keys.POWER_ON) + Keys.FAN_ABSOLUTE_SPEEDS,
            confirm = listOf(Keys.FAN_OSC, Keys.FAN_SPEED, Keys.FAN_MODE),
            scanConfirm = listOf(Keys.FAN_OSC, Keys.FAN_SPEED, Keys.FAN_MODE),
            inputs = false,
            turnOn = listOf(Keys.POWER_ON, Keys.POWER) + Keys.FAN_ABSOLUTE_SPEEDS,
            confirmLoneScanHit = false,
        )
    }
}

/** Einrichtungsassistent als reiner Zustandsautomat, ohne Android-Abhängigkeiten. [device]: Test- und Bestätigungstasten des Geräts. */
class WizardMachine(private val data: WizardData, private val device: WizardKeys = WizardKeys.TV) {
    var state: WizardState = WizardState.PickBrand
        private set

    /** Suchlauf-Liste, einmal pro Assistent geladen (die echte Quelle liest die ganze Tabelle). */
    private val scan: List<ScanEntry> by lazy { data.scanEntries() }

    /** Eingangs-Varianten des gefundenen Code-Satzes, einmal beim Eintritt in den Eingangstest geladen. */
    private var variants: List<Map<String, IrSignal>> = emptyList()

    /** TV-aus-Modus: gilt für die restliche Code-Folge der gewählten Marke. */
    private var tvOffMode = false

    /** Position, an der der Suchlauf gestoppt wurde. */
    private var scanStopPosition = 0

    /** Test-Zustand (TestCode oder ScanVerify), aus dem der gefundene Code-Satz stammt. */
    private var origin: WizardState? = null
    private var confirmed: WizardState.Confirm? = null

    /** Gefundener Code-Satz (Marke, Code-Satz), der gespeichert wird. */
    private var found: Pair<Long, Long>? = null

    /** Suchlauf-Treffer: Kandidat plus Code-Sätze mit gleichem POWER-Code, nacheinander bestätigt. */
    private var scanGroup: List<Long> = emptyList()
    private var scanGroupIndex = 0
    private var lastInputs: WizardState.TestInputs? = null

    fun pickBrand(brandId: Long) {
        tvOffMode = false
        state = testCodeFrom(brandId, 0, step = 1)
    }

    fun useTvOffMode() {
        val s = state as? WizardState.TestCode ?: return
        if (device.tvOff == null) return
        tvOffMode = true
        state = testCodeFrom(s.brandId, s.index, step = 1)
    }

    fun answer(yes: Boolean) {
        when (val s = state) {
            is WizardState.TestCode -> if (yes) onFound(s) else state = testCodeFrom(s.brandId, s.index + 1, step = 1)
            is WizardState.ScanVerify -> if (yes) onFound(s) else state = verifyFrom(s.candidates, s.index + 1)
            is WizardState.Confirm -> if (yes) {
                confirmed = s
                enterInputs(s.brandId, s.codeSetId)
            } else {
                rejectOrigin()
            }
            is WizardState.TestInputs -> when {
                yes -> state = save(s.variantIndex)
                s.variantIndex + 1 < s.variantCount -> showInputs(s.copy(variantIndex = s.variantIndex + 1))
                else -> state = save(null)
            }
            else -> Unit
        }
    }

    fun startScan(fromPosition: Int = 0) {
        state = if (fromPosition in scan.indices) {
            WizardState.Scanning(fromPosition, scan.size, scan[fromPosition].brandName)
        } else {
            WizardState.NoMatch(null, null)
        }
    }

    fun currentScanSignal(): IrSignal? {
        val s = state as? WizardState.Scanning ?: return null
        return scan.getOrNull(s.position)?.signal
    }

    fun scanAdvance() {
        val s = state as? WizardState.Scanning ?: return
        startScan(s.position + 1)
    }

    fun stopScan() {
        val s = state as? WizardState.Scanning ?: return
        scanStopPosition = s.position
        val candidates = (s.position downTo maxOf(0, s.position - 4)).map { scan[it] }
        state = verifyFrom(candidates, 0)
    }

    fun testSignal(): IrSignal? = when (val s = state) {
        is WizardState.TestCode -> data.keys(s.codeSetId)[s.testKey]
        is WizardState.Confirm -> data.keys(s.codeSetId)[s.confirmKey]
        is WizardState.ScanVerify -> data.keys(s.candidates[s.index].codeSetId)[s.testKey]
        is WizardState.TestInputs -> variants[s.variantIndex][Keys.HDMI1]
        is WizardState.Scanning -> currentScanSignal()
        else -> null
    }

    /** Bestätigungsschritt: Signal, das das Gerät mit dem geprüften Code-Satz einschaltet; null = nicht angeboten. */
    fun turnOnSignal(): IrSignal? {
        val s = state as? WizardState.Confirm ?: return null
        val setKeys = data.keys(s.codeSetId)
        return device.turnOn.firstNotNullOfOrNull { setKeys[it] }
    }

    fun back(): Boolean {
        state = when (val s = state) {
            WizardState.PickBrand -> return false
            is WizardState.TestCode ->
                if (s.index > 0) testCodeFrom(s.brandId, s.index - 1, step = -1) else WizardState.PickBrand
            is WizardState.Confirm -> backToOrigin()
            is WizardState.TestInputs -> confirmed?.also { lastInputs = null } ?: backToOrigin()
            is WizardState.Save -> lastInputs ?: confirmed ?: backToOrigin()
            is WizardState.Scanning, is WizardState.ScanVerify, is WizardState.NoMatch -> WizardState.PickBrand
        }
        return true
    }

    private fun testKeyCandidates() = device.tvOff?.takeIf { tvOffMode } ?: device.test

    /** Erster testbarer Code-Satz ab [start] in Richtung [step]; überspringt Code-Sätze ohne Testtaste. */
    private fun testCodeFrom(brandId: Long, start: Int, step: Int): WizardState {
        val codeSets = data.codeSetsForBrand(brandId)
        var i = start
        while (i in codeSets.indices) {
            val setKeys = data.keys(codeSets[i])
            val testKey = testKeyCandidates().firstOrNull { it in setKeys }
            if (testKey != null) return WizardState.TestCode(brandId, i, codeSets.size, codeSets[i], testKey)
            i += step
        }
        return if (step > 0) WizardState.NoMatch(brandId, null) else WizardState.PickBrand
    }

    /** Erster prüfbarer Kandidat ab [start]; überspringt Kandidaten ohne Prüftaste ([WizardKeys.verify]). */
    private fun verifyFrom(candidates: List<ScanEntry>, start: Int): WizardState {
        for (i in start until candidates.size) {
            val setKeys = data.keys(candidates[i].codeSetId)
            val testKey = device.verify.firstOrNull { it in setKeys }
            if (testKey != null) return WizardState.ScanVerify(candidates, i, testKey)
        }
        val resumeAt = scanStopPosition + 1
        return WizardState.NoMatch(null, if (resumeAt < scan.size) resumeAt else null)
    }

    private fun onFound(from: WizardState) {
        origin = from
        confirmed = null
        lastInputs = null
        when (from) {
            is WizardState.TestCode -> offer(from.brandId, from.codeSetId, fromScan = false)
            is WizardState.ScanVerify -> {
                val entry = from.candidates[from.index]
                scanGroup = listOf(entry.codeSetId) + data.powerSiblings(entry.codeSetId).filter { it != entry.codeSetId }
                offerScanGroup(0)
            }
            else -> error("Kein Test-Zustand: $from")
        }
    }

    /** Bietet das [index]-te Mitglied der Suchlauf-Gruppe zur Bestätigung an (Geschwister unter ihrer Hauptmarke). */
    private fun offerScanGroup(index: Int) {
        val entry = (origin as WizardState.ScanVerify).let { it.candidates[it.index] }
        scanGroupIndex = index
        val codeSetId = scanGroup[index]
        val brandId = if (index == 0) entry.brandId else data.topBrand(codeSetId) ?: entry.brandId
        offer(brandId, codeSetId, fromScan = true)
    }

    /**
     * Bestätigungsschritt, falls der Code-Satz eine Bestätigungstaste hat; sonst gilt er als angenommen, ebenso ein
     * Suchlauf-Treffer ohne Geschwister bei Receiver und Ventilator ([WizardKeys.confirmLoneScanHit]).
     */
    private fun offer(brandId: Long, codeSetId: Long, fromScan: Boolean) {
        val confirmKeys = if (fromScan) device.scanConfirm else device.confirm
        val setKeys = data.keys(codeSetId)
        val confirmKey = confirmKeys.firstOrNull { it in setKeys }
        val verifiedByScan = fromScan && scanGroup.size == 1 && !device.confirmLoneScanHit
        if (confirmKey != null && !verifiedByScan) {
            state = WizardState.Confirm(brandId, codeSetId, confirmKey, fromScan)
        } else {
            enterInputs(brandId, codeSetId)
        }
    }

    /**
     * "Nein" im Bestätigungsschritt: beim Suchlauf zuerst die Geschwister mit gleichem POWER-Code,
     * danach wie "Nein" im Test-Zustand davor.
     */
    private fun rejectOrigin() {
        val from = origin
        if (from is WizardState.ScanVerify && scanGroupIndex + 1 < scanGroup.size) {
            offerScanGroup(scanGroupIndex + 1)
            return
        }
        state = from ?: WizardState.PickBrand
        if (from != null) answer(false)
    }

    private fun backToOrigin(): WizardState {
        confirmed = null
        lastInputs = null
        return origin ?: WizardState.PickBrand
    }

    private fun enterInputs(brandId: Long, codeSetId: Long) {
        found = brandId to codeSetId
        variants = if (device.inputs) data.inputVariants(codeSetId, brandId) else emptyList()
        if (variants.isEmpty()) {
            state = save(null)
        } else {
            showInputs(WizardState.TestInputs(brandId, codeSetId, 0, variants.size))
        }
    }

    private fun showInputs(s: WizardState.TestInputs) {
        lastInputs = s
        state = s
    }

    private fun save(variantIndex: Int?): WizardState.Save {
        val (brandId, codeSetId) = found ?: error("Kein Code-Satz gefunden")
        var saved = data.keys(codeSetId)
        if (variantIndex != null) saved = saved + variants[variantIndex]
        val (brandName, codeLabel) = when (val from = origin) {
            is WizardState.TestCode -> data.brandName(brandId) to "Code ${from.index + 1}"
            is WizardState.ScanVerify -> {
                val entry = from.candidates[from.index]
                val name = if (codeSetId == entry.codeSetId) entry.brandName else data.brandName(brandId)
                val pos = data.codeSetsForBrand(brandId).indexOf(codeSetId)
                name to (if (pos >= 0) "Code ${pos + 1}" else "Suchlauf")
            }
            else -> error("Kein Test-Zustand: $from")
        }
        return WizardState.Save(brandName, codeLabel, saved, hasInputs = variantIndex != null)
    }
}
