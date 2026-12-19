package com.anonamit.statusdot

import android.Manifest.permission.*
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable fun AiPage(vm:StatusVM,d:Display,go:(String)->Unit) {
    val context=LocalContext.current
    val cfg=d.c
    var ai by remember(cfg.ai){mutableStateOf(cfg.ai)}
    var confirm by remember {mutableStateOf(false)}
    val request=rememberLauncherForActivityResult(RequestMultiplePermissions()){vm.refresh()}
    fun change(value:AiSettings){ai=value}
    fun save(){
        val next=ai.copy(name=ai.name.trim(),since=vm.time.now)
        vm.save{it.copy(ai=next)}
    }
    if(confirm) Confirm("Enable AI Replies?",
        "Eligible contacts can receive multiple automatic replies. SMS parts may cost money. Encrypted AI transcripts are kept for up to seven days even with private history on. "+
            (if(ai.tier==Tier.CLOUD)"Eligible message text goes to ${ai.provider} for replies and digest summaries. " else "Replies are composed on this device. ")+
            "Pause other StatusDot installations first.",
        "Save and enable",{confirm=false}){save()}
    Page {
        Heading("AI Replies")
        Panel {
            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Glyph("Working",48.dp)
                Column {
                    Label("Beta   /   ${cfg.ai.tier.label}")
                    Text(if(cfg.paused)"Paused" else if(cfg.enabled && cfg.ai.enabled)"Ready during a status" else "Live replies off",
                        style=MaterialTheme.typography.titleMedium)
                }
            }
            Toggle("AI Replies",ai.enabled,"Replace fixed replies during an active status.") {change(ai.copy(enabled=it))}
            Field("Your first name",ai.name){change(ai.copy(name=it.take(29)))}
            Hint("Shown to eligible saved contacts. Save before leaving this page.")
            Link("Test in simulator"){go("AiTest")}
        }
        Panel {
            Label("Reply engine")
            Options(Tier.entries,ai.tier,{it.label}){change(ai.copy(tier=it))}
            when(ai.tier){
                Tier.TEMPLATES->Hint("No downloads. Intent rules work offline in English, Hindi and Hinglish.")
                Tier.DEVICE->Hint("No model installed. Using smart templates.")
                Tier.CLOUD->Hint("Cloud replies require the optional companion and your own key.")
            }
        }
        Panel {
            Label("Limits per status")
            Text("${ai.maxReplies} replies per contact",style=MaterialTheme.typography.titleLarge)
            Slider(value=ai.maxReplies.toFloat(),onValueChange={change(ai.copy(maxReplies=it.roundToInt()))},
                valueRange=1f..10f,steps=8)
            Hint("The last reply includes a sign-off. Further messages are still noted. Carrier limits can stop replies sooner.")
            Count("Contacts per status",ai.maxContacts,1..100){change(ai.copy(maxContacts=it))}
            Count("Minimum gap in seconds",ai.gap,20..300){change(ai.copy(gap=it))}
            Toggle("Chat with unknown numbers",ai.unknown,
                "Off allows only a generic opening. Requires All eligible numbers and unknown replies in the profile. Unknown numbers never receive your name or time."){change(ai.copy(unknown=it))}
            Hint("VIP and Never text always win. Repeated calls follow your existing ring-through settings.")
        }
        Panel {
            Label("Calls and messages")
            Hint("SIM calls use your screening rules. Choosing this app can replace your caller ID or spam filter.")
            Toggle("Incoming SMS",ai.sms,"Read and reply to eligible new texts during active statuses. Android shares incoming texts after you allow access."){change(ai.copy(sms=it))}
            if(ai.sms) {
                val permitted=context.granted(RECEIVE_SMS) && context.granted(SEND_SMS)
                if(permitted)Hint("Receive and send SMS allowed")
                else Link("Allow SMS access"){request.launch(arrayOf(RECEIVE_SMS,SEND_SMS))}
            }
            Hint("SMS limits · ${cfg.hourly} parts/hour, ${cfg.daily} parts/day, ${cfg.perCaller} replies per person/day. Follow-ups use the AI gap. A profile’s once-only limit still applies.")
            Label("WhatsApp")
            Hint("Notification access lets StatusDot reply on WhatsApp while your status is on. Android shares notifications from all apps. Only enabled WhatsApp apps are processed. Templates keep message processing on this phone.")
            Link("Notification access"){context.launchVisible(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}
            Link("WhatsApp rules"){go("Chat")}
            Link("Access & automation"){go("Access")}
        }
        Panel {
            Label("Reply wording")
            Hint("Your profile controls end-time sharing. Voice notes stay in WhatsApp.")
            var language by remember{mutableStateOf(Language.EN)}
            var phrase by remember{mutableStateOf(Phrase.OPENING)}
            Options(listOf(Language.EN,Language.HI,Language.ROM),language,{it.label}){language=it}
            Expand("Edit · ${phrase.name.lowercase().replace('_',' ')}"){
                Options(Phrase.entries,phrase,{it.name.lowercase().replace('_',' ')}){phrase=it}
                val key=AiText.key(language,phrase)
                val original=AiText.default(language,phrase)
                val value=ai.templates[key]?:original
                Field("Template",value,lines=4){v->
                    change(ai.copy(templates=if(v==original)ai.templates-key else ai.templates+(key to v.take(400))))
                }
                Hint("{user}   {status}   {end_time}   {contact}")
                if(value!=original && !AiText.valid(value))Hint("Remove private details, numbers, commitments or unsupported placeholders. Safety text is added automatically.")
                Link("Reset this template"){change(ai.copy(templates=ai.templates-key))}
            }
            Expand("Preview sleeping reply") {
                val s=Session(SLEEP,d.now,d.now+8*HOUR,d.z.id,"preview")
                val body=AiText.opening(cfg.copy(ai=ai),s,Kind.TRUSTED,language,d.z,d.use24,"Riya")
                Text(body)
                Hint("Trusted contact · ${estimateParts(body)} estimated SMS parts")
            }
        }
        val validName=Guard.name(ai.name,"").isNotEmpty()
        val validTemplates=ai.templates.values.all{AiText.valid(it)}
        if(!validName)Hint("Enter a first name using letters only.")
        if(!validTemplates)Hint("Fix or reset invalid templates before saving.")
        Primary("Save AI settings",true,!ai.enabled || (validName && validTemplates)){
            if(ai.enabled)confirm=true else save()
        }
        if(ai==cfg.ai)Hint("All changes saved")
        if(!cfg.enabled)Hint("Master automation is off. Save first, then open Access & automation.")
        Link("Wake-up digest"){go("Digest")}
    }
}
