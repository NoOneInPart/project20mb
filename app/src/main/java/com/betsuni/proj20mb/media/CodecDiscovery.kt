package com.betsuni.proj20mb.media

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EncoderSelector
import com.betsuni.proj20mb.model.AudioCodecOption
import com.betsuni.proj20mb.model.CodecAvailability
import com.betsuni.proj20mb.model.CodecCapability
import com.betsuni.proj20mb.model.EncoderPreference
import com.betsuni.proj20mb.model.VideoCodecOption
import com.google.common.collect.ImmutableList

object CodecDiscovery {

    fun discoverVideoCodecs(): Map<VideoCodecOption, CodecAvailability> {
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && !it.isAlias }

        return VideoCodecOption.entries.associateWith { option ->
            val matching = codecList.mapNotNull { info ->
                buildCapability(info, option.mimeType)
            }
            val hw = matching.firstOrNull { it.isHardwareAccelerated }
            val sw = matching.firstOrNull { !it.isHardwareAccelerated }
            CodecAvailability(
                option = option,
                hardwareEncoder = hw,
                softwareEncoder = sw
            )
        }
    }

    fun discoverAudioCodecs(): Set<AudioCodecOption> {
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder }
        return AudioCodecOption.entries.filter { option ->
            codecList.any { info ->
                if (info.supportedTypes.none { it.equals(option.mimeType, ignoreCase = true) }) {
                    return@any false
                }
                if (option.profile <= 0) {
                    true
                } else {
                    try {
                        val profiles = info.getCapabilitiesForType(option.mimeType).profileLevels
                        if (profiles.isNullOrEmpty()) {
                            option != AudioCodecOption.HE_AAC_V2
                        } else {
                            profiles.any { it.profile == option.profile }
                        }
                    } catch (_: Exception) {
                        option != AudioCodecOption.HE_AAC_V2
                    }
                }
            }
        }.toSet()
    }

    @UnstableApi
    fun buildEncoderSelector(preference: EncoderPreference): EncoderSelector {
        return EncoderSelector { mimeType ->
            val encoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    info.isEncoder &&
                        !info.isAlias &&
                        info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
                }
            val (hw, sw) = encoders.partition { it.isHardwareAccelerated }
            val ordered = when (preference) {
                EncoderPreference.HARDWARE_PREFERRED -> if (hw.isNotEmpty()) hw + sw else sw
                EncoderPreference.SOFTWARE_PREFERRED -> if (sw.isNotEmpty()) sw + hw else hw
            }
            ImmutableList.copyOf(ordered)
        }
    }

    private fun buildCapability(info: MediaCodecInfo, mimeType: String): CodecCapability? {
        val supportsMime = info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
        if (!supportsMime) return null
        return try {
            val caps = info.getCapabilitiesForType(mimeType)
            val videoCaps = caps.videoCapabilities
            val encoderCaps = caps.encoderCapabilities
            val (main10Profile, main10MaxLevel) = findMain10ProfileLevel(caps, mimeType)

            CodecCapability(
                mimeType = mimeType,
                encoderName = info.name,
                isHardwareAccelerated = info.isHardwareAccelerated,
                supportsVbr = encoderCaps?.isBitrateModeSupported(
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                ) ?: true,
                supportsCbr = encoderCaps?.isBitrateModeSupported(
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR
                ) ?: false,
                widthAlignment = (videoCaps?.widthAlignment ?: 2).coerceAtLeast(2),
                heightAlignment = (videoCaps?.heightAlignment ?: 2).coerceAtLeast(2),
                maxWidth = videoCaps?.supportedWidths?.upper ?: 3840,
                maxHeight = videoCaps?.supportedHeights?.upper ?: 2160,
                main10Profile = main10Profile,
                main10MaxLevel = main10MaxLevel
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun findMain10ProfileLevel(
        caps: MediaCodecInfo.CodecCapabilities,
        mimeType: String
    ): Pair<Int, Int> {
        val targetProfile = when (mimeType) {
            MimeTypes.VIDEO_H265 -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
            MimeTypes.VIDEO_AV1 -> MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10
            else -> return -1 to -1
        }
        val maxLevel = caps.profileLevels
            ?.filter { it.profile == targetProfile }
            ?.maxOfOrNull { it.level }
            ?: return -1 to -1
        return targetProfile to maxLevel
    }
}
