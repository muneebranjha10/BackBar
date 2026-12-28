package com.backbar.crystal.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.Icon
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.backbar.crystal.R
import kotlinx.coroutines.*

private const val TITLE = "S23_hype"
private const val BODY = "hi s23_hype here"
private const val REPLY = "preview.reply"
private const val READ = "preview.read"

private fun avatar(context: Context): Bitmap {
    val src = context.assets.open("notifications/s23_hype.webp").use {
        requireNotNull(BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }))
    }
    val side = minOf(src.width,src.height)
    val x = (src.width-side)/2
    val y = (src.height-side)/2
    val out = Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.clipPath(Path().apply { addCircle(80f,80f,80f,Path.Direction.CW) })
    c.drawBitmap(src, Rect(x,y,x+side,y+side), Rect(0,0,160,160), Paint(Paint.FILTER_BITMAP_FLAG))
    src.recycle()
    return out
}

/** Both actions terminate inside this app. No reply text is read, saved or transmitted. */
class PreviewReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("previewId", -1)
        if (PreviewSurface.entries.none { it.owns(id) } || intent.action !in listOf(REPLY, READ)) return
        context.getSystemService(NotificationManager::class.java)?.cancel(id)
        Toast.makeText(context, if (intent.action == REPLY) "Preview only · Nothing sent"
            else "Preview marked as read", Toast.LENGTH_SHORT).show()
    }
}

private fun example(context: Context, channel: String, photo: Bitmap, index: Int, id: Int): Notification {
    fun action(name: String, label: String): Notification.Action {
        val reply = name == REPLY
        val intent = Intent(context, PreviewReceiver::class.java).setAction(name).putExtra("previewId",id)
        val flags = if (reply) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        val pending = PendingIntent.getBroadcast(context, id, intent, flags or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(null as Icon?, label, pending).apply {
            if (reply) addRemoteInput(RemoteInput.Builder("demo").setLabel("Preview only").build())
            setSemanticAction(if (reply) Notification.Action.SEMANTIC_ACTION_REPLY else
                Notification.Action.SEMANTIC_ACTION_MARK_AS_READ)
            setAuthenticationRequired(true)
        }.build()
    }
    val body = if (index == 0) BODY else "$BODY · $index"
    val sender = Person.Builder().setName(TITLE).setIcon(Icon.createWithBitmap(photo)).build()
    val messages = Notification.MessagingStyle(Person.Builder().setName("You").build())
        .addMessage(body, System.currentTimeMillis(), sender)
    return Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_section_notifications)
        .setCategory(Notification.CATEGORY_MESSAGE).setContentTitle(TITLE).setContentText(body)
        .setLargeIcon(photo).setStyle(messages).setTimeoutAfter(90_000L)
        .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentIntent(PendingIntent.getActivity(context,id,
            Intent(context,com.backbar.crystal.ui.main.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE))
        .addAction(action(REPLY,"Reply")).addAction(action(READ,"Mark as read")).build()
}

@Composable
@SuppressLint("MissingPermission")
internal fun PreviewButtons(surface: PreviewSurface = PreviewSurface.BANNER) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stack = surface == PreviewSurface.STACK
    var count by remember(surface) { mutableIntStateOf(surface.initialCount) }
    var busy by remember { mutableStateOf(false) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun runDemo() {
        if (busy) return
        val n = count
        busy = true
        scope.launch {
            try {
                val manager = context.getSystemService(NotificationManager::class.java) ?: return@launch
                val channel = surface.channel
                manager.createNotificationChannel(NotificationChannel(channel,
                    if (stack) "Lock screen stack previews" else "Notification previews",
                    if (stack) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH))
                val appEnabled = manager.areNotificationsEnabled()
                val importance = manager.getNotificationChannel(channel)?.importance
                if (!PreviewSurface.allowed(appEnabled, importance)) {
                    toast("Allow LiquidBar notifications to test this preview")
                    val settings = if (appEnabled) Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_CHANNEL_ID,channel) else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    context.startActivity(settings.putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
                    return@launch
                }
                val picture = withContext(Dispatchers.IO) { avatar(context) }
                surface.deliver(n, post = { id, index ->
                    manager.notify(id, example(context, channel, picture, if (n == 1) 0 else index+1, id))
                }, pause = { delay(235) }, remove = { id -> manager.cancel(id) })
                if (stack) toast("Preview posted. Lock your phone to see the cards.")
                else if (importance != null && importance < NotificationManager.IMPORTANCE_HIGH)
                    toast("Preview posted without a pop-up: the channel is quiet.")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { toast("Preview unavailable. Check notification settings.") }
            finally { busy = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) runDemo() else toast("Allow LiquidBar notifications to test the preview")
    }
    fun start(n: Int) {
        count = n
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            runDemo() else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Text(if (stack) "Try it on the lock screen" else "S23_hype  ·  hi s23_hype here", color = Color.White, fontSize = 14.sp)
    Text(if (stack) "Preview posts two local cards for 90 seconds. Burst updates three cards. Lock your phone and drag down on the cards."
        else "Local test only. Replies stay on this device. Burst updates three cards 12 times in total.",
        color = Color(0xFFB8C2D7), fontSize = 12.sp)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        TextButton(enabled = !busy, onClick = { start(surface.initialCount) }, modifier = Modifier.weight(1f)) {
            Text(if (stack) "Preview 2 cards" else "Preview")
        }
        TextButton(enabled = !busy, onClick = { start(12) }, modifier = Modifier.weight(1f)) { Text("Burst ×12") }
    }
}
