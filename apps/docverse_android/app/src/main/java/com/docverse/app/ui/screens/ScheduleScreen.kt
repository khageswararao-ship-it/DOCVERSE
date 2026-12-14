package com.docverse.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlarmAdd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LockClock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docverse.app.core.schedule.ScheduleDb
import com.docverse.app.core.schedule.ScheduleJobType
import com.docverse.app.core.schedule.ScheduleStatus
import com.docverse.app.core.schedule.ScheduleWorker
import com.docverse.app.core.schedule.ScheduledJob
import com.docverse.app.core.schedule.TimeLockPackage
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class ScheduleTab(val label: String) {
    CREATE("Create Schedule"),
    QUEUE("Scheduled Queue"),
    TIMELOCK_INBOX("Time-Lock Inbox")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    onExternalIntentLaunched: () -> Unit,
    onGoToConnect: () -> Unit
) {
    val context = LocalContext.current
    val scheduleDb = remember { ScheduleDb(context) }
    val packagesDir = remember { File(context.filesDir, "timelock_packages").apply { mkdirs() } }
    var jobs by remember { mutableStateOf(scheduleDb.getAllJobs()) }

    var activeTab by remember { mutableStateOf(ScheduleTab.CREATE) }
    var selectedType by remember { mutableStateOf(ScheduleJobType.SENDER_REMINDER) }
    val selectedDocs = remember { mutableStateListOf<VaultDocument>() }
    var showDocPicker by remember { mutableStateOf(false) }
    var messageText by remember { mutableStateOf("") }
    var scheduledMs by remember { mutableLongStateOf(System.currentTimeMillis() + 15 * 60 * 1000L) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val fmt = remember { SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val importLockPkgLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                packagesDir.mkdirs()
                val jobId = UUID.randomUUID().toString()
                val pkgFile = File(packagesDir, "in_$jobId.dvlock")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        pkgFile.outputStream().use { out -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Unable to read .dvlock file")
                }
                val header = TimeLockPackage.inspectHeader(pkgFile)
                val now = System.currentTimeMillis()
                val status = if (now >= header.unlockAtMs) ScheduleStatus.UNLOCKED else ScheduleStatus.RECEIVED
                val job = ScheduledJob(
                    id = jobId,
                    jobType = ScheduleJobType.TIME_LOCKED_RECEIVE,
                    documentIdsJson = "[]",
                    documentSummary = header.originalFilename,
                    messageText = "",
                    transport = "timelock",
                    scheduledForMs = header.unlockAtMs,
                    unlockAtMs = header.unlockAtMs,
                    status = status,
                    packagePath = pkgFile.absolutePath,
                    remoteRef = null,
                    createdAtMs = now
                )
                scheduleDb.insertJob(job)
                if (status == ScheduleStatus.RECEIVED) {
                    ScheduleWorker.enqueue(context, job, header.unlockAtMs)
                }
                jobs = scheduleDb.getAllJobs()
            }.onSuccess {
                activeTab = ScheduleTab.TIMELOCK_INBOX
                snackbarHostState.showSnackbar("Imported Time-Locked package into Schedule Inbox!")
            }.onFailure {
                snackbarHostState.showSnackbar("Invalid .dvlock file: ${it.message}")
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Schedule, null, tint = DocverseColors.ElectricBlue)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("DOCVERSE Schedule", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Honest transfer queue, timed reminders & encrypted .dvlock time-locks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ScheduleTab.entries.forEach { t ->
                    FilterChip(selected = activeTab == t, onClick = { activeTab = t }, label = { Text(t.label) })
                }
            }

            when (activeTab) {
                ScheduleTab.CREATE -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Schedule Type", fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = selectedType == ScheduleJobType.SENDER_REMINDER,
                                    onClick = { selectedType = ScheduleJobType.SENDER_REMINDER },
                                    label = { Text("5-Min ID Reminder") }
                                )
                                FilterChip(
                                    selected = selectedType == ScheduleJobType.NEARBY_QUEUE,
                                    onClick = { selectedType = ScheduleJobType.NEARBY_QUEUE },
                                    label = { Text("Nearby Offline Queue") }
                                )
                                FilterChip(
                                    selected = selectedType == ScheduleJobType.TIME_LOCKED_SEND,
                                    onClick = { selectedType = ScheduleJobType.TIME_LOCKED_SEND },
                                    label = { Text("Time-Locked .dvlock") }
                                )
                            }

                            OutlinedButton(onClick = { showDocPicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    if (selectedType == ScheduleJobType.TIME_LOCKED_SEND) {
                                        selectedDocs.firstOrNull()?.title?.let { "Selected: $it" } ?: "Choose PDF/File for Time-Lock"
                                    } else {
                                        "Select Vault Files (${selectedDocs.size} selected)"
                                    }
                                )
                            }

                            OutlinedTextField(
                                value = messageText,
                                onValueChange = { messageText = it },
                                label = { Text("Scheduled message / note") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text("Scheduled Time: ${fmt.format(Date(scheduledMs))}", fontWeight = FontWeight.SemiBold, color = DocverseColors.CyanAccent)
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = { scheduledMs = System.currentTimeMillis() + 60_000L }) { Text("+1 min") }
                                OutlinedButton(onClick = { scheduledMs = System.currentTimeMillis() + 15 * 60_000L }) { Text("+15 min") }
                                OutlinedButton(onClick = { scheduledMs = System.currentTimeMillis() + 3600_000L }) { Text("+1 hr") }
                                OutlinedButton(onClick = {
                                    val cal = Calendar.getInstance().apply { timeInMillis = scheduledMs }
                                    DatePickerDialog(context, { _, y, m, d ->
                                        cal.set(y, m, d)
                                        TimePickerDialog(context, { _, hh, mm ->
                                            cal.set(Calendar.HOUR_OF_DAY, hh)
                                            cal.set(Calendar.MINUTE, mm)
                                            cal.set(Calendar.SECOND, 0)
                                            scheduledMs = cal.timeInMillis
                                        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
                                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                                }) { Text("Pick Date & Time") }
                            }

                            DocverseGradientButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    scope.launch {
                                        val now = System.currentTimeMillis()
                                        val jobId = UUID.randomUUID().toString()
                                        if (selectedType == ScheduleJobType.TIME_LOCKED_SEND) {
                                            val doc = selectedDocs.firstOrNull() ?: return@launch
                                            val plainTmp = vaultRepo.decryptForViewing(doc).getOrNull()
                                            if (plainTmp != null) {
                                                packagesDir.mkdirs()
                                                val lockFile = File(packagesDir, "out_$jobId.dvlock")
                                                withContext(Dispatchers.IO) {
                                                    TimeLockPackage.createPackage(
                                                        plainFileBytes = plainTmp.readBytes(),
                                                        filename = doc.originalFilename,
                                                        messageText = messageText,
                                                        unlockAtMs = scheduledMs,
                                                        outputFile = lockFile
                                                    )
                                                }
                                                plainTmp.delete()
                                                vaultRepo.importLocalFile(
                                                    file = lockFile,
                                                    displayFilename = "${doc.title}_timelock.dvlock",
                                                    auditEvent = "TIMELOCK_CREATE"
                                                )
                                                val job = ScheduledJob(
                                                    id = jobId,
                                                    jobType = ScheduleJobType.TIME_LOCKED_SEND,
                                                    documentIdsJson = JSONArray(listOf(doc.id)).toString(),
                                                    documentSummary = "${doc.title}_timelock.dvlock",
                                                    messageText = messageText,
                                                    transport = "timelock",
                                                    scheduledForMs = scheduledMs,
                                                    unlockAtMs = scheduledMs,
                                                    status = ScheduleStatus.QUEUED,
                                                    packagePath = lockFile.absolutePath,
                                                    remoteRef = null,
                                                    createdAtMs = now
                                                )
                                                scheduleDb.insertJob(job)
                                                jobs = scheduleDb.getAllJobs()
                                                selectedDocs.clear()
                                                messageText = ""
                                                snackbarHostState.showSnackbar("Saved Time-Locked .dvlock into Vault! Send it anytime via Connect.")
                                            }
                                        } else {
                                            val idsJson = JSONArray(selectedDocs.map { it.id }).toString()
                                            val summary = selectedDocs.joinToString(", ") { it.title }
                                            val job = ScheduledJob(
                                                id = jobId,
                                                jobType = selectedType,
                                                documentIdsJson = idsJson,
                                                documentSummary = summary,
                                                messageText = messageText,
                                                transport = if (selectedType == ScheduleJobType.NEARBY_QUEUE) "nearby" else "internet",
                                                scheduledForMs = scheduledMs,
                                                unlockAtMs = scheduledMs,
                                                status = ScheduleStatus.QUEUED,
                                                packagePath = null,
                                                remoteRef = null,
                                                createdAtMs = now
                                            )
                                            scheduleDb.insertJob(job)
                                            ScheduleWorker.enqueue(context, job, scheduledMs)
                                            jobs = scheduleDb.getAllJobs()
                                            selectedDocs.clear()
                                            messageText = ""
                                            snackbarHostState.showSnackbar("Scheduled reminder queued cleanly!")
                                        }
                                    }
                                },
                                enabled = selectedDocs.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.AlarmAdd, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (selectedType == ScheduleJobType.TIME_LOCKED_SEND) "Create Time-Locked .dvlock Package"
                                    else "Schedule Notification & Queue"
                                )
                            }
                        }
                    }
                }

                ScheduleTab.QUEUE -> {
                    val outgoing = jobs.filter { it.jobType != ScheduleJobType.TIME_LOCKED_RECEIVE }
                    if (outgoing.isEmpty()) {
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(20.dp)) {
                                Text("No scheduled outgoing tasks yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        outgoing.forEach { job ->
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Icon(Icons.Rounded.NotificationsActive, null, tint = DocverseColors.ElectricBlue)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(job.documentSummary, fontWeight = FontWeight.Bold)
                                        }
                                        IconButton(onClick = {
                                            ScheduleWorker.cancel(context, job.id)
                                            scheduleDb.deleteJob(job.id)
                                            jobs = scheduleDb.getAllJobs()
                                        }) { Icon(Icons.Rounded.Delete, "Remove") }
                                    }
                                    Text(
                                        text = "Status: ${job.status.uppercase()} • ${fmt.format(Date(job.scheduledForMs))}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DocverseColors.CyanAccent
                                    )
                                    if (job.messageText.isNotBlank()) {
                                        Text("Note: \"${job.messageText}\"", style = MaterialTheme.typography.bodySmall)
                                    }
                                    OutlinedButton(onClick = onGoToConnect, modifier = Modifier.fillMaxWidth()) {
                                        Icon(Icons.Rounded.Send, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Open Connect to Send Now")
                                    }
                                }
                            }
                        }
                    }
                }

                ScheduleTab.TIMELOCK_INBOX -> {
                    OutlinedButton(
                        onClick = {
                            onExternalIntentLaunched()
                            importLockPkgLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.LockClock, null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Import .dvlock Package into Inbox")
                    }

                    val inbox = jobs.filter { it.jobType == ScheduleJobType.TIME_LOCKED_RECEIVE }
                    if (inbox.isEmpty()) {
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    "No incoming Time-Locked (.dvlock) packages yet. Import a received .dvlock file here to enforce its unlock timer.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        inbox.forEach { job ->
                            val now = System.currentTimeMillis()
                            val readyToUnlock = now >= job.unlockAtMs
                            DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = readyToUnlock) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(job.documentSummary, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (readyToUnlock) "UNLOCKED • Ready to open" else "LOCKED until ${fmt.format(Date(job.unlockAtMs))}",
                                        color = if (readyToUnlock) DocverseColors.EmeraldOk else DocverseColors.AmberWarn,
                                        fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    DocverseGradientButton(
                                        onClick = {
                                            val pkgPath = job.packagePath ?: return@DocverseGradientButton
                                            scope.launch {
                                                runCatching {
                                                    val unlocked = withContext(Dispatchers.IO) {
                                                        TimeLockPackage.tryUnlockPackage(File(pkgPath), System.currentTimeMillis())
                                                    }
                                                    val outTmp = File(packagesDir, "unlock_${unlocked.header.originalFilename}")
                                                    withContext(Dispatchers.IO) { outTmp.writeBytes(unlocked.fileBytes) }
                                                    vaultRepo.importLocalFile(outTmp, unlocked.header.originalFilename, auditEvent = "TIMELOCK_UNLOCK").getOrThrow()
                                                    outTmp.delete()
                                                    File(pkgPath).delete()
                                                    scheduleDb.updateStatus(job.id, ScheduleStatus.UNLOCKED)
                                                    scheduleDb.deleteJob(job.id)
                                                    jobs = scheduleDb.getAllJobs()
                                                    unlocked.header.messageText
                                                }.onSuccess { msg ->
                                                    val noteHint = if (msg.isNotBlank()) " Message: \"$msg\"" else ""
                                                    snackbarHostState.showSnackbar("Unlocked & saved to Vault!$noteHint")
                                                }.onFailure { err ->
                                                    snackbarHostState.showSnackbar("Still locked: ${err.message}")
                                                }
                                            }
                                        },
                                        enabled = readyToUnlock,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(if (readyToUnlock) Icons.Rounded.LockOpen else Icons.Rounded.LockClock, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (readyToUnlock) "Unlock & Save to Vault" else "Locked Until Scheduled Time")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDocPicker) {
        val activeDocs = vaultState.documents.filter { !it.isTrashed }
        ModalBottomSheet(onDismissRequest = { showDocPicker = false }) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Select Files", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.height(300.dp)) {
                    items(activeDocs, key = { it.id }) { doc ->
                        val checked = selectedDocs.any { it.id == doc.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (selectedType == ScheduleJobType.TIME_LOCKED_SEND) {
                                        selectedDocs.clear()
                                        selectedDocs.add(doc)
                                        showDocPicker = false
                                    } else {
                                        if (checked) selectedDocs.removeAll { it.id == doc.id }
                                        else selectedDocs.add(doc)
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(doc.originalFilename, modifier = Modifier.weight(1f))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                DocverseGradientButton(onClick = { showDocPicker = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("Done")
                }
            }
        }
    }
}
