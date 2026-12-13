package dev.wayprint.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.awt.FileDialog
import java.awt.Font
import java.awt.Frame
import java.io.File
import kotlin.math.roundToInt

@Composable
fun AppScreen(controller: Controller) {
    var showTextEditor by remember { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column {
                Text(
                    "WayPrint",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Client Linux pour imprimantes WalkPrint",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.Top,
            ) {
                PrinterPanel(controller, Modifier.weight(1f))
                Column(
                    modifier = Modifier.weight(1.3f),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    ContentPanel(
                        controller = controller,
                        onPickImage = {
                            pickFile("Choisir une image", pdf = false)?.let(controller::chooseImage)
                        },
                        onPickPdf = {
                            pickFile("Choisir un PDF", pdf = true)?.let(controller::choosePdf)
                        },
                        onText = {
                            showTextEditor = true
                            controller.setText(controller.textDoc)
                        },
                    )
                    if (showTextEditor) {
                        TextEditorPanel(
                            controller = controller,
                            onClose = { showTextEditor = false },
                        )
                    }
                    SettingsPanel(controller)
                    PrintPanel(controller)
                }
            }

            controller.message?.let { message ->
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = controller::clearMessage) { Text("Fermer") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Panel(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun PrinterPanel(controller: Controller, modifier: Modifier) {
    Panel("Imprimante", modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    controller.printerName ?: "Aucune imprimante",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                controller.printerMac?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            PhasePill(controller.phase)
        }

        if (controller.busyLabel != null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                controller.busyLabel!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (controller.phase != Phase.Connected && controller.phase != Phase.Printing) {
            Button(onClick = controller::scan, modifier = Modifier.fillMaxWidth()) {
                Text(if (controller.phase == Phase.Scanning) "Recherche…" else "Chercher une imprimante")
            }
            Text(
                "Allumez l'imprimante, mettez-la en mode appairage. Le code PIN est souvent 0000.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        controller.devices.take(8).forEach { device ->
            Surface(
                onClick = { controller.connect(device) },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(device.mac, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (controller.phase == Phase.Connected || controller.phase == Phase.Printing) {
            HorizontalDivider()
            StatusRow("Batterie", controller.status.battery?.let { "$it% · ${"%.1f".format(controller.status.voltage ?: 0.0)} V" } ?: "—")
            StatusRow(
                "Papier",
                when (controller.status.paper) {
                    true -> "OK"
                    false -> "Vide"
                    null -> "—"
                },
            )
            StatusRow(
                "Erreurs",
                if (controller.status.errors.isEmpty()) "Aucune" else controller.status.errors.joinToString(" · "),
            )
            controller.status.serial?.let { StatusRow("Numéro de série", it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = controller::disconnect, modifier = Modifier.weight(1f)) {
                    Text("Déconnecter")
                }
                TextButton(onClick = controller::refreshStatus, modifier = Modifier.weight(1f)) {
                    Text("Actualiser")
                }
            }
        }
    }
}

@Composable
private fun PhasePill(phase: Phase) {
    val label = when (phase) {
        Phase.Idle -> "Hors ligne"
        Phase.Scanning -> "Recherche"
        Phase.Connecting -> "Connexion"
        Phase.Connected -> "Prête"
        Phase.Printing -> "Impression"
    }
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun StatusRow(label: String, value: String) {
    Row {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ContentPanel(
    controller: Controller,
    onPickImage: () -> Unit,
    onPickPdf: () -> Unit,
    onText: () -> Unit,
) {
    Panel("Contenu") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickImage) { Text("Image") }
            OutlinedButton(onClick = onPickPdf) { Text("PDF") }
            OutlinedButton(onClick = onText) { Text("Texte") }
        }

        val preview = controller.preview
        if (controller.source == Source.TEXT) {
            Surface(
                color = Color.White,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = controller.textDoc.text.ifBlank { "Écrivez votre texte…" },
                    color = Color.Black,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (controller.textDoc.bold) FontWeight.Bold else FontWeight.Normal,
                    ),
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else if (preview != null) {
            Image(
                bitmap = preview.toComposeImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .background(Color.White)
                    .padding(8.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = MaterialTheme.shapes.large,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Choisissez une image, un PDF ou du texte",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        controller.fileName?.let { name ->
            Text(
                text = if (controller.pages > 0) "$name · ${controller.pages} page(s)" else name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text("Largeur du papier", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(384 to "58 mm", 576 to "80 mm", 1664 to "A4").forEach { (dots, label) ->
                FilterChip(
                    selected = controller.widthDots == dots,
                    onClick = { controller.setWidth(dots) },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun SettingsPanel(controller: Controller) {
    val adjust = controller.adjust
    Panel("Réglages") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Densité", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("${controller.density} / 30", style = MaterialTheme.typography.bodySmall)
        }
        Slider(
            value = controller.density.toFloat(),
            onValueChange = { controller.changeDensity(it.roundToInt()) },
            valueRange = 0f..30f,
            steps = 29,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Copies", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { controller.changeCopies(controller.copies - 1) }) { Text("−") }
            Text(
                "${controller.copies}",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
            OutlinedButton(onClick = { controller.changeCopies(controller.copies + 1) }) { Text("+") }
        }

        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = controller::rotate) { Text("Rotation ${adjust.rotation}°") }
            TextButton(onClick = controller::resetAdjust) { Text("Réinitialiser") }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Luminosité", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text("${adjust.brightness}")
        }
        Slider(
            value = adjust.brightness.toFloat(),
            onValueChange = { controller.changeAdjust(adjust.copy(brightness = it.roundToInt())) },
            valueRange = -100f..100f,
            steps = 19,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Contraste", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text("${adjust.contrast}")
        }
        Slider(
            value = adjust.contrast.toFloat(),
            onValueChange = { controller.changeAdjust(adjust.copy(contrast = it.roundToInt())) },
            valueRange = -100f..100f,
            steps = 19,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Inverser les couleurs", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(
                checked = adjust.invert,
                onCheckedChange = { controller.changeAdjust(adjust.copy(invert = it)) },
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mode seuil", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Switch(
                checked = adjust.threshold != null,
                onCheckedChange = { controller.changeAdjust(adjust.copy(threshold = if (it) 128 else null)) },
            )
        }
        adjust.threshold?.let { threshold ->
            Text("Seuil $threshold", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = threshold.toFloat(),
                onValueChange = { controller.changeAdjust(adjust.copy(threshold = it.roundToInt())) },
                valueRange = 1f..254f,
            )
        }
    }
}

@Composable
private fun PrintPanel(controller: Controller) {
    val printing = controller.phase == Phase.Printing
    val ready = controller.phase == Phase.Connected &&
        when (controller.source) {
            Source.TEXT -> controller.textDoc.text.isNotBlank()
            Source.NONE -> false
            else -> controller.image != null
        }

    Panel("Impression") {
        Button(
            onClick = controller::print,
            enabled = ready && !printing,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(if (printing) "Envoi à l'imprimante…" else "Imprimer")
        }

        if (printing) {
            if (controller.pages > 0) {
                Text("Page ${controller.pagesDone} / ${controller.pages}", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(
                    progress = { controller.pagesDone.toFloat() / controller.pages },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        OutlinedButton(
            onClick = controller::printTestPage,
            enabled = controller.phase == Phase.Connected && !printing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Imprimer une page de test")
        }
    }
}

@Composable
private fun TextEditorPanel(controller: Controller, onClose: () -> Unit) {
    val doc = controller.textDoc
    Panel("Texte") {
        OutlinedTextField(
            value = doc.text,
            onValueChange = { controller.setText(doc.copy(text = it)) },
            placeholder = { Text("Écrivez votre texte…") },
            minLines = 4,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(doc.bold, { controller.setText(doc.copy(bold = !doc.bold)) }, label = { Text("Gras") })
            FilterChip(doc.italic, { controller.setText(doc.copy(italic = !doc.italic)) }, label = { Text("Italique") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(doc.align == TextAlign.LEFT, { controller.setText(doc.copy(align = TextAlign.LEFT)) }, label = { Text("Gauche") })
            FilterChip(doc.align == TextAlign.CENTER, { controller.setText(doc.copy(align = TextAlign.CENTER)) }, label = { Text("Centré") })
            FilterChip(doc.align == TextAlign.RIGHT, { controller.setText(doc.copy(align = TextAlign.RIGHT)) }, label = { Text("Droite") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(doc.family == Font.SANS_SERIF, { controller.setText(doc.copy(family = Font.SANS_SERIF)) }, label = { Text("Sans") })
            FilterChip(doc.family == Font.SERIF, { controller.setText(doc.copy(family = Font.SERIF)) }, label = { Text("Serif") })
            FilterChip(doc.family == Font.MONOSPACED, { controller.setText(doc.copy(family = Font.MONOSPACED)) }, label = { Text("Mono") })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Taille ${doc.sizePt}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Fermer") }
        }
        Slider(
            value = doc.sizePt.toFloat(),
            onValueChange = { controller.setText(doc.copy(sizePt = it.roundToInt())) },
            valueRange = 8f..48f,
            steps = 39,
        )
    }
}

private fun pickFile(title: String, pdf: Boolean): File? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.setFilenameFilter { _, name ->
        if (pdf) name.lowercase().endsWith(".pdf")
        else Regex("(?i).*\\.(png|jpg|jpeg|bmp|gif|webp)").matches(name)
    }
    dialog.isVisible = true
    val selected = dialog.file ?: return null
    val file = File(dialog.directory, selected)
    if (pdf && !file.name.endsWith(".pdf", ignoreCase = true)) return null
    return file
}
