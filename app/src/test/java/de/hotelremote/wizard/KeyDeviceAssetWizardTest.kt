package de.hotelremote.wizard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.data.CodeDatabase
import de.hotelremote.data.CodeRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Der Assistent mit den mitgelieferten Datenbanken für Ventilatoren und Receiver. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyDeviceAssetWizardTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun fanAssetFitsTheFanWizard() = check(CodeDatabase.FAN, WizardKeys.FAN)

    @Test fun boxAssetFitsTheBoxWizard() = check(CodeDatabase.BOX, WizardKeys.BOX)

    private fun check(name: String, device: WizardKeys) {
        CodeDatabase.open(ctx, stamp = 3, name = name).use { db ->
            val repo = CodeRepository(db, CodeRepository.KEY_DEVICE_SIBLING_KEYS)
            val scan = repo.scanEntries()
            scan.forEach { entry ->
                val keys = repo.keys(entry.codeSetId)
                // Testtaste der Markenwahl = Signal des Suchlaufs.
                assertEquals(entry.signal, keys.getValue(device.test.first { it in keys }))
                val m = WizardMachine(repo, device)
                m.startScan(entry.position)
                m.stopScan()
                val verify = m.state as WizardState.ScanVerify
                assertEquals("Kandidat prüfbar: ${entry.brandName}", 0, verify.index)
                // Geschwister: andere Code-Sätze, deren Ein/Aus bzw. Stufe das Suchlauf-Signal ist.
                repo.powerSiblings(entry.codeSetId).forEach { sibling ->
                    assertTrue(repo.keys(sibling).filterKeys { it in CodeRepository.KEY_DEVICE_SIBLING_KEYS }.containsValue(entry.signal))
                }
            }
            repo.brands().forEach { brand ->
                val m = WizardMachine(repo, device)
                m.pickBrand(brand.id)
                // Jede Marke hat mindestens einen testbaren Code-Satz.
                assertTrue(brand.name, m.state is WizardState.TestCode)
            }
        }
    }
}
