package de.hotelremote.wizard

import de.hotelremote.Keys
import de.hotelremote.data.ScanEntry
import de.hotelremote.ir.IrSignal
import org.junit.Assert.assertEquals
import org.junit.Test

private fun sig(codeSetId: Long, key: String) =
    IrSignal(freq = 38000, frame = listOf(codeSetId.toInt()) + key.map { it.code }, periodMs = 100)

private fun keySet(codeSetId: Long, vararg keys: String): Map<String, IrSignal> = keys.associateWith { sig(codeSetId, it) }

/** Code-Daten wie aus codes_fan.db bzw. codes_box.db: keine Eingangs-Varianten, Suchlauf mit Ein/Aus. */
private class KeyDeviceData : WizardData {
    val codeSets = mapOf(
        // Ventilatoren
        1L to keySet(1, Keys.POWER, Keys.FAN_OSC, Keys.FAN_SPEED),
        2L to keySet(2, Keys.POWER_ON, Keys.POWER_OFF, Keys.FAN_SPEED_UP),
        3L to keySet(3, Keys.POWER_OFF, Keys.FAN_SPEED_LOW, Keys.FAN_SPEED_HIGH),
        4L to keySet(4, Keys.FAN_TIMER),
        // Receiver
        10L to keySet(10, Keys.MUTE, Keys.POWER, Keys.CH_UP, Keys.VOL_UP),
        11L to keySet(11, Keys.POWER_ON, Keys.VOL_UP),
        12L to keySet(12, Keys.POWER),
    )
    val brandCodeSets = mapOf(1L to listOf(4L, 1L, 2L, 3L), 2L to listOf(10L, 11L, 12L))
    val scan = listOf(
        ScanEntry(0, 1, 1, "Dyson", sig(1, Keys.POWER)),
        ScanEntry(1, 2, 1, "Dyson", sig(2, Keys.POWER_ON)),
        ScanEntry(2, 3, 1, "Dyson", sig(3, Keys.FAN_SPEED_LOW)),
    )
    val siblings = mutableMapOf<Long, List<Long>>()
    var inputVariantsCalls = 0

    override fun codeSetsForBrand(brandId: Long) = brandCodeSets[brandId].orEmpty()
    override fun keys(codeSetId: Long) = codeSets[codeSetId].orEmpty()
    override fun inputVariants(codeSetId: Long, brandId: Long): List<Map<String, IrSignal>> {
        inputVariantsCalls++
        return listOf(mapOf(Keys.HDMI1 to sig(codeSetId, "HDMI1")))
    }
    override fun scanEntries() = scan
    override fun brandName(brandId: Long) = if (brandId == 1L) "Dyson" else "Arris"
    override fun powerSiblings(codeSetId: Long) = siblings[codeSetId].orEmpty()
    override fun topBrand(codeSetId: Long): Long? = 1L
}

class KeyDeviceWizardTest {
    private val data = KeyDeviceData()

    @Test
    fun fanTestsWithPowerThenPowerOnThenFixedSpeedAndConfirmsWithOscillate() {
        val m = WizardMachine(data, WizardKeys.FAN)
        m.pickBrand(1)
        // Code-Satz 4 hat keine Testtaste und wird übersprungen.
        assertEquals(WizardState.TestCode(1, 1, 4, 1, Keys.POWER), m.state)
        assertEquals(sig(1, Keys.POWER), m.testSignal())
        m.answer(false)
        assertEquals(WizardState.TestCode(1, 2, 4, 2, Keys.POWER_ON), m.state)
        m.answer(false)
        assertEquals(WizardState.TestCode(1, 3, 4, 3, Keys.FAN_SPEED_LOW), m.state)
        assertEquals(sig(3, Keys.FAN_SPEED_LOW), m.testSignal())
        m.back()
        m.back()
        m.answer(true)
        assertEquals(WizardState.Confirm(1, 1, Keys.FAN_OSC, fromScan = false), m.state)
        m.answer(true)
        // Kein Eingangs-Schritt.
        assertEquals(WizardState.Save("Dyson", "Code 2", data.keys(1), hasInputs = false), m.state)
        assertEquals(0, data.inputVariantsCalls)
    }

    @Test
    fun fanHasNoTvOffMode() {
        val m = WizardMachine(data, WizardKeys.FAN)
        m.pickBrand(1)
        m.answer(false)
        m.answer(false)
        val before = m.state
        m.useTvOffMode()
        assertEquals(before, m.state)
    }

    @Test
    fun fanScanSendsPowerPowerOnAndFixedSpeedAndVerifiesWithOff() {
        val m = WizardMachine(data, WizardKeys.FAN)
        m.startScan()
        assertEquals(sig(1, Keys.POWER), m.currentScanSignal())
        m.scanAdvance()
        assertEquals(sig(2, Keys.POWER_ON), m.currentScanSignal())
        m.scanAdvance()
        assertEquals(sig(3, Keys.FAN_SPEED_LOW), m.currentScanSignal())
        m.stopScan()
        // Eingeschaltet über eine feste Stufe bzw. Ein: geprüft wird mit Aus, sonst mit Ein/Aus.
        assertEquals(Keys.POWER_OFF, (m.state as WizardState.ScanVerify).testKey)
        assertEquals(sig(3, Keys.POWER_OFF), m.testSignal())
        m.answer(false)
        assertEquals(Keys.POWER_OFF, (m.state as WizardState.ScanVerify).testKey)
        assertEquals(sig(2, Keys.POWER_OFF), m.testSignal())
        m.answer(false)
        assertEquals(Keys.POWER, (m.state as WizardState.ScanVerify).testKey)
        m.back()
        m.startScan(2)
        m.stopScan()
        m.answer(true)
        // Code-Satz 3 hat keine Bestätigungstaste und wird angenommen.
        assertEquals(data.keys(3), (m.state as WizardState.Save).keys)
    }

    @Test
    fun fanScanOffersSiblingWhenConfirmFails() {
        data.siblings[1L] = listOf(2L)
        val m = WizardMachine(data, WizardKeys.FAN)
        m.startScan()
        m.stopScan()
        m.answer(true)
        assertEquals(WizardState.Confirm(1, 1, Keys.FAN_OSC, fromScan = true), m.state)
        m.answer(false)
        // Geschwister mit gleichem Ein-Signal, ohne Bestätigungstaste: gespeichert.
        assertEquals(data.keys(2), (m.state as WizardState.Save).keys)
    }

    @Test
    fun boxTestsWithPowerAndConfirmsWithChannelUp() {
        val m = WizardMachine(data, WizardKeys.BOX)
        m.pickBrand(2)
        // Nicht MUTE wie beim Fernseher: Testtaste ist Ein/Aus.
        assertEquals(WizardState.TestCode(2, 0, 3, 10, Keys.POWER), m.state)
        m.answer(true)
        assertEquals(WizardState.Confirm(2, 10, Keys.CH_UP, fromScan = false), m.state)
        assertEquals(sig(10, Keys.CH_UP), m.testSignal())
        m.answer(false)
        assertEquals(WizardState.TestCode(2, 1, 3, 11, Keys.POWER_ON), m.state)
        m.answer(true)
        assertEquals(WizardState.Confirm(2, 11, Keys.VOL_UP, fromScan = false), m.state)
        m.answer(true)
        assertEquals(WizardState.Save("Arris", "Code 2", data.keys(11), hasInputs = false), m.state)
        assertEquals(0, data.inputVariantsCalls)
    }

    @Test
    fun boxHasNoTvOffMode() {
        val m = WizardMachine(data, WizardKeys.BOX)
        m.pickBrand(2)
        m.useTvOffMode()
        assertEquals(WizardState.TestCode(2, 0, 3, 10, Keys.POWER), m.state)
    }

    @Test
    fun tvKeysAreUnchanged() {
        val m = WizardMachine(data)
        m.pickBrand(2)
        assertEquals(WizardState.TestCode(2, 0, 3, 10, Keys.MUTE), m.state)
        m.answer(true)
        m.answer(true)
        // Fernseher: Eingangs-Schritt.
        assertEquals(WizardState.TestInputs(2, 10, 0, 1), m.state)
    }
}
