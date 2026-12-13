package com.hitesh.stampingkpi

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import java.io.File

class MainActivity : ComponentActivity() {
    /** Text shared into the app (e.g. WhatsApp messages via Share). */
    private val shared = mutableStateOf<String?>(null)

    private fun takeShared(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
        val text = if (uri != null) readSharedFile(uri) else intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!text.isNullOrBlank()) shared.value = text
    }

    /** Exported WhatsApp chats arrive as a .txt file, sometimes inside a .zip. */
    private fun readSharedFile(uri: android.net.Uri): String? = try {
        contentResolver.openInputStream(uri)?.use { input ->
            val bytes = input.readBytes()
            val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
            if (!isZip) String(bytes, Charsets.UTF_8)
            else java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
                var found: String? = null
                while (found == null) {
                    val e = z.nextEntry ?: break
                    if (e.name.endsWith(".txt", ignoreCase = true)) found = String(z.readBytes(), Charsets.UTF_8)
                }
                found
            }
        }
    } catch (e: Exception) {
        android.widget.Toast.makeText(this, "Couldn't read the shared file", android.widget.Toast.LENGTH_LONG).show()
        null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) takeShared(intent)
        val store = Store(File(filesDir, "kpi.json"))
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                var data by remember { mutableStateOf(store.load()) }
                val update: ((AppData) -> AppData) -> Unit = { change ->
                    val next = change(data)
                    data = next
                    store.save(next)
                }
                var tab by rememberSaveable { mutableIntStateOf(0) }
                val sharedText = shared.value
                LaunchedEffect(sharedText) { if (!sharedText.isNullOrBlank()) tab = 2 }
                val tabs = listOf("Dashboard" to Icons.Filled.Home, "Entry" to Icons.Filled.Edit, "Individual" to Icons.Filled.Build, "Masters" to Icons.Filled.Settings)
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            tabs.forEachIndexed { i, (label, icon) ->
                                NavigationBarItem(
                                    selected = tab == i,
                                    onClick = { tab = i },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                ) { pad ->
                    Box(Modifier.padding(pad)) {
                        when (tab) {
                            0 -> DashboardScreen(data)
                            1 -> EntryScreen(data, update)
                            2 -> IndividualScreen(data, update, sharedText) { shared.value = null }
                            else -> MastersScreen(data, update)
                        }
                    }
                }
            }
        }
    }
}
