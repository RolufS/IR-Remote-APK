package de.hotelremote

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Prüft das Manifest direkt als XML: was Google Play daraus liest (Gerätefilter, Berechtigungen). */
class ManifestTest {
    private val android = "http://schemas.android.com/apk/res/android"
    private val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))

    private fun elements(tag: String): List<Element> =
        doc.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    /** Play bietet die App nur Handys mit Infrarot-Sender an. */
    @Test fun consumerIrRequired() {
        val ir = elements("uses-feature").single { it.getAttributeNS(android, "name") == "android.hardware.consumerir" }
        assertEquals("true", ir.getAttributeNS(android, "required"))
    }

    /** Neu sind nur INTERNET (optionale Außentemperatur, Standard aus) und CAMERA (nur Lernmodus). */
    @Test fun onlyInternetAndCameraAdded() {
        assertEquals(
            setOf(
                "android.permission.TRANSMIT_IR",
                "android.permission.SCHEDULE_EXACT_ALARM",
                "android.permission.POST_NOTIFICATIONS",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.VIBRATE",
                "android.permission.INTERNET",
                "android.permission.CAMERA",
            ),
            elements("uses-permission").map { it.getAttributeNS(android, "name") }.toSet(),
        )
    }

    /** CAMERA setzt sonst stillschweigend eine Kamera voraus, und Play blendete Geräte ohne aus. */
    @Test fun camerasAreOptional() {
        val required = elements("uses-feature").associate { it.getAttributeNS(android, "name") to it.getAttributeNS(android, "required") }
        for (feature in listOf("", ".front", ".autofocus")) assertEquals("false", required["android.hardware.camera$feature"])
    }

    /** Die Receiver der Klima-Automatik sind nur für die eigenen PendingIntents. */
    @Test fun acAutoReceiverNotExported() {
        val receiver = elements("receiver").single { it.getAttributeNS(android, "name") == ".acauto.AcAutoReceiver" }
        assertEquals("false", receiver.getAttributeNS(android, "exported"))
    }
}
