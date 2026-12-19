package com.anonamit.statusdot

import kotlinx.serialization.Serializable
import java.time.ZoneId

@Serializable
data class ChatSettings(
    val enabled: Boolean = false,
    val personal: Boolean = true,
    val business: Boolean = false,
    val messages: Boolean = true,
    val calls: Boolean = false,
    val fallback: Boolean = false,
    val profiles: Set<String> = setOf(SLEEP),
    val since: Long = 0L
) {
    fun accepts(pkg: String) = when (pkg) {
        PERSONAL_APP -> personal
        BUSINESS_APP -> business
        else -> false
    }
}

const val PERSONAL_APP = "com.whatsapp"
const val BUSINESS_APP = "com.whatsapp.w4b"
const val CHAT_TTL = 30_000L

enum class ChatEvent(val label: String) {
    MESSAGE("Message"), INCOMING("Incoming call"), MISSED("Missed call")
}
enum class ReplyPath { DIRECT, MISSING, UNSAFE }
enum class ChatRoute { SKIP, WHATSAPP, SMS }

fun autoNotice(language: Language) = when (language) {
    Language.HI -> "यह StatusDot का स्वचालित जवाब है।"
    Language.ROM -> "Yeh StatusDot ka automated reply hai."
    else -> "This is an automated reply from StatusDot."
}

fun isVoiceNote(text:String,mime:String?):Boolean =
    mime?.startsWith("audio/",true)==true ||
        Regex("""^(?:🎤|🎙️?|🔊)?\s*(?:voice (?:note|message)|वॉइस (?:नोट|मैसेज)|वॉयस मैसेज)(?:\s*[·(]?\d{1,2}:\d{2}\)?)?$""",RegexOption.IGNORE_CASE)
            .matches(text.trim())

fun automatedInput(value: CharSequence?): Boolean {
    val start = value?.take(150)?.toString()?.trimStart() ?: return false
    return start.startsWith("StatusDot AI",true) || start.contains("StatusDot",true) && start.contains("AI",true) || Language.entries.any { start.startsWith(autoNotice(it), true) } ||
        listOf("auto-reply", "automatic reply", "automated reply", "this is an automated",
            "this is an automatic", "[auto-reply]", "out of office").any { start.startsWith(it, true) }
}

fun automatic(body: String?, language: Language): String? {
    val text = body?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val marker = autoNotice(language)
    return if (text.startsWith(marker)) text else "$marker\n$text"
}

// Only structured identities from the notifying app. A display name, conversation
// title, message body or digits embedded in an opaque notification ID never qualify.
private val directJid = Regex("""([0-9]{12})@s\.whatsapp\.net""")
fun chatPeer(uri: String?, key: String?, shortcut: String?): String? {
    val candidates = mutableSetOf<String>()
    if (uri != null && uri.startsWith("tel:")) {
        val raw = uri.removePrefix("tel:")
        if (!raw.matches(Regex("""\+91[0-9 ()-]{10,18}"""))) return null
        candidates += Mobile.normalize(raw) ?: return null
    }
    for (token in listOfNotNull(key, shortcut)) {
        if ('@' !in token) continue
        val digits = directJid.matchEntire(token)?.groupValues?.get(1) ?: return null
        candidates += Mobile.normalize("+$digits") ?: return null
    }
    return candidates.singleOrNull()
}

data class ChatInput(
    val app: String, val type: ChatEvent, val at: Long, val key: String?,
    val path: ReplyPath, val saved: Boolean, val rejected: String? = null,
    val access: Boolean = true, val sms: Boolean = false, val simProblem: String? = null
)
data class ChatDecision(
    val reason: String, val route: ChatRoute = ChatRoute.SKIP,
    val body: String? = null, val parts: Int = 0, val language: Language? = null
)

fun chatDecision(
    c: Config, session: Session, input: ChatInput, now: Long, zone: ZoneId, use24: Boolean,
    chatLog: List<Charge> = emptyList(), smsLog: List<Charge> = emptyList(),
    divide: (String) -> Int = ::estimateParts
): ChatDecision {
    val rules = c.chat
    val p = c.profile(session.profile)
    fun skip(reason: String) = ChatDecision(reason)
    if (!c.enabled || !rules.enabled || c.paused) return skip("Automation off or paused")
    if (!input.access || !rules.accepts(input.app)) return skip("App or access unavailable")
    if (input.type == ChatEvent.MESSAGE && !rules.messages) return skip("Message rules off")
    if (input.type != ChatEvent.MESSAGE && !rules.calls) return skip("Call rules off")
    if (input.at < rules.since || now - input.at !in 0 until CHAT_TTL ||
        !session.active(input.at) || !session.active(now)) return skip("Stale event or expired status")
    if (p.id == FREE || p.id !in rules.profiles) return skip("Inactive profile")
    input.rejected?.let { return skip(it) }
    val key = input.key ?: return skip("No verified +91 number")
    if (!input.saved) return skip("Not a saved contact")
    val person = c.people.singleOrNull { it.key == key } ?: return skip("Not selected")
    if (person.vip || person.never) return skip("VIP or Never text")
    if (!person.selected && !person.trusted) return skip("Not selected")
    if (input.path == ReplyPath.UNSAFE) return skip("Ambiguous or protected reply action")
    if (chatLog.any { it.key == key && it.session == session.id }) return skip("Already replied this session")
    val cooldown = maxOf(15, p.cooldown ?: c.cooldown) * 60_000L
    if ((chatLog + smsLog).any { it.key == key && it.at > now - cooldown }) return skip("Reply cooldown")
    val kind = if (person.trusted) Kind.TRUSTED else Kind.SELECTED
    val language = person.language ?: p.language
    val body = automatic(render(p, language, kind, session.end, now, zone, use24), language)
        ?: return skip("Invalid template")
    if (body.length > 2000) return skip("Shorten the reply to 2,000 characters")
    if (input.path == ReplyPath.DIRECT) {
        return ChatDecision("WhatsApp direct reply", ChatRoute.WHATSAPP, body, language = language)
    }
    if (!rules.fallback) return skip("No inline reply · SMS fallback off")
    if (p.timing != Timing.FIRST) return skip("SMS fallback requires immediate SMS in this profile")
    if (!input.sms) return skip("Automatic SMS access unavailable")
    input.simProblem?.let { return skip(it) }
    val parts = divide(body)
    quota(c, p, session, smsLog, key, now, zone, parts)?.let { return skip(it) }
    return ChatDecision("No inline reply · SMS fallback", ChatRoute.SMS, body, parts, language)
}
