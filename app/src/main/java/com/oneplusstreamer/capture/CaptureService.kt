package com.oneplusstreamer.capture

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android 11 screen capture with selected-package gating.
 * MediaProjection still captures the display; encoded samples are discarded while another
 * package is foreground. Only selected-app samples are written to the local MP4.
 */
class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var codec: MediaCodec? = null
    private var encoderSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var muxerStarted = false
    private var videoTrack = -1
    private var recordingUri: Uri? = null
    private var outputDescriptor: ParcelFileDescriptor? = null
    private var hasWrittenSample = false
    private val running = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)
    @Volatile private var targetInForeground = false
    @Volatile private var monitorThread: Thread? = null
    private var targetPackage = ""
    private var recordLocal = false
    private var requestedResolution = "720p"
    private var requestedFps = 30
    private var requestedBitrateMbps = 4
    private var pauseStartNs = 0L
    private var pausedDurationUs = 0L
    private var firstPresentationTimeUs = -1L
    private var lastPresentationTimeUs = -1L
    private var awaitingKeyFrame = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification("Preparing capture…"))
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
        targetPackage = intent?.getStringExtra(EXTRA_TARGET_PACKAGE).orEmpty()
        recordLocal = intent?.getBooleanExtra(EXTRA_RECORD_LOCAL, false) ?: false
        requestedResolution = intent?.getStringExtra(EXTRA_RESOLUTION) ?: "720p"
        requestedFps = intent?.getIntExtra(EXTRA_FPS, 30)?.coerceIn(15, 60) ?: 30
        requestedBitrateMbps = intent?.getIntExtra(EXTRA_BITRATE, 4)?.coerceIn(1, 20) ?: 4
        startCapture(data)
        return START_NOT_STICKY
    }

    private fun startCapture(resultData: Intent) {
        stopping.set(false)
        try {
            targetInForeground = targetPackage.isBlank()
            if (recordLocal) createRecordingFile()
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(RESULT_OK, resultData)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            // Treat the selected resolution as the short-edge target so portrait
            // output is 480x~1067, 720x1600 or 1080x2400 on this 20:9 display.
            val targetShortEdge = when (requestedResolution) {
                "480p" -> 480
                "1080p" -> 1080
                else -> 720
            }
            val scale = minOf(1f, targetShortEdge.toFloat() / minOf(metrics.widthPixels, metrics.heightPixels).toFloat())
            val width = ((metrics.widthPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
            val height = ((metrics.heightPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, requestedBitrateMbps * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, requestedFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val encoderName = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .firstOrNull { info ->
                    info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) } &&
                        try {
                            val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                            caps.areSizeAndRateSupported(width, height, requestedFps.toDouble())
                        } catch (_: Exception) { false }
                }?.name ?: throw IllegalStateException("No H.264 encoder supports ${width}x${height} at ${requestedFps} FPS")
            codec = MediaCodec.createByCodecName(encoderName).also {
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
            startForegroundMonitor()
            drainThread = Thread { drainEncoder() }.apply { name = "StreamerEncoderDrain"; start() }
            updateNotification(if (recordLocal) "Recording to Movies/OnePlusStreamer" else "Capture active — local recording off")
        } catch (error: Exception) {
            updateNotification("Capture failed: ${error.javaClass.simpleName}")
            stopCapture()
        }
    }

    private var drainThread: Thread? = null

    private fun createRecordingFile() {
        val name = "OnePlusStreamer_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/OnePlusStreamer")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        recordingUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create recording in Movies")
        outputDescriptor = contentResolver.openFileDescriptor(recordingUri!!, "rw")
            ?: throw IllegalStateException("Could not open recording file")
        muxer = MediaMuxer(outputDescriptor!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun startForegroundMonitor() {
        if (targetPackage.isBlank()) {
            targetInForeground = true
            return
        }
        monitorThread = Thread {
            val usage = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val allowed = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
            if (!allowed) {
                targetInForeground = false
                updateNotification("Usage Access required — recording paused")
                return@Thread
            }
            var currentForeground: String? = null
            var cursor = System.currentTimeMillis() - 15_000L
            while (running.get()) {
                try {
                    val now = System.currentTimeMillis()
                    val events = usage.queryEvents(cursor, now)
                    val event = UsageEvents.Event()
                    while (events.hasNextEvent()) {
                        events.getNextEvent(event)
                        if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                            currentForeground = event.packageName
                        } else if (event.eventType == UsageEvents.Event.ACTIVITY_PAUSED) {
                            if (currentForeground == event.packageName) currentForeground = null
                        }
                    }
                    cursor = now
                    val isTarget = currentForeground == targetPackage
                    if (targetInForeground != isTarget) {
                        targetInForeground = isTarget
                        updateNotification(if (isTarget) "Recording resumed — selected app active" else "Paused — open selected app to resume")
                    }
                } catch (_: Exception) {
                    targetInForeground = false
                }
                try { Thread.sleep(150L) } catch (_: InterruptedException) { break }
            }
        }.apply { name = "StreamerForegroundMonitor"; isDaemon = true; start() }
    }

    private fun drainEncoder() {
        val info = MediaCodec.BufferInfo()
        var wasForeground = targetInForeground
        if (!wasForeground) pauseStartNs = System.nanoTime()
        while (running.get()) {
            val activeNow = targetInForeground
            if (activeNow != wasForeground) {
                if (activeNow) {
                    if (pauseStartNs != 0L) pausedDurationUs += (System.nanoTime() - pauseStartNs) / 1_000L
                    pauseStartNs = 0L
                    awaitingKeyFrame = true
                    try { codec?.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } catch (_: Exception) { }
                } else {
                    pauseStartNs = System.nanoTime()
                    awaitingKeyFrame = true
                }
                wasForeground = activeNow
            }

            val index = try { codec?.dequeueOutputBuffer(info, 10_000) ?: -1 } catch (_: Exception) { -1 }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (recordLocal && !muxerStarted) {
                    try {
                        videoTrack = muxer!!.addTrack(codec!!.outputFormat)
                        muxer!!.start()
                        muxerStarted = true
                    } catch (_: Exception) {
                        recordLocal = false
                        updateNotification("Capture active — MP4 recording could not start")
                    }
                }
            } else if (index >= 0) {
                try {
                    val output = codec?.getOutputBuffer(index)
                    if (output != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                        recordLocal && muxerStarted && targetInForeground) {
                        val keyFrame = (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        if (awaitingKeyFrame && keyFrame) awaitingKeyFrame = false
                        if (!awaitingKeyFrame) {
                            if (firstPresentationTimeUs < 0L) firstPresentationTimeUs = info.presentationTimeUs
                            val pts = (info.presentationTimeUs - firstPresentationTimeUs - pausedDurationUs)
                                .coerceAtLeast(lastPresentationTimeUs + 1L)
                            val sample = output.duplicate().apply {
                                position(info.offset)
                                limit(info.offset + info.size)
                            }
                            val adjustedInfo = MediaCodec.BufferInfo().apply {
                                set(0, info.size, pts, info.flags)
                            }
                            muxer?.writeSampleData(videoTrack, sample, adjustedInfo)
                            lastPresentationTimeUs = pts
                            hasWrittenSample = true
                        }
                    }
                } catch (_: Exception) {
                    updateNotification("Recording write error — capture still active")
                } finally {
                    try { codec?.releaseOutputBuffer(index, false) } catch (_: Exception) { }
                }
            }
        }
    }

    private fun stopCapture() {
        if (!stopping.compareAndSet(false, true)) return
        running.set(false)
        try { monitorThread?.interrupt(); monitorThread?.join(300) } catch (_: Exception) { }
        try { if (Thread.currentThread() != drainThread) drainThread?.join(500) } catch (_: Exception) { }
        try { display?.release() } catch (_: Exception) { }
        display = null
        try { codec?.stop() } catch (_: Exception) { }
        try { codec?.release() } catch (_: Exception) { }
        codec = null
        try { encoderSurface?.release() } catch (_: Exception) { }
        encoderSurface = null
        try { if (muxerStarted) muxer?.stop() } catch (_: Exception) { }
        try { muxer?.release() } catch (_: Exception) { }
        muxer = null
        try { outputDescriptor?.close() } catch (_: Exception) { }
        outputDescriptor = null
        recordingUri?.let { uri ->
            try {
                if (hasWrittenSample) {
                    val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                    contentResolver.update(uri, values, null, null)
                } else {
                    contentResolver.delete(uri, null, null)
                }
            } catch (_: Exception) { }
        }
        recordingUri = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(message: String): Notification {
        val channelId = "stream_capture"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Screen capture", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        return builder.setContentTitle("OnePlus Streamer")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.oneplusstreamer.action.STOP"
        const val EXTRA_RESULT = "projection_result"
        const val EXTRA_TARGET_PACKAGE = "target_package"
        const val EXTRA_RECORD_LOCAL = "record_local"
        const val EXTRA_RESOLUTION = "resolution"
        const val EXTRA_FPS = "fps"
        const val EXTRA_BITRATE = "bitrate_mbps"
        private const val NOTIFICATION_ID = 41
        private const val RESULT_OK = -1
    }
}
