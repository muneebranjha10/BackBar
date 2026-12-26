package com.backbar.crystal.data.source

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.backbar.crystal.xposed.notifications.StackGeometry
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Optional, Android-granted listener for the unlocked Home slide. Callbacks
 * retain no notifications. Only a visible Home cover asks for a snapshot.
 */
class CoverNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        connected = this
        revision.incrementAndGet()
        connection.value = true
    }

    override fun onListenerDisconnected() = disconnect()
    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (connected !== this) return
        connected = null
        connection.value = false
        revision.incrementAndGet()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) { revision.incrementAndGet() }
    override fun onNotificationRemoved(sbn: StatusBarNotification) { revision.incrementAndGet() }
    override fun onNotificationRankingUpdate(rankingMap: RankingMap) { revision.incrementAndGet() }

    private fun collect(stamp: Long): Bundle {
        val ranks = currentRanking
        val result = Bundle()
        val ranking = Ranking()
        var count = 0
        for (entry in activeNotifications.orEmpty().sortedByDescending { it.postTime }) {
            if (!ranks.getRanking(entry.key, ranking)) continue
            val notification = entry.notification
            val policy = CoverNotificationPolicy.preview(
                entry.user == Process.myUserHandle(), entry.isClearable && !entry.isOngoing,
                notification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                ranking.isSuspended || ranking.importance == NotificationManager.IMPORTANCE_NONE ||
                    ranking.suppressedVisualEffects and NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST != 0,
                notification.visibility, ranking.lockscreenVisibilityOverride,
                notification.publicVersion != null && notification.publicVersion.visibility != Notification.VISIBILITY_SECRET
            )
            if (policy == CoverNotificationPolicy.Preview.OMIT) continue
            val i = count++
            if (i >= StackGeometry.MAX_CARDS) continue
            val public = when (policy) {
                CoverNotificationPolicy.Preview.PUBLIC -> notification
                CoverNotificationPolicy.Preview.PUBLIC_VERSION -> notification.publicVersion
                else -> null
            }
            // No Notification, PendingIntent, URI, RemoteViews or custom spans cross the bridge.
            result.putString("package$i", entry.packageName)
            result.putLong("time$i", entry.postTime)
            if (public != null) {
                result.putString("title$i", CoverNotificationPolicy.text(
                    public.extras?.getCharSequence(Notification.EXTRA_TITLE), 64))
                result.putString("body$i", CoverNotificationPolicy.text(
                    public.extras?.getCharSequence(Notification.EXTRA_TEXT)))
            }
        }
        result.putInt("count", count)
        result.putLong("revision", stamp)
        return result
    }

    companion object {
        @Volatile private var connected: CoverNotificationListener? = null
        private val revision = AtomicLong(SystemClock.elapsedRealtimeNanos())
        private val connection = MutableStateFlow(false)
        internal val isConnected = connection.asStateFlow()
        private val lastRequest = AtomicLong(-30_000L)

        // Only request reconnection to an already granted listener. The
        // unlocked Home and preference checks run before reaching this path.
        private fun reconnect(context: Context) {
            val now = SystemClock.elapsedRealtime()
            val last = lastRequest.get()
            if (now - last < 30_000L || !lastRequest.compareAndSet(last, now)) return
            NotificationListenerService.requestRebind(ComponentName(context, CoverNotificationListener::class.java))
        }

        fun granted(context: Context) = context.getSystemService(NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(ComponentName(context, CoverNotificationListener::class.java)) == true

        private fun allowed(context: Context): Boolean {
            val prefs = PrefsStorage.of(context)
            if (!prefs.getBoolean(PrefKeys.ENABLED, false) || !prefs.getBoolean(PrefKeys.HOME_COVER_GLASS, false) ||
                !prefs.getBoolean(PrefKeys.IOS_NOTIFICATION_CENTER, false) || !prefs.getBoolean(PrefKeys.STACK_NOTIFICATIONS, false))
                return false
            val km = context.getSystemService(KeyguardManager::class.java) ?: return false
            return PrefsStorage.isUnlocked(context) && !km.isKeyguardLocked && !km.isDeviceLocked && granted(context)
        }

        // Called on the provider's binder thread, never from SystemUI or a draw callback.
        internal fun snapshot(context: Context, previous: Long?): Bundle? = runCatching {
            if (!allowed(context)) return null
            val listener = connected ?: run {
                reconnect(context)
                return null
            }
            val stamp = revision.get()
            if (previous == stamp) return Bundle().apply { putLong("revision", stamp) }
            val data = listener.collect(stamp)
            data.takeIf { connected === listener && allowed(context) }
        }.getOrNull()
    }
}
