package com.voiceclicker2

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private var mic by mutableStateOf(false)
    private var overlay by mutableStateOf(false)
    private var access by mutableStateOf(false)

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        overlay = Settings.canDrawOverlays(this)
        access = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
                    Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(12.dp)) {
                        Text("Voice Clicker setup", style = MaterialTheme.typography.headlineMedium)
                        Step("1. Microphone", mic) { ask.launch(Manifest.permission.RECORD_AUDIO) }
                        Step("2. Display over other apps", overlay) {
                            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                        }
                        Step("3. Accessibility service", access) {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        val prefs = getSharedPreferences("p", MODE_PRIVATE)
                        var url by remember { mutableStateOf(prefs.getString("url", "")!!) }
                        var pass by remember { mutableStateOf(prefs.getString("pass", "")!!) }
                        var jitter by remember { mutableStateOf(prefs.getBoolean("jitter", true)) }
                        OutlinedTextField(url, { url = it; prefs.edit().putString("url", it.trim()).apply() },
                            Modifier.fillMaxWidth(), label = { Text("Vercel link") }, singleLine = true)
                        OutlinedTextField(pass, { pass = it; prefs.edit().putString("pass", it).apply() },
                            Modifier.fillMaxWidth(), label = { Text("App password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation())
                        Row {
                            Checkbox(jitter, { jitter = it; prefs.edit().putBoolean("jitter", it).apply() })
                            Text("Human-like jitter", Modifier.padding(top = 12.dp))
                        }
                        Button(
                            onClick = { startForegroundService(Intent(this@MainActivity, OverlayService::class.java)) },
                            enabled = mic && overlay && access,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Start floating mic") }
                    }
                }
            }
        }
    }

    @Composable
    private fun Step(name: String, done: Boolean, onClick: () -> Unit) {
        OutlinedButton(onClick, Modifier.fillMaxWidth()) { Text(if (done) "$name ✓" else name) }
    }
}
