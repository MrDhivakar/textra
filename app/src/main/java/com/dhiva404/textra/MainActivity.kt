package com.dhiva404.textra

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.dhiva404.textra.ui.TextraRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val app = application as TextraApp
        app.ads.mappingActive = { app.runtime.running.value }
        app.ads.init(this)           // consent first, then the Mobile Ads SDK
        setContent { TextraRoot() }
    }

    override fun onResume() {
        super.onResume()
        (application as TextraApp).billing.start() // re-checks purchases (restores / detects expiry)
    }
}
