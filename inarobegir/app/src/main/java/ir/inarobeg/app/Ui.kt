package ir.inarobeg.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
fun InaroTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = Color(0xFFA5A8FF), onPrimary = Color(0xFF14163F),
            primaryContainer = Color(0xFF2B2E7A), onPrimaryContainer = Color(0xFFE0E0FF),
            secondary = Color(0xFFFFC857), onSecondary = Color(0xFF3A2800),
            background = Color(0xFF111218), onBackground = Color(0xFFE6E6EE),
            surface = Color(0xFF111218), onSurface = Color(0xFFE6E6EE),
            surfaceVariant = Color(0xFF2A2B36), onSurfaceVariant = Color(0xFFC6C6D2),
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF4F46E5), onPrimary = Color.White,
            primaryContainer = Color(0xFFE3E2FF), onPrimaryContainer = Color(0xFF16137A),
            secondary = Color(0xFFF59E0B), onSecondary = Color.White,
            background = Color(0xFFF7F7FB), onBackground = Color(0xFF1B1B24),
            surface = Color(0xFFF7F7FB), onSurface = Color(0xFF1B1B24),
            surfaceVariant = Color(0xFFE9E9F2), onSurfaceVariant = Color(0xFF45464F),
        )
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}

/** One text field + confirm/cancel. */
@Composable
fun PromptDialog(
    title: String,
    label: String,
    confirm: String,
    initial: String = "",
    hint: String? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (hint != null) {
                    Text(hint, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
    )
}

@Composable
fun PriceDialog(name: String, onConfirm: (Double) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val v = parseNum(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("قیمت «$name»") },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                label = { Text("قیمت واحد (تومان)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (v != null && v > 0) onConfirm(v) }, enabled = v != null && v > 0) { Text("خریدم") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("انصراف") } },
    )
}

val NoInsets = WindowInsets(0, 0, 0, 0)

val BarChartIcon: ImageVector by lazy {
    materialIcon(name = "BarChart") {
        materialPath {
            moveTo(5f, 9.2f); horizontalLineToRelative(3f); verticalLineTo(19f); horizontalLineTo(5f); close()
            moveTo(10.6f, 5f); horizontalLineToRelative(2.8f); verticalLineTo(19f); horizontalLineToRelative(-2.8f); close()
            moveTo(16.2f, 13f); horizontalLineToRelative(2.8f); verticalLineTo(19f); horizontalLineToRelative(-2.8f); close()
        }
    }
}
