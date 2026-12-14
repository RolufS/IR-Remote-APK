package de.hotelremote.learn

import de.hotelremote.Keys
import de.hotelremote.data.RoomPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ADDRESS = 0x5441

internal fun code(command: Int, address: Int = ADDRESS) = LearnedCode.of(LearnFamily.NEC, address, command)

class LearnMachineTest {
    private fun LearnMachine.press(command: Int, address: Int = ADDRESS) = decoded(state.request, code(command, address))
    private val LearnMachine.key get() = (state.step as LearnStep.Listen).key
    private fun tv() = LearnMachine(RoomPage.TV).apply { start() }

    @Test fun tvOrder() {
        val m = tv()
        val asked = buildList {
            while (m.state.step is LearnStep.Listen) {
                add(m.key)
                m.skip()
            }
        }
        assertEquals(
            listOf(
                Keys.VOL_DOWN, Keys.VOL_UP, Keys.POWER, Keys.SOURCE, Keys.UP, Keys.DOWN, Keys.LEFT, Keys.RIGHT, Keys.OK,
                Keys.BACK, Keys.HOME, Keys.MENU, Keys.MUTE, Keys.CH_UP, Keys.CH_DOWN,
            ) + (1..9).map { "DIGIT_$it" } + "DIGIT_0",
            asked,
        )
        assertEquals("alles übersprungen: Liste", LearnStep.Pick(), m.state.step)
    }

    /** Jede angebotene Taste hat auf der Fernbedienung bzw. unter „Weitere Tasten“ einen Platz (keine doppelt). */
    @Test fun listsWithoutDuplicates() {
        for (page in listOf(RoomPage.TV, RoomPage.BOX, RoomPage.FAN)) {
            val keys = LearnKeys.order(page) + LearnKeys.more(page)
            assertEquals(keys.distinct(), keys)
            assertTrue(Keys.POWER in keys)
        }
        assertTrue(LearnKeys.order(RoomPage.AC).isEmpty())
    }

    @Test fun learnsKeysOneAfterAnotherAndRemembersTheRemote() {
        val m = tv()
        assertNull(m.state.known)
        m.press(0x15)
        assertEquals(LearnStep.Learned(Keys.VOL_DOWN, code(0x15)), m.state.step)
        assertEquals(Keys.VOL_UP, m.state.next)
        m.next()
        assertEquals(Keys.VOL_UP, m.key)
        assertEquals(KnownRemote(LearnFamily.NEC, ADDRESS), m.state.known)
        m.press(0x14)
        m.finish()
        assertEquals(LearnStep.Save, m.state.step)
        assertEquals(setOf(Keys.VOL_DOWN, Keys.VOL_UP), m.state.learned.keys)
    }

    @Test fun resultOfAnEarlierKeyIsIgnored() {
        val m = tv()
        val old = m.state.request
        m.skip()
        m.decoded(old, code(0x15))
        assertEquals(LearnStep.Listen(Keys.VOL_UP), m.state.step)
        assertTrue(m.state.learned.isEmpty())
    }

    /** Auch ein neuer Lernmodus darf das noch stehende Ergebnis des vorigen nicht übernehmen. */
    @Test fun requestsContinueAcrossMachines() {
        val first = tv()
        val second = LearnMachine(RoomPage.TV, lastRequest = first.state.request).apply { start() }
        second.decoded(first.state.request, code(0x15))
        assertTrue(second.state.learned.isEmpty())
    }

    /** Wer nach dem Wechsel noch einmal die alte Taste drückt, wird gefragt. */
    @Test fun sameCommandForAnotherKeyAsks() {
        val m = tv()
        m.press(0x15)
        m.next()
        m.press(0x15)
        assertEquals(LearnStep.Duplicate(Keys.VOL_UP, code(0x15), Keys.VOL_DOWN), m.state.step)
        assertEquals("nicht doppelt gespeichert", setOf(Keys.VOL_DOWN), m.state.learned.keys)
        m.again()
        assertEquals(Keys.VOL_UP, m.key)
        m.press(0x15)
        m.useDuplicate()
        assertEquals("umgehängt statt doppelt", mapOf(Keys.VOL_UP to code(0x15)), m.state.learned)
    }

    @Test fun sameCommandOfAnotherRemoteIsAnotherKey() {
        val m = tv()
        m.press(0x15)
        m.next()
        m.otherRemote()
        m.press(0x15, address = 0xBF40)
        assertEquals(LearnStep.Learned(Keys.VOL_UP, code(0x15, 0xBF40)), m.state.step)
        assertEquals(KnownRemote(LearnFamily.NEC, 0xBF40), m.state.known)
    }

    /** War schon der erste Code falsch, ist auch die Adresse falsch: wieder frei suchen. */
    @Test fun againAfterFirstKeyForgetsTheRemote() {
        val m = tv()
        m.press(0x15, address = 0x1234)
        m.again()
        assertEquals(Keys.VOL_DOWN, m.key)
        assertNull(m.state.known)
        assertTrue(m.state.learned.isEmpty())
    }

    @Test fun againLaterKeepsTheRemoteKnownBefore() {
        val m = tv()
        m.press(0x15)
        m.next()
        m.press(0x14)
        m.again()
        assertEquals(KnownRemote(LearnFamily.NEC, ADDRESS), m.state.known)
        assertEquals(setOf(Keys.VOL_DOWN), m.state.learned.keys)
    }

    @Test fun otherRemoteListensAgainWithoutAddress() {
        val m = tv()
        m.press(0x15)
        m.next()
        val request = m.state.request
        m.otherRemote()
        assertEquals(Keys.VOL_UP, m.key)
        assertNull(m.state.known)
        assertEquals("Decoder beginnt neu", request + 1, m.state.request)
        assertEquals("Gelerntes bleibt", setOf(Keys.VOL_DOWN), m.state.learned.keys)
    }

    @Test fun existingDeviceStartsWithTheListAndAsksOnlyMissingKeys() {
        val m = LearnMachine(RoomPage.TV, mapOf(Keys.VOL_DOWN to code(1).toSignal(), "X:Netflix" to code(2).toSignal()))
        m.start()
        assertEquals(LearnStep.Pick(), m.state.step)
        assertTrue("X:Netflix" in m.state.keys)
        m.pick(Keys.DIGIT_0)
        m.press(0x30)
        assertEquals("von vorn weiter, Vorhandenes übersprungen", Keys.VOL_UP, m.state.next)
    }

    @Test fun signalOfAnExistingKeyAsksButKeepsTheStoredKey() {
        val m = LearnMachine(RoomPage.TV, mapOf(Keys.VOL_DOWN to code(0x15).toSignal()))
        m.start()
        m.pick(Keys.VOL_UP)
        m.press(0x15)
        assertEquals(Keys.VOL_DOWN, (m.state.step as LearnStep.Duplicate).other)
        m.useDuplicate()
        assertEquals(setOf(Keys.VOL_UP), m.state.learned.keys)
        // Dieselbe Taste zu ersetzen ist kein Duplikat, ebenso Ein/Aus neben getrenntem Einschalten.
        m.pick(Keys.VOL_DOWN)
        m.press(0x16)
        assertEquals(LearnStep.Learned(Keys.VOL_DOWN, code(0x16)), m.state.step)
        val power = LearnMachine(RoomPage.TV, mapOf(Keys.POWER_ON to code(0x15).toSignal())).apply { start(); pick(Keys.POWER) }
        power.press(0x15)
        assertTrue(power.state.step is LearnStep.Learned)
    }

    @Test fun ownKeyNames() {
        val m = LearnMachine(RoomPage.TV, mapOf("X:Netflix" to code(1).toSignal()))
        assertNull(m.keyNamed("   "))
        assertEquals("X:Kino", m.keyNamed(" Kino "))
        assertEquals("X:Netflix", m.keyNamed("netflix"))
        m.pick("X:Kino")
        assertTrue("X:Kino" in m.state.keys)
    }

    @Test fun forgettingTheLastKeyLeavesNothingToSave() {
        val m = tv()
        m.press(0x15)
        m.finish()
        m.forget(Keys.VOL_DOWN)
        assertEquals(LearnStep.Pick(), m.state.step)
        assertNull(m.state.known)
        m.finish()
        assertEquals(LearnStep.Pick(), m.state.step)
    }

    @Test fun backLeadsOutWithoutLoops() {
        val m = tv()
        m.press(0x15)
        m.openList()
        assertTrue(m.back())
        assertEquals(Keys.VOL_DOWN, m.key)
        m.next()
        m.finish()
        assertTrue(m.back())
        assertFalse("Liste nach dem Speichern: verlassen", m.back())
        assertFalse(tv().back())
    }
}
