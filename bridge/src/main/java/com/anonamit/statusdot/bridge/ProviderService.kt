package com.anonamit.statusdot.bridge

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** No storage, launcher, logging, sensors, notifications or SMS access. One authenticated request per bind. */
class ProviderService : Service() {
    private val thread=HandlerThread("StatusDot cloud")
    private lateinit var endpoint:Messenger
    override fun onCreate(){
        super.onCreate()
        thread.start()
        endpoint=Messenger(Handler(thread.looper){m->
            val expected="com.anonamit.statusdot.aibeta"+if(packageName.endsWith(".debug"))".debug" else ""
            val caller=m.sendingUid
            if(caller<0 || packageManager.getPackagesForUid(caller)?.contains(expected)!=true ||
                packageManager.checkSignatures(caller,Process.myUid())!=PackageManager.SIGNATURE_MATCH)return@Handler true
            val response=m.replyTo?:return@Handler true
            val data=m.data
            val answer=runCatching{
                val until=data.getLong("until")
                require(until-SystemClock.elapsedRealtime() in 300..5000)
                ProviderRequest(data.getString("provider").orEmpty(),data.getString("system").orEmpty(),
                    data.getString("task").orEmpty()).execute(data.getString("key").orEmpty(),until)
            }.getOrNull()
            data.clear()
            runCatching{response.send(Message.obtain().apply{getData().putString("answer",answer)})}
            true
        })
    }
    override fun onBind(intent:Intent):IBinder=endpoint.binder
    override fun onDestroy(){thread.quit();super.onDestroy()}
}

internal class ProviderRequest(private val provider:String,private val system:String,private val task:String) {
    val url=when(provider){
        "Gemini"->"https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
        "OpenAI"->"https://api.openai.com/v1/chat/completions"
        else->error("Unknown provider")
    }
    private val gemini=provider=="Gemini"
    fun payload():JSONObject {
        require(system.length in 1..1800 && task.length in 1..6000)
        fun parts(text:String)=JSONObject().put("parts",JSONArray().put(JSONObject().put("text",text)))
        fun turn(role:String,text:String)=JSONObject().put("role",role).put("content",text)
        return if(gemini)JSONObject().put("system_instruction",parts(system)).put("contents",JSONArray().put(parts(task)))
            .put("generationConfig",JSONObject().put("temperature",0.1).put("maxOutputTokens",240)
                .put("thinkingConfig",JSONObject().put("thinkingBudget",0)))
        else JSONObject().put("model","gpt-4.1-mini").put("store",false)
            .put("messages",JSONArray().put(turn("system",system)).put(turn("user",task)))
            .put("max_completion_tokens",240).put("temperature",0.1)
    }
    fun answer(status:Int,body:String):String? {
        if(status!=200 || body.length>65536)return null
        return runCatching{
            val json=JSONObject(body)
            if(gemini)json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0).getString("text")
            else json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        }.getOrNull()?.trim()?.takeIf{it.length in 1..1200}
    }
    fun execute(key:String,until:Long):String? {
        require(key.matches(Regex("[A-Za-z0-9._-]{15,400}")))
        val content=payload().toString().toByteArray()
        val connection=URL(url).openConnection() as HttpsURLConnection
        return try {
            connection.instanceFollowRedirects=false
            connection.useCaches=false
            connection.connectTimeout=1400
            connection.readTimeout=1900
            connection.requestMethod="POST"
            connection.doOutput=true
            connection.setFixedLengthStreamingMode(content.size)
            connection.setRequestProperty("Content-Type","application/json; charset=utf-8")
            if(gemini)connection.setRequestProperty("x-goog-api-key",key)
            else connection.setRequestProperty("Authorization","Bearer $key")
            connection.outputStream.use{
                if(SystemClock.elapsedRealtime()>=until)return null
                it.write(content)
            }
            if(connection.responseCode!=200)return null
            val result=StringBuilder()
            connection.inputStream.bufferedReader().use { input->
                val buffer=CharArray(2048)
                while(result.length<=65536 && SystemClock.elapsedRealtime()<until) {
                    val n=input.read(buffer)
                    if(n<0)return answer(200,result.toString())
                    result.append(buffer,0,n)
                }
            }
            null
        } finally {connection.disconnect()}
    }
}
