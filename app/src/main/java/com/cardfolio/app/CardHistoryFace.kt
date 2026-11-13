package com.cardfolio.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * The reverse of a card. Keeps the card face footprint and shows one real upstream series at a
 * time. Mixed currencies are separate chips; multiple accounts in one currency are labelled as a
 * common-date sum. Unsupported sources explain why instead of drawing a placeholder curve.
 */
@Composable
internal fun CardHistoryBack(
    entry: WalletEntry,
    state: CardHistoryUiState,
    hidden: Boolean,
    preferredCurrency: String?,
    onRangeChange: (HistoryRange) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = presetFaceColors(entry.name)
    val onColor = colors.onContainer
    val muted = onColor.copy(alpha = 0.66f)
    BoxWithConstraints(
        modifier.background(Brush.linearGradient(listOf(colors.container, androidx.compose.ui.graphics.lerp(colors.container, onColor, 0.10f))))
    ) {
        val compact = maxHeight < 185.dp
        // A card-like magnetic stripe also keeps the header clear of the rounded edge.
        Box(
            Modifier.fillMaxWidth().height(if (compact) 12.dp else 16.dp)
                .background(Color.Black.copy(alpha = 0.18f))
        )
        Column(
            Modifier.fillMaxSize()
                .padding(start = 16.dp, end = 16.dp, top = if (compact) 18.dp else 24.dp, bottom = 8.dp)
        ) {
            HistoryHeader(state, onColor, muted, compact, showRanges = !hidden, onRangeChange = onRangeChange)
            Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (hidden) {
                    HistoryMessage(
                        title = stringResource(R.string.state_balance_hidden),
                        detail = stringResource(R.string.history_hidden_detail),
                        color = onColor,
                        muted = muted,
                    )
                } else when (state) {
                    CardHistoryUiState.Idle -> HistoryMessage(
                        title = stringResource(R.string.history_balance),
                        detail = stringResource(R.string.history_idle_detail),
                        color = onColor,
                        muted = muted,
                    )
                    is CardHistoryUiState.Loading -> HistoryLoading(onColor, muted)
                    is CardHistoryUiState.Unsupported -> HistoryUnsupported(state, onColor, muted)
                    is CardHistoryUiState.Error -> HistoryError(state.message, onColor, muted, onRetry)
                    is CardHistoryUiState.Ready -> HistoryReady(state, preferredCurrency, onColor, muted, compact)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (compact) {
                    Spacer(Modifier.weight(1f))
                } else {
                    Text(
                        "Wealthfolio" + when (state) {
                            is CardHistoryUiState.Ready -> stringResource(R.string.history_read_at, formatReadTime(state.history.fetchedAt))
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(stringResource(R.string.history_flip_back), style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun HistoryHeader(
    state: CardHistoryUiState,
    color: Color,
    muted: Color,
    compact: Boolean,
    showRanges: Boolean,
    onRangeChange: (HistoryRange) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.history_balance),
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                color = color,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
            )
            if (!compact) {
                Text(
                    when (state) {
                        is CardHistoryUiState.Ready -> stringResource(R.string.history_daily_valuation, stringResource(state.history.request.range.labelRes))
                        is CardHistoryUiState.Unsupported -> stringResource(R.string.history_unavailable)
                        is CardHistoryUiState.Error -> stringResource(R.string.history_read_failed)
                        is CardHistoryUiState.Loading -> stringResource(R.string.history_loading)
                        CardHistoryUiState.Idle -> "Wealthfolio"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                    maxLines = 1,
                )
            }
        }
        if (showRanges && state is CardHistoryUiState.Ready) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                HistoryRange.values().forEach { range ->
                    HistoryChip(
                        text = stringResource(range.labelRes),
                        selected = state.history.request.range == range,
                        color = color,
                        onClick = { onRangeChange(range) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryLoading(color: Color, muted: Color) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = color, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.history_loading_detail), style = MaterialTheme.typography.bodySmall, color = color)
        }
        Text(
            stringResource(R.string.history_only_saved),
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = muted,
        )
    }
}

@Composable
private fun HistoryUnsupported(state: CardHistoryUiState.Unsupported, color: Color, muted: Color) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(unsupportedTitleRes(state.support)),
            style = MaterialTheme.typography.titleSmall,
            color = color,
            textAlign = TextAlign.Center,
        )
        Text(
            state.message.text(),
            Modifier.padding(top = 3.dp, start = 8.dp, end = 8.dp),
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp),
            color = muted,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HistoryError(message: TextRef, color: Color, muted: Color, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.history_read_failed_title), style = MaterialTheme.typography.titleSmall, color = color)
        Text(
            message.text(),
            Modifier.padding(top = 2.dp, start = 8.dp, end = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = muted,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(
            onClick = onRetry,
            colors = ButtonDefaults.textButtonColors(contentColor = color),
        ) { Text(stringResource(R.string.action_retry), style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun HistoryReady(
    state: CardHistoryUiState.Ready,
    preferredCurrency: String?,
    color: Color,
    muted: Color,
    compact: Boolean,
) {
    val history = state.history
    val currencies = history.series.map { it.currency }
    var selectedCurrency by remember(history.request.cacheKey, preferredCurrency) {
        mutableStateOf(preferredCurrency?.takeIf { it in currencies } ?: currencies.firstOrNull())
    }
    val activeCurrency = selectedCurrency?.takeIf { it in currencies } ?: currencies.firstOrNull()
    val series = history.series.firstOrNull { it.currency == activeCurrency }
    val emptyDetail = stringResource(R.string.history_no_data_detail) +
        if (series != null && series.skippedDates > 0) {
            " " + pluralStringResource(R.plurals.history_skipped_dates_plural, series.skippedDates, series.skippedDates)
        } else ""
    if (series == null || series.points.isEmpty()) {
        HistoryMessage(
            title = stringResource(R.string.history_no_data),
            detail = emptyDetail,
            color = color,
            muted = muted,
        )
        if (currencies.size > 1) {
            CurrencyChips(currencies, activeCurrency, color, muted) { selectedCurrency = it }
        }
        return
    }
    var selectedIndex by remember(history.request.cacheKey, series.currency, series.points.size) {
        mutableIntStateOf(series.points.lastIndex)
    }
    val index = selectedIndex.coerceIn(0, series.points.lastIndex)
    val point = series.points[index]
    val aggregatedText = if (series.aggregated) {
        pluralStringResource(R.plurals.history_common_accounts, series.accountCount, series.accountCount)
    } else {
        stringResource(R.string.history_daily_total)
    }
    val skippedText = if (series.skippedDates > 0) {
        pluralStringResource(R.plurals.history_skipped_suffix_plural, series.skippedDates, series.skippedDates)
    } else ""
    val meta = aggregatedText + skippedText
    val locale = AppLocale.currentLocale(LocalContext.current)
    val monthDay = remember(locale) {
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd"), locale)
    }
    Column(Modifier.fillMaxSize()) {
        Text(
            formatHistoryAmount(point.total, series.currency),
            style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            point.date.format(monthDay) + if (index == series.points.lastIndex) " · " + stringResource(R.string.history_latest) else " · " + stringResource(R.string.history_selected),
            style = MaterialTheme.typography.labelSmall,
            color = muted,
            maxLines = 1,
        )
        if (!compact) {
            Text(meta, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(2.dp))
        HistoryChart(
            points = series.points,
            lineColor = color,
            selectedIndex = index,
            onSelect = { selectedIndex = it },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(series.points.first().date.format(monthDay), style = MaterialTheme.typography.labelSmall, color = muted)
            if (!compact && series.calculatedAt != null) {
                Text(stringResource(R.string.history_upstream_calculated, series.calculatedAt.take(10)), style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1)
            }
            Text(series.points.last().date.format(monthDay), style = MaterialTheme.typography.labelSmall, color = muted)
        }
        if (currencies.size > 1) {
            CurrencyChips(currencies, activeCurrency, color, muted) { selectedCurrency = it }
        }
    }
}

@Composable
private fun CurrencyChips(
    currencies: List<String>,
    selected: String?,
    color: Color,
    muted: Color,
    onSelect: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        currencies.forEach { currency ->
            HistoryChip(currency, currency == selected, color, onClick = { onSelect(currency) })
        }
    }
}

@Composable
private fun HistoryMessage(title: String, detail: String, color: Color, muted: Color) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = color)
        Text(
            detail,
            Modifier.padding(top = 3.dp, start = 8.dp, end = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = muted,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HistoryChip(text: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) color.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = if (selected) color else color.copy(alpha = 0.62f),
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
    )
}

@Composable
private fun HistoryChart(
    points: List<HistoryPoint>,
    lineColor: Color,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
) {
    val firstDay = points.first().date.toEpochDay()
    val lastDay = points.last().date.toEpochDay()
    val locale = AppLocale.currentLocale(LocalContext.current)
    val datePattern = remember(locale) {
        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMd"), locale)
    }
    val description = stringResource(
        R.string.history_chart_description,
        formatHistoryAmount(points.last().total, "", locale),
        points.first().date.format(datePattern),
        points.last().date.format(datePattern),
    )
    Canvas(
        modifier
            .semantics { contentDescription = description }
            .pointerInput(points) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fun choose(x: Float) {
                        if (size.width <= 0) return
                        val span = (lastDay - firstDay).coerceAtLeast(1)
                        val target = firstDay + (x / size.width).coerceIn(0f, 1f) * span
                        val index = points.indices.minByOrNull { abs(points[it].date.toEpochDay() - target).toFloat() } ?: 0
                        onSelect(index)
                    }
                    choose(down.position.x)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        choose(change.position.x)
                        change.consume()
                        if (!change.pressed) break
                    }
                }
            }
    ) {
        val values = points.map { it.total.toFloat() }
        if (values.any { !it.isFinite() }) return@Canvas
        val rawMin = values.min()
        val rawMax = values.max()
        val valuePad = if (rawMax > rawMin) (rawMax - rawMin) * 0.14f else max(1f, abs(rawMax) * 0.1f)
        val low = rawMin - valuePad
        val high = rawMax + valuePad
        val valueSpan = (high - low).takeIf { it > 0f } ?: 1f
        val horizontal = size.width - 8.dp.toPx()
        val vertical = size.height - 6.dp.toPx()
        fun x(date: LocalDate): Float =
            if (points.size == 1) size.width / 2f
            else 4.dp.toPx() + ((date.toEpochDay() - firstDay).toFloat() / (lastDay - firstDay).coerceAtLeast(1)) * horizontal
        fun y(value: BigDecimal): Float =
            3.dp.toPx() + (1f - ((value.toFloat() - low) / valueSpan)) * vertical

        drawLine(lineColor.copy(alpha = 0.12f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        if (points.size > 1) {
            val path = Path()
            points.forEachIndexed { i, point ->
                val px = x(point.date)
                val py = y(point.total)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            val fill = Path().apply {
                addPath(path)
                lineTo(x(points.last().date), size.height)
                lineTo(x(points.first().date), size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(path, lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val selected = points[selectedIndex.coerceIn(0, points.lastIndex)]
        val sx = x(selected.date)
        drawLine(lineColor.copy(alpha = 0.45f), Offset(sx, 0f), Offset(sx, size.height), 1.dp.toPx())
        drawCircle(lineColor, 3.5.dp.toPx(), Offset(sx, y(selected.total)))
        drawCircle(Color.White.copy(alpha = 0.85f), 1.4.dp.toPx(), Offset(sx, y(selected.total)))
    }
}

@StringRes
private fun unsupportedTitleRes(support: HistorySupport): Int = when (support) {
    HistorySupport.MANUAL -> R.string.history_manual_unsupported_title
    HistorySupport.NO_CONNECTION -> R.string.history_no_connection_title
    HistorySupport.UNBOUND -> R.string.history_unbound_title
    HistorySupport.MCP -> R.string.history_mcp_unsupported_title
    HistorySupport.MISSING_ACCOUNT -> R.string.history_remote_account_unavailable
    HistorySupport.CREDIT_CARD -> R.string.history_credit_card_title
    HistorySupport.UNSUPPORTED_ACCOUNT -> R.string.history_account_type_unsupported
    HistorySupport.SUPPORTED -> R.string.history_not_supported
}

internal fun formatHistoryAmount(value: BigDecimal, currency: String, locale: Locale = Locale.getDefault()): String {
    val digits = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)
    val format = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
    }
    val amount = format.format(value.setScale(digits, RoundingMode.HALF_EVEN))
    return if (currency.isBlank()) amount else "$amount $currency"
}

private fun formatReadTime(epochMillis: Long): String {
    val locale = Locale.getDefault()
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMdHm")
    return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern, locale))
}
