package de.hotelremote.wizard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.Keys
import de.hotelremote.data.CodeDatabase
import de.hotelremote.data.CodeRepository
import de.hotelremote.data.ScanEntry
import de.hotelremote.ir.IrSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun sig(n: Int) = IrSignal(freq = 38000, frame = listOf(n), periodMs = 100)

/**
 * Receiver oder Ventilator, der auf die Signale von [keys] hört. Ausgeschaltet reagiert er nur auf Ein/Aus und Ein
 * (ein Ventilator ohne diese Tasten auch auf eine feste Stufe); alles andere ignoriert er.
 */
private class SimulatedDevice(private val keys: Map<String, IrSignal>, var on: Boolean) {
    private val startsBySpeed = Keys.POWER !in keys && Keys.POWER_ON !in keys

    /** true, wenn sichtbar etwas passiert ist. */
    fun receive(signal: IrSignal?): Boolean {
        val hit = keys.filterValues { it == signal }.keys
        val before = on
        when {
            Keys.POWER in hit -> on = !on
            Keys.POWER_ON in hit -> on = true
            Keys.POWER_OFF in hit -> on = false
            startsBySpeed && hit.any { it in Keys.FAN_ABSOLUTE_SPEEDS } -> {
                on = true
                return true
            }
            else -> return on && hit.isNotEmpty()
        }
        // Kombitaste „Ein/Stufe“: am laufenden Ventilator wechselt sie die Stufe.
        return on != before || (before && Keys.FAN_SPEED in hit)
    }
}

/** Nutzer, der die Anweisungen des Assistenten befolgt und ehrlich antwortet, was er am Gerät sieht. */
private class HonestUser(private val m: WizardMachine, private val keys: WizardKeys, private val device: SimulatedDevice) {
    /** Bestätigungsschritte, in denen er das Gerät erst wieder einschalten musste. */
    var turnedOn = 0
    var confirms = 0

    fun finish(): WizardState {
        repeat(500) {
            when (val s = m.state) {
                is WizardState.Scanning -> if (device.receive(m.currentScanSignal())) m.stopScan() else m.scanAdvance()
                is WizardState.TestCode -> {
                    // „Muss dafür ausgeschaltet sein“: von Hand am Gerät.
                    if (keys.needsDeviceOff(s.testKey)) device.on = false
                    m.answer(device.receive(m.testSignal()))
                }
                is WizardState.ScanVerify -> m.answer(device.receive(m.testSignal()))
                is WizardState.Confirm -> {
                    confirms++
                    if (!device.on) {
                        turnedOn++
                        device.receive(m.turnOnSignal())
                        assertEquals("Einschalten lässt den Schritt stehen", s, m.state)
                    }
                    m.answer(device.receive(m.testSignal()))
                }
                else -> return s
            }
        }
        error("Assistent endet nicht: ${m.state}")
    }
}

private const val BRAND = 1L

/** Eine Marke mit [sets] in dieser Reihenfolge; der Suchlauf sendet jedes Testsignal einmal, gleiche sind Geschwister. */
private class FixtureData(private val device: WizardKeys, vararg sets: Map<String, IrSignal>) : WizardData {
    private val sets = sets.toList()
    private fun scanSignal(set: Map<String, IrSignal>) = set.getValue(device.test.first { it in set })

    override fun codeSetsForBrand(brandId: Long) = sets.indices.map { it.toLong() }
    override fun keys(codeSetId: Long) = sets[codeSetId.toInt()]
    override fun inputVariants(codeSetId: Long, brandId: Long) = emptyList<Map<String, IrSignal>>()
    override fun scanEntries() = sets.withIndex().distinctBy { scanSignal(it.value) }
        .mapIndexed { pos, (id, set) -> ScanEntry(pos, id.toLong(), BRAND, "Marke", scanSignal(set)) }
    override fun brandName(brandId: Long) = "Marke"
    override fun powerSiblings(codeSetId: Long) =
        sets.indices.map { it.toLong() }.filter { it != codeSetId && scanSignal(keys(it)) == scanSignal(keys(codeSetId)) }
    override fun topBrand(codeSetId: Long): Long? = BRAND
}

/** Der Assistent für Receiver und Ventilator an simulierten Geräten: gespeichert wird der richtige Code-Satz. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SimulatedDeviceWizardTest {
    private enum class Way { SCAN, BRAND }

    private val toggleFan = mapOf(Keys.POWER to sig(10), Keys.FAN_OSC to sig(11), Keys.FAN_MODE to sig(12))
    private val discreteFan = mapOf(Keys.POWER_ON to sig(20), Keys.POWER_OFF to sig(21), Keys.FAN_OSC to sig(22))
    private val speedFan = mapOf(Keys.POWER_OFF to sig(30), Keys.FAN_SPEED_LOW to sig(31), Keys.FAN_SPEED_HIGH to sig(32), Keys.FAN_OSC to sig(33))
    private val otherFan = mapOf(Keys.POWER to sig(40), Keys.FAN_OSC to sig(41))

    private val toggleBox = mapOf(Keys.POWER to sig(50), Keys.CH_UP to sig(51), Keys.VOL_UP to sig(52))
    private val discreteBox = mapOf(Keys.POWER_ON to sig(60), Keys.POWER_OFF to sig(61), Keys.CH_UP to sig(62))
    private val otherBox = mapOf(Keys.POWER to sig(70), Keys.CH_UP to sig(71))

    private fun run(way: Way, keys: WizardKeys, real: Map<String, IrSignal>, on: Boolean, vararg sets: Map<String, IrSignal>): HonestUser {
        val m = WizardMachine(FixtureData(keys, *sets), keys)
        if (way == Way.SCAN) m.startScan() else m.pickBrand(BRAND)
        val user = HonestUser(m, keys, SimulatedDevice(real, on))
        val end = user.finish()
        assertTrue("$way, an=$on: $end", end is WizardState.Save)
        assertEquals("$way, an=$on", real, (end as WizardState.Save).keys)
        return user
    }

    @Test fun togglingFan() {
        val scan = run(Way.SCAN, WizardKeys.FAN, toggleFan, on = false, otherFan, toggleFan)
        assertEquals("Suchlauf und Aus-Prüfung genügen ohne Geschwister", 0, scan.confirms)
        val wasOn = run(Way.BRAND, WizardKeys.FAN, toggleFan, on = true, otherFan, toggleFan)
        assertEquals("der Test hat ihn ausgeschaltet", 1, wasOn.turnedOn)
        val wasOff = run(Way.BRAND, WizardKeys.FAN, toggleFan, on = false, otherFan, toggleFan)
        assertEquals(0, wasOff.turnedOn)
        assertEquals(1, wasOff.confirms)
    }

    @Test fun discreteAndFixedSpeedFans() {
        for (real in listOf(discreteFan, speedFan)) {
            run(Way.SCAN, WizardKeys.FAN, real, on = false, toggleFan, discreteFan, speedFan)
            run(Way.BRAND, WizardKeys.FAN, real, on = true, toggleFan, discreteFan, speedFan)
            run(Way.BRAND, WizardKeys.FAN, real, on = false, toggleFan, discreteFan, speedFan)
        }
    }

    @Test fun togglingReceiver() {
        // Der Hinweis verlangt „eingeschaltet“; auch ein ausgeschalteter wird gefunden.
        for (on in listOf(true, false)) {
            assertEquals(0, run(Way.SCAN, WizardKeys.BOX, toggleBox, on, otherBox, toggleBox).confirms)
            val brand = run(Way.BRAND, WizardKeys.BOX, toggleBox, on, otherBox, toggleBox)
            assertEquals(if (on) 1 else 0, brand.turnedOn)
        }
    }

    @Test fun discreteReceiver() {
        run(Way.SCAN, WizardKeys.BOX, discreteBox, on = false, toggleBox, discreteBox)
        run(Way.BRAND, WizardKeys.BOX, discreteBox, on = true, toggleBox, discreteBox)
        run(Way.BRAND, WizardKeys.BOX, discreteBox, on = false, toggleBox, discreteBox)
    }

    /** Gleiches Ein-Signal, andere übrige Tasten: erst die Bestätigung am eingeschalteten Gerät trennt sie. */
    @Test fun scanHitWithSiblingsFindsTheRightOne() {
        fun sibling(of: Map<String, IrSignal>, confirm: String) = of + (confirm to sig(99))
        for (fan in listOf(toggleFan, discreteFan, speedFan)) {
            val twin = sibling(fan, Keys.FAN_OSC)
            for (real in listOf(fan, twin)) {
                val user = run(Way.SCAN, WizardKeys.FAN, real, on = false, fan, twin)
                assertEquals("nach der Aus-Prüfung ist er aus", 1, user.turnedOn)
                assertEquals(if (real == fan) 1 else 2, user.confirms)
            }
        }
        for (box in listOf(toggleBox, discreteBox)) {
            val twin = sibling(box, Keys.CH_UP)
            for (real in listOf(box, twin)) assertEquals(1, run(Way.SCAN, WizardKeys.BOX, real, on = false, box, twin).turnedOn)
        }
        for (real in listOf(toggleBox, sibling(toggleBox, Keys.CH_UP))) {
            assertEquals(0, run(Way.SCAN, WizardKeys.BOX, real, on = true, toggleBox, sibling(toggleBox, Keys.CH_UP)).turnedOn)
        }
    }

    @Test fun everyShippedFanIsFound() = shipped(CodeDatabase.FAN, WizardKeys.FAN)

    @Test fun everyShippedReceiverIsFound() = shipped(CodeDatabase.BOX, WizardKeys.BOX)

    /** Mit den Tasten des Assistenten nicht zu unterscheiden: Testtaste und (falls vorhanden) Bestätigungstaste wirken auch am echten Gerät. */
    private fun sameAsTested(saved: Map<String, IrSignal>, real: Map<String, IrSignal>, keys: WizardKeys): Boolean {
        val tested = listOfNotNull(keys.test.first { it in saved }, keys.confirm.firstOrNull { it in saved })
        return tested.all { real.containsValue(saved.getValue(it)) }
    }

    /** Jeder mitgelieferte Code-Satz als echtes Gerät, über jede seiner Marken (an und aus) und den Suchlauf (aus). */
    private fun shipped(name: String, keys: WizardKeys) {
        CodeDatabase.open(ApplicationProvider.getApplicationContext<Context>(), stamp = 5, name = name).use { db ->
            val repo = CodeRepository(db, CodeRepository.KEY_DEVICE_SIBLING_KEYS)
            val failed = mutableListOf<String>()
            fun check(real: Map<String, IrSignal>, on: Boolean, label: String, start: (WizardMachine) -> Unit) {
                val m = WizardMachine(repo, keys).also(start)
                val end = HonestUser(m, keys, SimulatedDevice(real, on)).finish()
                when {
                    end !is WizardState.Save -> failed += "$label an=$on: $end"
                    end.keys != real && !sameAsTested(end.keys, real, keys) -> failed += "$label an=$on: falscher Code-Satz"
                }
            }
            repo.brands().forEach { brand ->
                repo.codeSetsForBrand(brand.id).forEach { id ->
                    for (on in listOf(true, false)) check(repo.keys(id), on, "${brand.name} $id") { it.pickBrand(brand.id) }
                }
            }
            repo.scanEntries().forEach { e -> check(repo.keys(e.codeSetId), false, "Suchlauf ${e.brandName} ${e.codeSetId}") { it.startScan() } }
            assertEquals(emptyList<String>(), failed)
        }
    }
}
