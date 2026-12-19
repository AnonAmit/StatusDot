package com.anonamit.statusdot

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

class TestBoundaries {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val now=ZonedDateTime.of(2026,7,7,23,45,0,0,zone).toInstant().toEpochMilli()
    private val c=Config(enabled=true)
    private val caller=CallInput("guest",true)
    private val session=Session(SLEEP,now,now+HOUR,zone.id)
    private val p=c.profile(SLEEP)
    @Test fun staleSurfaceCannotEndEditedSession() {
        val active=c.copy(manual=session)
        val edited=active.perform(session,15,now,zone)
        val current=edited.resolve(now,zone)
        assertEquals(now+HOUR+900000,current.end)
        assertEquals("Sleeping · Tomorrow 01:00",current.label(edited,now,zone,true))
        assertEquals(edited,edited.finish(session))
        assertEquals(FREE,edited.resolve(current.end!!,zone).profile)
        assertNotEquals(session.id,edited.resolve(current.end!!,zone).id)
        assertEquals(session.id,current.id)
    }
    @Test fun slowScreeningLosesRace() {
        val gate=Race()
        val unblock=CountDownLatch(1)
        val sent=AtomicBoolean()
        val lookup=Thread {
            unblock.await()
            if(gate.claim()) sent.set(true)
        }
        lookup.start()
        assertTrue(gate.claim())
        unblock.countDown()
        lookup.join()
        assertFalse(sent.get())
    }
    @Test fun simulatorCannotReachLiveHistory() {
        val fake=Simulator{Access()}
        val event=now+1000
        val d=fake.call(c,session,Kind.SAVED,event,zone,false)
        assertEquals(listOf(d.body),fake.submitted)
        assertTrue(d.body!!.startsWith(autoNotice(Language.BOTH)))
        assertEquals(2,d.parts)
        assertEquals(d,decide(c,session,caller,event,zone,false))
        val changed=c.replace(p.copy(action=Action.RING,timing=Timing.FIRST))
        assertEquals(Action.RING,decide(changed,session,caller,event,zone,false).action)
        assertEquals(Action.SILENCE,decide(c.replace(p.copy(timing=Timing.OFF)),session,caller,event,zone,false).action)
    }
    @Test fun localMidnightAndRollingHour() {
        val ledger=listOf(Charge("guest",now,2,session.id))
        val balance=balance(c,ledger,"guest",now+20*60000,zone)
        assertEquals(20,balance.day)
        assertEquals(3,balance.hour)
        assertEquals(3,balance.person)
        assertEquals(5,balance(c,ledger,"guest",now+HOUR,zone).hour)
        assertEquals("Already replied this session",quota(c,p.copy(once=true),session.extend(60),ledger,"guest",now+HOUR,zone,1))
        assertEquals("Caller cooldown",quota(c,c.profile("Working"),session.copy(profile="Working"),ledger,"guest",now+1,zone,1))
        assertEquals("Daily part limit",quota(c.copy(daily=2),p,session,ledger,"other",now+1,zone,2))
        assertEquals("Caller daily limit",quota(c.copy(perCaller=1,cooldown=1),p,session,ledger,"guest",now+120000,zone,1))
    }
    @Test fun scheduleAndManualBypass() {
        val a=Rule(date="2026-07-07",from=1380,to=60)
        val b=Rule(profile=GAME,date=a.date,from=1380,to=120)
        val cfg=c.copy(rules=listOf(a,b))
        val current=cfg.resolve(now,zone)
        assertEquals(SLEEP,current.profile)
        assertEquals(GAME,cfg.finish(current).resolve(now,zone).profile)
        assertEquals(GAME,cfg.resolve(current.end!!,zone).profile)
        assertEquals(FREE,cfg.copy(manual=session.copy(profile=FREE,end=null)).resolve(now,zone).profile)
        val skipped=cfg.finish(current).rules.first()
        assertNull(skipped.next(now,zone))
        val weekly=a.copy(days=(1..7).toSet())
        val first=weekly.next(now,zone)!!
        val second=weekly.copy(skipped=setOf(first.id)).next(now,zone)!!
        val third=weekly.copy(skipped=setOf(first.id,second.id)).next(now,zone)!!
        assertTrue(third.start>second.start && second.start>first.start)
    }
    @Test fun profileContactAndPrivacy() {
        val known=Person("guest","••••",trusted=true,language=Language.HI)
        val cv=c.copy(people=listOf(known)).replace(p.copy(share=true,audience=Audience.SELECTED,affect=Audience.SAVED))
        val decision=decide(cv,session,caller,now,zone,true)
        assertEquals(Language.HI,decision.language)
        assertTrue(decision.body!!.contains("कल"))
        assertEquals(Action.RING,decide(cv,session,caller.copy(saved=false),now,zone,true).action)
        assertNull(decide(cv,session,caller.copy(saved=false),now,zone,true).body)
        val custom=Profile("id","Reading",custom=true,share=true)
        val key=custom.key(Language.EN,true)
        val template="{status} {day} {date} {available_time} {remaining}"
        val text=render(custom.copy(messages=mapOf(key to template)),Language.EN,Kind.TRUSTED,session.end,now,zone,true)!!
        assertEquals("Reading tomorrow 8 Jul 2026 00:45 1 h",text)
        assertFalse(render(custom,Language.EN,Kind.TRUSTED,null,now,zone,true)!!.contains("00:45"))
    }
    @Test fun verifiedModeNeverInfersAnAnswer() {
        val settings=c.copy(verified=true).replace(p.copy(timing=Timing.REJECTED,action=Action.DECLINE))
        assertNull(decide(settings,session,caller.copy(verified=Outcome.REJECTED),now,zone,true).body)
        val match=Evidence("n",now,"sim",Outcome.MISSED)
        assertEquals(Outcome.UNMATCHED,match(listOf(match),"n",now+5000,"sim"))
        assertEquals(Outcome.UNMATCHED,match(listOf(match),"different",now,"sim"))
        assertEquals(Outcome.BLOCKED,match(listOf(match.copy(result=Outcome.BLOCKED)),"n",now,"sim"))
        assertEquals(Outcome.AMBIGUOUS,match(listOf(match,match.copy(start=now+1500)),"n",now,"sim"))
    }
}
