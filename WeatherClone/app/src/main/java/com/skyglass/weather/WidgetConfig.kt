package com.skyglass.weather

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        val widgetId = intent.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val prefs = Data.prefs(this)
        val cities = (prefs.getString("cities_ordered", null)?.split("\n")?.filter { it.isNotBlank() }
            ?.mapNotNull { val a = it.split("|"); if (a.size == 3) runCatching { Place(a[0], a[1].toDouble(), a[2].toDouble()) }.getOrNull() else null }
            ?: emptyList()).distinctBy { "${it.lat},${it.lon}" }
        val current = Data.place(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var style by remember { mutableStateOf(prefs.getString("widget_style", "glass") ?: "glass") }
                val existing = prefs.getString("widget_city_$widgetId", null)
                var chosenGps by remember { mutableStateOf(existing == null || existing == "__GPS__") }
                var chosen by remember { mutableStateOf<Place?>(null) }
                Column(
                    Modifier.fillMaxSize().background(Color(0xFF141B33)).systemBarsPadding()
                        .verticalScroll(rememberScrollState()).padding(16.dp)
                ) {
                    Text("Widget settings", color = Color.White, fontSize = 22.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("City for this widget", color = Color.White.copy(alpha = .8f), fontSize = 15.sp)
                    // My Location first: widget follows GPS as Prem drives.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = chosenGps, onClick = { chosenGps = true; chosen = null })
                        Text("⌖ My Location (follows GPS)", color = Color.White, fontSize = 16.sp)
                    }
                    for (p in cities) Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = !chosenGps && chosen?.lat == p.lat && chosen?.lon == p.lon,
                            onClick = { chosenGps = false; chosen = p })
                        Text(p.name, color = Color.White, fontSize = 16.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Style (all widgets)", color = Color.White.copy(alpha = .8f), fontSize = 15.sp)
                    for ((key, label) in listOf("glass" to "Glass (translucent)", "transparent" to "Transparent", "solid" to "Solid blue")) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = style == key, onClick = { style = key })
                            Text(label, color = Color.White, fontSize = 16.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        val edit = prefs.edit().putString("widget_style", style)
                        val p = chosen
                        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                            if (chosenGps) edit.putString("widget_city_$widgetId", "__GPS__")
                            else if (p != null) edit.putString("widget_city_$widgetId", "${p.name}|${p.lat}|${p.lon}")
                        }
                        edit.apply()
                        WeatherWidget.renderAll(this@WidgetConfigActivity)
                        setResult(Activity.RESULT_OK,
                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                        finish()
                    }, modifier = Modifier.fillMaxWidth()) { Text("Add widget") }
                }
            }
        }
    }
}
