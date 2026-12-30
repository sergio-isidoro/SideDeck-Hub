package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PairingStatus
import com.example.data.PcRepository
import com.example.i18n.LocalStrings
import com.example.model.*
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.LocalDashColors
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

@Composable
fun ConnectionsScreen(
    repository: PcRepository,
    onBack: () -> Unit,
    deniedMessage: String? = null,
    onDismissDeniedMessage: () -> Unit = {},
    onUserBusyChanged: (Boolean) -> Unit = {},
    onPcSelected: () -> Unit = onBack
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current

    val pairedPcs by repository.pairedPcs.collectAsStateWithLifecycle()
    val activePc by repository.activePc.collectAsStateWithLifecycle()
    val connState by repository.connectionState.collectAsStateWithLifecycle()
    val activeTransport by repository.activeTransport.collectAsStateWithLifecycle()
    val pairingStatus by repository.pairingStatus.collectAsStateWithLifecycle()

    var showQrScanner by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var pcToForget by remember { mutableStateOf<PairedPc?>(null) }
    var qrErrorMsg by remember { mutableStateOf<String?>(null) }

    // Bluetooth permission handling in context
    var hasBtPerm by remember { mutableStateOf(hasBluetoothPermissions(context)) }
    val btPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasBtPerm = results.values.all { it }
    }

    // Camera permission handling in context (QR only)
    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingOpenScanner by remember { mutableStateOf(false) }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPerm = granted
        if (granted && pendingOpenScanner) {
            pendingOpenScanner = false
            showQrScanner = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var btRefreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasBtPerm = hasBluetoothPermissions(context)
                hasCameraPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                btRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val bondedBtDevices = remember(hasBtPerm, btRefreshTick) {
        if (hasBtPerm) loadBondedBluetoothDevices(context) else emptyList()
    }

    val isUserBusy = showQrScanner ||
        pairingStatus.active ||
        showManualDialog ||
        pcToForget != null ||
        pendingOpenScanner
    LaunchedEffect(isUserBusy) {
        onUserBusyChanged(isUserBusy)
    }
    DisposableEffect(Unit) {
        onDispose { onUserBusyChanged(false) }
    }

    if (pairingStatus.active) {
        QrPairingCodeOverlay(
            status = pairingStatus,
            onCancel = { repository.cancelQrPairing() }
        )
        return
    }

    if (showQrScanner) {
        QrScannerFullScreen(
            onCodeScanned = { raw ->
                val parsed = QrPairParser.parse(raw)
                if (parsed != null) {
                    showQrScanner = false
                    qrErrorMsg = null
                    repository.startQrPairing(parsed) {
                        onPcSelected()
                    }
                } else {
                    qrErrorMsg = strings.invalidQrCode
                }
            },
            errorMessage = qrErrorMsg,
            onClose = {
                showQrScanner = false
                qrErrorMsg = null
            }
        )
        return
    }

    if (showManualDialog) {
        AddManualWifiDialog(
            onAdd = { name, host, port, https, fp ->
                repository.addManualWifiPc(name, host, port, https, fp)
                showManualDialog = false
                onBack()
            },
            onDismiss = { showManualDialog = false }
        )
    }

    pcToForget?.let { pc ->
        AlertDialog(
            onDismissRequest = { pcToForget = null },
            containerColor = colors.card,
            title = { Text(strings.forgetPc, color = colors.text, fontWeight = FontWeight.Bold) },
            text = { Text("${strings.forgetPcConfirm}\n${pc.name}", color = colors.muted) },
            confirmButton = {
                Button(
                    onClick = {
                        repository.forgetPc(pc.id)
                        pcToForget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.crit, contentColor = Color.White)
                ) { Text(strings.delete) }
            },
            dismissButton = {
                TextButton(onClick = { pcToForget = null }) { Text(strings.cancel) }
            }
        )
    }

    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back, tint = colors.text)
                }
                Text(
                    text = strings.connections,
                    color = colors.text,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Refused by PC notice (shown immediately on AuthState.Denied)
            if (!deniedMessage.isNullOrBlank()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.crit.copy(alpha = 0.14f))
                            .border(1.dp, colors.crit.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .testTag("denied_notice_banner"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Block,
                            contentDescription = null,
                            tint = colors.crit,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.refusedByPc,
                                color = colors.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = deniedMessage,
                                color = colors.muted,
                                fontSize = 12.5.sp
                            )
                        }
                        IconButton(
                            onClick = onDismissDeniedMessage,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = strings.cancel,
                                tint = colors.muted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Paired PCs
            if (pairedPcs.isNotEmpty()) {
                item {
                    SectionLabel(strings.pairedPcs)
                }
                items(pairedPcs, key = { it.id }) { pc ->
                    val isActive = pc.id == activePc?.id
                    val statusDot = when {
                        !isActive -> colors.muted
                        connState == ConnectionState.CONNECTED -> colors.ok
                        connState == ConnectionState.CONNECTING || connState == ConnectionState.RECONNECTING -> colors.warn
                        else -> colors.muted
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.card)
                            .border(
                                1.dp,
                                if (isActive) colors.accent.copy(alpha = 0.6f) else colors.line,
                                RoundedCornerShape(18.dp)
                            )
                            .clickable {
                                onDismissDeniedMessage()
                                repository.selectPc(pc.id)
                                onPcSelected()
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(statusDot)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pc.name, color = colors.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            val transports = buildList {
                                if (pc.hasWifi) add("${strings.wifi} (${pc.wifiHost ?: pc.wifiHosts.firstOrNull().orEmpty()}:${pc.wifiPort})")
                                if (pc.hasBluetooth) add("${strings.bluetooth} (${pc.btAddress})")
                            }.joinToString(" · ")
                            Text(transports, color = colors.muted, fontSize = 12.sp)
                            if (isActive && connState != ConnectionState.DISCONNECTED) {
                                val tName = when (activeTransport) {
                                    TransportKind.WIFI -> strings.wifi
                                    TransportKind.BLUETOOTH -> strings.bluetooth
                                    TransportKind.NONE -> ""
                                }
                                Text(
                                    text = "${if (connState == ConnectionState.CONNECTED) strings.connected else strings.reconnecting} ${if (tName.isNotEmpty()) "· $tName" else ""}",
                                    color = statusDot,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        if (isActive) {
                            if (connState == ConnectionState.DISCONNECTED) {
                                FilledTonalButton(onClick = {
                                    onDismissDeniedMessage()
                                    repository.connectToActivePc()
                                    onPcSelected()
                                }) {
                                    Text(strings.connectPc)
                                }
                            } else {
                                OutlinedButton(onClick = { repository.disconnect() }) {
                                    Text(strings.disconnect, color = colors.muted)
                                }
                            }
                        }
                        IconButton(onClick = { pcToForget = pc }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Delete, contentDescription = strings.forgetPc, tint = colors.crit)
                        }
                    }
                }
            }

            // Wi-Fi Pairing
            item {
                SectionLabel(strings.wifiPairing)
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.card)
                        .border(1.dp, colors.line, RoundedCornerShape(18.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (hasCameraPerm) {
                                showQrScanner = true
                            } else {
                                pendingOpenScanner = true
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("scan_qr_button")
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.scanQrCode, fontWeight = FontWeight.SemiBold)
                    }
                    if (!hasCameraPerm) {
                        Text(strings.cameraPermExplanation, color = colors.muted, fontSize = 11.5.sp)
                    }
                    OutlinedButton(
                        onClick = { showManualDialog = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_manual_wifi_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings.addManually)
                    }
                }
            }

            // Bluetooth Paired PCs
            item {
                SectionLabel(strings.bluetoothDevices)
                Spacer(Modifier.height(8.dp))
                if (!hasBtPerm) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(colors.card)
                            .border(1.dp, colors.line, RoundedCornerShape(18.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(strings.btPermExplanation, color = colors.muted, fontSize = 13.sp)
                        Button(
                            onClick = {
                                val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                                } else {
                                    arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
                                }
                                btPermLauncher.launch(perms)
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("grant_bt_button")
                        ) {
                            Icon(Icons.Filled.Bluetooth, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(strings.grantBluetoothPerm)
                        }
                    }
                } else if (bondedBtDevices.isEmpty()) {
                    Text(
                        text = strings.noBtDevicesFound,
                        color = colors.muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }

            if (hasBtPerm) {
                items(bondedBtDevices, key = { it.second }) { (devName, mac) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.card)
                            .border(1.dp, colors.line, RoundedCornerShape(16.dp))
                            .clickable {
                                repository.addOrUpdateBluetoothPc(devName, mac)
                                onBack()
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Bluetooth, contentDescription = null, tint = AccentBlue)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(devName, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                text = mac,
                                color = colors.muted,
                                fontSize = 11.5.sp,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = colors.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalDashColors.current
    Text(
        text = text.uppercase(),
        color = colors.accent,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp
    )
}

@Composable
private fun QrPairingCodeOverlay(
    status: PairingStatus,
    onCancel: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current

    BackHandler(onBack = onCancel)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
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
            Text(
                text = strings.checkCodeOnPc,
                color = colors.muted,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            // Show the 6-digit pairing code BIG
            val formattedCode = status.code.chunked(3).joinToString(" ")
            Text(
                text = formattedCode,
                color = colors.text,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
            )
            if (status.error != null) {
                Text(
                    text = status.error,
                    color = colors.crit,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            } else {
                CircularProgressIndicator(color = AccentBlue, strokeWidth = 3.dp)
                Text(
                    text = status.statusText.ifBlank { strings.pairingInProgress },
                    color = colors.muted,
                    fontSize = 13.sp
                )
            }
            OutlinedButton(onClick = onCancel) {
                Text(strings.cancel, color = colors.text)
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrScannerFullScreen(
    onCodeScanned: (String) -> Unit,
    errorMessage: String?,
    onClose: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scanner = remember { BarcodeScanning.getClient() }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    var handled by remember { mutableStateOf(false) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var disposed by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)

    DisposableEffect(Unit) {
        onDispose {
            disposed = true
            try {
                boundProvider?.unbindAll()
            } catch (_: Exception) {
            }
            boundProvider = null
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    if (disposed) return@addListener
                    try {
                        val cameraProvider = future.get()
                        if (disposed) return@addListener
                        boundProvider = cameraProvider
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(1280, 720),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                        )
                                    )
                                    .build()
                            )
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            val mediaImage = imageProxy.image
                            if (mediaImage != null && !handled && !disposed) {
                                val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                scanner.process(input)
                                    .addOnSuccessListener { barcodes ->
                                        val qr = barcodes.firstOrNull { it.format == Barcode.FORMAT_QR_CODE }
                                        val raw = qr?.rawValue
                                        if (!raw.isNullOrBlank() && !handled && !disposed) {
                                            if (QrPairParser.parse(raw) != null) {
                                                handled = true
                                            }
                                            onCodeScanned(raw)
                                        }
                                    }
                                    .addOnCompleteListener { imageProxy.close() }
                            } else {
                                imageProxy.close()
                            }
                        }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    } catch (_: Exception) {
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        // Reticle frame
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(240.dp)
                .border(2.5.dp, AccentBlue, RoundedCornerShape(24.dp))
        )

        // Top close bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Icon(Icons.Filled.Close, contentDescription = strings.cancel, tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Text(strings.scanQrCode, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.crit.copy(alpha = 0.9f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun AddManualWifiDialog(
    onAdd: (name: String, host: String, port: Int, https: Boolean, fingerprint: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalDashColors.current
    val strings = LocalStrings.current
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var portStr by remember { mutableStateOf("47801") }
    var https by remember { mutableStateOf(false) }
    var fingerprint by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        title = { Text(strings.addManually, color = colors.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(strings.hostOrIp) },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { portStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text(strings.port) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(strings.pcNameLabel) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.useHttps, color = colors.text)
                    Switch(checked = https, onCheckedChange = { https = it })
                }
                if (https) {
                    OutlinedTextField(
                        value = fingerprint,
                        onValueChange = { fingerprint = it },
                        label = { Text(strings.certFingerprint) },
                        placeholder = { Text("AB:CD:EF:...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = host.isNotBlank() && (!https || fingerprint.isNotBlank()),
                onClick = {
                    onAdd(
                        name,
                        host,
                        portStr.toIntOrNull() ?: 47801,
                        https,
                        fingerprint.takeIf { https && it.isNotBlank() }
                    )
                }
            ) { Text(strings.connectPc) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        }
    )
}

private fun hasBluetoothPermissions(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
    }
}

@SuppressLint("MissingPermission")
private fun loadBondedBluetoothDevices(context: Context): List<Pair<String, String>> {
    return try {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = mgr?.adapter ?: return emptyList()
        adapter.bondedDevices
            ?.map { (it.name ?: it.address) to it.address }
            ?.sortedBy { it.first.lowercase() }
            ?: emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }
}
