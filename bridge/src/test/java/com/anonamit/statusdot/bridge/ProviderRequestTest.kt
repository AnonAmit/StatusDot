package com.anonamit.statusdot.bridge

import org.junit.Assert.*
import org.junit.Test

class ProviderRequestTest {
    @Test fun geminiUsesStrictSeparation(){
        val request=ProviderRequest("Gemini","policy","quoted message")
        assertTrue(request.url.startsWith("https://generativelanguage.googleapis.com/"))
        val body=request.payload()
        assertFalse(body.getJSONObject("system_instruction").toString().contains("quoted message"))
        assertTrue(body.getJSONArray("contents").toString().contains("quoted message"))
        assertEquals("Hello",request.answer(200,"""{"candidates":[{"content":{"parts":[{"text":"Hello"}]}}]}"""))
    }
    @Test fun openAiDoesNotStoreOrIncludeCredentialsInBody(){
        val request=ProviderRequest("OpenAI","policy","quoted message")
        assertEquals("https://api.openai.com/v1/chat/completions",request.url)
        val body=request.payload()
        assertFalse(body.getBoolean("store"))
        assertEquals("policy",body.getJSONArray("messages").getJSONObject(0).getString("content"))
        assertEquals("Hi",request.answer(200,"""{"choices":[{"message":{"content":"Hi"}}]}"""))
    }
    @Test fun errorsAndRateLimitsReturnNoText(){
        for(p in listOf("OpenAI","Gemini")) {
            val request=ProviderRequest(p,"s","t")
            for(code in listOf(200,301,401,403,429,500))assertNull(request.answer(code,"unexpected"))
            assertNull(request.answer(429,"""{"choices":[{"message":{"content":"Hi"}}]}"""))
        }
        assertTrue(runCatching{ProviderRequest("Other","s","t")}.isFailure)
    }
}
