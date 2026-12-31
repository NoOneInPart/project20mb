package com.betsuni.proj20mb.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.betsuni.proj20mb.media.BitratePlanner
import com.betsuni.proj20mb.media.CodecDiscovery
import com.betsuni.proj20mb.media.CompressionCoordinator
import com.betsuni.proj20mb.media.CompressionRequest
import com.betsuni.proj20mb.media.VideoProbe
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
import com.betsuni.proj20mb.service.CompressionService
import com.betsuni.proj20mb.util.SettingsStore
import com.betsuni.proj20mb.util.ShareHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CompressionUiState(
    val isProbing: Boolean = false,
    val probeError: String? = null,
    val metadata: VideoMetadata? = null,
    val thumbnail: Bitmap? = null,
    val codecAvailabilities: Map<VideoCodecOption, CodecAvailability> = emptyMap(),
    val availableAudioCodecs: Set<AudioCodecOption> = emptySet(),
    val config: CompressionConfig = CompressionConfig(),
    val plan: EncodingPlan? = null,
    val jobState: CompressionJobState = CompressionJobState.Idle,
    val saveMessage: String? = null,
    val debugLogSaveMessage: String? = null
)

class CompressionViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = SettingsStore.from(application)

    private val videoCodecs: Map<VideoCodecOption, CodecAvailability> =
        CodecDiscovery.discoverVideoCodecs()
    private val audioCodecs: Set<AudioCodecOption> =
        CodecDiscovery.discoverAudioCodecs()

    private val internalState = MutableStateFlow(
        CompressionUiState(
            codecAvailabilities = videoCodecs,
            availableAudioCodecs = audioCodecs,
            config = settingsStore.load(
                defaults = defaultConfig(videoCodecs),
                videoCodecs = videoCodecs,
                availableAudioCodecs = audioCodecs
            )
        )
    )

    val uiState: StateFlow<CompressionUiState> = combine(
        internalState,
        CompressionCoordinator.state
    ) { state, jobState ->
        state.copy(jobState = jobState)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = internalState.value
    )

    private var lastAppliedMarginResultPath: String? = null

    init {
        viewModelScope.launch {
            CompressionCoordinator.state.collect { jobState ->
                if (jobState is CompressionJobState.Completed) {
                    val result = jobState.result
                    val newMargin = result.recommendedSafetyMarginPercent
                    if (
                        newMargin != null &&
                        result.outputPath != lastAppliedMarginResultPath &&
                        newMargin < internalState.value.config.safetyMarginPercent
                    ) {
                        lastAppliedMarginResultPath = result.outputPath
                        updateSafetyMargin(newMargin)
                    }
                }
            }
        }
    }

    fun loadVideo(uri: Uri) {
        lastAppliedMarginResultPath = null
        CompressionCoordinator.reset()
        internalState.update {
            it.copy(
                isProbing = true,
                probeError = null,
                metadata = null,
                thumbnail = null,
                plan = null,
                saveMessage = null,
                debugLogSaveMessage = null
            )
        }

        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val probeResult = VideoProbe.probe(ctx, uri)
            probeResult.onSuccess { meta ->
                internalState.update { current ->
                    val nextConfig = current.config.copy(
                        hdrHandling = if (meta.isHlg) {
                            HdrHandling.KEEP_HDR
                        } else {
                            HdrHandling.TONE_MAP_TO_SDR
                        }
                    )
                    current.copy(
                        isProbing = false,
                        metadata = meta,
                        config = nextConfig,
                        plan = computePlan(meta, nextConfig)
                    )
                }
                val thumb = VideoProbe.loadThumbnail(ctx, uri)
                internalState.update { current ->
                    if (current.metadata?.uriString == uri.toString()) current.copy(thumbnail = thumb) else current
                }
            }.onFailure { err ->
                internalState.update {
                    it.copy(
                        isProbing = false,
                        probeError = err.localizedMessage ?: "Failed to read video metadata."
                    )
                }
            }
        }
    }

    fun selectPreset(preset: TargetPreset) {
        updateConfig { config ->
            val updatedSize = preset.sizeMb ?: config.customSizeMb
            config.copy(preset = preset, customSizeMb = updatedSize)
        }
    }

    fun updateCustomSizeMb(value: Double) {
        updateConfig { it.copy(customSizeMb = value.coerceIn(0.5, 2000.0)) }
    }

    fun updateCustomBitrateKbps(value: Int) {
        updateConfig { it.copy(customVideoBitrateKbps = value.coerceIn(150, 50_000)) }
    }

    fun selectVideoCodec(codec: VideoCodecOption) {
        if (videoCodecs[codec]?.isSupported != true) return
        updateConfig { current -> current.copy(videoCodec = codec) }
    }

    fun selectAudioMode(mode: AudioMode) {
        updateConfig { current -> current.copy(audioMode = mode) }
    }

    fun updateAudioBitrateKbps(kbps: Int) {
        updateConfig {
            it.copy(
                audioBitrateKbps = kbps.coerceIn(
                    BitratePlanner.MIN_AUDIO_BITRATE_KBPS,
                    BitratePlanner.MAX_AUDIO_BITRATE_KBPS
                )
            )
        }
    }

    fun selectScalingFilter(filter: ScalingFilter) {
        updateConfig { it.copy(scalingFilter = filter) }
    }

    fun selectHdrHandling(handling: HdrHandling) {
        updateConfig { it.copy(hdrHandling = handling) }
    }

    fun selectEncoderPreference(preference: EncoderPreference) {
        updateConfig { it.copy(encoderPreference = preference) }
    }

    fun updateSafetyMargin(percent: Int) {
        updateConfig { it.copy(safetyMarginPercent = percent.coerceIn(75, 100)) }
    }

    fun updateResolutionBpp(bpp: Float) {
        updateConfig { it.copy(resolutionBppThreshold = bpp.coerceIn(0.025f, 0.12f)) }
    }

    fun selectMaxResolution(option: MaxResolutionOption) {
        updateConfig { it.copy(maxResolution = option) }
    }

    fun setPreferTenBit(enabled: Boolean) {
        updateConfig { it.copy(preferTenBit = enabled) }
    }

    fun setDownshiftFps(enabled: Boolean) {
        updateConfig { it.copy(downshiftFpsWhenTight = enabled) }
    }

    fun setAutoRetry(enabled: Boolean) {
        updateConfig { it.copy(autoRetryOnOvershoot = enabled) }
    }

    fun setPreserveMetadata(enabled: Boolean) {
        updateConfig { it.copy(preserveMetadata = enabled) }
    }

    fun setShowDebugLog(enabled: Boolean) {
        updateConfig { it.copy(showDebugLog = enabled) }
    }

    fun startCompression() {
        val current = internalState.value
        val metadata = current.metadata ?: return
        val plan = current.plan ?: return
        lastAppliedMarginResultPath = null
        internalState.update { it.copy(saveMessage = null, debugLogSaveMessage = null) }
        CompressionCoordinator.pendingRequest = CompressionRequest(
            metadata = metadata,
            config = current.config,
            plan = plan
        )
        CompressionService.start(getApplication())
    }

    fun cancelCompression() {
        CompressionService.cancel(getApplication())
    }

    fun resetToConfigure() {
        CompressionCoordinator.reset()
        internalState.update { it.copy(saveMessage = null, debugLogSaveMessage = null) }
    }

    fun clearVideo() {
        lastAppliedMarginResultPath = null
        CompressionCoordinator.reset()
        internalState.update {
            it.copy(
                metadata = null,
                thumbnail = null,
                plan = null,
                probeError = null,
                saveMessage = null,
                debugLogSaveMessage = null
            )
        }
    }

    fun shareOutput(result: CompressionResult) {
        ShareHelper.shareVideo(
            getApplication(),
            result.outputPath,
            result.outputFileName,
            result.container.mimeType
        )
    }

    fun saveOutputToGallery(result: CompressionResult) {
        viewModelScope.launch {
            val saved = ShareHelper.saveToGallery(
                getApplication(),
                result.outputPath,
                result.outputFileName,
                result.container.mimeType
            )
            internalState.update {
                it.copy(
                    saveMessage = saved.fold(
                        onSuccess = { "Saved to Movies/20mb/${result.outputFileName}" },
                        onFailure = { e -> e.localizedMessage ?: "Failed to save video." }
                    )
                )
            }
        }
    }

    fun saveDebugLog(logs: List<String>) {
        if (logs.isEmpty()) return
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "20mb_debug_$stamp.txt"
        viewModelScope.launch {
            val saved = ShareHelper.saveDebugLog(
                context = getApplication(),
                logs = logs,
                displayName = fileName
            )
            internalState.update {
                it.copy(
                    debugLogSaveMessage = saved.fold(
                        onSuccess = { "Saved to Download/20mb/$fileName" },
                        onFailure = { e -> e.localizedMessage ?: "Failed to save debug log." }
                    )
                )
            }
        }
    }

    private fun updateConfig(transform: (CompressionConfig) -> CompressionConfig) {
        var updatedConfig: CompressionConfig? = null
        internalState.update { current ->
            val next = transform(current.config)
            updatedConfig = next
            current.copy(
                config = next,
                plan = current.metadata?.let { computePlan(it, next) }
            )
        }
        updatedConfig?.let(settingsStore::save)
    }

    private fun computePlan(metadata: VideoMetadata, config: CompressionConfig): EncodingPlan {
        return BitratePlanner.plan(
            metadata = metadata,
            config = config,
            availability = videoCodecs[config.videoCodec],
            availableAudioCodecs = audioCodecs
        )
    }

    private fun defaultConfig(
        vCodecs: Map<VideoCodecOption, CodecAvailability>
    ): CompressionConfig {
        val defaultVideo = when {
            vCodecs[VideoCodecOption.AVC]?.isSupported == true -> VideoCodecOption.AVC
            vCodecs[VideoCodecOption.HEVC]?.isSupported == true -> VideoCodecOption.HEVC
            else -> VideoCodecOption.AV1
        }
        return CompressionConfig(
            videoCodec = defaultVideo,
            audioMode = AudioMode.AUTO,
            audioBitrateKbps = 64,
            downshiftFpsWhenTight = false,
            iFrameIntervalSeconds = 5.0f
        )
    }
}
