package com.anonamit.statusdot

import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ChatPage(vm: StatusVM, d: Display, go: (String) -> Unit) {
    val c = d.c
    val ctx = LocalContext.current
    val connected by vm.app.chatConnected.collectAsStateWithLifecycle()
    val access = remember(d.now, connected) { ctx.chatAccess() }
    var draft by remember(c.chat) { mutableStateOf(c.chat) }
    var enableSms by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val profiles = c.profiles.filter { it.enabled && it.id != FREE }
    val selected = c.people.count { (it.selected || it.trusted) && !it.vip && !it.never }
    val hasProfile = profiles.any { it.id in draft.profiles }
    fun change(value: ChatSettings) { draft = value; saved = false }
    fun save() {
        val next = draft
        vm.save { old -> old.copy(chat = next.copy(since = vm.time.now)) }
        saved = true
    }
    if (enableSms) Confirm("Allow paid SMS fallback?",
        "If a verified direct chat has no reply action, send one carrier SMS to the same selected saved +91 number. This reveals your SIM number. Carrier charges and multipart limits apply. No SMS follows an attempted WhatsApp reply.",
        "Allow fallback", { enableSms = false }) { change(draft.copy(fallback = true)) }
    if (confirm) Confirm("Save automatic replies?",
        "New events in the selected apps and profiles can trigger one reply to a selected saved contact. " +
            (if (draft.fallback) "Paid SMS fallback is on. " else "SMS fallback is off. ") +
            (if (c.enabled) "The master switch is on." else "Enable Automation separately after saving."),
        "Save rules", { confirm = false }) { save() }
    Page {
        Heading("WhatsApp replies")
        Hint("Use your current status to reply to selected saved contacts. Calls keep ringing normally. Changes take effect when saved. AI mode uses its own reply rules.")
        Panel {
            Label("Notification access")
            Text(when {
                !access -> "Needs setup"
                connected -> "Listener connected"
                else -> "Access granted · Waiting for Android"
            })
            Hint("Android can share notifications from all apps, including private messages. StatusDot ignores other apps, uses sender metadata and checks for automated messages locally. AI mode saves encrypted conversation text for up to seven days. Fixed replies never save incoming text.")
            Link("Open notification access") {
                ctx.launchVisible(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            Hint("Only grant access if comfortable. Android may restrict notification access for sideloaded apps. You can revoke it here at any time.")
            Hint("Contacts · " + if (d.caps.access.contacts) "Allowed" else "Needs setup")
            Link("Access & automation") { go("Access") }
            Link("WhatsApp simulator") { go("ChatTest") }
        }
        Panel {
            Label("Channels")
            Toggle("Automatic WhatsApp replies", draft.enabled) { change(draft.copy(enabled = it)) }
            Toggle("WhatsApp", draft.personal) { change(draft.copy(personal = it)) }
            Toggle("WhatsApp Business", draft.business) { change(draft.copy(business = it)) }
            Toggle("Direct messages", draft.messages, "Groups, summaries and unverified senders are skipped.") {
                change(draft.copy(messages = it))
            }
            Toggle("Incoming and missed calls", draft.calls, "Best effort. Requires Android to identify a direct caller. A reply can go out before you answer.") {
                change(draft.copy(calls = it))
            }
            Toggle("SMS when Reply is missing", draft.fallback,
                "Only with immediate SMS enabled for that profile. Uses its SIM and SMS limits. No second attempt after an uncertain handoff.") { on ->
                if (on) enableSms = true else change(draft.copy(fallback = false))
            }
            if (draft.fallback) {
                Hint(if (d.caps.access.sms) "Send SMS allowed · Check the outgoing SIM" else "Send SMS access missing · Fallback will be skipped")
            }
        }
        Panel {
            Label("Recipients")
            Text("$selected selected or trusted")
            Hint("Mark saved Indian mobiles Selected or Trusted to allow replies. VIP and Never text always win. No name matching or numbers from message text.")
            Link("Choose people") { go("People") }
            if(c.ai.enabled) Hint("AI Replies applies its own reply count and gap. Profiles that explicitly allow unknown replies also permit verified unsaved numbers. Carrier fallback stays limited to selected saved contacts.")
            else Hint("One reply per person per session across both WhatsApp apps, with at least 15 minutes between replies. The profile cooldown also applies.")
        }
        Panel {
            Label("Active profiles")
            Hint("WhatsApp triggers are independent of SIM call rules. Language, text and time sharing come from each profile.")
            for (p in profiles) Toggle(p.name, p.id in draft.profiles,
                if (draft.fallback && p.timing != Timing.FIRST) "SMS fallback unavailable" else null) { on ->
                change(draft.copy(profiles = if (on) draft.profiles + p.id else draft.profiles - p.id))
            }
        }
        if (draft.enabled && (!draft.personal && !draft.business || !draft.messages && !draft.calls || !hasProfile))
            Hint("Choose at least one app, event type and profile.")
        if (draft.enabled && selected == 0) Hint("No recipients yet. Add a person before expecting replies.")
        Primary("Save WhatsApp rules", true,
            !draft.enabled || ((draft.personal || draft.business) && (draft.messages || draft.calls) && hasProfile)) {
            if (draft.enabled) confirm = true else save()
        }
        if (saved && c.chat.copy(since = 0) == draft.copy(since = 0)) Hint("Rules saved")
        if (!c.enabled) Link("Review and enable automation") { go("Access") }
        if (c.paused) Hint("Pause all is active")
        Hint("Delivery depends on WhatsApp’s notification format, phone permissions and connectivity. A requested reply does not confirm delivery.")
    }
}

@Composable
fun ChatTestPage(d: Display) {
    var profile by remember { mutableStateOf(SLEEP) }
    var business by remember { mutableStateOf(false) }
    var event by remember { mutableStateOf(ChatEvent.MESSAGE) }
    var path by remember { mutableStateOf(ReplyPath.DIRECT) }
    var contact by remember { mutableStateOf(Kind.TRUSTED) }
    var group by remember { mutableStateOf(false) }
    var sms by remember { mutableStateOf(true) }
    var fallback by remember { mutableStateOf(d.c.chat.fallback) }
    var repeated by remember { mutableStateOf(false) }
    val p = d.c.profile(profile)
    val session = if (d.s.profile == profile) d.s else Session(profile, d.now, d.now + HOUR, d.z.id, "demo")
    val rules = ChatSettings(enabled = true, personal = true, business = true, messages = true,
        calls = true, fallback = fallback, profiles = setOf(profile))
    val peer = Person("demo", "••••", selected = contact == Kind.SELECTED, trusted = contact == Kind.TRUSTED,
        vip = contact == Kind.VIP)
    val simulated = d.c.copy(people = listOf(peer), enabled = true, paused = false, chat = rules)
    val input = ChatInput(if (business) BUSINESS_APP else PERSONAL_APP, event, d.now,
        if (contact == Kind.UNKNOWN) null else "demo", path, contact != Kind.UNKNOWN,
        if (group) "Group conversation skipped" else null, sms = sms)
    val demoLog = if (repeated) listOf(Charge("demo", d.now - 60000, 0, session.id)) else emptyList()
    val decision = chatDecision(simulated, session, input, d.now, d.z, d.use24, demoLog)
    Page {
        Heading("WhatsApp simulator")
        Hint("Offline example · No access needed. Assumes the selected trigger, profile and automation are on, a working SIM and empty SMS quotas. Uses the current status end or a one-hour example.")
        Panel {
            Label("Profile")
            Options(d.c.profiles.filter { it.enabled && it.id != FREE }.map { it.id }, profile, { d.c.profile(it).name }) { profile = it }
            Toggle("WhatsApp Business", business) { business = it }
            Options(ChatEvent.entries, event, { it.label }) { event = it }
            Label("Contact")
            Options(Kind.entries, contact, { it.name.lowercase() }) { contact = it }
            Toggle("Group", group) { group = it }
            Toggle("Already replied", repeated) { repeated = it }
            Label("Notification reply")
            Options(ReplyPath.entries, path, { it.name.lowercase() }) { path = it }
            Toggle("Simulate SMS fallback", fallback) { fallback = it }
            Toggle("Simulate SMS access", sms) { sms = it }
        }
        Panel {
            Label("${decision.route.name} · ${p.name}")
            Text(decision.reason)
            decision.body?.let { Text(it) }
            if (decision.route == ChatRoute.SMS) Hint("${decision.parts} estimated carrier SMS part(s)")
            Hint("Real replies · 0")
        }
    }
}
