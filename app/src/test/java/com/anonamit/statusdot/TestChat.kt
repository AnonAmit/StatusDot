package com.anonamit.statusdot

import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TestChat {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = 1_800_000_000_000L
    private val session = Session(SLEEP, now - 1000, now + HOUR, zone.id, "sleep")
    private val contact = Person("peer", "••••", trusted = true)
    private val rules = ChatSettings(enabled = true, calls = true, fallback = true)
    private val config = Config(enabled = true, manual = session, people = listOf(contact), chat = rules)
    private val message = ChatInput(PERSONAL_APP, ChatEvent.MESSAGE, now, "peer",
        ReplyPath.DIRECT, saved = true, sms = true)
    private val missing = message.copy(path = ReplyPath.MISSING)
    private fun decideChat(i: ChatInput = message, c: Config = config) =
        chatDecision(c, session, i, now, zone, true)

    @Test fun existingUsersGetNoNewChannelByDefault() {
        val legacy = Json.decodeFromString<Config>("""{"enabled":true,"onboarded":true}""")
        assertFalse(legacy.chat.enabled)
        assertFalse(legacy.chat.fallback)
        assertFalse(legacy.noticeReviewed)
        assertEquals(ChatRoute.SKIP, decideChat(c = legacy).route)
    }

    @Test fun structuredIdentityOnly() {
        val phone = "+919876543210"
        val direct = "919876543210@s.whatsapp.net"
        assertEquals(phone, chatPeer("tel:$phone", null, null))
        assertEquals(phone, chatPeer(null, direct, null))
        assertEquals(phone, chatPeer("tel:$phone", null, direct))
        assertNull(chatPeer("tel:$phone", null, "123@g.us"))
        assertNull(chatPeer("tel:$phone", "broadcast@broadcast", null))
        assertNull(chatPeer("tel:$phone", null, "919876543211@s.whatsapp.net"))
        assertNull(chatPeer("tel:+18005551234", direct, null))
        assertNull(chatPeer("tel:112", null, null))
        assertNull(chatPeer("Call me at $phone", "Amit", "group"))
        assertNull(chatPeer(null, null, "123@lid"))
    }

    @Test fun labelAppliesToBothChannelsAndAllLanguages() {
        for (language in Language.entries) {
            val c = config.copy(people = listOf(contact.copy(language = language)))
            val direct = decideChat(message, c)
            val fallback = decideChat(missing, c)
            val normal = decide(c, session, CallInput(contact.key, true), now, zone, true)
            assertEquals(ChatRoute.WHATSAPP, direct.route)
            assertEquals(ChatRoute.SMS, fallback.route)
            assertTrue(direct.body!!.startsWith(autoNotice(language) + "\n"))
            assertTrue(automatedInput(direct.body))
            assertEquals(direct.body, fallback.body)
            assertEquals(fallback.body, normal.body)
            assertEquals(0, direct.parts)
            assertEquals(estimateParts(fallback.body!!), fallback.parts)
            assertEquals(fallback.parts, normal.parts)
        }
    }

    @Test fun directReplyHasPriorityWithoutSmsPermissionOrSim() {
        assertEquals(ChatRoute.WHATSAPP, decideChat(message.copy(sms = false, simProblem = "No service")).route)
        assertEquals(ChatRoute.WHATSAPP, decideChat(c = config.copy(simRules = false)).route)
        assertEquals(ChatRoute.SKIP, decideChat(message.copy(path = ReplyPath.UNSAFE)).route)
        assertEquals(ChatRoute.SKIP, decideChat(missing.copy(sms = false)).route)
        assertEquals(ChatRoute.SKIP, decideChat(missing.copy(simProblem = "SIM removed")).route)
        assertEquals(ChatRoute.SKIP, decideChat(missing, config.copy(chat = rules.copy(fallback = false))).route)
        for (timing in Timing.entries.filter { it != Timing.FIRST }) {
            assertEquals(ChatRoute.SKIP, decideChat(missing, config.replace(config.profile(SLEEP).copy(timing = timing))).route)
        }
    }

    @Test fun privacyAndOptOutOverrideBothChannels() {
        for (event in listOf(message, missing)) {
            for (i in listOf(event.copy(key = null), event.copy(saved = false),
                event.copy(rejected = "Group"), event.copy(access = false),
                event.copy(app = "other.app"), event.copy(at = now + 1))) {
                assertNull(decideChat(i).body)
            }
            for (c in listOf(config.copy(enabled = false), config.copy(paused = true),
                config.copy(chat = rules.copy(profiles = emptySet())),
                config.copy(chat = rules.copy(messages = false)),
                config.copy(chat = rules.copy(since = now + 1)))) {
                assertNull(decideChat(event, c).body)
            }
            for (person in listOf(contact.copy(vip = true), contact.copy(never = true), contact.copy(trusted = false))) {
                assertNull(decideChat(event, config.copy(people = listOf(person))).body)
            }
        }
    }

    @Test fun callsBusinessAndTimingAreIndependent() {
        for (call in listOf(ChatEvent.MISSED, ChatEvent.INCOMING)) {
            val i = missing.copy(type = call, app = BUSINESS_APP)
            assertNull(decideChat(i).body)
            val allowed = config.copy(chat = rules.copy(business = true, messages = false))
            assertEquals(ChatRoute.SMS, decideChat(i, allowed).route)
            assertNull(decideChat(i, allowed.copy(chat = rules.copy(business = true, calls = false))).body)
        }
        assertNull(chatDecision(config, session, message, now + CHAT_TTL, zone, false).body)
        assertNull(chatDecision(config, session.copy(end = now), message, now, zone, false).body)
        assertNull(chatDecision(config, session, message.copy(at = session.start - 1), now, zone, false).body)
    }

    @Test fun reservedHandoffsBlockBothPathsAndShareSmsQuota() {
        val charge = Charge("peer", now - 100, 0, session.id)
        for (e in listOf(message, missing)) {
            assertNull(chatDecision(config, session, e, now, zone, true, listOf(charge)).body)
            assertNull(chatDecision(config, session, e, now, zone, true,
                listOf(charge.copy(session = "different"))).body)
            assertNull(chatDecision(config, session, e, now, zone, true,
                smsLog = listOf(charge.copy(parts = 1))).body)
        }
        val full = listOf(Charge("other", now - 1, config.hourly, "other"))
        assertNull(chatDecision(config, session, missing, now, zone, true, smsLog = full).body)
        assertNotNull(chatDecision(config, session, message, now, zone, true, smsLog = full).body)
        assertNull(chatDecision(config, session, missing, now, zone, true) { config.hourly + 1 }.body)
    }

    @Test fun hidingTimeAndSuppressingAutomation() {
        val p = config.profile(SLEEP).copy(share = true, trustedOnly = true)
        val trusted = config.replace(p)
        val time = session.end!!.local(zone).clock(true)
        val selected = trusted.copy(people = listOf(contact.copy(trusted = false, selected = true)))
        assertTrue(decideChat(message, trusted).body!!.contains(time))
        assertFalse(decideChat(missing, selected).body!!.contains(time))
        assertTrue(automatedInput("  Automatic reply: away"))
        assertFalse(automatedInput("Hi, can we talk?"))
    }
}
