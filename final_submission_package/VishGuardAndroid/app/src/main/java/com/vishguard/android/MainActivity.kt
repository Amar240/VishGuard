package com.vishguard.android

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vishguard.android.data.IncidentRepository
import com.vishguard.android.data.StatusLevel
import com.vishguard.android.ui.WarningActivity
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var telephonyManager: TelephonyManager? = null
    private var phoneStateListener: PhoneStateListener? = null
    private var lastCallState = TelephonyManager.CALL_STATE_IDLE
    private val phoneStatePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startPhoneStateMonitoring()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensurePhoneStateMonitoring()

        setContent {
            AppRoot()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        phoneStateListener?.let { listener ->
            telephonyManager?.listen(listener, PhoneStateListener.LISTEN_NONE)
        }
    }

    private fun ensurePhoneStateMonitoring() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_PHONE_STATE
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (!granted) {
            phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            return
        }

        startPhoneStateMonitoring()
    }

    @Suppress("DEPRECATION")
    private fun startPhoneStateMonitoring() {
        telephonyManager = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        phoneStateListener = object : PhoneStateListener() {
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                if (state == TelephonyManager.CALL_STATE_OFFHOOK && lastCallState != TelephonyManager.CALL_STATE_OFFHOOK) {
                    IncidentRepository.onCallStarted(phoneNumber)
                    if (IncidentRepository.autoSyncEnabled) {
                        IncidentRepository.startLiveAutopilot { _, _ ->
                            runOnUiThread {
                                WarningActivity.maybeLaunch(
                                    this@MainActivity,
                                    IncidentRepository.statusLevel,
                                    IncidentRepository.statusReason
                                )
                            }
                        }
                    }
                }

                if (state == TelephonyManager.CALL_STATE_IDLE &&
                    (lastCallState == TelephonyManager.CALL_STATE_OFFHOOK ||
                        lastCallState == TelephonyManager.CALL_STATE_RINGING)
                ) {
                    if (IncidentRepository.autoSyncEnabled) {
                        IncidentRepository.stopLiveAutopilot()
                    }
                    IncidentRepository.onCallEnded()
                }

                lastCallState = state
            }
        }

        telephonyManager?.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE)
    }
}

@Composable
private fun AppRoot() {
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onEnableNotifications = { nav.navigate("notification_access") },
                onTimeline = { nav.navigate("timeline") },
                onAutomation = { nav.navigate("automation") }
            )
        }
        composable("timeline") {
            TimelineScreen(onBack = { nav.popBackStack() })
        }
        composable("notification_access") {
            NotificationAccessScreen(onBack = { nav.popBackStack() })
        }
        composable("automation") {
            AutomationScreen(onBack = { nav.popBackStack() })
        }
    }
}

@Composable
private fun HomeScreen(
    onEnableNotifications: () -> Unit,
    onTimeline: () -> Unit,
    onAutomation: () -> Unit
) {
    val context = LocalContext.current
    val callRisk = IncidentRepository.currentCallRisk
    val atoRisk = IncidentRepository.currentAtoRisk
    val status = IncidentRepository.statusLevel
    val reason = IncidentRepository.statusReason
    val latestEvents = IncidentRepository.events.take(5)

    LaunchedEffect(status, reason) {
        WarningActivity.maybeLaunch(context, status, reason)
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("VishGuard Dashboard", style = MaterialTheme.typography.headlineSmall)

            RiskCard("Current Call Risk", "$callRisk/100")
            RiskCard("Current ATO Risk", "$atoRisk/100")
            StatusBadge(status)
            Text("Why: $reason")
            Text("Auto-sync: ${if (IncidentRepository.autoSyncEnabled) "ON" else "OFF"}")
            Text("Sync status: ${IncidentRepository.lastSyncMessage}")
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Captured Speech", fontWeight = FontWeight.Bold)
                    Text(IncidentRepository.latestTranscript)
                }
            }

            Button(onClick = onAutomation, modifier = Modifier.fillMaxWidth()) {
                Text("Automation Settings")
            }
            Button(onClick = onEnableNotifications, modifier = Modifier.fillMaxWidth()) {
                Text("Enable Notification Access")
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Latest Timeline")
                TextButton(onClick = onTimeline) { Text("View all") }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(latestEvents, key = { it.id }) { event ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("${event.formattedTime()} - ${event.type}", fontWeight = FontWeight.Bold)
                            Text(event.detail)
                            if (event.simulated) Text("SIMULATED", color = Color(0xFFB00020))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var laptopUrl by remember { mutableStateOf(IncidentRepository.laptopBaseUrl) }
    var micSecondsText by remember { mutableStateOf(IncidentRepository.micCaptureSeconds.toString()) }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Automation Settings", style = MaterialTheme.typography.headlineSmall)
            Text("Set laptop URL on same Wi-Fi. Example: http://192.168.1.50:8000")

            OutlinedTextField(
                value = laptopUrl,
                onValueChange = { laptopUrl = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Laptop API Base URL") }
            )

            OutlinedTextField(
                value = micSecondsText,
                onValueChange = { micSecondsText = it.filter { ch -> ch.isDigit() } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Mic Capture Seconds (45-60)") }
            )

            Button(
                onClick = {
                    IncidentRepository.updateLaptopBaseUrl(laptopUrl)
                    val parsed = micSecondsText.toIntOrNull()
                    if (parsed == null) {
                        scope.launch { snackbarHostState.showSnackbar("Enter valid seconds (45-60)") }
                        return@Button
                    }
                    IncidentRepository.updateMicCaptureSeconds(parsed)
                    scope.launch { snackbarHostState.showSnackbar("Saved URL") }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Settings")
            }

            Button(
                onClick = {
                    val enable = !IncidentRepository.autoSyncEnabled
                    IncidentRepository.updateAutoSyncEnabled(enable)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (enable) "Auto-sync enabled" else "Auto-sync disabled"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (IncidentRepository.autoSyncEnabled) "Disable Auto-sync" else "Enable Auto-sync")
            }

            Text("Status: ${IncidentRepository.lastSyncMessage}")
            Text("Current mic capture: ${IncidentRepository.micCaptureSeconds}s")
            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun ImportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var payload by remember { mutableStateOf("") }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Import Call Intelligence JSON", style = MaterialTheme.typography.headlineSmall)

            OutlinedTextField(
                value = payload,
                onValueChange = { payload = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
                label = { Text("Paste JSON") }
            )

            Button(
                onClick = {
                    val result = IncidentRepository.importCallIntel(payload)
                    if (result.isSuccess) {
                        WarningActivity.maybeLaunch(context, IncidentRepository.statusLevel, IncidentRepository.statusReason)
                        scope.launch { snackbarHostState.showSnackbar("Imported successfully") }
                    } else {
                        scope.launch { snackbarHostState.showSnackbar("Import failed: ${result.exceptionOrNull()?.message}") }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Import")
            }

            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun TimelineScreen(onBack: () -> Unit) {
    val events = IncidentRepository.events
    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Text("Incident Timeline", style = MaterialTheme.typography.headlineSmall)
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(events, key = { it.id }) { event ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("${event.formattedTime()} - ${event.type}", fontWeight = FontWeight.Bold)
                            Text(event.detail)
                            event.sourcePackage?.let { Text("pkg: $it") }
                            if (event.simulated) Text("SIMULATED", color = Color(0xFFB00020))
                        }
                    }
                }
            }
            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun NotificationAccessScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val isEnabled = NotificationManagerCompat.getEnabledListenerPackages(context)
        .contains(context.packageName)

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Enable Notification Access", style = MaterialTheme.typography.headlineSmall)
            Text("1) Tap the button below")
            Text("2) Find VishGuard in the list")
            Text("3) Enable access")
            Text(
                if (isEnabled) "Status: Enabled" else "Status: Not enabled",
                fontWeight = FontWeight.Bold
            )

            Button(
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open Notification Access Settings")
            }

            TextButton(onClick = onBack) { Text("Back") }
        }
    }
}

@Composable
private fun RiskCard(label: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label)
            Text(value, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
private fun StatusBadge(status: StatusLevel) {
    val color = when (status) {
        StatusLevel.LOW -> Color(0xFF2E7D32)
        StatusLevel.MEDIUM -> Color(0xFFF9A825)
        StatusLevel.HIGH -> Color(0xFFEF6C00)
        StatusLevel.CRITICAL -> Color(0xFFC62828)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(color)
            .padding(12.dp)
            .clickable { },
        horizontalArrangement = Arrangement.Center
    ) {
        Text("Status: $status", color = Color.White, fontWeight = FontWeight.Bold)
    }
}
