package com.ilactakip.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
                // "setup", "today", "manage", "check", "add" ya da düzenlenen ilaç için "edit:<kimlik>".
                // Eksik izin varsa uygulama her açılışta kurulum sayfalarıyla başlar.
                var screen by rememberSaveable {
                    mutableStateOf(if (Health.problems(this).isEmpty() && Health.tested(this)) "today" else "setup")
                }
                when {
                    screen == "today" -> TodayScreen(resumed.intValue) { screen = it }
                    screen == "setup" -> SetupScreen(resumed.intValue) { screen = "today" }
                    screen == "check" -> CheckScreen(resumed.intValue, { screen = "setup" }) { screen = "manage" }
                    screen == "manage" -> ManageScreen({ screen = "edit:$it" }, { screen = "check" }) { screen = "today" }
                    screen == "add" -> EditFlow(null) { screen = "today" }
                    else -> key(screen) { EditFlow(screen.removePrefix("edit:")) { screen = "manage" } }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Log.add(this, "Uygulama açıldı")
        Health.noticeMissed(this)
        Alarms.arm(this)
        resumed.intValue++
        window.decorView.postDelayed({ keepAlarms() }, 15_000)
    }

    // Telefon uygulamayı az önce durdurduysa alarmları birkaç saniye gecikmeyle silebiliyor; bu yüzden yeniden kurulur.
    private fun keepAlarms() {
        Alarms.arm(this)
        WatchJob.schedule(this)
    }

    override fun onStop() {
        super.onStop()
        keepAlarms()
    }
}

private val PagePadding = PaddingValues(20.dp, 12.dp)

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().background(Ground).safeDrawingPadding().padding(PagePadding),
    Arrangement.spacedBy(14.dp), content = content
)

@Composable
private fun Title(text: String) = Text(text, fontSize = big(34), fontWeight = FontWeight.ExtraBold, color = Navy)

@Composable
private fun BackRow(note: String = "", back: () -> Unit) {
    BackHandler(onBack = back)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        TextButton(back, Modifier.heightIn(min = 52.dp), contentPadding = PaddingValues(0.dp, 0.dp, 24.dp, 0.dp)) {
            Text("‹ Geri", fontSize = big(24), fontWeight = FontWeight.SemiBold, color = Blue)
        }
        Text(note, fontSize = big(22), fontWeight = FontWeight.SemiBold, color = Muted)
    }
}

@Composable
private fun TodayScreen(resumed: Int, go: (String) -> Unit) {
    val c = LocalContext.current
    val store = Store.get(c)
    val zone = ZoneId.systemDefault()
    var now by remember(resumed) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(resumed) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val problem = remember(resumed, now) { Health.problems(c).firstOrNull() }
    var missed by remember(resumed) { mutableStateOf(Health.missedAt(c)) }
    val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

    Page {
        Column {
            Text(date.format(DateTimeFormatter.ofPattern("d MMMM EEEE", Locale.forLanguageTag("tr"))),
                fontSize = big(20), color = Muted)
            Title("Bugünün ilaçları")
        }
        ScrollArea {
            missed?.let { at ->
                Card(BorderStroke(3.dp, Rust)) {
                    Text("${moment(at)} hatırlatması çalmadı.", fontSize = big(22), fontWeight = FontWeight.SemiBold, color = Rust)
                    BigButton(if (problem != null) "Telefon ayarını düzelt" else "Tamam", big(24), 60.dp, Rust, Color.White) {
                        Health.forgetMissed(c)
                        missed = null
                        if (problem != null) go("setup")
                    }
                }
            }
            if (problem != null && missed == null) Card(BorderStroke(3.dp, Rust)) {
                Text("Eksik ayar var: ${problem.title}. Alarm çalmayabilir.", fontSize = big(22),
                    fontWeight = FontWeight.SemiBold, color = Rust)
                BigButton("Düzelt", big(24), 60.dp, Rust, Color.White) { go("setup") }
            }
            key(store.version.intValue) {
                val doses = Engine.doses(store.medicines, date, zone)
                if (doses.isEmpty()) Text("Henüz ilaç yok. Aşağıdaki düğmeyle ilk ilacı ekleyin.",
                    fontSize = 24.sp, color = Muted)
                // Şimdi içilecek ilaç hep en üstte durur.
                doses.sortedBy { if (isCurrent(it, it.key in store.taken, now)) 0 else 1 }
                    .forEach { d -> DoseCard(d, d.key in store.taken, now) { Alarms.setTaken(c, d, it) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("+ İlaç ekle", big(22), 72.dp, Navy, Color.White, Modifier.weight(1f)) { go("add") }
            if (store.version.intValue >= 0 && store.medicines.isNotEmpty())
                BigButton("Düzenle / Sil", big(22), 72.dp, Color.White, Navy, Modifier.weight(1f),
                    border = BorderStroke(2.dp, Navy)) { go("manage") }
        }
    }
}

private fun isCurrent(d: Dose, taken: Boolean, now: Long) = !taken && d.started && now in d.at until d.until

@Composable
private fun Card(border: BorderStroke, content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Color.White, border = border) {
        Column(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), content = content)
    }

@Composable
private fun DoseCard(d: Dose, taken: Boolean, now: Long, setTaken: (Boolean) -> Unit) {
    val current = isCurrent(d, taken, now)
    // Bir saat öncesinden itibaren "Aldım" denebilir; geçmiş dozlar sonradan işaretlenebilir.
    val canTake = !taken && d.started && now >= d.at - Engine.EARLY
    val (status, color) = when {
        taken -> "Alındı" to Green
        !d.started -> "Yarın başlayacak" to Muted
        current -> "Şimdi içilecek" to Rust
        now > d.at -> "Alınmadı" to Rust
        else -> "Bekliyor" to Muted
    }
    Card(if (current) BorderStroke(4.dp, Blue) else BorderStroke(2.dp, Line)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Photo(d.medicine.photo, d.medicine.name, if (current) 100.dp else 72.dp)
            Column(Modifier.weight(1f)) {
                Text(clock(d.minute), fontSize = big(if (current) 34 else 28), fontWeight = FontWeight.ExtraBold, color = Navy)
                Text(d.medicine.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Navy)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (taken) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = Green)
                    Text(status, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = color)
                }
            }
            if (taken) TextButton({ setTaken(false) }, Modifier.heightIn(min = 56.dp)) {
                Text("Geri al", fontSize = big(20), fontWeight = FontWeight.SemiBold, color = Blue)
            }
        }
        if (canTake) BigButton("Aldım", big(28), 68.dp, Blue, Color.White, icon = R.drawable.ic_check) { setTaken(true) }
    }
}

/** İlaçları düzenleme ve silme. Günlük ekran sade kalsın diye ayrı bir sayfadır. */
@Composable
private fun ManageScreen(edit: (String) -> Unit, check: () -> Unit, close: () -> Unit) {
    val store = Store.get(LocalContext.current)
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    Page {
        BackRow(back = close)
        Title("Düzenle / Sil")
        ScrollArea {
            key(store.version.intValue) {
                if (store.medicines.isEmpty()) Text("Kayıtlı ilaç kalmadı.", fontSize = 24.sp, color = Muted)
                store.medicines.forEach { m ->
                    Card(BorderStroke(2.dp, Line)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Photo(m.photo, m.name, 72.dp)
                            Column {
                                Text(m.name, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Navy)
                                Text(hours(m.times.map { it.minute }), fontSize = 20.sp, color = Muted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            BigButton("Düzenle", big(22), 56.dp, Blue, Color.White, Modifier.weight(1f)) { edit(m.id) }
                            BigButton("Sil", big(22), 56.dp, Color.White, Rust, Modifier.weight(1f),
                                border = BorderStroke(2.dp, Rust)) { deleting = m.id }
                        }
                    }
                }
            }
        }
        BigButton("Alarm kontrolü", big(24), 64.dp, Color.White, Navy, border = BorderStroke(2.dp, Navy), onClick = check)
    }
    store.medicines.find { it.id == deleting }?.let { m -> DeleteDialog(m) { deleting = null } }
}

/**
 * İlk açılışta ve bir izin eksildiğinde: her sayfada tek izin, tek büyük düğme. Kullanıcı ayardan dönünce
 * izin verilmişse sonraki sayfaya kendiliğinden geçer. En sonda alarm denenir.
 */
@Composable
private fun SetupScreen(resumed: Int, close: () -> Unit) {
    val c = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var skipped by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var opened by rememberSaveable { mutableStateOf("") }
    var warned by rememberSaveable { mutableStateOf("") }
    var testing by rememberSaveable { mutableStateOf(false) }
    val all = remember(resumed, refresh) { Health.problems(c) }
    val left = all.filter { it.id !in skipped }
    val problem = left.firstOrNull()
    var total by rememberSaveable { mutableIntStateOf(left.size) }
    total = maxOf(total, left.size)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // Telefon soruyu artık göstermiyorsa ayar sayfası açılır.
        if (!ok && !(c as ComponentActivity).shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
            Health.problems(c).find { it.id == "bildirim" }?.fix?.invoke(c)
        refresh++
    }
    BackHandler { close() }

    @Composable
    fun later(onClick: () -> Unit) = TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text("Sonra", fontSize = big(22), fontWeight = FontWeight.SemiBold, color = Muted)
    }

    Page {
        if (problem != null) {
            Text(if (warned == problem.id) "Hâlâ kapalı görünüyor" else "İzinler  ${total - left.size + 1} / $total",
                fontSize = big(22), fontWeight = FontWeight.SemiBold, color = if (warned == problem.id) Rust else Muted)
            Title(problem.title)
            ScrollArea {
                Text(problem.text, fontSize = big(26), lineHeight = big(34), color = Navy)
                if (problem.id == "otomatik") ExampleRow()
            }
            val again = problem.confirm && opened == problem.id
            if (again) BigButton("Yaptım", big(28), 72.dp, Blue, Color.White, icon = R.drawable.ic_check) {
                if (!Health.confirm(c, problem, warned == problem.id)) warned = problem.id
                testing = false
                refresh++
            }
            BigButton(problem.button, big(28), 72.dp, if (again) Color.White else Blue, if (again) Blue else Color.White,
                border = if (again) BorderStroke(2.dp, Blue) else null) {
                opened = problem.id
                Log.add(c, "İzin istendi: ${problem.id}")
                if (problem.id == "bildirim" && Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(c).areNotificationsEnabled())
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else problem.fix(c)
            }
            later { skipped = ArrayList(skipped + problem.id) }
        } else {
            Title("Alarmı deneyelim")
            ScrollArea {
                Text(if (testing) "Alarm bir dakika sonra çalacak. Şimdi telefonun ekranını kapatıp bekleyin."
                    else "Düğmeye basın, sonra telefonun ekranını kapatıp bir dakika bekleyin. Ses duymalı ve ekranın " +
                        "kendiliğinden açıldığını görmelisiniz.", fontSize = big(26), lineHeight = big(34), color = Navy)
                if (all.isNotEmpty()) Text("Verilmeyen izinler var, alarm çalmayabilir.", fontSize = big(24),
                    lineHeight = big(30), fontWeight = FontWeight.SemiBold, color = Rust)
            }
            BigButton("Alarmı dene", big(28), 72.dp, if (testing) Color.White else Blue, if (testing) Blue else Color.White,
                border = if (testing) BorderStroke(2.dp, Blue) else null) { Alarms.startTest(c); testing = true }
            if (Health.tested(c)) BigButton("Bitti", big(28), 72.dp, Blue, Color.White, onClick = close) else later(close)
        }
    }
}

/** Telefonun listesinde aranacak satırın resmi: simge, ad ve açık düğme. Dokunulmaz. */
@Composable
private fun ExampleRow() = Card(BorderStroke(2.dp, Line)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(Blue, RoundedCornerShape(12.dp)), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_pill), null, Modifier.size(28.dp), Color.White)
        }
        Text("İlaç Takip", Modifier.weight(1f), fontSize = big(24), fontWeight = FontWeight.SemiBold, color = Navy)
        Box(Modifier.size(60.dp, 34.dp).background(Blue, RoundedCornerShape(17.dp)).padding(4.dp), Alignment.CenterEnd) {
            Box(Modifier.size(26.dp).background(Color.White, RoundedCornerShape(13.dp)))
        }
    }
}

/** Yakını için: sıradaki alarm, eksik ayar, deneme ve sorun kaydını gönderme. */
@Composable
private fun CheckScreen(resumed: Int, setup: () -> Unit, close: () -> Unit) {
    val c = LocalContext.current
    val problems = remember(resumed) { Health.problems(c) }
    val next = remember(resumed) { Alarms.next(c) }
    Page {
        BackRow(back = close)
        Title("Alarm kontrolü")
        ScrollArea {
            Text("Sıradaki alarm: ${next?.let(::moment) ?: "yok"}", fontSize = big(24), fontWeight = FontWeight.SemiBold, color = Navy)
            Text(if (problems.isEmpty()) "Bilinen eksik ayar yok." else "Eksik: " + problems.joinToString { it.title },
                fontSize = big(22), lineHeight = big(28), color = if (problems.isEmpty()) Green else Rust)
        }
        BigButton("İzinler ve deneme", big(24), 72.dp, Blue, Color.White) {
            // Telefonun bildirmediği ayarlar da yeniden gösterilsin.
            Health.forgetConfirmations(c)
            setup()
        }
        BigButton("Alarm kaydını gönder", big(24), 64.dp, Color.White, Navy, border = BorderStroke(2.dp, Navy)) {
            c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, Health.report(c)), "Alarm kaydını gönder"))
        }
    }
}

private fun hours(times: List<Int>) = times.sorted().joinToString("  ") { clock(it) }

private val Presets = listOf(8 * 60 to "Sabah", 13 * 60 to "Öğle", 20 * 60 to "Akşam", 22 * 60 to "Gece")

/**
 * Her sayfada tek soru. Yeni ilaçta ad, fotoğraf ve saat sırayla sorulur; düzenlerken önce menü açılır
 * ve yalnızca seçilen bilgi değişir.
 */
@Composable
private fun EditFlow(id: String?, close: () -> Unit) {
    val c = LocalContext.current
    val store = Store.get(c)
    val adding = id == null
    val old = store.version.intValue.let { store.medicines.find { it.id == id } }
    var step by rememberSaveable { mutableStateOf(if (adding) "name" else "menu") }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var photo by rememberSaveable { mutableStateOf(old?.photo) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var times by rememberSaveable { mutableStateOf(ArrayList(old?.times?.map { it.minute } ?: emptyList())) }
    var hour by rememberSaveable { mutableIntStateOf(9) }
    var minute by rememberSaveable { mutableIntStateOf(0) }

    fun discardPhoto() { photo?.takeIf { it != old?.photo }?.let { File(store.photoDir, it).delete() } }
    fun toggle(m: Int) { times = ArrayList((if (m in times) times - m else times + m).sorted()) }
    fun say(text: String) = Toast.makeText(c, text, Toast.LENGTH_LONG).show()
    fun toMenu() {
        discardPhoto()
        name = old?.name ?: ""; photo = old?.photo; times = ArrayList(old?.times?.map { it.minute } ?: emptyList())
        step = "menu"
    }
    fun save() {
        val now = System.currentTimeMillis()
        // Seçilen dakikanın içindeysek o doz bugün de çalsın diye "şimdi" dakikaya yuvarlanır.
        val since = now - now % Engine.MINUTE
        store.save(Medicine(old?.id ?: UUID.randomUUID().toString(), name.trim(), photo,
            times.map { m -> old?.times?.find { it.minute == m } ?: DoseTime(m, since) }))
        Alarms.changed(c)
        if (adding) close() else step = "menu"
    }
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
            say("Bu telefonda kamera uygulaması bulunamadı.")
        }
    }
    val done = if (adding) "Devam" else "Kaydet"

    Page {
        when (step) {
            "menu" -> {
                BackRow(back = close)
                Title("İlacı düzenle")
                ScrollArea {
                    MenuRow("Adı", name) { step = "name" }
                    MenuRow("Saatleri", hours(times)) { step = "times" }
                    MenuRow("Fotoğrafı", if (photo == null) "Yok" else null, photo) { step = "photo" }
                }
                BigButton("Tamam", big(28), 72.dp, Blue, Color.White, onClick = close)
            }
            "name" -> {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                BackRow(if (adding) "1 / 3" else "") { if (adding) close() else toMenu() }
                Title("İlacın adı ne?")
                OutlinedTextField(name, { name = it },
                    Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "İlacın adı" },
                    textStyle = TextStyle(fontSize = 26.sp, color = Navy), singleLine = true, shape = RoundedCornerShape(14.dp),
                    placeholder = { Text("Tansiyon ilacı", fontSize = 24.sp, color = Muted) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Color.White,
                        unfocusedContainerColor = Color.White, unfocusedBorderColor = Muted))
                BigButton(done, big(28), 72.dp, Blue, Color.White) {
                    if (name.isBlank()) say("İlacın adını yazın.") else if (adding) step = "photo" else save()
                }
            }
            "photo" -> {
                BackRow(if (adding) "2 / 3" else "") { if (adding) step = "name" else toMenu() }
                Title("İlacın fotoğrafı")
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    val size = minOf(maxWidth, maxHeight, 340.dp)
                    if (photo != null) Photo(photo, "İlacın fotoğrafı", size)
                    else Icon(painterResource(R.drawable.ic_camera), null, Modifier.size(size / 2), tint = Blue)
                }
                if (photo == null) BigButton("Fotoğraf çek", big(28), 80.dp, Blue, Color.White) { shoot() }
                else BigButton("Yeniden çek", big(24), 64.dp, Color.White, Blue, border = BorderStroke(2.dp, Blue)) { shoot() }
                if (photo != null) BigButton(done, big(28), 72.dp, Blue, Color.White) { if (adding) step = "times" else save() }
                else if (adding) BigButton("Fotoğrafsız devam et", big(22), 60.dp, Color.White, Navy,
                    border = BorderStroke(2.dp, Navy)) { step = "times" }
            }
            "times" -> {
                BackRow(if (adding) "3 / 3" else "") { if (adding) step = "photo" else toMenu() }
                Title("Hangi saatlerde?")
                ScrollArea {
                    val extra = times.filter { t -> Presets.none { it.first == t } }.map { it to "" }
                    (Presets + extra + listOf(-1 to "")).chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { (m, label) ->
                                if (m >= 0) TimeChip(m, label, m in times, Modifier.weight(1f)) { toggle(m) }
                                else BigButton("+ Başka saat", big(20), 72.dp, Tint, Navy, Modifier.weight(1f)) { step = "clock" }
                            }
                            if (pair.size == 1) Column(Modifier.weight(1f)) {}
                        }
                    }
                }
                BigButton("Kaydet", big(28), 72.dp, Blue, Color.White) {
                    if (times.isEmpty()) say("En az bir saat seçin.") else save()
                }
            }
            "clock" -> {
                BackRow { step = "times" }
                Title("Saati ayarlayın")
                Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Wheel("Saat", hour, Modifier.weight(1f), { hour = (hour + 1) % 24 }) { hour = (hour + 23) % 24 }
                    Wheel("Dakika", minute, Modifier.weight(1f), { minute = (minute + 5) % 60 }) { minute = (minute + 55) % 60 }
                }
                BigButton("Bu saati ekle", big(28), 72.dp, Blue, Color.White) {
                    if (hour * 60 + minute !in times) toggle(hour * 60 + minute)
                    step = "times"
                }
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, value: String?, photo: String? = null, onClick: () -> Unit) =
    Surface(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Color.White,
        border = BorderStroke(2.dp, Blue)) {
        Row(Modifier.padding(16.dp, 12.dp).heightIn(min = 60.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = big(20), color = Muted)
                if (value != null) Text(value, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Navy)
                else Photo(photo, "İlacın fotoğrafı", 72.dp)
            }
            Text("Değiştir", fontSize = big(20), fontWeight = FontWeight.SemiBold, color = Blue)
        }
    }

/** Saat ya da dakika: üstte artı, altta eksi. */
@Composable
private fun Wheel(label: String, value: Int, modifier: Modifier, up: () -> Unit, down: () -> Unit) =
    Column(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Text(label, fontSize = big(22), fontWeight = FontWeight.SemiBold, color = Muted)
        BigButton("+", big(36), 72.dp, Tint, Navy, Modifier.semantics { contentDescription = "$label artır" }, onClick = up)
        Text("%02d".format(value), fontSize = big(64), fontWeight = FontWeight.ExtraBold, color = Navy)
        BigButton("−", big(36), 72.dp, Tint, Navy, Modifier.semantics { contentDescription = "$label azalt" }, onClick = down)
    }

/** Yanlışlıkla silmeyi önlemek için sorar; ilacı bütün saatleriyle siler. */
@Composable
private fun DeleteDialog(m: Medicine, close: () -> Unit) {
    val c = LocalContext.current
    AlertDialog(
        onDismissRequest = close,
        title = { Text("${m.name} silinsin mi?", fontSize = big(26), lineHeight = big(32), fontWeight = FontWeight.ExtraBold) },
        text = {
            Text(if (m.times.size > 1) "Bütün saatleri silinir ve artık hatırlatılmaz." else "Bu ilaç artık hatırlatılmaz.",
                fontSize = big(22), lineHeight = big(28))
        },
        confirmButton = {
            TextButton({ Store.get(c).delete(m.id); Alarms.changed(c); close() }, Modifier.heightIn(min = 56.dp)) {
                Text("Evet, sil", fontSize = big(24), fontWeight = FontWeight.ExtraBold, color = Rust)
            }
        },
        dismissButton = {
            TextButton(close, Modifier.heightIn(min = 56.dp)) { Text("Vazgeç", fontSize = big(24), color = Blue) }
        }
    )
}

@Composable
private fun TimeChip(minute: Int, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Button(
    onClick, modifier.heightIn(min = 72.dp).semantics { selected = on }, shape = RoundedCornerShape(14.dp),
    border = BorderStroke(2.dp, Blue), contentPadding = PaddingValues(6.dp),
    colors = ButtonDefaults.buttonColors(containerColor = if (on) Blue else Color.White, contentColor = if (on) Color.White else Navy)
) {
    if (on) Icon(painterResource(R.drawable.ic_check), null, Modifier.padding(end = 6.dp).size(20.dp))
    Text("$label ${clock(minute)}".trim(), fontSize = big(20), fontWeight = FontWeight.SemiBold)
}
