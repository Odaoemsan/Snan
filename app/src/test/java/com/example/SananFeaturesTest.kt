package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.local.SananDatabase
import com.example.core.data.repository.SananRepository
import com.example.core.model.AiAgentAction
import com.example.core.model.MessageSender
import com.example.core.model.NotificationSummary
import com.example.core.model.ProcessingSource
import com.example.core.model.SANAN_CAPABILITIES_MATRIX
import com.example.device.ContactWorkflowManager
import com.example.device.DeviceControlManager
import com.example.engine.LocalCommandEngine
import com.example.engine.LocalCommandResult
import com.example.services.NotificationStore
import com.example.services.ServiceStateBus
import com.example.voice.LocalWakeWordEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SananFeaturesTest {

    private lateinit var context: Context
    private lateinit var db: SananDatabase
    private lateinit var repo: SananRepository
    private lateinit var deviceControl: DeviceControlManager
    private lateinit var contactWorkflow: ContactWorkflowManager
    private lateinit var commandEngine: LocalCommandEngine
    private val wakeWord = LocalWakeWordEngine()

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SananDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = SananRepository(db.sananDao())
        deviceControl = DeviceControlManager(context)
        contactWorkflow = ContactWorkflowManager(context)
        commandEngine = LocalCommandEngine(deviceControl, contactWorkflow)
        NotificationStore.setConnected(false)
        ServiceStateBus.setRunning(false)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `app identity and capabilities matrix are configured`() {
        assertEquals("SANAN AI", context.getString(R.string.app_name))
        assertTrue("Capabilities matrix should not be empty", SANAN_CAPABILITIES_MATRIX.isNotEmpty())
        assertTrue("Expected rich Gemini agent action set", AiAgentAction.entries.size >= 30)
    }

    @Test
    fun `local wake word engine detects and strips Arabic variants`() {
        assertTrue(wakeWord.containsWakeWord("يا سنان"))
        assertTrue(wakeWord.containsWakeWord("ياسينان شو الوقت"))
        assertTrue(wakeWord.containsWakeWord("يا صنان"))
        assertTrue(wakeWord.containsWakeWord("يا سنان، قديش البطارية؟"))
        assertFalse(wakeWord.containsWakeWord("كيف الطقس اليوم"))

        assertEquals("قديش الساعة؟", wakeWord.stripWakeWord("يا سنان قديش الساعة؟"))
        assertEquals("افتح الكاميرا", wakeWord.stripWakeWord("يا سنان، افتح الكاميرا"))
    }

    @Test
    fun `offline command engine handles greetings time date and battery`() {
        val greet = commandEngine.tryHandle("مرحبا")
        assertTrue(greet is LocalCommandResult.Handled)
        assertTrue((greet as LocalCommandResult.Handled).replyAr.contains("سنان"))

        val time = commandEngine.tryHandle("قديش الساعة؟")
        assertTrue(time is LocalCommandResult.Handled)

        val date = commandEngine.tryHandle("شو التاريخ اليوم")
        assertTrue(date is LocalCommandResult.Handled)

        val battery = commandEngine.tryHandle("قديش البطارية")
        assertTrue(battery is LocalCommandResult.Handled)
        assertTrue((battery as LocalCommandResult.Handled).replyAr.contains("البطارية"))
    }

    @Test
    fun `offline command engine handles privacy switches and notes`() {
        assertEquals(LocalCommandResult.DisableMic, commandEngine.tryHandle("طفي الميكروفون"))
        assertEquals(LocalCommandResult.EnableOfflineMode, commandEngine.tryHandle("فعل وضع عدم الاتصال"))

        val note = commandEngine.tryHandle("تذكري إني أشتري قهوة")
        assertTrue(note is LocalCommandResult.SaveNote)
        assertTrue((note as LocalCommandResult.SaveNote).noteContent.contains("قهوة"))

        assertEquals(LocalCommandResult.ShowNotesRequest, commandEngine.tryHandle("شو ملاحظاتي"))
    }

    @Test
    fun `offline command engine guards notifications accessibility and contacts safely`() {
        val notifRes = commandEngine.tryHandle("اقرأ الإشعارات")
        assertTrue(notifRes is LocalCommandResult.Handled)
        assertTrue((notifRes as LocalCommandResult.Handled).replyAr.contains("إذن"))

        val screenRes = commandEngine.tryHandle("اقرا الشاشة")
        assertTrue(screenRes is LocalCommandResult.Handled)
        assertTrue((screenRes as LocalCommandResult.Handled).replyAr.contains("إمكانية الوصول"))

        val callRes = commandEngine.tryHandle("اتصل بأحمد")
        assertTrue(callRes is LocalCommandResult.Handled)
        assertTrue((callRes as LocalCommandResult.Handled).replyAr.contains("جهات الاتصال"))

        // Open-ended conversational question should route to Gemini AI
        val openEnded = commandEngine.tryHandle("احكيلي قصة قصيرة عن دمشق")
        assertEquals(LocalCommandResult.NotHandled, openEnded)
    }

    @Test
    fun `room repository persists messages notes and privacy audit entries`() = runTest {
        val msgId = repo.addMessage(MessageSender.USER, "أهلاً سنان", ProcessingSource.LOCAL_OFFLINE)
        repo.addMessage(MessageSender.SANAN, "لحظة...", ProcessingSource.CLOUD_GEMINI).let { replyId ->
            repo.updateMessage(replyId, "أهلين وسهلين!", ProcessingSource.CLOUD_GEMINI)
        }
        val messages = repo.messages.first()
        assertEquals(2, messages.size)
        assertEquals("أهلين وسهلين!", messages.last().text)
        assertTrue(msgId > 0)

        val noteId = repo.addNote("مراجعة الموعد")
        repo.toggleNoteDone(noteId, true)
        val notes = repo.notes.first()
        assertEquals(1, notes.size)
        assertTrue(notes.first().isDone)
        repo.deleteNote(noteId)
        assertTrue(repo.notes.first().isEmpty())

        repo.logAudit("Gemini ذكي", "FLASHLIGHT_ON", isCloudCall = true)
        val audit = repo.auditLog.first()
        assertEquals(1, audit.size)
        assertTrue(audit.first().isCloudCall)

        repo.clearAllUserData()
        assertTrue(repo.messages.first().isEmpty())
        assertTrue(repo.auditLog.first().isEmpty())
    }

    @Test
    fun `notification store keeps summaries strictly in memory and respects disconnect`() {
        NotificationStore.setConnected(true)
        NotificationStore.upsert(
            NotificationSummary(
                key = "k1",
                appName = "WhatsApp",
                packageName = "com.whatsapp",
                title = "أحمد",
                text = "كيفك اليوم؟",
                postedAt = 1000L
            )
        )
        assertEquals(1, NotificationStore.notifications.value.size)

        NotificationStore.removeByKey("k1")
        assertTrue(NotificationStore.notifications.value.isEmpty())

        NotificationStore.upsert(
            NotificationSummary("k2", "Telegram", "org.telegram.messenger", "سارة", "مرحبا", 2000L)
        )
        NotificationStore.setConnected(false)
        assertTrue(NotificationStore.notifications.value.isEmpty())
    }

    @Test
    fun `service state bus tracks running paused and wake hits`() {
        val before = ServiceStateBus.wakeWordHits.value
        ServiceStateBus.setRunning(true)
        ServiceStateBus.setMicCapturing(true)
        assertTrue(ServiceStateBus.isRunning.value)
        assertTrue(ServiceStateBus.isMicCapturing.value)

        ServiceStateBus.setPaused(true)
        assertTrue(ServiceStateBus.isPaused.value)
        assertFalse(ServiceStateBus.isMicCapturing.value)

        ServiceStateBus.recordWakeWordHit()
        assertEquals(before + 1, ServiceStateBus.wakeWordHits.value)

        ServiceStateBus.setRunning(false)
        assertFalse(ServiceStateBus.isRunning.value)
    }

    @Test
    fun `device control and contact workflow handle missing hardware or permissions gracefully`() {
        assertNotNull(deviceControl.getBatteryInfo())
        assertTrue(deviceControl.getVolumePercent() in 0..100)
        assertTrue(deviceControl.getBrightnessPercent() in 0..100)
        assertTrue(contactWorkflow.searchContacts("أحمد").isEmpty())
    }
}
