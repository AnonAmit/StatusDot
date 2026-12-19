package com.anonamit.statusdot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*
import kotlinx.coroutines.*

import androidx.compose.ui.semantics.*
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.telephony.SmsMessage
import android.widget.Toast

fun Context.launchVisible(intent:Intent) {
    try { startActivity(intent) } catch(_:Exception) {
        Toast.makeText(this,"No compatible app available. Check Android settings.",Toast.LENGTH_LONG).show()
    }
}
fun minuteString(value:Int,h24:Boolean):String {
    val t=LocalTime.of(value/60,value%60)
    return t.format(java.time.format.DateTimeFormatter.ofPattern(if(h24)"HH:mm" else "h:mm a",java.util.Locale.ENGLISH))
}
@Composable fun TimeButton(title:String,value:Int,h24:Boolean,onChange:(Int)->Unit) {
    val ctx=LocalContext.current
    Column(Modifier.fillMaxWidth().clip(round).background(paper).clickable {
        TimePickerDialog(ctx,{_,h,m->onChange(h*60+m)},value/60,value%60,h24).show()
    }.padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Label(title)
        DotTime(minuteString(value,h24))
        Hint("Tap to select or type a time")
    }
    var keyboard by remember{mutableStateOf(false)}
    if(keyboard) {
        var h by remember{mutableStateOf((if(h24)value/60 else (value/60+11)%12+1).toString())}
        var m by remember{mutableStateOf((value%60).toString().padStart(2,'0'))}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Box(Modifier.weight(1f)){Field("Hour",h,true){h=it.filter(Char::isDigit).take(2)}}
            Box(Modifier.weight(1f)){Field("Minute",m,true){m=it.filter(Char::isDigit).take(2)}}
        }
        val hour=h.toIntOrNull()
        val minutes=m.toIntOrNull()
        val correct=hour in (if(h24)0..23 else 1..12) && minutes in 0..59
        if(!correct) Hint("Enter ${if(h24)"0–23" else "1–12"} hours and 0–59 minutes.")
        Link("Apply time",correct){
            onChange((if(h24) hour!! else hour!!%12+if(value>=720)12 else 0)*60+minutes!!)
            keyboard=false
        }
    } else Link("Type time"){keyboard=true}
    if(!h24) Options(listOf("AM","PM"),if(value>=720)"PM" else "AM") {
        onChange(value%720+if(it=="PM")720 else 0)
    }
}
@Composable fun DayButton(value:LocalDate,onChange:(LocalDate)->Unit){
    val ctx=LocalContext.current
    Link("Pick date · $value") {
        DatePickerDialog(ctx,{_,y,m,d->onChange(LocalDate.of(y,m+1,d))},value.year,value.monthValue-1,value.dayOfMonth).show()
    }
}
@Composable fun AlarmButton(ms:Long,d:Display) {
    val ctx=LocalContext.current
    val t=ms.local(d.z)
    val minute=t.hour*60+t.minute
    val exact=ms%60000L==0L && chooseTime(d.now,d.z,minute).instant==t.withSecond(0).withNano(0).toInstant().toEpochMilli() && t.second==0
    Link(if(exact)"Set alarm in Clock" else "Open Clock for manual setup") {
        val clock=Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_MESSAGE,"StatusDot · Wake up")
            .putExtra(AlarmClock.EXTRA_HOUR,t.hour).putExtra(AlarmClock.EXTRA_MINUTES,t.minute).putExtra(AlarmClock.EXTRA_SKIP_UI,false)
        val open=Intent(AlarmClock.ACTION_SHOW_ALARMS)
        if(exact) runCatching{ctx.startActivity(clock)}.onFailure{ctx.launchVisible(open)}
        else ctx.launchVisible(open)
    }
    Hint((if(!exact)"Clock can’t target this exact date or second. " else "")+
        "Optional. Confirm in Clock. Changing or ending a status never changes a Clock alarm.")
}
@Composable fun SimChoice(caps:Capabilities,value:Int?,global:Int?,change:(Int?)->Unit) {
    val ids=mutableListOf<Int?>()
    if(global!=null) ids+=null
    ids+=SYSTEM_SIM
    ids.addAll(caps.sims.map{it.id})
    if(value !in ids) ids+=value
    fun label(n:Int?):String=when(n) {
        null -> "Inherit · "+if(global==SYSTEM_SIM)"system" else "SIM #$global"
        SYSTEM_SIM -> "System default"
        else -> caps.sims.find{it.id==n}?.label?:"Unavailable #$n"
    }
    Label("Outgoing SMS")
    Options(ids,value,::label,change)
    Hint(caps.system.problem?:caps.system.label)
    if(caps.sims.isEmpty()) Hint("For explicit SIM selection, allow Phone access in Setup.")
}
@Composable fun Preview(p:Profile,end:Long?,d:Display,edit:(Profile)->Unit) {
    var kind by remember{mutableStateOf(Kind.TRUSTED)}
    var contact by remember{mutableStateOf<Person?>(null)}
    val language=contact?.language?:p.language
    val manual=render(p,language,kind,end,d.now,d.z,d.use24)
    val body=if(p.timing==Timing.OFF) manual else if(d.c.ai.enabled)
        AiText.opening(d.c.replace(p),Session(p.id,d.now,end,d.z.id),kind,language,d.z,d.use24,contact?.label.orEmpty())
        else automatic(manual,language)
    val eligible=allowed(p.audience,kind) && kind!=Kind.VIP && (kind!=Kind.UNKNOWN || p.generic)
    val count=remember(body) { body?.let{runCatching{SmsMessage.calculateLength(it,false)[0]}.getOrDefault(estimateParts(it))}?:0 }
    val ctx=LocalContext.current
    Panel {
        Label("SMS preview")
        Options(Kind.entries,kind,{it.name.lowercase().replaceFirstChar(Char::uppercase)}){kind=it;contact=null}
        if(d.c.people.isNotEmpty()) Expand("Preview a saved person") {
            for(person in d.c.people) Link("${person.label} ${person.mask}") {
                contact=person
                kind=when{
                    person.vip->Kind.VIP
                    person.trusted->Kind.TRUSTED
                    person.selected->Kind.SELECTED
                    else->Kind.SAVED
                }
            }
        }
        contact?.let{Hint("Saved · ${it.mask} · ${language.label}")}
        when {
            contact?.never==true -> Text("Never text · No SMS")
            kind==Kind.VIP -> Text("Let ring · No SMS")
            !eligible -> Text("No SMS for this audience")
            body==null -> Text("Check template tokens")
            else -> {
                Text(body,lineHeight=23.sp)
                Hint("${language.label} · $count part(s) · ${if(p.timing==Timing.OFF)"Manual only" else p.timing.label}")
                if(count>d.c.hourly || count>d.c.daily) Hint("This exceeds your part limit and will be skipped.")
                if((count>1 || p.compact) && kind!=Kind.UNKNOWN)
                    Toggle("Compact version",p.compact){edit(p.copy(compact=it))}
                Link("Open SMS composer · manual"){
                    ctx.launchVisible(Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:")).putExtra("sms_body",manual.orEmpty()))
                }
            }
        }
        Hint("Part estimates include the automated notice when enabled. The manual composer omits it. Actual SMS parts depend on your SIM.")
        if(d.c.chat.enabled && p.id in d.c.chat.profiles) {
            Label("WhatsApp preview")
            when {
                contact?.never==true || kind==Kind.VIP -> Hint("Excluded · no reply")
                kind!=Kind.SELECTED && kind!=Kind.TRUSTED -> Hint("Selected saved people only")
                else -> Text(automatic(manual,language)?:"Check your template")
            }
            Hint("Only selected or trusted saved numbers can receive automatic WhatsApp replies.")
        }
    }
}
@Composable fun TemplateEditor(p:Profile,change:(Profile)->Unit) {
    var timed by remember{mutableStateOf(false)}
    Options(listOf(false,true),timed,{if(it)"With time" else "Hidden time"}){timed=it}
    val k=p.key(p.language,timed)
    val raw=p.template(p.language,timed)
    fun set(s:String)=change(p.copy(messages=p.messages+(k to s)))
    Hint(if(k in p.messages)"Custom wording" else "Using built-in fallback · Edit to personalize wording or gender.")
    Field("Text · ${p.language.label}",raw,lines=4){set(it.take(1500))}
    if(!validTemplate(raw,timed)) Hint("Remove invalid tokens. Hidden-time text accepts only {status}.")
    Wrap {
        for(t in tokens.filter{timed || it=="status"}) Link("{$t}") {set("$raw {$t}")}
    }
    Link("Reset this wording"){change(p.copy(messages=p.messages-k))}
}
@Composable fun Behavior(p:Profile,d:Display,change:(Profile)->Unit) {
    var confirm by remember{mutableStateOf(false)}
    if(confirm) Confirm("Decline calls?","Android will reject eligible calls while this profile is active. They remain in call history.","Decline",{confirm=false}){
        change(p.copy(action=Action.DECLINE))
    }
    Panel {
        Label("Call action")
        Options(Action.entries,p.action,{it.label}){
            if(it==Action.DECLINE) confirm=true else change(p.copy(action=it))
        }
        Label("Who is affected")
        Options(Audience.entries,p.affect,{it.label}){change(p.copy(affect=it))}
        Label("Reply timing")
        val verified=d.c.verified && d.caps.access.log && p.action!=Action.DECLINE
        Options(Timing.entries.filter{it.ordinal<2 || verified},p.timing,{it.label}){change(p.copy(timing=it))}
        if(p.timing==Timing.FIRST) Hint("Immediate texts may go out even if you answer.")
        if(!verified) Hint(if(p.action==Action.DECLINE)"App decline cannot verify a miss or a manual decline." else
            "Verified outcomes require optional call log and Phone access in Setup.")
        Label("Text recipients")
        Options(Audience.entries,p.audience,{it.label}){change(p.copy(audience=it))}
        if(p.audience==Audience.ALL) Toggle("Generic reply to unknown callers",p.generic,
            "No name, activity or schedule is shared."){change(p.copy(generic=it))}
        Toggle(if(p.id==SLEEP)"Share wake-up time" else "Share availability",p.share){change(p.copy(share=it))}
        if(p.share) Toggle("Trusted only",p.trustedOnly,"Off shares with all eligible saved recipients."){change(p.copy(trustedOnly=it))}
    }
    Panel {
        Expand("Language, templates & advanced") {
            if(p.id==SLEEP) Options(listOf(true,false),p.formal,{if(it)"Formal" else "Personal"}){change(p.copy(formal=it))}
            Options(Language.entries,p.language,{it.label}){change(p.copy(language=it))}
            TemplateEditor(p,change)
            Toggle("Use global cooldown",p.cooldown==null,"Global · ${d.c.cooldown} minutes"){change(p.copy(cooldown=if(it)null else d.c.cooldown))}
            p.cooldown?.let { n-> Count("Cooldown minutes",n,1..1440){change(p.copy(cooldown=it))} }
            Toggle("Once per session",p.once){change(p.copy(once=it))}
            SimChoice(d.caps,p.sim,d.c.sim){change(p.copy(sim=it))}
            Link("Reset inherited settings"){change(p.copy(sim=null,cooldown=null))}
        }
    }
}

@Composable fun Editor(vm:StatusVM,d:Display,input:Draft,close:()->Unit) {
    val c=d.c
    var p by remember{mutableStateOf(input.profile)}
    val sleeping=p.id==SLEEP
    val free=p.id==FREE
    val manage=input.manage
    val current=remember{d.s}
    val original=if(input.edit) current.end?.local(d.z) else null
    var minute by remember{mutableIntStateOf(
        if(original!=null) original.hour*60+original.minute else if(sleeping) c.preferred else
            d.now.local(d.z).plusMinutes(p.minutes.coerceAtLeast(60).toLong()).let{it.hour*60+it.minute})}
    var date by remember{mutableStateOf(original?.toLocalDate())}
    var mode by remember{mutableIntStateOf(when{
        manage -> 1
        input.edit -> if(original==null)2 else 0
        sleeping -> 0
        p.minutes==0 -> 2
        else -> 1
    })}
    var duration by remember{mutableIntStateOf(p.minutes.takeIf{it>0}?:60)}
    val choice=when(mode){
        0 -> chooseTime(d.now,d.z,minute,date)
        1 -> Choice(d.now+duration*60000L)
        else -> Choice()
    }
    val end=choice.instant
    val today=d.now.local(d.z).toLocalDate()
    val valid=when{
        p.name.isBlank() || p.name.any{it=='{' || it=='}'} -> "Enter a title without braces."
        p.messages.any{!validTemplate(it.value,it.key.split('-')[1]=="true")} -> "Fix the message template before saving."
        p.timing.ordinal>=2 && (p.action==Action.DECLINE || !c.verified || !d.caps.access.log) -> "Choose a supported reply timing."
        input.edit && current!=d.s -> "Session changed. Close and open again."
        !manage && c.paused -> "Resume all before starting."
        else -> choice.error
    }
    Page {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)){Heading(p.name.ifBlank{"Custom profile"})}
            Link("Cancel",click=close)
        }
        if(p.custom) {
            Field("Title",p.name){p=p.copy(name=it.take(36))}
            Wrap {
                glyphs.forEach {g->
                    Surface(onClick={p=p.copy(glyph=g)},shape=CircleShape,color=if(p.glyph==g)MaterialTheme.colorScheme.surfaceVariant else base,
                        modifier=Modifier.size(52.dp).semantics{contentDescription="Icon $g"}) {
                        Box(contentAlignment=Alignment.Center){Glyph(g,30.dp)}
                    }
                }
            }
        }
        if(!manage) Options(listOf(0,1,2),mode,{when(it){
            0 -> if(sleeping)"Wake up at" else "Available at"
            1 -> if(sleeping)"Sleep for" else "Duration"
            else -> "Until I turn it off"
        }}){mode=it}
        when(mode) {
            0 -> {
                TimeButton(if(sleeping)"Wake up at" else "Available at",minute,d.use24){minute=it}
                Options(listOf<LocalDate?>(null,today,today.plusDays(1)),date,{
                    when(it){null->"Next";today->"Today";else->"Tomorrow"}
                }){date=it}
                DayButton(date?:end?.local(d.z)?.toLocalDate()?:today){date=it}
                choice.note?.let { Hint(it) }
            }
            1 -> {
                Label(if(manage)"Default duration" else "Duration")
                Options(listOf(15,30,60,120,240,480),duration,{remaining(it*60000L)}){duration=it}
                Count("Minutes",duration,1..10080){duration=it}
            }
        }
        if(!manage && end!=null) {
            Text("${d.whenLabel(end)} · ${remaining(end-d.now)}",style=MaterialTheme.typography.titleLarge)
            Hint("${end.local(d.z).dateLabel()} · ${d.z.id}")
            if(sleeping && mode==0) AlarmButton(end,d)
        }
        choice.error?.let{Text(it)}
        if(free) Hint("Available overrides schedules and game detection. No call changes or SMS.")
        else {
            Behavior(p,d){p=it}
            if(!c.enabled || !d.caps.access.role || !d.caps.access.contacts)
                Hint("Status only until you enable automation and complete screening access in Settings.")
            else if(!d.caps.access.sms) Hint("Automatic SMS unavailable. Calls can still be handled.")
            Hint("${p.action.label} · ${p.timing.label} · ${p.audience.label}\nSaving also updates this profile’s defaults.")
            Preview(p,end,d){p=it}
        }
        valid?.let {Text(it)}
        Primary(when{
            manage -> "Save profile"
            input.edit -> "Save changes"
            sleeping -> "Start sleeping"
            free -> "Stay available"
            else -> "Start ${p.name}"
        },true,valid==null){
            val now=vm.time.now
            if(end!=null && end<=now) {vm.alert.value="Time has passed. Check the date.";return@Primary}
            val saved=p.copy(minutes=if(mode==1)duration else if(mode==2)0 else p.minutes)
            vm.save {old->
                if(input.edit && vm.app.resolve(old)!=current) old else {
                    val next=old.replace(saved)
                    if(manage) next else {
                        val actual=if(mode==1) now+duration*60000L else end
                        val session=if(input.edit) current.copy(end=actual,revision=current.revision+1,origin=Origin.MANUAL)
                            else Session(p.id,now,actual,d.z.id)
                        (if(input.edit) next.finish(current) else next).copy(manual=session,
                            preferred=if(sleeping && mode==0)minute else old.preferred)
                    }
                }
            }
            close()
        }
        Spacer(Modifier.height(24.dp))
    }
}
