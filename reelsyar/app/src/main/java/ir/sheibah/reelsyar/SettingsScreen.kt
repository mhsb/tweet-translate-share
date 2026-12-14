package ir.sheibah.reelsyar

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
private fun Field(s: Settings, key: String, label: String, secret: Boolean = false) {
    OutlinedTextField(
        value = s[key], onValueChange = { s[key] = it }, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

@Composable
private fun Choice(s: Settings, key: String, label: String, options: List<Pair<String, String>>) {
    Text(label)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, title) ->
            FilterChip(selected = s[key] == value, onClick = { s[key] = value }, label = { Text(title) })
        }
    }
}

@Composable
private fun Range(s: Settings, key: String, label: String, range: ClosedFloatingPointRange<Float>) {
    Text(label)
    Slider(value = s.float(key), onValueChange = { s[key] = it.toString() }, valueRange = range)
}

@Composable
fun SettingsScreen(s: Settings, onBack: () -> Unit) {
    val context = LocalContext.current
    var hasLogo by remember { mutableStateOf(Exporter.logoFile(context).exists()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input ->
                Exporter.logoFile(context).outputStream().use { input.copyTo(it) }
            }
            hasLogo = true
        }.onFailure { Toast.makeText(context, "لوگو ذخیره نشد", Toast.LENGTH_LONG).show() }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack) { Text("بازگشت") }
        Text("هوش مصنوعی", style = MaterialTheme.typography.titleMedium)
        Field(s, "baseUrl", "آدرس API (مثل https://…/v1)")
        Field(s, "apiKey", "کلید API", secret = true)
        Choice(s, "sttMode", "روش زیرنویس", listOf("whisper" to "Whisper", "chat" to "چت صوتی"))
        Field(s, "sttModel", "مدل Whisper")
        Field(s, "chatModel", "مدل چت (برای «چت صوتی» باید ورودی صدا داشته باشد)")
        Field(s, "captionStyle", "سبک کپشن")
        Choice(s, "auto", "زیرنویس و کپشن خودکار بعد از ضبط", listOf("1" to "روشن", "0" to "خاموش"))

        Text("کیفیت", style = MaterialTheme.typography.titleMedium)
        Choice(s, "quality", "کیفیت ضبط", listOf("FHD" to "1080p", "UHD" to "4K"))
        Choice(s, "bitrate", "حجم خروجی (۱۰۸۰p)", listOf("10" to "کیفیت بالا", "6" to "متعادل", "4" to "کم‌حجم"))

        Text("زیرنویس", style = MaterialTheme.typography.titleMedium)
        Range(s, "subSize", "اندازه‌ی قلم", 0.03f..0.08f)
        Range(s, "subY", "ارتفاع (پایین تا وسط)", -0.75f..0f)
        Choice(s, "subBox", "پس‌زمینه", listOf("1" to "کادر تیره", "0" to "فقط سایه"))

        Text("لوگو / واترمارک", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { picker.launch("image/*") }) { Text("انتخاب تصویر") }
            if (hasLogo) TextButton(onClick = { Exporter.logoFile(context).delete(); hasLogo = false }) { Text("حذف لوگو") }
        }
        Choice(s, "logoCorner", "محل", listOf("tr" to "بالا راست", "tl" to "بالا چپ", "br" to "پایین راست", "bl" to "پایین چپ"))
        Range(s, "logoSize", "اندازه", 0.08f..0.4f)
        Range(s, "logoAlpha", "شفافیت", 0.2f..1f)
    }
}
