package info.pulipuli.app.hotspotlauncher

import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val controller get() = (application as HotspotApplication).controller
    private var pendingAutoStart = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(preferences.getString("theme", "system") ?: "system") }
            val context = LocalContext.current
            val dark = when (theme) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            val colors = when {
                Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
                Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
                dark -> darkColorScheme(primary = Color(0xFF85D7EA), secondary = Color(0xFFAFC8EC))
                else -> lightColorScheme(primary = Color(0xFF00677C), secondary = Color(0xFF455E82))
            }
            MaterialTheme(colorScheme = colors) {
                val state by controller.state.collectAsStateWithLifecycle()
                var askToTurnOffWifi by remember { mutableStateOf(false) }
                val requestPower: (Boolean) -> Unit = { on ->
                    val current = controller.state.value
                    if (on && current.mode == ControlMode.ACCESSIBILITY && current.accessConnected &&
                        current.hotspot != ApState.ON && isSamsung() &&
                        context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
                    ) {
                        askToTurnOffWifi = true
                    } else {
                        controller.requestPower(on)
                    }
                }
                if (askToTurnOffWifi) {
                    AlertDialog(
                        onDismissRequest = { askToTurnOffWifi = false },
                        title = { Text(stringResource(R.string.access_allow_wifi_off_title)) },
                        text = { Text(stringResource(R.string.access_allow_wifi_off_message)) },
                        confirmButton = {
                            TextButton(onClick = {
                                askToTurnOffWifi = false
                                controller.requestPower(on = true, allowWifiOff = true)
                            }) { Text(stringResource(R.string.access_allow_wifi_off_action)) }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                askToTurnOffWifi = false
                                controller.requestPower(on = true)
                            }) { Text(stringResource(R.string.access_confirm_manually)) }
                        }
                    )
                }
                AppScreen(
                    state, theme,
                    onTheme = {
                        preferences.edit().putString("theme", it).apply()
                        theme = it
                    },
                    language = appLanguage(),
                    onLanguage = ::setLanguage,
                    onPower = requestPower,
                    onMode = controller::setMode,
                    onShizukuPermission = controller::requestShizukuPermission,
                    openShizuku = ::openShizuku,
                    onConsent = controller::acceptAccessibility,
                    onSetupDone = controller::finishSetup,
                    openAccessibility = { openIntent(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    openAppInfo = {
                        openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    },
                    onRetry = { requestPower(controller.retryTargetIsOn()) },
                    onDuration = controller::setMinutes,
                    openSystemHotspot = ::openSystemHotspot,
                    openAlarms = ::openAlarms,
                    openLink = { openIntent(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                )
            }
        }
        pendingAutoStart = savedInstanceState == null && intent.isDirectLaunch()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.isDirectLaunch()) pendingAutoStart = true
    }

    override fun onResume() {
        super.onResume()
        controller.refresh()
    }

    override fun onPostResume() {
        super.onPostResume()
        // Consume a launch only once, after the Activity is visible. Ordinary
        // resumes (including returning from Quick Settings) must not start it.
        if (pendingAutoStart) {
            pendingAutoStart = false
            controller.launchOrResume()
        }
    }

    private fun Intent?.isDirectLaunch(): Boolean {
        if (this == null || flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        return action == Intent.ACTION_MAIN ||
            (action == null && component?.className == MainActivity::class.java.name)
    }

    private fun appLanguage(): String = if (Build.VERSION.SDK_INT >= 33) {
        getSystemService(LocaleManager::class.java)!!.applicationLocales[0]?.toLanguageTag().orEmpty()
    } else {
        AppCompatDelegate.getApplicationLocales()[0]?.toLanguageTag().orEmpty()
    }

    private fun setLanguage(tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            getSystemService(LocaleManager::class.java)!!.applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }
    }

    private fun openShizuku() {
        val manager = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        val guide = Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/guide/setup/"))
        if (manager == null) openIntent(guide) else openIntent(manager, guide)
    }

    private fun openSystemHotspot() = openIntent(
        Intent("android.settings.TETHER_SETTINGS"),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS)
    )

    private fun openAlarms() {
        if (Build.VERSION.SDK_INT >= 31) {
            openIntent(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
    }

    private fun openIntent(vararg choices: Intent) {
        for (choice in choices) {
            try {
                startActivity(choice)
                return
            } catch (_: ActivityNotFoundException) {
                // Try the next system settings action, if available.
            } catch (_: SecurityException) {
                // Some manufacturers restrict particular settings activities.
            }
        }
        Toast.makeText(this, R.string.cannot_open_link, Toast.LENGTH_SHORT).show()
    }
}

private enum class Page(val title: Int) {
    HOTSPOT(R.string.app_name), SETTINGS(R.string.settings), ABOUT(R.string.about), SETUP(R.string.access_setup)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScreen(
    state: HotspotUiState,
    theme: String,
    onTheme: (String) -> Unit,
    language: String,
    onLanguage: (String) -> Unit,
    onPower: (Boolean) -> Unit,
    onMode: (ControlMode) -> Unit,
    onShizukuPermission: () -> Unit,
    openShizuku: () -> Unit,
    onConsent: () -> Unit,
    onSetupDone: () -> Unit,
    openAccessibility: () -> Unit,
    openAppInfo: () -> Unit,
    onRetry: () -> Unit,
    onDuration: (Int, Boolean) -> Unit,
    openSystemHotspot: () -> Unit,
    openAlarms: () -> Unit,
    openLink: (String) -> Unit
) {
    var page by rememberSaveable { mutableStateOf(Page.HOTSPOT) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val selectPage: (Page) -> Unit = {
        page = it
        if (drawer.isOpen) scope.launch { drawer.close() }
    }
    val navigation: @Composable () -> Unit = {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (destination in listOf(Page.HOTSPOT, Page.SETTINGS, Page.ABOUT)) {
                NavigationDrawerItem(
                    label = { Text(stringResource(if (destination == Page.HOTSPOT) R.string.hotspot_page else destination.title)) },
                    selected = page == destination || page == Page.SETUP && destination == Page.SETTINGS,
                    onClick = { selectPage(destination) }
                )
            }
        }
    }
    val content: @Composable (Boolean) -> Unit = { compact ->
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(page.title)) },
                    navigationIcon = {
                        if (compact) IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Filled.Menu, stringResource(R.string.open_navigation))
                        }
                    }
                )
            }
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
                key(page) {
                    Column(
                        Modifier.widthIn(max = 560.dp).fillMaxWidth()
                            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (page) {
                            Page.HOTSPOT -> HotspotScreen(
                                state, onPower, onMode, onShizukuPermission, openShizuku,
                                onRetry, onDuration, openSystemHotspot, openAlarms
                            ) { page = Page.SETUP }
                            Page.SETTINGS -> {
                                ControlModeChoice(state, onMode)
                                if (state.mode == ControlMode.ACCESSIBILITY) {
                                    Text(stringResource(if (state.accessConnected) R.string.access_connected else R.string.access_disconnected))
                                    OutlinedButton(onClick = { page = Page.SETUP }, modifier = Modifier.fillMaxWidth()) {
                                        Text(stringResource(R.string.access_setup))
                                    }
                                    TextButton(onClick = openAccessibility) {
                                        Text(stringResource(R.string.access_open_settings))
                                    }
                                }
                                Choice(R.string.language, language, listOf(
                                    "" to R.string.system_default, "en" to R.string.language_en,
                                    "zh-TW" to R.string.language_zh_tw, "zh-CN" to R.string.language_zh_cn,
                                    "ja" to R.string.language_ja
                                ), update = onLanguage)
                                Choice(R.string.theme, theme, listOf(
                                    "system" to R.string.system_default, "light" to R.string.theme_light,
                                    "dark" to R.string.theme_dark
                                ), update = onTheme)
                            }
                            Page.ABOUT -> AboutScreen(openLink)
                            Page.SETUP -> AccessibilitySetup(
                                state, onConsent, openAccessibility, openAppInfo,
                                openAlarms, openSystemHotspot, onPower, onRetry
                            ) {
                                onSetupDone()
                                page = Page.HOTSPOT
                            }
                        }
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        BackHandler(page != Page.HOTSPOT && (wide || !drawer.isOpen)) {
            page = Page.HOTSPOT
        }
        if (wide) {
            PermanentNavigationDrawer(
                drawerContent = { PermanentDrawerSheet(Modifier.widthIn(max = 224.dp)) { navigation() } }
            ) { content(false) }
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                drawerContent = { ModalDrawerSheet(drawer) { navigation() } }
            ) { content(true) }
        }
    }
}

private fun ControlMode.label(): Int =
    if (this == ControlMode.ACCESSIBILITY) R.string.mode_accessibility else R.string.mode_shizuku

private fun ApState.label(): Int = when (this) {
    ApState.ON -> R.string.status_on
    ApState.OFF -> R.string.status_off
    ApState.STARTING -> R.string.status_starting
    ApState.STOPPING -> R.string.status_stopping
    ApState.UNKNOWN -> R.string.status_unknown
}

@Composable
private fun HotspotScreen(
    state: HotspotUiState,
    onPower: (Boolean) -> Unit,
    onMode: (ControlMode) -> Unit,
    onShizukuPermission: () -> Unit,
    openShizuku: () -> Unit,
    onRetry: () -> Unit,
    onDuration: (Int, Boolean) -> Unit,
    openSystemHotspot: () -> Unit,
    openAlarms: () -> Unit,
    openSetup: () -> Unit
) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val enabled = state.hotspot == ApState.ON
    val transition = state.busy ?: state.hotspot
    val busy = transition == ApState.STARTING || transition == ApState.STOPPING
    val needsSetup = state.mode == ControlMode.ACCESSIBILITY && (!state.setupComplete || !state.accessConnected)
    val needsShizuku = state.mode == ControlMode.SHIZUKU && state.shizukuStatus != ShizukuStatus.READY
    val startShizuku = state.shizukuStatus == ShizukuStatus.OFFLINE || state.error == HotspotError.PERMISSION
    val onPrimary: () -> Unit = when {
        needsSetup -> openSetup
        needsShizuku && startShizuku -> openShizuku
        needsShizuku -> onShizukuPermission
        else -> { { onPower(!enabled) } }
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onPrimary,
            enabled = !busy && !state.permissionPending,
            shape = CircleShape,
            colors = if (enabled) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
            modifier = Modifier.sizeIn(minWidth = 132.dp, minHeight = 104.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_power), contentDescription = null)
                Text(stringResource(when {
                    needsSetup -> R.string.access_setup
                    needsShizuku && startShizuku -> R.string.shizuku_open
                    needsShizuku -> R.string.shizuku_authorize
                    enabled -> R.string.turn_off
                    else -> R.string.turn_on
                }), textAlign = TextAlign.Center)
            }
        }
        Text(stringResource(state.statusLabel()), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (state.awaitingWifiConfirmation) Text(stringResource(R.string.access_confirm_wifi), textAlign = TextAlign.Center)
        if (enabled && transition == ApState.ON) {
            state.ssid?.let { Text(stringResource(R.string.ssid, it), textAlign = TextAlign.Center) }
        }
        if (transition == ApState.UNKNOWN && !needsSetup && !needsShizuku) {
            TextButton(onClick = { onPower(false) }) { Text(stringResource(R.string.turn_off)) }
        }
    }

    ControlModeChoice(state, onMode)
    if (needsShizuku && state.error == null) {
        Text(stringResource(if (startShizuku) R.string.error_shizuku else R.string.error_permission))
    }
    ActionError(state, onRetry.takeUnless { needsSetup || needsShizuku })

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.timer_title), style = MaterialTheme.typography.titleLarge)
            val remaining = rememberRemaining(state.deadline)
            val expired = state.deadline != 0L && remaining == 0L
            val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
            val value = when {
                state.deadline != 0L -> String.format(
                    locale, "%02d:%02d:%02d", remaining / 3600, remaining / 60 % 60, remaining % 60
                )
                state.minutes == 0 -> stringResource(R.string.unlimited)
                else -> stringResource(R.string.duration_hours_minutes, state.minutes / 60, state.minutes % 60)
            }
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(when {
                expired -> R.string.timer_expired
                enabled && state.minutes == 0 -> R.string.timer_stays_on
                state.deadline != 0L -> if (state.mode == ControlMode.ACCESSIBILITY) {
                    R.string.access_timer_turns_off
                } else R.string.timer_turns_off
                else -> R.string.timer_next_start
            }))
            DurationOptions(state.minutes, state.customDuration, { onDuration(it, false) }) {
                custom = true
            }
            if (!state.exactAlarm && state.minutes != 0) {
                Text(stringResource(R.string.alarms_hint), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = openAlarms) { Text(stringResource(R.string.alarms_enable)) }
            }
        }
    }
    OutlinedButton(onClick = openSystemHotspot, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.system_hotspot))
    }
    if (custom) CustomDuration(state.minutes, { custom = false }, {
        onDuration(it, true)
        custom = false
    })
}

private fun HotspotUiState.statusLabel(): Int =
    if (awaitingWifiConfirmation) R.string.access_waiting_confirmation else (busy ?: hotspot).label()

@Composable
private fun ControlModeChoice(state: HotspotUiState, onMode: (ControlMode) -> Unit) {
    Choice(R.string.mode_label, state.mode.name, ControlMode.entries.map { it.name to it.label() },
        enabled = state.busy == null && !state.permissionPending) { onMode(ControlMode.valueOf(it)) }
}

@Composable
private fun ActionError(state: HotspotUiState, retry: (() -> Unit)?) {
    val error = state.error ?: return
    val message = when (error) {
        HotspotError.ACCESSIBILITY -> stringResource(R.string.access_disconnected)
        HotspotError.UNLOCK -> stringResource(R.string.access_unlock)
        HotspotError.SHIZUKU -> stringResource(R.string.error_shizuku)
        HotspotError.PERMISSION -> stringResource(R.string.error_permission)
        HotspotError.PANEL_NOT_OPENED -> stringResource(R.string.access_panel_not_opened)
        HotspotError.TILE_NOT_FOUND -> stringResource(R.string.access_tile_not_found)
        HotspotError.CONFIRMATION_TIMEOUT -> stringResource(R.string.access_confirmation_timeout)
        HotspotError.CANCELLED -> stringResource(R.string.access_start_cancelled)
        HotspotError.START -> state.errorCode?.let { stringResource(R.string.error_start_code, it) }
            ?: stringResource(if (state.mode == ControlMode.ACCESSIBILITY) R.string.access_error_start else R.string.error_start)
        HotspotError.STOP -> stringResource(
            if (state.mode == ControlMode.ACCESSIBILITY) R.string.access_error_stop else R.string.error_stop
        )
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(message)
            if (retry != null) {
                TextButton(onClick = retry, enabled = state.busy == null && !state.permissionPending) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
    }
}

private val durationPresets = listOf(
    30 to R.string.preset_30m, 60 to R.string.preset_1h, 120 to R.string.preset_2h,
    240 to R.string.preset_4h, 480 to R.string.preset_8h, 0 to R.string.unlimited
)

@Composable
private fun DurationOptions(minutes: Int, customSelected: Boolean, onDuration: (Int) -> Unit, openCustom: () -> Unit) {
    val selectedPreset = !customSelected && durationPresets.any { it.first == minutes }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 88.dp * fontScale * 3 + 16.dp -> 3
            maxWidth >= 88.dp * fontScale * 2 + 8.dp -> 2
            else -> 1
        }
        Layout(
            content = {
                for ((preset, label) in durationPresets) {
                    DurationOption(stringResource(label), selectedPreset && minutes == preset) { onDuration(preset) }
                }
                val label = if (selectedPreset) stringResource(R.string.custom_duration) else
                    stringResource(R.string.custom_selected, minutes / 60, minutes % 60)
                DurationOption(label, !selectedPreset, openCustom)
            },
            modifier = Modifier.fillMaxWidth()
        ) { measurables, constraints ->
            val gap = 8.dp.roundToPx()
            val width = constraints.maxWidth
            val available = (width - gap * (columns - 1)).coerceAtLeast(0)
            val cellWidths = List(columns) { available / columns + if (it < available % columns) 1 else 0 }
            val presets = measurables.dropLast(1)
            val height = presets.mapIndexed { index, item ->
                item.minIntrinsicHeight(cellWidths[index % columns])
            }.maxOrNull()?.coerceAtLeast(48.dp.roundToPx()) ?: 48.dp.roundToPx()
            val cells = presets.mapIndexed { index, item ->
                item.measure(Constraints.fixed(cellWidths[index % columns], height))
            }
            val custom = measurables.last().measure(Constraints(minWidth = width, maxWidth = width))
            val customY = ((cells.size + columns - 1) / columns) * (height + gap)
            layout(width, customY + custom.height) {
                cells.forEachIndexed { index, cell ->
                    val column = index % columns
                    val x = cellWidths.take(column).sum() + column * gap
                    cell.placeRelative(x, (index / columns) * (height + gap))
                }
                custom.placeRelative(0, customY)
            }
        }
    }
}

@Composable
private fun DurationOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = onClick, shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.secondaryContainer else colors.surface,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, if (selected) colors.secondary else colors.outline),
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        Box(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AccessibilitySetup(
    state: HotspotUiState,
    onConsent: () -> Unit,
    openAccessibility: () -> Unit,
    openAppInfo: () -> Unit,
    openAlarms: () -> Unit,
    openSystemHotspot: () -> Unit,
    onPower: (Boolean) -> Unit,
    retry: () -> Unit,
    finish: () -> Unit
) {
    var step by rememberSaveable { mutableStateOf(if (state.setupComplete) 3 else if (state.accessConsent) 1 else 0) }
    val titles = listOf(R.string.access_consent_title, R.string.access_service_title, R.string.access_tile_title, R.string.access_test_title)
    Text(stringResource(titles[step]), style = MaterialTheme.typography.headlineSmall)
    when (step) {
        0 -> {
            Text(stringResource(R.string.access_disclosure))
            Button(onClick = {
                onConsent()
                step = 1
            }) { Text(stringResource(R.string.access_agree)) }
        }
        1 -> {
            Text(stringResource(R.string.access_service_help))
            Text(stringResource(if (state.accessConnected) R.string.access_connected else R.string.access_disconnected))
            Button(onClick = openAccessibility) { Text(stringResource(R.string.access_open_settings)) }
            if (Build.VERSION.SDK_INT >= 33 && !state.accessConnected) {
                Text(stringResource(R.string.access_sideload))
                TextButton(onClick = openAppInfo) { Text(stringResource(R.string.access_app_info)) }
            }
        }
        2 -> {
            Text(stringResource(R.string.access_tile_help))
            if (!state.exactAlarm) {
                Text(stringResource(R.string.alarms_hint))
                OutlinedButton(onClick = openAlarms) { Text(stringResource(R.string.alarms_enable)) }
            }
        }
        3 -> {
            Text(stringResource(R.string.access_test_help))
            Text(stringResource(state.statusLabel()))
            if (state.awaitingWifiConfirmation) Text(stringResource(R.string.access_confirm_wifi))
            if (!state.accessConnected) {
                Text(stringResource(R.string.access_disconnected))
                OutlinedButton(onClick = openAccessibility) { Text(stringResource(R.string.access_open_settings)) }
            }
            OutlinedButton(onClick = { onPower(true) }, enabled = state.accessConnected && state.busy == null,
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.turn_on)) }
            OutlinedButton(onClick = { onPower(false) }, enabled = state.accessConnected && state.busy == null,
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.turn_off)) }
            ActionError(state, retry)
            TextButton(onClick = openSystemHotspot) { Text(stringResource(R.string.system_hotspot)) }
        }
    }
    if (step > 0) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { step-- }) { Text(stringResource(R.string.back)) }
            if (step == titles.lastIndex) {
                Button(onClick = finish, enabled = state.accessConnected && state.busy == null) {
                    Text(stringResource(R.string.access_done))
                }
            } else {
                Button(onClick = { step++ }, enabled = step != 1 || state.accessConnected) {
                    Text(stringResource(R.string.access_next))
                }
            }
        }
    }
}

@Composable
private fun rememberRemaining(deadline: Long): Long {
    val owner = LocalLifecycleOwner.current
    return produceState(remainingSeconds(deadline, SystemClock.elapsedRealtime()), deadline, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                value = remainingSeconds(deadline, SystemClock.elapsedRealtime())
                if (value > 0) delay(250)
            } while (value > 0)
        }
    }.value
}

@Composable
private fun CustomDuration(initial: Int, close: () -> Unit, confirm: (Int) -> Unit) {
    var hours by rememberSaveable { mutableStateOf((initial / 60).toString()) }
    var minutes by rememberSaveable { mutableStateOf((initial % 60).toString()) }
    val valid = customMinutes(hours.toIntOrNull() ?: 0, minutes.toIntOrNull() ?: 0)
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.custom_duration)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.custom_duration_hint))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hours, onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) hours = it },
                        label = { Text(stringResource(R.string.hours)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = minutes, onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) minutes = it },
                        label = { Text(stringResource(R.string.minutes)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { valid?.let(confirm) }, enabled = valid != null) { Text(stringResource(R.string.apply)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun Choice(
    label: Int, selected: String, options: List<Pair<String, Int>>, enabled: Boolean = true, update: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(options.firstOrNull { it.first == selected }?.second ?: options.first().second))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for ((key, title) in options) {
                    DropdownMenuItem(text = { Text(stringResource(title)) }, onClick = {
                        expanded = false
                        update(key)
                    })
                }
            }
        }
    }
}

private const val PROJECT = "https://github.com/pulipulichen/Android-Hotspot-Launcher"
private const val PRIVACY = "https://pages.pulipuli.info/info.pulipuli.app.hotspotlauncher/"

@Composable
private fun AboutScreen(openLink: (String) -> Unit) {
    Image(painterResource(R.drawable.hotspot_art), null, modifier = Modifier.sizeIn(maxWidth = 88.dp, maxHeight = 88.dp))
    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
    Text(stringResource(R.string.version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
    Text(stringResource(R.string.author))
    val links = listOf(
        R.string.blog to "https://blog.pulipuli.info/",
        R.string.source to PROJECT,
        R.string.report_issue to "$PROJECT/issues",
        R.string.contact to "mailto:pulipuli.chen@gmail.com",
        R.string.privacy to PRIVACY,
        R.string.project_license to "$PROJECT/blob/main/LICENSE",
        R.string.open_source to "$PROJECT/blob/main/THIRD_PARTY_NOTICES.md"
    )
    for ((title, url) in links) {
        TextButton(onClick = { openLink(url) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(title))
        }
    }
}
