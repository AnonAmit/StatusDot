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

private val weekday=listOf("Mon","Tue","Wed","Thu","Fri","Sat","Sun")
fun Rule.frequency()=if(days.isEmpty()) date else days.sorted().joinToString(" "){weekday[it-1]}
fun Rule.interval(d:Display)=minuteString(from,d.use24)+" – "+minuteString(to,d.use24)+(if(to<from)" · overnight" else "")
@Composable fun Schedules(vm:StatusVM,d:Display,go:(String)->Unit,open:(Rule)->Unit) {
    val c=d.c
    var delete by remember{mutableStateOf<Rule?>(null)}
    delete?.let{rule->Confirm("Delete schedule?","This also ends its current occurrence.","Delete",{delete=null}){
        vm.save{it.copy(rules=it.rules-rule)}
    }}
    Page {
        Heading("Schedule")
        Hint("Pause all → Manual → Schedule → Gaming → Available. The first matching schedule wins.")
        Primary("Add schedule"){open(Rule(date=d.now.local(d.z).toLocalDate().toString()))}
        if(c.rules.isEmpty()) Panel {
            Glyph("Working",44.dp)
            Text("No schedules yet")
            Hint("Set a one-time block or repeat it on chosen days, including overnight.")
        }
        c.rules.forEachIndexed{i,r->
            val occurrence=r.next(d.now,d.z)
            val conflict=c.rules.take(i).any{prev->
                val other=prev.next(d.now,d.z)
                other!=null && occurrence!=null && other.start<occurrence.end!! && occurrence.start<other.end!!
            }
            fun update(rule:Rule)=vm.save{old->old.copy(rules=old.rules.map{if(it.id==r.id)rule else it})}
            Panel {
                Toggle("${i+1}  /  ${c.profiles.find{it.id==r.profile}?.name}",r.enabled){update(r.copy(enabled=it,revision=r.revision+1))}
                Text(r.interval(d),style=MaterialTheme.typography.titleLarge)
                Hint(r.frequency())
                if(c.profile(r.profile).id==FREE) Hint("Profile disabled")
                else if(occurrence!=null) {
                    Hint("Next · ${d.whenLabel(occurrence.start)} to ${d.whenLabel(occurrence.end!!)}")
                    if(conflict) Text("Overlap · higher rule wins during shared time")
                } else if(r.enabled) Hint("No upcoming occurrence")
                r.skipped.forEach { Hint("Skipped · ${it.substringAfter('@')}") }
                Wrap {
                    Link("Edit"){open(r)}
                    if(r.skipped.isNotEmpty()) Link("Undo skips"){update(r.copy(skipped=emptySet()))}
                    if(occurrence!=null) Link("Skip once"){update(r.copy(skipped=r.skipped+occurrence.id))}
                    Link("Up",i>0){vm.save{it.copy(rules=it.rules.move(i,-1))}}
                    Link("Down",i<c.rules.lastIndex){vm.save{it.copy(rules=it.rules.move(i,1))}}
                    Link("Delete"){delete=r}
                }
            }
        }
        Panel {
            Label("Repeat callers")
            Text("Let call ${c.threshold} ring within ${c.window} min")
            Hint("Counts distinct calls, including those on cooldown. Sends no text on bypass. DND, volume and carrier settings still apply.")
            Expand("Edit repeat rule") {
                Count("Call threshold",c.threshold,2..10){v->vm.save{it.copy(threshold=v)}}
                Count("Rolling minutes",c.window,1..60){v->vm.save{it.copy(window=v)}}
                Options(Audience.entries,c.bypass,{it.label}){v->vm.save{it.copy(bypass=v)}}
            }
            Link("VIPs & trusted people · ${c.people.size}"){go("People")}
            Link("Games · ${if(c.gameEnabled)c.games.size else "Off"}"){go("Games")}
        }
    }
}
@Composable fun RuleEditor(vm:StatusVM,d:Display,input:Rule,close:()->Unit) {
    var r by remember{mutableStateOf(input)}
    var weekly by remember{mutableStateOf(input.days.isNotEmpty())}
    val options=d.c.profiles.filter{it.enabled && it.id!=FREE}
    val next=r.copy(enabled=true,skipped=emptySet()).next(d.now,d.z)
    val error=when{
        options.none{it.id==r.profile} -> "Select an enabled profile."
        weekly && r.days.isEmpty() -> "Select at least one day."
        r.from==r.to -> "Choose different start and end times."
        next==null -> "Choose a valid date and time with a future end."
        else -> null
    }
    Page {
        Heading("Schedule status")
        Options(options.map{it.id},r.profile,{d.c.profile(it).name}){r=r.copy(profile=it)}
        Options(listOf(false,true),weekly,{if(it)"Weekly" else "One time"}){
            weekly=it
            if(!it) r=r.copy(days=emptySet())
        }
        if(weekly) Wrap {
            weekday.forEachIndexed{i,day->
                val on=(i+1) in r.days
                FilterChip(on,{r=r.copy(days=if(on)r.days-(i+1) else r.days+(i+1))},{Text(day)},modifier=Modifier.heightIn(min=48.dp))
            }
        } else DayButton(LocalDate.parse(r.date)){r=r.copy(date=it.toString())}
        TimeButton("From",r.from,d.use24){r=r.copy(from=it)}
        TimeButton("Until",r.to,d.use24){r=r.copy(to=it)}
        Hint("Local time · ${d.z.id}. Clock changes skip missing times and use the first repeated hour.")
        if(error!=null) Text(error) else if(next!=null) {
            Text("${d.whenLabel(next.start)} → ${d.whenLabel(next.end!!)}")
            if(next.active(d.now)) Hint("Already in this time range. Saving an enabled rule can activate it immediately.")
        }
        Toggle("Enabled",r.enabled){r=r.copy(enabled=it)}
        Primary("Save schedule",true,error==null){
            val draft=r.copy(revision=r.revision+1,skipped=emptySet())
            vm.save{c->c.copy(rules=if(c.rules.any{it.id==r.id})c.rules.map{if(it.id==r.id)draft else it} else c.rules+draft)}
            close()
        }
        Link("Cancel",click=close)
    }
}
