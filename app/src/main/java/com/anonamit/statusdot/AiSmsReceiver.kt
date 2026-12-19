package com.anonamit.statusdot

import android.Manifest.permission.RECEIVE_SMS
import android.content.*
import android.provider.Telephony
import android.provider.ContactsContract.PhoneLookup
import android.net.Uri
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AiSmsReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action!=Telephony.Sms.Intents.SMS_RECEIVED_ACTION)return
        background(context){
            val c=read()
            if(!c.enabled || !c.ai.enabled || !c.ai.sms || c.paused || !granted(RECEIVE_SMS) ||
                !phone.unlocked || !phone.contacts)return@background
            val now=time.now
            val s=resolve(c,now)
            if(s.profile==FREE)return@background
            val parts=Telephony.Sms.Intents.getMessagesFromIntent(intent)
            val first=parts.firstOrNull()?:return@background
            val number=phone.safe(first.originatingAddress)?:return@background
            val at=first.timestampMillis
            if(parts.size>32 || parts.any{it.isEmail || phone.safe(it.originatingAddress)!=number ||
                it.messageBody==null} || now-at !in 0..180_000 || !s.active(at))return@background
            val body=parts.joinToString(""){it.messageBody}.take(4096)
            if(body.isBlank() || automatedInput(body))return@background
            val peer=vault.hash(number)
            val id="chat:sms:"+vault.hash("$peer/$at/$body")
            val event=assistant.identity(c,number,id,at,Pathway.SMS,body)?:return@background
            val p=c.profile(s.profile)
            if(p.timing==Timing.OFF || !allowed(p.audience,event.kind) ||
                event.kind==Kind.UNKNOWN && !p.generic)return@background
            assistant.run(c,s,event)
        }
    }
}

class LiveAssistant(private val app:StatusApp) {
    private val phone get()=app.phone
    private val manager=ConversationManager(app.db,app,{app.time.now},app.vault::seal,app.brain)
    fun identity(c:Config,number:String,id:String,at:Long,via:Pathway,body:String=""):Inbound? {
        val key=app.vault.hash(number)
        val person=c.people.singleOrNull{it.key==key}
        if(person?.never==true || person?.vip==true)return null
        val saved=phone.saved(number)
        val kind=when {
            !saved->Kind.UNKNOWN
            person?.trusted==true->Kind.TRUSTED
            person?.selected==true->Kind.SELECTED
            else->Kind.SAVED
        }
        val name=person?.label?.takeIf{saved && it.isNotBlank()} ?: if(saved) runCatching{
            app.contentResolver.query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI,Uri.encode(number)),
                arrayOf(PhoneLookup.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else "" }
        }.getOrNull().orEmpty() else ""
        return Inbound(id,key,number,name.take(80),kind,at,via,body)
    }

    fun run(c:Config,s:Session,e:Inbound,extra:()->Boolean={true},direct:((String)->Unit)?=null) {
        val p=c.profile(s.profile)
        val slot=p.sim?:c.sim
        val chosen=if(e.sms)phone.sim(slot) else null
        val port=object:ReplyPort {
            override val sim=chosen?.label?:e.via.label
            override fun parts(body:String)=phone.manager(chosen!!.id).divideMessage(body).size
            override fun check():Boolean {
                if(app.read().revision!=c.revision || !phone.unlocked || !phone.contacts ||
                    !s.active(app.time.now) || app.resolve(c)!=s || phone.safe(e.number)!=e.number ||
                    phone.saved(e.number)!=(e.kind!=Kind.UNKNOWN) || !extra())return false
                if(e.via==Pathway.SMS && (!c.ai.sms || !app.granted(RECEIVE_SMS)))return false
                if(!e.sms)return direct!=null
                val current=phone.sim(slot)
                return phone.sms && chosen?.problem==null && current.problem==null && current.id==chosen?.id
            }
            override fun submit(id:String,text:String){
                if(e.sms)app.carrier.submit(id,e.number,chosen!!.id,text) else checkNotNull(direct)(text)
            }
        }
        fun handle(resume:Boolean)=manager.receive(c,s,e,port,app.time.zone(),phone.use24,resume)
        val due=handle(false).due ?: return
        app.io.launch {
            delay((due-app.time.now).coerceAtLeast(1))
            runCatching{ if(app.time.now<=due+10_000 && app.read().revision==c.revision)handle(true) }
                .onFailure {app.fault.value="Batched reply unavailable. Check History."}
        }
    }
}
