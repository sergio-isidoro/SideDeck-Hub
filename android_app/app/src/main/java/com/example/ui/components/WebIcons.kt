package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The web dashboard's icons (pc_agent/pcdash/webclient/icons.js), so the APP draws exactly the same ones:
 * 24 × 24 outlines, no fill, round caps and joins; 1.8 wide (2 in a card's header), tinted by Icon().
 * Generated from icons.js: <rect> and <circle> are written as paths.
 */
object WebIcons {
    private val DATA: Map<String, List<String>> = mapOf(
        "overview" to listOf("M5 3h3a2 2 0 0 1 2 2v5a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-5a2 2 0 0 1 2 -2z", "M16 3h3a2 2 0 0 1 2 2v1a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-1a2 2 0 0 1 2 -2z", "M16 12h3a2 2 0 0 1 2 2v5a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-5a2 2 0 0 1 2 -2z", "M5 16h3a2 2 0 0 1 2 2v1a2 2 0 0 1 -2 2h-3a2 2 0 0 1 -2 -2v-1a2 2 0 0 1 2 -2z"),
        "devices" to listOf("M9.5 2h5a2.5 2.5 0 0 1 2.5 2.5v15a2.5 2.5 0 0 1 -2.5 2.5h-5a2.5 2.5 0 0 1 -2.5 -2.5v-15a2.5 2.5 0 0 1 2.5 -2.5z", "M11 18h2"),
        "actions" to listOf("M5 3h4a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h-4a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", "M15 3h4a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h-4a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", "M5 13h4a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2h-4a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z", "M17 14v6M14 17h6"),
        "sensors" to listOf("M3 12h4l3-8 4 16 3-8h4"),
        "settings" to listOf("M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"),
        "logs" to listOf("M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"),
        "help" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", "M9.5 9a2.5 2.5 0 1 1 3.5 2.3c-.6.3-1 .9-1 1.6V14M12 17h.01"),
        "bluetooth" to listOf("M7 7l10 10-5 5V2l5 5L7 17"),
        "usb" to listOf("M5 18a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", "M12 2v14M9 5l3-3 3 3M12 12l-5 4M12 9l5 3v2", "M15.5 13h3v3h-3z"),
        "plus" to listOf("M12 5v14M5 12h14"),
        "play" to listOf("M7 4l13 8-13 8z"),
        "pause" to listOf("M8 5v14M16 5v14"),
        "edit" to listOf("M4 20h4L19 9l-4-4L4 16z"),
        "trash" to listOf("M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"),
        "bolt" to listOf("M13 2L4 14h7l-1 8 9-12h-7z"),
        "play_pause" to listOf("M5 5l8 7-8 7zM16 5v14M20 5v14"),
        "skip_next" to listOf("M5 5l10 7-10 7zM19 5v14"),
        "skip_previous" to listOf("M19 5L9 12l10 7zM5 5v14"),
        "stop" to listOf("M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z"),
        "volume_up" to listOf("M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12"),
        "volume_down" to listOf("M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6"),
        "volume_off" to listOf("M4 9h4l5-4v14l-5-4H4zM17 9l5 6M22 9l-5 6"),
        "mic_off" to listOf("M12 2a3 3 0 0 0-3 3v6a3 3 0 0 0 5 2.2M15 9V5a3 3 0 0 0-1-2.2M19 11a7 7 0 0 1-1 3.6M5 11a7 7 0 0 0 11.7 5.1M12 18v4M3 3l18 18"),
        "lock" to listOf("M7 11h10a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-6a2 2 0 0 1 2 -2z", "M8 11V7a4 4 0 0 1 8 0v4"),
        "monitor_off" to listOf("M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", "M8 20h8M3 3l18 18"),
        "desktop" to listOf("M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", "M8 20h8M12 16v4"),
        "apps" to listOf("M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", "M15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", "M5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z", "M15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1z"),
        "screenshot" to listOf("M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z"),
        "crop" to listOf("M6 2v14a2 2 0 0 0 2 2h14M2 6h14a2 2 0 0 1 2 2v14"),
        "bedtime" to listOf("M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z"),
        "logout" to listOf("M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"),
        "restart" to listOf("M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5"),
        "power" to listOf("M12 2v10M5.6 6.6a9 9 0 1 0 12.8 0"),
        "keyboard" to listOf("M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", "M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10"),
        "terminal" to listOf("M4 17l6-5-6-5M12 19h8"),
        "launch" to listOf("M14 3h7v7M10 14L21 3M19 14v5a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h5"),
        "web" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", "M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"),
        "clipboard" to listOf("M9 3h6v3H9z", "M9 5H6a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1h-3", "M9 12h6M9 16h4"),
        "history" to listOf("M3 12a9 9 0 1 0 3-6.7", "M3 4v4h4", "M12 8v4l3 2"),
        "queue" to listOf("M4 6h12M4 12h12M4 18h7", "M16 15v6l5-3z"),
        "hourglass" to listOf("M6 3h12M6 21h12", "M7 3c0 5 5 6 5 9s-5 4-5 9", "M17 3c0 5-5 6-5 9s5 4 5 9"),
        "file" to listOf("M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z", "M14 3v5h5"),
        "archive" to listOf("M3 4h18v4H3z", "M5 8v12h14V8", "M10 12h4"),
        "copy" to listOf("M9 9h11v11H9z", "M5 15H4V4h11v1"),
        "minus" to listOf("M5 12h14"),
        "chev_left" to listOf("M15 6l-6 6 6 6"),
        "chev_right" to listOf("M9 6l6 6-6 6"),
        "ball" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", "M12 7l4 3-1.5 4.5h-5L8 10z", "M12 3v4M16 10l4.5-1.5M14.5 14.5l2.5 4M9.5 14.5l-2.5 4M8 10L3.5 8.5"),
        "folder" to listOf("M3 6a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"),
        "music" to listOf("M9 18V5l12-2v13", "M3 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", "M15 16a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z"),
        "videocam" to listOf("M4 6h10a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", "M16 10l6-3v10l-6-3"),
        "record" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z"),
        "game" to listOf("M7 7h10a5 5 0 0 1 5 5v0a5 5 0 0 1 -5 5h-10a5 5 0 0 1 -5 -5v-0a5 5 0 0 1 5 -5z", "M7 10v4M5 12h4M15 11h.01M18 13h.01"),
        "chat" to listOf("M21 12a8 8 0 0 1-11.6 7.1L4 20l1-5A8 8 0 1 1 21 12z"),
        "code" to listOf("M8 6l-6 6 6 6M16 6l6 6-6 6"),
        "mail" to listOf("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z", "M3 7l9 6 9-6"),
        "star" to listOf("M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"),
        "lightbulb" to listOf("M9 18h6M10 22h4M12 2a7 7 0 0 0-4 12.7V17h8v-2.3A7 7 0 0 0 12 2z"),
        "home" to listOf("M3 11l9-8 9 8v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"),
        "cpu" to listOf("M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", "M9 9h6v6h-6z", "M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"),
        "memory" to listOf("M5 7h14a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-6a2 2 0 0 1 2 -2z", "M7 7v10M11 7v10M15 7v10M7 20v-3M17 20v-3"),
        "camera" to listOf("M3 8a2 2 0 0 1 2-2h3l2-2h4l2 2h3a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", "M8 13a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z"),
        "image" to listOf("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z", "M7 10a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", "M21 16l-5-5-9 9"),
        "mic" to listOf("M12 2h0a3 3 0 0 1 3 3v6a3 3 0 0 1 -3 3h-0a3 3 0 0 1 -3 -3v-6a3 3 0 0 1 3 -3z", "M5 11a7 7 0 0 0 14 0M12 18v4"),
        "headset" to listOf("M4 15v-3a8 8 0 0 1 16 0v3", "M4 14h1a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-1a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z", "M19 14h1a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-1a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z"),
        "speaker" to listOf("M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2z", "M8 14a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", "M12 6h.01"),
        "tv" to listOf("M4 6h16a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-9a2 2 0 0 1 2 -2z", "M8 2l4 4 4-4M8 22h8"),
        "smartphone" to listOf("M9 2h6a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-6a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2z", "M12 18h.01"),
        "laptop" to listOf("M7 4h10a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2z", "M2 19h20"),
        "print" to listOf("M7 8V3h10v5M7 17H5a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2", "M7 14h10v7h-10z"),
        "wifi" to listOf("M2 9a15 15 0 0 1 20 0M5.5 13a10 10 0 0 1 13 0M9 16.5a5 5 0 0 1 6 0M12 20h.01"),
        "download" to listOf("M12 3v12M7 10l5 5 5-5M4 21h16"),
        "upload" to listOf("M12 15V3M7 8l5-5 5 5M4 21h16"),
        "cloud" to listOf("M7 19a5 5 0 0 1-.6-10A6 6 0 0 1 18 9.5a4.8 4.8 0 0 1-.5 9.5z"),
        "save" to listOf("M5 3h11l5 5v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M7 3v6h8V3M7 21v-7h10v7"),
        "search" to listOf("M4 11a7 7 0 1 0 14 0a7 7 0 1 0 -14 0z", "M21 21l-5-5"),
        "tune" to listOf("M4 7h10M18 7h2M4 17h2M10 17h10", "M14 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", "M6 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z"),
        "calendar" to listOf("M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-12a2 2 0 0 1 2 -2z", "M3 10h18M8 3v4M16 3v4"),
        "schedule" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", "M12 7v5l3 3"),
        "timer" to listOf("M4 14a8 8 0 1 0 16 0a8 8 0 1 0 -16 0z", "M12 10v4M9 2h6"),
        "notifications" to listOf("M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4"),
        "bookmark" to listOf("M6 3h12v18l-6-4-6 4z"),
        "favorite" to listOf("M12 21l-8.5-8.5a5.5 5.5 0 0 1 7.8-7.8l.7.7.7-.7a5.5 5.5 0 0 1 7.8 7.8z"),
        "flag" to listOf("M5 22V4M5 4c5-3 9 3 14 0v10c-5 3-9-3-14 0"),
        "person" to listOf("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", "M4 21a8 8 0 0 1 16 0"),
        "group" to listOf("M5.5 8a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0z", "M2 20a7 7 0 0 1 14 0M16 4.8a3.5 3.5 0 0 1 0 6.4M18 14.3a7 7 0 0 1 4 5.7"),
        "shield" to listOf("M12 2l8 3v6c0 5-3.4 9.2-8 11-4.6-1.8-8-6-8-11V5z"),
        "key" to listOf("M3 15a5 5 0 1 0 10 0a5 5 0 1 0 -10 0z", "M12 11l9-9M17 6l3 3M14 9l2 2"),
        "bug" to listOf("M12 8h0a5 5 0 0 1 5 5v3a5 5 0 0 1 -5 5h-0a5 5 0 0 1 -5 -5v-3a5 5 0 0 1 5 -5z", "M9 8V6a3 3 0 0 1 6 0v2M3 13h4M17 13h4M4 7l3.5 3M20 7l-3.5 3M4 20l3.5-3M20 20l-3.5-3"),
        "brush" to listOf("M20 3L10 13M7 14c-2 0-3 1.5-3 3 0 1.5-1 3-2 3 2 1.5 8 2 9-2.5a3.5 3.5 0 0 0-4-3.5zM10 13l3 3 7-13"),
        "delete" to listOf("M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"),
        "refresh" to listOf("M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5"),
        "shuffle" to listOf("M3 6h4l10 12h4M3 18h4l3-3.6M14 9.6L17 6h4M18 3l3 3-3 3M18 15l3 3-3 3"),
        "repeat" to listOf("M4 11V9a3 3 0 0 1 3-3h13M17 3l3 3-3 3M20 13v2a3 3 0 0 1-3 3H4M7 21l-3-3 3-3"),
        "fullscreen" to listOf("M3 8V3h5M16 3h5v5M21 16v5h-5M8 21H3v-5"),
        "calculate" to listOf("M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2z", "M8 6h8M8 11h.01M12 11h.01M16 11h.01M8 15h.01M12 15h.01M16 15v3M8 18h.01M12 18h.01"),
        "note" to listOf("M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zM14 2v6h6M8 13h8M8 17h8"),
        "book" to listOf("M12 6c-2-2-5-2.5-9-2v15c4-.5 7 0 9 2 2-2 5-2.5 9-2V4c-4-.5-7 0-9 2zM12 6v15"),
        "cart" to listOf("M7.5 20a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0z", "M16.5 20a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0z", "M2 3h3l3 13h11l2-9H6"),
        "map" to listOf("M9 4L3 6v14l6-2 6 2 6-2V4l-6 2zM9 4v14M15 6v14"),
        "rocket" to listOf("M12 15l-3-3c1-4 4-9 12-9 0 8-5 11-9 12zM9 12H5l2-4h4M12 15v4l4-2v-4M5 16c-1.5 1-2 4-2 5 1 0 4-.5 5-2"),
        "gpu" to listOf("M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2z", "M6 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0z", "M16 10h3M16 14h3"),
        "temp" to listOf("M14 14.8V4a2 2 0 0 0-4 0v10.8a4 4 0 1 0 4 0z"),
        "moon" to listOf("M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"),
        "sun" to listOf("M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"),
        "bell" to listOf("M18 16V11a6 6 0 0 0-12 0v5l-2 2h16zM10 21h4"),
        "layers" to listOf("M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5"),
        "grid" to listOf("M4.5 3h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z", "M15.5 3h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z", "M4.5 14h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z", "M15.5 14h4a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-4a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z"),
        "arrows_v" to listOf("M12 3v18M7 8l5-5 5 5M7 16l5 5 5-5"),
        "arrows_h" to listOf("M3 12h18M8 7l-5 5 5 5M16 7l5 5-5 5"),
    )
    private val cache = HashMap<Pair<String, Float>, ImageVector>()

    fun has(name: String?): Boolean = name != null && DATA.containsKey(name)

    /** the icon [name] (the web's fallback, "bolt", when it has none), with lines [stroke] wide */
    fun get(name: String?, stroke: Float = 1.8f): ImageVector {
        val key = (if (has(name)) name!! else "bolt") to stroke
        return synchronized(cache) {
            cache.getOrPut(key) {
                val b = ImageVector.Builder(name = "web_" + key.first, defaultWidth = 24.dp, defaultHeight = 24.dp,
                    viewportWidth = 24f, viewportHeight = 24f)
                for (d in DATA.getValue(key.first)) {
                    b.addPath(
                        pathData = PathParser().parsePathString(d).toNodes(),
                        fill = null,
                        stroke = SolidColor(Color.Black),
                        strokeLineWidth = stroke,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round
                    )
                }
                b.build()
            }
        }
    }
}
