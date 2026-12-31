package com.betsuni.proj20mb.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HdrOn
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.betsuni.proj20mb.media.BitratePlanner
import com.betsuni.proj20mb.media.Mp4MetadataReader
import com.betsuni.proj20mb.model.AudioCodecOption
import com.betsuni.proj20mb.model.AudioMode
import com.betsuni.proj20mb.model.CodecAvailability
import com.betsuni.proj20mb.model.CompressionConfig
import com.betsuni.proj20mb.model.CompressionJobState
import com.betsuni.proj20mb.model.CompressionResult
import com.betsuni.proj20mb.model.EncoderPreference
import com.betsuni.proj20mb.model.EncodingPlan
import com.betsuni.proj20mb.model.HdrHandling
import com.betsuni.proj20mb.model.MaxResolutionOption
import com.betsuni.proj20mb.model.ScalingFilter
import com.betsuni.proj20mb.model.TargetPreset
import com.betsuni.proj20mb.model.VideoCodecOption
import com.betsuni.proj20mb.model.VideoMetadata
import com.betsuni.proj20mb.util.Formatters
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressionScreen(
    uiState: CompressionUiState,
    onPickVideo: () -> Unit,
    onSelectPreset: (TargetPreset) -> Unit,
    onUpdateCustomSizeMb: (Double) -> Unit,
    onUpdateCustomBitrateKbps: (Int) -> Unit,
    onSelectVideoCodec: (VideoCodecOption) -> Unit,
    onSelectAudioMode: (AudioMode) -> Unit,
    onUpdateAudioBitrateKbps: (Int) -> Unit,
    onSelectScalingFilter: (ScalingFilter) -> Unit,
    onSelectHdrHandling: (HdrHandling) -> Unit,
    onSelectEncoderPreference: (EncoderPreference) -> Unit,
    onUpdateSafetyMargin: (Int) -> Unit,
    onUpdateResolutionBpp: (Float) -> Unit,
    onSelectMaxResolution: (MaxResolutionOption) -> Unit,
    onSetPreferTenBit: (Boolean) -> Unit,
    onSetDownshiftFps: (Boolean) -> Unit,
    onSetAutoRetry: (Boolean) -> Unit,
    onSetPreserveMetadata: (Boolean) -> Unit,
    onSetShowDebugLog: (Boolean) -> Unit,
    onStartCompression: () -> Unit,
    onCancelCompression: () -> Unit,
    onResetToConfigure: () -> Unit,
    onClearVideo: () -> Unit,
    onShareOutput: (CompressionResult) -> Unit,
    onSaveOutput: (CompressionResult) -> Unit,
    onSaveDebugLog: (List<String>) -> Unit
) {
    val showBottomCompressBar = uiState.metadata != null &&
        uiState.plan != null &&
        uiState.jobState is CompressionJobState.Idle

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        topBar = {
            TopAppBar(
                title = {
                    Text("20mb", fontWeight = FontWeight.Bold)
                },
                actions = {
                    if (uiState.metadata != null && uiState.jobState !is CompressionJobState.Encoding) {
                        TextButton(onClick = onPickVideo) {
                            Text("Change")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (showBottomCompressBar) {
                val plan = uiState.plan
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Est. ${Formatters.formatBytes(plan.estimatedSizeBytes)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${plan.targetWidth}×${plan.targetHeight} · ${uiState.config.videoCodec.label} · ${plan.resolvedContainer.label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onStartCompression,
                            enabled = uiState.codecAvailabilities[uiState.config.videoCodec]?.isSupported == true,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
                        ) {
//                            Icon(
//                                imageVector = Icons.Outlined.Compress,
//                                contentDescription = null,
//                                modifier = Modifier.size(18.dp)
//                            )
//                            Spacer(Modifier.width(8.dp))
                            Text(if (plan.alreadyMeetsTarget) "Re-encode" else "Compress")
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                uiState.isProbing -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("Inspecting clip…", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                uiState.jobState is CompressionJobState.Encoding -> {
                    EncodingStateView(
                        state = uiState.jobState,
                        showDebugLog = uiState.config.showDebugLog,
                        onCancel = onCancelCompression,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    )
                }

                uiState.jobState is CompressionJobState.Completed -> {
                    CompletedStateView(
                        result = uiState.jobState.result,
                        showDebugLog = uiState.config.showDebugLog,
                        saveMessage = uiState.saveMessage,
                        debugLogSaveMessage = uiState.debugLogSaveMessage,
                        onShare = { onShareOutput(uiState.jobState.result) },
                        onSave = { onSaveOutput(uiState.jobState.result) },
                        onSaveDebugLog = { onSaveDebugLog(uiState.jobState.result.debugLogs) },
                        onTweakAndRetry = onResetToConfigure,
                        onPickAnother = onPickVideo,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    )
                }

                uiState.metadata == null -> {
                    EmptyStateView(
                        errorMessage = uiState.probeError,
                        onPickVideo = onPickVideo,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                    )
                }

                else -> {
                    ConfigureContent(
                        metadata = uiState.metadata,
                        uiState = uiState,
                        onSelectPreset = onSelectPreset,
                        onUpdateCustomSizeMb = onUpdateCustomSizeMb,
                        onUpdateCustomBitrateKbps = onUpdateCustomBitrateKbps,
                        onSelectVideoCodec = onSelectVideoCodec,
                        onSelectAudioMode = onSelectAudioMode,
                        onUpdateAudioBitrateKbps = onUpdateAudioBitrateKbps,
                        onSelectScalingFilter = onSelectScalingFilter,
                        onSelectHdrHandling = onSelectHdrHandling,
                        onSelectEncoderPreference = onSelectEncoderPreference,
                        onUpdateSafetyMargin = onUpdateSafetyMargin,
                        onUpdateResolutionBpp = onUpdateResolutionBpp,
                        onSelectMaxResolution = onSelectMaxResolution,
                        onSetPreferTenBit = onSetPreferTenBit,
                        onSetDownshiftFps = onSetDownshiftFps,
                        onSetAutoRetry = onSetAutoRetry,
                        onSetPreserveMetadata = onSetPreserveMetadata,
                        onSetShowDebugLog = onSetShowDebugLog,
                        onSaveDebugLog = onSaveDebugLog,
                        onDismissFailure = onResetToConfigure,
                        onClearVideo = onClearVideo
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyStateView(
    errorMessage: String?,
    onPickVideo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(88.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Compress,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(44.dp)
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = "Shrink clips to fit anywhere",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Share a video from your Gallery to 20mb, or pick one below.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (errorMessage != null) {
            Spacer(Modifier.height(16.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onPickVideo,
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)
        ) {
            Icon(Icons.Outlined.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Pick video")
        }
    }
}

@Composable
private fun ConfigureContent(
    metadata: VideoMetadata,
    uiState: CompressionUiState,
    onSelectPreset: (TargetPreset) -> Unit,
    onUpdateCustomSizeMb: (Double) -> Unit,
    onUpdateCustomBitrateKbps: (Int) -> Unit,
    onSelectVideoCodec: (VideoCodecOption) -> Unit,
    onSelectAudioMode: (AudioMode) -> Unit,
    onUpdateAudioBitrateKbps: (Int) -> Unit,
    onSelectScalingFilter: (ScalingFilter) -> Unit,
    onSelectHdrHandling: (HdrHandling) -> Unit,
    onSelectEncoderPreference: (EncoderPreference) -> Unit,
    onUpdateSafetyMargin: (Int) -> Unit,
    onUpdateResolutionBpp: (Float) -> Unit,
    onSelectMaxResolution: (MaxResolutionOption) -> Unit,
    onSetPreferTenBit: (Boolean) -> Unit,
    onSetDownshiftFps: (Boolean) -> Unit,
    onSetAutoRetry: (Boolean) -> Unit,
    onSetPreserveMetadata: (Boolean) -> Unit,
    onSetShowDebugLog: (Boolean) -> Unit,
    onSaveDebugLog: (List<String>) -> Unit,
    onDismissFailure: () -> Unit,
    onClearVideo: () -> Unit
) {
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (uiState.jobState is CompressionJobState.Failed && !uiState.jobState.cancelled) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = uiState.jobState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismissFailure) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Dismiss",
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
            if (uiState.config.showDebugLog && uiState.jobState.debugLogs.isNotEmpty()) {
                DebugLogCard(
                    logs = uiState.jobState.debugLogs,
                    saveMessage = uiState.debugLogSaveMessage,
                    onLongClick = { onSaveDebugLog(uiState.jobState.debugLogs) }
                )
            }
        }

        VideoSummaryCard(
            metadata = metadata,
            thumbnail = uiState.thumbnail,
            onClear = onClearVideo
        )

        TargetCard(
            config = uiState.config,
            onSelectPreset = onSelectPreset,
            onUpdateCustomSizeMb = onUpdateCustomSizeMb,
            onUpdateCustomBitrateKbps = onUpdateCustomBitrateKbps
        )

        CodecCard(
            metadata = metadata,
            config = uiState.config,
            plan = uiState.plan,
            codecAvailabilities = uiState.codecAvailabilities,
            onSelectVideoCodec = onSelectVideoCodec,
            onSelectHdrHandling = onSelectHdrHandling
        )

        uiState.plan?.let { plan ->
            PlanSummaryCard(metadata = metadata, plan = plan)
        }

        AdvancedCard(
            expanded = advancedExpanded,
            onToggle = { advancedExpanded = !advancedExpanded },
            metadata = metadata,
            config = uiState.config,
            plan = uiState.plan,
            availableAudioCodecs = uiState.availableAudioCodecs,
            onSelectEncoderPreference = onSelectEncoderPreference,
            onSelectScalingFilter = onSelectScalingFilter,
            onSelectAudioMode = onSelectAudioMode,
            onUpdateSafetyMargin = onUpdateSafetyMargin,
            onUpdateResolutionBpp = onUpdateResolutionBpp,
            onSelectMaxResolution = onSelectMaxResolution,
            onSetPreferTenBit = onSetPreferTenBit,
            onUpdateAudioBitrateKbps = onUpdateAudioBitrateKbps,
            onSetDownshiftFps = onSetDownshiftFps,
            onSetAutoRetry = onSetAutoRetry,
            onSetPreserveMetadata = onSetPreserveMetadata,
            onSetShowDebugLog = onSetShowDebugLog
        )

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun VideoSummaryCard(
    metadata: VideoMetadata,
    thumbnail: android.graphics.Bitmap?,
    onClear: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = "Video thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.VideoFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = metadata.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${Formatters.formatBytes(metadata.sizeBytes)} · ${Formatters.formatDuration(metadata.durationMs)} · ${metadata.displayWidth}×${metadata.displayHeight} · ${metadata.frameRate.roundToInt()} fps",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (metadata.isHdr) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (metadata.isHdr) {
                                Icon(
                                    Icons.Outlined.HdrOn,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                            Text(
                                text = metadata.hdrLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (metadata.isHdr) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    if (metadata.videoBitrateBps > 0) {
                        Text(
                            text = Formatters.formatBitrate(metadata.videoBitrateBps),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            IconButton(onClick = onClear) {
                Icon(Icons.Outlined.Close, contentDescription = "Clear clip")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TargetCard(
    config: CompressionConfig,
    onSelectPreset: (TargetPreset) -> Unit,
    onUpdateCustomSizeMb: (Double) -> Unit,
    onUpdateCustomBitrateKbps: (Int) -> Unit
) {
    var presetMenuExpanded by remember { mutableStateOf(false) }
    var customSizeText by remember(config.preset) {
        mutableStateOf(String.format(Locale.US, "%.1f", config.customSizeMb))
    }
    var customBitrateText by remember(config.preset) {
        mutableStateOf(config.customVideoBitrateKbps.toString())
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Target", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

            ExposedDropdownMenuBox(
                expanded = presetMenuExpanded,
                onExpandedChange = { presetMenuExpanded = it }
            ) {
                OutlinedTextField(
                    value = config.preset.label,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetMenuExpanded)
                    },
                    colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = presetMenuExpanded,
                    onDismissRequest = { presetMenuExpanded = false }
                ) {
                    TargetPreset.entries.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.label) },
                            onClick = {
                                onSelectPreset(preset)
                                presetMenuExpanded = false
                            },
                            contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                        )
                    }
                }
            }

            AnimatedVisibility(visible = config.preset == TargetPreset.CUSTOM_SIZE) {
                OutlinedTextField(
                    value = customSizeText,
                    onValueChange = { input ->
                        customSizeText = input
                        input.toDoubleOrNull()?.let(onUpdateCustomSizeMb)
                    },
                    label = { Text("Target file size (MB)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            AnimatedVisibility(visible = config.preset == TargetPreset.CUSTOM_BITRATE) {
                OutlinedTextField(
                    value = customBitrateText,
                    onValueChange = { input ->
                        customBitrateText = input
                        input.toIntOrNull()?.let(onUpdateCustomBitrateKbps)
                    },
                    label = { Text("Video bitrate (kbps)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (config.isSizeTargeted) {
                val targetMb = (config.targetSizeBytes ?: 20_000_000L) / 1_000_000.0
                val budgetedMb = targetMb * (config.safetyMarginPercent / 100.0)
                Text(
                    text = String.format(
                        Locale.US,
                        "Targeting %.1f MB (%d%% safety margin)",
                        budgetedMb,
                        config.safetyMarginPercent
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CodecCard(
    metadata: VideoMetadata,
    config: CompressionConfig,
    plan: EncodingPlan?,
    codecAvailabilities: Map<VideoCodecOption, CodecAvailability>,
    onSelectVideoCodec: (VideoCodecOption) -> Unit,
    onSelectHdrHandling: (HdrHandling) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Codec", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                VideoCodecOption.entries.forEachIndexed { index, option ->
                    val avail = codecAvailabilities[option]
                    val preferred = avail?.preferredEncoder(config.encoderPreference)
                    val tag = when {
                        preferred == null -> "N/A"
                        preferred.isHardwareAccelerated -> "HW"
                        else -> "SW"
                    }
                    SegmentedButton(
                        selected = config.videoCodec == option,
                        onClick = { onSelectVideoCodec(option) },
                        enabled = avail?.isSupported == true,
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = VideoCodecOption.entries.size
                        ),
                        label = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(option.label, maxLines = 1)
                                Text(
                                    text = tag,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (preferred?.isHardwareAccelerated == true) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    )
                }
            }

            val selectedCap = codecAvailabilities[config.videoCodec]?.preferredEncoder(config.encoderPreference)
            val audioSummary = when {
                plan == null || !plan.includeAudio -> "No audio"
                plan.copyAudioStream -> "Audio copy"
                else -> "${plan.resolvedAudioCodec?.label ?: "Audio"} ${plan.audioBitrateBps / 1000}k"
            }
            Text(
                text = buildString {
                    append(config.videoCodec.subtitle)
                    if (plan != null) {
                        append(" · ")
                        append(audioSummary)
                        append(" · ")
                        append(plan.resolvedContainer.label)
                    }
                    if (selectedCap != null) {
                        append("\nEncoder: ")
                        append(selectedCap.encoderName)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (selectedCap != null && (selectedCap.maxWidth <= 512 || selectedCap.maxHeight <= 512)) {
                Text(
                    text = "This encoder reports a max resolution of ${selectedCap.maxWidth}×${selectedCap.maxHeight} (common on AOSP software encoders like c2.android.hevc.encoder).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            if (config.videoCodec == VideoCodecOption.AV1 && selectedCap?.isHardwareAccelerated == false) {
                Text(
                    text = "This device uses a software AV1 encoder — encoding will be noticeably slower than AVC/HEVC.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            if (metadata.isHdr) {
                HorizontalDivider()
                Text(
                    text = "HDR Source (${metadata.hdrLabel})",
                    style = MaterialTheme.typography.labelLarge
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    HdrHandling.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = config.hdrHandling == mode,
                            onClick = { onSelectHdrHandling(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = HdrHandling.entries.size
                            ),
                            label = { Text(mode.label, maxLines = 1) }
                        )
                    }
                }
                Text(
                    text = if (metadata.isHlg && config.hdrHandling == HdrHandling.KEEP_HDR) {
                        "HLG passthrough is enabled — preserves color profile metadata and usually stays natural in SDR viewers."
                    } else {
                        config.hdrHandling.description
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PlanSummaryCard(
    metadata: VideoMetadata,
    plan: EncodingPlan
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Planned Output",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )

            val scaleLabel = if (plan.scalingRatio < 0.999) {
                String.format(Locale.US, " (%.2f×)", plan.scalingRatio)
            } else {
                " (source)"
            }
            val fpsLabel = if (plan.targetFrameRate < metadata.frameRate.roundToInt() - 2) {
                "${metadata.frameRate.roundToInt()} → ${plan.targetFrameRate} fps"
            } else {
                "${plan.targetFrameRate} fps"
            }

            Text(
                text = "${plan.targetWidth}×${plan.targetHeight}$scaleLabel · $fpsLabel · ${if (plan.willKeepHdr) metadata.hdrLabel else "SDR"} · ${plan.resolvedContainer.label}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Text(
                text = buildString {
                    append("Video ${Formatters.formatBitrate(plan.videoBitrateBps)}")
                    if (plan.cappedByMaxBitrate) append(" (capped)")
                    when {
                        !plan.includeAudio -> append(" · No audio")
                        plan.copyAudioStream -> append(" · Copy audio (~${plan.audioBitrateBps / 1000} kbps)")
                        else -> append(" · ${plan.resolvedAudioCodec?.label ?: "Audio"} ${plan.audioBitrateBps / 1000} kbps")
                    }
                    append(String.format(Locale.US, " · %.3f bpp", plan.bitsPerPixel))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
            )

            if (plan.infoNotice != null) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp).padding(top = 1.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = plan.infoNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            if (plan.warningMessage != null) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp).padding(top = 1.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = plan.warningMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AdvancedCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    metadata: VideoMetadata,
    config: CompressionConfig,
    plan: EncodingPlan?,
    availableAudioCodecs: Set<AudioCodecOption>,
    onSelectEncoderPreference: (EncoderPreference) -> Unit,
    onSelectScalingFilter: (ScalingFilter) -> Unit,
    onSelectAudioMode: (AudioMode) -> Unit,
    onUpdateSafetyMargin: (Int) -> Unit,
    onUpdateResolutionBpp: (Float) -> Unit,
    onSelectMaxResolution: (MaxResolutionOption) -> Unit,
    onSetPreferTenBit: (Boolean) -> Unit,
    onUpdateAudioBitrateKbps: (Int) -> Unit,
    onSetDownshiftFps: (Boolean) -> Unit,
    onSetAutoRetry: (Boolean) -> Unit,
    onSetPreserveMetadata: (Boolean) -> Unit,
    onSetShowDebugLog: (Boolean) -> Unit
) {
    val canCopyAudio = metadata.hasAudio &&
        plan != null &&
        BitratePlanner.canCopyAudioInto(metadata.audioMimeType, plan.resolvedContainer)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Advanced",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand"
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Encoder selection", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            EncoderPreference.entries.forEachIndexed { index, pref ->
                                SegmentedButton(
                                    selected = config.encoderPreference == pref,
                                    onClick = { onSelectEncoderPreference(pref) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = EncoderPreference.entries.size
                                    ),
                                    label = { Text(pref.label) }
                                )
                            }
                        }
                        Text(
                            text = "Keyframe interval (GOP): ${config.iFrameIntervalSeconds.roundToInt()}s · Max 60 fps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Scaling filter", style = MaterialTheme.typography.labelLarge)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            ScalingFilter.entries.forEachIndexed { index, filter ->
                                SegmentedButton(
                                    selected = config.scalingFilter == filter,
                                    onClick = { onSelectScalingFilter(filter) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = ScalingFilter.entries.size
                                    ),
                                    label = { Text(filter.label, maxLines = 1) }
                                )
                            }
                        }
                        val isScaling = plan != null &&
                            (plan.targetWidth != metadata.displayWidth || plan.targetHeight != metadata.displayHeight)
                        Text(
                            text = if (isScaling) {
                                config.scalingFilter.description
                            } else {
                                "${config.scalingFilter.description} (no resize needed at this bitrate)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (metadata.hasAudio) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Force audio codec", style = MaterialTheme.typography.labelLarge)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val hasAac = AudioCodecOption.AAC_LC in availableAudioCodecs ||
                                    AudioCodecOption.HE_AAC in availableAudioCodecs ||
                                    AudioCodecOption.HE_AAC_V2 in availableAudioCodecs
                                AudioMode.entries.forEach { mode ->
                                    val enabled = when (mode) {
                                        AudioMode.AAC -> hasAac
                                        AudioMode.OPUS -> AudioCodecOption.OPUS in availableAudioCodecs
                                        AudioMode.COPY -> canCopyAudio
                                        AudioMode.AUTO, AudioMode.MUTE -> true
                                    }
                                    FilterChip(
                                        selected = config.audioMode == mode,
                                        onClick = { onSelectAudioMode(mode) },
                                        enabled = enabled,
                                        label = { Text(mode.label) }
                                    )
                                }
                            }
                            if (config.audioMode == AudioMode.AUTO) {
                                Text(
                                    text = "Auto copies source audio when it fits your selected bitrate, otherwise pairs AAC with AVC/HEVC and Opus with AV1.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (plan != null && plan.includeAudio && (!plan.copyAudioStream || config.audioMode == AudioMode.AUTO)) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Audio bitrate", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        "${config.audioBitrateKbps} kbps",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = config.audioBitrateKbps.toFloat(),
                                    onValueChange = { onUpdateAudioBitrateKbps((it / 16f).roundToInt() * 16) },
                                    valueRange = 32f..256f,
                                    steps = 13
                                )
                                val resolvedAudio = plan.resolvedAudioCodec
                                val audioNote = when {
                                    plan.copyAudioStream && config.audioMode == AudioMode.AUTO ->
                                        "Using stream copy"
                                    resolvedAudio == AudioCodecOption.HE_AAC_V2 ->
                                        "Using HE-AACv2 below ${BitratePlanner.HE_AAC_V2_MAX_COERCE_KBPS} kbps (stereo)"
                                    resolvedAudio == AudioCodecOption.HE_AAC ->
                                        "Using HE-AAC below ${BitratePlanner.HE_AAC_MAX_COERCE_KBPS} kbps"
                                    else -> null
                                }
                                if (audioNote != null) {
                                    Text(
                                        text = audioNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (config.isSizeTargeted) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Safety margin", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${config.safetyMarginPercent}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Slider(
                                value = config.safetyMarginPercent.toFloat(),
                                onValueChange = { onUpdateSafetyMargin(it.roundToInt()) },
                                valueRange = 75f..100f,
                                steps = 24
                            )
                        }
                    }

                    Column {
                        val ref1080Mbps =
                            (config.resolutionBppThreshold * config.videoCodec.efficiencyFactor * 1920.0 * 1080.0 * 30.0) / 1_000_000.0
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Resolution BPP threshold", style = MaterialTheme.typography.labelLarge)
                            Text(
                                String.format(Locale.US, "%.3f", config.resolutionBppThreshold),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = config.resolutionBppThreshold,
                            onValueChange = { onUpdateResolutionBpp((it * 200f).roundToInt() / 200f) },
                            valueRange = 0.025f..0.100f
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "Maintains 1080p down to ~%.2f Mbps for %s",
                                ref1080Mbps,
                                config.videoCodec.label
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Max resolution", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            MaxResolutionOption.entries.forEach { option ->
                                FilterChip(
                                    selected = config.maxResolution == option,
                                    onClick = { onSelectMaxResolution(option) },
                                    label = { Text(option.label) }
                                )
                            }
                        }
                        Text(
                            text = if (config.maxResolution == MaxResolutionOption.UNLIMITED) {
                                "Uses source resolution unless bitrate requires downscaling (never upsizes)"
                            } else {
                                "Caps short edge at ${config.maxResolution.maxShortEdge}px (never upsizes smaller clips)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val tenBitCodec = config.videoCodec == VideoCodecOption.HEVC ||
                        config.videoCodec == VideoCodecOption.AV1
                    val tenBitSupported = tenBitCodec && plan?.encoderCapability?.supportsMain10 == true
                    SwitchRow(
                        title = "Prefer 10-bit SDR output",
                        subtitle = when {
                            !tenBitCodec -> "Only available for HEVC and AV1"
                            !tenBitSupported -> "Selected encoder does not advertise Main10"
                            else -> "Reduces banding for HEVC/AV1 clips, may reduce compatibility"
                        },
                        checked = config.preferTenBit && tenBitSupported,
                        enabled = tenBitSupported,
                        onCheckedChange = onSetPreferTenBit
                    )

//                    SwitchRow(
//                        title = "Downshift 60 → 30 fps when tight",
//                        subtitle = "Optional — 5s GOP keeps 60 fps efficient by default",
//                        checked = config.downshiftFpsWhenTight,
//                        onCheckedChange = onSetDownshiftFps
//                    )

                    if (config.isSizeTargeted) {
                        SwitchRow(
                            title = "Auto-retry on overshoot",
                            subtitle = "Re-encodes once at lower bitrate if output exceeds cap",
                            checked = config.autoRetryOnOvershoot,
                            onCheckedChange = onSetAutoRetry
                        )
                    }

                    val hasDate = metadata.creationTimeMs != null
                    val hasLocation = metadata.locationLatitude != null && metadata.locationLongitude != null
                    val extraTags = metadata.extraMetadataKeys
                        .filter { key ->
                            Mp4MetadataReader.shouldCopyMdtaKey(key, metadata.frameRate, plan?.targetFrameRate)
                        }
                        .distinct()
                    val foundParts = buildList {
                        if (hasDate) add("date (mvhd)")
                        if (hasLocation) add("GPS (©xyz)")
                        if (metadata.hasXmpMetadata) add("XMP (uuid)")
                        if (extraTags.isNotEmpty()) add("mdta (${extraTags.joinToString(", ")})")
                    }
                    val metadataSubtitle = if (foundParts.isNotEmpty()) {
                        "Copies ${foundParts.joinToString(", ")}"
                    } else {
                        "Copies date, GPS, XMP & MP4 tags when present (none found in this clip)"
                    }
                    SwitchRow(
                        title = "Preserve original metadata",
                        subtitle = metadataSubtitle,
                        checked = config.preserveMetadata,
                        onCheckedChange = onSetPreserveMetadata
                    )

                    SwitchRow(
                        title = "Show debug log",
                        subtitle = "Shows encoder stats and codec logcat; hold after encoding to save",
                        checked = config.showDebugLog,
                        onCheckedChange = onSetShowDebugLog
                    )
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.6f)
            )
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun EncodingStateView(
    state: CompressionJobState.Encoding,
    showDebugLog: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val projectedOver = state.projectedSizeBytes != null &&
        state.targetSizeBytes != null &&
        state.projectedSizeBytes > state.targetSizeBytes

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "${state.progressPercent}%",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { state.progressPercent / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = state.statusText,
            style = MaterialTheme.typography.titleSmall
        )
        if (state.maxAttempts > 1) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Pass ${state.attempt}/${state.maxAttempts}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(Modifier.height(20.dp))

        // Live telemetry readout
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    TelemetryCell(
                        label = "Elapsed",
                        value = Formatters.formatElapsed(state.elapsedMs),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryCell(
                        label = "ETA",
                        value = state.etaMs?.let { Formatters.formatElapsed(it) } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryCell(
                        label = "Speed",
                        value = state.speedMultiplier?.let { String.format(Locale.US, "%.2f×", it) } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider()
                Row(modifier = Modifier.fillMaxWidth()) {
                    TelemetryCell(
                        label = "Written",
                        value = Formatters.formatBytes(state.bytesWritten),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryCell(
                        label = "Projected",
                        value = state.projectedSizeBytes?.let { Formatters.formatBytes(it) } ?: "—",
                        valueColor = if (projectedOver) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryCell(
                        label = "Avg / Target",
                        value = state.currentAvgBitrateBps?.let { Formatters.formatBitrate(it) } ?: "—",
                        subValue = "target ${Formatters.formatBitrate(state.targetVideoBitrateBps)}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (state.encoderLabel.isNotBlank() || state.pipelineDetail.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (state.encoderLabel.isNotBlank()) {
                        Text(
                            text = state.encoderLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (state.pipelineDetail.isNotBlank()) {
                        Text(
                            text = state.pipelineDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (showDebugLog && state.debugLogs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            DebugLogCard(logs = state.debugLogs)
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) {
            Text("Cancel")
        }
    }
}

@Composable
private fun DebugLogCard(
    logs: List<String>,
    modifier: Modifier = Modifier,
    saveMessage: String? = null,
    onLongClick: (() -> Unit)? = null
) {
    val scrollState = rememberScrollState()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(logs.size) {
        scrollState.scrollTo(scrollState.maxValue)
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onLongClick != null) {
                        Modifier.combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onLongClick()
                            }
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Debug log (${logs.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val statusHint = saveMessage ?: if (onLongClick != null) "Hold to save" else null
                if (statusHint != null) {
                    Text(
                        text = statusHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (saveMessage != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .verticalScroll(scrollState)
            ) {
                Text(
                    text = logs.joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    subValue: String? = null,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subValue != null) {
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompletedStateView(
    result: CompressionResult,
    showDebugLog: Boolean,
    saveMessage: String?,
    debugLogSaveMessage: String?,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onSaveDebugLog: () -> Unit,
    onTweakAndRetry: () -> Unit,
    onPickAnother: () -> Unit,
    modifier: Modifier = Modifier
) {
    val withinLimit = result.targetSizeBytes == null || result.outputSizeBytes <= result.targetSizeBytes
    val savingsPercent = if (result.originalSizeBytes > 0L) {
        ((1.0 - (result.outputSizeBytes.toDouble() / result.originalSizeBytes.toDouble())) * 100.0)
            .roundToInt()
    } else {
        0
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (withinLimit) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            modifier = Modifier.size(80.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (withinLimit) Icons.Outlined.CheckCircle else Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = if (withinLimit) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Text(
            text = if (withinLimit) "Ready to share!" else "Finished slightly over target",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            "Before",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            Formatters.formatBytes(result.originalSizeBytes),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            "After (${if (savingsPercent >= 0) "-$savingsPercent%" else "+${-savingsPercent}%"})",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (withinLimit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                        Text(
                            Formatters.formatBytes(result.outputSizeBytes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                HorizontalDivider()
                Text(
                    text = buildString {
                        append("${result.outputWidth}×${result.outputHeight} · ${result.videoCodec.label}")
                        if (result.audioCopied) {
                            append(" + audio copy")
                        } else {
                            result.audioCodec?.let { append(" + ${it.label}") }
                        }
                        append(" · ${result.container.label}")
                        if (result.hdrPreserved) append(" · HDR")
                        append(" · ${Formatters.formatElapsed(result.elapsedMs)}")
                        if (result.attemptsUsed > 1) append(" (${result.attemptsUsed} passes)")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (result.averageVideoBitrateBps > 0 || result.videoEncoderName != null || result.videoFrameCount > 0) {
                    Text(
                        text = buildString {
                            if (result.averageVideoBitrateBps > 0) {
                                append("Video ${Formatters.formatBitrate(result.averageVideoBitrateBps)}")
                            }
                            if (result.averageAudioBitrateBps > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("Audio ${result.averageAudioBitrateBps / 1000} kbps")
                            }
                            if (result.videoFrameCount > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("${result.videoFrameCount} frames")
                            }
                            result.videoEncoderName?.let {
                                if (isNotEmpty()) append("\n")
                                append("Encoder: $it")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                result.recommendedSafetyMarginPercent?.let { calibrated ->
                    Text(
                        text = "Safety margin updated to $calibrated% in Advanced for future clips.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        Button(
            onClick = onShare,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Share clip")
        }

        OutlinedButton(
            onClick = onSave,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Save to Gallery")
        }

        if (saveMessage != null) {
            Text(
                text = saveMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (showDebugLog && result.debugLogs.isNotEmpty()) {
            DebugLogCard(
                logs = result.debugLogs,
                saveMessage = debugLogSaveMessage,
                onLongClick = onSaveDebugLog
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onTweakAndRetry) {
                Text("Adjust settings")
            }
            TextButton(onClick = onPickAnother) {
                Text("Pick another")
            }
        }
    }
}
