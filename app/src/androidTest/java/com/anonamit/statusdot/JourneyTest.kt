package com.anonamit.statusdot

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.runner.RunWith
import java.util.concurrent.*

/** Run on a clean emulator. Never requests roles or launches an external intent. */
@RunWith(AndroidJUnit4::class)
class JourneyTest {
    companion object {
        @BeforeClass @JvmStatic fun configureTestClock(){
            // Software-only AVDs can spend over a minute verifying Compose and a new dialog.
            if(InstrumentationRegistry.getArguments().getString("slowEmulator")=="true") {
                androidx.test.espresso.IdlingPolicies.setMasterPolicyTimeout(300,TimeUnit.SECONDS)
                androidx.test.espresso.IdlingPolicies.setIdlingResourceTimeout(240,TimeUnit.SECONDS)
            }
        }
    }
    @get:org.junit.Rule val ui=createAndroidComposeRule<MainActivity>()
    private fun capture(name:String) {
        if(InstrumentationRegistry.getArguments().getString("capture")!="true") return
        ui.waitForIdle()
        android.os.SystemClock.sleep(600)
        val instrument=InstrumentationRegistry.getInstrumentation()
        val bitmap=instrument.uiAutomation.takeScreenshot() ?: return
        val file=java.io.File(instrument.targetContext.cacheDir,"$name.png")
        file.outputStream().use {bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
        android.util.Log.i("JourneyTest","Captured $name")
    }
    private fun waitFor(text:String) {
        ui.waitUntil(240000) {ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()}
    }
    private fun press(text:String) {
        waitFor(text)
        ui.onAllNodesWithText(text).onFirst().performScrollTo().performClick()
    }
    @Test fun offlineSleepAndSimulator() {
        val app=ui.activity.graph
        ui.waitUntil(240000){app.state.value!=null}
        Assert.assertFalse(app.read().enabled)
        if(!app.read().onboarded) {
            waitFor("Review setup")
            ui.onNodeWithText("Nothing sent",substring=true).assertExists()
            press("Explore with automation off")
        }
        waitFor("Sleeping")
        capture("Home")
        press("Sleeping")
        waitFor("Wake up at")
        press("Tomorrow")
        capture("Sleeping")
        ui.onNodeWithText("Start sleeping").performScrollTo()
        capture("Preview")
        press("Start sleeping")
        waitFor("I'm awake")
        capture("Active")
        val before=app.read().manual!!
        press("+15 min")
        ui.waitUntil(120000){ app.read().manual?.revision!=before.revision }
        Assert.assertEquals(before.end!!+900000,app.read().manual!!.end)
        press("I'm awake")
        ui.waitUntil(120000){app.read().manual==null}
        ui.onNodeWithText("Schedule").performClick()
        waitFor("Add schedule")
        capture("Schedule")
        ui.onNodeWithText("History").performClick()
        waitFor("No-send simulator")
        capture("History")
        press("WhatsApp simulator")
        waitFor("Real replies · 0")
        ui.onNodeWithText("This is an automated reply from StatusDot.", substring = true).assertExists()
        ui.onNodeWithText("‹  Back").performClick()
        press("No-send simulator")
        press("Simulate call")
        ui.onNodeWithText("Real SMS · 0",substring=true).assertExists()
        Assert.assertFalse(app.read().enabled)
        Assert.assertTrue(app.dao.charges().isEmpty())
        Assert.assertTrue(app.dao.chatReservations().isEmpty())
    }
    @Test fun durableReservationAndDuplicateCallbacks() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="test-"+uuid()+".db"
        fun open()=Room.databaseBuilder(context,Store::class.java,name).build()
        val db=open()
        val pool=Executors.newFixedThreadPool(4)
        try {
            repeat(8){i->pool.submit {
                db.runInTransaction {
                    val dao=db.queries()
                    val row=Attempt("a${i%2}","key",1000)
                    if(dao.claim(row)!=-1L && dao.charges().isEmpty())
                        dao.update(row.copy(parts=1,chargedAt=1000,session="s"))
                }
            }}
            pool.shutdown()
            Assert.assertTrue(pool.awaitTermination(15,TimeUnit.SECONDS))
            db.close()
            val after=open()
            try {
                val dao = after.queries()
                val chat = Attempt("chat:one", "key", 1000, chargedAt = 1000, session = "s")
                val count = dao.count("key", 0, 2000)
                val concurrent = dao.concurrent(0, 2000)
                Assert.assertTrue(dao.claim(chat) != -1L)
                Assert.assertEquals(-1L, dao.claim(chat))
                Assert.assertEquals(count, dao.count("key", 0, 2000))
                Assert.assertEquals(concurrent, dao.concurrent(0, 2000))
                Assert.assertEquals(1, dao.chatReservations().size)
                Assert.assertEquals(1,after.queries().charges().size)
                dao.claim(chat.copy(id = "chat:two", parts = 2))
                Assert.assertEquals(2, dao.charges().size)
                Assert.assertEquals(2, dao.chatReservations().size)
                Assert.assertEquals(-1L,after.queries().claim(Attempt("a0","key",1000)))
            } finally {after.close()}
        } finally {db.close();context.deleteDatabase(name)}
    }
}
