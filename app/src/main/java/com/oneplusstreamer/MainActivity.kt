package com.oneplusstreamer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import com.oneplusstreamer.capture.CaptureService
import com.oneplusstreamer.ui.theme.StreamerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { StreamerTheme { StreamerApp(this) } }
    }
}

private enum class Tab(val label: String) { HOME("Home"), STUDIO("Studio"), SETTINGS("Settings") }

@Composable
private fun StreamerApp(activity: Activity) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var studioPage by remember { mutableStateOf("Setup") }
    var captureActive by remember { mutableStateOf(false) }
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(activity, CaptureService::class.java).putExtra(CaptureService.EXTRA_RESULT, result.data)
            ContextCompat.startForegroundService(activity, intent)
            captureActive = true
        }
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
        when (tab) {
            Tab.HOME -> HomeScreen(
                Modifier.padding(padding), captureActive,
                onStart = {
                    val manager = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                },
                onStop = {
                    activity.startService(Intent(activity, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
                    captureActive = false
                },
                onStudio = { tab = Tab.STUDIO }
            )
            Tab.STUDIO -> StudioScreen(Modifier.padding(padding), studioPage, { studioPage = it })
            Tab.SETTINGS -> SettingsScreen(Modifier.padding(padding))
        }
    }
}

@Composable
private fun HomeScreen(modifier: Modifier, active: Boolean, onStart: () -> Unit, onStop: () -> Unit, onStudio: () -> Unit) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 28.dp, bottom = 24.dp)) {
        item {
            Text("ONEPLUS STREAMER", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("Your gameplay studio.", style = MaterialTheme.typography.headlineMedium)
            Text("OnePlus 8 IN2019 • Stealth mode", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SESSION STATUS", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AssistChip(onClick = {}, label = { Text(if (active) "CAPTURE TEST" else "OFFLINE") })
                    }
                    Text(if (active) "Screen capture active" else "Ready when you are", style = MaterialTheme.typography.titleLarge)
                    Text(if (active) "The encoder is being tested locally. No stream is being sent to YouTube yet." else "Configure your destination and quality before connecting the publishing engine.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = if (active) onStop else onStart, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(if (active) "Stop capture test" else "Test screen capture")
                    }
                    TextButton(onClick = onStudio) { Text("Open Studio settings") }
                }
            }
        }
        item { SectionTitle("SYSTEM CHECK") }
        item { MetricCard("Capture", "MediaProjection permission required", "Android screen capture") }
        item { MetricCard("Video", "Hardware H.264", "Encoder capability detection pending") }
        item { MetricCard("Publishing", "Not connected", "RTMPS transport is not implemented yet") }
        item { MetricCard("Thermals", "Monitoring pending", "No temperature threshold is assumed") }
        item {
            Text("Capture test only. This build does not publish a live stream.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun StudioScreen(modifier: Modifier, page: String, onPage: (String) -> Unit) {
    val pages = listOf("Setup", "Quality", "Overlays", "Audio")
    var endpoint by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var resolution by remember { mutableStateOf("720p") }
    var fps by remember { mutableStateOf("30") }
    var bitrate by remember { mutableStateOf("4") }
    var overlayText by remember { mutableStateOf("YOUR CHANNEL") }
    var mic by remember { mutableStateOf(false) }
    var internalAudio by remember { mutableStateOf(true) }
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 26.dp, bottom = 24.dp)) {
        item { Text("STUDIO", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge); Text("Stream configuration", style = MaterialTheme.typography.headlineMedium) }
        item {
            ScrollableTabRow(selectedTabIndex = pages.indexOf(page), containerColor = MaterialTheme.colorScheme.background, edgePadding = 0.dp) {
                pages.forEach { p -> Tab(selected = page == p, onClick = { onPage(p) }, text = { Text(p) }) }
            }
        }
        when (page) {
            "Setup" -> {
                item { FieldLabel("RTMPS server URL"); OutlinedTextField(endpoint, { endpoint = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("rtmps://a.rtmps.youtube.com/...") }, singleLine = true) }
                item { FieldLabel("Stream key"); OutlinedTextField(key, { key = it }, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), placeholder = { Text("Enter stream key") }, singleLine = true) }
                item { Text("Credentials are currently held only in this screen's memory and are not saved or logged. Secure persistent storage is still to be added.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                item { Text("Publishing is not available in this development build.", color = MaterialTheme.colorScheme.error) }
            }
            "Quality" -> {
                item { FieldLabel("Resolution"); ChoiceRow(listOf("480p", "720p", "1080p"), resolution) { resolution = it } }
                item { FieldLabel("Frame rate"); ChoiceRow(listOf("30", "60"), fps) { fps = it } }
                item { FieldLabel("Bitrate (Mbps)"); OutlinedTextField(bitrate, { bitrate = it.filter(Char::isDigit).take(2) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) }
                item { Text("Selected values are UI configuration only. Device encoder support and sustained thermals have not yet been measured.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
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
}

@Composable
private fun SettingsScreen(modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(top = 28.dp, bottom = 24.dp)) {
        item { Text("SETTINGS", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge); Text("Preferences & diagnostics", style = MaterialTheme.typography.headlineMedium) }
        item { MetricCard("Device target", "OnePlus 8 IN2019", "Android 11 • Snapdragon 865") }
        item { MetricCard("Screen awake", "Not yet connected", "Will be held only during active publishing") }
        item { MetricCard("Session history", "No sessions recorded", "Local statistics storage is pending") }
        item { MetricCard("Privacy", "No credentials logged", "No screen or audio recordings are stored") }
        item { Text("Build 1.0.0 • Development foundation", color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
