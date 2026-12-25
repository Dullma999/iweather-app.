package com.skyglass.weather

/** Loads settings that background work needs even when no screen was opened. */
class GlassSkyApp:android.app.Application(){
 override fun onCreate(){super.onCreate();Data.moveCache(this);Data.loadModel(this)}
}
