package com.ilactakip.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class AlarmActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(SystemBarStyle.dark(0xFF10243E.toInt()), SystemBarStyle.dark(0xFF10243E.toInt()))
        val store = Store.get(this)
        Log.add(this, "Alarm ekranı açıldı")
        // Alarm çaldığı sürece ekran sönmesin.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.postDelayed({ window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }, Alarms.RING_FOR)
        setContent {
            AppTheme {
                key(store.version.intValue) {
                    val all = Alarms.ringing(this)
                    val dose = all.firstOrNull()
                    // Deneme çalarken bekleyen gerçek ilaç gösterilmez; yanlışlıkla "Aldım" denmesin.
                    if (Health.testRinging(this)) TestAlarm()
                    else if (dose == null) LaunchedEffect(Unit) { finish() } else Column(
                        Modifier.fillMaxSize().background(Navy).safeDrawingPadding().padding(24.dp, 16.dp),
                        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally
                    ) {
                        Text("İlaç vakti", fontSize = big(30), fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(clock(dose.minute), fontSize = big(76), fontWeight = FontWeight.ExtraBold, color = Color.White)
                        // Fotoğraf kalan yeri doldurur; küçük ekranda küçülür, düğmeler hep görünür.
                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                            Photo(dose.medicine.photo, dose.medicine.name, minOf(maxWidth, maxHeight, 300.dp))
                        }
                        Text(dose.medicine.name, fontSize = big(if (dose.medicine.name.length > 16) 28 else 38),
                            fontWeight = FontWeight.ExtraBold, color = Color.White, textAlign = TextAlign.Center)
                        if (all.size > 1) Text("Sonra ${all.size - 1} ilaç daha var", fontSize = big(24), color = Color.White)
                        BigButton("Aldım", big(40), 100.dp, Yellow, Navy, icon = R.drawable.ic_check) {
                            Alarms.setTaken(this@AlarmActivity, dose, true)
                        }
                        BigButton("10 dakika sonra hatırlat", big(22), 64.dp, Navy, Color.White,
                            border = BorderStroke(2.dp, Color.White)) {
                            Alarms.snooze(this@AlarmActivity)
                            finish()
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) Health.screenOpened(this)
    }

    @Composable
    private fun TestAlarm() = Column(
        Modifier.fillMaxSize().background(Navy).safeDrawingPadding().padding(24.dp, 16.dp),
        Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally
    ) {
        Text("Deneme alarmı", fontSize = big(38), fontWeight = FontWeight.ExtraBold, color = Color.White, textAlign = TextAlign.Center)
        Text("Bu ekran kendiliğinden açıldıysa ve ses duyduysanız alarm çalışıyor.", fontSize = big(26),
            color = Color.White, textAlign = TextAlign.Center, lineHeight = big(34))
        BigButton("Duydum", big(40), 100.dp, Yellow, Navy, icon = R.drawable.ic_check) {
            Alarms.finishTest(this@AlarmActivity)
            finish()
        }
    }
}
