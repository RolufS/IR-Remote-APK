package de.hotelremote.learn

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size

/** Gewählte Frontkamera mit den Werten für die Aufnahme. */
internal class CameraSetup(
    val id: String,
    val size: Size,
    val exposureNs: Long,
    val sensitivity: Int,
    val frameDurationNs: Long,
    /** Aktiver Bereich des Sensors; für seine Zeilen gilt der Rolling-Shutter-Skew. */
    val active: Rect,
    /** Derselbe vor der Objektivkorrektur, falls angegeben. */
    val preCorrection: Rect?,
    /** Koordinaten, in denen der Ausschnitt (SCALER_CROP_REGION) angegeben wird. */
    val cropSpace: Size,
    /** Objektivkorrektur lässt sich abschalten; sie würde die Zeilen verbiegen. */
    val correctable: Boolean,
    val fixedFocus: Boolean,
)

/** Wählt Bildgröße und Werte; null, wenn sich die Kamera nicht eignet. */
internal fun cameraSetup(id: String, c: CameraCharacteristics): CameraSetup? {
    if (c[CameraCharacteristics.LENS_FACING] != CameraMetadata.LENS_FACING_FRONT) return null
    val capabilities = c[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES] ?: return null
    if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR !in capabilities) return null
    val exposures = c[CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE] ?: return null
    if (exposures.lower > MAX_EXPOSURE_NS) return null
    val sensitivities = c[CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE] ?: return null
    val active = c[CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE] ?: return null
    // Ohne Objektivkorrektur gilt der Ausschnitt im Bereich vor der Korrektur, sonst im aktiven Bereich.
    val correctable = Build.VERSION.SDK_INT >= 28 &&
        c[CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES]?.contains(CameraMetadata.DISTORTION_CORRECTION_MODE_OFF) == true
    val preCorrection = c[CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE]
    val full = preCorrection.takeIf { correctable } ?: active
    val map = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP] ?: return null
    val fast = map.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
        .filter { it.width >= it.height && map.getOutputMinFrameDuration(ImageFormat.YUV_420_888, it) <= MAX_FRAME_NS }
    val size = lineSize(fast) ?: return null
    return CameraSetup(
        id = id,
        size = size,
        exposureNs = exposures.clamp(EXPOSURE_NS),
        sensitivity = sensitivities.clamp(c[CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY] ?: DEFAULT_SENSITIVITY),
        frameDurationNs = maxOf(map.getOutputMinFrameDuration(ImageFormat.YUV_420_888, size), FRAME_NS),
        active = active,
        preCorrection = preCorrection,
        cropSpace = Size(full.width(), full.height()),
        correctable = correctable,
        fixedFocus = (c[CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f) <= 0f,
    )
}

/** Ein Wert der Aufnahme-Anforderung. */
internal class RequestValue<T : Any>(val key: CaptureRequest.Key<T>, val value: T) {
    fun applyTo(request: CaptureRequest.Builder) = request.set(key, value)
}

/** Feste, kurze Belichtung und alles aus, was Zeilen verändert oder vermischt. */
internal fun lineRequest(setup: CameraSetup): List<RequestValue<*>> = buildList {
    add(RequestValue(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO))
    add(RequestValue(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF))
    add(RequestValue(CaptureRequest.SENSOR_EXPOSURE_TIME, setup.exposureNs))
    add(RequestValue(CaptureRequest.SENSOR_SENSITIVITY, setup.sensitivity))
    add(RequestValue(CaptureRequest.SENSOR_FRAME_DURATION, setup.frameDurationNs))
    if (!setup.fixedFocus) {
        add(RequestValue(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF))
        add(RequestValue(CaptureRequest.LENS_FOCUS_DISTANCE, 0f))
    }
    add(RequestValue(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_OFF))
    add(RequestValue(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF))
    add(RequestValue(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF))
    if (setup.correctable && Build.VERSION.SDK_INT >= 28) {
        add(RequestValue(CaptureRequest.DISTORTION_CORRECTION_MODE, CameraMetadata.DISTORTION_CORRECTION_MODE_OFF))
    }
}

/** Am liebsten 4:3 (zeigt den ganzen Sensor) mit höchstens 1500 Zeilen, sonst die meisten Zeilen darunter. */
private fun lineSize(sizes: List<Size>): Size? {
    val usable = sizes.filter { it.height in MIN_ROWS..MAX_ROWS }
    return usable.filter { it.height >= GOOD_ROWS && it.width * 3 == it.height * 4 }.maxByOrNull { it.height }
        ?: usable.maxByOrNull { it.height }
}

private const val EXPOSURE_NS = 300_000L

/** Länger belichtet verschmieren die Impulse (562 µs) ineinander. */
private const val MAX_EXPOSURE_NS = 450_000L
private const val FRAME_NS = 33_333_333L
private const val MAX_FRAME_NS = 34_000_000L
private const val DEFAULT_SENSITIVITY = 3200
private const val MIN_ROWS = 480
private const val GOOD_ROWS = 960
private const val MAX_ROWS = 1500

/** [LineCamera] über Camera2. Jede Sitzung hat einen eigenen Thread, der mit ihr endet. */
class Camera2LineCamera(context: Context) : LineCamera {
    private val manager = context.applicationContext.getSystemService(CameraManager::class.java)
    private var session: Session? = null
    private var last: Thread? = null

    override fun isSupported(): Boolean = findSetup() != null

    private fun findSetup(): CameraSetup? = try {
        manager?.cameraIdList.orEmpty().firstNotNullOfOrNull { cameraSetup(it, manager!!.getCameraCharacteristics(it)) }
    } catch (e: CameraAccessException) {
        Log.w(TAG, "Kameras nicht lesbar", e)
        null
    } catch (e: RuntimeException) {
        // Manche Geräte werfen hier bei defekten oder gesperrten Kameras.
        Log.w(TAG, "Kameras nicht lesbar", e)
        null
    }

    override fun open(listener: LineCamera.Listener) {
        if (session != null) return
        session = Session(listener, last).also {
            last = it.thread
            it.start()
        }
    }

    override fun close() {
        session?.close()
        session = null
    }

    /**
     * Ein Öffnen bis zum Schließen; alles läuft auf [thread]. Eine neue Sitzung wartet, bis der Thread der [previous]
     * beendet und die Kamera damit frei ist.
     */
    private inner class Session(private val listener: LineCamera.Listener, private val previous: Thread?) {
        val thread = HandlerThread("learn-camera")
        private lateinit var handler: Handler

        @Volatile
        private var closed = false
        private var opening = false
        private var ended = false
        private var received = false
        private val skewCheck = SkewCheck()
        private var device: CameraDevice? = null
        private var reader: ImageReader? = null

        fun start() {
            thread.start()
            handler = Handler(thread.looper)
            handler.post {
                previous?.join(PREVIOUS_TIMEOUT_MS)
                if (closed) end() else openCamera()
            }
        }

        fun close() {
            closed = true
            handler.post(::end)
        }

        private fun openCamera() {
            val setup = findSetup() ?: return fail(CameraProblem.UNSUPPORTED)
            try {
                opening = true
                manager!!.openCamera(setup.id, DeviceCallback(setup), handler)
            } catch (e: SecurityException) {
                opening = false
                Log.w(TAG, "Keine Kamera-Berechtigung", e)
                fail(CameraProblem.NO_PERMISSION)
            } catch (e: CameraAccessException) {
                opening = false
                Log.w(TAG, "Kamera öffnen", e)
                fail(e.problem)
            } catch (e: RuntimeException) {
                opening = false
                Log.w(TAG, "Kamera öffnen", e)
                fail(CameraProblem.FAILED)
            }
        }

        private inner class DeviceCallback(private val setup: CameraSetup) : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                opening = false
                device = camera
                // Inzwischen geschlossen: die Kamera kam erst jetzt und muss sofort wieder zu.
                if (closed || ended) return release()
                guarded { configure(camera, setup) }
            }

            override fun onDisconnected(camera: CameraDevice) = lost(camera, CameraProblem.IN_USE)

            override fun onError(camera: CameraDevice, error: Int) = lost(
                camera,
                when (error) {
                    ERROR_CAMERA_IN_USE, ERROR_MAX_CAMERAS_IN_USE -> CameraProblem.IN_USE
                    ERROR_CAMERA_DISABLED -> CameraProblem.DISABLED
                    else -> CameraProblem.FAILED
                },
            )

            private fun lost(camera: CameraDevice, problem: CameraProblem) {
                opening = false
                device = camera
                if (ended) release() else fail(problem)
            }

            override fun onClosed(camera: CameraDevice) = quit()
        }

        @Suppress("DEPRECATION") // Der Nachfolger braucht Android 9.
        private fun configure(camera: CameraDevice, setup: CameraSetup) {
            val averager = RowAverager()
            val pairing = FramePairing<FloatArray, TotalCaptureResult> { time, rows, result -> deliver(setup, time, rows, result) }
            val images = ImageReader.newInstance(setup.size.width, setup.size.height, ImageFormat.YUV_420_888, MAX_IMAGES)
            reader = images
            images.setOnImageAvailableListener({ source ->
                val image = if (ended) null else source.acquireNextImage()
                image?.use {
                    val y = it.planes[0]
                    pairing.image(it.timestamp, averager.average(y.buffer, it.width, it.height, y.rowStride))
                }
            }, handler)
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(images.surface)
                lineRequest(setup).forEach { it.applyTo(this) }
            }.build()
            camera.createCaptureSession(
                listOf(images.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (ended) return
                        guarded {
                            session.setRepeatingRequest(
                                request,
                                object : CameraCaptureSession.CaptureCallback() {
                                    override fun onCaptureCompleted(
                                        session: CameraCaptureSession,
                                        request: CaptureRequest,
                                        result: TotalCaptureResult,
                                    ) {
                                        if (ended) return
                                        val skew = result[CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW]
                                        skewCheck.add(skew)
                                        if (skewCheck.unsupported) {
                                            Log.i(TAG, "Kamera ${setup.id}: keine Auslesezeit in ${SkewCheck.FRAMES} Bildern")
                                            return fail(CameraProblem.UNSUPPORTED)
                                        }
                                        val time = result[CaptureResult.SENSOR_TIMESTAMP]?.takeIf { it > 0 } ?: return
                                        if (SkewCheck.isValid(skew)) pairing.result(time, result)
                                    }
                                },
                                handler,
                            )
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) = fail(CameraProblem.FAILED)
                },
                handler,
            )
            handler.postDelayed({ if (!received) fail(CameraProblem.FAILED) }, FIRST_FRAME_TIMEOUT_MS)
        }

        private fun deliver(setup: CameraSetup, time: Long, rows: FloatArray, result: TotalCaptureResult) {
            if (closed || ended) return
            // Die ersten Bilder haben oft noch die automatische Belichtung.
            val exposure = result[CaptureResult.SENSOR_EXPOSURE_TIME]
            if (exposure != null && exposure > 2 * setup.exposureNs) return
            val skew = result[CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW]?.takeIf { it > 0 } ?: return
            val crop = result[CaptureResult.SCALER_CROP_REGION]?.takeIf { !it.isEmpty }
            val rowTime = rowTimeNs(
                skew, setup.active.height(), crop?.width() ?: setup.cropSpace.width, crop?.height() ?: setup.cropSpace.height,
                setup.size.width, setup.size.height,
            )
            if (!received) {
                received = true
                // Einmal je Öffnen, auch in der Release-Version: zur Fehlersuche auf Handys, die wir nicht haben.
                Log.i(
                    TAG,
                    "Kamera ${setup.id}: Bild ${setup.size}, ${rows.size} Zeilen, Zeilenzeit $rowTime ns, Skew $skew ns, " +
                        "Ausschnitt $crop, aktiv ${setup.active}, vor Korrektur ${setup.preCorrection}, " +
                        "Belichtung $exposure ns, ISO ${result[CaptureResult.SENSOR_SENSITIVITY]}",
                )
            }
            listener.onRows(time, rowTime, rows)
        }

        /** Kamera-Aufrufe scheitern, wenn sie gerade getrennt oder geschlossen wurde. */
        private inline fun guarded(action: () -> Unit) {
            try {
                action()
            } catch (e: CameraAccessException) {
                Log.w(TAG, "Kamera", e)
                fail(e.problem)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Kamera", e)
                fail(CameraProblem.FAILED)
            }
        }

        private fun fail(problem: CameraProblem) {
            if (ended) return
            end()
            if (!closed) listener.onProblem(problem)
        }

        /** Einmaliges Aufräumen. Ist die Kamera noch beim Öffnen, übernimmt das [DeviceCallback.onOpened]. */
        private fun end() {
            if (ended) return
            ended = true
            if (!opening) release()
        }

        private fun release() {
            val camera = device ?: return quit()
            camera.close()
            // Falls onClosed ausbleibt.
            handler.postDelayed(::quit, CLOSE_TIMEOUT_MS)
        }

        /** Den Leser erst nach der Kamera schließen, damit sie nicht in eine fehlende Fläche schreibt. */
        private fun quit() {
            reader?.close()
            reader = null
            thread.quitSafely()
        }
    }

    private companion object {
        const val TAG = "LearnCamera"
        const val MAX_IMAGES = 4
        const val FIRST_FRAME_TIMEOUT_MS = 5_000L
        const val CLOSE_TIMEOUT_MS = 2_000L
        const val PREVIOUS_TIMEOUT_MS = 3_000L
        val CameraAccessException.problem: CameraProblem
            get() = when (reason) {
                CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE,
                CameraAccessException.CAMERA_DISCONNECTED,
                -> CameraProblem.IN_USE
                CameraAccessException.CAMERA_DISABLED -> CameraProblem.DISABLED
                else -> CameraProblem.FAILED
            }
    }
}
