package pl.poznan.pyrtransit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DepartureBoard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.ui.designsystem.PyrBottomSheet
import pl.poznan.pyrtransit.ui.designsystem.PyrTokens
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.timePickerDayHeader
import pl.poznan.pyrtransit.ui.localization.timePickerHourHeader
import pl.poznan.pyrtransit.ui.localization.timePickerMinuteHeader
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Шторка выбора режима (`Odjazd` / `Przyjazd`), даты и времени (`Dzień | Godzina | Minuta`)
 * с 5-строчным барабаном, единой центральной рамкой выделения, разделителем `:` и кнопкой `Resetuj`.
 *
 * Адаптируется ко всем темам и визуальным стилям приложения (`ORIGINAL`, `LIQUID_GLASS`, `BIMBA_BUS`, Dark/Light)
 * через дизайн-токены [PyrTokens] и [adaptiveDialogContainerColor].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannedTimePickerBottomSheet(
    initial: PlannedTime,
    onDismiss: () -> Unit,
    onResetNow: () -> Unit,
    onConfirm: (PlannedTime) -> Unit,
    maxFutureDays: Int = 14
) {
    val s = LocalStrings.current
    val tokens = PyrTokens.current
    val isGlass = isLiquidGlassTheme
    val isZtm = isZtmPoznanTheme

    val warsawZone = remember { ZoneId.of("Europe/Warsaw") }
    val today = remember { LocalDate.now(warsawZone) }
    val now = remember { LocalTime.now(warsawZone) }
    val initialMinutes = (initial.timeSec ?: now.toSecondOfDay()) / 60
    val initialDate = initial.resolveDate(today)

    val dateOptions = remember(today, maxFutureDays) {
        val safeMax = maxFutureDays.coerceAtLeast(1)
        (0..safeMax).map { today.plusDays(it.toLong()) }
    }
    val locale = remember(s.localeTag) { Locale.forLanguageTag(s.localeTag) }
    val wheelDateFmt = remember(locale) { DateTimeFormatter.ofPattern("EEE d MMM", locale) }
    val dateLabels = remember(dateOptions, s.todayLabel, wheelDateFmt) {
        dateOptions.mapIndexed { idx, date ->
            if (idx == 0) {
                s.todayLabel
            } else {
                date.format(wheelDateFmt).replaceFirstChar { it.titlecase(locale) }
            }
        }
    }
    val hourLabels = remember { (0..23).map { String.format(Locale.US, "%02d", it) } }
    val minuteLabels = remember { (0..59).map { String.format(Locale.US, "%02d", it) } }

    var mode by remember { mutableStateOf(initial.mode) }
    var selectedDateIdx by remember {
        mutableIntStateOf(dateOptions.indexOf(initialDate).coerceIn(0, dateOptions.lastIndex))
    }
    var selectedHour by remember { mutableIntStateOf((initialMinutes / 60) % 24) }
    var selectedMinute by remember { mutableIntStateOf(initialMinutes % 60) }
    var resetTrigger by remember { mutableIntStateOf(0) }

    // Адаптивная палитра под все стили (ORIGINAL / LIQUID_GLASS / BIMBA_BUS) и темы (Dark / Light)
    val sheetBg = adaptiveDialogContainerColor()
    val capsuleBg = if (isGlass) {
        tokens.surfaceInput.copy(alpha = if (tokens.isDark) 0.72f else 0.78f)
    } else {
        tokens.surfaceInput
    }
    val capsuleBorder = tokens.borderSubtle.copy(alpha = if (isGlass) 0.80f else 0.65f)
    val activeTabBg = if (tokens.isDark) {
        when {
            isZtm -> Color(0xFF0A6B38)
            isGlass -> Color(0xFF1A7A4C)
            else -> Color(0xFF166534)
        }
    } else {
        tokens.accentPrimary
    }
    val activeTabContent = Color.White
    val inactiveTabContent = tokens.textSecondary
    val headerTextColor = tokens.textSecondary.copy(alpha = if (tokens.isDark) 0.85f else 0.90f)
    val highlightBg = when {
        isGlass && tokens.isDark -> tokens.surfaceElevated.copy(alpha = 0.70f)
        isGlass -> tokens.surfaceInput.copy(alpha = 0.65f)
        tokens.isDark -> tokens.surfaceElevated.copy(alpha = 0.92f)
        else -> tokens.surfaceInput.copy(alpha = 0.78f)
    }
    val highlightBorder = when {
        isGlass -> tokens.accentPrimary.copy(alpha = if (tokens.isDark) 0.38f else 0.32f)
        else -> tokens.borderSubtle
    }
    val resetTextColor = tokens.accentPrimary
    val primaryTextColor = tokens.textPrimary

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    PyrBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Верхняя панель: сегментированный переключатель [Odjazd | Przyjazd] + Resetuj
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    modifier = Modifier.weight(1f, fill = false),
                    shape = RoundedCornerShape(50),
                    color = capsuleBg,
                    border = BorderStroke(1.dp, capsuleBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            TimeQueryMode.DEPART_AT to s.departAtLabel,
                            TimeQueryMode.ARRIVE_BY to s.arriveByLabel
                        ).forEach { (tabMode, tabLabel) ->
                            val selected = mode == tabMode
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) activeTabBg else Color.Transparent)
                                    .clickable { mode = tabMode }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DepartureBoard,
                                    contentDescription = null,
                                    tint = if (selected) activeTabContent else inactiveTabContent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = tabLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (selected) activeTabContent else inactiveTabContent
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s.resetLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = resetTextColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val currentNow = LocalTime.now(warsawZone)
                            mode = TimeQueryMode.DEPART_AT
                            selectedDateIdx = 0
                            selectedHour = currentNow.hour
                            selectedMinute = currentNow.minute
                            resetTrigger++
                            onResetNow()
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            // 2. Заголовки колонок (Dzień | Godzina | Minuta) + 3-колоночный барабан
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.timePickerDayHeader(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = headerTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1.65f)
                    )
                    Text(
                        text = s.timePickerHourHeader(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = headerTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(0.70f)
                    )
                    Spacer(modifier = Modifier.weight(0.18f))
                    Text(
                        text = s.timePickerMinuteHeader(),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = headerTextColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(0.70f)
                    )
                }

                val itemHeight = 46.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight * 5),
                    contentAlignment = Alignment.Center
                ) {
                    // Единая центральная скруглённая плашка выделения с тонкой рамкой
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight),
                        shape = RoundedCornerShape(14.dp),
                        color = highlightBg,
                        border = BorderStroke(1.dp, highlightBorder)
                    ) {}

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WheelPickerColumn(
                            items = dateLabels,
                            selectedIndex = selectedDateIdx,
                            resetTrigger = resetTrigger,
                            onSelectedIndexChange = { selectedDateIdx = it },
                            itemHeight = itemHeight,
                            textColor = primaryTextColor,
                            modifier = Modifier.weight(1.65f)
                        )
                        WheelPickerColumn(
                            items = hourLabels,
                            selectedIndex = selectedHour,
                            resetTrigger = resetTrigger,
                            onSelectedIndexChange = { selectedHour = it },
                            itemHeight = itemHeight,
                            textColor = primaryTextColor,
                            modifier = Modifier.weight(0.70f)
                        )
                        Box(
                            modifier = Modifier
                                .weight(0.18f)
                                .height(itemHeight),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = ":",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = primaryTextColor,
                                maxLines = 1
                            )
                        }
                        WheelPickerColumn(
                            items = minuteLabels,
                            selectedIndex = selectedMinute,
                            resetTrigger = resetTrigger,
                            onSelectedIndexChange = { selectedMinute = it },
                            itemHeight = itemHeight,
                            textColor = primaryTextColor,
                            modifier = Modifier.weight(0.70f)
                        )
                    }
                }
            }

            // 3. Нижние кнопки действий: акцентная Zapisz + текстовая Anuluj
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val pickedDate = dateOptions.getOrElse(selectedDateIdx) { today }
                        val epochDay = if (pickedDate == today) null else pickedDate.toEpochDay()
                        onConfirm(
                            PlannedTime(
                                mode = mode,
                                timeSec = selectedHour * 3600 + selectedMinute * 60,
                                dateEpochDay = epochDay
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accentPrimary,
                        contentColor = tokens.onAccentPrimary
                    )
                ) {
                    Text(
                        text = s.saveLabel,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = s.cancelLabel,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryTextColor
                    )
                }
            }
        }
    }
}

@Composable
private fun WheelPickerColumn(
    items: List<String>,
    selectedIndex: Int,
    resetTrigger: Int,
    onSelectedIndexChange: (Int) -> Unit,
    itemHeight: Dp,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    val safeInitial = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    LaunchedEffect(resetTrigger) {
        if (resetTrigger > 0) {
            listState.animateScrollToItem(selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
        }
    }

    val centerIndex by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
            layoutInfo.visibleItemsInfo
                .minByOrNull { kotlin.math.abs((it.offset + it.size / 2) - viewportCenter) }
                ?.index
                ?.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                ?: safeInitial
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centerIndex }.collect { idx ->
            onSelectedIndexChange(idx)
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight * 2),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(itemHeight * 5)
    ) {
        itemsIndexed(items) { index, label ->
            val distance = kotlin.math.abs(index - centerIndex)
            val alpha = when (distance) {
                0 -> 1f
                1 -> 0.58f
                else -> 0.24f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable {
                        scope.launch { listState.animateScrollToItem(index) }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = if (distance == 0) 18.sp else 16.5.sp,
                    fontWeight = if (distance == 0) FontWeight.Bold else FontWeight.Normal,
                    color = textColor.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
