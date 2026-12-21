package de.hotelremote.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider

/** Klimaanlage Daikin FTV20AXV14 aus der ausgelieferten Datenbank (Ein/Aus ist dort nur ein Umschalt-Bit). */
internal fun toggleAc(power: Boolean): SavedAc =
    AcCodeDatabase.open(ApplicationProvider.getApplicationContext<Context>(), stamp = 5).use { db ->
        val d = db.brands().first { it.name == "Daikin" }.let { db.devices(it.id) }.single { it.source == "1102.json" }
        SavedAc(
            brand = d.brandName, deviceLabel = d.models.first(), minTemp = d.minTemp, maxTemp = d.maxTemp, precision = d.precision,
            modes = d.modes, fanModes = d.fanModes, commands = SavedAc.encodeCommands(d.commands),
            state = AcState(power, "cool", 24.0, "auto", "on"),
        )
    }

/** Trägt das gesendete Signal das Ein/Aus-Bit? */
internal fun toggles(frame: List<Int>): Boolean = AcTelegram.togglesPower(frame.toIntArray())
