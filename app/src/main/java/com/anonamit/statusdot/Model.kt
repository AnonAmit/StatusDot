package com.anonamit.statusdot

import kotlinx.serialization.Serializable
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

enum class Action(val label: String) { RING("Let ring"), SILENCE("Silence"), DECLINE("Decline") }
enum class Timing(val label: String) { OFF("No SMS"), FIRST("On incoming call"), MISSED("Verified missed call"), REJECTED("Verified manual decline") }
enum class Audience(val label: String) { SELECTED("Selected people"), SAVED("Saved contacts"), ALL("All eligible numbers") }
enum class Language(val label: String) { BOTH("English + Hinglish"), EN("English"), HI("हिन्दी"), ROM("Hinglish") }
enum class Origin { MANUAL, SCHEDULE, GAME, IDLE }
enum class Kind { SAVED, TRUSTED, SELECTED, VIP, UNKNOWN }
enum class Result { WAITING, QUEUED, SENT, DELIVERED, PARTIAL, FAILED, SKIPPED, UNKNOWN, REQUESTED }
enum class Outcome { NEW, ANSWERED, MISSED, REJECTED, BLOCKED, AMBIGUOUS, UNMATCHED }

const val FREE = "Available"
const val SLEEP = "Sleeping"
const val GAME = "Gaming"
const val SYSTEM_SIM = -1
const val HOUR = 3600000L
fun uuid() = UUID.randomUUID().toString()
fun Long.local(z: ZoneId): ZonedDateTime = Instant.ofEpochMilli(this).atZone(z)
fun ZonedDateTime.clock(use24: Boolean) = format(DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm a", Locale.ENGLISH))
fun ZonedDateTime.dateLabel() = format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH))
fun relative(end: Long, now: Long, z: ZoneId): String {
    val t = end.local(z)
    return when (t.toLocalDate()) {
        now.local(z).toLocalDate() -> "Today"
        now.local(z).toLocalDate().plusDays(1) -> "Tomorrow"
        else -> t.dateLabel()
    }
}
fun remaining(ms: Long): String {
    val minutes = (ms.coerceAtLeast(0) + 59999) / 60000
    return listOfNotNull((minutes/60).takeIf { it>0 }?.let { "$it h" },
        (minutes%60).takeIf { it>0 || minutes==0L }?.let { "$it min" }).joinToString(" ")
}

@Serializable data class Person(val key:String, val mask:String, val label:String = "",
    val trusted:Boolean=false, val selected:Boolean=false, val vip:Boolean=false,
    val never:Boolean=false, val language:Language?=null)

@Serializable data class Profile(
    val id:String, val name:String=id, val glyph:String=id, val custom:Boolean=false, val enabled:Boolean=true,
    val action:Action=Action.RING, val timing:Timing=Timing.FIRST, val minutes:Int=60,
    val audience:Audience=Audience.SAVED, val affect:Audience=Audience.ALL, val generic:Boolean=false,
    val language:Language=Language.BOTH, val share:Boolean=false, val trustedOnly:Boolean=true,
    val cooldown:Int?=null, val sim:Int?=null, val once:Boolean=false, val formal:Boolean=true,
    val compact:Boolean=false, val messages:Map<String,String> = emptyMap()
)
fun defaults() = listOf(
    Profile(FREE, timing=Timing.OFF, minutes=0), Profile(SLEEP,action=Action.SILENCE,minutes=480),
    Profile("Working"), Profile("Busy",action=Action.SILENCE), Profile(GAME,action=Action.SILENCE),
    Profile("Studying",action=Action.SILENCE), Profile("Gym")
)
@Serializable data class Rule(
    val id:String=uuid(), val profile:String=SLEEP, val days:Set<Int> = emptySet(),
    val date:String="", val from:Int=1380, val to:Int=450, val enabled:Boolean=true,
    val skipped:Set<String> = emptySet(), val revision:Int=1
)
@Serializable data class Session(
    val profile:String, val start:Long, val end:Long?, val zone:String,
    val id:String=uuid(), val revision:Int=1, val origin:Origin=Origin.MANUAL
) {
    fun active(now:Long) = start<=now && (end==null || now<end)
    fun extend(minutes:Int) = copy(end=end?.plus(minutes*60000L),revision=revision+1)
}
@Serializable data class Config(
    val enabled:Boolean=false, val paused:Boolean=false, val onboarded:Boolean=false,
    val revision:Long=0, val profiles:List<Profile> = defaults(), val manual:Session?=null,
    val rules:List<Rule> = emptyList(), val people:List<Person> = emptyList(),
    val cooldown:Int=60, val threshold:Int=3, val window:Int=5, val bypass:Audience=Audience.SAVED,
    val hourly:Int=5, val daily:Int=20, val perCaller:Int=3, val retention:Int=7,
    val privateMode:Boolean=true, val sim:Int=SYSTEM_SIM, val preferred:Int=450,
    val gameEnabled:Boolean=false, val games:Set<String> = emptySet(), val notify:Boolean=false,
    val suppressGame:Long?=null, val verified:Boolean=false,
    val ai:AiSettings=AiSettings(), val chat:ChatSettings=ChatSettings(), val simRules:Boolean=true, val noticeReviewed:Boolean=false
) {
    fun profile(id:String) = profiles.firstOrNull { it.id==id && it.enabled } ?: Profile(FREE,timing=Timing.OFF)
    fun replace(p:Profile) = copy(profiles=if (profiles.none{it.id==p.id}) profiles+p else profiles.map{if(it.id==p.id) p else it})
    fun resolve(now:Long,z:ZoneId,game:Long?=null):Session {
        val idle = Session(FREE,0,null,z.id,"idle",origin=Origin.IDLE)
        if (paused) return idle
        manual?.takeIf { it.active(now) && profile(it.profile).id==it.profile }?.let { return it }
        rules.firstNotNullOfOrNull { rule ->
            if (profile(rule.profile).id==FREE) null else rule.next(now,z)?.takeIf{it.active(now)}
        }?.let { return it }
        if(gameEnabled && game!=null && game!=suppressGame && game<=now && profile(GAME).id==GAME)
            return Session(GAME,game,null,z.id,"game-$game",origin=Origin.GAME)
        return idle
    }
    fun finish(s:Session) = when(s.origin) {
        Origin.SCHEDULE -> copy(rules=rules.map { if(s.id.startsWith(it.id+"@")) it.copy(skipped=it.skipped+s.id) else it })
        Origin.GAME -> copy(suppressGame=s.start)
        Origin.MANUAL -> if (manual?.id==s.id && manual.revision==s.revision) copy(manual=null) else this
        Origin.IDLE -> this
    }
}

data class Choice(val instant:Long?=null,val error:String?=null,val note:String?=null)
class TimeSource(val clock:Clock=Clock.systemUTC(),val zone:()->ZoneId={ZoneId.systemDefault()}) {
    val now get()=clock.millis()
    fun choose(minute:Int, date:LocalDate?=null) = chooseTime(now,zone(),minute,date)
}
// Gaps have no instant. During a fold choose the first occurrence still in the future.
fun chooseTime(now:Long,z:ZoneId,minute:Int,date:LocalDate?=null):Choice {
    if(minute !in 0..1439) return Choice(error="Enter a valid hour and minute")
    val today=now.local(z).toLocalDate()
    val local=(date?:today).atTime(minute/60,minute%60)
    val offsets=z.rules.getValidOffsets(local)
    if(offsets.isEmpty()) return Choice(error="This time does not exist after the clock change. Pick another time.")
    val future=offsets.map { local.toInstant(it).toEpochMilli() }.firstOrNull { it>now }
    if(future!=null) return Choice(future,note=if(offsets.size==2) "Repeated hour · using ${future.local(z).offset}" else null)
    if(date!=null) return Choice(error="That date and time have passed. Choose a future time.")
    val tomorrow=chooseTime(now,z,minute,today.plusDays(1))
    return tomorrow.copy(note=listOfNotNull("This minute has started or passed today. Using tomorrow.",tomorrow.note).joinToString(" "))
}

// Wall-clock recurrence. Skip nonexistent endpoints, prefer the first offset in a fold.
fun Rule.next(now:Long,z:ZoneId):Session? {
    if(!enabled || from==to) return null
    val today=now.local(z).toLocalDate()
    val dates=if(days.isEmpty()) listOfNotNull(runCatching { LocalDate.parse(date) }.getOrNull())
        else (-1L..(21L+7*skipped.size)).map{today.plusDays(it)}.filter{it.dayOfWeek.value in days}
    for (d in dates) {
        val a=d.atTime(from/60,from%60)
        val b=d.plusDays(if(to<from) 1 else 0).atTime(to/60,to%60)
        if(z.rules.getValidOffsets(a).isEmpty() || z.rules.getValidOffsets(b).isEmpty()) continue
        val id="$id@$d"
        val end=b.atZone(z).toInstant().toEpochMilli()
        if(end>now && id !in skipped) return Session(profile,a.atZone(z).toInstant().toEpochMilli(),end,z.id,id,revision,Origin.SCHEDULE)
    }
    return null
}

data class Foreground(val pkg:String,val at:Long,val resumed:Boolean)
fun gameEvidence(events:List<Foreground>, games:Set<String>, now:Long, unlocked:Boolean, access:Boolean):Long? {
    if(!unlocked || !access) return null
    var game:String?=null
    var since:Long?=null
    var exit:Long?=null
    for(e in events) {
        if(e.at !in (now-6*HOUR)..now) continue
        if(e.resumed && e.pkg in games) {
            if(game!=e.pkg || exit?.let{e.at-it>8000}==true) since=e.at
            game=e.pkg
            exit=null
        } else if(e.resumed || e.pkg==game) exit=exit?:e.at
    }
    return since?.takeIf { exit==null || now-exit<=8000 }
}
