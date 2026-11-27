package de.hotelremote.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.Keys
import java.io.File
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CodeDatabaseTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val source: () -> InputStream =
        { javaClass.classLoader!!.getResourceAsStream("codes-fixture.db")!! }

    @Test fun copiesAssetOnFirstOpen() {
        CodeDatabase.open(ctx, stamp = 1, source = source).use { db ->
            assertTrue(File(ctx.noBackupFilesDir, "codes-1.db").exists())
            assertTrue(CodeRepository(db).meta().isNotEmpty())
        }
    }

    @Test fun newInstallStampRecopiesDatabase() {
        CodeDatabase.open(ctx, stamp = 1, source = source).close()
        CodeDatabase.open(ctx, stamp = 2, source = source).close()
        assertTrue(File(ctx.noBackupFilesDir, "codes-2.db").exists())
        assertFalse(File(ctx.noBackupFilesDir, "codes-1.db").exists())
    }

    @Test fun categoryCopiesLiveNextToEachOther() {
        for (name in listOf(CodeDatabase.TV, CodeDatabase.FAN, CodeDatabase.BOX)) {
            CodeDatabase.open(ctx, stamp = 1, name = name, source = source).close()
        }
        CodeDatabase.open(ctx, stamp = 2, name = CodeDatabase.FAN, source = source).close()
        val files = ctx.noBackupFilesDir.list()!!.toSet()
        assertTrue(files.containsAll(listOf("codes-1.db", "codes_fan-2.db", "codes_box-1.db")))
        assertFalse("codes_fan-1.db" in files)
    }

    @Test fun shippedFanAssetIsComplete() {
        checkShippedAsset(
            CodeDatabase.FAN,
            setOf(
                Keys.POWER, Keys.POWER_ON, Keys.POWER_OFF, Keys.FAN_SPEED, Keys.FAN_SPEED_UP, Keys.FAN_SPEED_DOWN,
                Keys.FAN_OSC, Keys.FAN_TIMER, Keys.FAN_TIMER_UP, Keys.FAN_TIMER_DOWN, Keys.FAN_MODE, Keys.FAN_SLEEP,
                Keys.FAN_LIGHT, Keys.FAN_SPEED_LOW, Keys.FAN_SPEED_MID, Keys.FAN_SPEED_HIGH,
            ),
            extras = false,
            firstBrand = "Dyson",
        )
    }

    @Test fun shippedBoxAssetIsComplete() {
        checkShippedAsset(
            CodeDatabase.BOX,
            setOf(
                Keys.POWER, Keys.POWER_ON, Keys.POWER_OFF, Keys.MUTE, Keys.VOL_UP, Keys.VOL_DOWN, Keys.CH_UP,
                Keys.CH_DOWN, Keys.SOURCE, Keys.MENU, Keys.HOME, Keys.OK, Keys.UP, Keys.DOWN, Keys.LEFT, Keys.RIGHT,
                Keys.BACK, Keys.EXIT, Keys.INFO, Keys.LIST, Keys.PRE_CH, Keys.RED, Keys.GREEN, Keys.YELLOW, Keys.BLUE,
                Keys.GUIDE, Keys.PLAY, Keys.PAUSE, Keys.PLAY_PAUSE, Keys.STOP, Keys.REC, Keys.REWIND, Keys.FORWARD,
                Keys.FAV, Keys.TEXT, Keys.AUDIO, Keys.SUBTITLE,
            ) + (0..9).map { "DIGIT_$it" },
            extras = true,
            firstBrand = "Xfinity (Comcast)",
        )
    }

    /**
     * Alle Code-Sätze lesbar und einschaltbar (POWER, POWER_ON oder POWER_OFF mit fester Stufe).
     * Die Tastennamen der Datenbank sind genau [known] (plus Extras), damit `Keys` und
     * tools/irdata/keys.py dieselben Namen benutzen. Suchlauf mit einer Einschalt-Taste.
     */
    private fun checkShippedAsset(name: String, known: Set<String>, extras: Boolean, firstBrand: String) {
        CodeDatabase.open(ctx, stamp = 7, name = name).use { db ->
            val repo = CodeRepository(db)
            assertEquals("d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d", repo.meta()["flipper_commit"])
            val brands = repo.brands()
            assertEquals(repo.meta().getValue("brands").toInt(), brands.size)
            assertEquals(firstBrand, brands.first().name)
            val sets = brands.flatMap { repo.codeSetsForBrand(it.id) }.toSet()
            assertEquals(repo.meta().getValue("code_sets").toInt(), sets.size)
            val seen = mutableSetOf<String>()
            for (id in sets) {
                val keys = repo.keys(id)
                val offWithSpeed = Keys.POWER_OFF in keys && Keys.FAN_ABSOLUTE_SPEEDS.any { it in keys }
                assertTrue("$name/$id ohne Power", Keys.POWER in keys || Keys.POWER_ON in keys || offWithSpeed)
                seen += keys.keys.filterNot { Keys.isExtra(it) }
                for ((key, signal) in keys) {
                    assertTrue("$name/$id: $key", key in known || (extras && Keys.isExtra(key)))
                    assertTrue("$name/$id: $key", signal.frame.isNotEmpty() && signal.freq > 0)
                }
                assertTrue(repo.inputVariants(id, repo.topBrand(id)!!).isEmpty())
            }
            assertEquals(known, seen)
            val scan = repo.scanEntries()
            assertTrue(scan.isNotEmpty())
            for (entry in scan) {
                val keys = repo.keys(entry.codeSetId)
                val onKeys = listOf(Keys.POWER, Keys.POWER_ON) + Keys.FAN_ABSOLUTE_SPEEDS
                assertTrue(onKeys.any { entry.signal == keys[it] })
            }
        }
    }
}
