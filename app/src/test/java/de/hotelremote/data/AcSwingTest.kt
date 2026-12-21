package de.hotelremote.data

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

/** Berechneter Swing, geprüft an den echten Aufnahmen der ausgelieferten Datenbank. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AcSwingTest {
    private val db = AcCodeDatabase.open(ApplicationProvider.getApplicationContext<Context>(), stamp = 4)
    private val devices by lazy { db.brands().flatMap { db.devices(it.id) } }

    @After fun tearDown() = db.close()

    private fun device(source: String) = devices.single { source in it.source.split(",") }

    /** Bits aller Pausen; die Zeiten selbst schwanken zwischen zwei Aufnahmen. */
    private fun IntArray.bits() = filterIndexed { i, _ -> i % 2 == 1 }.map { if (it > 2_500) 2 else if (it > 850) 1 else 0 }

    /**
     * Code-Sätze mit Aufnahmen beider Stellungen: aus der einen berechnet ergibt sich Bit für Bit die andere.
     * Verglichen wird der letzte Block (davor steht z. B. die Uhrzeit). Beim kurzen Format steht die Uhrzeit im Signal; verglichen werden dort nur Paare aus derselben Minute.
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
                if (AcSwing.of(offPulses) != AcSwing.OFF || AcSwing.of(onPulses) != AcSwing.ON) continue
                val there = AcSwing.with(offPulses, AcSwing.ON)!!.bits().takeLast(LAST_BLOCK) == onPulses.bits().takeLast(LAST_BLOCK)
                val back = AcSwing.with(onPulses, AcSwing.OFF)!!.bits().takeLast(LAST_BLOCK) == offPulses.bits().takeLast(LAST_BLOCK)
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
        assertEquals("off", AcSwing.of(off.toIntArray()))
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
                    val sent = AcSwing.of(signal!!.frame.toIntArray())
                    // Fehlerhafte Aufnahmen gehen wie bisher unverändert hinaus, aber nur als aufgezeichnete Stellung.
                    if (sent != null || swing != swings.first()) assertEquals("${d.source} $mode/$fan/$t", swing, sent)
                }
            }
            assertTrue(d.source, codes.modes().any { m -> codes.fans(m).any { codes.swings(m, it).size == 2 } })
        }
    }

    @Test fun otherFormatsStayWithoutSwing() {
        assertNull(AcSwing.of(intArrayOf(500, 1000, 500)))
        assertNull(AcSwing.with(intArrayOf(), AcSwing.ON))
        val raw = device("1102.json").codes.pulses("cool/auto/24")!!
        // Ein gekipptes Bit: die Prüfsumme stimmt nicht mehr, also nichts umschreiben.
        val broken = raw.copyOf().also { p -> p[21] = if (p[21] > 850) 400 else 1000 }
        assertNull(AcSwing.of(broken))
        assertNull(AcSwing.with(broken, AcSwing.OFF))
        assertArrayEquals(raw, AcSwing.with(raw, AcSwing.ON))
    }

    private companion object {
        const val COMPUTED = 17

        /** Bits des letzten Blocks im langen Format (deckt das kurze ganz ab). */
        const val LAST_BLOCK = 152
    }
}
