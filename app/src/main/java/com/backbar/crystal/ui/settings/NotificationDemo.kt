package com.backbar.crystal.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.backbar.crystal.R
import com.backbar.crystal.ui.main.MainActivity

/** Real, local demo. Never posts as TikTok or sends any network request. */
internal object NotificationDemo {
    private const val CHANNEL = "liquidbar_popup_demo_v1"
    private const val NOTIFICATION_ID = 23055
    private const val DELAY_MS = 2000L
    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun manager(context: Context): NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    private fun channel(context: Context): NotificationChannel {
        val manager = manager(context)
        val channel = NotificationChannel(CHANNEL, "LiquidBar popup test", NotificationManager.IMPORTANCE_HIGH)
            .apply {
                description = "Local S23_Hype demo notifications for testing the Liquid Glass popup"
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        manager.createNotificationChannel(channel)
        return manager.getNotificationChannel(CHANNEL) ?: channel
    }

    fun openChannelSettings(context: Context) {
        channel(context)
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Open LiquidBar notification settings manually.", Toast.LENGTH_LONG).show()
        }
    }

    fun send(context: Context) {
        val app = context.applicationContext
        if (!hasPermission(app) || !manager(app).areNotificationsEnabled()) {
            Toast.makeText(app, "Allow LiquidBar notifications first.", Toast.LENGTH_LONG).show()
            return
        }
        if (manager(app).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE ||
            manager(app).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
            Toast.makeText(app, "Do Not Disturb may suppress pop-ups. Check your notification settings.", Toast.LENGTH_LONG).show()
        }
        if (channel(app).importance < NotificationManager.IMPORTANCE_HIGH) {
            Toast.makeText(app, "Enable alerting / Show as pop-up for the demo channel.", Toast.LENGTH_LONG).show()
            openChannelSettings(app)
            return
        }
        pending?.let { main.removeCallbacks(it) }
        manager(app).cancel(NOTIFICATION_ID)
        Toast.makeText(app, "Demo in 2 seconds — stay here or go Home.", Toast.LENGTH_SHORT).show()
        val task = Runnable {
            pending = null
            post(app)
        }
        pending = task
        main.postDelayed(task, DELAY_MS)
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context) {
        val manager = manager(context)
        if (!hasPermission(context) || !manager.areNotificationsEnabled() ||
            channel(context).importance < NotificationManager.IMPORTANCE_HIGH) return
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val content = PendingIntent.getActivity(context, NOTIFICATION_ID, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val icon = ContextCompat.getDrawable(context, R.drawable.ic_demo_music_color)?.let { drawable ->
            Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).also { bitmap ->
                drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                drawable.draw(Canvas(bitmap))
            }
        }
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_demo_music_notification)
            .setContentTitle("S23_Hype")
            .setContentText("Liquid Glass notification test ♡")
            .setSubText("TikTok-style demo · LiquidBar")
            .setStyle(Notification.BigTextStyle().bigText("Liquid Glass notification test ♡ — local demo from LiquidBar, not a TikTok message."))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setOnlyAlertOnce(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(content)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setTimeoutAfter(15000L)
        if (icon != null) builder.setLargeIcon(icon)
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }.onSuccess {
            Toast.makeText(context, "Test posted. If no banner appears, enable Show as pop-up in Demo notification settings.", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Unable to post demo notification.", Toast.LENGTH_SHORT).show()
        }
    }
}
