package com.shettydev.cardfolio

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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.RoundingMode
import kotlinx.datetime.LocalDate

/**
 * The reverse of a card. Keeps the card face footprint and shows one real upstream series at a
 * time. Mixed currencies are separate chips; multiple accounts in one currency are labelled as a
 * common-date sum. Unsupported sources explain why instead of drawing a placeholder curve.
 *
 * The chart, selection chips and range-start change use the strong accent of this reverse side.
 * A card with a face image derives that accent from the image itself and supplies the reverse
 * surface tone from its base; a preset face keeps the tonal family chosen by its name. The accent
 * never touches the front of the card.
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
    faceImagePath: String? = null,
) {
    val preset = presetFaceColors(entry.name)
    val face = rememberFaceAccentPalette(faceImagePath)
    val container = face?.surface ?: preset.container
    val onColor = if (face != null) MaterialTheme.colorScheme.onSurface else preset.onContainer
    val muted = onColor.copy(alpha = 0.66f)
    val primary = face?.primary ?: preset.accent
    val secondary = face?.secondary ?: preset.accent
    val tertiary = face?.tertiary ?: preset.accent
    val onPrimary = face?.onPrimary ?: preset.onAccent
    val accents = if (face != null) listOf(primary, secondary, tertiary) else listOf(preset.accent)
    val locale = AppLocale.currentLocale()
    BoxWithConstraints(
        modifier.background(
            Brush.linearGradient(
                listOf(container, lerp(container, primary, 0.06f))
            )
        )
    ) {
        val compact = maxHeight < 185.dp
        val narrow = maxWidth < 260.dp
        Column(
            Modifier.fillMaxSize().padding(
                start = 16.dp,
                end = 16.dp,
                top = if (compact) 10.dp else 14.dp,
                bottom = 6.dp,
            )
        ) {
            HistoryHeader(
                state = state,
                color = onColor,
                muted = muted,
                accent = primary,
                onAccent = onPrimary,
                compact = compact,
                showTitle = !narrow,
                showRanges = true,
                onRangeChange = onRangeChange,
            )
            Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (state) {
                    CardHistoryUiState.Idle -> HistoryMessage(
                        title = stringResource(CardfolioResources.string.history_balance),
                        detail = stringResource(CardfolioResources.string.history_idle_detail),
                        color = onColor,
                        muted = muted,
                    )
                    is CardHistoryUiState.Loading -> HistoryLoading(onColor, muted, primary)
                    is CardHistoryUiState.Unsupported -> HistoryUnsupported(state, onColor, muted, primary)
                    is CardHistoryUiState.Error -> HistoryError(state.message, onColor, muted, primary, onRetry)
                    is CardHistoryUiState.Ready -> HistoryReady(
                        state = state,
                        preferredCurrency = preferredCurrency,
                        color = onColor,
                        muted = muted,
                        container = container,
                        primary = primary,
                        secondary = secondary,
                        accents = accents,
                        onPrimary = onPrimary,
                        compact = compact,
                        locale = locale,
                        hidden = hidden,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val ready = state as? CardHistoryUiState.Ready
                val source = ready?.let { historySourceLabel(it.history.sources) }
                val remote = ready != null && ready.history.request.remoteAccountIds.isNotEmpty()
                if (ready != null && (remote || (!compact && source != null))) {
                    val time = formatHistoryReadTime(ready.history.fetchedAt, locale)
                    val label = when {
                        ready.offline || ready.refreshing -> stringResource(CardfolioResources.string.remote_cache_badge)
                        compact -> null
                        else -> source
                    }
                    Text(
                        if (label == null) time else stringResource(CardfolioResources.string.history_read_at, label, time),
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                if (remote && ready != null) {
                    if (ready.refreshing) {
                        val description = stringResource(CardfolioResources.string.topbar_refreshing)
                        CircularProgressIndicator(
                            Modifier.padding(6.dp).size(14.dp).semantics { contentDescription = description },
                            color = primary, strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            Icons.Outlined.Refresh, stringResource(CardfolioResources.string.remote_refresh),
                            Modifier.clickable(role = Role.Button, onClick = onRetry).padding(horizontal = 10.dp, vertical = 4.dp).size(18.dp),
                            tint = primary,
                        )
                    }
                }
                if (!remote || (!compact && !narrow && ready?.fromCache != true)) {
                    Text(
                        stringResource(CardfolioResources.string.history_flip_back),
                        style = MaterialTheme.typography.labelSmall,
                        color = tertiary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryHeader(
    state: CardHistoryUiState,
    color: Color,
    muted: Color,
    accent: Color,
    onAccent: Color,
    compact: Boolean,
    showTitle: Boolean,
    showRanges: Boolean,
    onRangeChange: (HistoryRange) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (showTitle) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(CardfolioResources.string.history_balance),
                    style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                )
                if (!compact) {
                    Text(
                        when (state) {
                            is CardHistoryUiState.Ready -> stringResource(
                                CardfolioResources.string.history_daily_valuation,
                                stringResource(state.history.request.range.labelRes),
                            )
                            is CardHistoryUiState.Loading -> stringResource(CardfolioResources.string.history_loading)
                            is CardHistoryUiState.Error -> stringResource(CardfolioResources.string.history_read_failed)
                            is CardHistoryUiState.Unsupported -> stringResource(CardfolioResources.string.history_unavailable)
                            CardHistoryUiState.Idle -> ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        val range = state.range
        if (showRanges && range != null) {
            Spacer(Modifier.width(8.dp))
            HistoryRangeSelector(range, accent, onAccent, color, onRangeChange)
        }
    }
}

@Composable
private fun HistoryRangeSelector(
    selected: HistoryRange,
    accent: Color,
    onAccent: Color,
    color: Color,
    onSelect: (HistoryRange) -> Unit,
) {
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.08f))
            .selectableGroup()
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HistoryRange.values().forEach { range ->
            HistoryChip(
                text = stringResource(range.labelRes),
                selected = range == selected,
                accent = accent,
                onAccent = onAccent,
                color = color,
                onClick = { onSelect(range) },
            )
        }
    }
}

@Composable
private fun HistoryLoading(color: Color, muted: Color, accent: Color) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(CardfolioResources.string.history_loading_detail), style = MaterialTheme.typography.bodySmall, color = color)
        }
        Text(
            stringResource(CardfolioResources.string.history_only_saved),
            Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = muted,
        )
    }
}

@Composable
private fun HistoryUnsupported(state: CardHistoryUiState.Unsupported, color: Color, muted: Color, accent: Color) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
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
private fun HistoryError(message: TextRef, color: Color, muted: Color, accent: Color, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(CardfolioResources.string.history_read_failed_title), style = MaterialTheme.typography.titleSmall, color = color)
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
            colors = ButtonDefaults.textButtonColors(contentColor = accent),
        ) { Text(stringResource(CardfolioResources.string.action_retry), style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun HistoryReady(
    state: CardHistoryUiState.Ready,
    preferredCurrency: String?,
    color: Color,
    muted: Color,
    container: Color,
    primary: Color,
    secondary: Color,
    accents: List<Color>,
    onPrimary: Color,
    compact: Boolean,
    locale: String,
    hidden: Boolean,
) {
    val history = state.history
    val allSeries = historyChips(history)
    val chips = allSeries.map { it.id to chipLabel(it) }
    val ids = chips.map { it.first }
    var selectedId by remember(history.request.entryId, preferredCurrency, ids) {
        // Keyed on the card rather than the cache key: changing the range keeps the currency the
        // user picked, while opening another card starts from the default again.
        mutableStateOf(defaultHistoryChipId(history, preferredCurrency) ?: ids.firstOrNull())
    }
    val activeId = selectedId?.takeIf { it in ids } ?: ids.firstOrNull()
    val series = allSeries.firstOrNull { it.id == activeId }
    val emptyDetail = stringResource(CardfolioResources.string.history_no_data_detail) +
        if (series != null && series.skippedDates > 0) {
            " " + pluralStringResource(CardfolioResources.plurals.history_skipped_dates_plural, series.skippedDates, series.skippedDates)
        } else ""
    if (series == null || series.points.isEmpty()) {
        HistoryMessage(
            title = stringResource(CardfolioResources.string.history_no_data),
            detail = emptyDetail,
            color = color,
            muted = muted,
        )
        if (chips.size > 1) {
            CurrencyChips(chips, activeId, primary, onPrimary, color) { selectedId = it }
        }
        return
    }
    var selectedIndex by remember(history.request.cacheKey, series.id, series.points.size) {
        mutableIntStateOf(series.points.lastIndex)
    }
    val index = selectedIndex.coerceIn(0, series.points.lastIndex)
    val point = series.points[index]
    val first = series.points.first()
    val last = series.points.last()
    val dateLabel = formatHistoryDate(point.date, locale, "MMMd") + " · " + stringResource(
        if (index == series.points.lastIndex) CardfolioResources.string.history_latest else CardfolioResources.string.history_selected
    )
    val change = historyChangeFraction(first.total, point.total)
    val changeText = if (hidden) null else change
        ?.takeIf { it.roundToDigitPositionAfterDecimalPoint(3, RoundingMode.ROUND_HALF_TO_EVEN).signum() != 0 }
        ?.let { fraction ->
            val percent = Platform.formatNumber(
                (fraction * BigDecimal.fromInt(100)).toPlainString(), locale, 0, 1, false,
            ) + "%"
            (if (fraction.signum() > 0) "+" else "") + percent
        }
    val changeColor = change?.let { value ->
        when {
            value.signum() == 0 -> muted
            value.signum() > 0 -> secondary
            else -> MaterialTheme.colorScheme.error
        }
    } ?: muted
    val changeDescription = changeText?.let { stringResource(CardfolioResources.string.history_change_since_start, it) }
    val accountText = if (series.aggregated) {
        pluralStringResource(CardfolioResources.plurals.accounts_count, series.accountCount, series.accountCount)
    } else {
        ""
    }
    val skippedText = if (series.skippedDates > 0) {
        pluralStringResource(CardfolioResources.plurals.history_skipped_short_plural, series.skippedDates, series.skippedDates)
    } else {
        ""
    }
    val detail = when {
        series.points.size == 1 -> stringResource(CardfolioResources.string.history_single_point)
        accountText.isNotEmpty() && skippedText.isNotEmpty() -> "$accountText · $skippedText"
        accountText.isNotEmpty() -> accountText
        else -> skippedText
    }
    // A converted total is never presented as a historical sum: the current rate snapshot is
    // the only rate available, and the label says so on every screen size.
    val meta = if (series.id == HistorySeries.TOTAL_SERIES_ID) {
        val note = stringResource(CardfolioResources.string.history_total_fx_note)
        if (detail.isEmpty()) note else "$detail · $note"
    } else {
        detail
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hidden) stringResource(CardfolioResources.string.state_balance_hidden) else formatHistoryAmount(point.total, series.currency, locale),
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (changeText != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    changeText,
                    style = MaterialTheme.typography.labelLarge,
                    color = changeColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.semantics { contentDescription = changeDescription.orEmpty() },
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (meta.isEmpty()) Modifier else Modifier.weight(1f),
            )
            if (meta.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        HistoryChart(
            points = series.points,
            currency = series.currency,
            accents = accents,
            primary = primary,
            surfaceColor = container,
            selectedIndex = index,
            onSelect = { selectedIndex = it },
            hidden = hidden,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (first.date == last.date) {
                Spacer(Modifier.weight(1f))
                Text(formatHistoryDate(first.date, locale, "MMMd"), style = MaterialTheme.typography.labelSmall, color = muted)
                Spacer(Modifier.weight(1f))
            } else {
                Text(formatHistoryDate(first.date, locale, "MMMd"), style = MaterialTheme.typography.labelSmall, color = muted)
                Spacer(Modifier.weight(1f))
                Text(formatHistoryDate(last.date, locale, "MMMd"), style = MaterialTheme.typography.labelSmall, color = muted)
            }
        }
        if (chips.size > 1) {
            CurrencyChips(chips, activeId, primary, onPrimary, color) { selectedId = it }
        }
    }
}

@Composable
private fun CurrencyChips(
    chips: List<Pair<String, String>>,
    selected: String?,
    accent: Color,
    onAccent: Color,
    color: Color,
    onSelect: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().selectableGroup().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        chips.forEach { (id, label) ->
            HistoryChip(label, id == selected, accent, onAccent, color, onClick = { onSelect(id) })
        }
    }
}

@Composable
private fun chipLabel(series: HistorySeries): String =
    if (series.id == HistorySeries.TOTAL_SERIES_ID) stringResource(CardfolioResources.string.history_range_all)
    else series.currency

/** Real provenance of the numbers, or null when nothing is loaded yet. */
@Composable
private fun historySourceLabel(sources: Set<HistorySource>): String? = when {
    sources.isEmpty() -> null
    sources == setOf(HistorySource.LOCAL) -> stringResource(CardfolioResources.string.history_source_local)
    sources == setOf(HistorySource.REMOTE) -> stringResource(CardfolioResources.string.history_source_remote)
    else -> stringResource(
        CardfolioResources.string.history_source_pair,
        stringResource(CardfolioResources.string.history_source_local),
        stringResource(CardfolioResources.string.history_source_remote),
    )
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
private fun HistoryChip(text: String, selected: Boolean, accent: Color, onAccent: Color, color: Color, onClick: () -> Unit) {
    Text(
        text,
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) accent else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelSmall,
        color = if (selected) onAccent else color.copy(alpha = 0.68f),
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
    )
}

internal fun lineGradientColors(accents: List<Color>, fallback: Color): List<Color> = when {
    accents.size >= 2 -> accents
    accents.size == 1 -> listOf(accents.first(), accents.first())
    else -> listOf(fallback, fallback)
}

@Composable
private fun HistoryChart(
    points: List<HistoryPoint>,
    currency: String,
    accents: List<Color>,
    primary: Color,
    surfaceColor: Color,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    hidden: Boolean,
    modifier: Modifier,
) {
    val firstDay = points.first().date.toEpochDays()
    val lastDay = points.last().date.toEpochDays()
    val locale = AppLocale.currentLocale()
    val firstLabel = formatHistoryDate(points.first().date, locale, "yMMMd")
    val lastLabel = formatHistoryDate(points.last().date, locale, "yMMMd")
    val description = if (hidden) {
        stringResource(CardfolioResources.string.history_chart_description_hidden, firstLabel, lastLabel)
    } else {
        stringResource(
            CardfolioResources.string.history_chart_description,
            formatHistoryAmount(points.last().total, currency, locale),
            firstLabel,
            lastLabel,
        )
    }
    val fillBrush = remember(primary) {
        Brush.verticalGradient(listOf(primary.copy(alpha = 0.24f), Color.Transparent))
    }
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
                        val index = points.indices.minByOrNull { kotlin.math.abs(points[it].date.toEpochDays() - target).toFloat() } ?: 0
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
        val values = FloatArray(points.size) { chartCoordinate(points[it].total) }
        if (values.any { !it.isFinite() }) return@Canvas
        val rawMin = values.minOrNull() ?: 0f
        val rawMax = values.maxOrNull() ?: 0f
        val valuePad = if (rawMax > rawMin) (rawMax - rawMin) * 0.18f else kotlin.math.max(1f, kotlin.math.abs(rawMax) * 0.12f)
        val low = rawMin - valuePad
        val high = rawMax + valuePad
        val valueSpan = (high - low).takeIf { it > 0f } ?: 1f
        val horizontal = size.width - 12.dp.toPx()
        val vertical = size.height - 6.dp.toPx()
        fun x(date: LocalDate): Float =
            if (points.size == 1) size.width / 2f
            else 6.dp.toPx() + ((date.toEpochDays() - firstDay).toFloat() / (lastDay - firstDay).coerceAtLeast(1)) * horizontal
        fun y(value: Float): Float =
            3.dp.toPx() + (1f - ((value - low) / valueSpan)) * vertical

        drawLine(
            primary.copy(alpha = 0.09f),
            Offset(0f, 3.dp.toPx() + vertical / 3f),
            Offset(size.width, 3.dp.toPx() + vertical / 3f),
            1.dp.toPx(),
        )
        drawLine(
            primary.copy(alpha = 0.09f),
            Offset(0f, 3.dp.toPx() + vertical * 2f / 3f),
            Offset(size.width, 3.dp.toPx() + vertical * 2f / 3f),
            1.dp.toPx(),
        )
        drawLine(primary.copy(alpha = 0.14f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())

        if (points.size == 1) {
            val center = Offset(size.width / 2f, y(values[0]))
            val inset = 8.dp.toPx()
            drawLine(
                primary.copy(alpha = 0.30f),
                Offset(inset, center.y),
                Offset(size.width - inset, center.y),
                1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(primary.copy(alpha = 0.16f), 10.dp.toPx(), center)
            drawCircle(surfaceColor.copy(alpha = 0.92f), 6.dp.toPx(), center)
            drawCircle(primary, 4.dp.toPx(), center)
            drawCircle(surfaceColor, 1.6.dp.toPx(), center)
            return@Canvas
        }

        val path = Path()
        points.forEachIndexed { i, point ->
            val px = x(point.date)
            val py = y(values[i])
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        val fill = Path().apply {
            addPath(path)
            lineTo(x(points.last().date), size.height)
            lineTo(x(points.first().date), size.height)
            close()
        }
        drawPath(fill, fillBrush)
        val lineBrush = Brush.linearGradient(
            lineGradientColors(accents, primary),
            start = Offset.Zero,
            end = Offset(size.width, 0f),
        )
        drawPath(path, lineBrush, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        val selected = selectedIndex.coerceIn(0, points.lastIndex)
        val sx = x(points[selected].date)
        val sy = y(values[selected])
        drawLine(primary.copy(alpha = 0.35f), Offset(sx, 0f), Offset(sx, size.height), 1.dp.toPx())
        drawCircle(surfaceColor.copy(alpha = 0.95f), 5.5.dp.toPx(), Offset(sx, sy))
        drawCircle(primary, 3.5.dp.toPx(), Offset(sx, sy))
        drawCircle(surfaceColor, 1.3.dp.toPx(), Offset(sx, sy))
    }
}

private fun unsupportedTitleRes(support: HistorySupport): ResourceId = when (support) {
    HistorySupport.NO_CONNECTION -> CardfolioResources.string.history_no_connection_title
    HistorySupport.UNBOUND -> CardfolioResources.string.history_unbound_title
    HistorySupport.MCP -> CardfolioResources.string.history_mcp_unsupported_title
    HistorySupport.MISSING_ACCOUNT -> CardfolioResources.string.history_remote_account_unavailable
    HistorySupport.CREDIT_CARD -> CardfolioResources.string.history_credit_card_title
    HistorySupport.UNSUPPORTED_ACCOUNT -> CardfolioResources.string.history_account_type_unsupported
    HistorySupport.SUPPORTED -> CardfolioResources.string.history_not_supported
}

internal fun formatHistoryAmount(value: BigDecimal, currency: String, locale: String = AppLocale.currentLocale()): String {
    val digits = (Platform.currencyFractionDigits(currency) ?: 2).coerceAtLeast(0)
    val rounded = value.roundToDigitPositionAfterDecimalPoint(digits.toLong(), RoundingMode.ROUND_HALF_TO_EVEN)
    val amount = Platform.formatNumber(rounded.toPlainString(), locale, digits, digits, true)
    return if (currency.isBlank()) amount else "$amount $currency"
}
