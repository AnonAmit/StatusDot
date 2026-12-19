package com.anonamit.statusdot

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import android.telecom.*
import android.telephony.*
import kotlinx.coroutines.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.util.concurrent.*

@Serializable data class Envelope(
    val id:String,val number:String,val key:String,val arrival:Long,val account:String?,
    val session:Session,val version:Long,val saved:Boolean,val attempts:Int,val simId:Int
)
private val deadlines=ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy=true }

class Screening:CallScreeningService() {
    override fun onScreenCall(details:Call.Details) {
        if(details.callDirection==Call.Details.DIRECTION_OUTGOING) return
        val race=Race()
        val cancel=CancellationSignal()
        val app=graph
        fun answer(action:Action):Boolean {
            if(!race.claim()) return false
            val response=CallResponse.Builder().apply {
                when(action) {
                    Action.SILENCE -> setSilenceCall(true)
                    Action.DECLINE -> setDisallowCall(true).setRejectCall(true)
                    Action.RING -> Unit
                }
            }.build()
            return runCatching{respondToCall(details,response)}.isSuccess
        }
        val timeout=deadlines.schedule({
            if(answer(Action.RING)) {
                app.io.launch { cancel.cancel() }
                app.delivery.note("Screening timed out · allowed")
            }
        },1400,TimeUnit.MILLISECONDS)
        app.io.launch {
            try {
                val phone=app.phone
                if(details.callDirection!=Call.Details.DIRECTION_INCOMING || !phone.unlocked || !phone.role) return@launch
                val c=app.read()
                if(!c.enabled || !c.simRules || c.paused) return@launch
                val arrival=details.creationTimeMillis
                val handle=details.handle
                if(handle?.scheme!="tel" || System.currentTimeMillis()-arrival !in 0..29999 ||
                    (Build.VERSION.SDK_INT>=30 && details.callerNumberVerificationStatus==Connection.VERIFICATION_STATUS_FAILED)) {
                    app.delivery.note("Restricted, stale or failed verification")
                    return@launch
                }
                val n=phone.safe(handle.schemeSpecificPart)
                if(n==null || !phone.contacts) {
                    app.delivery.note(if(n==null) "Unsupported or unsafe number" else "Contacts permission missing")
                    return@launch
                }
                val key=app.vault.hash(n)
                val id=app.vault.hash("$key/$arrival")
                val saved=phone.saved(n,cancel)
                val now=app.time.now
                val session=app.resolve(c,now)
                if(!session.active(arrival)) return@launch
                val p=c.profile(session.profile)
                val sim=if(p.timing==Timing.OFF) Sim(-1,"—") else phone.sim(p.sim?:c.sim)
                val a=Access(phone.role,phone.contacts,phone.sms,phone.log,sim.problem)
                if(app.dao.claim(Attempt(id,key,arrival))==-1L) return@launch
                val count=app.dao.count(key,arrival-c.window*60000L,arrival)
                val event=Envelope(id,n,key,arrival,details.accountHandle?.id,session,c.revision,saved,count,sim.id)
                val decision=decide(c,session,CallInput(key,saved,count,access=a),now,app.time.zone(),phone.use24)
                val allowed=synchronized(app) {
                    val instant=app.time.now
                    app.read().revision==c.revision && session.active(instant) &&
                        c.resolve(instant,app.time.zone(),if(session.origin==Origin.GAME) session.start else null)==session &&
                        phone.role && phone.contacts && answer(decision.action)
                }
                if(allowed) {
                    app.delivery.accept(event,decision,p,sim)
                    if(c.ai.enabled && count>1 && decision.body==null && !decision.wait &&
                        decision.reason in listOf("Repeat caller bypass","Caller cooldown","Already replied this session") &&
                        app.db.conversations().thread(session.id,key)!=null) {
                        app.assistant.identity(c,n,id,arrival,Pathway.CALL)?.let {
                            app.assistant.run(c,session,it.copy(call=true,repeated=true,blocked=decision.reason))
                        }
                    }
                }
            } catch(_:Exception) {
                app.delivery.note("Screening or storage unavailable")
            } finally {
                answer(Action.RING)
                timeout.cancel(false)
            }
        }
    }
}

fun BroadcastReceiver.background(context:Context, block:suspend StatusApp.()->Unit) {
    val pending=goAsync()
    val app=context.graph
    app.io.launch {
        try { withTimeout(8000){app.block()} }
        catch(_:Exception) { app.fault.value="Background action unavailable. Check History and access." }
        finally { pending.finish() }
    }
}

class Dispatch(private val app:StatusApp,private val transport:Transport) {
    private val dao get()=app.dao
    private val phone get()=app.phone
    private val time get()=app.time
    fun note(reason:String) {
        app.io.launch { runCatching {
            dao.record(Record(uuid(),time.now,"Private","—","—","—","Let ring",reason,"SKIPPED"))
        }}
    }
    fun accept(e:Envelope,d:Decision,p:Profile,sim:Sim) {
        val pending=d.wait || d.body!=null
        val r=Record(e.id,e.arrival,"•••• ${e.number.takeLast(4)}",p.name,d.language.label,sim.label,
            if(d.action==Action.DECLINE) "Decline requested by app" else d.action.label,
            if(d.body!=null) "Checking dispatch" else d.reason,if(pending) "WAITING" else "SKIPPED",d.parts)
        val box=if(pending) app.vault.seal(Json.encodeToString(e)) else null
        app.db.runInTransaction {
            dao.record(r)
            if(box!=null) dao.pending(Pending(e.id,e.arrival,box))
        }
        if(d.body!=null) app.sendBroadcast(Intent(app,SendReceiver::class.java).putExtra("id",e.id))
        if(pending) app.device.planCleanup()
    }
    fun skip(id:String,reason:String) {
        dao.remove(id)
        dao.record(id)?.takeIf{it.result=="WAITING"}?.let {dao.record(it.copy(reason=reason,result="SKIPPED"))}
    }
    fun expire(now:Long) = synchronized(app) {
        dao.pending().filter{now-it.at !in 0..180000}.forEach { skip(it.id,"Verification or dispatch expired") }
    }
    suspend fun idle() {
        val ended=time.now
        val targets=synchronized(app) {
            val all=dao.pending().filter { dao.record(it.id)?.reason=="Waiting for call log" && it.ended==0L }
            all.forEach { dao.pending(it.copy(ended=ended)) }
            all.map{it.id}
        }
        if(targets.isEmpty()) return
        delay(1200)
        for(id in targets) run(id,true)
    }
    fun run(id:String,verified:Boolean=false) {
        try {
            val item=dao.pending().firstOrNull{it.id==id} ?: return
            val e=Json.decodeFromString<Envelope>(app.vault.open(item.sealed))
            val c=app.read()
            if(!c.enabled || !c.simRules || c.paused) return skip(id,"SIM automation inactive")
            val p=c.profile(e.session.profile)
            val ended=item.ended.takeIf{it>0L}
            val result=when {
                !verified && p.timing==Timing.FIRST -> Outcome.NEW
                verified && c.verified && phone.log && ended!=null && ended-e.arrival in 0..120000 &&
                    dao.concurrent(e.arrival-4000,ended)==1 -> phone.outcome(e)
                else -> return skip(id,"Ambiguous event or verification unavailable")
            }
            if(!phone.unlocked || !phone.role || !phone.contacts || !phone.sms ||
                phone.safe(e.number)!=e.number || phone.saved(e.number)!=e.saved)
                return skip(id,"Access, eligibility or contact changed")
            val sim=phone.sim(p.sim?:c.sim)
            if(sim.id!=e.simId || sim.problem!=null) return skip(id,sim.problem?:"SMS default changed")
            if(c.ai.enabled) {
                val policy=decide(c,e.session,CallInput(e.key,e.saved,e.attempts,verified=result,
                    access=Access(log=phone.log)),time.now,time.zone(),phone.use24)
                if(policy.body==null || policy.wait) return skip(id,policy.reason)
                val event=app.assistant.identity(c,e.number,id,e.arrival,Pathway.CALL)?.copy(
                    call=true,repeated=e.attempts>=2) ?: return skip(id,"Contact unavailable")
                if(!fresh(time.now,e.arrival,ended,app.resolve(c),e.session,c.revision,e.version))return skip(id,"Expired")
                dao.remove(id)
                app.assistant.run(c,e.session,event,extra={phone.role && (!verified || phone.log) &&
                    phone.sim(p.sim?:c.sim).id==e.simId &&
                    fresh(time.now,e.arrival,ended,app.resolve(c),e.session,c.revision,e.version)})
                return
            }
            val manager=phone.manager(sim.id)
            val active=app.resolve(c,time.now)
            synchronized(app) {
                if(app.read().revision!=e.version) return skip(id,"Obsolete settings")
                var authorized:String?=null
                app.db.runInTransaction {
                    val a=dao.attempt(id) ?: return@runInTransaction
                    val r=dao.record(id) ?: return@runInTransaction
                    if(a.parts!=0 || r.result!="WAITING") return@runInTransaction
                    val now=time.now
                    if(!fresh(now,e.arrival,ended,active,e.session,c.revision,e.version))
                        return@runInTransaction skip(id,"Session changed or reply expired")
                    val input=CallInput(e.key,e.saved,e.attempts,verified=result,access=Access(log=phone.log))
                    val d=decide(c,active,input,now,time.zone(),phone.use24,dao.charges().ledger()){
                        manager.divideMessage(it).size
                    }
                    val body=d.body ?: return@runInTransaction skip(id,d.reason)
                    dao.update(a.copy(parts=d.parts,chargedAt=now,session=active.id))
                    dao.remove(id)
                    dao.record(r.copy(parts=d.parts,result="QUEUED",reason=if(verified) "Verified ${result.name.lowercase()}" else "Incoming call",
                        sent="?".repeat(d.parts),delivery="?".repeat(d.parts),handoff=now,
                        body=if(c.privateMode) null else app.vault.seal(body)))
                    authorized=body
                }
                val body=authorized ?: return
                // Reservation survives process death. Never replay an uncertain handoff.
                val finalSim=phone.sim(p.sim?:c.sim)
                val current=app.resolve(c,time.now)
                if(!phone.role || !phone.sms || !phone.contacts || phone.saved(e.number)!=e.saved || (verified && !phone.log) ||
                    finalSim.id!=sim.id || finalSim.problem!=null ||
                    !fresh(time.now,e.arrival,ended,current,e.session,c.revision,e.version)) {
                    mark(id,"SKIPPED","Access, SIM or session changed at dispatch")
                    return
                }
                transport.submit(id,e.number,sim.id,body)
            }
        } catch(_:Exception) {
            synchronized(app) {
                if(dao.attempt(id)?.parts==0) skip(id,"Verification, SIM or SMS unavailable")
                else mark(id,"UNKNOWN","Uncertain SMS handoff · no retry")
            }
        }
    }
    private fun mark(id:String,result:String,reason:String) {
        dao.record(id)?.let{dao.record(it.copy(result=result,reason=reason))}
    }
    fun receipt(id:String,index:Int,delivery:Boolean,success:Boolean) {
        app.db.runInTransaction {
            val r=dao.record(id) ?: return@runInTransaction
            if(index !in r.sent.indices) return@runInTransaction
            fun update(str:String)=str.replaceRange(index,index+1,if(success)"1" else "0")
            val sent=if(!delivery) update(r.sent) else r.sent
            val received=if(delivery) update(r.delivery) else r.delivery
            val reason=when {
                '0' in sent -> "Carrier or device rejected one or more parts"
                '0' in received -> "Delivery report indicates a failure"
                else -> r.reason
            }
            dao.record(r.copy(sent=sent,delivery=received,result=aggregate(sent,received).name,reason=reason))
        }
    }
}

class SendReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent) {
        val id=intent.getStringExtra("id") ?: return
        background(context){delivery.run(id)}
    }
}
class StateReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!=TelephonyManager.ACTION_PHONE_STATE_CHANGED ||
            intent.getStringExtra(TelephonyManager.EXTRA_STATE)!=TelephonyManager.EXTRA_STATE_IDLE) return
        background(context){ if(read().verified && phone.log) delivery.idle() }
    }
}
class Carrier(private val app:StatusApp):Transport {
    @SuppressLint("MissingPermission")
    override fun submit(id:String,number:String,sim:Int,body:String) {
        val manager=app.phone.manager(sim)
        val parts=manager.divideMessage(body)
        fun callback(index:Int,delivery:Boolean):PendingIntent {
            val intent=Intent(app,Receipt::class.java).setData(Uri.parse("statusdot://receipt/$id/$index/$delivery"))
            // Delivery reports require the framework to append the status PDU.
            val flags=if(!delivery) PendingIntent.FLAG_IMMUTABLE else if(Build.VERSION.SDK_INT>=31) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(app,0,intent,flags or PendingIntent.FLAG_ONE_SHOT)
        }
        if(parts.size==1) manager.sendTextMessage(number,null,body,callback(0,false),callback(0,true))
        else manager.sendMultipartTextMessage(number,null,parts,ArrayList(parts.indices.map{callback(it,false)}),
            ArrayList(parts.indices.map{callback(it,true)}))
    }
}
class Receipt:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent) {
        val fields=intent.data?.pathSegments?.takeIf{it.size==3} ?: return
        val (id,part,report)=fields
        val ok=resultCode==Activity.RESULT_OK
        background(context){
            val delivered=report=="true"
            val success=if(!delivered) ok else {
                val bytes=intent.getByteArrayExtra("pdu") ?: return@background
                val format=intent.getStringExtra("format") ?: return@background
                val sms=SmsMessage.createFromPdu(bytes,format) ?: return@background
                if(format!="3gpp" || !sms.isStatusReportMessage || sms.status in 32..63) return@background
                sms.status==0
            }
            delivery.receipt(id,part.toInt(),delivered,success)
        }
    }
}
