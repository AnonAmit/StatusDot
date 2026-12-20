package com.anonamit.statusdot

import android.content.*
import android.content.pm.PackageManager
import android.os.*
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** The host has no INTERNET permission. Each request is bound to one same-signer companion. */
class CloudModels(private val app:StatusApp) {
    private val target="com.anonamit.statusdot.aibeta.bridge"+if(app.packageName.endsWith(".debug"))".debug" else ""
    private val prefs=app.getSharedPreferences("provider-keys",Context.MODE_PRIVATE)
    private val keysVersion=java.util.concurrent.atomic.AtomicLong()
    fun installed()=runCatching{
        app.packageManager.checkSignatures(app.packageName,target)==PackageManager.SIGNATURE_MATCH &&
            app.granted("$target.GENERATE")
    }.getOrDefault(false)
    fun hasKey(provider:Provider)=prefs.contains(provider.name)
    fun save(provider:Provider,value:String) {
        require(value.matches(Regex("[A-Za-z0-9._-]{15,400}")))
        val sealed=app.vault.seal(value)
        check(prefs.edit().putString(provider.name,sealed).commit())
        keysVersion.incrementAndGet()
    }
    fun remove(provider:Provider){
        check(prefs.edit().remove(provider.name).commit())
        keysVersion.incrementAndGet()
    }
    fun generate(c:Config,system:String,task:String):String? {
        if(c.ai.tier!=Tier.CLOUD || !installed() || !c.enabled || c.paused || !c.ai.enabled)return null
        val provider=c.ai.provider
        val version=keysVersion.get()
        val key=app.vault.open(prefs.getString(provider.name,null)?:return null)
        val deadline=SystemClock.elapsedRealtime()+3900
        val answer=AtomicReference<String?>()
        val latch=CountDownLatch(1)
        val open=AtomicBoolean(true)
        val callback=Messenger(Handler(Looper.getMainLooper()){msg->
            if(open.get() && msg.sendingUid>=0 &&
                app.packageManager.getPackagesForUid(msg.sendingUid)?.contains(target)==true) {
                answer.set(msg.data.getString("answer"))
                latch.countDown()
            }
            true
        })
        val connection=object:ServiceConnection {
            override fun onServiceConnected(name:ComponentName,binder:IBinder){
                try {
                    if(!open.get() || name.packageName!=target || !installed() ||
                        SystemClock.elapsedRealtime()>=deadline || version!=keysVersion.get() ||
                        app.state.value?.revision!=c.revision) {latch.countDown();return}
                    Messenger(binder).send(Message.obtain().apply{
                        replyTo=callback
                        data=Bundle().apply{
                            putString("provider",provider.name)
                            putString("key",key)
                            putString("system",system)
                            putString("task",task)
                            putLong("until",deadline)
                        }
                    })
                }catch(_:Exception){latch.countDown()}
            }
            override fun onServiceDisconnected(name:ComponentName){latch.countDown()}
            override fun onBindingDied(name:ComponentName){latch.countDown()}
            override fun onNullBinding(name:ComponentName){latch.countDown()}
        }
        val targetIntent=Intent().setClassName(target,"com.anonamit.statusdot.bridge.ProviderService")
        if(!app.bindService(targetIntent,connection,Context.BIND_AUTO_CREATE))return null
        return try {
            if(!latch.await(3900,TimeUnit.MILLISECONDS) || version!=keysVersion.get())null else answer.get()
        } finally {open.set(false);app.unbindService(connection)}
    }
}

@Composable fun CloudPanel(vm:StatusVM,d:Display,ai:AiSettings,change:(AiSettings)->Unit) {
    val client=vm.app.cloud
    val provider=ai.provider
    var key by remember(provider){mutableStateOf("")}
    var revision by remember{mutableIntStateOf(0)}
    val has=remember(provider,revision){client.hasKey(provider)}
    val installed=remember(d.now){client.installed()}
    Options(Provider.entries,provider,{it.name}){change(ai.copy(provider=it))}
    Hint("Optional cloud mode shares the current message, your public name, status, permitted end time and reply choices with $provider. Digest summaries use eligible notes from this mode only. Provider billing and retention may apply.")
    Hint(if(installed)"Matching cloud companion installed" else "Install the matching Cloud companion APK only if you choose this mode. Android grants it Internet access at install time. Without it, replies use templates.")
    Label(if(has)"Encrypted key saved" else "Key required")
    OutlinedTextField(key,{key=it.trim().take(400)},label={Text("$provider API key")},singleLine=true,
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),
        visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
    Link(if(has)"Replace encrypted key" else "Save encrypted key",key.matches(Regex("[A-Za-z0-9._-]{15,400}"))){
        val value=key
        key=""
        vm.task{client.save(provider,value);revision++}
    }
    if(has) Link("Forget $provider key"){key="";vm.task{client.remove(provider);revision++}}
    Hint("Keys stay in encrypted local storage. Saving a key does not enable cloud replies. Save AI settings separately.")
}
