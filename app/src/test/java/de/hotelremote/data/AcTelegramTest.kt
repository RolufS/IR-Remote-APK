package de.hotelremote.data

import org.junit.Assert.assertFalse
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import de.hotelremote.wizard.AcWizardState
import de.hotelremote.wizard.AcWizardMachine
import de.hotelremote.ui.AcController
import de.hotelremote.ir.IrSignal
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.ui.AcAction
import de.hotelremote.ui.AcRules
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Berechneter Swing und Ein/Aus-Bit, geprüft an den echten Aufnahmen der ausgelieferten Datenbank. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AcTelegramTest {
    private val db = AcCodeDatabase.open(ApplicationProvider.getApplicationContext<Context>(), stamp = 4)
    private val devices by lazy { db.brands().flatMap { db.devices(it.id) } }

    @After fun tearDown() = db.close()

    private fun device(source: String) = devices.single { source in it.source.split(",") }

    /** Bits aller Pausen; die Zeiten selbst schwanken zwischen zwei Aufnahmen. */
    private fun IntArray.bits() = filterIndexed { i, _ -> i % 2 == 1 }.map { if (it > 2_500) 2 else if (it > 850) 1 else 0 }

    /**
     * Code-Sätze mit Aufnahmen beider Stellungen: aus der einen berechnet ergibt sich Byte für Byte die andere.
     * Verglichen wird der Block mit der Swing-Stelle. Beim kurzen Format steht die Uhrzeit im Signal; verglichen werden dort nur Paare aus derselben Minute.
     */
    @Test fun matchesRecordedPairs() {
        val sets = listOf(
            Triple("5120.json", "on", "off") to 340,
            Triple("5123.json", "vertical", "off") to 440,
            Triple("5124.json", "swing", "off") to 750,
            Triple("5127.json", "swing", "static") to 80,
        )
        for ((names, atLeast) in sets) {
            val (source, on, off) = names
            val codes = device(source).codes
            var equal = 0
            for (path in codes.paths.filter { "/$off/" in it }) {
                val offPulses = codes.pulses(path)!!
                val onPulses = codes.pulses(path.replace("/$off/", "/$on/")) ?: continue
                if (AcTelegram.swing(offPulses) != AcTelegram.OFF || AcTelegram.swing(onPulses) != AcTelegram.ON) continue
                val there = AcTelegram.bytes(AcTelegram.withSwing(offPulses, AcTelegram.ON)!!) == AcTelegram.bytes(onPulses)
                val back = AcTelegram.bytes(AcTelegram.withSwing(onPulses, AcTelegram.OFF)!!) == AcTelegram.bytes(offPulses)
                assertEquals("$source $path", there, back)
                if (there) equal++
            }
            assertTrue("$source: nur $equal Paare gleich", equal >= atLeast)
        }
    }

    /** Daikin FTV20AXV14: aufgezeichnet ist nur „an“; „aus“ ändert das Swing-Bit und die Prüfsumme, sonst nichts. */
    @Test fun daikinFtvGetsSwing() {
        val d = device("1102.json")
        val codes = d.codes
        assertEquals(listOf("on", "off"), codes.swings("cool", "auto"))
        val raw = codes.pulses("cool/auto/24")!!
        assertEquals(raw.toList(), codes.signalFor(true, "cool", "auto", "on", 24.0)!!.frame)
        val off = codes.signalFor(true, "cool", "auto", "off", 24.0)!!.frame
        // Letztes Byte 07 -> F6: Bit 0 aus, Prüfsumme 0 -> F.
        val changed = raw.bits().indices.filter { raw.bits()[it] != off.toIntArray().bits()[it] }
        assertEquals(5, changed.size)
        assertEquals("off", AcTelegram.swing(off.toIntArray()))
        assertEquals(codes.pulses("off")!!.toList(), codes.signalFor(false, "cool", "auto", "off", 24.0)!!.frame)
    }

    /** Ein vor 1.12.0 gespeicherter Raum hat keine Swing-Stellung: er sendet weiter wie bisher und kann umschalten. */
    @Test fun roomsSavedBeforeKeepTheirSignal() {
        val d = device("1102.json")
        val old = AcState(true, "cool", 24.0, "auto")
        val now = AcRules.normalize(d.codes, old)
        assertEquals(old.copy(swing = "on"), now)
        assertEquals(old.copy(swing = "off"), AcRules.apply(d.codes, old, AcAction.CycleSwing))
        assertEquals(d.codes.pulses("cool/auto/24")!!.toList(), d.codes.signalFor(true, now.mode, now.fan, now.swing, now.temp)!!.frame)
    }

    /** Jeder angebotene Zustand aller betroffenen Geräte ist sendbar und trägt die gewählte Stellung. */
    @Test fun everyOfferedStateCanBeSent() {
        val computed = devices.filter { it.swingModes.isEmpty() && it.codes.hasSwing }
        assertEquals(COMPUTED, computed.size)
        for (d in computed) {
            val codes = d.codes
            for (mode in codes.modes()) for (fan in codes.fans(mode)) {
                val swings = codes.swings(mode, fan)
                // Mit der ersten Stellung bleibt jede bisherige Temperatur wählbar.
                val all = codes.paths.count { it.startsWith("$mode/$fan/") }
                assertEquals("${d.source} $mode/$fan", all, codes.temps(mode, fan, swings.first()).size)
                for (swing in swings) for (t in codes.temps(mode, fan, swing)) {
                    val signal = codes.signalFor(true, mode, fan, swing, t)
                    assertNotNull(signal)
                    val sent = AcTelegram.swing(signal!!.frame.toIntArray())
                    // Fehlerhafte Aufnahmen gehen wie bisher unverändert hinaus, aber nur als aufgezeichnete Stellung.
                    if (sent != null || swing != swings.first()) assertEquals("${d.source} $mode/$fan/$t", swing, sent)
                }
            }
            assertTrue(d.source, codes.modes().any { m -> codes.fans(m).any { codes.swings(m, it).size == 2 } })
        }
    }

    /** Daikin FTV20AXV14: Einschalten trägt das Ein/Aus-Bit wie „Aus“, jede weitere Änderung nicht. */
    @Test fun turningOnCarriesThePowerBit() {
        val codes = device("1102.json").codes
        assertTrue(codes.togglesPower)
        val running = codes.signalFor(true, "cool", "auto", "on", 24.0)!!.frame.toIntArray()
        val turnOn = codes.signalFor(true, "cool", "auto", "on", 24.0, turnOn = true)!!.frame.toIntArray()
        assertEquals(listOf(0x16, 0x12, 0x35, 0x12, 0x54, 0x23, 0x24, 0x07), AcTelegram.bytes(running))
        assertEquals(listOf(0x16, 0x12, 0x35, 0x12, 0x54, 0x23, 0x24, 0x8F), AcTelegram.bytes(turnOn))
        assertEquals(running.toList(), AcTelegram.withPowerToggle(turnOn, false)!!.toList())
    }

    /** Alle Code-Sätze des kurzen Formats schalten um; bei allen anderen ändert `turnOn` nichts. */
    @Test fun powerBitOnlyInTheShortFormat() {
        val toggling = devices.filter { it.codes.togglesPower }
        assertEquals(
            setOf("1161.json", "5122.json", "5127.json", "1102.json", "1115.json", "2820.json", "2140.json"),
            toggling.map { it.source }.toSet(),
        )
        for (d in devices) {
            val c = d.codes
            val mode = c.modes().first()
            val fan = c.fans(mode).first()
            val swing = c.swings(mode, fan).firstOrNull()
            val t = c.temps(mode, fan, swing).first()
            val on = c.signalFor(true, mode, fan, swing, t, turnOn = true)!!
            val running = c.signalFor(true, mode, fan, swing, t)!!
            assertEquals(d.source, d in toggling, AcTelegram.togglesPower(on.frame.toIntArray()))
            assertEquals(d.source, d in toggling, on != running)
        }
    }

    @Test fun otherFormatsStayWithoutSwing() {
        assertNull(AcTelegram.swing(intArrayOf(500, 1000, 500)))
        assertNull(AcTelegram.withSwing(intArrayOf(), AcTelegram.ON))
        val raw = device("1102.json").codes.pulses("cool/auto/24")!!
        // Ein gekipptes Bit: die Prüfsumme stimmt nicht mehr, also nichts umschreiben.
        val broken = raw.copyOf().also { p -> p[21] = if (p[21] > 850) 400 else 1000 }
        assertNull(AcTelegram.swing(broken))
        assertNull(AcTelegram.withSwing(broken, AcTelegram.OFF))
        assertArrayEquals(raw, AcTelegram.withSwing(raw, AcTelegram.ON))
    }

    private companion object {
        const val COMPUTED = 20
    }

    /** In der App: Einschalten mit Bit, danach ohne; „Anzeige verkehrt?“ kehrt nur die Anzeige um. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun controllerTogglesAndCorrects() = runTest {
        var ac = toggleAc(power = false)
        val sent = mutableListOf<IrSignal>()
        val c = AcController(backgroundScope, { sent += it }, { _, s, _ -> ac = ac.copy(state = s) })
        assertTrue(c.view(ac)!!.togglesPower)
        c.perform("r1", ac, AcAction.Power)
        c.perform("r1", ac, AcAction.Cooler)
        advanceTimeBy(301)
        assertEquals(listOf(true, false), sent.map { toggles(it.frame) })
        c.perform("r1", ac, AcAction.CorrectPower)
        advanceTimeBy(1000)
        assertFalse(ac.state.power)
        assertEquals(2, sent.size)
        c.perform("r1", ac, AcAction.Power)
        assertTrue(toggles(sent.last().frame))
    }

    /** Im Assistenten schaltet der Test die Anlage wirklich ein; „Aus“ zur Bestätigung entfällt, weil es nur umschaltet. */
    @Test fun wizardTurnsOnAndSkipsOffStep() {
        val m = AcWizardMachine(db)
        m.pickBrand(db.brands().single { it.name == "Daikin" }.id)
        while ((m.state as AcWizardState.TestCode).deviceId != device("1102.json").id) m.answer(false)
        val test = m.state
        assertTrue(toggles(m.testSignal()!!.frame))
        m.answer(true)
        val saved = (m.state as AcWizardState.Save).ac
        assertEquals("FTV20AXV14", saved.deviceLabel)
        assertTrue(saved.state.power)
        m.back()
        assertEquals(test, m.state)
    }
}
