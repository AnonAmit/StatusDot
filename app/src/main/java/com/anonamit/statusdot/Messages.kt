package com.anonamit.statusdot

import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val tokens=listOf("status","wake_time","available_time","day","date","remaining")
private val slot=Regex("\\{([a-z_]+)\\}")
fun validTemplate(s:String, timed:Boolean):Boolean {
    val left=slot.replace(s,"")
    return s.isNotBlank() && '{' !in left && '}' !in left &&
        slot.findAll(s).all{it.groupValues[1] in (if(timed) tokens else listOf("status"))}
}

private data class Lines(val en:String,val rom:String,val hi:String) {
    fun forLanguage(l:Language)=when(l){
        Language.EN -> en
        Language.ROM -> rom
        Language.HI -> hi
        Language.BOTH -> "$en\n$rom"
    }
}
private val generic=Lines("I can't take your call right now. Please leave a message.",
    "Abhi call nahi le sakta. Kripya message kar dein.","अभी कॉल नहीं ले सकता। कृपया संदेश छोड़ दें।")

fun Profile.key(l:Language,timed:Boolean) = "${l.name}-$timed-${id==SLEEP && formal}-$compact"
fun Profile.starter(l:Language,timed:Boolean):String {
    val t=if(id==SLEEP) "{wake_time}" else "{available_time}"
    val details=if(timed) Lines(" Please call after $t."," $t ke baad call karein."," $t के बाद कॉल करें।")
        else Lines(" Please text me if it's urgent."," Zaroori ho toh message kar dena."," जरूरी हो तो संदेश भेजें।")
    val base=when(id) {
        SLEEP -> if(formal) Lines("The person you're calling is asleep.","Aap jinhe call kar rahe hain, woh abhi so rahe hain.","जिन्हें आप कॉल कर रहे हैं, वे अभी सो रहे हैं।")
            else Lines("I'm asleep right now.","Main abhi so raha hoon.","मैं अभी सो रहा हूँ।")
        "Working" -> Lines("I'm working right now.","Main abhi kaam kar raha hoon.","मैं अभी काम कर रहा हूँ।")
        "Busy" -> Lines("I'm busy right now.","Main abhi busy hoon.","मैं अभी व्यस्त हूँ।")
        "Studying" -> Lines("I'm studying right now.","Main abhi padh raha hoon.","मैं अभी पढ़ रहा हूँ।")
        GAME -> Lines("I'm in a game right now.","Main abhi game khel raha hoon.","मैं अभी गेम खेल रहा हूँ।")
        "Gym" -> Lines("I'm at the gym.","Main abhi gym mein hoon.","मैं अभी जिम में हूँ।")
        FREE -> Lines("I'm available.","Main abhi free hoon.","मैं अभी उपलब्ध हूँ।")
        else -> Lines("My status is {status}.","Abhi mera status {status} hai.","मेरी स्थिति {status} है।")
    }
    val text=when {
        compact && timed -> Lines("Please call after $t.","$t ke baad call karein.","$t के बाद कॉल करें।")
        compact || id==FREE -> base
        id==SLEEP && !formal && timed -> Lines("I'm asleep. I expect to wake up at $t. Please call after that.",
            "Main abhi so raha hoon. $t ke baad call karna.","मैं अभी सो रहा हूँ। $t के बाद कॉल करें।")
        id=="Working" && timed -> Lines("I'm working until $t. Please text me if it's urgent.",
            "Main $t tak kaam kar raha hoon. Zaroori ho toh message kar dena.","मैं $t तक काम कर रहा हूँ। जरूरी हो तो संदेश भेजें।")
        else -> Lines(base.en+details.en,base.rom+details.rom,base.hi+details.hi)
    }
    return text.forLanguage(l)
}
fun Profile.template(l:Language,timed:Boolean)=messages[key(l,timed)]?:starter(l,timed)

// Unsaved callers never reach a user template. Hidden-time copy has its own editable key.
fun render(p:Profile,l:Language,kind:Kind,end:Long?,now:Long,z:ZoneId,use24:Boolean):String? {
    if(kind==Kind.VIP) return null
    if(kind==Kind.UNKNOWN) return if(p.generic && p.audience==Audience.ALL) generic.forLanguage(l) else null
    val timed=end!=null && p.share && (!p.trustedOnly || kind==Kind.TRUSTED)
    val raw=p.template(l,timed)
    if(!validTemplate(raw,timed)) return null
    val until=end?.local(z)
    val day=end?.let{relative(it,now,z)}
    val time=until?.clock(use24).orEmpty()
    val expanded=slot.replace(raw) { match ->
        val line=if(l==Language.BOTH) {
            if(raw.take(match.range.first).contains('\n')) Language.ROM else Language.EN
        } else l
        val hindi=line==Language.HI
        val date=until?.format(DateTimeFormatter.ofPattern("d MMM yyyy",if(hindi) Locale.forLanguageTag("hi-IN") else Locale.ENGLISH)).orEmpty()
        val localDay=when(day) {
            "Today" -> if(hindi) "आज" else if(line==Language.ROM) "aaj" else "today"
            "Tomorrow" -> if(hindi) "कल" else if(line==Language.ROM) "kal" else "tomorrow"
            else -> date
        }
        when(match.groupValues[1]) {
            "status" -> p.name
            "date" -> date
            "day" -> localDay
            "remaining" -> remaining((end?:now)-now).let {
                if(hindi) it.replace(" h"," घंटे").replace(" min"," मिनट")
                else if(line==Language.ROM) it.replace(" h"," ghante") else it
            }
            else -> if(day=="Today" || "{day}" in raw || "{date}" in raw) time
                else if(line==Language.EN) "$time $localDay" else "$localDay $time"
        }
    }
    return expanded.takeUnless { '{' in it || '}' in it || it.isBlank() }
}

// Offline GSM 03.38 / UCS-2 estimate. Live dispatch divides the exact final body on the selected SIM.
fun estimateParts(text:String):Int {
    val extra="^{}\\[~]|€"
    val gsm="@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./:;<=>?¡ÄÖÑÜ§¿äöñüà"
    val unicode=text.any{it !in gsm && it !in extra && it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9'}
    val size=text.length+if(unicode) 0 else text.count{it in extra}
    if(size<=if(unicode) 70 else 160) return 1
    val limit=if(unicode) 67 else 153
    var used=0
    var count=1
    for(c in text) {
        val width=if(!unicode && c in extra) 2 else 1
        if(used+width>limit || (unicode && c.isHighSurrogate() && used==limit-1)) { count++; used=0 }
        used+=width
    }
    return count
}
