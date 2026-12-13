package dev.wayprint.client.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.wayprint.client.Phase
import dev.wayprint.client.PrintViewModel
import dev.wayprint.client.PrinterDevice
import dev.wayprint.client.R
import dev.wayprint.client.SourceKind
import dev.wayprint.client.UiState
import dev.wayprint.client.print.PrinterProtocol
import dev.wayprint.client.print.TextAlign as DocAlign
import dev.wayprint.client.print.TextDoc
import dev.wayprint.client.print.TextFont

private data class PaperOption(val label: String, val dots: Int)

private val paperOptions = listOf(
    PaperOption("58 mm", 384),
    PaperOption("80 mm", 576),
    PaperOption("A4", 1664),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WayPrintApp(vm: PrintViewModel = viewModel()) {
    val state = vm.state
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAdjust by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showText by rememberSaveable { mutableStateOf(false) }

    val adapter = remember(context) {
        context.getSystemService(BluetoothManager::class.java)?.adapter
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            vm.startScan()
        } else {
            vm.postMessage(context.getString(R.string.permission_required))
        }
    }

    val enableLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (adapter?.isEnabled == true) vm.startScan() else vm.postMessage(context.getString(R.string.bt_off))
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.openFile(uri)
    }

    LaunchedEffect(state.message) {
        state.message?.let { text ->
            snackbarHostState.showSnackbar(text)
            vm.clearMessage()
        }
    }

    fun search() {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        when {
            missing.isNotEmpty() -> permissionLauncher.launch(missing.toTypedArray())
            adapter == null -> vm.postMessage(context.getString(R.string.no_adapter))
            !adapter.isEnabled ->
                enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))

            else -> vm.startScan()
        }
    }

    fun installUpdate() {
        val file = state.updateFile ?: return
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (error: Exception) {
            vm.postMessage(
                if (error is android.content.ActivityNotFoundException) {
                    context.getString(R.string.no_installer)
                } else {
                    context.getString(R.string.install_failed, error.message ?: "")
                }
            )
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            state.update?.let { update ->
                UpdateBanner(
                    update = update,
                    downloading = state.downloading,
                    readyToInstall = state.updateFile != null,
                    onDownload = vm::downloadUpdate,
                    onInstall = { installUpdate() },
                    onDismiss = vm::dismissUpdate,
                )
            }
        },
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                subtitle = { Text(stringResource(R.string.tagline)) },
                actions = {
                    IconButton(onClick = { showHistory = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = stringResource(R.string.history),
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.settings),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                PrinterCard(
                    state = state,
                    onSearch = { search() },
                    onStop = vm::stopScan,
                    onConnect = vm::connect,
                    onDisconnect = vm::disconnect,
                    onRefresh = vm::refreshStatus,
                )
            }
            item {
                ImageCard(
                    state = state,
                    onOpen = { picker.launch(arrayOf("image/*", "application/pdf")) },
                    onText = { showText = true },
                    onWidth = vm::setWidthDots,
                    onAdjust = { showAdjust = true },
                )
            }
            item {
                PrintBar(
                    state = state,
                    onPrint = vm::print,
                    onTest = vm::printTestPage,
                    onAdjust = { showSettings = true },
                )
            }
        }
    }

    if (showSettings) {
        SettingsSheet(
            density = state.density,
            copies = state.copies,
            aiConfig = state.aiConfig,
            onDensity = vm::setDensity,
            onCopies = vm::setCopies,
            onSaveAi = vm::setAiConfig,
            onDismiss = { showSettings = false },
        )
    }
    if (showAdjust) {
        AdjustSheet(
            adjust = state.adjust,
            onChange = vm::setAdjust,
            onRotate = vm::rotateImage,
            onReset = vm::resetAdjust,
            onDismiss = { showAdjust = false },
        )
    }
    if (showHistory) {
        HistorySheet(
            entries = state.history,
            onReprint = {
                vm.reprint(it)
                showHistory = false
            },
            onClear = vm::clearHistory,
            onDismiss = { showHistory = false },
        )
    }
    if (showText) {
        TextSheet(
            doc = state.textDoc,
            aiBusy = state.aiBusy,
            aiReady = state.aiConfig.isReady,
            onChange = vm::setTextDoc,
            onImprove = vm::improveText,
            onPrint = {
                vm.print()
                showText = false
            },
            onDismiss = { showText = false },
        )
    }
}

private fun requiredPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrinterCard(
    state: UiState,
    onSearch: () -> Unit,
    onStop: () -> Unit,
    onConnect: (PrinterDevice) -> Unit,
    onDisconnect: () -> Unit,
    onRefresh: () -> Unit,
) {
    val connected = state.phase == Phase.Connected || state.phase == Phase.Printing
    val busy = state.phase == Phase.Scanning || state.phase == Phase.Connecting

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_printer),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.printer), style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = when {
                            connected -> state.printerName ?: stringResource(R.string.connected)
                            state.phase == Phase.Connecting -> stringResource(R.string.connecting)
                            state.phase == Phase.Scanning -> stringResource(R.string.searching_devices)
                            else -> stringResource(R.string.no_printer)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusPill(state.phase)
            }

            if (state.phase == Phase.Scanning) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.searching_bt), style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (state.phase == Phase.Connecting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.opening_port), style = MaterialTheme.typography.bodyMedium)
                }
            }

            state.devices.forEach { device ->
                DeviceRow(device = device, onClick = { onConnect(device) })
            }

            if (connected) {
                StatusDetails(state)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.disconnect))
                    }
                    TextButton(onClick = onRefresh, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.refresh))
                    }
                }
            } else {
                Button(
                    onClick = if (state.phase == Phase.Scanning) onStop else onSearch,
                    enabled = state.phase != Phase.Connecting,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_bluetooth),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(
                            if (state.phase == Phase.Scanning) R.string.stop_searching else R.string.search_printer
                        )
                    )
                }
            }

            if (!busy && state.devices.isEmpty() && !connected) {
                Text(
                    text = stringResource(R.string.pair_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusDetails(state: UiState) {
    val status = state.status
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusLine(
            label = stringResource(R.string.battery),
            value = status.batteryPercent?.let { percent ->
                val volts = status.voltage?.let { " · %.1f V".format(it) } ?: ""
                "$percent%$volts"
            } ?: "—",
        )
        StatusLine(
            label = stringResource(R.string.paper),
            value = when (status.paperOk) {
                true -> stringResource(R.string.paper_ok)
                false -> stringResource(R.string.paper_out)
                null -> "—"
            },
        )
        StatusLine(
            label = stringResource(R.string.temperature),
            value = if ("Too hot" in status.errors) {
                stringResource(R.string.too_hot)
            } else {
                stringResource(R.string.temperature_ok)
            },
        )
        state.transport?.let { transport ->
            StatusLine(
                label = stringResource(R.string.transport),
                value = stringResource(
                    if (transport == "ble") R.string.transport_ble else R.string.transport_spp
                ),
            )
        }
        status.serial?.let { serial ->
            StatusLine(label = stringResource(R.string.serial), value = serial)
        }
        Text(
            text = if (status.errors.isEmpty()) {
                stringResource(R.string.errors_none)
            } else {
                status.errors.joinToString(" · ") { errorName(context, it) }
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (status.errors.isEmpty()) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
}

private fun errorName(context: android.content.Context, name: String): String = when (name) {
    "Cover open" -> context.getString(R.string.cover_open)
    "Too hot" -> context.getString(R.string.too_hot)
    "No paper" -> context.getString(R.string.no_paper)
    else -> name
}

@Composable
private fun StatusLine(label: String, value: String) {
    Row {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun StatusPill(phase: Phase) {
    val label = when (phase) {
        Phase.Idle -> stringResource(R.string.status_offline)
        Phase.Scanning -> stringResource(R.string.status_searching)
        Phase.Connecting -> stringResource(R.string.status_connecting)
        Phase.Connected -> stringResource(R.string.status_ready)
        Phase.Printing -> stringResource(R.string.status_printing)
    }
    val container = when (phase) {
        Phase.Connected -> MaterialTheme.colorScheme.primaryContainer
        Phase.Printing -> MaterialTheme.colorScheme.tertiaryContainer
        Phase.Scanning, Phase.Connecting -> MaterialTheme.colorScheme.secondaryContainer
        Phase.Idle -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = when (phase) {
        Phase.Connected -> MaterialTheme.colorScheme.onPrimaryContainer
        Phase.Printing -> MaterialTheme.colorScheme.onTertiaryContainer
        Phase.Scanning, Phase.Connecting -> MaterialTheme.colorScheme.onSecondaryContainer
        Phase.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(shape = CircleShape, color = container) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = content,
        )
    }
}

@Composable
private fun DeviceRow(device: PrinterDevice, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_bluetooth),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = device.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (device.bonded) {
                Text(
                    text = stringResource(R.string.paired),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun ImageCard(
    state: UiState,
    onOpen: () -> Unit,
    onText: () -> Unit,
    onWidth: (Int) -> Unit,
    onAdjust: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.image),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onText) { Text(stringResource(R.string.text)) }
                TextButton(onClick = onOpen) { Text(stringResource(R.string.choose)) }
            }

            if (state.source == SourceKind.TEXT) {
                TextPreview(state.textDoc)
            } else {
                val preview = state.preview
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .background(Color.White)
                            .padding(8.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = MaterialTheme.shapes.large,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                painter = painterResource(R.drawable.ic_image),
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (state.image == null) {
                                    stringResource(R.string.no_image)
                                } else {
                                    stringResource(R.string.preparing_preview)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            state.imageName?.let { name ->
                Text(
                    text = if (state.source == SourceKind.DOCUMENT) {
                        stringResource(R.string.pdf_pages, state.documentPages) + " · " + name
                    } else {
                        name
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(stringResource(R.string.paper_width), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                paperOptions.forEachIndexed { index, option ->
                    ToggleButton(
                        checked = state.widthDots == option.dots,
                        onCheckedChange = { onWidth(option.dots) },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            paperOptions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                    ) {
                        Text(option.label)
                    }
                }
            }

            if (state.source != SourceKind.TEXT) {
                TextButton(onClick = onAdjust, enabled = state.image != null) {
                    Text(stringResource(R.string.adjust))
                }
            }
        }
    }
}

@Composable
private fun TextPreview(doc: TextDoc) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = Color.White,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = doc.text.ifBlank { stringResource(R.string.text_hint) },
            color = Color.Black,
            textAlign = when (doc.align) {
                DocAlign.LEFT -> TextAlign.Left
                DocAlign.CENTER -> TextAlign.Center
                DocAlign.RIGHT -> TextAlign.Right
            },
            fontFamily = when (doc.font) {
                TextFont.SANS -> FontFamily.SansSerif
                TextFont.SERIF -> FontFamily.Serif
                TextFont.MONO -> FontFamily.Monospace
            },
            fontWeight = if (doc.bold) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (doc.italic) FontStyle.Italic else FontStyle.Normal,
            fontSize = (doc.sizePt * 0.9f).sp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 100.dp, max = 220.dp)
                .padding(16.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrintBar(
    state: UiState,
    onPrint: () -> Unit,
    onTest: () -> Unit,
    onAdjust: () -> Unit,
) {
    val printing = state.phase == Phase.Printing
    val ready = state.phase == Phase.Connected &&
        when (state.source) {
            SourceKind.TEXT -> state.textDoc.text.isNotBlank()
            SourceKind.NONE -> false
            else -> state.image != null
        }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(
                    if (state.copies == 1) R.string.density_summary_one else R.string.density_summary_many,
                    state.density,
                    state.copies,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAdjust) { Text(stringResource(R.string.adjust)) }
        }

        Button(
            onClick = onPrint,
            enabled = ready && !printing,
            modifier = Modifier.fillMaxWidth().height(72.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            if (printing) {
                LoadingIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.printing), style = MaterialTheme.typography.titleMedium)
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_printer),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.print), style = MaterialTheme.typography.titleMedium)
            }
        }

        if (printing && state.documentPages > 0) {
            Text(
                text = stringResource(R.string.page_progress, state.pagesDone, state.documentPages),
                style = MaterialTheme.typography.bodySmall,
            )
            LinearProgressIndicator(
                progress = { state.pagesDone.toFloat() / state.documentPages },
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (printing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        TextButton(
            onClick = onTest,
            enabled = state.phase == Phase.Connected && !printing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_printer),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.print_test))
        }
    }
}

@Composable
private fun UpdateBanner(
    update: dev.wayprint.client.net.ReleaseInfo,
    downloading: Int?,
    readyToInstall: Boolean,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.update_available, update.version),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.later)) }
            }

            when {
                downloading != null -> {
                    Text(
                        text = stringResource(R.string.downloading, downloading),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { downloading / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                readyToInstall -> {
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.install))
                    }
                }

                else -> {
                    Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.download))
                    }
                }
            }
        }
    }
}
