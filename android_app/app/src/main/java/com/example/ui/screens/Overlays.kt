package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.i18n.LocalStrings
import com.example.model.*
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.LocalDashColors
import kotlinx.coroutines.delay

@Composable
fun AskPromptDialog(
    prompt: AskPrompt,
    onAnswer: (String) -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    var remainingSec by remember(prompt.id) {
        val elapsed = ((System.currentTimeMillis() - prompt.receivedAtMs) / 1000L).toInt()
        mutableIntStateOf((prompt.timeout - elapsed).coerceAtLeast(0))
    }

    LaunchedEffect(prompt.id) {
        while (remainingSec > 0) {
            delay(1000L)
            val elapsed = ((System.currentTimeMillis() - prompt.receivedAtMs) / 1000L).toInt()
            remainingSec = (prompt.timeout - elapsed).coerceAtLeast(0)
        }
    }

    AlertDialog(
        onDismissRequest = { /* Keep open until answered or ask_done */ },
        containerColor = colors.card,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = prompt.title.ifBlank { "PC Prompt" },
                    color = colors.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${remainingSec}${strings.secondsLeft}",
                    color = if (remainingSec <= 10) colors.crit else colors.muted,
                    fontSize = 12.sp,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                )
            }
        },
        text = {
            Text(
                text = prompt.text,
                color = colors.text,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
                prompt.options.forEach { opt ->
                    val btnColors = when (opt.style.lowercase()) {
                        "primary" -> ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = Color.White)
                        "danger" -> ButtonDefaults.buttonColors(containerColor = colors.crit, contentColor = Color.White)
                        else -> ButtonDefaults.buttonColors(containerColor = colors.card2, contentColor = colors.text)
                    }
                    Button(
                        onClick = { onAnswer(opt.id) },
                        colors = btnColors,
                        modifier = Modifier.testTag("ask_option_${opt.id}")
                    ) {
                        Text(opt.label)
                    }
                }
            }
        }
    )
}

@Composable
fun ConfirmActionDialog(
    action: ActionItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text(strings.confirmActionTitle, color = colors.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(strings.confirmActionMsg, color = colors.muted, fontSize = 14.sp)
                Text(action.name, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = colors.crit, contentColor = Color.White),
                modifier = Modifier.testTag("confirm_action_button")
            ) {
                Text(strings.confirm)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel, color = colors.muted)
            }
        }
    )
}

@Composable
fun AuthFullScreenCard(
    authState: AuthState,
    onRetry: () -> Unit,
    onDisconnect: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background.copy(alpha = 0.94f))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.card)
                .border(1.dp, colors.line, RoundedCornerShape(24.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (authState) {
                is AuthState.Pending -> {
                    CircularProgressIndicator(color = AccentBlue, strokeWidth = 3.dp)
                    Text(
                        text = strings.approveOnPc,
                        color = colors.text,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = authState.message.ifBlank { strings.approveOnPcHint },
                        color = colors.muted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.testTag("auth_cancel_button")) {
                        Text(strings.cancel, color = colors.text)
                    }
                }
                is AuthState.Denied -> {
                    Icon(
                        imageVector = Icons.Filled.Block,
                        contentDescription = null,
                        tint = colors.crit,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = strings.refusedByPc,
                        color = colors.crit,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = authState.message.ifBlank { strings.refusedByPcHint },
                        color = colors.muted,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onDisconnect) {
                            Text(strings.disconnect, color = colors.muted)
                        }
                        Button(onClick = onRetry, modifier = Modifier.testTag("auth_retry_button")) {
                            Text(strings.retry)
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

/** a reminder that fired: the bell, its title, the description, when (its date, and "in 1 d" or "now"), and Confirm */
@Composable
fun ReminderAlertDialog(alert: ReminderAlert, onConfirm: () -> Unit) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val tone = if (alert.calendar) colors.accent else if (alert.due) colors.crit else colors.warn
    AlertDialog(
        onDismissRequest = { },
        containerColor = colors.card,
        icon = {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(tone.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(com.example.ui.components.WebIcons.get(if (alert.calendar) "calendar" else "bell"), null, tint = tone, modifier = Modifier.size(28.dp))
            }
        },
        title = {
            Text(alert.title, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (alert.text.isNotBlank()) {
                    Text(alert.text, color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                }
                Text(alert.date, color = colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Box(Modifier.clip(RoundedCornerShape(50)).background(tone.copy(alpha = 0.15f)).padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Text(alert.left, color = tone, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = AccentBlue)) {
                Text(strings.remConfirm, color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}
