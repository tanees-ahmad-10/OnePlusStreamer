package com.oneplusstreamer

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.oneplusstreamer.capture.CaptureService
import com.oneplusstreamer.ui.theme.StreamerTheme

data class LaunchableApp(val packageName: String, val label: String, val icon: Drawable)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StreamerTheme { StreamerApp(this) } }
    }
}

private enum class Tab(val label: String) { HOME("Home"), STUDIO("Studio"), SETTINGS("Settings") }

private fun hasUsageAccess(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
}

private fun loadLaunchableApps(context: Context): List<LaunchableApp> {
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        .mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            if (packageName == context.packageName) return@mapNotNull null
            LaunchableApp(packageName, info.loadLabel(context.packageManager).toString(), info.loadIcon(context.packageManager))
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

@Composable
private fun StreamerApp(activity: Activity) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var studioPage by remember { mutableStateOf("Capture") }
    var captureActive by remember { mutableStateOf(false) }
    var rtmpStatus by remember { mutableStateOf(activity.getSharedPreferences("streamer_settings", Context.MODE_PRIVATE).getString("rtmp_status", "Stopped") ?: "Stopped") }
    var rtmpMessage by remember { mutableStateOf(activity.getSharedPreferences("streamer_settings", Context.MODE_PRIVATE).getString("rtmp_message", "") ?: "") }

    DisposableEffect(activity) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == com.oneplusstreamer.stream.RtmpStreamingService.ACTION_STATUS) {
                    rtmpStatus = intent.getStringExtra(com.oneplusstreamer.stream.RtmpStreamingService.EXTRA_STATUS).orEmpty()
                    rtmpMessage = intent.getStringExtra(com.oneplusstreamer.stream.RtmpStreamingService.EXTRA_MESSAGE).orEmpty()
                }
            }
        }
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(com.oneplusstreamer.stream.RtmpStreamingService.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { activity.unregisterReceiver(receiver) }
    }
    val preferences = remember(activity) { activity.getSharedPreferences("streamer_settings", Context.MODE_PRIVATE) }
    var selectedPackage by remember { mutableStateOf(preferences.getString("selected_package", "").orEmpty()) }
    var captureWholeDisplay by remember { mutableStateOf(preferences.getBoolean("capture_whole_display", false)) }
    var recordLocally by remember { mutableStateOf(preferences.getBoolean("record_local", true)) }
    var usageAccess by remember { mutableStateOf(hasUsageAccess(activity)) }
    val apps = remember(activity) { loadLaunchableApps(activity) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) usageAccess = hasUsageAccess(activity)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val prefs = activity.getSharedPreferences("streamer_settings", Context.MODE_PRIVATE)
            val target = if (captureWholeDisplay) "" else selectedPackage
            val intent = Intent(activity, CaptureService::class.java)
                .putExtra(CaptureService.EXTRA_RESULT, result.data)
                .putExtra(CaptureService.EXTRA_TARGET_PACKAGE, target)
                .putExtra(CaptureService.EXTRA_RECORD_LOCAL, recordLocally)
                .putExtra(CaptureService.EXTRA_RESOLUTION, prefs.getString("resolution", "720p") ?: "720p")
                .putExtra(CaptureService.EXTRA_FPS, prefs.getInt("fps", 30))
                .putExtra(CaptureService.EXTRA_BITRATE, prefs.getInt("bitrate_mbps", 4))
            ContextCompat.startForegroundService(activity, intent)
            captureActive = true
        }
    }

    var pendingRtmpsEndpoint by remember { mutableStateOf("") }
    val rtmpsProjectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null && pendingRtmpsEndpoint.isNotBlank()) {
            val streamIntent = Intent(activity, com.oneplusstreamer.stream.RtmpStreamingService::class.java)
                .putExtra(com.oneplusstreamer.stream.RtmpStreamingService.EXTRA_PROJECTION, result.data)
                .putExtra(com.oneplusstreamer.stream.RtmpStreamingService.EXTRA_ENDPOINT, pendingRtmpsEndpoint)
            ContextCompat.startForegroundService(activity, streamIntent)
        }
    }

    fun beginCapture() {
        if (!captureWholeDisplay && selectedPackage.isBlank()) {
            tab = Tab.STUDIO
            studioPage = "Capture"
            return
        }
        if (!captureWholeDisplay && !hasUsageAccess(activity)) {
            usageAccess = false
            activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            return
        }
        val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                listOf(Tab.HOME, Tab.STUDIO, Tab.SETTINGS).forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = { Icon(when (item) { Tab.HOME -> Icons.Default.Home; Tab.STUDIO -> Icons.Default.Tune; Tab.SETTINGS -> Icons.Default.Settings }, contentDescription = item.label) },
                        label = { Text(item.label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (rtmpStatus != "Stopped") RtmpStatusPanel(rtmpStatus, rtmpMessage) {
                activity.startService(Intent(activity, com.oneplusstreamer.stream.RtmpStreamingService::class.java).setAction(com.oneplusstreamer.stream.RtmpStreamingService.ACTION_STOP))
            }
            when (tab) {
            Tab.HOME -> HomeScreen(
                Modifier, captureActive,
                targetName = if (captureWholeDisplay) "Entire display" else apps.firstOrNull { it.packageName == selectedPackage }?.label ?: "No app selected",
                recordLocally = recordLocally,
                onStart = { beginCapture() },
                onStop = {
                    activity.startService(Intent(activity, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
                    captureActive = false
                },
                onStudio = { tab = Tab.STUDIO; studioPage = "Capture" }
            )
            Tab.STUDIO -> StudioScreen(
                Modifier, studioPage, { studioPage = it },
                apps, selectedPackage, { value ->
                    selectedPackage = value
                    preferences.edit().putString("selected_package", value).commit()
                },
                captureWholeDisplay, { value ->
                    captureWholeDisplay = value
                    preferences.edit().putBoolean("capture_whole_display", value).commit()
                },
                recordLocally, { value ->
                    recordLocally = value
                    preferences.edit().putBoolean("record_local", value).commit()
                }, usageAccess,
                { activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }, preferences,
                { server, streamKey ->
                    val base = server.trim().trimEnd('/')
                    val secret = streamKey.trim()
                    if (base.startsWith("rtmps://", ignoreCase = true) && secret.isNotBlank()) {
                        pendingRtmpsEndpoint = "$base/$secret"
                        val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        rtmpsProjectionLauncher.launch(manager.createScreenCaptureIntent())
                    }
                }
            )
            Tab.SETTINGS -> SettingsScreen(Modifier)
            }
        }
    }
}

@Composable
private fun RtmpStatusPanel(status: String, message: String, onStop: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("YOUTUBE STREAM", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(status.uppercase(), color = if (status == "Live") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onStop) { Text(if (status == "Failed") "Dismiss" else "Stop stream") }
        }
    }
}

@Composable
private fun HomeScreen(
    modifier: Modifier, active: Boolean, targetName: String, recordLocally: Boolean,
    onStart: () -> Unit, onStop: () -> Unit, onStudio: () -> Unit
) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 28.dp, bottom = 24.dp)) {
        item {
            Text("OP STREAMER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("Your gameplay studio.", style = MaterialTheme.typography.headlineMedium)
            Text("OnePlus 8 IN2019 • Stealth mode", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SESSION STATUS", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AssistChip(onClick = {}, label = { Text(if (active) "CAPTURING" else "OFFLINE") })
                    }
                    Text(if (active) "Capture session active" else "Ready when you are", style = MaterialTheme.typography.titleLarge)
                    Text("Target: $targetName", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (recordLocally) "Local MP4 recording enabled" else "Capture only — local recording disabled", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = if (active) onStop else onStart, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(if (active) "Stop capture" else "Start capture")
                    }
                    TextButton(onClick = onStudio) { Text("Capture settings") }
                }
            }
        }
        item { SectionTitle("CAPTURE BEHAVIOUR") }
        item { MetricCard("Selected app", targetName, "Only write frames while this app is foreground") }
        item { MetricCard("Background handling", "Auto-pause", "Leaving the selected app pauses the local recording") }
        item { MetricCard("Local storage", if (recordLocally) "MP4 enabled" else "Disabled", "Movies/OnePlusStreamer") }
        item { MetricCard("Publishing", "Not connected", "RTMPS transport is a separate feature") }
        item { Text("Android 11 uses display capture. Frames are discarded outside the selected app; this is not native per-window capture.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun StudioScreen(
    modifier: Modifier, page: String, onPage: (String) -> Unit,
    apps: List<LaunchableApp>, selectedPackage: String, onSelectPackage: (String) -> Unit,
    captureWholeDisplay: Boolean, onCaptureWholeDisplay: (Boolean) -> Unit,
    recordLocally: Boolean, onRecordLocally: (Boolean) -> Unit,
    usageAccess: Boolean, onGrantUsageAccess: () -> Unit,
    preferences: android.content.SharedPreferences,
    onStartStream: (String, String) -> Unit
) {
    val pages = listOf("Capture", "Setup", "Quality", "Overlays", "Audio")
    var endpoint by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var resolution by remember { mutableStateOf(preferences.getString("resolution", "720p") ?: "720p") }
    var fps by remember { mutableStateOf(preferences.getInt("fps", 30).toString()) }
    var bitrate by remember { mutableStateOf(preferences.getInt("bitrate_mbps", 4).toString()) }
    var settingsSaved by remember { mutableStateOf(false) }
    var overlayText by remember { mutableStateOf("YOUR CHANNEL") }
    var mic by remember { mutableStateOf(false) }
    var internalAudio by remember { mutableStateOf(true) }
    var appPickerOpen by remember { mutableStateOf(false) }
    val selectedLabel = apps.firstOrNull { it.packageName == selectedPackage }?.label ?: "Choose an app"

    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 26.dp, bottom = 24.dp)) {
        item { Text("STUDIO", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge); Text("Stream configuration", style = MaterialTheme.typography.headlineMedium) }
        item {
            ScrollableTabRow(selectedTabIndex = pages.indexOf(page).coerceAtLeast(0), containerColor = MaterialTheme.colorScheme.background, edgePadding = 0.dp) {
                pages.forEach { p -> Tab(selected = page == p, onClick = { onPage(p) }, text = { Text(p) }) }
            }
        }
        when (page) {
            "Capture" -> {
                item { FieldLabel("Capture source") }
                item { SettingToggle("Capture entire display", "Record everything visible on screen. No app foreground filtering.", captureWholeDisplay, onCaptureWholeDisplay) }
                if (!captureWholeDisplay) {
                    item {
                        OutlinedButton(onClick = { appPickerOpen = true }, modifier = Modifier.fillMaxWidth().height(58.dp)) {
                            Text("$selectedLabel  ▾")
                        }
                        if (selectedPackage.isNotBlank()) Text(selectedPackage, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Usage Access", style = MaterialTheme.typography.titleMedium)
                                Text(if (usageAccess) "Granted — app foreground detection is ready." else "Required to pause recording when you leave the selected app.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = onGrantUsageAccess, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (usageAccess) "Open Usage Access settings" else "Grant Usage Access")
                                }
                            }
                        }
                    }
                }
                item { SettingToggle("Save local recording", "Save MP4 in Movies/OnePlusStreamer.", recordLocally, onRecordLocally) }
                item { MetricCard("Capture mode", if (captureWholeDisplay) "Entire display" else "Selected app", if (captureWholeDisplay) "All visible screen content is recorded." else "Recording pauses outside the selected app.") }
            }
            "Setup" -> {
                item { FieldLabel("RTMPS server URL"); OutlinedTextField(endpoint, { endpoint = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("rtmps://a.rtmps.youtube.com/...") }, singleLine = true) }
                item { FieldLabel("Stream key"); OutlinedTextField(key, { key = it }, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), placeholder = { Text("Enter stream key") }, singleLine = true) }
                item { Text("The stream key is kept only in this screen's memory. Do not share screenshots showing it.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                item {
                    Button(
                        onClick = { onStartStream(endpoint, key) },
                        enabled = endpoint.startsWith("rtmps://", ignoreCase = true) && key.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("Start YouTube stream") }
                }
                item { Text("Screen capture permission is requested before publishing. The first RTMPS milestone streams screen video and supported internal playback audio; live performance must be tested on the IN2019.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
            "Quality" -> {
                item { FieldLabel("Resolution"); ChoiceRow(listOf("480p", "720p", "1080p"), resolution) { resolution = it } }
                item { FieldLabel("Frame rate"); ChoiceRow(listOf("30", "60"), fps) { fps = it } }
                item { FieldLabel("Bitrate (Mbps)"); OutlinedTextField(bitrate, { bitrate = it.filter(Char::isDigit).take(2) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) }
                item { Text("These values are applied to the hardware encoder when the next capture starts. 1080p and 60 FPS depend on encoder support and sustained thermals.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                item {
                    Button(
                        onClick = {
                            val mbps = bitrate.toIntOrNull()?.coerceIn(1, 20) ?: 4
                            preferences.edit()
                                .putString("resolution", resolution)
                                .putInt("fps", fps.toIntOrNull()?.coerceIn(15, 60) ?: 30)
                                .putInt("bitrate_mbps", mbps)
                                .putString("selected_package", selectedPackage)
                                .putBoolean("capture_whole_display", captureWholeDisplay)
                                .putBoolean("record_local", recordLocally)
                                .commit()
                            bitrate = mbps.toString()
                            settingsSaved = true
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("Save settings") }
                }
                if (settingsSaved) item { Text("Settings saved. They will be used for the next capture.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
            }
            "Overlays" -> {
                item { FieldLabel("Text overlay"); OutlinedTextField(overlayText, { overlayText = it }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
                item { Text("V1 supports text and static PNG/WebP overlays configured before streaming. Image import, positioning and GPU composition are not implemented yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                item { OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) { Text("Add image — coming in compositor implementation") } }
            }
            "Audio" -> {
                item { SettingToggle("Internal audio", "Capture app playback where Android and the source app allow it.", internalAudio) { internalAudio = it } }
                item { SettingToggle("Microphone", "Optional voice input; runtime permission will be requested when integrated.", mic) { mic = it } }
                item { Text("PUBG Mobile may restrict playback capture. Compatibility must be verified on the IN2019.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    if (appPickerOpen) {
        AlertDialog(
            onDismissRequest = { appPickerOpen = false },
            title = { Text("Choose capture app") },
            text = {
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelectPackage(app.packageName); appPickerOpen = false }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                bitmap = remember(app.icon) { app.icon.toBitmap(width = 48, height = 48).asImageBitmap() },
                                contentDescription = null,
                                modifier = Modifier.size(36.dp)
                            )
                            RadioButton(selected = selectedPackage == app.packageName, onClick = { onSelectPackage(app.packageName); appPickerOpen = false })
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { appPickerOpen = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 28.dp, bottom = 24.dp)) {
        item { Text("SETTINGS", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge); Text("Preferences & diagnostics", style = MaterialTheme.typography.headlineMedium) }
        item { MetricCard("Device target", "OnePlus 8 IN2019", "Android 11 • Snapdragon 865") }
        item { MetricCard("Local recordings", "Movies/OnePlusStreamer", "MP4 files are stored in shared device storage") }
        item { MetricCard("Privacy", "Target-app filtering", "Frames outside the selected app are not saved") }
        item { Text("Build 1.1.0 • App capture and local recording", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun MetricCard(title: String, value: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable private fun SectionTitle(text: String) { Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge) }
@Composable private fun FieldLabel(text: String) { Text(text, style = MaterialTheme.typography.titleSmall) }
@Composable private fun ChoiceRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { option -> FilterChip(selected == option, { onSelect(option) }, label = { Text(option) }) } }
}
@Composable private fun SettingToggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleMedium); Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Switch(checked, onChange)
        }
    }
}
