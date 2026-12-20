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

import android.Manifest.permission.*
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.CommonDataKinds.Phone as ContactPhone
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable fun Setup(vm:StatusVM,d:Display,done:()->Unit){
    val ctx=LocalContext.current
    val caps=d.caps
    val a=caps.access
    val connected by vm.app.chatConnected.collectAsStateWithLifecycle()
    val c=d.c
    val role=rememberLauncherForActivityResult(StartActivityForResult()){vm.refresh()}
    val request=rememberLauncherForActivityResult(RequestMultiplePermissions()){vm.refresh()}
    fun ask(vararg permissions:String){request.launch(arrayOf(*permissions))}
    @Composable fun Need(name:String,ok:Boolean,help:String,supported:Boolean=true,action:()->Unit) {
        Column {
            Text(name,style=MaterialTheme.typography.titleMedium)
            Hint(help)
            if(ok) Label("Working · Access granted")
            else if(!supported) Label("Unsupported")
            else Link("Needs setup · Allow $name",click=action)
        }
    }
    Page {
        Heading("Access & automation")
        Hint("SIM screening requires the screening role and Contacts. WhatsApp only needs Contacts and notification access. Carrier SMS also requires Send SMS.")
        Panel {
            Need("Screening",a.role,"Android chooses one screening app. This can replace your caller ID or spam app. Your dialer stays the same.",caps.roleSupported){
                runCatching{role.launch(ctx.service<RoleManager>().createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))}
                    .onFailure{vm.alert.value="Screening selection unavailable."}
            }
            Need("Contacts",a.contacts,"Checks one caller at a time. Without access, calls pass through and no SMS goes out."){ask(READ_CONTACTS)}
            Need("Automatic SMS",a.sms,"Restricted by Android and some installers. The simulator and manual composer remain available. Carrier charges apply.",caps.hardware){ask(SEND_SMS)}
            Label("Outgoing SIM")
            val sim=if(c.sim==SYSTEM_SIM)caps.system else caps.sims.find{it.id==c.sim}
            Text(sim?.problem?:sim?.label?:"Needs setup · selected SIM missing")
            Hint("Carrier delivery · Untested")
            Need("Phone",ctx.granted(READ_PHONE_STATE),"Optional. List active SIMs and check service for explicit routing."){ask(READ_PHONE_STATE)}
        }
        Panel {
            Label("Optional access")
            Toggle("Verify call outcomes",c.verified,"Requires restricted Call Log and Phone access. Uses a narrow record match after the call. Uncertain results are skipped."){on->
                vm.save{it.copy(verified=on)}
                if(on && !a.log) ask(READ_CALL_LOG,READ_PHONE_STATE)
            }
            if(c.verified) Need("Call log",a.log,"No immediate fallback if access is blocked."){ask(READ_CALL_LOG,READ_PHONE_STATE)}
            else Hint("Call log · Off")
            Need("Receive SMS",ctx.granted(RECEIVE_SMS),"Only for AI replies to new messages. Android may restrict this access.",caps.hardware){ask(RECEIVE_SMS)}
            Need("Notifications",caps.notifications,"Wake-up digests and optional active-status controls. Hidden on the lock screen."){
                if(Build.VERSION.SDK_INT>=33) ask(POST_NOTIFICATIONS)
                else ctx.launchVisible(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,ctx.packageName))
            }
            Need("Usage Access",caps.usage,"Only for opt-in detection of selected games."){
                ctx.launchVisible(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            Link("Open Android app settings"){ctx.launchVisible(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:${ctx.packageName}")))}
        }
        Panel {
            Label("Activation summary")
            Hint("Automatic SMS and WhatsApp replies now identify themselves. Longer SMS may use extra paid parts. Review each preview before enabling.")
            Hint("This beta has separate settings. Pause any other StatusDot installation before enabling live automation.")
            Text(autoNotice(Language.EN))
            Hint(if(!c.chat.enabled) "WhatsApp · Off" else
                "WhatsApp · Selected saved contacts · " + (if(connected) "Listener connected" else "Check notification access") +
                    (if(c.chat.fallback) " · SMS fallback enabled" else " · No SMS fallback"))
            Text(if(c.paused)"Paused" else "Now · ${d.p.name}")
            Hint("Active profiles can silence or reject eligible calls as configured. Immediate texts may be submitted before you answer. DND and volume still apply.")
            c.profiles.filter{it.enabled && it.id!=FREE}.forEach{p->
                Text("${p.name} · ${p.action.label}",style=MaterialTheme.typography.titleSmall)
                Hint(if(a.sms)"${p.timing.label} · ${p.audience.label}" else "Automatic SMS unavailable")
            }
            Hint("SMS may cost money. The carrier and default messaging app may keep sent texts. Caller ID can be spoofed.")
            if(!c.enabled || !c.simRules) Primary(if(c.enabled) "Also enable SIM calls" else "Enable SIM call rules",true,a.role && a.contacts){
                vm.save{it.copy(onboarded=true,enabled=true,simRules=true,noticeReviewed=true)}
                done()
            }
            if(c.ai.enabled && c.ai.sms && (!c.enabled || c.simRules)) {
                Link("Enable messages without SIM screening",a.contacts && a.sms && ctx.granted(RECEIVE_SMS)) {
                    vm.save{it.copy(onboarded=true,enabled=true,simRules=false,noticeReviewed=true)}
                    done()
                }
                Hint("Enables eligible SMS and any configured WhatsApp replies. SIM calls ring normally.")
            }
            if(c.chat.enabled && (!c.enabled || c.simRules) && !(c.ai.enabled && c.ai.sms)) {
                Link("Enable WhatsApp only",connected && a.contacts) {
                    vm.save { it.copy(onboarded=true,enabled=true,simRules=false,noticeReviewed=true) }
                    done()
                }
                Hint("WhatsApp only leaves SIM calls unchanged. An explicitly enabled WhatsApp SMS fallback can still send texts.")
            }
            if(c.enabled) Primary("Disable automation"){vm.save{it.copy(enabled=false)}}
            Link(if(c.onboarded)"Done" else "Continue with automation off"){
                if(!c.onboarded) vm.save{it.copy(onboarded=true,enabled=false)}
                done()
            }
        }
    }
}
@Composable fun SettingsPage(vm:StatusVM,d:Display,mode:String,go:(String)->Unit) {
    val c=d.c
    val usage by vm.usage.collectAsStateWithLifecycle(emptyList())
    val b=balance(c,usage.ledger(),"",d.now,d.z)
    Page {
        Heading("Settings")
        Panel {
            Toggle("Automation",c.enabled,"Master switch for SIM calls, SMS and WhatsApp"){on->
                if(on) go("Access") else vm.save{it.copy(enabled=false)}
            }
            Toggle("Pause all",c.paused,"Overrides manual, scheduled and Gaming rules."){v->vm.save{it.copy(paused=v)}}
            Link("Access & diagnostics"){go("Access")}
            Link("AI Replies"){go("AI")}
            Hint(if(c.ai.enabled)"${c.ai.tier.label} · ${c.ai.maxReplies} replies per contact" else "AI off · Fixed replies only")
            Link("WhatsApp replies"){go("Chat")}
            Hint(if(!c.chat.enabled) "WhatsApp off · tap to set up" else if(c.chat.fallback) "Selected people · SMS fallback allowed" else "Selected people · WhatsApp only")
            Link("No-send simulator"){go("Simulator")}
        }
        Panel {
            Link("Manage profiles"){go("Profiles")}
            Link("People & languages"){go("People")}
            Link("Game detection"){go("Games")}
            Label("Appearance")
            Options(listOf("Dark","Light","System"),mode,change=vm::appearance)
            Toggle("Active notification",c.notify,"Extend or end the active status."){v->
                if(v && !d.caps.notifications) go("Access") else vm.save{it.copy(notify=v)}
            }
            Hint("Add the tile from Quick Settings or long-press your home screen for two widget sizes.")
        }
        Panel {
            Label("SMS allowance")
            Text("${b.hour.coerceAtLeast(0)} / ${c.hourly} this hour  ·  ${b.day.coerceAtLeast(0)} / ${c.daily} today")
            Hint("Parts left. Hourly usage rolls off after 60 minutes. Daily limits reset at ${b.reset.local(d.z).clock(d.use24)}. Carrier charges and limits may apply.")
            Expand("Limits & cooldown") {
                Count("Parts per hour",c.hourly,1..200){n->vm.save{it.copy(hourly=n)}}
                Count("Parts per day",c.daily,1..999){n->vm.save{it.copy(daily=n)}}
                Count("Replies per caller per day",c.perCaller,1..50){n->vm.save{it.copy(perCaller=n)}}
                Count("Global cooldown · minutes",c.cooldown,1..1440){n->vm.save{it.copy(cooldown=n)}}
            }
            SimChoice(d.caps,c.sim,null){id->vm.save{it.copy(sim=id?:SYSTEM_SIM)}}
            Hint("StatusDot never guesses the incoming SIM. Check the Android SMS default after changing SIMs.")
        }
        Panel {
            Label("Privacy")
            Toggle("Private history",c.privateMode,"Hides ordinary reply bodies. AI transcripts remain encrypted for the digest until cleared or expired."){v->vm.save{it.copy(privateMode=v)}}
            Count("History retention · days",c.retention,1..90){n->vm.save{it.copy(retention=n)}}
            Hint("Use Pause all to stop automation immediately. To restore a previous screener, open Android’s default apps settings.")
            val ctx=LocalContext.current
            Link("Default apps"){ctx.launchVisible(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))}
        }
    }
}
fun <T> List<T>.move(index:Int,step:Int):List<T> = toMutableList().apply{
    if(index in indices && index+step in indices) add(index+step,removeAt(index))
}
@Composable fun Profiles(vm:StatusVM,d:Display,open:(Draft)->Unit) {
    val c=d.c
    var delete by remember{mutableStateOf<Profile?>(null)}
    delete?.let{p->
        val count=c.rules.count{it.profile==p.id}
        Confirm("Delete ${p.name}?","This ends this profile and cancels its $count linked schedule(s).","Delete & cancel",{delete=null}){
            vm.save{old->old.copy(profiles=old.profiles-p,rules=old.rules.filterNot{it.profile==p.id},manual=old.manual?.takeUnless{it.profile==p.id})}
        }
    }
    Page {
        Heading("Profiles")
        Primary("Create profile"){open(Draft(newProfile(),manage=true))}
        c.profiles.forEachIndexed {i,p->
            Panel {
                Glyph(p.glyph,36.dp)
                Text(p.name,style=MaterialTheme.typography.titleLarge)
                Hint("${p.action.label} · ${p.timing.label} · ${p.language.label}")
                if(p.custom) Toggle("Enabled",p.enabled,"Disabling also ends this status and suspends linked schedules."){v->
                    vm.save{old->old.replace(p.copy(enabled=v)).copy(manual=old.manual?.takeUnless{!v && it.profile==p.id})}
                }
                Wrap {
                    if(p.id!=FREE){
                        Link("Edit"){open(Draft(p,manage=true))}
                        Link("Duplicate"){
                            val copy=p.copy(id=uuid(),name="${p.name} copy",custom=true,enabled=true,
                                action=if(p.action==Action.DECLINE)Action.RING else p.action)
                            val messages=buildMap {
                                for(l in Language.entries) for(t in listOf(true,false)) put(copy.key(l,t),p.template(l,t))
                            }
                            open(Draft(copy.copy(messages=messages),manage=true))
                        }
                    }
                    if(p.custom) Link("Delete"){delete=p}
                    Link("Up",i>0){vm.save{it.copy(profiles=it.profiles.move(i,-1))}}
                    Link("Down",i<c.profiles.lastIndex){vm.save{it.copy(profiles=it.profiles.move(i,1))}}
                }
            }
        }
    }
}
@Composable fun People(vm:StatusVM,d:Display) {
    var raw by remember{mutableStateOf("")}
    var draft by remember{mutableStateOf<Person?>(null)}
    val ctx=LocalContext.current
    val picker=rememberLauncherForActivityResult(StartActivityForResult()){r->
        r.data?.data?.let{uri->
            runCatching { ctx.contentResolver.query(uri,arrayOf(ContactPhone.NUMBER),null,null,null)?.use {
                if(it.moveToFirst()) raw=it.getString(0).orEmpty()
            }}.onFailure{vm.alert.value="Couldn’t read that number. Enter it manually."}
        }
    }
    Page {
        Heading("People")
        Hint("Only a keyed identifier, optional label and last four digits are stored. Trusted and selected recipients must also be saved in Contacts. VIP and Never text work for manual entries too.")
        Panel {
            Field("Indian mobile number",raw,true){raw=it}
            Wrap {
                Link("Pick contact"){
                    runCatching {picker.launch(Intent(Intent.ACTION_PICK,ContactPhone.CONTENT_URI))}
                        .onFailure{vm.alert.value="Contact picker unavailable."}
                }
                Link("Add number",raw.isNotBlank()){
                    vm.task {
                        val n=vm.app.phone.safe(raw)
                        if(n==null) vm.alert.value="Enter a valid Indian mobile number."
                        else {
                            val key=vm.app.vault.hash(n)
                            withContext(Dispatchers.Main){
                                draft=d.c.people.find{it.key==key}?:Person(key,"•••• ${n.takeLast(4)}",selected=true)
                                raw=""
                            }
                        }
                    }
                }
            }
        }
        draft?.let{p->
            Panel {
                Text(p.mask)
                Field("Private label",p.label){draft=p.copy(label=it.take(32))}
                Toggle("VIP · always pass through",p.vip){draft=p.copy(vip=it)}
                Toggle("Never text",p.never){draft=p.copy(never=it)}
                Toggle("Selected recipient",p.selected){draft=p.copy(selected=it)}
                Toggle("Trusted · include in selected",p.trusted){draft=p.copy(trusted=it)}
                Label("Language override")
                Options(listOf<Language?>(null)+Language.entries,p.language,{it?.label?:"Inherit"}){draft=p.copy(language=it)}
                Primary("Save person"){vm.save{c->c.copy(people=c.people.filterNot{it.key==p.key}+p)};draft=null}
                Link("Cancel"){draft=null}
            }
        }
        for(p in d.c.people) Panel {
            Text("${p.label}  ${p.mask}")
            Hint(listOfNotNull(if(p.vip)"VIP" else null,if(p.never)"Never text" else null,if(p.trusted)"Trusted" else null,
                if(p.selected)"Selected" else null,p.language?.label?:"Profile language").joinToString(" · "))
            Wrap {
                Link("Edit"){draft=p}
                Link("Remove"){vm.save{it.copy(people=it.people-p)};draft=null}
            }
        }
    }
}
@Composable fun Games(vm:StatusVM,d:Display) {
    val ctx=LocalContext.current
    val c=d.c
    var apps by remember{mutableStateOf<List<Pair<String,String>>>(emptyList())}
    var query by remember{mutableStateOf("")}
    LaunchedEffect(c.gameEnabled){if(c.gameEnabled) apps=withContext(Dispatchers.IO){vm.app.phone.launchable()}}
    Page {
        Heading("Game detection")
        Panel {
            Toggle("Detect selected games",c.gameEnabled){v->vm.save{it.copy(gameEnabled=v)}}
            Hint("Best effort using recent foreground events. Lock ends detection. Brief overlays get up to 8 seconds. Manual selection and schedules take priority. Gaming stays available without access.")
            Link(if(d.caps.usage)"Usage Access · Working" else "Grant Usage Access"){
                ctx.launchVisible(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        }
        if(c.gameEnabled){
            Field("Search launchable apps",query){query=it}
            apps.filter{it.second.contains(query,true) || it.first.contains(query,true) ||
                (query.equals("BGMI",true) && it.first=="com.pubg.imobile")}.forEach{(pkg,title)->
                Toggle(title,pkg in c.games,pkg){v->vm.save{it.copy(games=if(v)it.games+pkg else it.games-pkg)}}
            }
        }
    }
}
