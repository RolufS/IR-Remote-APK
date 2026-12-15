package de.hotelremote.learn

import android.Manifest
import android.app.Application
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.StreamConfigurationMapBuilder
import java.util.Collections

/** Auswahl der Kamera sowie Öffnen und Schließen gegen Robolectrics Camera2 (liefert keine Bilder). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Camera2LineCameraTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val manager = shadowOf(app.getSystemService(CameraManager::class.java))
    private val problems: MutableList<CameraProblem> = Collections.synchronizedList(mutableListOf())
    private val camera = Camera2LineCamera(app)
    private val listener = object : LineCamera.Listener {
        override fun onRows(timestampNs: Long, rowTimeNs: Double, rows: FloatArray) = Unit
        override fun onProblem(problem: CameraProblem) {
            problems += problem
        }
    }

    /** Werte der Frontkamera des Redmi Note 13 Pro. */
    private fun front(change: (CameraCharacteristics) -> Unit = {}): CameraCharacteristics {
        val c = ShadowCameraCharacteristics.newCameraCharacteristics()
        change(c)
        fun <T> default(key: CameraCharacteristics.Key<T>, value: Any) {
            if (c.get(key) == null) c[key] = value
        }
        default(CameraCharacteristics.LENS_FACING, CameraMetadata.LENS_FACING_FRONT)
        default(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES, intArrayOf(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR))
        default(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE, Range(72_000L, 294_903_000L))
        default(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE, Range(50, 801))
        default(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, Rect(0, 0, 2304, 1728))
        default(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP, sizes(Size(2304, 1728), Size(1920, 1440), Size(1920, 1080), Size(640, 480)))
        return c
    }

    private fun sizes(vararg list: Size) = StreamConfigurationMapBuilder.newBuilder()
        .apply { list.forEach { addOutputSize(ImageFormat.YUV_420_888, it) } }.build()

    private operator fun <T> CameraCharacteristics.set(key: CameraCharacteristics.Key<T>, value: Any) = shadowOf(this).set(key, value)

    private fun setup(change: (CameraCharacteristics) -> Unit = {}) = cameraSetup("1", front(change))

    private fun cameraThreads() = Thread.getAllStackTraces().keys.count { it.name == "learn-camera" && it.isAlive }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) {
            check(System.nanoTime() < end) { what }
            Thread.sleep(10)
        }
    }

    @After fun tearDown() {
        camera.close()
        waitFor("Kamera-Thread läuft weiter") { cameraThreads() == 0 }
    }

    @Test fun picksLargeFourByThreeAndShortExposure() {
        val s = setup()!!
        assertEquals(Size(1920, 1440), s.size)
        assertEquals(300_000L, s.exposureNs)
        assertEquals(801, s.sensitivity)
        assertEquals(1728, s.active.height())
        assertTrue(s.fixedFocus)
        assertEquals("höchste analoge Empfindlichkeit", 640, setup { it[CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY] = 640 }!!.sensitivity)
        assertEquals("ohne 4:3 das Höchste", Size(1920, 1080), setup {
            it[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] = sizes(Size(1280, 720), Size(1920, 1080))
        }!!.size)
        assertEquals(400_000L, setup { it[CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE] = Range(400_000L, 1_000_000L) }!!.exposureNs)
    }

    /** Ohne Objektivkorrektur gelten die Maße vor der Korrektur für den Ausschnitt. */
    @Test fun cropSpaceWithoutDistortionCorrection() {
        val pre = Rect(0, 0, 2320, 1740)
        assertEquals(Size(2304, 1728), setup { it[CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE] = pre }!!.cropSpace)
        val s = setup {
            it[CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE] = pre
            it[CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES] = intArrayOf(0, 1)
        }!!
        assertEquals(Size(2320, 1740), s.cropSpace)
        assertTrue(s.correctable)
    }

    @Test fun requestKeepsRowsSharpAndUntouched() {
        fun values(change: (CameraCharacteristics) -> Unit = {}) = lineRequest(setup(change)!!).associate { it.key as CaptureRequest.Key<*> to it.value as Any }
        val v = values()
        assertEquals(CameraMetadata.CONTROL_AE_MODE_OFF, v[CaptureRequest.CONTROL_AE_MODE])
        assertEquals(300_000L, v[CaptureRequest.SENSOR_EXPOSURE_TIME])
        assertEquals(801, v[CaptureRequest.SENSOR_SENSITIVITY])
        assertEquals("rund 30 Bilder/s", 33_333_333L, v[CaptureRequest.SENSOR_FRAME_DURATION])
        assertEquals(CameraMetadata.NOISE_REDUCTION_MODE_OFF, v[CaptureRequest.NOISE_REDUCTION_MODE])
        assertEquals(CameraMetadata.EDGE_MODE_OFF, v[CaptureRequest.EDGE_MODE])
        assertNull("Fixfokus", v[CaptureRequest.LENS_FOCUS_DISTANCE])
        assertNull(v[CaptureRequest.DISTORTION_CORRECTION_MODE])
        val more = values {
            it[CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE] = 10f
            it[CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES] = intArrayOf(0, 1)
        }
        assertEquals(CameraMetadata.CONTROL_AF_MODE_OFF, more[CaptureRequest.CONTROL_AF_MODE])
        assertEquals("unendlich", 0f, more[CaptureRequest.LENS_FOCUS_DISTANCE])
        assertEquals(CameraMetadata.DISTORTION_CORRECTION_MODE_OFF, more[CaptureRequest.DISTORTION_CORRECTION_MODE])
    }

    @Test fun unsuitableCameras() {
        assertNotNull(setup())
        assertNull(setup { it[CameraCharacteristics.LENS_FACING] = CameraMetadata.LENS_FACING_BACK })
        assertNull(setup { it[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES] = intArrayOf(0) })
        assertNull("belichtet zu lang", setup { it[CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE] = Range(1_000_000L, 2_000_000L) })
        assertNull(setup { it[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] = sizes(Size(320, 240)) })
    }

    @Test fun deviceWithoutFrontCameraIsUnsupported() {
        assertFalse(camera.isSupported())
        camera.open(listener)
        waitFor("kein Hinweis") { problems.isNotEmpty() }
        assertEquals(listOf(CameraProblem.UNSUPPORTED), problems)
        waitFor("Thread beendet sich selbst") { cameraThreads() == 0 }
    }

    @Test fun openAndCloseInQuickSuccessionLeavesNothingBehind() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        manager.addCamera("1", front())
        assertTrue(camera.isSupported())
        repeat(10) {
            camera.open(listener)
            if (it % 2 == 0) Thread.sleep(20)
            camera.close()
        }
        camera.open(listener)
        waitFor("alte Sitzungen offen") { cameraThreads() == 1 }
        assertEquals(emptyList<CameraProblem>(), problems)
    }

    /** Eine andere App übernimmt die Kamera. */
    @Test fun disconnectIsReportedAndCleansUp() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        manager.addCamera("1", front())
        camera.open(listener)
        Thread.sleep(300)
        manager.triggerDisconnect()
        waitFor("Verlust nicht gemeldet") { problems.isNotEmpty() }
        assertEquals(listOf(CameraProblem.IN_USE), problems)
        waitFor("Kamera-Thread läuft weiter") { cameraThreads() == 0 }
    }
}
