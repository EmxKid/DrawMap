package com.example.drawmap

import android.app.Application
import com.example.drawmap.di.ServiceLocator
import org.osmdroid.config.Configuration
import org.osmdroid.config.DefaultConfigurationProvider

class DrawMapApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ServiceLocator.initialize(this)
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        val appUserAgent = "DrawMap/$version (Android; $packageName)"
        // MAPNIK requests the normalized agent instead of userAgentValue.
        // Identify our app consistently on every map screen.
        val configuration = object : DefaultConfigurationProvider() {
            override fun getNormalizedUserAgent(): String = appUserAgent
        }
        configuration.load(this, getSharedPreferences("${packageName}_preferences", MODE_PRIVATE))
        configuration.userAgentValue = appUserAgent
        Configuration.setConfigurationProvider(configuration)
    }
}
