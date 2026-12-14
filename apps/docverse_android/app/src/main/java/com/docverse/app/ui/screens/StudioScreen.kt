package com.docverse.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docverse.app.core.studio.DocumentScannerProcessor
import com.docverse.app.core.studio.PdfStudioEngine
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState

private enum class StudioTool {
    HUB, CONVERTER, COMPRESSOR, EDITOR, SCANNER, PROTECTION
}

@Composable
fun StudioScreen(
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onExternalIntentLaunched: () -> Unit
) {
    val context = LocalContext.current
    val studioEngine = remember { PdfStudioEngine(context) }
    val scannerProcessor = remember { DocumentScannerProcessor(context) }
    var activeTool by remember { mutableStateOf(StudioTool.HUB) }

    if (activeTool != StudioTool.HUB) {
        BackHandler { activeTool = StudioTool.HUB }
    }

    when (activeTool) {
        StudioTool.CONVERTER -> StudioConverterScreen(
            studioEngine = studioEngine,
            vaultRepo = vaultRepo,
            vaultState = vaultState,
            onExternalIntentLaunched = onExternalIntentLaunched,
            onBack = { activeTool = StudioTool.HUB }
        )
        StudioTool.COMPRESSOR -> StudioCompressorScreen(
            studioEngine = studioEngine,
            vaultRepo = vaultRepo,
            vaultState = vaultState,
            onBack = { activeTool = StudioTool.HUB }
        )
        StudioTool.EDITOR -> StudioEditorScreen(
            studioEngine = studioEngine,
            scannerProcessor = scannerProcessor,
            vaultRepo = vaultRepo,
            vaultState = vaultState,
            onBack = { activeTool = StudioTool.HUB }
        )
        StudioTool.SCANNER -> StudioScannerScreen(
            scannerProcessor = scannerProcessor,
            studioEngine = studioEngine,
            vaultRepo = vaultRepo,
            onExternalIntentLaunched = onExternalIntentLaunched,
            onBack = { activeTool = StudioTool.HUB }
        )
        StudioTool.PROTECTION -> StudioProtectionScreen(
            studioEngine = studioEngine,
            vaultRepo = vaultRepo,
            vaultState = vaultState,
            onBack = { activeTool = StudioTool.HUB }
        )
        StudioTool.HUB -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("DOCVERSE Studio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "100% offline PDF tools—zero ads, zero file-size limits, saved encrypted directly into your Vault.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                StudioToolCard(
                    title = "Document Scanner & OCR",
                    subtitle = "Camera or photo scan with crop, B&W/document enhance filters, multi-page PDF, and offline searchable OCR.",
                    icon = Icons.Rounded.DocumentScanner,
                    accent = DocverseColors.CyanAccent,
                    onClick = { activeTool = StudioTool.SCANNER }
                )

                StudioToolCard(
                    title = "PDF Converter",
                    subtitle = "Images → PDF (reorder, page size, margins), Notes/Text → PDF, and PDF Pages → PNG/JPG.",
                    icon = Icons.Rounded.Transform,
                    accent = DocverseColors.ElectricBlue,
                    onClick = { activeTool = StudioTool.CONVERTER }
                )

                StudioToolCard(
                    title = "PDF Compressor",
                    subtitle = "Low, Medium, High, or Custom quality compression with exact before-and-after size preview.",
                    icon = Icons.Rounded.Compress,
                    accent = DocverseColors.EmeraldOk,
                    onClick = { activeTool = StudioTool.COMPRESSOR }
                )

                StudioToolCard(
                    title = "PDF Editor & Signatures",
                    subtitle = "Merge PDFs, split/extract/reorder/rotate/delete/insert pages, draw reusable signatures & watermarks.",
                    icon = Icons.Rounded.EditNote,
                    accent = DocverseColors.GlowingViolet,
                    onClick = { activeTool = StudioTool.EDITOR }
                )

                StudioToolCard(
                    title = "PDF Password Protection",
                    subtitle = "Encrypt individual PDFs with a password before sharing, or remove protection with your valid password.",
                    icon = Icons.Rounded.Lock,
                    accent = DocverseColors.AmberWarn,
                    onClick = { activeTool = StudioTool.PROTECTION }
                )
            }
        }
    }
}

@Composable
private fun StudioToolCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(3.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
