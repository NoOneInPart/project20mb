package com.betsuni.proj20mb.util

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.betsuni.proj20mb.model.AudioCodecOption
import com.betsuni.proj20mb.model.AudioMode
import com.betsuni.proj20mb.model.CodecAvailability
import com.betsuni.proj20mb.model.CompressionConfig
import com.betsuni.proj20mb.model.VideoCodecOption

/**
 * Persists user compression & Advanced preferences in SharedPreferences.
 * Per-clip HDR handling is intentionally excluded because it is chosen per source clip.
 */
class SettingsStore(private val prefs: SharedPreferences) {

    fun load(
        defaults: CompressionConfig,
        videoCodecs: Map<VideoCodecOption, CodecAvailability>,
        availableAudioCodecs: Set<AudioCodecOption>
    ): CompressionConfig {
        val preset = parseEnum(prefs.getString(KEY_PRESET, null), defaults.preset)
        val customSizeMb = prefs.getString(KEY_CUSTOM_SIZE_MB, null)
            ?.toDoubleOrNull()
            ?.coerceIn(0.5, 2000.0)
            ?: defaults.customSizeMb
        val customBitrateKbps = prefs.getInt(KEY_CUSTOM_BITRATE_KBPS, defaults.customVideoBitrateKbps)
            .coerceIn(150, 50_000)

        val storedCodec = parseEnum(prefs.getString(KEY_VIDEO_CODEC, null), defaults.videoCodec)
        val videoCodec = if (videoCodecs[storedCodec]?.isSupported == true) {
            storedCodec
        } else {
            defaults.videoCodec
        }

        val rawAudioMode = prefs.getString(KEY_AUDIO_MODE, null)
        val storedAudioMode = when (rawAudioMode) {
            "HE_AAC", "AAC_LC" -> AudioMode.AAC
            else -> parseEnum(rawAudioMode, defaults.audioMode)
        }
        val hasAac = AudioCodecOption.AAC_LC in availableAudioCodecs ||
            AudioCodecOption.HE_AAC in availableAudioCodecs ||
            AudioCodecOption.HE_AAC_V2 in availableAudioCodecs
        val audioMode = when (storedAudioMode) {
            AudioMode.AAC -> if (hasAac) AudioMode.AAC else AudioMode.AUTO
            AudioMode.OPUS -> if (AudioCodecOption.OPUS in availableAudioCodecs) storedAudioMode else AudioMode.AUTO
            else -> storedAudioMode
        }

        return defaults.copy(
            preset = preset,
            customSizeMb = customSizeMb,
            customVideoBitrateKbps = customBitrateKbps,
            safetyMarginPercent = prefs.getInt(KEY_SAFETY_MARGIN, defaults.safetyMarginPercent)
                .coerceIn(75, 100),
            resolutionBppThreshold = prefs.getFloat(KEY_RESOLUTION_BPP, defaults.resolutionBppThreshold)
                .coerceIn(0.025f, 0.12f),
            maxResolution = parseEnum(
                prefs.getString(KEY_MAX_RESOLUTION, null),
                defaults.maxResolution
            ),
            videoCodec = videoCodec,
            preferTenBit = prefs.getBoolean(KEY_PREFER_TEN_BIT, defaults.preferTenBit),
            audioMode = audioMode,
            audioBitrateKbps = prefs.getInt(KEY_AUDIO_BITRATE_KBPS, defaults.audioBitrateKbps)
                .coerceIn(32, 256),
            scalingFilter = parseEnum(prefs.getString(KEY_SCALING_FILTER, null), defaults.scalingFilter),
            encoderPreference = parseEnum(
                prefs.getString(KEY_ENCODER_PREFERENCE, null),
                defaults.encoderPreference
            ),
            downshiftFpsWhenTight = prefs.getBoolean(
                KEY_DOWNSHIFT_FPS,
                defaults.downshiftFpsWhenTight
            ),
            autoRetryOnOvershoot = prefs.getBoolean(
                KEY_AUTO_RETRY,
                defaults.autoRetryOnOvershoot
            ),
            preserveMetadata = prefs.getBoolean(
                KEY_PRESERVE_METADATA,
                defaults.preserveMetadata
            ),
            showDebugLog = prefs.getBoolean(
                KEY_SHOW_DEBUG_LOG,
                defaults.showDebugLog
            )
        )
    }

    fun save(config: CompressionConfig) {
        prefs.edit {
            putString(KEY_PRESET, config.preset.name)
            putString(KEY_CUSTOM_SIZE_MB, config.customSizeMb.toString())
            putInt(KEY_CUSTOM_BITRATE_KBPS, config.customVideoBitrateKbps)
            putInt(KEY_SAFETY_MARGIN, config.safetyMarginPercent)
            putFloat(KEY_RESOLUTION_BPP, config.resolutionBppThreshold)
            putString(KEY_MAX_RESOLUTION, config.maxResolution.name)
            putString(KEY_VIDEO_CODEC, config.videoCodec.name)
            putBoolean(KEY_PREFER_TEN_BIT, config.preferTenBit)
            putString(KEY_AUDIO_MODE, config.audioMode.name)
            putInt(KEY_AUDIO_BITRATE_KBPS, config.audioBitrateKbps)
            putString(KEY_SCALING_FILTER, config.scalingFilter.name)
            putString(KEY_ENCODER_PREFERENCE, config.encoderPreference.name)
            putBoolean(KEY_DOWNSHIFT_FPS, config.downshiftFpsWhenTight)
            putBoolean(KEY_AUTO_RETRY, config.autoRetryOnOvershoot)
            putBoolean(KEY_PRESERVE_METADATA, config.preserveMetadata)
            putBoolean(KEY_SHOW_DEBUG_LOG, config.showDebugLog)
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw == null) return fallback
        return enumValues<T>().firstOrNull { it.name == raw } ?: fallback
    }

    companion object {
        private const val PREFS_NAME = "compression_settings"

        private const val KEY_PRESET = "preset"
        private const val KEY_CUSTOM_SIZE_MB = "custom_size_mb"
        private const val KEY_CUSTOM_BITRATE_KBPS = "custom_bitrate_kbps"
        private const val KEY_SAFETY_MARGIN = "safety_margin_percent"
        private const val KEY_RESOLUTION_BPP = "resolution_bpp_threshold"
        private const val KEY_MAX_RESOLUTION = "max_resolution"
        private const val KEY_VIDEO_CODEC = "video_codec"
        private const val KEY_PREFER_TEN_BIT = "prefer_ten_bit"
        private const val KEY_AUDIO_MODE = "audio_mode"
        private const val KEY_AUDIO_BITRATE_KBPS = "audio_bitrate_kbps"
        private const val KEY_SCALING_FILTER = "scaling_filter"
        private const val KEY_ENCODER_PREFERENCE = "encoder_preference"
        private const val KEY_DOWNSHIFT_FPS = "downshift_fps_when_tight"
        private const val KEY_AUTO_RETRY = "auto_retry_on_overshoot"
        private const val KEY_PRESERVE_METADATA = "preserve_metadata"
        private const val KEY_SHOW_DEBUG_LOG = "show_debug_log"

        fun from(context: Context): SettingsStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return SettingsStore(prefs)
        }
    }
}
