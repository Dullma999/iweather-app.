package com.skyglass.weather

import android.app.Application

/** Loads the settings that background work needs even when no screen was opened. */
class GlassSkyApp : Application() {
    override fun onCreate() { super.onCreate(); Data.start(this) }
}
