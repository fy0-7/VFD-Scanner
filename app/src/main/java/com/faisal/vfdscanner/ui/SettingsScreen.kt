package com.faisal.vfdscanner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faisal.vfdscanner.data.CITIES
import com.faisal.vfdscanner.data.Settings
import com.faisal.vfdscanner.sync.AuthException
import com.faisal.vfdscanner.sync.SheetClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Name and city (chosen once) and the link to the team's Google Sheet. */
@Composable
fun SettingsScreen(settings: Settings, firstRun: Boolean, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(settings.name) }
    var city by remember { mutableStateOf(settings.city) }
    var code by remember { mutableStateOf(settings.connectionCode) }
    var test by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var testing by remember { mutableStateOf(false) }

    val parsed = Settings.parseConnection(code)
    val canSave = name.isNotBlank() && city in CITIES && (code.isBlank() || parsed != null)

    Column(
        Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!firstRun) TextButton(onClick = onDone) { Text("‹ Back", fontSize = 16.sp) }
            Text(if (firstRun) "Welcome" else "Settings", fontSize = 26.sp, fontWeight = FontWeight.Black)
        }
        if (firstRun) Text("Set your name and city once. Every scan you log will carry them.", color = Color.Gray)

        OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Your name") })

        Column {
            Text("City", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                CITIES.forEach { c ->
                    FilterChip(
                        selected = city == c, onClick = { city = c },
                        label = { Text(c, fontSize = 16.sp, modifier = Modifier.padding(vertical = 8.dp)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Red, selectedLabelColor = Color.White),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Team Google Sheet", fontWeight = FontWeight.SemiBold)
            Text("Paste the connection code from the Sheet (menu VFD Scanner › Show connection code). " +
                    "Leave empty to keep the log only on this phone.", color = Color.Gray, fontSize = 14.sp)
            OutlinedTextField(code, { code = it; test = null }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Connection code") }, maxLines = 4,
                isError = code.isNotBlank() && parsed == null)
            if (code.isNotBlank() && parsed == null)
                Text("That doesn't look like a connection code. It should start with https://script.google.com/ and contain …/exec#…",
                    color = Red, fontSize = 13.sp)
            if (parsed != null) OutlinedButton(
                enabled = !testing,
                onClick = {
                    testing = true; test = null
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { SheetClient(parsed).ping() } }
                        testing = false
                        test = r.fold(
                            { true to "Connected to \"$it\"" },
                            { false to if (it is AuthException) "Wrong connection code" else "Couldn't reach the Sheet: ${it.message}" },
                        )
                    }
                },
            ) { Text(if (testing) "Testing…" else "Test connection") }
            test?.let { (ok, msg) -> Text(msg, color = if (ok) Green else Red) }
        }

        Button(
            onClick = {
                settings.name = name; settings.city = city; settings.connectionCode = code
                onDone()
            },
            enabled = canSave, modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Red),
        ) { Text("Save", fontWeight = FontWeight.Bold) }
    }
}
