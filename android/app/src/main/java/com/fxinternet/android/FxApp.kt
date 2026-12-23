package com.fxinternet.android

import android.app.Application
import com.fxinternet.android.vpn.FxRuntime

class FxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FxRuntime.init(this)
    }
}
