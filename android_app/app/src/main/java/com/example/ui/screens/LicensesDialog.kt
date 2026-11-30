package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.i18n.LocalStrings
import com.example.ui.theme.LocalDashColors

/** one library the app carries: its name, what it does here, its license and where it comes from */
private data class OssLib(val name: String, val use: String, val license: String, val url: String)

private const val APACHE = "Apache License 2.0"

/** the libraries inside the APK (app/build.gradle.kts); build and test tools are not shipped and are not listed */
private val LIBS = listOf(
    OssLib("AndroidX Core, Activity, Lifecycle, Navigation, DataStore", "Android app framework", APACHE, "https://developer.android.com/jetpack/androidx"),
    OssLib("Jetpack Compose (UI, Material 3, Material Icons)", "The whole interface", APACHE, "https://developer.android.com/jetpack/compose"),
    OssLib("CameraX", "The camera for the pairing QR code", APACHE, "https://developer.android.com/training/camerax"),
    OssLib("Kotlin standard library", "The language's runtime", APACHE, "https://github.com/JetBrains/kotlin"),
    OssLib("kotlinx.coroutines", "Background work", APACHE, "https://github.com/Kotlin/kotlinx.coroutines"),
    OssLib("kotlinx.serialization", "JSON with the PC", APACHE, "https://github.com/Kotlin/kotlinx.serialization"),
    OssLib("OkHttp and Okio (Square)", "Wi-Fi connection to the PC", APACHE, "https://github.com/square/okhttp"),
    OssLib("Google ML Kit Barcode Scanning", "Reads the pairing QR code, on the phone", "ML Kit Terms of Service", "https://developers.google.com/ml-kit/terms"),
)

/**
 * Settings > About > Open-source licenses: every library the app carries, with its license and its project's
 * link, and the full text of the Apache License 2.0 (assets/licenses/apache-2.0.txt), as that license asks.
 */
@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    var showText by remember { mutableStateOf(false) }
    val apache = remember {
        runCatching { context.assets.open("licenses/apache-2.0.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(22.dp), color = colors.card,
            modifier = Modifier.padding(16.dp).widthIn(max = 720.dp).fillMaxWidth().fillMaxSize(0.92f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(strings.osTitle, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                Spacer(Modifier.height(6.dp))
                Text(strings.osIntro, color = colors.muted, fontSize = 12.5.sp)
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(LIBS) { lib ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lib.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }.padding(horizontal = 8.dp, vertical = 8.dp)) {
                            Text(lib.name, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(lib.use, color = colors.muted, fontSize = 12.sp)
                            Text("${lib.license} · ${lib.url}", color = colors.accent, fontSize = 11.5.sp)
                        }
                        HorizontalDivider(color = colors.line.copy(alpha = 0.5f))
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        Text(if (showText) strings.osHide else strings.osShow, color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { showText = !showText }.padding(8.dp))
                    }
                    if (showText) item {
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.text.copy(alpha = 0.05f)).padding(10.dp)) {
                            Text(apache, color = colors.muted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(strings.osClose, color = colors.accent) }
                }
            }
        }
    }
}
