package com.anonamit.statusdot

import android.app.Application
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec

@Entity data class SettingsRow(@PrimaryKey val id:Int=1,val encrypted:String)
@Entity(indices=[Index("caller"),Index("arrival")])
data class Attempt(@PrimaryKey val id:String,val caller:String,val arrival:Long,
                   val chargedAt:Long=0,val parts:Int=0,val session:String="")
@Entity data class Pending(@PrimaryKey val id:String,val at:Long,val sealed:String,val ended:Long=0)
@Entity(indices=[Index("at")])
data class Record(@PrimaryKey val id:String,val at:Long,val mask:String,val profile:String,val language:String,
                  val sim:String,val action:String,val reason:String,val result:String,val parts:Int=0,
                  val sent:String="",val delivery:String="",val body:String?=null, val handoff:Long=0) {
    fun status(now:Long):String = when {
        result=="QUEUED" && now-handoff>=120000 -> aggregate(sent,delivery,true).name
        result=="WAITING" && now-at>180000 -> "SKIPPED"
        else -> result
    }
}
@Dao interface Queries {
    @Query("SELECT * FROM SettingsRow WHERE id=1") fun config():SettingsRow?
    @Upsert fun store(row:SettingsRow)
    @Insert(onConflict=OnConflictStrategy.IGNORE) fun claim(a:Attempt):Long
    @Query("SELECT * FROM Attempt WHERE id=:id") fun attempt(id:String):Attempt?
    @Query("SELECT COUNT(*) FROM Attempt WHERE id NOT LIKE 'chat:%' AND caller=:key AND arrival>:since AND arrival<=:until")
    fun count(key:String,since:Long,until:Long):Int
    @Query("SELECT COUNT(*) FROM Attempt WHERE id NOT LIKE 'chat:%' AND arrival BETWEEN :since AND :until") fun concurrent(since:Long,until:Long):Int
    @Query("SELECT * FROM Attempt WHERE id LIKE 'chat:%' AND chargedAt>0") fun chatReservations():List<Attempt>
    @Query("SELECT * FROM Attempt WHERE parts>0") fun charges():List<Attempt>
    @Query("SELECT * FROM Attempt WHERE parts>0") fun usage():Flow<List<Attempt>>
    @Update fun update(a:Attempt)
    // Direct WhatsApp reservations have zero SMS parts. Keep them for long-running statuses.
    @Query("DELETE FROM Attempt WHERE arrival<:cut AND (session!=:active OR chargedAt=0)") fun prune(cut:Long,active:String)
    @Upsert fun record(r:Record)
    @Query("SELECT * FROM Record WHERE id=:id") fun record(id:String):Record?
    @Query("SELECT * FROM Record ORDER BY at DESC") fun history():Flow<List<Record>>
    @Query("DELETE FROM Record WHERE at<:before") fun clear(before:Long=Long.MAX_VALUE)
    @Query("UPDATE Record SET body=NULL") fun eraseBodies()
    @Upsert fun pending(p:Pending)
    @Query("SELECT * FROM Pending") fun pending():List<Pending>
    @Query("DELETE FROM Pending WHERE id=:id") fun remove(id:String)
}

@Database(entities=[SettingsRow::class,Attempt::class,Pending::class,Record::class,AiThread::class,AiTurn::class],version=2)
abstract class Store:RoomDatabase() { abstract fun queries():Queries; abstract fun conversations():AiDao }

class Vault {
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply{load(null)} }
    @Synchronized private fun key(alias:String,algorithm:String):SecretKey {
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        val aes=algorithm=="AES"
        val purposes=if(aes) KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            else KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        val spec=KeyGenParameterSpec.Builder(alias,purposes).setKeySize(256)
        if(aes) spec.setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        else spec.setDigests(KeyProperties.DIGEST_SHA256)
        return KeyGenerator.getInstance(algorithm,"AndroidKeyStore").run{ init(spec.build()); generateKey() }
    }
    private val aes by lazy { key("settings-v1","AES") }
    private val mac by lazy { key("identity-v1","HmacSHA256") }
    fun hash(text:String):String = Mac.getInstance("HmacSHA256").run {
        init(mac)
        Base64.encodeToString(doFinal(text.toByteArray()),Base64.NO_WRAP or Base64.URL_SAFE)
    }
    fun seal(text:String):String = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE,aes)
        Base64.encodeToString(iv+doFinal(text.toByteArray()),Base64.NO_WRAP)
    }
    fun open(text:String):String = Cipher.getInstance("AES/GCM/NoPadding").run {
        val bytes=Base64.decode(text,Base64.NO_WRAP)
        init(Cipher.DECRYPT_MODE,aes,GCMParameterSpec(128,bytes,0,12))
        String(doFinal(bytes,12,bytes.size-12),Charsets.UTF_8)
    }
}
val Context.themeStore by preferencesDataStore("display")
val themeKey=stringPreferencesKey("theme")
fun List<Attempt>.ledger()=map { Charge(it.caller,it.chargedAt,it.parts,it.session) }
val Context.graph get()=applicationContext as StatusApp

class StatusApp:Application() {
    val time=TimeSource()
    val vault=Vault()
    val db by lazy { Room.databaseBuilder(this,Store::class.java,"local.db").build() }
    val dao get()=db.queries()
    val io=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    val state=MutableStateFlow<Config?>(null)
    val fault=MutableStateFlow<String?>(null)
    val phone by lazy{Phone(this)}
    val carrier by lazy { Carrier(this) }
    val cloud by lazy { CloudModels(this) }
    val localModel by lazy { LocalModel(this) }
    val brain by lazy { ReplyBrain(this) }
    val assistant by lazy { LiveAssistant(this) }
    val delivery by lazy{Dispatch(this,carrier)}
    val digestReady=MutableStateFlow<String?>(null)
    val chatConnected = MutableStateFlow(false)
    val device by lazy{Surfaces(this)}
    private val json=Json { ignoreUnknownKeys=true; encodeDefaults=true }
    override fun onCreate(){
        super.onCreate()
        io.launch {
            runCatching {
                read()
                vault.hash("warm")
                Mobile.normalize(null)
                refresh()
            }.onFailure { fault.value="Private storage unavailable. Unlock and reopen StatusDot. Automation is inactive until settings can be read." }
        }
    }
    @Synchronized fun read():Config {
        state.value?.let{return it}
        val c=dao.config()?.let{json.decodeFromString<Config>(vault.open(it.encrypted))} ?: Config()
        // Existing 1.0 profiles did not include the new notice in their SMS estimate.
        val safe = if(c.enabled && !c.noticeReviewed) c.copy(enabled=false) else c
        state.value=safe
        return safe
    }
    @Synchronized fun edit(change:(Config)->Config) {
        val old=read()
        val new=change(old).copy(revision=old.revision+1)
        db.runInTransaction {
            dao.store(SettingsRow(encrypted=vault.seal(json.encodeToString(new))))
            if(new.privateMode && !old.privateMode) dao.eraseBodies()
            dao.pending().forEach { delivery.skip(it.id,"Settings or session changed") }
        }
        state.value=new
        io.launch { refresh() }
    }
    fun resolve(c:Config,now:Long=time.now) = c.resolve(now,time.zone(),phone.game(c,now))
    fun refresh() {
        runCatching {
            val c=read()
            val now=time.now
            val s=resolve(c,now)
            dao.clear(now-c.retention*24*HOUR)
            dao.prune(now-3*24*HOUR,c.manual?.takeIf{it.active(now)}?.id?:s.id)
            finishDigests(c,s,now)
            delivery.expire(now)
            device.update(c,s,now)
        }.onFailure { fault.value="Could not refresh local status. Check permissions and unlock the device." }
    }
}
