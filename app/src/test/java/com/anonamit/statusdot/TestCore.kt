package com.anonamit.statusdot

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger

class TestCore {
    private val z=ZoneId.of("Asia/Kolkata")
    private val clock=TimeSource(Clock.fixed(Instant.parse("2026-06-12T18:15:00Z"),z)){z}
    private val start=clock.now
    private val end=clock.choose(450).instant!!
    private val s=Session(SLEEP,start,end,z.id)
    private val p=Profile(SLEEP,action=Action.SILENCE,share=true)
    private val c=Config(enabled=true,manual=s).replace(p)
    private val caller=CallInput("person",true)
    @Test fun night() {
        assertEquals("Tomorrow",relative(end,start,z))
        assertEquals("7 h 45 min",remaining(end-start))
        assertTrue(render(p,Language.BOTH,Kind.TRUSTED,end,start,z,false)!!.contains("tomorrow"))
        val text=render(p,Language.BOTH,Kind.TRUSTED,end,start+85*60000,z,false)!!
        assertFalse(text.contains("tomorrow"))
        assertTrue(text.contains("7:30 AM"))
        assertTrue(text.contains("\nAap"))
        assertEquals("Today",relative(end,start+85*60000,z))
    }
    @Test fun afternoon() {
        val t=end-20*60000
        val a=chooseTime(t,z,1050).instant!!
        assertEquals("Today",relative(a,t,z))
        assertEquals("10 h 20 min",remaining(a-t))
    }
    @Test fun localTime() {
        assertEquals("12:00 AM",clock.choose(0).instant!!.local(z).clock(false))
        assertEquals("12:00 PM",clock.choose(720).instant!!.local(z).clock(false))
        assertEquals(start+24*HOUR,chooseTime(start+1,z,1425).instant)
        assertNotNull(clock.choose(450,start.local(z).toLocalDate()).error)
        assertEquals("02:00",end.local(ZoneOffset.UTC).clock(true))
        val ny=ZoneId.of("America/New_York")
        assertNotNull(chooseTime(0,ny,150,LocalDate.parse("2026-03-08")).error)
        assertNotNull(chooseTime(0,ny,90,LocalDate.parse("2026-11-01")).note)
    }
    @Test fun cutoff() {
        assertEquals(Action.SILENCE,decide(c,s,caller,end-1000,z,false).action)
        for(t in listOf(end,end+1)) {
            assertEquals(Action.RING,decide(c,s,caller,t,z,false).action)
            assertNull(decide(c,s,caller,t,z,false).body)
            assertFalse(fresh(t,end-1000,null,c.resolve(t,z),s,1,1))
        }
        assertEquals(FREE,c.finish(s).resolve(start,z).profile)
        val extended=s.extend(45)
        assertEquals(end+45*60000,extended.end)
        assertFalse(fresh(start,start,null,extended,s,0,0))
        assertFalse(fresh(start,start,null,s,s,3,2))
        assertFalse(fresh(start+30000,start,null,s,s,1,1))
        assertFalse(fresh(start+70000,start,start+10000,s,s,1,1))
        assertTrue(fresh(start+70000,start,start+11000,s,s,1,1))
        assertEquals(GAME,c.copy(manual=Session(GAME,start,null,z.id)).resolve(end,z).profile)
    }
    @Test fun repeatCalls() {
        val sim=Simulator{ Access() }
        fun at(min:Int,id:String) = sim.call(c,s,Kind.TRUSTED,start+min*60000,z,false,id=id)
        assertNotNull(at(0,"a").body)
        assertEquals("Duplicate call",at(0,"a").reason)
        assertEquals("Caller cooldown",at(2,"b").reason)
        assertEquals("Repeat caller bypass",at(4,"c").reason)
        assertEquals(1,sim.submitted.size)
        assertEquals(Action.SILENCE,at(12,"d").action)
    }
    @Test fun destination() {
        val n=Mobile.normalize("9876543210")
        assertEquals("+919876543210",n)
        assertEquals(n,Mobile.normalize("+91 98765 43210"))
        listOf(null,"","112","100","*123#","1900","18001234567","+18005551234","1234567890","9876543210;1","hidden").forEach{assertNull(Mobile.normalize(it))}
    }
    @Test fun privacy() {
        for(e in listOf(caller.copy(safe=false),caller.copy(incoming=false),caller.copy(access=Access(role=false)),caller.copy(access=Access(contacts=false)))) {
            val d=decide(c,s,e,start,z,true)
            assertNull(d.body)
            assertEquals(Action.RING,d.action)
        }
        val sim=Simulator{Access()}
        assertEquals(Action.RING,sim.call(c,s,Kind.VIP,start,z,true).action)
        assertNull(sim.call(c,s,Kind.UNKNOWN,start,z,true).body)
        val unsafe=p.copy(audience=Audience.ALL,generic=true,trustedOnly=false,messages=mapOf(p.key(Language.BOTH,true) to "secret {wake_time}"))
        val d=decide(c.replace(unsafe),s,caller.copy(saved=false),start,z,true)
        assertFalse(d.body!!.contains("secret"))
        assertFalse(d.body.contains("07:30"))
        assertFalse(render(p,Language.EN,Kind.SAVED,end,start,z,false)!!.contains("7:30"))
        assertNull(decide(c.copy(people=listOf(Person("person","",never=true))),s,caller,start,z,true).body)
    }
    @Test fun outcomes() {
        val cv=c.replace(p.copy(timing=Timing.MISSED)).copy(verified=true)
        for(o in Outcome.entries) {
            val d=decide(cv,s,caller.copy(verified=o),start,z,true)
            assertEquals(o==Outcome.MISSED,d.body!=null)
            assertEquals(o==Outcome.NEW,d.wait)
        }
        val r=Evidence("abc",start,"slot",Outcome.REJECTED)
        assertEquals(Outcome.AMBIGUOUS,match(listOf(r,r),"abc",start,null))
        assertEquals(Outcome.UNMATCHED,match(listOf(r),"abc",start,"other"))
        assertEquals(Outcome.REJECTED,match(listOf(r),"abc",start,"slot"))
        assertNotNull(decide(cv.replace(p.copy(timing=Timing.REJECTED)),s,caller.copy(verified=Outcome.REJECTED),start,z,true).body)
        assertFalse(decide(cv,s,caller.copy(access=Access(log=false)),start,z,true).wait)
    }
    @Test fun noFallback() {
        for(a in listOf(Access(sms=false),Access(simProblem="No service"),Access(simProblem="Removed"),Access(simProblem="No default"))) {
            val d=decide(c,s,caller.copy(access=a),start,z,true)
            assertNull(d.body)
            assertEquals(Action.SILENCE,d.action)
        }
        assertEquals(Result.PARTIAL,aggregate("10","??"))
        assertEquals(Result.SENT,aggregate("11","??"))
        assertEquals(Result.DELIVERED,aggregate("11","11"))
        assertEquals(Result.UNKNOWN,aggregate("??","??",true))
        assertEquals(Result.FAILED,aggregate("00","??"))
    }
    @Test fun messages() {
        for(l in Language.entries) for(profile in defaults()) assertNotNull(render(profile,l,Kind.SAVED,end,start,z,true))
        assertFalse(validTemplate("Oops {bad}",true))
        assertFalse(validTemplate("{wake_time}",false))
        assertFalse(validTemplate("{day",true))
        assertEquals(2,estimateParts("क".repeat(71)))
        assertEquals(2,estimateParts("a".repeat(161)))
        val long=p.copy(messages=mapOf(p.key(Language.BOTH,false) to "क".repeat(500)))
        assertEquals("Hourly part limit",decide(c.replace(long),s,caller,start,z,true).reason)
    }
    @Test fun priorityAndReboot() {
        val rule=Rule(days=setOf(5))
        val cfg=c.copy(manual=null,rules=listOf(rule),gameEnabled=true)
        val session=cfg.resolve(start,z,start)
        assertEquals(SLEEP,session.profile)
        assertEquals(session,cfg.copy().resolve(start+HOUR,z))
        assertEquals(GAME,cfg.finish(session).resolve(start,z,start).profile)
        assertEquals(FREE,cfg.copy(manual=s.copy(profile=FREE)).resolve(start,z,start).profile)
        assertEquals(FREE,cfg.copy(paused=true).resolve(start,z,start).profile)
        assertEquals(FREE,cfg.resolve(end,z).profile)
        val events=listOf(Foreground("g",start,true),Foreground("overlay",start+1,true))
        fun game(t:Long,unlock:Boolean=true,access:Boolean=true)=gameEvidence(events,setOf("g"),start+t,unlock,access)
        assertEquals(start,game(5000))
        assertNull(game(9000))
        assertNull(game(1,false))
        assertNull(game(1,true,false))
    }
    @Test fun competingDispatch() {
        val sim=Simulator{Access()}
        val pool=Executors.newFixedThreadPool(4)
        val gate=Race()
        val count=AtomicInteger()
        repeat(20){pool.submit {
            if(gate.claim()) count.incrementAndGet()
            sim.call(c.copy(hourly=2,cooldown=0),s,Kind.SAVED,start,z,true)
        }}
        pool.shutdown()
        assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS))
        assertEquals(1,count.get())
        assertEquals(1,sim.submitted.size)
        val persisted=listOf(Charge("person",start,1,s.id))
        assertNull(decide(c,s,caller,start+100,z,true,persisted).body)
    }
}
