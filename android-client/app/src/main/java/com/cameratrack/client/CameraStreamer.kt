package com.cameratrack.client

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "CameraStreamer"
private val MAGIC = byteArrayOf(0x53, 0x54, 0x52, 0x4D) // "STRM"

class CameraStreamer(
    private val context: Context,
    private val settings: StreamSettings,
    private val previewSurface: Surface,
    private val onStatusChange: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private val frameQueue = ArrayBlockingQueue<ByteArray>(4)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var networkThread: Thread? = null

    private var frameDrop = 0  // counter for FPS throttling
    private val targetInterval = 1_000_000_000L / settings.fps  // ns per frame
    private var lastFrameNs = 0L

    fun start() {
        if (!running.compareAndSet(false, true)) return
        cameraThread = HandlerThread("CameraThread").also {
            it.start()
            cameraHandler = Handler(it.looper)
        }
        networkThread = Thread(::networkLoop, "NetworkThread").also { it.start() }
        openCamera()
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        captureSession?.close()
        cameraDevice?.close()
        imageReader?.close()
        cameraThread?.quitSafely()
        cameraThread = null
        cameraHandler = null
        networkThread?.interrupt()
        networkThread = null
        frameQueue.clear()
        onStatusChange("Stopped")
    }

    // --- Camera ---

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = selectCamera(manager) ?: run {
            onStatusChange("Error: no suitable camera")
            return
        }
        try {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createSession(camera)
                }
                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    onStatusChange("Camera disconnected")
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    onStatusChange("Camera error: $error")
                }
            }, cameraHandler)
        } catch (e: Exception) {
            Log.e(TAG, "openCamera failed", e)
            onStatusChange("Error: ${e.message}")
        }
    }

    private fun selectCamera(manager: CameraManager): String? {
        for (id in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(id)
            if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                return id
            }
        }
        return manager.cameraIdList.firstOrNull()
    }

    private fun createSession(camera: CameraDevice) {
        val reader = ImageReader.newInstance(
            settings.width, settings.height,
            ImageFormat.YUV_420_888, 3
        ).also { imageReader = it }

        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.nanoTime()
                if (now - lastFrameNs < targetInterval) return@setOnImageAvailableListener
                lastFrameNs = now
                val jpeg = yuvToJpeg(img)
                if (!frameQueue.offer(jpeg)) {
                    frameQueue.poll()
                    frameQueue.offer(jpeg)
                }
            } finally {
                img.close()
            }
        }, cameraHandler)

        val surfaces = listOf(previewSurface, reader.surface)
        camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                captureSession = session
                startRepeatingCapture(session, reader.surface)
            }
            override fun onConfigureFailed(session: CameraCaptureSession) {
                onStatusChange("Session configure failed")
            }
        }, cameraHandler)
    }

    private fun startRepeatingCapture(session: CameraCaptureSession, readerSurface: Surface) {
        val builder = cameraDevice!!.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(previewSurface)
            addTarget(readerSurface)
            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            set(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(settings.fps.coerceAtLeast(1), settings.fps)
            )
        }
        session.setRepeatingRequest(builder.build(), null, cameraHandler)
    }

    // --- YUV → JPEG ---

    private fun yuvToJpeg(image: android.media.Image): ByteArray {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride

        val nv21 = ByteArray(w * h * 3 / 2)

        // Copy Y
        val yBuf = yPlane.buffer
        if (yRowStride == w) {
            yBuf.get(nv21, 0, w * h)
        } else {
            for (row in 0 until h) {
                yBuf.position(row * yRowStride)
                yBuf.get(nv21, row * w, w)
            }
        }

        // Copy V/U interleaved (NV21)
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        var pos = w * h
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                nv21[pos++] = vBuf.get(row * uvRowStride + col * uvPixelStride)
                nv21[pos++] = uBuf.get(row * uvRowStride + col * uvPixelStride)
            }
        }

        val yuv = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        val out = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, w, h), settings.jpegQuality, out)
        return out.toByteArray()
    }

    // --- Network ---

    private fun networkLoop() {
        while (running.get()) {
            onStatusChange("Connecting to ${settings.serverIp}:${settings.serverPort}…")
            try {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(settings.serverIp, settings.serverPort), 5_000)
                    sock.tcpNoDelay = true
                    sock.sendBufferSize = 1 shl 20
                    val out = sock.getOutputStream().buffered(256 * 1024)
                    onStatusChange("Connected — streaming")

                    while (running.get() && !sock.isClosed) {
                        val frame = frameQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                        sendFrame(out, frame)
                    }
                }
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                Log.w(TAG, "Network error: ${e.message}")
                onStatusChange("Reconnecting…")
                try {
                    Thread.sleep(1_500)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        onStatusChange("Stopped")
    }

    private fun sendFrame(out: java.io.OutputStream, jpeg: ByteArray) {
        val header = ByteBuffer.allocate(8)
            .put(MAGIC)
            .putInt(jpeg.size)
            .array()
        out.write(header)
        out.write(jpeg)
        out.flush()
    }
}
