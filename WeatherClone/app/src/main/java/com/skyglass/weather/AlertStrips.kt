package com.skyglass.weather

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One home-screen alert. [rank] 0 is the most serious. */
data class AlertStrip(val id: String, val rank: Int, val title: String, val line: String, val detail: String, val tint: Color)

private const val SHOWN = 4

@Composable
fun AlertStrips(strips: List<AlertStrip>, cityKey: String) {
    var all by remember(cityKey) { mutableStateOf(false) }
    val extra = strips.size - SHOWN
    for (a in if (all) strips else strips.take(SHOWN)) key(cityKey, a.id) { Strip(a) }
    if (extra > 0) Text(
        if (all) "Show fewer" else "+$extra more alert" + (if (extra == 1) "" else "s"),
        color = Color.White.copy(alpha = .9f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { all = !all }.padding(horizontal = 12.dp, vertical = 10.dp)
    )
}

@Composable
private fun Strip(a: AlertStrip) {
    var open by remember { mutableStateOf(false) }
    val lines = if (open) Int.MAX_VALUE else 1
    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp))
            .background(a.tint.copy(alpha = .94f)).clickable { open = !open }.animateContentSize(spring(dampingRatio = .9f, stiffness = 420f))
            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("⚠︎ " + a.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp,
                    letterSpacing = 0.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
                Text(a.line, color = Color.White.copy(alpha = .88f), fontSize = 12.sp, lineHeight = 16.sp,
                    letterSpacing = 0.sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
            Text(if (open) "▾" else "▸", color = Color.White.copy(alpha = .85f), fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
        }
        if (open && a.detail.isNotBlank()) Text(a.detail, color = Color.White.copy(alpha = .94f), fontSize = 13.sp, lineHeight = 18.sp,
            letterSpacing = 0.sp, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
    }
}
