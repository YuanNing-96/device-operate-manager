package com.dom.ntfy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal ntfy JSON-stream subscriber for approval notifications.
 *
 * The site's ntfy service is reached through nginx at /ntfy; the read token is
 * entered by the user in the app and never embedded in the APK. The stream has
 * a finite read timeout so a half-open mobile connection cannot wedge the
 * worker. Network callbacks and error backoff trigger reconnects.
 */
class NtfySubscriberService : Service() {
    companion object {
        private const val TAG = "DomNtfy"
        private const val ACTION_START = "com.dom.ntfy.action.START"
        private const val ACTION_STOP = "com.dom.ntfy.action.STOP"
        private const val EXTRA_BASE_URL = "base_url"
        private const val EXTRA_TOPIC = "topic"
        private const val EXTRA_TOKEN = "token"
        private const val PREFS = "dom_ntfy_service"
        private const val PREF_BASE_URL = "base_url"
        private const val PREF_TOPIC = "topic"
        private const val PREF_TOKEN = "token"
        private const val SERVICE_CHANNEL_ID = "dom_ntfy_service"
        private const val MESSAGE_CHANNEL_ID = "dom_ntfy_messages"
        private const val SERVICE_NOTIFICATION_ID = 1001
        private const val EXTRA_OPEN_APPROVALS = "open_approvals"
        private const val READ_TIMEOUT_MS = 60_000
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val INITIAL_RETRY_MS = 3_000L
        private const val MAX_RETRY_MS = 60_000L
    }

    private val running = AtomicBoolean(false)
    @Volatile private var generation = 0
    private var worker: Thread? = null
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var currentBaseUrl: String = ""
    @Volatile private var currentTopic: String = ""
    @Volatile private var currentToken: String = ""
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        registerNetworkCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSubscription()
            return START_NOT_STICKY
        }

        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val baseUrl = intent?.getStringExtra(EXTRA_BASE_URL)
            ?: prefs.getString(PREF_BASE_URL, null)
        val topic = intent?.getStringExtra(EXTRA_TOPIC)
            ?: prefs.getString(PREF_TOPIC, null)
        val token = intent?.getStringExtra(EXTRA_TOKEN)
            ?: prefs.getString(PREF_TOKEN, null)
        if (baseUrl.isNullOrBlank() || topic.isNullOrBlank() || token.isNullOrBlank()) {
            Log.w(TAG, "missing ntfy base URL, topic, or token; stopping service")
            stopSelf()
            return START_NOT_STICKY
        }

        prefs.edit()
            .putString(PREF_BASE_URL, baseUrl.trim())
            .putString(PREF_TOPIC, topic.trim())
            .putString(PREF_TOKEN, token.trim())
            .apply()
        currentBaseUrl = baseUrl.trim()
        currentTopic = topic.trim()
        currentToken = token.trim()

        val serviceNotification = buildServiceNotification(currentTopic)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                SERVICE_NOTIFICATION_ID,
                serviceNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(SERVICE_NOTIFICATION_ID, serviceNotification)
        }

        startWorker()
        return START_STICKY
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        val serviceChannel = NotificationChannel(
            SERVICE_CHANNEL_ID,
            "DOM 通知服务",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持待审批通知连接的前台服务"
        }
        val messageChannel = NotificationChannel(
            MESSAGE_CHANNEL_ID,
            "DOM 审批通知",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "来自 DOM 的待审批提醒"
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(serviceChannel)
        manager.createNotificationChannel(messageChannel)
    }

    private fun launchPendingIntent(requestCode: Int, openApprovals: Boolean): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launch.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        if (openApprovals) {
            launch.putExtra(EXTRA_OPEN_APPROVALS, true)
        }
        return PendingIntent.getActivity(
            this,
            requestCode,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildServiceNotification(topic: String): Notification {
        val builder = Notification.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("DOM 通知服务")
            .setContentText("等待待审批通知")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
        launchPendingIntent(1, false)?.let { builder.setContentIntent(it) }
        return builder.build()
    }

    private fun startWorker() {
        val baseUrl = currentBaseUrl
        val topic = currentTopic
        val token = currentToken
        if (baseUrl.isBlank() || topic.isBlank() || token.isBlank()) {
            return
        }

        running.set(false)
        generation += 1
        connection?.disconnect()
        worker?.interrupt()
        val myGeneration = generation
        running.set(true)
        worker = Thread {
            var retryDelay = INITIAL_RETRY_MS
            while (running.get() && generation == myGeneration) {
                val conn = openStream(baseUrl, topic, token)
                if (conn == null) {
                    sleepQuietly(retryDelay)
                    retryDelay = nextRetryDelay(retryDelay)
                    continue
                }

                connection = conn
                var connected = false
                try {
                    val code = conn.responseCode
                    Log.i(TAG, "ntfy HTTP $code")
                    if (code in 200..299) {
                        connected = true
                        retryDelay = INITIAL_RETRY_MS
                        conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                            for (line in lines) {
                                if (!running.get() || generation != myGeneration) break
                                if (line.isNotBlank()) handleLine(line)
                            }
                        }
                    } else {
                        val detail = conn.errorStream
                            ?.bufferedReader(Charsets.UTF_8)
                            ?.use { it.readText() }
                            ?: ""
                        Log.w(TAG, "ntfy HTTP $code: ${detail.take(300)}")
                    }
                } catch (e: Exception) {
                    if (running.get() && generation == myGeneration) {
                        Log.w(TAG, "ntfy stream error: ${e.javaClass.simpleName}")
                    }
                } finally {
                    conn.disconnect()
                    if (connection === conn) {
                        connection = null
                    }
                }

                if (!running.get() || generation != myGeneration) {
                    break
                }
                if (!connected) {
                    sleepQuietly(retryDelay)
                    retryDelay = nextRetryDelay(retryDelay)
                } else {
                    sleepQuietly(INITIAL_RETRY_MS)
                }
            }
        }.apply {
            name = "dom-ntfy-stream"
            start()
        }
    }

    private fun openStream(baseUrl: String, topic: String, token: String): HttpURLConnection? {
        return try {
            val resolveUrl = baseUrl.trimEnd('/') + "/" + topic + "/json"
            (URL(resolveUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("User-Agent", "dom-client/1.0")
                useCaches = false
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not open ntfy stream: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun nextRetryDelay(delay: Long): Long = (delay * 2).coerceAtMost(MAX_RETRY_MS)

    private fun registerNetworkCallback() {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (running.get()) {
                    startWorker()
                }
            }

            override fun onLost(network: Network) {
                connection?.disconnect()
            }
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.w(TAG, "could not register network callback: ${e.javaClass.simpleName}")
        }
    }

    private fun handleLine(line: String) {
        try {
            val obj = JSONObject(line)
            val event = obj.optString("event", "message")
            if (event != "message") return
            val title = obj.optString("title", "").ifBlank { "DOM 待审批" }
            val message = obj.optString("message", "")
            val id = obj.optString("id", System.currentTimeMillis().toString())
            showMessageNotification(id, title, message)
        } catch (e: Exception) {
            Log.w(TAG, "could not parse ntfy line")
        }
    }

    private fun showMessageNotification(id: String, title: String, message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val builder = Notification.Builder(this, MESSAGE_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        launchPendingIntent(2, true)?.let { builder.setContentIntent(it) }
        val notificationId = 1100 + (id.hashCode() and 0x7fffffff) % 1_000_000
        manager.notify(notificationId, builder.build())
    }

    private fun sleepQuietly(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun stopSubscription() {
        running.set(false)
        generation += 1
        connection?.disconnect()
        worker?.interrupt()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running.set(false)
        generation += 1
        connection?.disconnect()
        worker?.interrupt()
        networkCallback?.let { callback ->
            try {
                getSystemService(ConnectivityManager::class.java)
                    ?.unregisterNetworkCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "could not unregister network callback")
            }
        }
        networkCallback = null
        super.onDestroy()
    }
}
