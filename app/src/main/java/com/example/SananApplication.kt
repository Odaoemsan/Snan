package com.example

import android.app.Application
import com.example.core.AppContainer

/** Holds one container per process, shared by the activity and the background service. */
class SananApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
