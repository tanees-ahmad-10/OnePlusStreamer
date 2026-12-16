package com.oneplusstreamer.stream

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream

/**
 * RTMPS screen publisher. The MediaProjection consent token is single-session
 * and is supplied by the Activity after Android's system confirmation dialog.
 */
class RtmpStreamingService : Service(), ConnectChecker {
    private var projection: MediaProjection? = null
    private var stream: GenericStream? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopPublishing()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification("Preparing RTMPS connection…"))
        val endpoint = intent?.getStringExtra(EXTRA_ENDPOINT).orEmpty()
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_PROJECTION, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_PROJECTION)
        }
        if (!endpoint.startsWith("rtmps://", ignoreCase = true) || resultData == null) {
            updateNotification("Invalid RTMPS endpoint or screen permission missing")
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mediaProjection = manager.getMediaProjection(RESULT_OK, resultData)
                ?: throw IllegalStateException("Screen permission was not granted")
            projection = mediaProjection

            // Reuse the same quality preferences as local capture. Values are
            // read once per session so changing them cannot reconfigure a live encoder.
            val prefs = getSharedPreferences("streamer_settings", Context.MODE_PRIVATE)
            val profile = prefs.getString("resolution", "720p") ?: "720p"
            val (width, height) = when (profile) {
                "480p" -> 480 to 1067
                "1080p" -> 1080 to 2400
                else -> 720 to 1600
            }
            val fps = prefs.getInt("fps", 30).coerceIn(15, 60)
            val bitrateMbps = prefs.getInt("bitrate_mbps", 4).coerceIn(1, 20)
            val bitrate = bitrateMbps * 1_000_000

            val generic = GenericStream(
                applicationContext,
                this,
                NoVideoSource(),
                InternalAudioSource(mediaProjection)
            )
            stream = generic
            generic.getGlInterface().setForceRender(true, fps)
            val videoReady = generic.prepareVideo(width, height, bitrate, rotation = 0)
            val audioReady = generic.prepareAudio(44_100, true, 128_000, false, false)
            if (!videoReady || !audioReady) throw IllegalStateException("H.264/AAC encoder preparation failed")
            generic.changeVideoSource(ScreenSource(applicationContext, mediaProjection))
            generic.startStream(endpoint)
            updateNotification("Connecting to YouTube • ${profile} • ${fps} FPS")
        } catch (error: Exception) {
            updateNotification("RTMPS failed: ${error.message ?: error.javaClass.simpleName}")
            stopPublishing()
        }
        return START_NOT_STICKY
    }

    private fun stopPublishing() {
        try { stream?.stopStream() } catch (_: Exception) { }
        try { stream?.release() } catch (_: Exception) { }
        stream = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(message: String): Notification {
        val channelId = "op_streamer_rtmps"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channelId, "OP Streamer live stream", NotificationManager.IMPORTANCE_LOW))
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        return builder.setContentTitle("OP Streamer")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onConnectionStarted(url: String) { updateNotification("RTMPS connection started") }
    override fun onConnectionSuccess() { updateNotification("Live — connected to streaming server") }
    override fun onNewBitrate(bitrate: Long) { }
    override fun onConnectionFailed(reason: String) {
        updateNotification("Stream connection failed: $reason")
        stopPublishing()
    }
    override fun onDisconnect() { updateNotification("Stream disconnected") }
    override fun onAuthError() {
        updateNotification("Stream authentication failed — check stream key")
        stopPublishing()
    }
    override fun onAuthSuccess() { updateNotification("Stream authenticated") }

    override fun onDestroy() {
        stopPublishing()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.oneplusstreamer.stream.STOP"
        const val EXTRA_PROJECTION = "projection_result"
        const val EXTRA_ENDPOINT = "rtmps_endpoint"
        private const val RESULT_OK = -1
        private const val NOTIFICATION_ID = 52
    }
}
