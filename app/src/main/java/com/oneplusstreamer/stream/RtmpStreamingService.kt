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
import android.util.Log
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.audio.SilenceAudioSource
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
        setStatus("Preparing", "Preparing screen capture and encoder…")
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
                SilenceAudioSource()
            )
            stream = generic
            generic.getGlInterface().setForceRender(true, fps)
            val videoReady = generic.prepareVideo(width, height, bitrate, rotation = 0)
            val audioReady = generic.prepareAudio(44_100, true, 128_000, false, false)
            if (!videoReady || !audioReady) throw IllegalStateException("H.264/AAC encoder preparation failed")
            // RootEncoder's screen flow prepares encoders first, then swaps in
            // MediaProjection-backed sources after the user grants permission.
            generic.changeVideoSource(ScreenSource(applicationContext, mediaProjection))
            generic.changeAudioSource(InternalAudioSource(mediaProjection))
            setStatus("Connecting", "Connecting to YouTube • ${profile} • ${fps} FPS")
            generic.startStream(endpoint)
            updateNotification("Connecting to YouTube • ${profile} • ${fps} FPS")
        } catch (error: Exception) {
            val detail = error.message ?: error.javaClass.simpleName
            Log.e(TAG, "RTMPS preparation failed (${error.javaClass.simpleName}): $detail", error)
            failAndKeepVisible("RTMPS setup failed: $detail")
        }
        return START_NOT_STICKY
    }

    private fun releaseStreamResources() {
        try { stream?.stopStream() } catch (_: Exception) { }
        try { stream?.release() } catch (_: Exception) { }
        stream = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
    }

    private fun failAndKeepVisible(reason: String) {
        releaseStreamResources()
        setStatus("Failed", reason)
        updateNotification(reason)
    }

    private fun stopPublishing() {
        releaseStreamResources()
        setStatus("Stopped", "Streaming stopped")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun setStatus(status: String, message: String) {
        getSharedPreferences("streamer_settings", Context.MODE_PRIVATE).edit().putString("rtmp_status", status).putString("rtmp_message", message).apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, status).putExtra(EXTRA_MESSAGE, message))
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

    override fun onConnectionStarted(url: String) { setStatus("Connecting", "RTMPS connection started"); updateNotification("RTMPS connection started") }
    override fun onConnectionSuccess() { setStatus("Live", "Connected to streaming server. Your stream is live."); updateNotification("Live — connected to streaming server") }
    override fun onNewBitrate(bitrate: Long) { }
    override fun onConnectionFailed(reason: String) { Log.e(TAG, "RTMPS connection failed: $reason"); failAndKeepVisible("Connection failed: $reason") }
    override fun onDisconnect() { setStatus("Failed", "Stream disconnected by the server or network."); updateNotification("Stream disconnected — check network") }
    override fun onAuthError() { failAndKeepVisible("YouTube authentication failed. Check the stream key and ingest URL.") }
    override fun onAuthSuccess() { updateNotification("Stream authenticated") }

    override fun onDestroy() {
        stopPublishing()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.oneplusstreamer.stream.STOP"
        const val ACTION_STATUS = "com.oneplusstreamer.stream.STATUS"
        const val EXTRA_STATUS = "status"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_PROJECTION = "projection_result"
        private const val TAG = "OPStreamerRTMPS"
        const val EXTRA_ENDPOINT = "rtmps_endpoint"
        private const val RESULT_OK = -1
        private const val NOTIFICATION_ID = 52
    }
}
