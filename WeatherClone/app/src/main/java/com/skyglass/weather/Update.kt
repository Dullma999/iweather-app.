package com.skyglass.weather

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability

/** This many versions behind, the app has to be updated. */
private const val TOO_OLD = 4

private fun openStore(c: Context) {
    val page = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${c.packageName}")).setPackage("com.android.vending")
    runCatching { c.startActivity(page) }.onFailure { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${c.packageName}"))) } }
}

/** Offers a newer version. Play says which one this phone can really get; without Play or a connection nothing is asked. [free] is false while another question is open. */
@Composable
fun UpdateQuestion(quarter: Long, free: Boolean, play: AppUpdateManager = LocalContext.current.let { c -> remember { AppUpdateManagerFactory.create(c) } }) {
    val c = LocalContext.current; val memory = remember { c.getSharedPreferences("asked", 0) }
    var newest by remember { mutableIntStateOf(0) }; var skipped by remember { mutableIntStateOf(memory.getInt("update", 0)) }
    LaunchedEffect(quarter) { play.appUpdateInfo.addOnSuccessListener { newest = if (it.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) it.availableVersionCode() else 0 } }
    val must = newest - BuildConfig.VERSION_CODE >= TOO_OLD
    if (!free || newest <= BuildConfig.VERSION_CODE || newest == skipped && !must) return
    fun skip() { skipped = newest; memory.edit().putInt("update", newest).apply() }
    AlertDialog({ if (!must) skip() }, { TextButton({ openStore(c) }) { Text("Update") } },
        dismissButton = { TextButton({ if (must) c.activity()?.finishAffinity() else skip() }) { Text(if (must) "Exit" else "Skip") } },
        title = { Text(if (must) "Please update the app" else "New version available") },
        text = { Text(if (must) "This version is too old. Update GlassSky Weather in the Play Store to go on." else "A new version of GlassSky Weather is ready in the Play Store.") })
}
