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

import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable fun History(vm:StatusVM,d:Display,go:(String)->Unit) {
    val rows by vm.records.collectAsStateWithLifecycle(emptyList())
    var query by remember{mutableStateOf("")}
    var filter by remember{mutableStateOf("All")}
    var clear by remember{mutableStateOf(false)}
    var limit by remember{mutableIntStateOf(30)}
    val shown=rows.filter{(filter=="All" || it.status(d.now)==filter) &&
        listOf(it.mask,it.profile,it.reason,it.sim,it.action,it.language).any{v->v.contains(query,true)}}
    if(clear) Confirm("Clear local history?","This clears AI transcripts and cancels pending replies. Quotas, system SMS history and carrier records are unchanged.","Clear",{clear=false}){
        vm.task {synchronized(vm.app){
            vm.app.db.runInTransaction {vm.app.dao.pending().forEach{vm.app.dao.remove(it.id)}; vm.app.dao.clear()
                val threads=vm.app.db.conversations()
                threads.pruneTurns(Long.MAX_VALUE)
                threads.pruneThreads(Long.MAX_VALUE)
                threads.redact()
            }
        }}
    }
    Page {
        Heading("History")
        Wrap {
            Link("AI simulator"){go("AiTest")}
            Link("Wake-up digest"){go("Digest")}
            Link("No-send simulator"){go("Simulator")}
            Link("WhatsApp simulator"){go("ChatTest")}
            Link("Diagnostics"){go("Access")}
        }
        Field("Search last 4 digits, profile or reason",query){query=it}
        Expand("Outcome · ${filter.lowercase()}"){
            Options(listOf("All")+Result.entries.map{it.name},filter){filter=it}
        }
        if(shown.isEmpty()) Panel {
            Label(if(rows.isEmpty())"No events recorded" else "No matching events")
            Hint("Only supported calls and WhatsApp events shared by Android can appear here. Simulations stay separate.")
        }
        for(row in shown.take(limit)) key(row.id){
            Panel {
                Label("${row.status(d.now)}  /  ${row.mask}")
                Text("${row.profile} · ${row.action}",style=MaterialTheme.typography.titleMedium)
                Text(if(row.status(d.now)=="SKIPPED" && row.result=="WAITING") "Verification expired" else row.reason)
                val t=row.at.local(d.z)
                Hint("${t.dateLabel()} · ${t.clock(d.use24)}")
                if((row.action.contains("AI") || row.id.startsWith("chat:")) && row.parts==0) Hint("${row.language} · ${row.sim}")
                else Hint("${row.language} · ${row.sim} · ${row.parts} SMS part(s)")
                if(row.sent.isNotEmpty()) Hint("Sent ${row.sent.count{it=='1'}} · Confirmed delivered ${row.delivery.count{it=='1'}}")
                if(row.body!=null && !d.c.privateMode) Expand("View text"){
                    val text by produceState("Opening…",row.id){
                        value=withContext(Dispatchers.IO){runCatching{vm.app.vault.open(row.body)}.getOrDefault("Unavailable")}
                    }
                    Text(text)
                }
            }
        }
        if(limit<shown.size) Link("Load more"){limit+=30}
        if(rows.isNotEmpty()) Link("Clear history"){clear=true}
    }
}

@Composable fun Simulation(vm:StatusVM,d:Display,go:(String)->Unit) {
    var id by remember{mutableStateOf(SLEEP)}
    var kind by remember{mutableStateOf(Kind.TRUSTED)}
    var access by remember{mutableStateOf(Access())}
    var outcome by remember{mutableStateOf(Outcome.NEW)}
    var now by remember{mutableLongStateOf(d.now)}
    var minute by remember{mutableIntStateOf(d.c.preferred)}
    var pause by remember{mutableStateOf(false)}
    var share by remember{mutableStateOf(true)}
    var decision by remember{mutableStateOf<Decision?>(null)}
    var reset by remember{mutableIntStateOf(0)}
    val p=d.c.profile(id).copy(share=share)
    val sim=remember(id,kind,reset){ Simulator{access} }
    val start=remember(sim){now}
    val end=remember(sim,minute){chooseTime(start,d.z,minute).instant}
    val session=remember(sim,end){Session(id,start,end,d.z.id)}
    val c=d.c.replace(p).copy(enabled=true,paused=pause,verified=true)
    Page {
        Heading("No-send simulator")
        Link("AI conversation scenarios"){go("AiTest")}
        Hint("Isolated calls with automation assumed on. No number, carrier or real history. Change the clock, then reset to start a new session.")
        Panel {
            Label("Profile")
            Options(c.profiles.filter{it.enabled}.map{it.id},id,{c.profile(it).name}){id=it;decision=null}
            Label("Caller")
            Options(Kind.entries,kind){kind=it;decision=null}
            Toggle("Share time",share){share=it}
            Toggle("Pause all",pause){pause=it}
        }
        TimeButton("Simulated clock",now.local(d.z).let{it.hour*60+it.minute},d.use24){
            now=now.local(d.z).toLocalDate().atTime(it/60,it%60).atZone(d.z).toInstant().toEpochMilli()
            reset++;decision=null
        }
        TimeButton("Session end",minute,d.use24){minute=it;decision=null}
        Panel {
            Expand("SIM, access & call result"){
                Toggle("Screening role",access.role){access=access.copy(role=it)}
                Toggle("Contacts",access.contacts){access=access.copy(contacts=it)}
                Toggle("SMS",access.sms){access=access.copy(sms=it)}
                Toggle("Call log",access.log){access=access.copy(log=it)}
                Options(listOf("Active","No default","SIM removed","No service"),access.simProblem?:"Active"){
                    access=access.copy(simProblem=it.takeUnless{v->v=="Active"})
                }
                Options(Outcome.entries,outcome){outcome=it}
            }
        }
        Primary("Simulate call",true,end!=null){
            decision=sim.call(c,session,kind,now,d.z,d.use24,outcome)
        }
        Wrap {
            Link("Call again +2 min"){now+=120000;decision=sim.call(c,session,kind,now,d.z,d.use24,outcome)}
            Link("Reset session"){reset++;decision=null}
        }
        decision?.let {r->Panel {
            Label("Offline · ${now.local(d.z).clock(d.use24)}")
            Text("${r.action.label} · ${r.reason}")
            r.body?.let{Text(it)}
            Hint("${r.parts} part(s) · ${r.language.label} · ${if(r.sim==SYSTEM_SIM)"System SIM" else "SIM #${r.sim}"}")
            Hint("Simulated replies · ${sim.submitted.size}  /  Real SMS · 0")
        }}
    }
}
