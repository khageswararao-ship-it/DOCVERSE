package com.docverse.app.ui.screens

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
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard

@Composable
fun ModuleRoadmapScreen(route: DocverseRoute) {
    val (title, phase, summary, plannedFeatures, icon) = when (route) {
        DocverseRoute.VAULT -> RoadmapInfo(
            title = "Private Document Vault",
            phase = "Core Module",
            summary = "Your private Vault lock is active. Use Vault to store encrypted files and open them with the built-in PDF Reader.",
            features = listOf(
                "Import PDFs, Images, and Docs into encrypted private storage",
                "Nested folders, tags, favorites, search & duplicate detection",
                "Recycle Bin & restore protection",
                "Built-in smooth PDF Reader with dark mode & bookmarks"
            ),
            icon = Icons.Rounded.Folder
        )
        DocverseRoute.STUDIO -> RoadmapInfo(
            title = "DOCVERSE Studio",
            phase = "Core Module",
            summary = "Offline PDF productivity suite—zero ads, zero upload limits.",
            features = listOf(
                "PDF Converter (Images / Camera / Text → PDF, PDF → PNG/JPG)",
                "PDF Compressor (Low / Medium / High with size preview)",
                "PDF Editor (Merge, Split, Rotate, Reorder, Sign & Highlight)",
                "Smart Camera Edge Scanner & Per-PDF Password Lock"
            ),
            icon = Icons.Rounded.AutoAwesomeMosaic
        )
        DocverseRoute.CONNECT -> RoadmapInfo(
            title = "DOCVERSE Connect",
            phase = "Core Module",
            summary = "Send multiple documents safely over the internet or completely offline.",
            features = listOf(
                "5-Minute temporary Receive ID + scannable QR code",
                "Explicit Receiver Accept / Reject screen",
                "End-to-end encrypted WebRTC P2P + temporary relay fallback",
                "Offline Bluetooth & Local Wi-Fi nearby transfers"
            ),
            icon = Icons.Rounded.WifiTethering
        )
        DocverseRoute.SCHEDULE -> RoadmapInfo(
            title = "DOCVERSE Schedule",
            phase = "Core Module",
            summary = "Time-locked deliveries, scheduled reminders, and queued nearby drops.",
            features = listOf(
                "Scheduled sender reminders for fresh 5-min IDs",
                "Time-locked PDFs that unlock at a set date & time",
                "Bluetooth nearby queue & clear delivery status tracking"
            ),
            icon = Icons.Rounded.Schedule
        )
        DocverseRoute.WORKSPACE -> RoadmapInfo(
            title = "DOCVERSE Workspace",
            phase = "Core Module",
            summary = "Optional team folders and document collaboration when you choose to collaborate.",
            features = listOf(
                "Shared folders with Viewer & Editor roles",
                "Comments, annotations & version history",
                "Instant access revocation & ownership control"
            ),
            icon = Icons.Rounded.Groups
        )
        else -> RoadmapInfo("", "", "", emptyList(), Icons.Rounded.Folder)
    }

    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = DocverseColors.ElectricBlue,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(phase, style = MaterialTheme.typography.labelMedium, color = DocverseColors.GlowingViolet)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }

        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("Planned Capabilities", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                plannedFeatures.forEach { item ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.padding(vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            tint = DocverseColors.CyanAccent,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private data class RoadmapInfo(
    val title: String,
    val phase: String,
    val summary: String,
    val features: List<String>,
    val icon: ImageVector
)
