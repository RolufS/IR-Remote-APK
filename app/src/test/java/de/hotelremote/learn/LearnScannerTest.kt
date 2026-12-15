package de.hotelremote.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnScannerTest {
    private val camera = FakeLineCamera()
    private val scanner = LearnScanner(camera)
    private val live get() = scanner.live.value
    private fun decoded() = live.state.result is LearnResult.Decoded

    @Test fun decodesAndStartsOverForTheNextKey() {
        scanner.listen(1, null)
        scanner.open()
        camera.press(code(0x15)) { decoded() }
        assertEquals(LearnResult.Decoded(code(0x15)), live.state.result)
        scanner.listen(2, code(0x15).remote)
        assertEquals("sofort leer, nicht das alte Ergebnis", LearnResult.Collecting, live.state.result)
        assertEquals(2, live.request)
        camera.press(code(0x2E)) { decoded() }
        assertEquals(LearnResult.Decoded(code(0x2E)), live.state.result)
    }

    @Test fun openAndCloseAreIdempotent() {
        scanner.close()
        scanner.open()
        scanner.open()
        assertEquals(1, camera.opened)
        scanner.close()
        scanner.close()
        assertEquals(1, camera.closed)
    }

    /** Bilder und Fehler einer geschlossenen Kamera zählen nicht mehr. */
    @Test fun lateFramesOfAClosedSessionAreIgnored() {
        scanner.listen(1, null)
        scanner.open()
        val old = camera.listener!!
        scanner.close()
        scanner.open()
        var pressed = 0
        camera.press(code(0x15), to = old) { pressed++ == 8 }
        old.onProblem(CameraProblem.FAILED)
        assertEquals(LearnLive(1), live)
    }

    @Test fun problemStaysUntilRetry() {
        scanner.listen(1, null)
        scanner.open()
        val old = camera.listener!!
        old.onProblem(CameraProblem.IN_USE)
        assertEquals(CameraProblem.IN_USE, live.problem)
        scanner.listen(2, null)
        assertEquals(CameraProblem.IN_USE, live.problem)
        scanner.retry()
        assertEquals(null, live.problem)
        assertEquals(2, camera.opened)
        old.onProblem(CameraProblem.FAILED)
        assertEquals(null, live.problem)
        assertTrue(camera.isOpen)
        scanner.close()
        assertFalse(camera.isOpen)
    }
}
