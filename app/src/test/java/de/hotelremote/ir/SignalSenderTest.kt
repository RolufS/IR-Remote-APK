package de.hotelremote.ir

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignalSenderTest {

    private class FakeTx(private val failWith: Throwable? = null, private val clock: () -> Long = { 0L }) : IrTransmitter {
        override val available = true
        val calls = mutableListOf<Pair<Int, List<Int>>>()
        val timesMs = mutableListOf<Long>()
        override fun transmit(freq: Int, pattern: IntArray) {
            calls += freq to pattern.toList()
            timesMs += clock()
            failWith?.let { throw it }
        }
    }

    private val nec = IrSignal(38000, listOf(9000, 4500, 560), repeat = listOf(9000, 2250, 560), periodMs = 108)
    private val rc5 = IrSignal(36000, listOf(889, 889, 1778), frameAlt = listOf(1778, 889, 889), periodMs = 114)

    private fun TestScope.sender(tx: IrTransmitter, errors: MutableList<Throwable> = mutableListOf()): SignalSender {
        val d = StandardTestDispatcher(testScheduler)
        return SignalSender(tx, CoroutineScope(d), d, testScheduler.timeSource) { errors += it }
    }

    @Test fun pressSendsFrame() = runTest {
        val tx = FakeTx()
        sender(tx).press(nec)
        runCurrent()
        assertEquals(listOf(38000 to nec.frame), tx.calls)
    }

    @Test fun rapidPressesAreSerializedAndToggleAlternates() = runTest {
        val tx = FakeTx()
        val s = sender(tx)
        repeat(3) { s.press(rc5) }
        runCurrent()
        assertEquals(listOf(rc5.frame, rc5.frameAlt, rc5.frame), tx.calls.map { it.second })
    }

    private fun FakeTx.times() = calls.indices.map { timesMs[it] }

    @Test fun holdWithRepeatBurstSendsRepeatsEveryPeriodRightAfterFrame() = runTest {
        val tx = FakeTx(clock = { currentTime })
        val job = sender(tx).hold(nec)
        runCurrent()
        advanceTimeBy(108 * 3 + 1)
        runCurrent()
        job.cancel()
        assertEquals(listOf(nec.frame, nec.repeat, nec.repeat, nec.repeat), tx.calls.map { it.second })
        assertEquals(listOf(0L, 108L, 216L, 324L), tx.times())
        val n = tx.calls.size
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(n, tx.calls.size)
    }

    @Test fun holdWithoutRepeatBurstWaitsHoldDelayThenEveryPeriod() = runTest {
        val tx = FakeTx(clock = { currentTime })
        val job = sender(tx).hold(rc5)
        runCurrent()
        advanceTimeBy(400 + 114 * 2 + 1)
        runCurrent()
        job.cancel()
        assertEquals(listOf(0L, 400L, 514L, 628L), tx.times())
    }

    @Test fun holdCancelledBeforeStartStillSendsFirstFrame() = runTest {
        val tx = FakeTx()
        val s = sender(tx)
        s.press(nec) // belegt die serielle Warteschlange
        val job = s.hold(rc5)
        job.cancel() // kurzer Tipp: Loslassen, bevor der Hold-Job lief
        runCurrent()
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(listOf(nec.frame, rc5.frame), tx.calls.map { it.second })
    }

    @Test fun holdRepeatsKeepToggle() = runTest {
        val tx = FakeTx()
        val s = sender(tx)
        s.press(rc5) // frame, next is frameAlt
        val job = s.hold(rc5)
        runCurrent()
        advanceTimeBy(400 + 114 * 2 + 1)
        runCurrent()
        job.cancel()
        assertEquals(listOf(rc5.frame) + List(4) { rc5.frameAlt }, tx.calls.map { it.second })
    }

    @Test fun transmitErrorIsReportedNotThrown() = runTest {
        val errors = mutableListOf<Throwable>()
        val bad = FakeTx(IllegalArgumentException("x"))
        val s = sender(bad, errors)
        s.press(nec)
        runCurrent()
        assertEquals(1, errors.size)
        s.press(nec)
        runCurrent()
        assertEquals(2, bad.calls.size)
    }

    @Test fun holdReportsTransmitErrorOncePerHold() = runTest {
        val errors = mutableListOf<Throwable>()
        val bad = FakeTx(UnsupportedOperationException("Kein Infrarot-Sender"))
        val s = sender(bad, errors)
        val job = s.hold(nec)
        runCurrent()
        advanceTimeBy(108 * 5 + 1)
        runCurrent()
        job.cancel()
        assertEquals(1, errors.size)
        // Neuer Haltevorgang: wieder höchstens eine Meldung.
        val again = s.hold(rc5)
        runCurrent()
        advanceTimeBy(400 + 114 * 3 + 1)
        runCurrent()
        again.cancel()
        assertEquals(2, errors.size)
    }

    @Test fun holdThenPressKeepSubmissionOrderWithSeparateDispatchers() = runTest {
        val tx = FakeTx()
        val s = SignalSender(tx, CoroutineScope(StandardTestDispatcher(testScheduler)),
            StandardTestDispatcher(testScheduler)) { }
        val job = s.hold(rc5)
        s.press(rc5)
        runCurrent()
        job.cancel()
        assertEquals(listOf(rc5.frame, rc5.frameAlt), tx.calls.map { it.second })
    }
}
