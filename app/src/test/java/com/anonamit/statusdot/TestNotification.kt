package com.anonamit.statusdot

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.app.Application
import android.os.Bundle
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

// Build synthetic Notification objects only. No listener grant, posting or PendingIntent.send.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TestNotification {
    private val context get() = RuntimeEnvironment.getApplication()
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
            // Robolectric 4.14 leaves the creator UID at 0 until the test supplies the sender.
            shadowOf(requireNotNull(target)).setCreatorUid(context.applicationInfo.uid)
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
        // A matching package with a mismatched creator UID must still be rejected.
        shadowOf(requireNotNull(n.actions.single().actionIntent)).setCreatorUid(context.applicationInfo.uid + 1)
        assertEquals(ReplyPath.UNSAFE, context.extractChat(n, context.packageName, now)!!.path)
    }
    @Test fun multipleReplyActionsMustNotEnableSmsFallback() {
        val ambiguous = sample(action = true)
        val action = ambiguous.actions.single()
        ambiguous.actions = arrayOf(action, action)
        val result = context.extractChat(ambiguous, context.packageName, now)!!
        assertEquals(ReplyPath.UNSAFE, result.path)
        assertNull(result.reply)
    }

    @Test fun aiExtractsTextAndDetectsVoiceWithoutDownloadingAudio() {
        val text=context.extractChat(sample(body="My train is late"),PERSONAL_APP,now)!!
        assertEquals("My train is late",text.text)
        assertFalse(text.voice)
        val audio=context.extractChat(sample(body="🎤 Voice message (0:15)"),PERSONAL_APP,now)!!
        assertTrue(audio.voice)
        assertEquals("",audio.text)
        assertFalse(text.matches(audio))
        assertTrue(isVoiceNote("","audio/ogg"))
        assertFalse(isVoiceNote("I got your voice message",null))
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

    private fun call(missed: Boolean, number: String, id: String?): Notification {
        val caller = android.app.Person.Builder().setName("Test").setUri("tel:$number").build()
        val info = Bundle().apply {
            putParcelable("android.callPerson", caller)
            putInt("android.callType", 1)
        }
        return Notification.Builder(context, "offline")
            .setSmallIcon(R.drawable.ic_status)
            .setCategory(if (missed) Notification.CATEGORY_MISSED_CALL else Notification.CATEGORY_CALL)
            .setShortcutId(id)
            .setExtras(info)
            .setWhen(now)
            .build()
    }

    @Test fun callsRequireBothMetadataSourcesAndNeverMatchByName() {
        val id = "919876543210@s.whatsapp.net"
        for (missed in listOf(false, true)) {
            val notification = call(missed, "+919876543210", id)
            val signal = context.extractChat(notification, BUSINESS_APP, now)!!
            assertEquals(if (missed) ChatEvent.MISSED else ChatEvent.INCOMING, signal.type)
            assertEquals("+919876543210", signal.peer)
            assertEquals(ReplyPath.MISSING, signal.path)
            assertNull(context.extractChat(call(missed, "+919876543210", null), PERSONAL_APP, now)!!.peer)
            assertNull(context.extractChat(call(missed, "+919876543211", id), PERSONAL_APP, now)!!.peer)
            assertNull(context.extractChat(call(missed, "+919876543210", "123@g.us"), PERSONAL_APP, now)!!.peer)
        }
        val outgoing = call(false, "+919876543210", id)
        outgoing.extras.putInt("android.callType", 2)
        assertNull(context.extractChat(outgoing, PERSONAL_APP, now)!!.peer)
    }

    @Test fun roomDistinguishesChatReservationsFromPhoneCalls() {
        val database = androidx.room.Room.inMemoryDatabaseBuilder(context, Store::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = database.queries()
            val direct = Attempt("chat:one", "number-key", now, chargedAt = now, session = "s")
            assertTrue(dao.claim(direct) != -1L)
            assertEquals(-1L, dao.claim(direct))
            assertTrue(dao.charges().isEmpty())
            assertEquals(1, dao.chatReservations().size)
            dao.claim(direct.copy(id = "chat:two", parts = 2))
            assertEquals(2, dao.charges().single().parts)
            assertEquals(2, dao.chatReservations().size)
            assertEquals(0, dao.concurrent(now - 1, now + 1))
            dao.claim(Attempt("regular", "number-key", now))
            assertEquals(1, dao.count("number-key", now - 10, now))
            assertEquals(1, dao.concurrent(now - 1, now + 1))
            // After three days, keep both routes for a status with no end time.
            dao.prune(now + 1, "s")
            assertEquals(2, dao.chatReservations().size)
            assertNotNull(dao.attempt("chat:one"))
            assertNull(dao.attempt("regular"))
            dao.prune(now + 1, "next-status")
            assertTrue(dao.chatReservations().isEmpty())
        } finally {
            database.close()
        }
    }
}
