package com.vishguard.android.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vishguard.android.data.StatusLevel

class WarningActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "Suspicious correlation detected"

        setContent {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.errorContainer) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("WARNING", style = MaterialTheme.typography.headlineLarge)
                    Text("Do NOT share OTP", style = MaterialTheme.typography.headlineSmall)
                    Text("End call now", style = MaterialTheme.typography.headlineSmall)
                    Text("Why: $reason", style = MaterialTheme.typography.bodyLarge)

                    ChecklistRow("Secure email")
                    ChecklistRow("Secure bank")
                    ChecklistRow("Change password")
                    ChecklistRow("Revoke sessions")

                    Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Dismiss")
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_REASON = "reason"

        fun maybeLaunch(context: Context, status: StatusLevel, reason: String) {
            if (status != StatusLevel.HIGH && status != StatusLevel.CRITICAL) return
            val intent = Intent(context, WarningActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_REASON, reason)
            }
            context.startActivity(intent)
        }
    }
}

@androidx.compose.runtime.Composable
private fun ChecklistRow(label: String) {
    val checked = remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked.value, onCheckedChange = { checked.value = it })
        Text(label)
    }
}
