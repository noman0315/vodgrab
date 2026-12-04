package com.you.vodgrab

import android.app.Application
import com.you.vodgrab.ads.AdManager
import com.you.vodgrab.engine.Engine

class VodGrabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Engine.init(this)
        AdManager.init(this)
    }
}
