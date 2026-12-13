package dev.wayprint.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wayprint.client.R
import dev.wayprint.client.data.AiConfig
import dev.wayprint.client.data.HistoryEntry
import dev.wayprint.client.print.PrinterProtocol
import dev.wayprint.client.print.TextAlign
import dev.wayprint.client.print.TextDoc
import dev.wayprint.client.print.TextFont
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetFrame(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
fun SettingsSheet(
    density: Int,
    copies: Int,
    aiConfig: AiConfig,
    onDensity: (Int) -> Unit,
    onCopies: (Int) -> Unit,
    onSaveAi: (AiConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var baseUrl by rememberSaveable { mutableStateOf(aiConfig.baseUrl) }
    var apiKey by rememberSaveable { mutableStateOf(aiConfig.apiKey) }
    var model by rememberSaveable { mutableStateOf(aiConfig.model) }

    SheetFrame(title = stringResource(R.string.settings), onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.density),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text("$density / 30", style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = density.toFloat(),
            onValueChange = { onDensity(it.roundToInt()) },
            valueRange = 0f..30f,
            steps = 29,
        )
        Text(
            stringResource(R.string.density_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.copies),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { onCopies(copies - 1) }) { Text("−") }
            Text(
                text = "$copies",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            OutlinedButton(onClick = { onCopies(copies + 1) }) { Text("+") }
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.ai_section), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text(stringResource(R.string.ai_base)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text(stringResource(R.string.ai_key)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text(stringResource(R.string.ai_model)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.ai_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Button(
            onClick = {
                onSaveAi(AiConfig(baseUrl = baseUrl, apiKey = apiKey, model = model))
                onDismiss()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.save))
        }
    }
}

@Composable
fun AdjustSheet(
    adjust: PrinterProtocol.Adjust,
    onChange: (PrinterProtocol.Adjust) -> Unit,
    onRotate: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetFrame(title = stringResource(R.string.image_adjust), onDismiss = onDismiss) {
        OutlinedButton(onClick = onRotate, modifier = Modifier.fillMaxWidth()) {
            Text("${stringResource(R.string.rotation)} · ${adjust.rotation}°")
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.brightness),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text("${adjust.brightness}")
        }
        Slider(
            value = adjust.brightness.toFloat(),
            onValueChange = { onChange(adjust.copy(brightness = it.roundToInt())) },
            valueRange = -100f..100f,
            steps = 19,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.contrast),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text("${adjust.contrast}")
        }
        Slider(
            value = adjust.contrast.toFloat(),
            onValueChange = { onChange(adjust.copy(contrast = it.roundToInt())) },
            valueRange = -100f..100f,
            steps = 19,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.invert),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = adjust.invert,
                onCheckedChange = { onChange(adjust.copy(invert = it)) },
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.threshold),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = adjust.threshold != null,
                onCheckedChange = { onChange(adjust.copy(threshold = if (it) 128 else null)) },
            )
        }
        adjust.threshold?.let { threshold ->
            Text(
                stringResource(R.string.threshold_value, threshold),
                style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = threshold.toFloat(),
                onValueChange = { onChange(adjust.copy(threshold = it.roundToInt())) },
                valueRange = 1f..254f,
            )
            Text(
                stringResource(R.string.threshold_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        TextButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.reset))
        }
    }
}

@Composable
fun HistorySheet(
    entries: List<HistoryEntry>,
    onReprint: (HistoryEntry) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetFrame(title = stringResource(R.string.history), onDismiss = onDismiss) {
        if (entries.isEmpty()) {
            Text(
                stringResource(R.string.no_history),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
            entries.forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${paperName(entry.width)} · ${format.format(Date(entry.time))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onReprint(entry) }) {
                        Text(stringResource(R.string.reprint))
                    }
                }
            }
            TextButton(onClick = onClear, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.clear_history))
            }
        }
    }
}

private fun paperName(width: Int): String = when (width) {
    384 -> "58 mm"
    1664 -> "A4"
    else -> "80 mm"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TextSheet(
    doc: TextDoc,
    aiBusy: Boolean,
    aiReady: Boolean,
    onChange: (TextDoc) -> Unit,
    onImprove: () -> Unit,
    onPrint: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetFrame(title = stringResource(R.string.text), onDismiss = onDismiss) {
        OutlinedTextField(
            value = doc.text,
            onValueChange = { onChange(doc.copy(text = it)) },
            placeholder = { Text(stringResource(R.string.text_hint)) },
            minLines = 4,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = doc.bold,
                onClick = { onChange(doc.copy(bold = !doc.bold)) },
                label = { Text(stringResource(R.string.bold)) },
            )
            FilterChip(
                selected = doc.italic,
                onClick = { onChange(doc.copy(italic = !doc.italic)) },
                label = { Text(stringResource(R.string.italic)) },
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextAlign.entries.forEach { align ->
                FilterChip(
                    selected = doc.align == align,
                    onClick = { onChange(doc.copy(align = align)) },
                    label = {
                        Text(
                            stringResource(
                                when (align) {
                                    TextAlign.LEFT -> R.string.align_left
                                    TextAlign.CENTER -> R.string.align_center
                                    TextAlign.RIGHT -> R.string.align_right
                                }
                            )
                        )
                    },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextFont.entries.forEach { font ->
                FilterChip(
                    selected = doc.font == font,
                    onClick = { onChange(doc.copy(font = font)) },
                    label = {
                        Text(
                            stringResource(
                                when (font) {
                                    TextFont.SANS -> R.string.font_sans
                                    TextFont.SERIF -> R.string.font_serif
                                    TextFont.MONO -> R.string.font_mono
                                }
                            )
                        )
                    },
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.size),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text("${doc.sizePt}")
        }
        Slider(
            value = doc.sizePt.toFloat(),
            onValueChange = { onChange(doc.copy(sizePt = it.roundToInt())) },
            valueRange = 8f..48f,
            steps = 39,
        )

        FilledTonalButton(
            onClick = onImprove,
            enabled = aiReady && !aiBusy && doc.text.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (aiBusy) {
                LoadingIndicator(modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ai_busy))
            } else {
                Text(stringResource(R.string.improve_ai))
            }
        }

        Button(
            onClick = onPrint,
            enabled = doc.text.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(stringResource(R.string.print_text))
        }
    }
}
