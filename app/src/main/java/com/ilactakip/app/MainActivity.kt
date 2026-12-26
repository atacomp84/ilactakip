package com.ilactakip.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    /** Uygulamaya her dönüşte artar; izin uyarıları ve saat yenilenir. */
    private val resumed = mutableIntStateOf(0)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(
            SystemBarStyle.light(0xFFEDF2F7.toInt(), 0xFF10243E.toInt()),
            SystemBarStyle.light(0xFFEDF2F7.toInt(), 0xFF10243E.toInt())
        )
        setContent {
            AppTheme {
                // null: liste, "": yeni ilaç, diğer: düzenlenen ilacın kimliği
                var editing by rememberSaveable { mutableStateOf<String?>(null) }
                val id = editing
                if (id == null) TodayScreen(resumed.intValue) { editing = it }
                else EditScreen(id) { editing = null }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed.intValue++
        Alarms.arm(this)
    }
}

private class Problem(val text: String, val button: String, val fix: (Context) -> Unit)

private fun open(c: Context, action: String, pkg: Boolean) = try {
    c.startActivity(Intent(action).apply { if (pkg) data = Uri.parse("package:${c.packageName}") })
} catch (e: ActivityNotFoundException) {
    c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")))
}

/** Alarmın çalmasını engelleyen ilk telefon ayarı. */
private fun findProblem(c: Context): Problem? {
    val nm = c.getSystemService(NotificationManager::class.java)
    val ringOff = nm.getNotificationChannel(Alarms.CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
    return when {
        !NotificationManagerCompat.from(c).areNotificationsEnabled() || ringOff ->
            Problem("Bildirim izni kapalı. Hatırlatma yapılamaz.", "İzin ver") {
                it.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, it.packageName))
            }
        Build.VERSION.SDK_INT >= 31 && !c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() ->
            Problem("Alarm izni kapalı. Hatırlatma geç gelebilir.", "İzin ver") {
                open(it, Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, true)
            }
        Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent() ->
            Problem("Tam ekran izni kapalı. Alarm ekranı kendiliğinden açılmaz.", "İzin ver") {
                open(it, Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, true)
            }
        c.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0 ->
            Problem("Alarm sesi kapalı. Hatırlatma duyulmaz.", "Sesi aç") {
                open(it, Settings.ACTION_SOUND_SETTINGS, false)
            }
        else -> null
    }
}

@Composable
private fun TodayScreen(resumed: Int, edit: (String) -> Unit) {
    val c = LocalContext.current
    val store = Store.get(c)
    val zone = ZoneId.systemDefault()
    var now by remember(resumed) { mutableLongStateOf(System.currentTimeMillis()) }
    var asked by remember { mutableIntStateOf(0) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(c).areNotificationsEnabled())
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(resumed) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val problem = remember(resumed, asked, now) { findProblem(c) }
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    Column(Modifier.fillMaxSize().background(Ground).safeDrawingPadding().padding(20.dp, 16.dp),
        Arrangement.spacedBy(16.dp)) {
        Column {
            Text(date.format(DateTimeFormatter.ofPattern("d MMMM EEEE", Locale.forLanguageTag("tr"))),
                fontSize = 20.sp, color = Muted)
            Text("Bugünün ilaçları", fontSize = 36.sp, fontWeight = FontWeight.ExtraBold, color = Navy)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            if (problem != null) Surface(shape = RoundedCornerShape(22.dp), color = Color.White,
                border = BorderStroke(3.dp, Rust)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text(problem.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Rust)
                    BigButton(problem.button, 24.sp, 60.dp, Rust, Color.White) { problem.fix(c) }
                }
            }
            key(store.version.intValue) {
                val doses = Engine.doses(store.medicines, date, zone)
                if (doses.isEmpty()) Text("Henüz ilaç yok. Aşağıdaki düğmeyle ilk ilacı ekleyin.",
                    fontSize = 24.sp, color = Muted)
                doses.forEach { d -> DoseRow(d, d.key in store.taken, now, { edit(d.medicine.id) }, { deleting = d.medicine.id }) { Alarms.setTaken(c, d, it) } }
            }
        }
        BigButton("+  İlaç ekle", 26.sp, 72.dp, Navy, Color.White) { edit("") }
    }
    store.medicines.find { it.id == deleting }?.let { m -> DeleteDialog(m, { deleting = null }) { deleting = null } }
}

@Composable
private fun DoseRow(d: Dose, taken: Boolean, now: Long, edit: () -> Unit, delete: () -> Unit, setTaken: (Boolean) -> Unit) {
    val late = now - d.at
    val current = !taken && d.started && now in d.at until d.until
    // Bir saat öncesinden itibaren "Aldım" denebilir; geçmiş dozlar sonradan işaretlenebilir.
    val canTake = !taken && d.started && late >= -Engine.EARLY
    val (status, color) = when {
        taken -> "Alındı" to Green
        !d.started -> "Yarın başlayacak" to Muted
        current -> "Şimdi içilecek" to Rust
        late > 0 -> "Alınmadı" to Rust
        else -> "Bekliyor" to Muted
    }
    Surface(shape = RoundedCornerShape(22.dp), color = Color.White,
        border = if (current) BorderStroke(4.dp, Blue) else BorderStroke(2.dp, Line)) {
        Column(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Düzenle", onClick = edit),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Photo(d.medicine.photo, d.medicine.name, 100.dp)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(clock(d.minute), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Navy)
                    Text(d.medicine.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Navy)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (taken) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = Green)
                        Text(status, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = color)
                    }
                }
            }
            if (canTake) BigButton("Aldım", 28.sp, 68.dp, Blue, Color.White, icon = R.drawable.ic_check) { setTaken(true) }
            if (taken) TextButton({ setTaken(false) }, Modifier.heightIn(min = 48.dp)) {
                Text("Yanlış bastım, geri al", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Blue)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextButton(edit, Modifier.heightIn(min = 48.dp)) {
                    Text("Düzenle", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Blue)
                }
                TextButton(delete, Modifier.heightIn(min = 48.dp)) {
                    Text("Sil", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Rust)
                }
            }
        }
    }
}

private val Presets = listOf(8 * 60 to "Sabah", 13 * 60 to "Öğle", 20 * 60 to "Akşam", 22 * 60 to "Gece")

@Composable
private fun EditScreen(id: String, close: () -> Unit) {
    val c = LocalContext.current
    val store = Store.get(c)
    val old = remember(id) { store.medicines.find { it.id == id } }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var photo by rememberSaveable { mutableStateOf(old?.photo) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var times by rememberSaveable { mutableStateOf(ArrayList(old?.times?.map { it.minute } ?: emptyList())) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    fun discardPhoto() { photo?.takeIf { it != old?.photo }?.let { File(store.photoDir, it).delete() } }
    fun cancel() { discardPhoto(); close() }
    fun toggle(m: Int) { times = ArrayList((if (m in times) times - m else times + m).sorted()) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        pending?.let { p ->
            val f = File(store.photoDir, p)
            if (ok && shrinkPhoto(f)) { discardPhoto(); photo = p } else f.delete()
        }
        pending = null
    }
    fun shoot() {
        val f = File(store.photoDir, "${UUID.randomUUID()}.jpg")
        pending = f.name
        try {
            camera.launch(FileProvider.getUriForFile(c, "${c.packageName}.files", f))
        } catch (e: ActivityNotFoundException) {
            pending = null
            Toast.makeText(c, "Bu telefonda kamera uygulaması bulunamadı.", Toast.LENGTH_LONG).show()
        }
    }
    fun save() {
        val problem = when {
            name.isBlank() -> "İlacın adını yazın."
            times.isEmpty() -> "En az bir saat seçin."
            else -> null
        }
        if (problem != null) { Toast.makeText(c, problem, Toast.LENGTH_LONG).show(); return }
        val now = System.currentTimeMillis()
        // Seçilen dakikanın içindeysek o doz bugün de çalsın diye "şimdi" dakikaya yuvarlanır.
        val since = now - now % Engine.MINUTE
        store.save(Medicine(old?.id ?: UUID.randomUUID().toString(), name.trim(), photo,
            times.map { m -> old?.times?.find { it.minute == m } ?: DoseTime(m, since) }))
        Alarms.changed(c)
        close()
    }
    BackHandler { cancel() }

    Column(Modifier.fillMaxSize().background(Ground).safeDrawingPadding().padding(20.dp, 8.dp),
        Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
            TextButton({ cancel() }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
                Text("‹ Geri", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Blue)
            }
            Text(if (old == null) "İlaç ekle" else "İlacı düzenle", fontSize = 36.sp,
                fontWeight = FontWeight.ExtraBold, color = Navy)
            Surface({ shoot() }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Tint,
                border = BorderStroke(3.dp, Blue)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                    if (photo != null) Photo(photo, "İlacın fotoğrafı", 180.dp)
                    else Icon(painterResource(R.drawable.ic_camera), null, Modifier.size(64.dp), tint = Blue)
                    Text(if (photo == null) "Fotoğraf çek" else "Yeniden çek", fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold, color = Navy)
                }
            }
            Text("İlacın adı", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Navy)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().semantics { contentDescription = "İlacın adı" },
                textStyle = TextStyle(fontSize = 24.sp, color = Navy), singleLine = true, shape = RoundedCornerShape(14.dp),
                placeholder = { Text("Örnek: Tansiyon ilacı", fontSize = 22.sp, color = Muted) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White, unfocusedBorderColor = Muted))
            Text("Hangi saatlerde?", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Navy)
            val extra = times.filter { t -> Presets.none { it.first == t } }.map { it to "" }
            (Presets + extra).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (m, label) -> TimeChip(m, label, m in times, Modifier.weight(1f)) { toggle(m) } }
                    if (pair.size == 1) Column(Modifier.weight(1f)) {}
                }
            }
            TextButton({
                TimePickerDialog(c, { _, h, m -> if (h * 60 + m !in times) toggle(h * 60 + m) }, 9, 0, true).show()
            }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("+ Başka saat", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Blue)
            }
            if (old != null) TextButton({ confirmDelete = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("İlacı sil", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Rust)
            }
        }
        BigButton("Kaydet", 28.sp, 72.dp, Blue, Color.White) { save() }
    }
    if (confirmDelete && old != null) DeleteDialog(old, { confirmDelete = false }) { discardPhoto(); close() }
}

/** Yanlışlıkla silmeyi önlemek için sorar; ilacı bütün saatleriyle siler. */
@Composable
private fun DeleteDialog(m: Medicine, cancel: () -> Unit, deleted: () -> Unit) {
    val c = LocalContext.current
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("${m.name} silinsin mi?", fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold) },
        text = {
            Text(if (m.times.size > 1) "Bütün saatleri silinir ve artık hatırlatılmaz." else "Bu ilaç artık hatırlatılmaz.",
                fontSize = 22.sp, lineHeight = 28.sp)
        },
        confirmButton = {
            TextButton({ Store.get(c).delete(m.id); Alarms.changed(c); deleted() }, Modifier.heightIn(min = 56.dp)) {
                Text("Evet, sil", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Rust)
            }
        },
        dismissButton = {
            TextButton(cancel, Modifier.heightIn(min = 56.dp)) { Text("Vazgeç", fontSize = 24.sp, color = Blue) }
        }
    )
}

@Composable
private fun TimeChip(minute: Int, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Button(
    onClick, modifier.heightIn(min = 68.dp).semantics { selected = on }, shape = RoundedCornerShape(14.dp),
    border = BorderStroke(2.dp, Blue), contentPadding = PaddingValues(6.dp),
    colors = ButtonDefaults.buttonColors(containerColor = if (on) Blue else Color.White, contentColor = if (on) Color.White else Navy)
) {
    if (on) Icon(painterResource(R.drawable.ic_check), null, Modifier.padding(end = 6.dp).size(20.dp))
    Text("$label ${clock(minute)}".trim(), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
}
