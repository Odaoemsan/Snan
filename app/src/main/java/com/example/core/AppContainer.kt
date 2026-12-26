package com.example.core

import android.content.Context
import com.example.assistant.AssistantController
import com.example.core.data.local.PreferencesRepository
import com.example.core.data.local.SananDatabase
import com.example.core.data.repository.AiAssistantRepository
import com.example.core.data.repository.SananRepository
import com.example.device.ContactWorkflowManager
import com.example.device.DeviceControlManager
import com.example.engine.LocalCommandEngine
import com.example.voice.LocalWakeWordEngine
import com.example.voice.SananTtsEngine
import com.example.voice.WakeWordDetector

/**
 * Manual modular DI container.
 * Future native Android modules (e.g., offline Vosk/TFLite hotword engine, Calendar, Smart Home)
 * plug directly into this container without changing UI screens.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val controller: AssistantController by lazy { AssistantController(appContext, this) }

    val database: SananDatabase by lazy { SananDatabase.getInstance(appContext) }
    val repository: SananRepository by lazy { SananRepository(database.sananDao()) }
    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(appContext) }
    val aiRepository: AiAssistantRepository by lazy { AiAssistantRepository() }

    val deviceControlManager: DeviceControlManager by lazy { DeviceControlManager(appContext) }
    val contactWorkflowManager: ContactWorkflowManager by lazy { ContactWorkflowManager(appContext) }
    val wakeWordDetector: WakeWordDetector by lazy { LocalWakeWordEngine() }
    val ttsEngine: SananTtsEngine by lazy { SananTtsEngine(appContext) }
    val localCommandEngine: LocalCommandEngine by lazy {
        LocalCommandEngine(deviceControlManager, contactWorkflowManager)
    }
}
