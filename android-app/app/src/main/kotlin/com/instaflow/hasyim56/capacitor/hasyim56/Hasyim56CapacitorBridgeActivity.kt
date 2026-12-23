package com.instaflow.hasyim56.capacitor.hasyim56

import android.os.Bundle
import com.getcapacitor.BridgeActivity

/**
 * Embedded Capacitor v8 host activity registering Hasyim56YtDlpPlugin before Bridge initialization.
 * Preserves native Compose MainActivity as the primary launcher while enabling full Capacitor+Chaquopy bridge.
 */
class Hasyim56CapacitorBridgeActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(Hasyim56YtDlpPlugin::class.java)
        registerPlugin(Hasyim56SubtitlePlugin::class.java)
        registerPlugin(Hasyim56InstaloaderPlugin::class.java)
        super.onCreate(savedInstanceState)
    }
}
