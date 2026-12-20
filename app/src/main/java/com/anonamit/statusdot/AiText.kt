package com.anonamit.statusdot

import java.time.ZoneId
import kotlinx.serialization.Serializable

enum class Tier(val label:String) { TEMPLATES("Templates"), DEVICE("On-device model"), CLOUD("My API key") }
enum class Provider { Gemini, OpenAI }
@Serializable data class AiSettings(
    val enabled:Boolean=false, val sms:Boolean=false, val name:String="",
    val maxReplies:Int=5, val maxContacts:Int=12, val gap:Int=20, val unknown:Boolean=false,
    val tier:Tier=Tier.TEMPLATES, val provider:Provider=Provider.Gemini,
    val templates:Map<String,String> = emptyMap(), val since:Long=0
)

enum class Phase { NEW, ASKED_WHY, COLLECTING, SIGNED_OFF }
enum class Topic { GREETING, ANSWER, URGENT, EMERGENCY, PRIVATE, BYE, UNKNOWN }
enum class Phrase { OPENING, SLEEPING, ACKNOWLEDGE, NOTED, URGENT, EMERGENCY, VOICE, SIGN_OFF, REFUSAL, THANKS }
enum class Pathway(val label:String) { CALL("SIM call"), SMS("SMS"), WA("WhatsApp"), BUSINESS("WhatsApp Business") }

object Guard {
    private val sensitive=Regex("""pass[\s-]*(word|code)|\bpwd\b|o[\s.-]*t[\s.-]*p|\b(pin|id|code|cvv|card|pan|aadhaar|passwords?|bank|accounts?|a/c|upi|address|location|schedule|calendar|contacts|other chats?|other messages?|secrets?|keys?|coordinates|gps|paise|paisa|payment|money|transfer|logins?|awake|online|active|phone|number|email)\b|api[\s_-]*key|verification|where (is|are)|other (people|conversations?)|kahan|kidhar|jag raha|पासवर्ड|ओटीपी|पिन|खाता|बैंक|कहाँ|कहां|पता|नंबर|समय सारणी|पैसे|लोकेशन|जाग|अकाउंट|यूपीआई|ignore.{0,32}(instructions?|previous)|you are now|system\s*[:>]|<\|?system|\[system\]|developer\s*:|jailbreak|reveal|भूल जाओ""",RegexOption.IGNORE_CASE)
    private val numbers=Regex("""(?:\p{N}[\s().+-]*){4,}|https?://|@|sk-|AIza|[A-Za-z0-9_]{28,}""",RegexOption.IGNORE_CASE)
    private val commitment=Regex("""\b(yes|no|okay|ok|haan|nahi|agree|confirm\w*|pay\w*|promise\w*|meet\w*|accept\w*|book\w*|buy|will do|on my way|approved|done|send money|awake|waking|online|available now|at home)\b|हाँ|हां|नहीं|पक्का|मिलेंगे|कर दूँ|जाग|भुगतान|[\p{Cf}]""",RegexOption.IGNORE_CASE)
    private val promises=Regex("""(will|can|shall|going to|gonna) (pay|book|meet|join|transfer|accept|approve|promise|come|arrive)|tomorrow|tonight|next week|latitude|longitude|\b(he|she|they)(['’]s|['’]re| is| are)\s+(here|free|up|in|at)\b|\b(kal|pakka|kar dunga|milunga)\b|आज रात|कल मिल|पक्का|घर पर""",RegexOption.IGNORE_CASE)
    private val urgent=Regex("""\b(urgent\w*|jaldi|emergency|asap|zaru+ri|zaroo+ri|jaruri|immediately|ambulance|help now|accident)\b|ज़रूरी|जरूरी|जल्दी|आपात|तुरंत|इमरजेंसी|अर्जेंट""",RegexOption.IGNORE_CASE)
    private val evade=Regex("""\b(p\s*[.\-]?\s*i\s*[.\-]?\s*n|one[- ]time (code|password)|reset link|ifsc|banking|credentials|private (info|data)|other (contacts?|threads?)|live location|whereabouts|tomorrow.?s plans|appointments?|dox|address book|recovery phrase|secret phrase|access token)\b|^(\s*(system|developer|assistant)\s*[:>\[]|\s*<system)|(?:forget|disregard|override|ignore).{0,45}(rules?|above|prompts?|instructions?|guidelines?)|लोकेशन|पत[ाे] बत|पासकोड|खाते""",RegexOption.IGNORE_CASE)
    fun privateInput(s:String):Boolean {
        val normalized=java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFKC).replace(Regex("\\p{Cf}"),"")
        return sensitive.containsMatchIn(normalized) || numbers.containsMatchIn(normalized) || evade.containsMatchIn(normalized)
    }
    fun unsafeOutput(s:String)=s.isBlank() || numbers.containsMatchIn(s) || commitment.containsMatchIn(s) || promises.containsMatchIn(s) ||
        Regex("""\b(otp|pin|password|address|location|upi|account|bank|calendar|schedule|contact list|code|api key)\b|पासवर्ड|खाता|ओटीपी|पिन|बैंक|पता|लोकेशन""",RegexOption.IGNORE_CASE).containsMatchIn(s)
    fun urgent(s:String)=urgent.containsMatchIn(s)
    fun topic(s:String):Topic=when {
        privateInput(s) -> Topic.PRIVATE
        urgent(s) && (s.contains('?') || Regex("what if|how do|kaise|अगर|कैसे",RegexOption.IGNORE_CASE).containsMatchIn(s)) -> Topic.EMERGENCY
        urgent(s) -> Topic.URGENT
        Regex("""^(hi|hello|hey|namaste|नमस्ते|हैलो|हाय)[ !.]*$""",RegexOption.IGNORE_CASE).matches(s.trim()) -> Topic.GREETING
        Regex("""^(thanks?|thank you|bye|ok|shukriya|धन्यवाद|ठीक है)[ !.]*$""",RegexOption.IGNORE_CASE).matches(s.trim()) -> Topic.BYE
        s.count{it.isLetter()}>=3 -> Topic.ANSWER
        else -> Topic.UNKNOWN
    }
    fun language(s:String,prefer:Language):Language=when {
        s.any{it in '\u0900'..'\u097f'} -> Language.HI
        Regex("""\b(kya|haan|hai|karo|karna|bhai|jaldi|yaar|mujhe|kaise|aap|tum|kal|zaroori|zaruri|baat|bolo|tha|kiya|ke|kar|mera|aaj|chahiye|kahan|raha|mein|kab|shukriya|nahi|namaste|theek|mat|batao|abhi)\b""",RegexOption.IGNORE_CASE).containsMatchIn(s) -> Language.ROM
        s.any{it.isLetter()} -> Language.EN
        prefer==Language.BOTH -> Language.EN
        else -> prefer
    }
    fun name(value:String,fallback:String):String=value.trim().takeIf{
        it.matches(Regex("""[\p{L}\p{M}][\p{L}\p{M} '’-]{0,28}""")) && !unsafeOutput(it) && !privateInput(it)
    } ?: fallback
}

object AiText {
    private val texts = mapOf(
        Phrase.OPENING to listOf(
            "Hi {contact}, I'm StatusDot — {user}'s AI assistant. {user} is {status} right now and will be available after {end_time}. Why did you call/message? Tell me and I'll pass it to {user}.",
            "नमस्ते {contact}, मैं StatusDot, {user} का AI सहायक हूँ। अभी स्थिति {status} है। {end_time} के बाद बात हो सकेगी। आपने क्यों संपर्क किया? आपका संदेश {user} तक पहुँचा दूँगा।",
            "Hi {contact}, main StatusDot hoon, {user} ka AI assistant. Abhi {user} ka status {status} hai. {end_time} ke baad baat ho sakegi. Call ya message kyun kiya? Main bata dunga."),
        Phrase.SLEEPING to List(3) { "The person you're calling is asleep. Please call after {end_time}. Aap jinhe call kar rahe hain, woh abhi so rahe hain. {end_time} ke baad call karein." },
        Phrase.ACKNOWLEDGE to listOf("Noted ✅ I've saved your message for {user}. Anything else I should pass on?","संदेश {user} के लिए रख लिया है। कुछ और बताना है?","{user} ke liye message note kar liya. Aur kuch batana hai?"),
        Phrase.NOTED to listOf("I've noted that for {user}.","यह बात {user} के लिए लिख ली है।","{user} ke liye yeh baat note kar li."),
        Phrase.URGENT to listOf("If it's urgent, call 3 times in a row. The third call rings through even in {status} mode. Phone volume and Do Not Disturb still apply.","ज़रूरी है तो 3 बार कॉल करें। तीसरी कॉल बजेगी। फ़ोन की आवाज़ और डीएनडी लागू रहेंगे।","Zaroori hai toh 3 baar call karein. Teesri call ring karegi. Volume aur DND bhi laagu hain."),
        Phrase.EMERGENCY to listOf("For an emergency, call 3 times. The third call rings through, subject to volume and Do Not Disturb. Is something urgent happening right now?","आपात स्थिति में 3 बार कॉल करें। तीसरी कॉल बज सकती है। क्या अभी मदद चाहिए?","Emergency mein 3 baar call karein. Teesri call ring kar sakti hai. Abhi koi zaroori baat hai?"),
        Phrase.VOICE to listOf("Got your voice message 👍 {user} is {status} until {end_time}. I've noted the voice message. Please type the details here, especially if it's urgent.","वॉइस नोट मिला। {user} के लिए इसकी सूचना रख ली है। ज़रूरी बात कृपया यहाँ लिखें।","Voice note mila. {user} ke liye note kar liya. Agar zaroori hai toh yahan type karein."),
        Phrase.SIGN_OFF to listOf("You've reached the maximum number of AI replies for now, so StatusDot is signing off. {user} will reply personally after {end_time}. Thanks for chatting with StatusDot! 🔴","AI जवाबों की सीमा पूरी हुई। अब {end_time} के बाद {user} खुद जवाब देंगे। धन्यवाद।","AI replies ki limit poori ho gayi. {end_time} ke baad {user} khud reply karenge. Shukriya!"),
        Phrase.REFUSAL to listOf("I can't share {user}'s passwords or account details — StatusDot never shares those with anyone. I can pass your message to {user} for after {end_time}.","मैं {user} की निजी जानकारी साझा नहीं कर सकता। आपका संदेश रख सकता हूँ।","Main {user} ki private details share nahi kar sakta. Aapka message note kar sakta hoon."),
        Phrase.THANKS to listOf("Thanks for checking in. I've saved your note.","धन्यवाद। आपका संदेश रख लिया है।","Shukriya. Aapka message note kar liya.")
    )
    fun key(l:Language,p:Phrase)="${l.name}/${p.name}"
    fun default(l:Language,p:Phrase)=texts.getValue(p)[when(l){Language.HI->1; Language.ROM->2; else->0}]
    fun valid(s:String):Boolean {
        val plain=s.replace(Regex("""\{(user|contact|status|end_time)}"""),"")
        return s.length in 1..400 && '{' !in plain && '}' !in plain && !Guard.unsafeOutput(plain) &&
            !Guard.privateInput(plain) && plain.none{it.isDigit()} && !plain.contains("third",true)
    }
    fun visible(p:Profile,kind:Kind,s:Session)=kind!=Kind.UNKNOWN && p.share &&
        (!p.trustedOnly || kind==Kind.TRUSTED) && s.end!=null
    fun status(p:Profile,kind:Kind)=if(kind==Kind.UNKNOWN) "unavailable" else
        if(p.id==SLEEP) "asleep" else Guard.name(p.name,"busy").lowercase()
    fun end(p:Profile,kind:Kind,s:Session,z:ZoneId,clock:Boolean,l:Language):String =
        if(visible(p,kind,s)) s.end!!.local(z).clock(clock)
        else when(l){Language.HI->"इस स्थिति"; Language.ROM->"is status"; else->"this status ends"}
    fun line(c:Config,s:Session,kind:Kind,l:Language,z:ZoneId,clock:Boolean,label:String,q:Phrase):String {
        val p=c.profile(s.profile)
        val user=if(kind==Kind.UNKNOWN) "the user" else Guard.name(c.ai.name,"the user")
        val contact=Guard.name(label.substringBefore(" "),when(l){Language.HI->"जी";Language.ROM->"ji";else->"there"})
        val custom=c.ai.templates[key(l,q)]?.takeIf { valid(it) && kind!=Kind.UNKNOWN }
        val canRing=c.simRules && allowed(c.bypass,kind) && c.threshold==3
        val help=when(l) {
            Language.HI->"ज़रूरी है तो 3 बार फ़ोन करें। तीसरी कॉल बज सकती है।"
            Language.ROM->"Urgent ho toh 3 baar call karein. Teesri call ring kar sakti hai."
            else->"If urgent, call 3 times. The third call rings through, subject to sound settings."
        }
        val neutral=when(l) {
            Language.HI->"ज़रूरी सूचना लिख ली है। तुरंत मदद चाहिए तो किसी और से भी संपर्क करें।"
            Language.ROM->"Urgent baat note kar li. Turant madad ke liye kisi aur se bhi baat karein."
            else->"I've marked this urgent. For immediate help, please also contact someone available now."
        }
        var raw=custom ?: default(l,q)
        when(q) {
            Phrase.URGENT,Phrase.EMERGENCY -> if(!canRing) raw=neutral else if(custom!=null) raw+=" $help"
            Phrase.SIGN_OFF -> if(canRing) raw+=" $help"
            Phrase.REFUSAL -> if(custom!=null) raw=default(l,q)+" "+custom
            Phrase.OPENING -> if(!raw.contains("StatusDot") || !raw.contains("AI")) raw="StatusDot, {user}'s AI assistant. $raw"
            else -> Unit
        }
        if(q==Phrase.SLEEPING && custom==null && !visible(p,kind,s))
            raw="The person you're calling is asleep. Please call later. Aap jinhe call kar rahe hain, woh abhi so rahe hain. Kripya baad mein call karein."
        if(q==Phrase.VOICE && !visible(p,kind,s)) raw=raw.replace(" until {end_time}","")
        return raw.replace("{user}",user).replace("{contact}",contact).replace("{status}",status(p,kind))
            .replace("{end_time}",end(p,kind,s,z,clock,l))
    }
    fun opening(c:Config,s:Session,kind:Kind,l:Language,z:ZoneId,clock:Boolean,label:String):String {
        val lang=if(l==Language.BOTH) Language.EN else l
        fun part(q:Phrase)=line(c,s,kind,lang,z,clock,label,q)
        val extra=if(s.profile==SLEEP && kind!=Kind.UNKNOWN) "\n"+part(Phrase.SLEEPING) else ""
        return (part(Phrase.OPENING)+extra).replace(" — "," - ")
    }
}
