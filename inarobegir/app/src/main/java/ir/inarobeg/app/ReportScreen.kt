package ir.inarobeg.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val PALETTE = listOf(
    Color(0xFF4F46E5), Color(0xFFF59E0B), Color(0xFF10B981), Color(0xFFEF4444),
    Color(0xFF06B6D4), Color(0xFFA855F7), Color(0xFFEC4899), Color(0xFF84CC16),
)

@Composable
fun ReportScreen(vm: AppVm) {
    Page("گزارش خرج‌ها", vm, tab = true) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RepRange.values().forEach { r ->
                    FilterChip(selected = vm.reportRange == r, onClick = { vm.loadReport(r) }, label = { Text(r.label) })
                }
            }
            val d = vm.report
            when {
                vm.reportLoading && d == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                vm.reportError -> Text("گزارش دریافت نشد. اتصال اینترنت را بررسی کنید.", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
                d == null || d.trips == 0 -> Text(
                    "برای این بازه هنوز خریدی ثبت نشده. گزارش‌ها از خریدهایی ساخته می‌شوند که با «پایان خرید» ذخیره شده‌اند.",
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp),
                )
                else -> ReportBody(vm, d)
            }
        }
    }
}

@Composable
private fun ReportBody(vm: AppVm, d: Report) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat("کل خرج", money(d.total), Modifier.weight(1f))
        Stat("تعداد خرید", fmtNum(d.trips.toDouble()), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat("میانگین هر خرید", money(Math.round(d.avg).toDouble()), Modifier.weight(1f))
        Stat("کالای متفاوت", fmtNum(d.distinct.toDouble()), Modifier.weight(1f))
    }

    Section("خرج ماهانه") {
        val mx = d.months.maxOfOrNull { it.amt } ?: 1.0
        d.months.forEach { BarRow(it.label, fmtNum(it.amt), (it.amt / mx).toFloat(), PALETTE[0]) }
    }
    Section("خرج به تفکیک قفسه") {
        val mx = d.shelves.maxOfOrNull { it.amt } ?: 1.0
        d.shelves.forEachIndexed { i, b ->
            BarRow(b.label, "${fmtNum(b.amt)} (${faDigits(pct(b.amt, d.total).toString())}٪)", (b.amt / mx).toFloat(), PALETTE[i % PALETTE.size])
        }
    }
    if (d.buyers.any { !it.id.isNullOrEmpty() }) {
        Section("خرج به تفکیک خریدار") {
            val mx = d.buyers.maxOfOrNull { it.amt } ?: 1.0
            d.buyers.forEachIndexed { i, b ->
                val name = if (b.id.isNullOrEmpty()) "نامشخص" else vm.memberName(b.id).ifEmpty { "عضو سابق" }
                BarRow(name, "${fmtNum(b.amt)} (${faDigits(pct(b.amt, d.total).toString())}٪)", (b.amt / mx).toFloat(), PALETTE[(i + 2) % PALETTE.size])
            }
        }
    }
    Section("پرخریدترین کالاها") {
        d.top.forEach {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(it.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${faDigits(it.times.toString())} بار، ${fmtNum(it.total)} تومان", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Section("روند قیمت پرداختی") {
        if (d.trend.isEmpty()) {
            Text("برای رسم نمودار، یک کالا باید دست‌کم دو بار خریداری شده باشد.", style = MaterialTheme.typography.bodySmall)
        } else {
            val cur = d.trend.firstOrNull { it.key == vm.reportItem } ?: d.trend.first()
            var menu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("${cur.name} (${faDigits(cur.points.size.toString())} خرید)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    d.trend.forEach { t ->
                        DropdownMenuItem(
                            text = { Text("${t.name} (${faDigits(t.points.size.toString())})") },
                            onClick = { vm.reportItem = t.key; menu = false },
                        )
                    }
                }
            }
            val first = cur.points.first().second
            val last = cur.points.last().second
            val ch = if (first > 0) Math.round((last - first) / first * 100).toInt() else 0
            LineChart(cur.points, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f))
            Row(Modifier.fillMaxWidth()) {
                Text("جدیدتر", style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text("قدیمی‌تر", style = MaterialTheme.typography.labelSmall)
            }
            Text(
                "اولین قیمت ${fmtNum(first)}، آخرین قیمت ${fmtNum(last)} تومان" +
                    if (ch != 0) "، تغییر ${if (ch > 0) "▲" else "▼"} ${faDigits(Math.abs(ch).toString())}٪" else "، بدون تغییر",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun pct(a: Double, total: Double): Int = if (total > 0) Math.round(a / total * 100).toInt() else 0

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(value, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            content()
        }
    }
}

@Composable
private fun BarRow(label: String, value: String, frac: Float, color: Color) {
    val f by animateFloatAsState(frac.coerceIn(0.02f, 1f), label = "bar")
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row {
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface)) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(color))
        }
    }
}

/** Newest on the left, oldest on the right (same as the web chart in RTL). */
@Composable
private fun LineChart(points: List<Pair<Long, Double>>, color: Color, grid: Color) {
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val w = size.width
        val h = size.height
        val px = 14.dp.toPx()
        val py = 16.dp.toPx()
        val min = points.minOf { it.second }
        val max = points.maxOf { it.second }
        val t0 = points.first().first
        val t1 = points.last().first
        val span = maxOf(1L, t1 - t0).toFloat()
        fun x(t: Long): Float = w - px - ((t - t0) / span) * (w - 2 * px)
        fun y(v: Double): Float = if (max == min) h / 2 else py + (1f - ((v - min) / (max - min)).toFloat()) * (h - 2 * py)
        drawLine(grid, Offset(px, y(max)), Offset(w - px, y(max)), strokeWidth = 1.dp.toPx())
        if (max != min) drawLine(grid, Offset(px, y(min)), Offset(w - px, y(min)), strokeWidth = 1.dp.toPx())
        val path = Path()
        points.forEachIndexed { i, p ->
            if (i == 0) path.moveTo(x(p.first), y(p.second)) else path.lineTo(x(p.first), y(p.second))
        }
        drawPath(path, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        points.forEach { drawCircle(color, 4.dp.toPx(), Offset(x(it.first), y(it.second))) }
    }
}
