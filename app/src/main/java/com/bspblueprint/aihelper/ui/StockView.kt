package com.bspblueprint.aihelper.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bspblueprint.aihelper.web.MarketAnswers
import com.bspblueprint.aihelper.web.Prices
import com.bspblueprint.aihelper.web.StockCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The stretches of time the chart can show, in days. */
private enum class Span(val label: String, val days: Int, val said: String) { M1("1M", 31, "one month"), M6("6M", 183, "six months"), Y1("1Y", 366, "one year"), Y5("5Y", 1830, "five years") }

/** A company's price, chart and numbers, under the answer to a question about it. The growth, the years and the owners open with a tap. */
@Composable
internal fun StockView(card: StockCard, modifier: Modifier = Modifier, open: Boolean = false) {
    val colors = MaterialTheme.colorScheme; val type = MaterialTheme.typography
    val good = if (colors.background.luminance() > 0.5f) Color(0xFF1B7A3D) else Color(0xFF79D29A)
    val color = when (card.up) { true -> good; false -> colors.error; null -> colors.onSurfaceVariant }
    var more by remember { mutableStateOf(open) }
    Surface(modifier.fillMaxWidth(), color = colors.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(card.name, style = type.titleMedium)
                    if (card.symbol.isNotEmpty() && card.symbol != card.name) Text(card.symbol, style = type.labelMedium, color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(card.price, style = type.titleLarge)
                    if (card.change.isNotEmpty()) Text(card.change, style = type.labelLarge, color = color)
                }
            }
            if (card.time.isNotEmpty()) Text("Price of ${card.time}", style = type.labelSmall, color = colors.onSurfaceVariant)
            if (card.daily.size > 2) PriceChart(card, good)
            if (card.facts.isNotEmpty()) Pairs(card.facts)
            if (card.checks.isNotEmpty()) {
                HorizontalDivider(color = colors.outlineVariant)
                Text("Checks: ${card.checks.count { it.first }} of ${card.checks.size} look good", style = type.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    card.checks.forEach { (ok, text) ->
                        Row {
                            Text(if (ok) "✓" else "✗", Modifier.width(22.dp).semantics { contentDescription = if (ok) "Good" else "To watch" }, style = type.bodyMedium, fontWeight = FontWeight.Bold, color = if (ok) good else colors.error)
                            Text(text, style = type.bodyMedium)
                        }
                    }
                }
            }
            if (card.growth.isNotEmpty() || card.years.isNotEmpty() || card.owners.isNotEmpty()) {
                if (more) {
                    if (card.growth.isNotEmpty()) { HorizontalDivider(color = colors.outlineVariant); Text("Growth", style = type.titleSmall); Pairs(card.growth) }
                    if (card.years.isNotEmpty()) { HorizontalDivider(color = colors.outlineVariant); Years(card.years) }
                    if (card.owners.isNotEmpty()) { HorizontalDivider(color = colors.outlineVariant); Text("Who owns the shares", style = type.titleSmall); Pairs(card.owners.map { (k, v) -> (if (k == "FIIs") "Foreign funds (FII)" else if (k == "DIIs") "Indian funds (DII)" else k) to v }) }
                }
                Text(if (more) "Show less" else "Growth, sales, profit and owners", Modifier.clip(MaterialTheme.shapes.small).clickable { more = !more }.padding(vertical = 10.dp), style = type.labelLarge, color = colors.primary)
            }
            Text("${card.from}. The checks are common rules of thumb, not advice.".let { if (card.checks.isEmpty()) "${card.from}." else it }, style = type.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

/** Two numbers next to each other. */
@Composable
private fun Pairs(all: List<Pair<String, String>>) {
    val type = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        all.chunked(2).forEach { two ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                two.forEach { (name, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(name, style = type.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value, style = type.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                }
                if (two.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Years(years: List<Pair<String, String>>) {
    val type = MaterialTheme.typography
    Text("Sales and profit, in crore rupees", style = type.titleSmall)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        (listOf("Year to" to "Sales | Net profit") + years).forEachIndexed { i, (year, values) ->
            val style = if (i == 0) type.labelMedium else type.bodyMedium; val color = if (i == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            Row(Modifier.fillMaxWidth()) {
                Text(year, Modifier.weight(1f), style = style, color = color)
                values.split(" | ").forEach { Text(it, Modifier.weight(1f), style = style, color = color, textAlign = TextAlign.End) }
            }
        }
    }
}

@Composable
private fun PriceChart(card: StockCard, good: Color) {
    val colors = MaterialTheme.colorScheme; val type = MaterialTheme.typography
    val spans = Span.entries.filter { it != Span.Y5 || card.weekly.size > 60 }
    var span by remember { mutableStateOf(Span.Y1) }
    val shown: Prices = remember(card, span) { if (span == Span.Y5) card.weekly else card.daily.last(span.days) }
    if (shown.size < 2) return
    val first = shown.close.first(); val last = shown.close.last(); val low = shown.close.min(); val high = shown.close.max()
    val percent = (last - first) / first * 100
    val color = if (last >= first) good else colors.error
    val change = String.format(Locale.ENGLISH, "%s%.1f%%", if (percent >= 0) "+" else "-", kotlin.math.abs(percent))
    fun day(d: Int) = SimpleDateFormat(if (span == Span.Y5) "MMM yyyy" else "d MMM", Locale.ENGLISH).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(d * 86_400_000L))
    fun price(v: Double) = (if (card.price.startsWith("₹")) "₹" else "") + MarketAnswers.number(v, true, if (v >= 1000) 0 else 1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text("$change in ${span.said}", Modifier.weight(1f), style = type.labelMedium, color = color)
            Text("High ${price(high)}", style = type.labelSmall, color = colors.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = "Price chart of ${card.name}, ${span.said}: from ${price(first)} to ${price(last)}, $change" }) {
            val room = (high - low).takeIf { it > 0 } ?: 1.0; val from = shown.days.first(); val time = (shown.days.last() - from).coerceAtLeast(1)
            val pad = 3.dp.toPx()
            fun at(i: Int) = Offset((shown.days[i] - from) / time.toFloat() * size.width, pad + ((high - shown.close[i]) / room).toFloat() * (size.height - 2 * pad))
            val line = Path().apply { at(0).let { moveTo(it.x, it.y) }; for (i in 1 until shown.size) at(i).let { lineTo(it.x, it.y) } }
            val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
            drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0f))))
            drawPath(line, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(color, 3.5.dp.toPx(), at(shown.size - 1).let { Offset(it.x - 3.5.dp.toPx(), it.y) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("${day(shown.days.first())} to ${day(shown.days.last())}", Modifier.weight(1f), style = type.labelSmall, color = colors.onSurfaceVariant)
            Text("Low ${price(low)}", style = type.labelSmall, color = colors.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            spans.forEach { s ->
                Text(
                    s.label, Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(if (s == span) colors.primaryContainer else Color.Transparent).clickable(onClickLabel = "Show ${s.said}") { span = s }.padding(vertical = 12.dp),
                    style = type.labelLarge, textAlign = TextAlign.Center, color = if (s == span) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
        }
    }
}
