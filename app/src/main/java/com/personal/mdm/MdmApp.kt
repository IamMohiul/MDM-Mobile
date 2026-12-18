package com.personal.mdm

import android.app.Application
import android.webkit.WebSettings
import com.personal.mdm.browser.AdBlock
import com.personal.mdm.browser.History
import com.personal.mdm.data.Store
import com.personal.mdm.engine.Engine
import com.personal.mdm.engine.Http
import com.personal.mdm.engine.Notifier

class MdmApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Notifier.channels(this)
        Engine.init(this)
        AdBlock.init(this)
        History.init(this)
        // Direct links use the same browser identity as the in-app browser.
        runCatching { Http.defaultUserAgent = WebSettings.getDefaultUserAgent(this) }
    }
}
