package de.hotelremote.data

import de.hotelremote.Keys
import de.hotelremote.ir.IrSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Receiver und Ventilator im Raum: Migration, Speichern, Titel und Reihenfolge der Seiten. */
class SavedKeyDeviceTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(): File = File(tmp.root, "remotes.json")

    private fun sig(n: Int) = IrSignal(freq = 38000, frame = listOf(9000, 4500, n), periodMs = 108)

    private val box = SavedKeyDevice("Xfinity", "Code 2", mapOf(Keys.POWER to sig(1), Keys.GUIDE to sig(2), "X:DVR" to sig(3)))
    private val fan = SavedKeyDevice("Dyson", "Code 1", mapOf(Keys.POWER to sig(4), Keys.FAN_OSC to sig(5)))

    /** remotes.json wie von Version 1.8.0 geschrieben: Raum mit TV und Klimaanlage, Klima-Seite gemerkt. */
    private val json180 = """[{"id":"a","name":"Zimmer 12","brand":"Samsung","codeLabel":"Code 3",""" +
        """"keys":{"POWER":{"freq":38000,"frame":[9000,4500,560],"periodMs":108}},"lastUsed":100,""" +
        """"ac":{"brand":"Acme","deviceLabel":"AC-1","minTemp":16.0,"maxTemp":30.0,"precision":1.0,""" +
        """"modes":["cool"],"fanModes":["auto"],"commands":"","state":{"power":true,"mode":"cool","temp":22.0,"fan":"auto"}},""" +
        """"lastPage":"AC"},{"id":"k","lastUsed":50,"ac":{"brand":"Acme","deviceLabel":"AC-2","minTemp":16.0,""" +
        """"maxTemp":30.0,"precision":1.0,"modes":["cool"],"fanModes":["auto"],"commands":"",""" +
        """"state":{"power":false,"mode":"cool","temp":24.0,"fan":"auto"}}}]"""

    @Test fun file180WithAcIsReadable() {
        file().writeText(json180)
        val (a, k) = RemoteStore(file()).all()
        assertEquals("Zimmer 12", a.title)
        assertEquals(setOf(Keys.POWER), a.keys.keys)
        assertEquals("AC-1", a.ac?.deviceLabel)
        assertEquals(RoomPage.AC, a.lastPage)
        assertNull(a.box)
        assertNull(a.fan)
        assertEquals(listOf(RoomPage.TV, RoomPage.AC), a.devices)
        assertEquals(RoomPage.AC, a.shownPage)
        assertEquals("Acme · AC-2", k.title)
        assertEquals(listOf(RoomPage.AC), k.devices)
        assertEquals(RoomPage.AC, k.shownPage)
    }

    @Test fun roundTripWithBoxAndFan() {
        val store = RemoteStore(file())
        val room = SavedRemote(id = "a", lastUsed = 1, box = box, fan = fan, lastPage = RoomPage.FAN)
        store.add(room)
        assertEquals(room, RemoteStore(file()).all().single())
    }

    @Test fun setAndRemoveBoxAndFan() {
        val store = RemoteStore(file())
        store.add(SavedRemote(id = "a", brand = "LG", codeLabel = "Code 1", keys = mapOf(Keys.POWER to sig(9)), lastUsed = 1))
        store.setBox("a", box)
        store.setFan("a", fan)
        store.setBox("unbekannt", box)
        val r = RemoteStore(file()).all().single()
        assertEquals(box, r.box)
        assertEquals(fan, r.fan)
        assertEquals(setOf(Keys.POWER), r.keys.keys)
        store.setBox("a", null)
        assertNull(store.all().single().box)
        assertEquals(fan, store.all().single().fan)
        store.setFan("a", null)
        assertNull(store.all().single().fan)
        assertTrue(store.all().single().hasTv)
    }

    @Test fun titleFallsBackTvBoxAcFan() {
        val tv = SavedRemote(id = "a", brand = "LG", codeLabel = "Code 1", keys = mapOf(Keys.POWER to sig(1)), lastUsed = 1)
        val all = tv.copy(box = box, ac = testAc(), fan = fan)
        assertEquals("LG · Code 1", all.title)
        val noTv = all.copy(brand = "", codeLabel = "", keys = emptyMap())
        assertEquals("Xfinity · Code 2", noTv.title)
        assertEquals("Acme · AC-1", noTv.copy(box = null).title)
        assertEquals("Dyson · Code 1", noTv.copy(box = null, ac = null).title)
        assertEquals("Flur", noTv.copy(name = "Flur").title)
    }

    @Test fun devicesInFixedOrderAndShownPage() {
        val tv = SavedRemote(id = "a", brand = "LG", codeLabel = "Code 1", keys = mapOf(Keys.POWER to sig(1)), lastUsed = 1)
        val all = tv.copy(fan = fan, ac = testAc(), box = box)
        assertEquals(listOf(RoomPage.TV, RoomPage.BOX, RoomPage.AC, RoomPage.FAN), all.devices)
        assertEquals(RoomPage.TV, all.shownPage)
        assertEquals(RoomPage.FAN, all.copy(lastPage = RoomPage.FAN).shownPage)
        val fanOnly = SavedRemote(id = "f", lastUsed = 1, fan = fan, lastPage = RoomPage.AC)
        assertEquals(listOf(RoomPage.FAN), fanOnly.devices)
        assertEquals("gemerkte Seite ohne Gerät: erstes Gerät", RoomPage.FAN, fanOnly.shownPage)
        assertEquals(box.keys, all.keysOf(RoomPage.BOX))
        assertEquals(fan.keys, all.keysOf(RoomPage.FAN))
        assertEquals(tv.keys, all.keysOf(RoomPage.TV))
        assertTrue(all.keysOf(RoomPage.AC).isEmpty())
    }
}
