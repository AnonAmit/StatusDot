package com.anonamit.statusdot

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anonamit.statusdot.engine.LocalEngine
import java.io.File
import java.io.BufferedInputStream
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow

private const val MODEL_SIZE=304005120L
private const val DOWNLOAD="https://huggingface.co/litert-community/gemma-3-270m-it/blob/9d2093270fb5aa49a986b49b5779d763dde7b630/gemma3-270m-it-q8.litertlm"

class LocalModel(private val context:Context) {
    private val file=File(context.noBackupFilesDir,"gemma3-270m-it-q8.litertlm")
    private val cache=File(context.cacheDir,"ai-cache")
    private val serial=Executors.newSingleThreadExecutor()
    private val busy=AtomicBoolean()
    private var engine:LocalEngine?=null
    val supported=Build.SUPPORTED_ABIS.any{it=="arm64-v8a" || it=="x86_64"}
    val status=MutableStateFlow(if(file.isFile)"Model installed" else "No model installed")
    fun install(uri:Uri) {
        if(!supported || !busy.compareAndSet(false,true))return
        status.value="Checking model…"
        serial.execute {
            val temp=File(file.parentFile,"model.partial")
            try {
                require(temp.parentFile!!.usableSpace>MODEL_SIZE+64_000_000)
                BufferedInputStream(requireNotNull(context.contentResolver.openInputStream(uri))).use { input->
                    val header=ByteArray(8)
                    java.io.DataInputStream(input).readFully(header)
                    require(String(header,Charsets.US_ASCII)=="LITERTLM")
                    temp.outputStream().buffered().use {out->
                        out.write(header)
                        var size=8L
                        val buffer=ByteArray(128*1024)
                        while(true) {
                            val n=input.read(buffer)
                            if(n<0) break
                            size+=n
                            require(size<=MODEL_SIZE)
                            out.write(buffer,0,n)
                        }
                        require(size==MODEL_SIZE)
                    }
                }
                engine?.close()
                engine=null
                cache.deleteRecursively()
                check(temp.renameTo(file))
                status.value="Model installed · offline"
            } catch(_:Exception) {
                status.value="Import failed. Check free space and choose the official 304 MB Q8 file."
            } finally { temp.delete(); busy.set(false) }
        }
    }
    fun delete(){
        status.value="Removing model…"
        serial.execute {
            runCatching{engine?.close()}
            engine=null
            file.delete()
            cache.deleteRecursively()
            status.value=if(file.exists() || cache.exists())"Removal failed. Try again." else "Model removed"
        }
    }
    fun generate(system:String,task:String):String? {
        if(!supported || file.length()!=MODEL_SIZE || !busy.compareAndSet(false,true))return null
        val job=serial.submit<String?> {
            try {
                cache.mkdirs()
                val model=engine ?: LocalEngine(file.path,cache.path).also{engine=it}
                model.generate(system,task).also{status.value="Model ready · offline"}
            } catch(_:Throwable) {
                status.value="Model unavailable · using templates"
                null
            } finally {busy.set(false)}
        }
        // Native inference can finish after a cold-start deadline. Only the caller can send.
        return try{job.get(3500,TimeUnit.MILLISECONDS)}catch(_:Exception){null}
    }
}

@Composable fun LocalModelPanel(vm:StatusVM) {
    val model=vm.app.localModel
    val state by model.status.collectAsStateWithLifecycle()
    val picker=rememberLauncherForActivityResult(OpenDocument()){uri->if(uri!=null)model.install(uri)}
    Label("Gemma 3 270M · 304 MB")
    Hint(if(model.supported)state else "The on-device model needs a 64-bit device. Templates are available.")
    Hint("Download the Q8 .litertlm file in your browser, then import it here. Hugging Face may require sign-in and Gemma licence acceptance. Only use the official file. No model data is uploaded.")
    Link("Open model download",model.supported) {
        vm.app.launchVisible(Intent(Intent.ACTION_VIEW,Uri.parse(DOWNLOAD)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Link("Import downloaded model",model.supported){runCatching{picker.launch(arrayOf("*/*"))}.onFailure{
        vm.alert.value="No Android file picker available."
    }}
    Link("Delete model and cache"){model.delete()}
}
