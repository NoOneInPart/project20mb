package com.betsuni.proj20mb.model

import android.media.MediaCodecInfo
import androidx.media3.common.MimeTypes

enum class VideoCodecOption(
    val label: String,
    val subtitle: String,
    val mimeType: String,
    val efficiencyFactor: Double,
    val defaultAudio: AudioCodecOption
) {
    AVC(
        label = "AVC",
        subtitle = "avc1 · Best compatibility",
        mimeType = MimeTypes.VIDEO_H264,
        efficiencyFactor = 1.0,
        defaultAudio = AudioCodecOption.AAC_LC
    ),
    HEVC(
        label = "HEVC",
        subtitle = "hvc1 · Better quality/MB",
        mimeType = MimeTypes.VIDEO_H265,
        efficiencyFactor = 0.72,
        defaultAudio = AudioCodecOption.AAC_LC
    ),
    AV1(
        label = "AV1",
        subtitle = "av01 · Best efficiency",
        mimeType = MimeTypes.VIDEO_AV1,
        efficiencyFactor = 0.58,
        defaultAudio = AudioCodecOption.OPUS
    )
}

enum class AudioCodecOption(
    val label: String,
    val mimeType: String,
    val profile: Int,
    val defaultBitrateKbps: Int
) {
    HE_AAC_V2(
        label = "HE-AACv2",
        mimeType = MimeTypes.AUDIO_AAC,
        profile = MediaCodecInfo.CodecProfileLevel.AACObjectHE_PS,
        defaultBitrateKbps = 32
    ),
    HE_AAC(
        label = "HE-AAC",
        mimeType = MimeTypes.AUDIO_AAC,
        profile = MediaCodecInfo.CodecProfileLevel.AACObjectHE,
        defaultBitrateKbps = 64
    ),
    AAC_LC(
        label = "AAC-LC",
        mimeType = MimeTypes.AUDIO_AAC,
        profile = MediaCodecInfo.CodecProfileLevel.AACObjectLC,
        defaultBitrateKbps = 128
    ),
    OPUS(
        label = "Opus",
        mimeType = MimeTypes.AUDIO_OPUS,
        profile = -1,
        defaultBitrateKbps = 64
    )
}

enum class AudioMode(val label: String) {
    AUTO("Auto"),
    COPY("Copy source"),
    AAC("AAC"),
    OPUS("Opus"),
    MUTE("Mute")
}

enum class OutputContainer(
    val extension: String,
    val mimeType: String,
    val label: String
) {
    MP4("mp4", "video/mp4", "MP4"),
    WEBM("webm", "video/webm", "WebM")
}

enum class TargetPreset(
    val label: String,
    val sizeMb: Double?
) {
    DISCORD_20MB("20 MB", 20.0),
    SMALL_10MB("10 MB", 10.0),
    NITRO_50MB("50 MB", 50.0),
    CUSTOM_SIZE("Custom MB", null),
    CUSTOM_BITRATE("Bitrate", null)
}

enum class ScalingFilter(
    val label: String,
    val description: String
) {
    LANCZOS3("Lanczos3", "Sharpest downscale"),
    BICUBIC("Bicubic", "Catmull-Rom, smoother downscale"),
    BILINEAR("Bilinear", "Fastest downscale (may exhibit aliasing)")
}

enum class HdrHandling(
    val label: String,
    val description: String
) {
    TONE_MAP_TO_SDR(
        label = "Tone-map to SDR",
        description = "Most compatible"
    ),
    KEEP_HDR(
        label = "Keep HDR",
        description = "Preserves HLG/HDR10 color profile for wide color and impactful highlights"
    )
}

enum class EncoderPreference(
    val label: String
) {
    HARDWARE_PREFERRED("Prefer HW"),
    SOFTWARE_PREFERRED("Prefer SW")
}

enum class MaxResolutionOption(
    val label: String,
    val maxShortEdge: Int?
) {
    UNLIMITED("Source", null),
    UHD_2160P("4K", 2160),
    QHD_1440P("1440p", 1440),
    FHD_1080P("1080p", 1080),
    HD_720P("720p", 720),
    SD_480P("480p", 480)
}

data class VideoMetadata(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val frameRate: Float,
    val videoBitrateBps: Int,
    val audioBitrateBps: Int,
    val audioSampleRate: Int,
    val audioChannels: Int,
    val hasAudio: Boolean,
    val colorTransfer: Int,
    val colorStandard: Int,
    val videoMimeType: String?,
    val audioMimeType: String? = null,
    val creationTimeMs: Long? = null,
    val locationLatitude: Float? = null,
    val locationLongitude: Float? = null,
    val extraMetadataKeys: List<String> = emptyList(),
    val hasXmpMetadata: Boolean = false
) {
    val displayWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width

    val displayHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height

    val isHlg: Boolean
        get() = colorTransfer == COLOR_TRANSFER_HLG

    val isPq: Boolean
        get() = colorTransfer == COLOR_TRANSFER_ST2084

    val isHdr: Boolean
        get() = isHlg || isPq

    val hdrLabel: String
        get() = when {
            isHlg -> "HLG HDR"
            isPq -> "HDR10 / PQ"
            else -> "SDR"
        }

    companion object {
        // Matches MediaFormat.COLOR_TRANSFER_ST2084 / COLOR_TRANSFER_HLG
        const val COLOR_TRANSFER_ST2084 = 6
        const val COLOR_TRANSFER_HLG = 7
    }
}

data class CodecCapability(
    val mimeType: String,
    val encoderName: String,
    val isHardwareAccelerated: Boolean,
    val supportsVbr: Boolean,
    val supportsCbr: Boolean,
    val widthAlignment: Int,
    val heightAlignment: Int,
    val maxWidth: Int,
    val maxHeight: Int,
    val main10Profile: Int = -1,
    val main10MaxLevel: Int = -1
) {
    val supportsMain10: Boolean
        get() = main10Profile > 0 && main10MaxLevel > 0
}

data class CodecAvailability(
    val option: VideoCodecOption,
    val hardwareEncoder: CodecCapability?,
    val softwareEncoder: CodecCapability?
) {
    val isSupported: Boolean get() = hardwareEncoder != null || softwareEncoder != null

    fun preferredEncoder(preference: EncoderPreference): CodecCapability? = when (preference) {
        EncoderPreference.HARDWARE_PREFERRED -> hardwareEncoder ?: softwareEncoder
        EncoderPreference.SOFTWARE_PREFERRED -> softwareEncoder ?: hardwareEncoder
    }
}

data class CompressionConfig(
    val preset: TargetPreset = TargetPreset.DISCORD_20MB,
    val customSizeMb: Double = 20.0,
    val customVideoBitrateKbps: Int = 2500,
    val safetyMarginPercent: Int = 94,
    val resolutionBppThreshold: Float = DEFAULT_RESOLUTION_BPP,
    val maxResolution: MaxResolutionOption = MaxResolutionOption.UNLIMITED,
    val videoCodec: VideoCodecOption = VideoCodecOption.AVC,
    val preferTenBit: Boolean = false,
    val audioMode: AudioMode = AudioMode.AUTO,
    val audioBitrateKbps: Int = 64,
    val scalingFilter: ScalingFilter = ScalingFilter.LANCZOS3,
    val hdrHandling: HdrHandling = HdrHandling.TONE_MAP_TO_SDR,
    val encoderPreference: EncoderPreference = EncoderPreference.HARDWARE_PREFERRED,
    val downshiftFpsWhenTight: Boolean = false,
    val autoRetryOnOvershoot: Boolean = true,
    val preserveMetadata: Boolean = true,
    val showDebugLog: Boolean = false,
    val iFrameIntervalSeconds: Float = 5.0f
) {
    val isSizeTargeted: Boolean
        get() = preset != TargetPreset.CUSTOM_BITRATE

    val targetSizeBytes: Long?
        get() = when (preset) {
            TargetPreset.CUSTOM_BITRATE -> null
            TargetPreset.CUSTOM_SIZE -> (customSizeMb.coerceAtLeast(0.5) * 1_000_000.0).toLong()
            else -> ((preset.sizeMb ?: 20.0) * 1_000_000.0).toLong()
        }

    companion object {
        // Yields ~2.69 Mbps for HEVC 1080p, ~3.73 Mbps for AVC 1080p, ~2.16 Mbps for AV1 1080p.
        const val DEFAULT_RESOLUTION_BPP = 0.06f
    }
}

data class EncodingPlan(
    val targetWidth: Int,
    val targetHeight: Int,
    val targetFrameRate: Int,
    val videoBitrateBps: Int,
    val maxBitrateCapBps: Int,
    val cappedByMaxBitrate: Boolean,
    val audioBitrateBps: Int,
    val includeAudio: Boolean,
    val resolvedAudioCodec: AudioCodecOption?,
    val copyAudioStream: Boolean,
    val resolvedContainer: OutputContainer,
    val estimatedSizeBytes: Long,
    val targetSizeBytes: Long?,
    val safetyMarginFactor: Double,
    val scalingRatio: Double,
    val bitsPerPixel: Double,
    val willKeepHdr: Boolean,
    val tenBitRequested: Boolean,
    val encoderCapability: CodecCapability?,
    val activeFilter: ScalingFilter,
    val alreadyMeetsTarget: Boolean = false,
    val infoNotice: String? = null,
    val warningMessage: String? = null
)

data class CompressionResult(
    val outputPath: String,
    val outputFileName: String,
    val originalSizeBytes: Long,
    val outputSizeBytes: Long,
    val targetSizeBytes: Long?,
    val outputWidth: Int,
    val outputHeight: Int,
    val videoCodec: VideoCodecOption,
    val audioCodec: AudioCodecOption?,
    val audioCopied: Boolean,
    val container: OutputContainer,
    val hdrPreserved: Boolean,
    val videoEncoderName: String?,
    val averageVideoBitrateBps: Int,
    val averageAudioBitrateBps: Int,
    val videoFrameCount: Int,
    val attemptsUsed: Int,
    val elapsedMs: Long,
    val recommendedSafetyMarginPercent: Int? = null,
    val debugLogs: List<String> = emptyList()
)

sealed interface CompressionJobState {
    data object Idle : CompressionJobState
    data class Encoding(
        val progressPercent: Int,
        val attempt: Int,
        val maxAttempts: Int,
        val elapsedMs: Long,
        val statusText: String,
        val bytesWritten: Long = 0L,
        val projectedSizeBytes: Long? = null,
        val targetSizeBytes: Long? = null,
        val currentAvgBitrateBps: Int? = null,
        val targetVideoBitrateBps: Int = 0,
        val speedMultiplier: Float? = null,
        val etaMs: Long? = null,
        val encoderLabel: String = "",
        val pipelineDetail: String = "",
        val debugLogs: List<String> = emptyList()
    ) : CompressionJobState

    data class Completed(val result: CompressionResult) : CompressionJobState
    data class Failed(
        val message: String,
        val cancelled: Boolean = false,
        val debugLogs: List<String> = emptyList()
    ) : CompressionJobState
}
