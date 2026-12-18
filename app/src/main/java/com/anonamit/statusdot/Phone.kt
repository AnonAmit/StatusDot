package com.anonamit.statusdot

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.app.*
import android.app.role.RoleManager
import android.app.usage.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.CallLog.Calls
import android.provider.ContactsContract.PhoneLookup
import android.telephony.*
import android.text.format.DateFormat

fun Context.granted(p:String)=checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED
inline fun <reified T> Context.service():T=requireNotNull(getSystemService(T::class.java))
data class Sim(val id:Int,val label:String,val problem:String?=null)
data class Capabilities(val roleSupported:Boolean=false,val access:Access=Access(false,false,false,false),
    val sims:List<Sim> = emptyList(),val system:Sim=Sim(-1,"Checking"),val usage:Boolean=false,
    val notifications:Boolean=false,val hardware:Boolean=true)

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class Phone(private val app:StatusApp) {
    val roleAvailable get()=runCatching{ app.service<RoleManager>().isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) }.getOrDefault(false)
    val role get()=roleAvailable && app.service<RoleManager>().isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    val contacts get()=app.granted(READ_CONTACTS)
    val unlocked get()=app.service<UserManager>().isUserUnlocked
    val use24 get()=DateFormat.is24HourFormat(app)
    val log get()=app.granted(READ_CALL_LOG) && app.granted(READ_PHONE_STATE)
    val smsHardware get()=app.packageManager.hasSystemFeature(if(Build.VERSION.SDK_INT>=33) PackageManager.FEATURE_TELEPHONY_MESSAGING else PackageManager.FEATURE_TELEPHONY)
    val sms get()=smsHardware && app.granted(SEND_SMS) && runCatching {
        val op=app.service<AppOpsManager>().unsafeCheckOpNoThrow(AppOpsManager.OPSTR_SEND_SMS,Process.myUid(),app.packageName)
        op==AppOpsManager.MODE_ALLOWED || op==AppOpsManager.MODE_DEFAULT
    }.getOrDefault(false)
    val usage get()=runCatching {
        app.service<AppOpsManager>().unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),app.packageName)==AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
    fun saved(number:String,cancel:CancellationSignal?=null):Boolean {
        check(contacts)
        val uri=Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI,Uri.encode(number))
        return checkNotNull(app.contentResolver.query(uri,arrayOf(PhoneLookup._ID),null,null,null,cancel)).use{it.moveToFirst()}
    }
    fun safe(raw:String?):String? {
        val n=Mobile.normalize(raw) ?: return null
        val emergency=runCatching { app.service<TelephonyManager>().isEmergencyNumber(n) }
            .getOrElse { PhoneNumberUtils.isEmergencyNumber(n) }
        return n.takeUnless{emergency}
    }
    fun sims():List<Sim> {
        if(!app.granted(READ_PHONE_STATE)) return emptyList()
        return runCatching {
            app.service<SubscriptionManager>().activeSubscriptionInfoList.orEmpty().map {
                Sim(it.subscriptionId,"Slot ${it.simSlotIndex+1} · ${it.carrierName} (#${it.subscriptionId})")
            }
        }.getOrDefault(emptyList())
    }
    fun sim(choice:Int):Sim {
        val system=choice==SYSTEM_SIM
        val id=if(system) SubscriptionManager.getDefaultSmsSubscriptionId() else choice
        if(!SubscriptionManager.isValidSubscriptionId(id) || id==SubscriptionManager.DEFAULT_SUBSCRIPTION_ID)
            return Sim(id,"No default","Choose an unambiguous SMS default in Android")
        if(!app.granted(READ_PHONE_STATE))
            return if(system) Sim(id,"System SMS · #$id") else Sim(id,"SIM #$id","Phone access missing for explicit SIM")
        val active=sims().find{it.id==id} ?: return Sim(id,"SIM #$id","Selected SIM is no longer active")
        val state=runCatching {app.service<TelephonyManager>().createForSubscriptionId(id).serviceState?.state}.getOrNull()
        return if(state!=null && state!=ServiceState.STATE_IN_SERVICE) active.copy(problem="No mobile service") else active
    }
    fun manager(id:Int):SmsManager {
        require(SubscriptionManager.isValidSubscriptionId(id))
        return if(Build.VERSION.SDK_INT>=31) app.service<SmsManager>().createForSubscriptionId(id)
            else SmsManager.getSmsManagerForSubscriptionId(id)
    }
    fun capabilities():Capabilities {
        val system=sim(SYSTEM_SIM)
        return Capabilities(roleAvailable,Access(role,contacts,sms,log,system.problem),sims(),system,usage,
            app.service<NotificationManager>().areNotificationsEnabled(),smsHardware)
    }
    fun launchable():List<Pair<String,String>> = app.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
        .filter{it.activityInfo.packageName!=app.packageName}
        .map{it.activityInfo.packageName to it.loadLabel(app.packageManager).toString()}
        .distinctBy{it.first}.sortedBy{it.second.lowercase()}
    fun game(c:Config,now:Long):Long? {
        if(!c.gameEnabled || c.games.isEmpty() || !usage || !unlocked ||
            app.service<KeyguardManager>().isDeviceLocked || !app.service<PowerManager>().isInteractive) return null
        return runCatching {
            val log=app.service<UsageStatsManager>().queryEvents(now-6*HOUR,now) ?: return null
            val item=UsageEvents.Event()
            val events=mutableListOf<Foreground>()
            while(log.hasNextEvent()) {
                log.getNextEvent(item)
                when(item.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED ->
                        events.add(Foreground(item.packageName,item.timeStamp,item.eventType==UsageEvents.Event.ACTIVITY_RESUMED))
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,UsageEvents.Event.KEYGUARD_SHOWN -> events.clear()
                }
            }
            gameEvidence(events,c.games,now,true,true)
        }.getOrNull()
    }
    fun outcome(event:Envelope):Outcome {
        if(!log) return Outcome.UNMATCHED
        val projection=arrayOf(Calls.NUMBER,Calls.DATE,Calls.PHONE_ACCOUNT_ID,Calls.TYPE,Calls.NUMBER_PRESENTATION)
        val args=arrayOf((event.arrival-4000).toString(),(event.arrival+4000).toString())
        val rows=mutableListOf<Evidence>()
        app.contentResolver.query(Calls.CONTENT_URI,projection,"${Calls.DATE} BETWEEN ? AND ?",args,null)?.use { cursor ->
            while(cursor.moveToNext()) {
                val type=when(cursor.getInt(3)) {
                    Calls.MISSED_TYPE -> Outcome.MISSED
                    Calls.REJECTED_TYPE -> Outcome.REJECTED
                    Calls.INCOMING_TYPE -> Outcome.ANSWERED
                    Calls.BLOCKED_TYPE -> Outcome.BLOCKED
                    else -> Outcome.AMBIGUOUS
                }
                val number=if(cursor.getInt(4)==Calls.PRESENTATION_ALLOWED) Mobile.normalize(cursor.getString(0)) else null
                rows+=Evidence(number,cursor.getLong(1),cursor.getString(2),type)
            }
        }
        return match(rows,event.number,event.arrival,event.account)
    }
}
