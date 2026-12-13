package com.rudnam.routine.feature.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rudnam.routine.core.designsystem.component.PageLoading
import com.rudnam.routine.core.designsystem.component.ProblemMessage
import com.rudnam.routine.core.designsystem.component.RoutinePanel
import com.rudnam.routine.core.designsystem.icon.LineIcon
import com.rudnam.routine.core.designsystem.icon.RoutineIcons
import com.rudnam.routine.core.designsystem.theme.RoutineSpacing
import com.rudnam.routine.core.designsystem.theme.RoutineTheme
import com.rudnam.routine.core.model.HabitDay
import com.rudnam.routine.core.model.HabitHistory
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

// A habit's whole history, opened from History, as on the website: a month
// at a time, the latest first, each a Sunday-to-Saturday calendar with the same
// two marks. A month starts at the week the habit began and the current one
// ends today, so there are no rows of nothing. A move is said once, in its month.

@Composable
internal fun HabitScreen(state: HabitUiState, onBack: () -> Unit, onRetry: () -> Unit = {}) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(RoutineSpacing.Gutter),
        verticalArrangement = Arrangement.spacedBy(RoutineSpacing.Gap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "back") {
            Row(
                Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            ) {
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LineIcon(RoutineIcons.back, contentDescription = null, size = 18.dp, tint = RoutineTheme.colors.muted)
                    Text(stringResource(R.string.feature_history_back), color = RoutineTheme.colors.muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        when (state) {
            HabitUiState.Loading -> item(key = "loading") { PageLoading(Modifier.padding(24.dp)) }
            HabitUiState.Problem -> item(key = "problem") {
                ProblemMessage(stringResource(R.string.feature_history_offline), Modifier.padding(24.dp), onRetry)
            }
            is HabitUiState.Ready -> {
                val h = state.habit
                // Fetched after the page slid in: the title and months fade in as they come.
                item(key = "title") {
                    Column(Modifier.animateItem().widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(h.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                        Text(
                            stringResource(R.string.feature_history_since, h.routine, monthDay(h.from)),
                            color = RoutineTheme.colors.muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                items(months(h), key = { it.first.toString() }) { (first, last) -> Month(h, first, last, Modifier.animateItem()) }
            }
        }
    }
}

/** The months it has days in, the latest first: each from its first day shown to its last. */
internal fun months(h: HabitHistory): List<Pair<LocalDate, LocalDate>> {
    val out = mutableListOf<Pair<LocalDate, LocalDate>>()
    var last = h.to
    while (last >= h.from) {
        val start = last.withDayOfMonth(1)
        out += maxOf(start, h.from) to last
        last = start.minusDays(1)
    }
    return out
}

@Composable
private fun Month(h: HabitHistory, first: LocalDate, last: LocalDate, modifier: Modifier = Modifier) {
    val colors = RoutineTheme.colors
    val locale = LocalConfiguration.current.locales[0]
    val states = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }
        .map { h.days.getOrNull(ChronoUnit.DAYS.between(h.from, it).toInt()) ?: HabitDay.None }.toList()
    val done = states.count { it == HabitDay.Done }
    val of = done + states.count { it == HabitDay.Missed }
    val pattern = when {
        locale.language == "ja" -> if (first.year == h.to.year) "M月" else "y年M月"
        first.year == h.to.year -> "LLLL"
        else -> "LLLL y"
    }
    val name = first.format(DateTimeFormatter.ofPattern(pattern, locale))
    val said = stringResource(R.string.feature_history_habit, "${h.name}, $name", done, of)
    RoutinePanel(modifier.widthIn(max = 560.dp).fillMaxWidth()) {
        Column(Modifier.padding(RoutineSpacing.Panel), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                if (of > 0) {
                    Text(stringResource(R.string.feature_history_done_of, done, of), color = colors.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Column(Modifier.clearAndSetSemantics { contentDescription = said }, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row {
                    // The week starts on Sunday.
                    for (d in listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.dropLast(1)) {
                        Text(
                            d.getDisplayName(TextStyle.SHORT, locale).take(2),
                            Modifier.weight(1f),
                            color = colors.muted,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                // Blank cells up to the first day's weekday, then the days, a week a row.
                val cells = List(first.dayOfWeek.value % 7) { HabitDay.None to false } + states.map { it to true }
                cells.chunked(7).forEach { week ->
                    Row {
                        for (i in 0 until 7) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                val (state, day) = week.getOrNull(i) ?: (HabitDay.None to false)
                                var dot = Modifier.size(14.dp).clip(CircleShape)
                                // Today not done yet looks like a day not done, as in History.
                                if (day) {
                                    when (state) {
                                        HabitDay.Done -> dot = dot.background(colors.done)
                                        HabitDay.Missed, HabitDay.Today -> dot = dot.background(colors.sunken)
                                        HabitDay.None -> {}
                                    }
                                }
                                Box(dot)
                            }
                        }
                    }
                }
            }
            h.moves.filter { it.day in first..last }.forEach {
                Text(stringResource(R.string.feature_history_moved, it.from, monthDay(it.day)), color = colors.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** e.g. "Sep 22" (or "9月22日"). */
@Composable
private fun monthDay(day: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    return day.format(DateTimeFormatter.ofPattern(if (locale.language == "ja") "M月d日" else "MMM d", locale))
}
