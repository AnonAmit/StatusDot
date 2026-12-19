package com.anonamit.statusdot

import com.google.i18n.phonenumbers.PhoneNumberUtil
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

object Mobile {
    private val util by lazy { PhoneNumberUtil.getInstance() }
    fun normalize(raw:String?):String? {
        val text=raw?.trim() ?: return null
        if(!text.matches(Regex("[+]?[0-9 ()-]{10,20}"))) return null
        val digits=text.filter { it.isDigit() }
        if(digits.length !in 10..12 || (text.startsWith('+') && !text.startsWith("+91"))) return null
        val parsed=runCatching { util.parse(text,"IN") }.getOrNull() ?: return null
        if(parsed.countryCode!=91 || !util.isValidNumberForRegion(parsed,"IN") ||
            util.getNumberType(parsed)!=PhoneNumberUtil.PhoneNumberType.MOBILE ||
            !parsed.nationalNumber.toString().matches(Regex("[6-9][0-9]{9}"))) return null
        return util.format(parsed,PhoneNumberUtil.PhoneNumberFormat.E164)
    }
}

data class Charge(val key:String,val at:Long,val parts:Int,val session:String)
data class Balance(val hour:Int,val day:Int,val person:Int,val reset:Long)
fun balance(c:Config, charges:List<Charge>, key:String, now:Long, zone:ZoneId):Balance {
    val date=now.local(zone).toLocalDate()
    val today=charges.filter{it.at>=date.atStartOfDay(zone).toInstant().toEpochMilli()}
    return Balance(c.hourly-charges.filter{it.at>now-HOUR}.sumOf{it.parts},c.daily-today.sumOf{it.parts},
        c.perCaller-today.count{it.key==key},date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
}
fun quota(c:Config,p:Profile,s:Session,charges:List<Charge>,key:String,now:Long,z:ZoneId,parts:Int,conversation:Boolean=false):String? {
    val b=balance(c,charges,key,now,z)
    val mine=charges.filter{it.key==key}
    return when {
        parts<=0 -> "No SMS parts"
        p.once && mine.any{ it.session==s.id } -> "Already replied this session"
        !conversation && mine.any{ it.at>now-(p.cooldown?:c.cooldown)*60000L } -> "Caller cooldown"
        b.person<=0 -> "Caller daily limit"
        parts>b.hour -> "Hourly part limit"
        parts>b.day -> "Daily part limit"
        else -> null
    }
}
data class Access(val role:Boolean=true,val contacts:Boolean=true,val sms:Boolean=true,
    val log:Boolean=true,val simProblem:String?=null)
data class CallInput(val key:String,val saved:Boolean,val attempts:Int=1,val incoming:Boolean=true,
    val safe:Boolean=true,val verified:Outcome=Outcome.NEW,val access:Access=Access(),
    val duplicate:Boolean=false)
data class Decision(val action:Action,val kind:Kind,val language:Language,val sim:Int,
    val reason:String,val body:String?=null,val parts:Int=0,val wait:Boolean=false)
fun allowed(a:Audience, kind:Kind) = when(a) {
    Audience.ALL -> true
    Audience.SAVED -> kind!=Kind.UNKNOWN
    Audience.SELECTED -> kind==Kind.SELECTED || kind==Kind.TRUSTED
}
// Pure policy, shared by simulator, screening and dispatch. A delivery failure cannot change call handling.
fun decide(c:Config,s:Session,e:CallInput,now:Long,z:ZoneId,use24:Boolean,
           charges:List<Charge> = emptyList(), divide:(String)->Int=::estimateParts):Decision {
    val p=c.profile(s.profile)
    val person=c.people.firstOrNull{it.key==e.key}
    val kind=when {
        person?.vip==true -> Kind.VIP
        !e.saved -> Kind.UNKNOWN
        person?.trusted==true -> Kind.TRUSTED
        person?.selected==true -> Kind.SELECTED
        else -> Kind.SAVED
    }
    val lang=person?.language?:p.language
    var action=Action.RING
    fun skip(reason:String)=Decision(action,kind,lang,p.sim?:c.sim,reason)
    when {
        !e.incoming -> return skip("Outgoing call")
        !e.safe || e.key.isBlank() -> return skip("Hidden, unsafe or unsupported destination")
        !e.access.role -> return skip("Call screening role missing")
        !e.access.contacts -> return skip("Contacts unavailable")
        e.duplicate -> return skip("Duplicate call")
        c.paused -> return skip("Paused")
        !c.enabled -> return skip("Automation off")
        !s.active(now) || p.id==FREE -> return skip("Available or expired")
        kind==Kind.VIP -> return skip("VIP passes through")
        allowed(c.bypass,kind) && e.attempts>=c.threshold -> return skip("Repeat caller bypass")
    }
    if(allowed(p.affect,kind)) action=p.action
    when {
        p.timing==Timing.OFF -> return skip("SMS off")
        person?.never==true -> return skip("Never text")
        !allowed(p.audience,kind) -> return skip("Outside SMS audience")
        kind==Kind.UNKNOWN && !p.generic -> return skip("Unknown caller replies off")
        !e.access.sms -> return skip("SMS access unavailable")
        e.access.simProblem!=null -> return skip(e.access.simProblem)
        p.timing!=Timing.FIRST -> {
            if(action==Action.DECLINE) return skip("App decline is not a manual outcome")
            if(!c.verified || !e.access.log) return skip("Call log verification unavailable")
            if(e.verified==Outcome.NEW) return skip("Waiting for call log").copy(wait=true)
            if(!((p.timing==Timing.MISSED && e.verified==Outcome.MISSED) ||
                    (p.timing==Timing.REJECTED && e.verified==Outcome.REJECTED)))
                return skip("No matching outcome · ${e.verified.name.lowercase()}")
        }
    }
    val body=if(c.ai.enabled) AiText.opening(c,s,kind,lang,z,use24,person?.label.orEmpty())
        else automatic(render(p,lang,kind,s.end,now,z,use24),lang) ?: return skip("Invalid template")
    val parts=divide(body)
    quota(c,p,s,charges,e.key,now,z,parts)?.let{return skip(it).copy(parts=parts)}
    return Decision(action,kind,lang,p.sim?:c.sim,"Eligible",body,parts)
}

data class Evidence(val number:String?,val start:Long,val account:String?,val result:Outcome)
fun match(rows:List<Evidence>,number:String,arrival:Long,account:String?):Outcome {
    val nearby=rows.filter{kotlin.math.abs(it.start-arrival)<=4000}
    if(nearby.size>1) return Outcome.AMBIGUOUS
    val only=nearby.singleOrNull() ?: return Outcome.UNMATCHED
    if(only.number!=number || (account!=null && account!=only.account)) return Outcome.UNMATCHED
    return only.result
}
fun fresh(now:Long,arrival:Long,ended:Long?,current:Session,original:Session,version:Long,expected:Long):Boolean =
    version==expected && current==original && current.active(now) && current.active(arrival) &&
    (if(ended==null) now-arrival in 0..29999 else ended>=arrival && now-ended in 0..59999)

class Race {
    private val responded=AtomicBoolean()
    fun claim()=responded.compareAndSet(false,true)
}
fun aggregate(sent:String,delivered:String,stale:Boolean=false):Result = when {
    sent.isEmpty() -> Result.UNKNOWN
    sent.all{it=='1'} && delivered.length==sent.length && delivered.all{it=='1'} -> Result.DELIVERED
    sent.all{it=='1'} -> Result.SENT
    '1' in sent && ('0' in sent || stale) -> Result.PARTIAL
    sent.all{it=='0'} -> Result.FAILED
    stale -> Result.UNKNOWN
    else -> Result.QUEUED
}

fun interface Transport { fun submit(id:String,number:String,sim:Int,body:String) }
fun interface Gateway { fun access():Access }
// Deliberately no injectable production transport here.
class Simulator(private val gateway:Gateway) {
    private val ledger=mutableListOf<Charge>()
    private val attempts=mutableMapOf<String,Long>()
    val submitted=mutableListOf<String>()
    private val offline=Transport { _,_,_,body -> submitted+=body }
    @Synchronized fun call(c:Config,s:Session,kind:Kind,now:Long,z:ZoneId,use24:Boolean,
                           outcome:Outcome=Outcome.NEW,id:String=uuid()):Decision {
        val key="offline"
        val conf=c.copy(people=listOf(Person(key,"••••",vip=kind==Kind.VIP,
            trusted=kind==Kind.TRUSTED,selected=kind==Kind.SELECTED)))
        val duplicate=attempts.putIfAbsent(id,now)!=null
        val e=CallInput(key,kind!=Kind.UNKNOWN,attempts.values.count{it in (now-c.window*60000L+1)..now},
            access=gateway.access(),verified=outcome,duplicate=duplicate)
        val d=decide(conf,s,e,now,z,use24,ledger)
        d.body?.let {
            ledger+=Charge(key,now,d.parts,s.id)
            offline.submit(id,key,d.sim,it)
        }
        return d
    }
}
