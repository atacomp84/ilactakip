package com.ilactakip.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.launch
import java.io.File

val Navy = Color(0xFF10243E)
val Blue = Color(0xFF0B4FA8)
val Ground = Color(0xFFEDF2F7)
val Muted = Color(0xFF42566D)
val Line = Color(0xFFC3CFDC)
val Tint = Color(0xFFD5E3F2)
val Yellow = Color(0xFFFFD24A)
val Green = Color(0xFF1D5B3A)
val Rust = Color(0xFFA8380A)

// Değişken yazı tipi bazı telefonlarda kalın çizilmediği için her kalınlık ayrı dosyadır.
private val Family = FontFamily(
    Font(R.font.atkinson_400, FontWeight(400)), Font(R.font.atkinson_600, FontWeight(600)),
    Font(R.font.atkinson_800, FontWeight(800))
)

/** Zaten çok büyük olan yazılar telefonun yazı ayarıyla daha da büyüyüp ekranı taşırmasın. */
@Composable
fun big(size: Int): TextUnit = with(LocalDensity.current) { size.dp.toSp() }

/**
 * İçerik sığdığında kaydırma yoktur. Sığmazsa altta, dokununca aşağı inen sarı bir düğme çıkar;
 * böylece aşağıda bir şey kaldığı her zaman görünür.
 */
@Composable
fun ColumnScope.ScrollArea(content: @Composable ColumnScope.() -> Unit) {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Düğme içeriğin üstüne biner: yer kaplasaydı, sığan bir sayfayı kendisi taşırabilirdi.
    Box(Modifier.weight(1f)) {
        Column(Modifier.fillMaxSize().verticalScroll(state), Arrangement.spacedBy(12.dp), content = content)
        if (state.canScrollForward) BigButton("Aşağıda devamı var  ↓", big(22), 56.dp, Yellow, Navy,
            Modifier.align(Alignment.BottomCenter)) {
            scope.launch { state.animateScrollBy(state.viewportSize * 0.7f) }
        }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val base = TextStyle(fontFamily = Family, lineHeight = 1.2.em)
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Blue, background = Ground, surface = Color.White, onSurface = Navy),
        typography = Typography(bodyLarge = base, bodyMedium = base, labelLarge = base, headlineSmall = base),
        content = content
    )
}

@Composable
fun BigButton(
    text: String, size: TextUnit, height: Dp, bg: Color, fg: Color, modifier: Modifier = Modifier,
    icon: Int? = null, border: BorderStroke? = null, onClick: () -> Unit
) = Button(
    onClick, modifier.fillMaxWidth().heightIn(min = height), shape = RoundedCornerShape(18.dp), border = border,
    colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg),
    contentPadding = PaddingValues(12.dp)
) {
    if (icon != null) {
        Icon(painterResource(icon), null, Modifier.size((size.value * 1.05f).dp))
        Spacer(Modifier.width(12.dp))
    }
    Text(text, fontSize = size, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
}

@Composable
fun Photo(name: String?, description: String, size: Dp) {
    val dir = Store.get(LocalContext.current).photoDir
    val bmp = remember(name) { name?.let { BitmapFactory.decodeFile(File(dir, it).path)?.asImageBitmap() } }
    Box(Modifier.size(size).clip(RoundedCornerShape(16.dp)).background(Tint), Alignment.Center) {
        if (bmp != null) Image(bmp, description, Modifier.size(size), contentScale = ContentScale.Crop)
        else Icon(painterResource(R.drawable.ic_pill), null, Modifier.size(size / 2), tint = Blue)
    }
}

/** Kameradan gelen büyük fotoğrafı döndürüp küçülterek aynı dosyaya yazar. */
fun shrinkPhoto(f: File, max: Int = 1000): Boolean {
    val turn = ExifInterface(f.path).rotationDegrees
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    if (o.outWidth <= 0) return false
    o.inSampleSize = 1
    while (maxOf(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= max) o.inSampleSize *= 2
    o.inJustDecodeBounds = false
    val b = BitmapFactory.decodeFile(f.path, o) ?: return false
    val k = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
    val m = Matrix().apply { postScale(k, k); postRotate(turn.toFloat()) }
    val out = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    f.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    return true
}
