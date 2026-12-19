package com.anonamit.statusdot

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

// Build synthetic Notification objects only. No listener grant, posting or PendingIntent.send.
@RunWith(AndroidJUnit4::class)
class ChatParsingTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = System.currentTimeMillis()
    private fun sample(group: Boolean = false, body: String = "Test", action: Boolean = false,
                       uri: String? = "tel:+919876543210"): Notification {
        val self = android.app.Person.Builder().setName("Me").build()
        val sender = android.app.Person.Builder().setName("Example").setUri(uri).build()
        val style = Notification.MessagingStyle(self)
            .addMessage(Notification.MessagingStyle.Message(body, now, sender))
            .setGroupConversation(group)
        if (group) style.setConversationTitle("Test group")
        val n = Notification.Builder(context, "offline").setSmallIcon(R.drawable.ic_status)
            .setCategory(Notification.CATEGORY_MESSAGE).setStyle(style)
        if (action) {
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val inert = Intent().setClassName(context, "example.test.NonexistentReceiver")
            val target = PendingIntent.getBroadcast(context, 43, inert, mutable or PendingIntent.FLAG_ONE_SHOT)
            val input = RemoteInput.Builder("test").build()
            n.addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Reply", target)
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).addRemoteInput(input).build())
        }
        return n.build()
    }
    @Test fun replyRouteIsBoundToThePostingPackage() {
        val n = sample(action = true)
        val direct = context.extractChat(n, context.packageName, now)!!
        assertEquals("+919876543210", direct.peer)
        assertEquals(ReplyPath.DIRECT, direct.path)
        assertEquals(ReplyPath.UNSAFE, context.extractChat(n, PERSONAL_APP, now)!!.path)
        assertEquals(ReplyPath.MISSING, context.extractChat(sample(), PERSONAL_APP, now)!!.path)
    }
    @Test fun privateOrAmbiguousEventsAreRejected() {
        for (n in listOf(sample(group = true), sample(uri = null, body = "+919876543210"),
            sample(body = autoNotice(Language.EN)))) {
            val signal = context.extractChat(n, PERSONAL_APP, now)
            assertTrue(signal == null || signal.rejected != null)
        }
        val summary = sample().apply { flags = flags or Notification.FLAG_GROUP_SUMMARY }
        assertNull(context.extractChat(summary, PERSONAL_APP, now))
    }
}
