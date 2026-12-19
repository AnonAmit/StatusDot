package com.anonamit.statusdot

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*

internal const val DIGEST="com.anonamit.statusdot.aibeta.DIGEST"
private const val DIGEST_CHANNEL="ai-digest"
private const val DIGEST_ID=91

/** Refresh comes from the UI clock, early end, tile, widget, alarm, restart and time changes. */
internal fun AiDao.closeExcept(ongoing:Set<String>,at:Long,cutoff:Long):List<AiThread> {
    pruneTurns(cutoff)
    pruneThreads(cutoff)
    return active().filter{it.session !in ongoing}.map { t->
        t.copy(closed=at,pending=null).also{save(it)}
    }.filter{it.address.isNotBlank() && it.lastAt>=cutoff}
}

internal fun StatusApp.finishDigests(c:Config,s:Session,at:Long) {
    val dao=db.conversations()
    val ended=mutableListOf<AiThread>()
    synchronized(this) {
        if(state.value?.revision!=c.revision)return
        val ongoing=buildSet {
            if(s.profile!=FREE)add(s.id)
            c.manual?.takeIf{it.active(at) && c.profile(it.profile).id!=FREE}?.let{add(it.id)}
            c.rules.mapNotNull{it.next(at,time.zone())}.filter{it.active(at) && c.profile(it.profile).id!=FREE}
                .forEach{add(it.id)}
        }
        db.runInTransaction {
            val cutoff=at-c.retention.coerceIn(1,7)*24*HOUR
            ended+=dao.closeExcept(ongoing,at,cutoff)
        }
    }
    if(ended.isEmpty())return
    digestReady.value=ended.first().session
    runCatching {notifyDigest(ended)}
    if(c.ai.tier!=Tier.TEMPLATES)io.launch {
        ended.forEach { thread->runCatching{brain.summarize(c,thread)} }
    }
}

@SuppressLint("MissingPermission")
private fun StatusApp.notifyDigest(threads:List<AiThread>) {
    val nm=service<NotificationManager>()
    if(!nm.areNotificationsEnabled())return
    nm.createNotificationChannel(NotificationChannel(DIGEST_CHANNEL,"Wake-up digests",NotificationManager.IMPORTANCE_DEFAULT)
        .apply{lockscreenVisibility=Notification.VISIBILITY_SECRET})
    val target=Intent(this,MainActivity::class.java).setAction(DIGEST)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val open=PendingIntent.getActivity(this,DIGEST_ID,target,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    nm.notify(DIGEST_ID,Notification.Builder(this,DIGEST_CHANNEL).setSmallIcon(R.drawable.ic_status)
        .setVisibility(Notification.VISIBILITY_SECRET).setAutoCancel(true).setContentIntent(open)
        .setContentTitle("Your StatusDot digest is ready")
        .setContentText("${threads.size} conversations · ${threads.count{it.urgent}} urgent").build())
}

private data class Seen(val t:AiThread,val label:String,val number:String,val why:String,val events:List<AiTurn>)

@Composable fun DigestPage(vm:StatusVM,d:Display) {
    val ctx=LocalContext.current
    val app=vm.app
    val source=remember {app.db.conversations().digests()}
    val threads by source.collectAsStateWithLifecycle(emptyList())
    val entries by produceState<List<Seen>>(emptyList(),threads) {
        value=withContext(Dispatchers.IO) {
            fun open(v:String)=if(v.isEmpty())"" else runCatching{app.vault.open(v)}.getOrDefault("")
            threads.filter{it.address.isNotBlank()}.map { t->
                val turns=app.db.conversations().turns(t.session,t.peer).map{
                    it.copy(inbound=open(it.inbound),outbound=open(it.outbound))
                }
                val number=open(t.address)
                val reason=open(t.summary).ifBlank {
                    turns.firstOrNull{it.note}?.inbound ?: when {
                        t.refused -> "Asked for private information"
                        turns.any{it.inbound.contains("Voice note")} -> "Sent a voice message"
                        else -> turns.firstOrNull()?.inbound ?: "No note left"
                    }
                }
                Seen(t,open(t.display).ifBlank{if(number.isBlank()) "Unidentified contact" else "•••• "+number.takeLast(4)},
                    number,reason.replace(Regex("\\s+")," ").take(140),turns)
            }
        }
    }
    LaunchedEffect(Unit){ctx.service<NotificationManager>().cancel(DIGEST_ID)}
    Page {
        Heading("Wake-up digest")
        Hint("${entries.count{it.t.urgent}} urgent  /  ${entries.count{it.t.refused}} private requests")
        if(entries.isEmpty())Panel {
            Label("All caught up")
            Text("Conversations appear here when a status ends.")
            Hint("AI transcripts expire within seven days. Clear history to remove them sooner.")
        }
        entries.groupBy{it.t.session}.values.forEach { group->
            val first=group.first().t
            val ended=first.closed.local(d.z)
            Label("${first.profile}  ·  ${ended.dateLabel()}  ·  ${ended.clock(d.use24)}")
            for(item in group.sortedByDescending{if(it.t.urgent)2 else if(it.t.refused)1 else 0})key(item.t.session,item.t.peer){
                Panel {
                    if(item.t.urgent || item.t.refused)Text(listOfNotNull(
                        "URGENT".takeIf{item.t.urgent},"PRIVATE REQUEST".takeIf{item.t.refused}
                    ).joinToString("  /  "),color=MaterialTheme.colorScheme.error)
                    Text(item.label,style=MaterialTheme.typography.titleLarge)
                    Hint(item.events.map{it.channel}.distinct().joinToString(" · "))
                    Text(item.why,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Expand("Conversation · ${item.t.replies} replies") {
                        item.events.forEach { row->
                            Label("${row.at.local(d.z).clock(d.use24)} · ${row.channel}")
                            Text(row.inbound)
                            if(row.outbound.isNotBlank()){
                                Text(row.outbound,Modifier.padding(start=16.dp))
                                Hint("${row.tier.label} · ${row.transition}")
                            }
                            Hint(row.reason)
                        }
                    }
                    if(Mobile.normalize(item.number)!=null) Wrap {
                        Link("Call back"){ctx.launchVisible(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",item.number,null)))}
                        Link("Open SMS"){ctx.launchVisible(Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",item.number,null)))}
                        Link("WhatsApp"){
                            val pkg=if(item.t.channel.contains("Business")) BUSINESS_APP else PERSONAL_APP
                            ctx.launchVisible(Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/"+item.number.removePrefix("+"))).setPackage(pkg))
                        }
                    }
                }
            }
        }
    }
}
