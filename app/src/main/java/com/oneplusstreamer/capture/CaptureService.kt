package com.oneplusstreamer.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Capture/encoder integration foundation. Encoded access units are currently drained locally;
 * RTMPS publishing is deliberately not reported as live until the transport layer is implemented.
 */
class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var codec: MediaCodec? = null
    private var encoderSurface: Surface? = null
    private val running = AtomicBoolean(false)
    private var drainThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT)
        }
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        startCapture(data)
        return START_NOT_STICKY
    }

    private fun startCapture(resultData: Intent) {
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(RESULT_OK, resultData)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            val width = metrics.widthPixels.coerceAtMost(1280)
            val height = metrics.heightPixels.coerceAtMost(720)
            val bitrate = 4_000_000
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).also {
                it.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoderSurface = it.createInputSurface()
                it.start()
            }
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopCapture() }
            }, null)
            display = projection?.createVirtualDisplay(
                "OnePlusStreamerCapture", width, height, metrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                encoderSurface, null, null
            )
            running.set(true)
            drainThread = Thread { drainEncoder() }.apply { name = "StreamerEncoderDrain"; start() }
        } catch (_: Exception) {
            stopCapture()
        }
    }

    private fun drainEncoder() {
        val info = MediaCodec.BufferInfo()
        while (running.get()) {
            val index = try { codec?.dequeueOutputBuffer(info, 10_000) ?: -1 } catch (_: Exception) { -1 }
            if (index >= 0) {
                try {
                    codec?.getOutputBuffer(index)?.let { buffer ->
                        // Intentionally consume output until RTMPS transport is connected.
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                    }
                } finally {
                    try { codec?.releaseOutputBuffer(index, false) } catch (_: Exception) { }
                }
            }
        }
    }

    private fun stopCapture() {
        if (!running.getAndSet(false) && projection == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        try { display?.release() } catch (_: Exception) { }
        display = null
        try { codec?.stop() } catch (_: Exception) { }
        try { codec?.release() } catch (_: Exception) { }
        codec = null
        try { encoderSurface?.release() } catch (_: Exception) { }
        encoderSurface = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(): Notification {
        val channelId = "stream_capture"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Screen capture", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        return builder.setContentTitle("OnePlus Streamer")
            .setContentText("Screen capture test is active — publishing is not connected")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.oneplusstreamer.action.STOP"
        const val EXTRA_RESULT = "projection_result"
        private const val NOTIFICATION_ID = 41
        private const val RESULT_OK = -1
    }
}
