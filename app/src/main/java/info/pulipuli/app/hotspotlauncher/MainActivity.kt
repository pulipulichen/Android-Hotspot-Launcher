package info.pulipuli.app.hotspotlauncher

import android.app.LocaleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val controller get() = (application as HotspotApplication).controller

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
                AppScreen(
                    state, theme,
                    onTheme = {
                        preferences.edit().putString("theme", it).apply()
                        theme = it
                    },
                    language = appLanguage(),
                    onLanguage = ::setLanguage,
                    onPower = controller::toggle,
                    onRetry = controller::retry,
                    onDuration = controller::setMinutes,
                    openSystemHotspot = ::openSystemHotspot,
                    openAlarms = ::openAlarms,
                    openLink = { openIntent(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
                )
            }
        }
        if (savedInstanceState == null && intent.isLauncherIntent()) controller.launchOrResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.isLauncherIntent()) controller.launchOrResume()
    }

    override fun onResume() {
        super.onResume()
        controller.refresh()
    }

    private fun Intent?.isLauncherIntent() =
        this?.action == Intent.ACTION_MAIN && hasCategory(Intent.CATEGORY_LAUNCHER)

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

private enum class Page { HOTSPOT, SETTINGS, ABOUT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScreen(
    state: HotspotUiState,
    theme: String,
    onTheme: (String) -> Unit,
    language: String,
    onLanguage: (String) -> Unit,
    onPower: () -> Unit,
    onRetry: () -> Unit,
    onDuration: (Int) -> Unit,
    openSystemHotspot: () -> Unit,
    openAlarms: () -> Unit,
    openLink: (String) -> Unit
) {
    var page by rememberSaveable { mutableStateOf(Page.HOTSPOT) }
    val goBack = { page = if (page == Page.ABOUT) Page.SETTINGS else Page.HOTSPOT }
    BackHandler(page != Page.HOTSPOT, onBack = goBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(when (page) {
                        Page.HOTSPOT -> R.string.app_name
                        Page.SETTINGS -> R.string.settings
                        Page.ABOUT -> R.string.about
                    }))
                },
                navigationIcon = {
                    if (page != Page.HOTSPOT) IconButton(onClick = goBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (page == Page.HOTSPOT) IconButton(onClick = { page = Page.SETTINGS }) {
                        Icon(Icons.Filled.Settings, stringResource(R.string.settings))
                    }
                }
            )
        }
    ) { insets ->
        Box(
            Modifier.fillMaxSize().padding(insets),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                when (page) {
                    Page.HOTSPOT -> HotspotScreen(state, onPower, onRetry, onDuration, openSystemHotspot, openAlarms)
                    Page.SETTINGS -> {
                        Choice(R.string.language, language, listOf(
                            "" to R.string.system_default, "en" to R.string.language_en,
                            "zh-TW" to R.string.language_zh_tw, "zh-CN" to R.string.language_zh_cn,
                            "ja" to R.string.language_ja
                        ), onLanguage)
                        Choice(R.string.theme, theme, listOf(
                            "system" to R.string.system_default, "light" to R.string.theme_light,
                            "dark" to R.string.theme_dark
                        ), onTheme)
                        OutlinedButton(onClick = { page = Page.ABOUT }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.about))
                        }
                    }
                    Page.ABOUT -> AboutScreen(openLink)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HotspotScreen(
    state: HotspotUiState,
    onPower: () -> Unit,
    onRetry: () -> Unit,
    onDuration: (Int) -> Unit,
    openSystemHotspot: () -> Unit,
    openAlarms: () -> Unit
) {
    var custom by rememberSaveable { mutableStateOf(false) }
    val enabled = state.hotspot == ApState.ON
    val transition = state.busy ?: state.hotspot
    val busy = transition == ApState.STARTING || transition == ApState.STOPPING
    val status = when (transition) {
        ApState.ON -> R.string.status_on
        ApState.OFF -> R.string.status_off
        ApState.STARTING -> R.string.status_starting
        ApState.STOPPING -> R.string.status_stopping
        ApState.UNKNOWN -> R.string.status_unknown
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(
            onClick = onPower,
            enabled = !busy,
            shape = CircleShape,
            colors = if (enabled) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
            modifier = Modifier.sizeIn(minWidth = 132.dp, minHeight = 104.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(R.drawable.ic_power), contentDescription = null)
                Text(stringResource(if (enabled) R.string.turn_off else R.string.turn_on), textAlign = TextAlign.Center)
            }
        }
        Text(stringResource(status), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (enabled) state.ssid?.let { Text(stringResource(R.string.ssid, it), textAlign = TextAlign.Center) }
    }

    state.error?.let {
        val message = when (it) {
            HotspotError.SHIZUKU -> stringResource(R.string.error_shizuku)
            HotspotError.PERMISSION -> stringResource(R.string.error_permission)
            HotspotError.START -> state.errorCode?.let { code ->
                stringResource(R.string.error_start_code, code)
            } ?: stringResource(R.string.error_start)
            HotspotError.STOP -> stringResource(R.string.error_stop)
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(message, color = MaterialTheme.colorScheme.onSurface)
                TextButton(onClick = onRetry, enabled = !busy) { Text(stringResource(R.string.retry)) }

            }
        }
    }

    val presets = listOf(
        30 to R.string.preset_30m, 60 to R.string.preset_1h, 120 to R.string.preset_2h,
        240 to R.string.preset_4h, 480 to R.string.preset_8h, 0 to R.string.unlimited
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.timer_title), style = MaterialTheme.typography.titleLarge)
            val remaining = rememberRemaining(state.deadline)
            val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
            val value = when {
                enabled && state.deadline != 0L -> String.format(
                    locale, "%02d:%02d:%02d", remaining / 3600, remaining / 60 % 60, remaining % 60
                )
                state.minutes == 0 -> stringResource(R.string.unlimited)
                else -> stringResource(R.string.duration_hours_minutes, state.minutes / 60, state.minutes % 60)
            }
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(when {
                enabled && state.minutes == 0 -> R.string.timer_stays_on
                enabled -> R.string.timer_turns_off
                else -> R.string.timer_next_start
            }))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((minutes, label) in presets) {
                    FilterChip(
                        selected = state.minutes == minutes, onClick = { onDuration(minutes) },
                        label = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            OutlinedButton(onClick = { custom = true }) { Text(stringResource(R.string.custom_duration)) }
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
        onDuration(it)
        custom = false
    })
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
private fun Choice(label: Int, selected: String, options: List<Pair<String, Int>>, update: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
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
private const val PRIVACY = "https://pulipulichen.github.io/Android-APP-Privacy-Policies/info.pulipuli.app.hotspotlauncher/"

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
