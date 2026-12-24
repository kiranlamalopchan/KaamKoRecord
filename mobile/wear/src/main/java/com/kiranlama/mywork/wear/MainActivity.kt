package com.kiranlama.mywork.wear

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyColumnDefaults
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.dialog.Alert
import androidx.wear.compose.material.dialog.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// The phone's dark palette (src/ui/palette.ts).
private val Brand = Color(0xFF79CFA8)
private val BrandInk = Color(0xFF10261C)
private val Warn = Color(0xFFFCD34D)
private val Danger = Color(0xFFFCA5A5)
private val Muted = Color(0xFFA3A3A3)

class MainActivity : ComponentActivity() {
  private val clock: ClockModel by viewModels()
  private val clockSettings by lazy { getSharedPreferences("clock_settings", MODE_PRIVATE) }
  private var canShowShiftAlerts by mutableStateOf(false)
  // This ComponentActivity does not use FragmentActivity or the Fragment library.
  @SuppressLint("InvalidFragmentVersionForActivityResult")
  private val requestShiftAlerts = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
    refreshShiftAlerts()
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    installSplashScreen()
    super.onCreate(savedInstanceState)
    setContent {
      MaterialTheme(colors = Colors(primary = Brand, onPrimary = BrandInk, error = Danger)) {
        ClockApp(clock, canShowShiftAlerts, ::enableShiftAlerts)
      }
    }
    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.RESUMED) {
        clock.screen.collect { screen ->
          if (screen.signedIn && screen.state?.shift != null && !canShowShiftAlerts &&
            !clockSettings.getBoolean("requested_shift_permission", false)) {
            enableShiftAlerts()
          }
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    refreshShiftAlerts()
    clock.refresh()
  }

  private fun refreshShiftAlerts() {
    canShowShiftAlerts = ShiftActivity.hasPermission(this)
    ShiftActivity.update(this)
  }

  private fun enableShiftAlerts() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    runCatching {
      if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) ||
        !clockSettings.getBoolean("requested_shift_permission", false)) {
        clockSettings.edit().putBoolean("requested_shift_permission", true).apply()
        requestShiftAlerts.launch(Manifest.permission.POST_NOTIFICATIONS)
      } else {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
      }
    }.onFailure {
      Failures.report(it)
      Toast.makeText(this, Failures.describe(it), Toast.LENGTH_SHORT).show()
    }
  }
}

@Composable
private fun ClockApp(clock: ClockModel, canShowShiftAlerts: Boolean, enableShiftAlerts: () -> Unit) {
  val screen by clock.screen.collectAsStateWithLifecycle()
  var picking by remember { mutableStateOf(false) }
  var askClockOut by remember { mutableStateOf(false) }
  val listState = rememberScalingLazyListState()
  // A message opens at its first line; the clock list opens on its timer.
  val messageState = rememberScalingLazyListState(initialCenterItemIndex = 0)
  val state = screen.state
  val message = !screen.signedIn || state == null || state.workplaces.isEmpty()
  // Swiping back from the workplace list returns to the clock, not out of the app.
  BackHandler(enabled = picking) { picking = false }

  Scaffold(
    timeText = { TimeText() },
    positionIndicator = { PositionIndicator(scalingLazyListState = if (message) messageState else listState) },
  ) {
    when {
      !screen.signedIn -> Message(messageState, tr("Sign in on your phone"), tr("Open KaamKoRecord on your phone and sign in. Your watch follows."))
      state == null && screen.problem != null -> Problem(messageState, screen.problem!!) { clock.refresh() }
      state == null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator() }
      state.workplaces.isEmpty() -> Message(messageState, tr("Workplace"), tr("Add a workplace on your phone first."))
      picking -> ClockList(listState) {
        item { Caption(tr("Workplace"), Muted, 13.sp) }
        items(state.workplaces) { place ->
          Chip(
            label = { Text(place.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            onClick = { clock.choose(place.id); picking = false },
            colors = if (place.id == screen.workplace?.id) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
      else -> ClockList(listState) {
        val shift = state.shift
        if (shift == null) offShift(screen, state.workplaces.size > 1, onPick = { picking = true }, onClockIn = clock::clockIn)
        else onShift(screen, clock, onClockOut = { askClockOut = true })
        footer(screen)
        if (shift != null && !canShowShiftAlerts) {
          item { Chip(label = { Text(tr("Enable shift alerts")) }, onClick = enableShiftAlerts) }
        }
        week(screen, clock)
      }
    }
  }

  Dialog(showDialog = askClockOut, onDismissRequest = { askClockOut = false }) {
    Alert(
      title = { Text(tr("Clock out?"), textAlign = TextAlign.Center) },
      negativeButton = {
        Button(onClick = { askClockOut = false }, colors = ButtonDefaults.secondaryButtonColors()) {
          Icon(Icons.Default.Close, contentDescription = tr("Cancel"))
        }
      },
      positiveButton = {
        Button(onClick = { askClockOut = false; clock.clockOut() }, colors = ButtonDefaults.buttonColors(backgroundColor = Danger)) {
          Icon(Icons.Default.Check, contentDescription = tr("Clock out"), tint = Color.Black)
        }
      },
    )
  }
}

private fun ScalingLazyListScope.offShift(screen: Screen, canPick: Boolean, onPick: () -> Unit, onClockIn: () -> Unit) {
  item {
    Chip(
      label = { Text(screen.workplace?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
      secondaryLabel = if (canPick) ({ Text(tr("Workplace"), color = Muted) }) else null,
      onClick = onPick,
      enabled = canPick,
      colors = ChipDefaults.secondaryChipColors(),
      modifier = Modifier.fillMaxWidth(),
    )
  }
  item {
    BigChip(tr("Clock in"), Brand, BrandInk, enabled = screen.workplace != null && !screen.busy, onClick = onClockIn)
  }
}

private fun ScalingLazyListScope.onShift(screen: Screen, clock: ClockModel, onClockOut: () -> Unit) {
  val shift = screen.state?.shift ?: return
  val onBreak = shift.status == "ON_BREAK"
  item { Caption(shift.workplace?.name ?: "", Muted, 13.sp, maxLines = 2) }
  item { Timer(onBreak, clock, shift) }
  item {
    if (onBreak) BigChip(tr("End break"), Brand, BrandInk, enabled = !screen.busy, onClick = clock::endBreak)
    else BigChip(tr("Start break"), Warn, Color.Black, enabled = !screen.busy, onClick = clock::startBreak)
  }
  item { BigChip(tr("Clock out"), Danger.copy(alpha = 0.22f), Danger, enabled = !screen.busy, onClick = onClockOut) }
}

@Composable
private fun Timer(onBreak: Boolean, clock: ClockModel, shift: OpenShift) {
  var tick by remember { mutableLongStateOf(0L) }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      while (true) { tick = System.currentTimeMillis(); delay(1000) }
    }
  }
  @Suppress("UNUSED_EXPRESSION") tick  // read so the timer draws again each second
  val seconds = if (onBreak) clock.breakSeconds() else clock.workedSeconds()
  val caption = if (onBreak) tr("Worked {time}", "time" to hm(clock.workedSeconds()))
    else tr("Since {time}", "time" to (parseInstant(shift.clockIn)?.atZone(ZoneId.systemDefault())
      ?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) ?: ""))
  Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(horizontal = textInset())) {
    Text(if (onBreak) tr("On break") else tr("Working"), color = if (onBreak) Warn else Brand, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    Text(hms(seconds), fontSize = 30.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    Text(caption, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
  }
}

@Composable
private fun BigChip(title: String, fill: Color, ink: Color, enabled: Boolean, onClick: () -> Unit) {
  val view = LocalView.current
  Chip(
    label = { Text(title, color = ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
    onClick = { view.performHapticFeedback(HapticFeedbackConstants.CONFIRM); onClick() },
    enabled = enabled,
    colors = ChipDefaults.chipColors(backgroundColor = fill, contentColor = ink),
    modifier = Modifier.fillMaxWidth(),
  )
}

private fun ScalingLazyListScope.footer(screen: Screen) {
  if (screen.pending.isNotEmpty()) {
    item { Caption(tr("Saved on your watch · Syncing when connected"), Muted, 11.sp) }
  }
  screen.problem?.let { problem ->
    item {
      Caption(problem, Danger, 12.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
  }
}

/**
 * This week at a glance, under the buttons: hours so far and the cap, amber
 * when close, red when over. Small rows of their own, so each one shrinks
 * and moves in from a round screen's edge as it scrolls, like the buttons do.
 */
private fun ScalingLazyListScope.week(screen: Screen, clock: ClockModel) {
  val state = screen.state ?: return
  if (state.weekSeconds == null && state.limit == null) return
  val limit = state.limit
  item {
    minuteTick()
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = textInset(), end = textInset()).semantics(mergeDescendants = true) {},
    ) {
      Text(tr("This week"), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
      clock.weekSeconds()?.let { Text(hm(it), fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
    }
  }
  if (limit == null) {
    item { Caption(tr("No hours limit set"), Muted, 11.sp) }
    return
  }
  item {
    minuteTick()
    val used = clock.limitUsed() ?: return@item
    val colour = limitColour(clock)
    val title = when (limit.period) { "fortnight" -> tr("Fortnightly limit"); "month" -> tr("Monthly limit"); else -> tr("Weekly limit") }
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.fillMaxWidth().padding(start = textInset(), end = textInset()).semantics(mergeDescendants = true) {},
    ) {
      Text(title, color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
      Text(tr("{used} of {cap}", "used" to hm(used), "cap" to hm(limit.capSeconds)), color = colour, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
  }
  item {
    minuteTick()
    val used = clock.limitUsed() ?: return@item
    val left = limit.capSeconds - used
    Caption(if (left >= 0) tr("{time} left", "time" to hm(left)) else tr("{time} over", "time" to hm(-left)), limitColour(clock), 12.sp)
  }
  limit.resetsOn?.let { day -> item { Caption(tr("Resets {day}", "day" to day), Muted, 11.sp) } }
}

private fun limitColour(clock: ClockModel) = when (clock.limitState()) { "over" -> Danger; "close" -> Warn; else -> Muted }

/** Read inside a row that shows hours and minutes, so it draws again every 30 seconds while on screen. */
@Composable
private fun minuteTick(): Long {
  var tick by remember { mutableLongStateOf(0L) }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  LaunchedEffect(lifecycle) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      while (true) { tick = System.currentTimeMillis(); delay(30_000) }
    }
  }
  return tick
}

/**
 * Every screen is one scrolling list, so nothing is ever cut off by a round
 * screen's edge, whatever the font size. The list keeps 10% of the width clear
 * at each side (5.2% is Wear OS's least; at that a full-width button still
 * pokes past the curve when it rests low on a small watch) and leaves room
 * above and below so the first and last item can be scrolled to the middle.
 */
@Composable
private fun ClockList(state: ScalingLazyListState, short: Boolean = false, content: ScalingLazyListScope.() -> Unit) {
  val width = LocalConfiguration.current.screenWidthDp.dp
  ScalingLazyColumn(
    state = state,
    modifier = Modifier.fillMaxSize(),
    // A short message starts below the time and sits in the middle; the clock
    // list centres its timer, as Wear OS lists centre their second row.
    autoCentering = if (short) null else AutoCenteringParams(),
    verticalArrangement = if (short) Arrangement.spacedBy(4.dp, Alignment.CenterVertically) else Arrangement.spacedBy(4.dp, Alignment.Top),
    contentPadding = PaddingValues(horizontal = width * 0.10f, vertical = width * 0.18f),
    // Rows shrink more near the top and bottom, so a button resting at the
    // edge of a small round screen stays inside the curve.
    scalingParams = ScalingLazyColumnDefaults.scalingParams(edgeScale = 0.5f, minTransitionArea = 0.55f, maxTransitionArea = 0.75f),
    content = content,
  )
}

/** Plain text sits further in than buttons: a line has square ends, a chip's are round. */
@Composable
private fun textInset(): Dp {
  val config = LocalConfiguration.current
  return if (config.isScreenRound) config.screenWidthDp.dp * 0.05f else 0.dp
}

@Composable
private fun Caption(
  text: String,
  colour: Color,
  size: androidx.compose.ui.unit.TextUnit,
  modifier: Modifier = Modifier,
  maxLines: Int = Int.MAX_VALUE,
  bold: Boolean = false,
) {
  Text(
    text,
    color = colour,
    fontSize = size,
    fontWeight = if (bold) FontWeight.SemiBold else null,
    textAlign = TextAlign.Center,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier.fillMaxWidth().padding(horizontal = textInset()),
  )
}

@Composable
private fun Message(state: ScalingLazyListState, title: String, text: String) {
  ClockList(state, short = true) {
    item { Caption(title, Color.White, 15.sp, bold = true) }
    item { Caption(text, Muted, 12.sp) }
  }
}

@Composable
private fun Problem(state: ScalingLazyListState, text: String, retry: () -> Unit) {
  ClockList(state, short = true) {
    item { Caption(text, Color.White, 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    item { Chip(label = { Text(tr("Try again")) }, onClick = retry, colors = ChipDefaults.primaryChipColors()) }
  }
}

private fun hms(seconds: Long) = "%d:%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60, seconds % 60)
private fun hm(seconds: Long): String {
  val h = seconds / 3600; val m = (seconds % 3600) / 60
  return when { h > 0 && m > 0 -> "${h}h ${m}m"; h > 0 -> "${h}h"; else -> "${m}m" }
}
