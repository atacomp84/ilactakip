package com.ilactakip.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class AlarmActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(SystemBarStyle.dark(0xFF10243E.toInt()), SystemBarStyle.dark(0xFF10243E.toInt()))
        val store = Store.get(this)
        setContent {
            AppTheme {
                key(store.version.intValue) {
                    val all = Alarms.ringing(this)
                    val dose = all.firstOrNull()
                    if (dose == null) LaunchedEffect(Unit) { finish() } else Column(
                        Modifier.fillMaxSize().background(Navy).safeDrawingPadding().padding(24.dp, 16.dp),
                        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally
                    ) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally
                        ) {
                            Text("İlaç vakti", fontSize = 32.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Text(clock(dose.minute), fontSize = 80.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                            Photo(dose.medicine.photo, dose.medicine.name, 240.dp)
                            Text(dose.medicine.name, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold,
                                color = Color.White, textAlign = TextAlign.Center)
                            if (all.size > 1) Text("Sonra ${all.size - 1} ilaç daha var", fontSize = 24.sp, color = Color.White)
                        }
                        BigButton("Aldım", 40.sp, 100.dp, Yellow, Navy, icon = R.drawable.ic_check) {
                            Alarms.setTaken(this@AlarmActivity, dose, true)
                        }
                        BigButton("10 dakika sonra hatırlat", 22.sp, 64.dp, Navy, Color.White,
                            border = BorderStroke(2.dp, Color.White)) {
                            Alarms.snooze(this@AlarmActivity)
                            finish()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
    }
}
