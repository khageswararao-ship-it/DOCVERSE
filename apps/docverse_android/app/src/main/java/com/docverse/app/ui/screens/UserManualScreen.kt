package com.docverse.app.ui.screens

import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.docverse.app.R
import com.docverse.app.core.security.OnboardingPolicy
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserManualScreen(
    onExternalIntentLaunched: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme

    val sections = listOf(
        ManualSectionData(
            title = "1. Agreement, Default Reader & Login",
            imageRes = R.drawable.manual_1_onboarding,
            body = "• Scroll to the bottom of DOCVERSE's rules and tap Make DOCVERSE Default App / Reader.\n• Check the agreement box and tap Accept Rules & Continue.\n• Enter your Full Name and set your App Password / PIN (and optional Biometrics), then save your Recovery Key offline."
        ),
        ManualSectionData(
            title = "2. Home Dashboard & Navigation",
            imageRes = R.drawable.manual_2_home,
            body = "• Use the 4 bottom tabs (Home, Vault, Studio, Connect) and the top-right More (☰) menu for Schedule, Workspace, Backup & Sync, Insights, Automation, User Manual, and About.\n• Tap the Vault & Free card anytime to jump straight into your files.\n• Use Share DOCVERSE App (.apk) at the bottom of Home or Settings to share the app with anyone."
        ),
        ManualSectionData(
            title = "3. All Mobile Files, Vault & Permanent Delete",
            imageRes = R.drawable.manual_3_vault,
            body = "• Allow Photos & Videos and All Files Access so DOCVERSE displays all files across your phone without manual importing.\n• Tap any PDF, image, or text file to read directly. Use Protect in Vault (Shield) to lock an encrypted copy, Quick Share (Share) to send, or Delete Forever (Trash) to erase permanently.\n• Recently Deleted holds Vault items for 30 days with 1-tap Restore or Empty All."
        ),
        ManualSectionData(
            title = "4. DOCVERSE Studio (5 Offline PDF Tools)",
            imageRes = R.drawable.manual_4_studio,
            body = "• PDF Converter: Combine images, camera shots, or text into PDF, or export PDF pages to PNG/JPG.\n• PDF Compressor: Shrink PDFs (Low / Medium / High) with size preview.\n• PDF Editor: Merge, split, reorder, rotate, highlight, sign, and watermark.\n• Document Scanner: Camera scan with crop, filters, and offline OCR.\n• PDF Protection: Lock or unlock individual PDFs."
        ),
        ManualSectionData(
            title = "5. Quick Share, Saved Contacts & Connect",
            imageRes = R.drawable.manual_5_connect,
            body = "• Tap Quick Share on any file to send via Instant Quick Share / Bluetooth, DOCVERSE Nearby Offline (Bluetooth / Wi-Fi Direct), or DOCVERSE Internet (5-Minute ID).\n• In Connect -> Send, pick files directly from All Mobile or Vault without moving them first.\n• Save frequent recipients' names in History or Nearby so you can pick them in 1 tap next time."
        ),
        ManualSectionData(
            title = "6. Schedule, Backup, Workspaces & Settings",
            imageRes = R.drawable.manual_6_settings,
            body = "• Schedule reminders or Time-Locked Packages (.dvlock).\n• Export & restore password-locked .pdfvault backups.\n• Create Workspaces with Viewer/Editor roles, comments, and version history.\n• Set App Lock timer (Off, Immediate, 15s, 30s, 1m). Verify 5 friends' check-in codes to unlock editing your name. Receive automatic update notifications whenever a new version launches."
        )
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("DOCVERSE User Manual", fontWeight = FontWeight.Bold)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        onExternalIntentLaunched()
                        val guideText = buildString {
                            appendLine("DOCVERSE Official User Manual")
                            appendLine("Created by ${OnboardingPolicy.CREATOR_NAME}")
                            appendLine()
                            sections.forEach { s ->
                                appendLine(s.title)
                                appendLine(s.body)
                                appendLine()
                            }
                            appendLine("✨ Created by ${OnboardingPolicy.CREATOR_NAME} ✨")
                        }
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "DOCVERSE User Manual")
                            putExtra(Intent.EXTRA_TEXT, guideText)
                        }
                        context.startActivity(
                            Intent.createChooser(send, "Share DOCVERSE User Manual")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share User Manual")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("How to Use DOCVERSE", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Visual step-by-step guide to every feature inside DOCVERSE. Tap the Share icon at the top right to send this guide to anyone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            sections.forEach { sec ->
                DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = sec.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = DocverseColors.ElectricBlue
                        )
                        Image(
                            painter = painterResource(sec.imageRes),
                            contentDescription = sec.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Text(
                            text = sec.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, DocverseColors.ElectricBlue.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "✨ Created by ${OnboardingPolicy.CREATOR_NAME} ✨",
                        fontWeight = FontWeight.Bold,
                        color = DocverseColors.CyanAccent,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

private data class ManualSectionData(
    val title: String,
    @DrawableRes val imageRes: Int,
    val body: String
)
