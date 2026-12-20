package com.anonamit.statusdot

import androidx.room.*
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys=["session","peer"])
data class AiThread(
    val session:String, val peer:String, val address:String, val display:String, val profile:String,
    val channel:String, val phase:Phase=Phase.NEW, val replies:Int=0, val watermark:String="",
    val lastAt:Long=0, val lastOut:Long=0, val urgent:Boolean=false, val refused:Boolean=false,
    val clarified:Boolean=false, val closed:Long=0, val summary:String="", val streak:Int=0,
    val pending:Phrase?=null, val endAt:Long?=null
)
@Entity(indices=[Index("session","peer")])
data class AiTurn(@PrimaryKey val id:String,val session:String,val peer:String,val at:Long,
    val channel:String,val inbound:String,val outbound:String="",val outAt:Long=0,
    val reason:String="",val transition:String="",val tier:Tier=Tier.TEMPLATES,val note:Boolean=false,val consent:String="")

@Dao interface AiDao {
    @Query("SELECT * FROM AiThread WHERE session=:session AND peer=:peer")
    fun thread(session:String,peer:String):AiThread?
    @Query("SELECT COUNT(*) FROM AiThread WHERE session=:session") fun count(session:String):Int
    @Upsert fun save(t:AiThread)
    @Insert(onConflict=OnConflictStrategy.IGNORE) fun add(t:AiTurn):Long
    @Update fun update(t:AiTurn)
    @Query("SELECT * FROM AiTurn WHERE id=:id") fun turn(id:String):AiTurn?
    @Query("SELECT * FROM AiTurn WHERE session=:session AND peer=:peer ORDER BY at, rowid")
    fun turns(session:String,peer:String):List<AiTurn>
    @Query("SELECT MAX(outAt) FROM AiTurn WHERE peer=:peer") fun latest(peer:String):Long?
    @Query("SELECT MAX(chargedAt) FROM Attempt WHERE caller=:peer") fun lastHandoff(peer:String):Long?
    @Query("SELECT * FROM AiThread WHERE closed=0") fun active():List<AiThread>
    @Query("SELECT * FROM AiThread WHERE closed>0 ORDER BY closed DESC,urgent DESC,refused DESC,lastAt DESC")
    fun digests():Flow<List<AiThread>>
    @Query("DELETE FROM AiTurn WHERE at<:before") fun pruneTurns(before:Long)
    @Query("DELETE FROM AiThread WHERE lastAt<:before AND closed>0") fun pruneThreads(before:Long)
    @Query("UPDATE AiThread SET address='',display='',summary='',pending=NULL WHERE closed=0") fun redact()
    @Query("UPDATE AiThread SET summary=:text WHERE session=:session AND peer=:peer AND closed>0 AND address!=''")
    fun summarize(session:String,peer:String,text:String)
}

data class Inbound(
    val id:String,val peer:String,val number:String,val label:String,val kind:Kind,val at:Long,
    val via:Pathway,val message:String="",val voice:Boolean=false,val call:Boolean=false,
    val repeated:Boolean=false,val sms:Boolean=true,val blocked:String?=null
)
data class TurnResult(val reason:String,val state:Phase,val answer:String?=null,val due:Long?=null)
data class DraftReply(val text:String,val tier:Tier=Tier.TEMPLATES)

interface ReplyPort {
    val sim:String
    fun check():Boolean
    fun parts(body:String):Int
    fun submit(id:String,text:String)
}
data class Writing(val config:Config,val session:Session,val input:Inbound,val lang:Language,
    val phrase:Phrase,val text:String,val zone:ZoneId,val clock:Boolean)
fun interface Writer { fun compose(request:Writing):DraftReply }

/** No Android transports here. The simulator supplies a separate in-memory Room store and a recorder. */
class ConversationManager(
    private val db:Store, private val lock:Any, private val now:()->Long,
    private val seal:(String)->String, private val writer:Writer=Writer { DraftReply(it.text) }
) {
    private val dao=db.conversations()
    private val history=db.queries()
    private val lanes=Array(64){Any()}
    fun receive(c:Config,s:Session,e:Inbound,port:ReplyPort,z:ZoneId,clock:Boolean,
                resume:Boolean=false):TurnResult = synchronized(lanes[e.peer.hashCode() and 63]) {
        respond(c,s,e,port,z,clock,resume)
    }

    private fun respond(c:Config,s:Session,e:Inbound,port:ReplyPort,z:ZoneId,clock:Boolean,resume:Boolean):TurnResult {
        val person=c.people.firstOrNull{it.key==e.peer}
        val p=c.profile(s.profile)
        val cfg=c.ai
        val start=now()
        if(!cfg.enabled || c.paused || !c.enabled || s.profile==FREE || p.id==FREE ||
            !s.active(start) || !s.active(e.at) || e.at<cfg.since || e.at>start ||
            e.kind==Kind.VIP || person?.vip==true || person?.never==true ||
            automatedInput(e.message) || (e.sms && p.timing==Timing.OFF && e.blocked==null))
            return TurnResult("Inactive or excluded",Phase.NEW)
        val topic=Guard.topic(e.message)
        val secret=topic==Topic.PRIVATE
        val lang=Guard.language(e.message,person?.language?:p.language)
        val channel=e.via.label + if(e.sms && e.via!=Pathway.SMS)" → SMS" else ""
        fun record(reason:String,result:String="SKIPPED",parts:Int=0,at:Long=0,body:String?=null) {
            val old=history.record(e.id)
            val mask=if(e.number.isEmpty()) "Private" else "•••• "+e.number.takeLast(4)
            history.record(Record(e.id,e.at,mask,p.name,lang.label,port.sim,
                old?.action?.takeIf{e.via==Pathway.CALL}?.let{"$it · AI $channel"}?:"AI · $channel",
                reason,result,parts,"?".repeat(parts),"?".repeat(parts),body,at))
        }
        var admitted:AiThread?=null
        var stopped:TurnResult?=null
        synchronized(lock) {
            db.runInTransaction {
                val old=dao.thread(s.id,e.peer)
                val existing=dao.turn(e.id)
                if(existing!=null && (!resume || existing.reason!="Batching" || old?.watermark!=e.id) ||
                    resume && existing==null || (old!=null && old.closed!=0L)) {
                    stopped=TurnResult("Duplicate or superseded",old?.phase?:Phase.NEW)
                    return@runInTransaction
                }
                if(old==null && dao.count(s.id)>=cfg.maxContacts.coerceIn(1,100)) {
                    record("AI session contact limit")
                    stopped=TurnResult("Contact limit",Phase.NEW)
                    return@runInTransaction
                }
                val base=old ?: AiThread(s.id,e.peer,seal(e.number),seal(e.label),p.name,channel,endAt=s.end)
                val streak=if(e.at-base.lastAt in 0..90_000L) base.streak+1 else 1
                val urgent=Guard.urgent(e.message)||e.repeated||streak>=3
                val stale=base.lastAt>e.at || already(e,base)
                val priority=when {
                    secret || base.pending==Phrase.REFUSAL->Phrase.REFUSAL
                    topic==Topic.EMERGENCY -> Phrase.EMERGENCY
                    base.pending==Phrase.EMERGENCY -> Phrase.EMERGENCY
                    urgent || base.pending==Phrase.URGENT -> Phrase.URGENT
                    e.voice -> Phrase.VOICE
                    else->null
                }
                val t=if(resume) base else base.copy(
                    address=seal(e.number),display=seal(e.label),channel=if(e.at>=base.lastAt)channel else base.channel,
                    lastAt=maxOf(e.at,base.lastAt),watermark=if(e.at>=base.lastAt)e.id else base.watermark,
                    urgent=base.urgent||urgent,refused=base.refused||secret,streak=streak,
                    pending=if(stale)base.pending else priority,endAt=s.end)
                if(!resume) {
                    val input=when {
                        secret -> "[Private request hidden]"
                        e.voice -> "[Voice note · audio stays in WhatsApp]"
                        e.call -> "[${e.via.label} call]"
                        else -> e.message.take(4096)
                    }
                    if(dao.add(AiTurn(e.id,s.id,e.peer,e.at,channel,seal(input),consent=consentFor(c),note=!e.call && !e.voice && !secret &&
                            topic !in listOf(Topic.GREETING,Topic.BYE) && input.isNotBlank()))==-1L) {
                        stopped=TurnResult("Duplicate",base.phase)
                        return@runInTransaction
                    }
                    dao.save(t)
                }
                val due=t.lastOut+cfg.gap.coerceIn(20,300)*1000L
                val gap=t.lastOut>0 && start<due
                val reason=when {
                    stale -> "Newer event or outbound already recorded"
                    t.phase==Phase.SIGNED_OFF || t.replies>=cfg.maxReplies.coerceIn(1,10) -> "Signed off"
                    e.kind==Kind.UNKNOWN && !cfg.unknown && t.replies>0 -> "Opening only"
                    e.blocked!=null -> e.blocked
                    e.call && t.replies>0 -> "Repeat call · already introduced"
                    gap -> "Batching"
                    else -> null
                }
                if(reason!=null) {
                    dao.update(dao.turn(e.id)!!.copy(reason=reason))
                    record(reason)
                    stopped=TurnResult(reason,t.phase,due=if(reason=="Batching") due else null)
                } else admitted=t
            }
        }
        stopped?.let{return it}
        val t=checkNotNull(admitted)
        fun stop(reason:String):TurnResult {
            db.runInTransaction {
                dao.turn(e.id)?.let { dao.update(it.copy(reason=reason)); record(reason) }
            }
            return TurnResult(reason,t.phase)
        }
        if(!port.check()) return stop("Session, notification or access changed")
        val last=t.replies+1>=cfg.maxReplies.coerceIn(1,10)
        val only=e.kind==Kind.UNKNOWN && !cfg.unknown
        val phrase=when {
            t.pending==Phrase.REFUSAL -> Phrase.REFUSAL
            only -> Phrase.OPENING
            t.pending!=null -> t.pending
            t.phase==Phase.NEW -> Phrase.OPENING
            last -> Phrase.SIGN_OFF
            topic==Topic.BYE -> Phrase.THANKS
            !t.clarified -> Phrase.ACKNOWLEDGE
            else -> Phrase.NOTED
        }
        val next=when {
            only || last -> Phase.SIGNED_OFF
            phrase==Phrase.OPENING -> Phase.ASKED_WHY
            else -> Phase.COLLECTING
        }
        fun line(q:Phrase)=AiText.line(c,s,e.kind,lang,z,clock,e.label,q)
        val raw=if(phrase==Phrase.OPENING)AiText.opening(c,s,e.kind,lang,z,clock,e.label) else line(phrase)
        val info=Writing(c,s,e,lang,phrase,raw,z,clock)
        val written=if(secret || only || phrase==Phrase.REFUSAL || e.kind==Kind.UNKNOWN) DraftReply(raw)
            else runCatching{OutputPolicy.verified(info,writer.compose(info))}.getOrDefault(DraftReply(raw))
        var body=written.text
        if(last && !only && phrase!=Phrase.SIGN_OFF) body+="\n"+line(Phrase.SIGN_OFF)
        if(!body.startsWith("StatusDot") && !body.contains("AI assistant") && !body.contains("AI सहायक"))
            body="StatusDot AI - $body"
        if(e.sms)body=body.replace(" — "," - ")
        if(body.isBlank() || body.length>1600) return stop("Reply too long")
        val parts=if(e.sms)port.parts(body) else 0
        val transition="${t.phase} → $next"
        val note="${written.tier.label} · $transition"
        val encrypted=seal(body)
        synchronized(lock) {
            if(!port.check() || !s.active(now())) return stop("Cancelled before reply")
            var refused:String?=null
            db.runInTransaction {
                val current=dao.thread(s.id,e.peer)
                val row=dao.turn(e.id)
                val at=now()
                val reason=when {
                    row==null || current!=t || current.closed!=0L || current.watermark!=e.id ||
                        row.outAt>0 || already(e,current) -> "Duplicate or newer reply"
                    !s.active(at) -> "Expired"
                    e.sms -> quota(c,p,s,history.charges().ledger(),e.peer,at,z,parts,
                        conversation=t.replies>0)
                    else->null
                }
                if(reason!=null){refused=reason;return@runInTransaction}
                val charge=Attempt(e.id,e.peer,e.at,at,parts,s.id)
                if(e.via==Pathway.CALL) {
                    val a=history.attempt(e.id)
                    if(a==null || a.chargedAt!=0L){refused="Call already handled";return@runInTransaction}
                    history.update(charge)
                } else if(history.claim(charge)==-1L){refused="Event already handled";return@runInTransaction}
                dao.save(t.copy(lastOut=at,replies=t.replies+1,phase=next,pending=null,
                    clarified=t.clarified || phrase==Phrase.ACKNOWLEDGE || phrase==Phrase.EMERGENCY))
                dao.update(row!!.copy(outbound=encrypted,outAt=at,tier=written.tier,transition=transition,reason="Reserved"))
                record(note,if(e.sms)"QUEUED" else "UNKNOWN",parts,at,if(c.privateMode)null else encrypted)
            }
            refused?.let{return stop(it)}
            // Durable claim precedes the handoff. A failed or uncertain handoff is never replayed.
            val outcome=try {
                val pending=dao.turn(e.id)
                if(!port.check() || !s.active(now()) || pending==null ||
                    dao.thread(s.id,e.peer)?.lastOut!=pending.outAt || dao.latest(e.peer)!=pending.outAt)
                    "SKIPPED"
                else { port.submit(e.id,body); if(e.sms)"QUEUED" else "REQUESTED" }
            } catch(_:Exception) { "UNKNOWN" }
            db.runInTransaction {
                dao.turn(e.id)?.let{dao.update(it.copy(reason=outcome))}
                history.record(e.id)?.takeIf{it.result=="QUEUED" || it.result=="UNKNOWN"}?.let{
                    history.record(it.copy(result=outcome,reason=note+if(outcome=="UNKNOWN")" · No retry" else "")) }
            }
            return TurnResult(outcome,next,if(outcome=="QUEUED" || outcome=="REQUESTED")body else null)
        }
    }

    private fun already(e:Inbound,t:AiThread)=maxOf(t.lastOut,dao.latest(e.peer)?:0,
        dao.lastHandoff(e.peer)?:0)>=e.at
}
