package com.anonamit.statusdot

import android.annotation.SuppressLint
import android.app.*
import android.appwidget.*
import android.content.*
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import android.text.format.DateFormat
import java.time.ZoneId
import kotlinx.coroutines.launch

private const val CHANNEL="status"
private const val FLAGS=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
fun Context.home():PendingIntent = PendingIntent.getActivity(this,0,
    Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),FLAGS)

fun Session.label(c:Config,now:Long,z:ZoneId,use24:Boolean):String {
    if(c.paused) return "Paused"
    val title=c.profile(profile).name
    return if(end==null) title else "$title · ${relative(end,now,z)} ${end.local(z).clock(use24)}"
}
fun Config.perform(s:Session,minutes:Int,now:Long,z:ZoneId):Config {
    if(!s.active(now) || paused) return this
    if(minutes==0) return finish(s)
    if(s.end==null) return this
    return if(s.origin==Origin.MANUAL) copy(manual=s.extend(minutes))
        else finish(s).copy(manual=s.extend(minutes).copy(origin=Origin.MANUAL,zone=z.id))
}
class Surfaces(private val app:StatusApp) {
    private val alarms get()=app.service<AlarmManager>()
    private fun refreshIntent(code:Int)=PendingIntent.getBroadcast(app,code,Intent(app,RefreshReceiver::class.java),FLAGS)
    fun planCleanup() {
        alarms.set(AlarmManager.RTC,app.time.now+181000,refreshIntent(2))
    }
    @Synchronized @SuppressLint("MissingPermission")
    fun update(c:Config,s:Session,now:Long) {
        if(app.state.value?.revision!=c.revision) return
        val z=app.time.zone()
        val use24=DateFormat.is24HourFormat(app)
        val candidates=c.rules.mapNotNull { it.next(now,z) }.mapNotNull { if(it.start>now) it.start else it.end }
        val at=(candidates+listOfNotNull(c.manual?.end?.takeIf{it>now},now+24*HOUR)).min()
        if(at==now+24*HOUR) alarms.set(AlarmManager.RTC,at,refreshIntent(1))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,refreshIntent(1))
        val title=s.label(c,now,z,use24)
        val wm=AppWidgetManager.getInstance(app)
        for(type in listOf(SmallWidget::class.java,LargeWidget::class.java)) {
            val ids=wm.getAppWidgetIds(ComponentName(app,type))
            if(ids.isEmpty()) continue
            val large=type==LargeWidget::class.java
            val views=RemoteViews(app.packageName,R.layout.widget)
            views.setTextViewText(R.id.title,title)
            views.setViewVisibility(R.id.timer,android.view.View.GONE)
            if(large && s.end!=null && s.end>now) {
                views.setViewVisibility(R.id.timer,android.view.View.VISIBLE)
                views.setChronometerCountDown(R.id.timer,true)
                views.setChronometer(R.id.timer,android.os.SystemClock.elapsedRealtime()+s.end-now,"%s left",true)
            }
            views.setOnClickPendingIntent(R.id.widget,app.home())
            wm.updateAppWidget(ids,views)
        }
        TileService.requestListeningState(app,ComponentName(app,StatusTile::class.java))
        val manager=app.service<NotificationManager>()
        if(c.notify && s.profile!=FREE && !c.paused && manager.areNotificationsEnabled()) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL,"Active status",NotificationManager.IMPORTANCE_LOW).apply{
                lockscreenVisibility=Notification.VISIBILITY_SECRET
            })
            val n=Notification.Builder(app,CHANNEL).setSmallIcon(R.drawable.ic_status)
                .setContentTitle(title).setContentText(if(c.enabled) "Automation enabled" else "Automation off")
                .setVisibility(Notification.VISIBILITY_SECRET).setContentIntent(app.home()).setOnlyAlertOnce(true)
            if(s.end!=null) n.setTimeoutAfter((s.end-now).coerceAtLeast(1))
            fun action(name:String,minutes:Int) {
                val intent=Intent(app,QuickReceiver::class.java)
                    .setData(Uri.parse("statusdot://quick/${c.revision}/${s.id}/${s.revision}/$minutes"))
                val b=Notification.Action.Builder(null as android.graphics.drawable.Icon?,name,PendingIntent.getBroadcast(app,minutes,intent,FLAGS))
                if(Build.VERSION.SDK_INT>=31) b.setAuthenticationRequired(true)
                n.addAction(b.build())
            }
            if(s.end!=null) action("+15 min",15)
            action("End",0)
            manager.notify(7,n.build())
        } else manager.cancel(7)
    }
}

class QuickReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent) {
        val path=intent.data?.pathSegments ?: return
        if(path.size!=4 || context.service<KeyguardManager>().isDeviceLocked) return
        background(context){
            val c=read()
            val s=resolve(c)
            if(path[0]==c.revision.toString() && path[1]==s.id && path[2]==s.revision.toString())
                edit{if(it.revision==c.revision) it.perform(s,path[3].toInt(),time.now,time.zone()) else it}
        }
    }
}
class RefreshReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action !in listOf(null, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_USER_UNLOCKED)) return
        background(context){refresh()}
    }
}
open class SmallWidget:AppWidgetProvider(){
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray) = background(context){refresh()}
}
class LargeWidget:SmallWidget()
class StatusTile:TileService(){
    override fun onStartListening() {
        super.onStartListening()
        graph.io.launchTile(this)
    }
    // The PendingIntent overload only exists on Android 14+. Keep the old call isolated to API 29–33.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick(){
        super.onClick()
        unlockAndRun {
            if(Build.VERSION.SDK_INT>=34) startActivityAndCollapse(home())
            else startActivityAndCollapse(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
private fun kotlinx.coroutines.CoroutineScope.launchTile(tile:StatusTile) {
    launch {
        runCatching {
            val app=tile.graph
            val c=app.read()
            val s=app.resolve(c)
            val active=s.profile!=FREE && !c.paused
            tile.qsTile?.apply {
                label="StatusDot"
                subtitle=if(tile.isLocked) "Unlock to view" else s.label(c,app.time.now,app.time.zone(),app.phone.use24)
                state=if(active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                updateTile()
            }
        }
    }
}
