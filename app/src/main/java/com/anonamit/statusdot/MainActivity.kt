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

import android.app.Application
import android.os.Bundle
import android.os.Build
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.automirrored.filled.List
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.*
import kotlinx.coroutines.flow.*

class StatusVM(application:Application):AndroidViewModel(application) {
    val app=application as StatusApp
    val time=app.time
    val state=app.state
    val theme=app.themeStore.data.map{it[themeKey]?:"Dark"}.catch{emit("Dark")}
    val records=app.dao.history()
    val usage=app.dao.usage()
    val caps=MutableStateFlow(Capabilities())
    val tick=MutableStateFlow(time.now)
    val game=MutableStateFlow<Long?>(null)
    val alert=app.fault
    fun task(block:suspend ()->Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {block()} catch(_:Exception){alert.value="Couldn’t complete this action. Check access and try again."}
        }
    }
    fun save(change:(Config)->Config)=task{app.edit(change)}
    fun appearance(mode:String)=task{app.themeStore.edit{it[themeKey]=mode}}
    fun refresh()=task{caps.value=app.phone.capabilities();app.refresh()}
    fun update(s:Session,minutes:Int) = save {
        if(app.resolve(it)==s) it.perform(s,minutes,time.now,time.zone()) else it
    }
    suspend fun watch() {
        refresh()
        var previous:String?=null
        while(currentCoroutineContext().isActive) {
            val now=time.now
            val c=state.value
            if(c!=null) game.value=withContext(Dispatchers.IO){app.phone.game(c,now)}
            tick.value=now
            val active=c?.resolve(now,time.zone(),game.value)
            if(previous!=null && active?.id!=previous) refresh()
            previous=active?.id
            val msLeft=active?.end?.minus(now)
            delay(msLeft?.coerceIn(50L,5000L)?:5000L)
        }
    }
}
class MainActivity:ComponentActivity(){
    private val vm by viewModels<StatusVM>()
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        if(intent.action==DIGEST)vm.app.digestReady.value="open"
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null && intent.action==DIGEST)vm.app.digestReady.value="open"
        if(Build.VERSION.SDK_INT>=33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        setContent {
            val mode by vm.theme.collectAsStateWithLifecycle("Dark")
            DotTheme(mode) {
                val dark=base==Color.Black
                LaunchedEffect(dark) {
                    val style=if(dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0,0)
                    enableEdgeToEdge(style,style)
                }
                Surface(Modifier.fillMaxSize(),color=base,contentColor=ink){Root(vm,mode)}
            }
        }
    }
}
data class Display(val c:Config,val s:Session,val now:Long,val z:ZoneId,val use24:Boolean,val caps:Capabilities) {
    val p get()=c.profile(s.profile)
    fun whenLabel(ms:Long)="${relative(ms,now,z)} · ${ms.local(z).clock(use24)}"
}
data class Draft(val profile:Profile,val edit:Boolean=false,val manage:Boolean=false)
private val routes=listOf("Home","Schedule","History","Settings")
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Root(vm:StatusVM,mode:String) {
    val config by vm.state.collectAsStateWithLifecycle()
    val now by vm.tick.collectAsStateWithLifecycle()
    val game by vm.game.collectAsStateWithLifecycle()
    val caps by vm.caps.collectAsStateWithLifecycle()
    val alert by vm.alert.collectAsStateWithLifecycle()
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {vm.watch()} }
    if(alert!=null) AlertDialog(onDismissRequest={vm.alert.value=null},text={Text(alert.orEmpty())},
        confirmButton={Link("Close"){vm.alert.value=null}})
    val c=config ?: return Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("StatusDot")}
    val z=vm.time.zone()
    val d=Display(c,c.resolve(now,z,game),now,z,vm.app.phone.use24,caps)
    if(!c.onboarded) {
        Box(Modifier.safeDrawingPadding()){Welcome(vm,d)}
        return
    }
    val nav=rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route=entry?.destination?.route?:"Home"
    val activity=androidx.activity.compose.LocalActivity.current
    LaunchedEffect(route,c.privateMode) {
        val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
        if(route in listOf("People","Digest","AI","AiTest") || (route=="History" && !c.privateMode)) activity?.window?.addFlags(flag)
        else activity?.window?.clearFlags(flag)
    }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var rule by remember { mutableStateOf<Rule?>(null) }
    val open:(Draft)->Unit={draft=it}
    val go:(String)->Unit={target->nav.navigate(target){launchSingleTop=true; if(target in routes) popUpTo("Home")}}
    val wake by vm.app.digestReady.collectAsStateWithLifecycle()
    LaunchedEffect(wake) {
        if(wake!=null) {
            draft=null
            rule=null
            go("Digest")
            vm.app.digestReady.value=null
        }
    }
    Scaffold(containerColor=base,contentColor=ink,
        topBar={
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=20.dp,vertical=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                if(route !in routes) Link("‹  Back"){nav.popBackStack()}
                else Text("StatusDot AI Beta",fontSize=19.sp,letterSpacing=(-.6).sp,fontWeight=FontWeight.Medium)
                Link(if(c.paused)"Resume all" else "Pause all") {vm.save{it.copy(paused=!it.paused)}}
            }
        },
        bottomBar={
            if(route in routes) NavigationBar(containerColor=paper,tonalElevation=0.dp) {
                val icons=listOf(Icons.Default.Home,Icons.Default.DateRange,Icons.AutoMirrored.Filled.List,Icons.Default.Settings)
                routes.forEachIndexed{i,r->
                    NavigationBarItem(route==r,{go(r)},icon={Icon(icons[i],null)},label={Text(r)})
                }
            }
        }
    ){padding->
        NavHost(nav,"Home",Modifier.padding(padding),enterTransition={fadeIn(tween(140))},exitTransition={fadeOut(tween(90))}){
            composable("Home"){Home(vm,d,open,go)}
            composable("Schedule"){Schedules(vm,d,go){rule=it}}
            composable("Settings"){SettingsPage(vm,d,mode,go)}
            composable("AI"){AiPage(vm,d,go)}
            composable("AiTest"){AiSimulator(d)}
            composable("Digest"){DigestPage(vm,d)}
            composable("History"){History(vm,d,go)}
            composable("Profiles"){Profiles(vm,d,open)}
            composable("People"){People(vm,d)}
            composable("Games"){Games(vm,d)}
            composable("Access"){Setup(vm,d){nav.popBackStack()}}
            composable("Simulator"){Simulation(vm,d,go)}
            composable("Chat"){ChatPage(vm,d,go)}
            composable("ChatTest"){ChatTestPage(d)}
        }
    }
    draft?.let { input->
        ModalBottomSheet(onDismissRequest={draft=null},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            containerColor=base,contentColor=ink) {Editor(vm,d,input){draft=null}}
    }
    rule?.let { input->
        ModalBottomSheet(onDismissRequest={rule=null},sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
            containerColor=base,contentColor=ink) {RuleEditor(vm,d,input){rule=null}}
    }
}
@Composable fun Welcome(vm:StatusVM,d:Display) {
    var setup by remember{mutableStateOf(false)}
    if(setup) {
        BackHandler {setup=false}
        Setup(vm,d){setup=false}
        return
    }
    val demo=remember {
        val c=Config(enabled=true)
        val s=Session(SLEEP,d.now,null,d.z.id)
        Simulator{Access()}.call(c,s,Kind.SAVED,d.now,d.z,d.use24)
    }
    Page {
        Spacer(Modifier.height(12.dp))
        Text("StatusDot AI Beta",style=MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        Glyph(SLEEP,80.dp)
        Text("Rest on your\nown time.",fontSize=42.sp,lineHeight=46.sp,letterSpacing=(-1.4).sp)
        Panel {
            Label("Simulated call  /  Saved contact")
            Text("Sleeping  ·  Silent call",style=MaterialTheme.typography.titleMedium)
            HorizontalDivider(color=faint.copy(alpha=.2f))
            Text(demo.body.orEmpty(),lineHeight=23.sp)
            Hint("${demo.parts} SMS part(s) · Nothing sent")
        }
        Hint("SIM screening supports eligible Indian mobile numbers. Automatic texts can cost money, including additional parts for the automated notice. AI and WhatsApp replies start off. Choosing this screening app can replace your caller ID or spam filter.")
        Primary("Review setup",red=true){setup=true}
        Link("Explore with automation off"){vm.save{it.copy(onboarded=true)}}
    }
}
@Composable fun Home(vm:StatusVM,d:Display,open:(Draft)->Unit,go:(String)->Unit) {
    val c=d.c
    val s=d.s
    val p=d.p
    val end=s.end
    val next=c.rules.filter{c.profile(it.profile).id!=FREE}.mapNotNull{it.next(d.now,d.z)}.minByOrNull{it.start}
    val ready=d.caps.access.role && d.caps.access.contacts
    Page {
        Column(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(8.dp)){
            Glyph(p.glyph,if(end==null)100.dp else 144.dp,end?.let{(it-d.now).toFloat()/(it-s.start)})
            Text(if(c.paused)"Paused" else p.name,style=MaterialTheme.typography.displaySmall,textAlign=TextAlign.Center)
            if(end!=null) {
                DotTime(end.local(d.z).clock(d.use24))
                Text("${relative(end,d.now,d.z)} · ${remaining(end-d.now)} left",color=faint)
                Hint(end.local(d.z).dateLabel()+" · "+d.z.id)
            } else if(s.origin!=Origin.IDLE) Hint(if(s.origin==Origin.GAME)"Detected game" else "Until you end it")
            if(c.paused) Hint("All rules and automatic replies are paused.")
            else if(!c.enabled || !c.simRules || !ready) Link(when {
                !c.enabled -> "Automation off · Review setup"
                !c.simRules -> "SIM call rules off · Review setup"
                else -> "Screening needs setup"
            }){go("Access")}
            else if(p.id!=FREE) {
                val sms=when {
                    p.timing==Timing.OFF -> "No SMS"
                    !d.caps.access.sms -> "SMS needs setup"
                    p.audience==Audience.ALL && !p.generic -> "Saved contacts only"
                    else -> p.audience.label
                }
                Text("${p.action.label}  /  $sms",textAlign=TextAlign.Center)
            }
            if(c.chat.enabled && c.enabled && !c.paused) {
                val linked by vm.app.chatConnected.collectAsStateWithLifecycle()
                Link(when {
                    !linked || !d.caps.access.contacts -> "WhatsApp · Check access"
                    p.id !in c.chat.profiles -> "WhatsApp · Inactive for this status"
                    c.chat.fallback && p.timing==Timing.FIRST -> "WhatsApp + SMS fallback · Selected people"
                    else -> "WhatsApp · Selected people"
                }){go("Chat")}
            }
            if(p.id==FREE && !c.paused) {
                Hint(next?.let{
                    val label=if(it.active(d.now)) "Overridden" else "Next"
                    "$label · ${c.profile(it.profile).name} · ${d.whenLabel(it.start)}"
                }?:"No upcoming schedule")
            }
        }
        if(s.origin!=Origin.IDLE && !c.paused) {
            Primary(if(s.profile==SLEEP)"I'm awake" else "End now",true){vm.update(s,0)}
            Wrap {
                Link("Edit time"){open(Draft(p,edit=true))}
                if(end!=null) {
                    for(m in listOf(15,30,60)) {
                        Link(if(m==60)"+1 hour" else "+$m min"){vm.update(s,m)}
                    }
                }
                if(s.profile==SLEEP) Link("End now"){vm.update(s,0)}
            }
            val after=c.finish(s).resolve(end?:d.now,d.z)
            Hint("After this · ${c.profile(after.profile).name}")
        }
        Label("Set status")
        val profiles=c.profiles.filter{it.enabled && it.id!=FREE}
        val items=profiles+listOf(Profile("new","Custom","Custom"),c.profile(FREE))
        items.chunked(2).forEach { pair->
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                for(item in pair) {
                    Surface(onClick={open(Draft(if(item.id=="new") newProfile() else item))},
                        enabled=!c.paused,modifier=Modifier.weight(1f),shape=round,color=paper,contentColor=ink) {
                        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Glyph(item.glyph,36.dp)
                            Text(item.name,style=MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if(pair.size==1) Spacer(Modifier.weight(1f))
            }
        }
        Link("Manage profiles"){go("Profiles")}
    }
}
fun newProfile()=Profile(uuid(),"","Star",custom=true,timing=Timing.OFF)
