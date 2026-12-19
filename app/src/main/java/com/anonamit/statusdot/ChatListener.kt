package com.anonamit.statusdot

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

fun Context.chatAccess(): Boolean = runCatching {
    service<NotificationManager>().isNotificationListenerAccessGranted(
        ComponentName(this, ChatListener::class.java)
    )
}.getOrDefault(false)

internal data class Inline(val intent: PendingIntent, val input: RemoteInput, val needsUnlock: Boolean) {
    fun submit(context: Context, text: String) {
        val fill = Intent()
        val results = Bundle().apply { putCharSequence(input.resultKey, text) }
        RemoteInput.addResultsToIntent(arrayOf(input), fill, results)
        intent.send(context, 0, fill)
    }
}

internal data class Signal(
    val type: ChatEvent, val at: Long, val peer: String? = null,
    val rejected: String? = null, val path: ReplyPath = ReplyPath.MISSING, val reply: Inline? = null,
    val text:String="", val voice:Boolean=false
) {
    fun matches(other: Signal): Boolean =
        text==other.text && voice==other.voice && type == other.type && peer == other.peer && at == other.at && path == other.path &&
        rejected == null && other.rejected == null && reply?.intent == other.reply?.intent &&
        reply?.input?.resultKey == other.reply?.input?.resultKey &&
        reply?.needsUnlock == other.reply?.needsUnlock
}

private fun Context.extractChat(sbn: StatusBarNotification) =
    extractChat(sbn.notification, sbn.packageName, sbn.postTime)

@Suppress("DEPRECATION")
internal fun Context.extractChat(n: Notification, source: String, posted: Long): Signal? {
    if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
    val shortcut = n.shortcutId
    val signal = when (n.category) {
        Notification.CATEGORY_MESSAGE -> {
            val type = ChatEvent.MESSAGE
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
                ?: return Signal(type, posted, rejected = "No direct message details")
            if (style.isGroupConversation || style.conversationTitle != null ||
                n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) {
                return Signal(type, posted, rejected = "Group conversation skipped")
            }
            val message = style.messages.lastOrNull() ?: return null
            val sender = message.person ?: return null // outgoing reply or redacted sender
            if (sender.isBot || automatedInput(message.text)) {
                return Signal(type, message.timestamp, rejected = "Automated message skipped")
            }
            val peer = chatPeer(sender.uri, sender.key, shortcut)
            val inconsistent = style.messages.mapNotNull { it.person }.any {
                chatPeer(it.uri, it.key, shortcut) != peer
            }
            if (peer == null || inconsistent) {
                return Signal(type, message.timestamp, rejected = "Missing or conflicting sender number")
            }
            val text=message.text?.toString()?.take(4096).orEmpty()
            val voice=isVoiceNote(text,message.dataMimeType)
            if(!voice && text.isBlank())return null
            Signal(type, message.timestamp, peer,text=if(voice) "" else text,voice=voice)
        }
        Notification.CATEGORY_CALL, Notification.CATEGORY_MISSED_CALL -> {
            val missed = n.category == Notification.CATEGORY_MISSED_CALL
            val type = if (missed) ChatEvent.MISSED else ChatEvent.INCOMING
            // CallStyle records incoming as 1. Avoid inferring direction from a translated title.
            if (!missed && n.extras.getInt("android.callType", 0) != 1) {
                return Signal(type, posted, rejected = "Call direction unavailable")
            }
            if (n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) ||
                n.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) != null) {
                return Signal(type, posted, rejected = "Group call skipped")
            }
            val callers = n.extras.getParcelableArrayList<android.app.Person>(Notification.EXTRA_PEOPLE_LIST).orEmpty()
            val callPerson = n.extras.getParcelable<android.app.Person>("android.callPerson")
            val people = callers + listOfNotNull(callPerson)
            // A caller in a group call is not necessarily the target chat. Require independent
            // direct-chat evidence and explicit caller metadata, both naming the same mobile.
            val peer = chatPeer(null, null, shortcut)
            if (peer == null || callers.size > 1 || people.isEmpty() ||
                people.any { it.isBot || chatPeer(it.uri, it.key, null) != peer }) {
                return Signal(type, posted, rejected = "No unique one-to-one caller match")
            }
            Signal(type, n.`when`, peer)
        }
        else -> return null
    }
    val actions = n.actions.orEmpty().filter {
        !it.remoteInputs.isNullOrEmpty() || it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY
    }
    if (actions.isEmpty()) return signal
    val unsafe = signal.copy(path = ReplyPath.UNSAFE)
    val action = actions.singleOrNull() ?: return unsafe
    if (action.semanticAction != Notification.Action.SEMANTIC_ACTION_REPLY &&
        action.semanticAction != Notification.Action.SEMANTIC_ACTION_NONE) return unsafe
    val input = action.remoteInputs?.singleOrNull()?.takeIf { it.allowFreeFormInput } ?: return unsafe
    val target = action.actionIntent ?: return unsafe
    if (target.creatorPackage != source ||
        target.creatorUid != packageManager.getApplicationInfo(source, 0).uid) return unsafe
    if (Build.VERSION.SDK_INT >= 31 && (target.isImmutable || target.isActivity)) return unsafe
    val auth = Build.VERSION.SDK_INT >= 31 && action.isAuthenticationRequired
    if (auth && service<KeyguardManager>().isDeviceLocked) return unsafe
    return signal.copy(path = ReplyPath.DIRECT, reply = Inline(target, input, auth))
}

/** Inspect only new events from the two opted-in packages. No notification replay on bind. */
class ChatListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var connectedAt = Long.MAX_VALUE

    override fun onListenerConnected() {
        connectedAt = graph.time.now
        graph.chatConnected.value = true
    }

    override fun onListenerDisconnected() {
        connectedAt = Long.MAX_VALUE
        graph.chatConnected.value = false
    }

    override fun onDestroy() {
        scope.cancel()
        connectedAt = Long.MAX_VALUE
        graph.chatConnected.value = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != PERSONAL_APP && sbn.packageName != BUSINESS_APP) return
        if (sbn.user != Process.myUserHandle() || sbn.postTime < connectedAt) return
        val config = graph.state.value ?: return
        if (!config.enabled || config.paused || !config.chat.enabled || !config.chat.accepts(sbn.packageName)) return
        val category = sbn.notification.category
        if (category == Notification.CATEGORY_MESSAGE && !config.chat.messages) return
        if (category != Notification.CATEGORY_MESSAGE && !config.chat.calls) return
        scope.launch {
            runCatching { handle(sbn, config) }.onFailure {
                graph.fault.value = "WhatsApp notification unavailable. Check access and History. No automatic retry."
            }
        }
    }

    private fun current(sbn: StatusBarNotification, signal: Signal): Signal? {
        if (!scope.isActive || !graph.chatConnected.value || !chatAccess() ||
            signal.at < connectedAt || graph.time.now - sbn.postTime !in 0 until CHAT_TTL) return null
        val live = getActiveNotifications(arrayOf(sbn.key))?.singleOrNull() ?: return null
        if (live.packageName != sbn.packageName || live.user != sbn.user ||
            live.postTime != sbn.postTime || live.key != sbn.key) return null
        return extractChat(live)?.takeIf { it.matches(signal) }
    }

    private fun handle(sbn: StatusBarNotification, config: Config) {
        val app = graph
        val phone = app.phone
        val now = app.time.now
        if (!phone.unlocked || !phone.contacts || !chatAccess() ||
            now - sbn.postTime !in 0 until CHAT_TTL) return
        val session = app.resolve(config, now)
        if (session.profile == FREE || session.profile !in config.chat.profiles) return
        val profile = config.profile(session.profile)
        val event = extractChat(sbn) ?: return
        if (event.at < connectedAt || now - event.at !in 0 until CHAT_TTL) return
        if(config.ai.enabled) {
            if(event.at<config.chat.since || event.at<config.ai.since)return
            if(event.rejected!=null && !event.rejected.contains("sender number") &&
                !event.rejected.contains("caller match") && !event.rejected.contains("message details")) return
            val number=event.peer?.let{phone.safe(it)}
            val via=if(sbn.packageName==BUSINESS_APP) Pathway.BUSINESS else Pathway.WA
            val caller=event.type!=ChatEvent.MESSAGE
            val identity=number ?: sbn.key
            val id="chat:ai:"+app.vault.hash("${sbn.packageName}/$identity/${event.type}/${event.at}/${event.text}/${event.voice}")
            if(number==null) {
                val unavailable=Inbound(id,app.vault.hash(sbn.key),"","Unidentified WhatsApp contact",
                    Kind.UNKNOWN,event.at,via,message="[Sender unavailable]",call=caller,sms=false,
                    blocked="No verified sender · no reply")
                app.assistant.run(config,session,unavailable)
                return
            }
            val source=app.assistant.identity(config,number,id,event.at,via,event.text) ?: return
            if(source.kind !in listOf(Kind.TRUSTED,Kind.SELECTED) &&
                !(source.kind==Kind.UNKNOWN && profile.generic && profile.audience==Audience.ALL))return
            val fallback=event.path==ReplyPath.MISSING && config.chat.fallback &&
                profile.timing==Timing.FIRST && source.kind!=Kind.UNKNOWN
            val blocked=when {
                event.path==ReplyPath.UNSAFE -> "Protected or ambiguous reply"
                event.path==ReplyPath.MISSING && !fallback -> "No reply action · SMS fallback unavailable"
                else -> null
            }
            val incoming=source.copy(voice=event.voice,call=caller,sms=fallback,blocked=blocked)
            app.assistant.run(config,session,incoming,extra={current(sbn,event)!=null},
                direct=if(event.path!=ReplyPath.DIRECT)null else { text ->
                    checkNotNull(current(sbn,event)?.reply).submit(this,text)
                })
            return
        }
        val channel = if (sbn.packageName == BUSINESS_APP) "WhatsApp Business" else "WhatsApp"
        val number = event.peer?.let { phone.safe(it) }
        val key = number?.let { app.vault.hash(it) }
        val stamp = key ?: app.vault.hash(sbn.key)
        val id = "chat:" + app.vault.hash("${sbn.packageName}/$stamp/${event.type}/${event.at}")
        if (app.dao.attempt(id) != null) return
        val selected = key != null && config.people.any { it.key == key && (it.selected || it.trusted) }
        val saved = selected && phone.saved(number)
        val mayUseSms = config.chat.fallback && event.path == ReplyPath.MISSING &&
            event.rejected == null && saved && profile.timing == Timing.FIRST
        val sim = if (mayUseSms) phone.sim(profile.sim ?: config.sim) else null
        val input = ChatInput(sbn.packageName, event.type, event.at, key, event.path, saved,
            event.rejected, sms = mayUseSms && phone.sms, simProblem = sim?.problem)
        val record = Record(id, event.at, number?.let { "•••• " + it.takeLast(4) } ?: "Private",
            profile.name, "—", channel, "$channel · ${event.type.label}", "Checking access", "SKIPPED")
        val attempt = Attempt(id, key ?: stamp, event.at)
        var reserved: ChatDecision? = null
        synchronized(app) {
            if (app.read().revision != config.revision || app.resolve(config, app.time.now) != session) return
            app.db.runInTransaction {
                if (app.dao.claim(attempt) == -1L) return@runInTransaction
                val time = app.time.now
                val d = chatDecision(config, session, input, time, app.time.zone(), phone.use24,
                    app.dao.chatReservations().ledger(), app.dao.charges().ledger()) { text ->
                    if (sim == null) 0 else phone.manager(sim.id).divideMessage(text).size
                }
                if (d.route == ChatRoute.SKIP) {
                    app.dao.record(record.copy(reason = d.reason))
                    return@runInTransaction
                }
                // Zero SMS parts for direct replies. SMS fallback shares the actual SIM ledger.
                app.dao.update(attempt.copy(parts = d.parts, chargedAt = time, session = session.id))
                app.dao.record(record.copy(language = d.language!!.label,
                    sim = if (d.route == ChatRoute.SMS) sim!!.label else channel,
                    result = if (d.route == ChatRoute.SMS) "QUEUED" else "UNKNOWN",
                    parts = d.parts, reason = d.reason, sent = "?".repeat(d.parts),
                    delivery = "?".repeat(d.parts), handoff = time))
                reserved = d
            }
        }
        val d = reserved ?: return
        fun mark(result: String, reason: String) {
            app.db.runInTransaction {
                app.dao.record(id)?.takeIf { it.result == "UNKNOWN" || it.result == "QUEUED" }?.let {
                    app.dao.record(it.copy(result = result, reason = reason))
                }
            }
        }
        var attempted = false
        try {
            if (number == null || !phone.contacts || phone.safe(number) != number || !phone.saved(number)) {
                return mark("SKIPPED", "Contact changed")
            }
            val live = current(sbn, event) ?: return mark("SKIPPED", "Notification changed or unavailable")
            synchronized(app) {
                val sms = d.route == ChatRoute.SMS
                val finalSim = if (sms) phone.sim(profile.sim ?: config.sim) else null
                val active = app.resolve(config, app.time.now)
                val at = app.time.now
                val version = app.read().revision
                if (!scope.isActive || !phone.unlocked || !phone.contacts || !chatAccess() ||
                    !app.chatConnected.value || event.at < connectedAt || app.dao.record(id) == null ||
                    !fresh(at, event.at, null, active, session, version, config.revision) ||
                    (sms && (!phone.sms || finalSim?.id != sim?.id || finalSim?.problem != null))) {
                    return mark("SKIPPED", "Access, SIM or session changed")
                }
                val person = config.people.single { it.key == key }
                val kind = if (person.trusted) Kind.TRUSTED else Kind.SELECTED
                val language = person.language ?: profile.language
                val text = automatic(render(profile, language, kind, session.end, at, app.time.zone(), phone.use24), language)
                if (text == null || text != d.body || !active.active(app.time.now)) {
                    return mark("SKIPPED", "Preview or expiry changed")
                }
                if (sms) {
                    if (phone.manager(sim!!.id).divideMessage(text).size != d.parts)
                        return mark("SKIPPED", "SMS part count changed")
                    attempted = true
                    app.carrier.submit(id, number, sim.id, text)
                } else {
                    val inline = live.reply ?: return mark("SKIPPED", "No safe reply action")
                    attempted = true
                    inline.submit(this, text)
                    mark("REQUESTED", "Reply requested · WhatsApp delivery unconfirmed")
                }
            }
        } catch (_: Exception) {
            if (attempted) mark("UNKNOWN", "Uncertain handoff · no retry or second channel")
            else mark("SKIPPED", "Could not recheck notification or access")
        }
    }
}
