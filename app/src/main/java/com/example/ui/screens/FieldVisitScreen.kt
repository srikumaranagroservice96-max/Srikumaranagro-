package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.localization.stringsFor
import com.example.data.model.AppLanguage
import com.example.data.model.Farmer
import com.example.data.model.FieldVisitRequest
import com.example.data.model.VisitRequestType
import com.example.data.model.VisitStatus
import com.example.ui.components.AgroEmptyState
import com.example.ui.components.StatusBadge
import com.example.ui.theme.ForestGreen
import com.example.ui.theme.ForestGreenDark
import com.example.ui.theme.FreshGreen
import com.example.ui.theme.agroPrimaryButtonColors
import com.example.ui.theme.StatusDueBg
import com.example.ui.theme.StatusDueText
import com.example.ui.theme.StatusInfoBg
import com.example.ui.theme.StatusInfoText
import com.example.ui.theme.StatusPaidBg
import com.example.ui.theme.StatusPaidText
import com.example.ui.theme.StatusPartialBg
import com.example.ui.theme.StatusPartialText
import com.example.ui.viewmodel.MainUiState
import java.io.File

@Composable
fun FieldVisitScreen(
    farmer: Farmer,
    uiState: MainUiState,
    onSubmitVisit: (
        village: String,
        district: String,
        cropName: String,
        fieldLocation: String,
        requestType: String,
        description: String,
        preferredDate: String,
        onSuccess: () -> Unit,
    ) -> Unit,
) {
    val s = stringsFor(uiState.language)
    var showForm by remember { mutableStateOf(false) }

    if (showForm) {
        FieldVisitFormScreen(
            farmer = farmer,
            language = uiState.language,
            isLoading = uiState.isLoading,
            onBack = { showForm = false },
            onSubmit = { village, district, crop, loc, type, desc, date ->
                onSubmitVisit(village, district, crop, loc, type, desc, date) {
                    showForm = false
                }
            },
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(22.dp)),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_field_visit_banner),
                    contentDescription = "Healthy crop leaves",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(ForestGreenDark.copy(alpha = 0.85f), ForestGreen.copy(alpha = 0.35f)),
                            ),
                        ),
                )
                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                ) {
                    Text(
                        text = s.navFieldVisit,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Expert agronomy guidance right at your field.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFDCFCE7),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { showForm = true },
                        colors = agroPrimaryButtonColors(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("open_field_visit_form_button"),
                    ) {
                        Icon(Icons.Rounded.Agriculture, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(s.requestFieldVisit, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (uiState.fieldVisits.isEmpty()) {
            item {
                AgroEmptyState(
                    icon = Icons.Rounded.Agriculture,
                    title = s.emptyVisitsTitle,
                    body = s.emptyVisitsBody,
                )
            }
        } else {
            items(uiState.fieldVisits, key = { it.id }) { visit ->
                FarmerVisitCard(visit = visit, language = uiState.language)
            }
        }
    }
}

@Composable
private fun FarmerVisitCard(visit: FieldVisitRequest, language: AppLanguage) {
    val s = stringsFor(language)
    val status = VisitStatus.fromApi(visit.status)
    val reqType = VisitRequestType.fromApi(visit.requestType)
    val (textColor, bgColor) = when (status) {
        VisitStatus.COMPLETED -> StatusPaidText to StatusPaidBg
        VisitStatus.CANCELLED -> StatusDueText to StatusDueBg
        VisitStatus.VISIT_SCHEDULED, VisitStatus.ASSIGNED -> StatusInfoText to StatusInfoBg
        VisitStatus.REQUESTED, VisitStatus.APPROVED -> StatusPartialText to StatusPartialBg
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(visit.requestCode, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                StatusBadge(
                    label = if (language == AppLanguage.TAMIL) status.displayTa else status.displayEn,
                    textColor = textColor,
                    backgroundColor = bgColor,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${visit.cropName} • ${if (language == AppLanguage.TAMIL) reqType.displayTa else reqType.displayEn}",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(visit.problemDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${visit.village}, ${visit.district} • ${visit.preferredVisitDate}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!visit.assignedOfficerName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("${s.assignedOfficer}: ${visit.assignedOfficerName}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            if (!visit.scheduledVisitDate.isNullOrBlank()) {
                Text("${s.scheduledDate}: ${visit.scheduledVisitDate}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            val latestReport = visit.reports.lastOrNull()
            if (latestReport != null) {
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                Spacer(modifier = Modifier.height(8.dp))
                Text(s.officerNotes, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(latestReport.visitNotes, style = MaterialTheme.typography.bodySmall)
                if (latestReport.recommendedProducts.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("${s.recommendedProducts}: ${latestReport.recommendedProducts}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }
                if (latestReport.followUpInstructions.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("${s.followUpInstructions}: ${latestReport.followUpInstructions}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun FieldVisitFormScreen(
    farmer: Farmer,
    language: AppLanguage,
    isLoading: Boolean,
    onBack: () -> Unit,
    onSubmit: (String, String, String, String, String, String, String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val s = stringsFor(language)

    var village by remember { mutableStateOf(farmer.village) }
    var district by remember { mutableStateOf(farmer.district) }
    var cropName by remember { mutableStateOf("") }
    var fieldLocation by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(VisitRequestType.CROP_DISEASE) }
    var description by remember { mutableStateOf("") }
    var preferredDate by remember { mutableStateOf("") }
    val selectedPhotos = remember { mutableStateListOf<Uri>() }

    // Zero-permission Android Photo Picker (Play Policy compliant)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(3),
    ) { uris ->
        selectedPhotos.clear()
        selectedPhotos.addAll(uris)
    }

    // Optional Voice Note recorder with runtime RECORD_AUDIO permission
    var isRecording by remember { mutableStateOf(false) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { recorder?.stop() }
            recorder?.release()
        }
    }

    fun startRecording() {
        runCatching {
            val dir = File(context.cacheDir, "audio").apply { mkdirs() }
            val out = File(dir, "visit_note_${System.currentTimeMillis()}.m4a")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setOutputFile(out.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            voiceFile = out
            isRecording = true
        }
    }

    fun stopRecording() {
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null
        isRecording = false
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startRecording()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(s.requestFieldVisit, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        // Auto-filled Farmer Summary
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("${farmer.fullName} (${farmer.farmerCode})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(farmer.mobileNumber, style = MaterialTheme.typography.bodySmall)
            }
        }

        OutlinedTextField(value = village, onValueChange = { village = it }, label = { Text(s.village) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text(s.district) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = cropName, onValueChange = { cropName = it }, label = { Text(s.cropName) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = fieldLocation, onValueChange = { fieldLocation = it }, label = { Text(s.fieldLocation) }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Text(s.requestType, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            VisitRequestType.entries.forEach { type ->
                FilterChip(
                    selected = selectedType == type,
                    onClick = { selectedType = type },
                    label = { Text(if (language == AppLanguage.TAMIL) type.displayTa else type.displayEn) },
                )
            }
        }

        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text(s.problemDescription) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = preferredDate,
            onValueChange = { preferredDate = it },
            label = { Text(s.preferredDate) },
            placeholder = { Text("2026-12-25") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // Photo Picker & Voice Note Buttons
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedButton(
                onClick = {
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("add_crop_photo_button"),
            ) {
                Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(s.addPhoto, maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    if (isRecording) {
                        stopRecording()
                    } else {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) startRecording() else audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("record_voice_note_button"),
            ) {
                Icon(
                    if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    null,
                    Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isRecording) s.stopRecording else s.recordVoiceNote, maxLines = 1)
            }
        }

        if (selectedPhotos.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                selectedPhotos.forEach { uri ->
                    AsyncImage(
                        model = uri,
                        contentDescription = "Selected crop photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                }
            }
        }

        if (voiceFile != null && !isRecording) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = ForestGreen, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(s.voiceRecorded, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Button(
            onClick = {
                onSubmit(village, district, cropName, fieldLocation, selectedType.apiValue, description, preferredDate)
            },
            enabled = cropName.isNotBlank() && description.isNotBlank() && preferredDate.isNotBlank() && !isLoading,
            colors = agroPrimaryButtonColors(),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("submit_field_visit_button"),
        ) {
            Text(s.submitRequest, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
