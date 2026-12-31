package com.betsuni.proj20mb

import android.media.MediaCodecInfo
import androidx.media3.common.MimeTypes
import com.betsuni.proj20mb.media.BitratePlanner
import com.betsuni.proj20mb.model.AudioCodecOption
import com.betsuni.proj20mb.model.AudioMode
import com.betsuni.proj20mb.model.CodecAvailability
import com.betsuni.proj20mb.model.CodecCapability
import com.betsuni.proj20mb.model.CompressionConfig
import com.betsuni.proj20mb.model.HdrHandling
import com.betsuni.proj20mb.model.MaxResolutionOption
import com.betsuni.proj20mb.model.TargetPreset
import com.betsuni.proj20mb.model.VideoCodecOption
import com.betsuni.proj20mb.model.VideoMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitratePlannerTest {

    private fun sampleVideo(
        sizeBytes: Long = 80_000_000L,
        durationMs: Long = 30_000L,
        width: Int = 1920,
        height: Int = 1080,
        fps: Float = 60f,
        videoBitrateBps: Int = 20_000_000,
        audioBitrateBps: Int = 128_000,
        colorTransfer: Int = 3,
        audioMimeType: String? = MimeTypes.AUDIO_AAC
    ) = VideoMetadata(
        uriString = "content://media/external/video/media/1",
        displayName = "test.mp4",
        sizeBytes = sizeBytes,
        durationMs = durationMs,
        width = width,
        height = height,
        rotationDegrees = 0,
        frameRate = fps,
        videoBitrateBps = videoBitrateBps,
        audioBitrateBps = audioBitrateBps,
        audioSampleRate = 48_000,
        audioChannels = 2,
        hasAudio = true,
        colorTransfer = colorTransfer,
        colorStandard = 1,
        videoMimeType = MimeTypes.VIDEO_H264,
        audioMimeType = audioMimeType
    )

    private fun sampleAvailability(
        option: VideoCodecOption,
        alignment: Int = 2,
        supportsMain10: Boolean = false
    ) = CodecAvailability(
        option = option,
        hardwareEncoder = CodecCapability(
            mimeType = option.mimeType,
            encoderName = "c2.test.encoder",
            isHardwareAccelerated = true,
            supportsVbr = true,
            supportsCbr = true,
            widthAlignment = alignment,
            heightAlignment = alignment,
            maxWidth = 3840,
            maxHeight = 2160,
            main10Profile = if (supportsMain10) MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 else -1,
            main10MaxLevel = if (supportsMain10) MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel41 else -1
        ),
        softwareEncoder = null
    )

    @Test
    fun discordPresetRespectsSafetyMarginAndNeverUpsizes() {
        val meta = sampleVideo(durationMs = 30_000L, width = 1920, height = 1080, fps = 60f)
        val config = CompressionConfig(
            preset = TargetPreset.DISCORD_20MB,
            safetyMarginPercent = 94,
            videoCodec = VideoCodecOption.AVC,
            audioMode = AudioMode.AUTO,
            audioBitrateKbps = 64
        )

        val plan = BitratePlanner.plan(meta, config, sampleAvailability(VideoCodecOption.AVC))
        assertTrue(plan.estimatedSizeBytes <= 20_000_000L)
        assertTrue(plan.targetWidth <= meta.displayWidth)
        assertTrue(plan.targetHeight <= meta.displayHeight)
        assertEquals(AudioCodecOption.HE_AAC, plan.resolvedAudioCodec)
        assertEquals(0, plan.targetWidth % 2)
        assertEquals(0, plan.targetHeight % 2)
    }

    @Test
    fun defaultBppKeepsHevc1080pAtTwoPointSevenMbpsRegardlessOfFpsAndDownscalesBelow() {
        val meta30 = sampleVideo(width = 1920, height = 1080, fps = 30f)
        val meta60 = sampleVideo(width = 1920, height = 1080, fps = 60f)
        val configKeep = CompressionConfig(
            preset = TargetPreset.CUSTOM_BITRATE,
            customVideoBitrateKbps = 2750,
            videoCodec = VideoCodecOption.HEVC
        )
        val configDrop = configKeep.copy(customVideoBitrateKbps = 2000)

        val plan30 = BitratePlanner.plan(meta30, configKeep, sampleAvailability(VideoCodecOption.HEVC))
        val plan60 = BitratePlanner.plan(meta60, configKeep, sampleAvailability(VideoCodecOption.HEVC))
        val planDrop = BitratePlanner.plan(meta30, configDrop, sampleAvailability(VideoCodecOption.HEVC))

        assertEquals(1080, plan30.targetHeight)
        assertEquals(1080, plan60.targetHeight)
        assertEquals(30, plan30.targetFrameRate)
        assertEquals(60, plan60.targetFrameRate)
        assertTrue("Expected downscale below 1080p at 2000 kbps with BPP 0.06, got ${planDrop.targetHeight}", planDrop.targetHeight < 1080)
    }

    @Test
    fun higherBppThresholdDropsResolutionSooner() {
        val meta = sampleVideo(width = 1920, height = 1080, fps = 30f)
        val plan = BitratePlanner.plan(
            meta,
            CompressionConfig(
                preset = TargetPreset.CUSTOM_BITRATE,
                customVideoBitrateKbps = 2000,
                videoCodec = VideoCodecOption.HEVC,
                resolutionBppThreshold = 0.085f
            ),
            sampleAvailability(VideoCodecOption.HEVC)
        )
        assertTrue("Expected downscale below 1080p at BPP 0.085, got ${plan.targetHeight}", plan.targetHeight < 1080)
    }

    @Test
    fun maxResolutionCapsHighResWithoutUpsizingSmallerClips() {
        val uhd = sampleVideo(width = 3840, height = 2160, fps = 30f)
        val cappedPlan = BitratePlanner.plan(
            uhd,
            CompressionConfig(
                preset = TargetPreset.CUSTOM_BITRATE,
                customVideoBitrateKbps = 12_000,
                videoCodec = VideoCodecOption.HEVC,
                maxResolution = MaxResolutionOption.FHD_1080P
            ),
            sampleAvailability(VideoCodecOption.HEVC)
        )
        assertEquals(1920, cappedPlan.targetWidth)
        assertEquals(1080, cappedPlan.targetHeight)

        val hd = sampleVideo(width = 1280, height = 720, fps = 30f)
        val noUpsizePlan = BitratePlanner.plan(
            hd,
            CompressionConfig(
                preset = TargetPreset.CUSTOM_BITRATE,
                customVideoBitrateKbps = 8_000,
                videoCodec = VideoCodecOption.HEVC,
                maxResolution = MaxResolutionOption.FHD_1080P
            ),
            sampleAvailability(VideoCodecOption.HEVC)
        )
        assertEquals(1280, noUpsizePlan.targetWidth)
        assertEquals(720, noUpsizePlan.targetHeight)
    }

    @Test
    fun tenBitPreferenceOnlyEnablesForSupportedHevcOrAv1() {
        val meta = sampleVideo()
        val avcPlan = BitratePlanner.plan(
            meta,
            CompressionConfig(videoCodec = VideoCodecOption.AVC, preferTenBit = true),
            sampleAvailability(VideoCodecOption.AVC, supportsMain10 = true)
        )
        assertFalse(avcPlan.tenBitRequested)

        val hevcPlan = BitratePlanner.plan(
            meta,
            CompressionConfig(videoCodec = VideoCodecOption.HEVC, preferTenBit = true),
            sampleAvailability(VideoCodecOption.HEVC, supportsMain10 = true)
        )
        assertTrue(hevcPlan.tenBitRequested)

        val hevcNoCapPlan = BitratePlanner.plan(
            meta,
            CompressionConfig(videoCodec = VideoCodecOption.HEVC, preferTenBit = true),
            sampleAvailability(VideoCodecOption.HEVC, supportsMain10 = false)
        )
        assertFalse(hevcNoCapPlan.tenBitRequested)
    }

    @Test
    fun shortClipIsCappedByMaxBitrateAndHighFpsIsCappedAt60() {
        val meta = sampleVideo(durationMs = 2_000L, width = 1920, height = 1080, fps = 120f)
        val config = CompressionConfig(
            preset = TargetPreset.DISCORD_20MB,
            videoCodec = VideoCodecOption.AVC
        )

        val plan = BitratePlanner.plan(meta, config, sampleAvailability(VideoCodecOption.AVC))
        assertEquals(60, plan.targetFrameRate)
        assertTrue(plan.cappedByMaxBitrate)
        assertEquals(
            BitratePlanner.maxVideoBitrateBps(1080, 60),
            plan.videoBitrateBps
        )
        assertTrue(plan.estimatedSizeBytes < 5_000_000L)
    }

    @Test
    fun sixtyFpsCapIsOnePointTwoTimesThirtyFpsCapAndIndependentOfCodec() {
        val cap30 = BitratePlanner.maxVideoBitrateBps(1080, 30)
        val cap60 = BitratePlanner.maxVideoBitrateBps(1080, 60)
        val ratio = cap60.toDouble() / cap30.toDouble()
        assertEquals(1.2, ratio, 0.01)

        val shortClip = sampleVideo(durationMs = 2_000L, width = 1920, height = 1080, fps = 30f)
        val avcPlan = BitratePlanner.plan(
            shortClip,
            CompressionConfig(preset = TargetPreset.DISCORD_20MB, videoCodec = VideoCodecOption.AVC),
            sampleAvailability(VideoCodecOption.AVC)
        )
        val hevcPlan = BitratePlanner.plan(
            shortClip,
            CompressionConfig(preset = TargetPreset.DISCORD_20MB, videoCodec = VideoCodecOption.HEVC),
            sampleAvailability(VideoCodecOption.HEVC)
        )
        val av1Plan = BitratePlanner.plan(
            shortClip,
            CompressionConfig(preset = TargetPreset.DISCORD_20MB, videoCodec = VideoCodecOption.AV1),
            sampleAvailability(VideoCodecOption.AV1)
        )
        assertEquals(avcPlan.maxBitrateCapBps, hevcPlan.maxBitrateCapBps)
        assertEquals(avcPlan.maxBitrateCapBps, av1Plan.maxBitrateCapBps)
    }

    @Test
    fun autoAudioPairsHeAacAndOpusCorrectlyAndCopyModeTransmuxes() {
        val meta = sampleVideo(audioMimeType = MimeTypes.AUDIO_AAC)

        val av1Plan = BitratePlanner.plan(
            meta,
            CompressionConfig(videoCodec = VideoCodecOption.AV1, audioMode = AudioMode.AUTO),
            sampleAvailability(VideoCodecOption.AV1)
        )
        assertEquals(AudioCodecOption.OPUS, av1Plan.resolvedAudioCodec)

        val copyPlan = BitratePlanner.plan(
            meta,
            CompressionConfig(videoCodec = VideoCodecOption.AVC, audioMode = AudioMode.COPY),
            sampleAvailability(VideoCodecOption.AVC)
        )
        assertTrue(copyPlan.copyAudioStream)
        assertEquals(128_000, copyPlan.audioBitrateBps)

        val lowAudioMeta = sampleVideo(audioBitrateBps = 64_000, audioMimeType = MimeTypes.AUDIO_AAC)
        val autoCopyPlan = BitratePlanner.plan(
            lowAudioMeta,
            CompressionConfig(
                videoCodec = VideoCodecOption.AVC,
                audioMode = AudioMode.AUTO,
                audioBitrateKbps = 64
            ),
            sampleAvailability(VideoCodecOption.AVC)
        )
        assertTrue(autoCopyPlan.copyAudioStream)
        assertEquals(64_000, autoCopyPlan.audioBitrateBps)
    }

    @Test
    fun aacCodecCoercesProfileByBitrateAndChannelCountAndAllows256Kbps() {
        val stereoMeta = sampleVideo(audioMimeType = MimeTypes.AUDIO_AAC).copy(audioChannels = 2)
        val monoMeta = stereoMeta.copy(audioChannels = 1)
        val avcAvail = sampleAvailability(VideoCodecOption.AVC)

        // 256 kbps allowed and keeps AAC-LC (in both explicit AAC and Auto modes)
        val lc256 = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 256),
            avcAvail
        )
        assertEquals(256_000, lc256.audioBitrateBps)
        assertEquals(AudioCodecOption.AAC_LC, lc256.resolvedAudioCodec)

        // Auto copies 128 kbps source audio when target is 256 kbps, and encodes AAC-LC when source exceeds 256 kbps
        val auto256Copy = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AUTO, audioBitrateKbps = 256),
            avcAvail
        )
        assertTrue(auto256Copy.copyAudioStream)

        val auto256Encode = BitratePlanner.plan(
            stereoMeta.copy(audioBitrateBps = 320_000),
            CompressionConfig(audioMode = AudioMode.AUTO, audioBitrateKbps = 256),
            avcAvail
        )
        assertEquals(AudioCodecOption.AAC_LC, auto256Encode.resolvedAudioCodec)

        // 96 kbps keeps AAC-LC (coercion is strictly below 96 kbps)
        val lc96 = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 96),
            avcAvail
        )
        assertEquals(AudioCodecOption.AAC_LC, lc96.resolvedAudioCodec)

        // 80 kbps and 48 kbps coerce AAC -> HE-AAC
        val lc80 = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 80),
            avcAvail
        )
        assertEquals(AudioCodecOption.HE_AAC, lc80.resolvedAudioCodec)

        val lc48 = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 48),
            avcAvail
        )
        assertEquals(AudioCodecOption.HE_AAC, lc48.resolvedAudioCodec)

        // 32 kbps stereo coerces AAC -> HE-AACv2
        val lc32Stereo = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 32),
            avcAvail
        )
        assertEquals(AudioCodecOption.HE_AAC_V2, lc32Stereo.resolvedAudioCodec)

        // 32 kbps mono stays HE-AAC (HE-AACv2 requires stereo)
        val lc32Mono = BitratePlanner.plan(
            monoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 32),
            avcAvail
        )
        assertEquals(AudioCodecOption.HE_AAC, lc32Mono.resolvedAudioCodec)

        // Fallback to HE-AAC if HE-AACv2 isn't advertised by the device
        val lc32NoV2 = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.AAC, audioBitrateKbps = 32),
            avcAvail,
            availableAudioCodecs = setOf(AudioCodecOption.HE_AAC, AudioCodecOption.AAC_LC)
        )
        assertEquals(AudioCodecOption.HE_AAC, lc32NoV2.resolvedAudioCodec)

        // Opus is unaffected by AAC coercion
        val opus32Stereo = BitratePlanner.plan(
            stereoMeta,
            CompressionConfig(audioMode = AudioMode.OPUS, audioBitrateKbps = 32),
            avcAvail
        )
        assertEquals(AudioCodecOption.OPUS, opus32Stereo.resolvedAudioCodec)
    }

    @Test
    fun aacCoercionUsesBudgetClampedBitrate() {
        // Very long clip forces audio budget below 48 kbps even though user requested 128 kbps AAC
        val longStereo = sampleVideo(durationMs = 3_600_000L, audioMimeType = MimeTypes.AUDIO_AAC)
            .copy(audioChannels = 2)
        val plan = BitratePlanner.plan(
            longStereo,
            CompressionConfig(
                preset = TargetPreset.CUSTOM_SIZE,
                customSizeMb = 20.0,
                audioMode = AudioMode.AAC,
                audioBitrateKbps = 128
            ),
            sampleAvailability(VideoCodecOption.AVC)
        )
        assertTrue("Expected clamped audio bitrate < 48 kbps, got ${plan.audioBitrateBps}", plan.audioBitrateBps < 48_000)
        assertEquals(AudioCodecOption.HE_AAC_V2, plan.resolvedAudioCodec)
    }

    @Test
    fun alreadyMeetsTargetNoticeTriggersForSizeAndBitrate() {
        val smallMeta = sampleVideo(sizeBytes = 12_000_000L, videoBitrateBps = 2_000_000)

        val sizePlan = BitratePlanner.plan(
            smallMeta,
            CompressionConfig(preset = TargetPreset.DISCORD_20MB),
            sampleAvailability(VideoCodecOption.AVC)
        )
        assertTrue(sizePlan.alreadyMeetsTarget)
        assertNotNull(sizePlan.infoNotice)

        val bitratePlan = BitratePlanner.plan(
            smallMeta,
            CompressionConfig(preset = TargetPreset.CUSTOM_BITRATE, customVideoBitrateKbps = 2500),
            sampleAvailability(VideoCodecOption.AVC)
        )
        assertTrue(bitratePlan.alreadyMeetsTarget)
    }

    @Test
    fun longClipScalesDownAndRespectsOptInFpsDownshift() {
        val meta = sampleVideo(durationMs = 150_000L, width = 3840, height = 2160, fps = 60f)

        val keep60 = BitratePlanner.plan(
            meta,
            CompressionConfig(
                preset = TargetPreset.DISCORD_20MB,
                videoCodec = VideoCodecOption.AVC,
                downshiftFpsWhenTight = false
            ),
            sampleAvailability(VideoCodecOption.AVC, alignment = 16)
        )
        assertEquals(60, keep60.targetFrameRate)
        assertTrue(keep60.targetHeight < 1080)
        assertEquals(0, keep60.targetWidth % 16)

        val drop30 = BitratePlanner.plan(
            meta,
            CompressionConfig(
                preset = TargetPreset.DISCORD_20MB,
                videoCodec = VideoCodecOption.AVC,
                downshiftFpsWhenTight = true
            ),
            sampleAvailability(VideoCodecOption.AVC, alignment = 16)
        )
        assertEquals(30, drop30.targetFrameRate)
    }

    @Test
    fun hlgHdrPassthroughAndToneMapFlagsWork() {
        val hlgMeta = sampleVideo(colorTransfer = VideoMetadata.COLOR_TRANSFER_HLG)
        val keepPlan = BitratePlanner.plan(
            hlgMeta,
            CompressionConfig(hdrHandling = HdrHandling.KEEP_HDR),
            sampleAvailability(VideoCodecOption.HEVC)
        )
        assertTrue(keepPlan.willKeepHdr)

        val sdrPlan = BitratePlanner.plan(
            hlgMeta,
            CompressionConfig(hdrHandling = HdrHandling.TONE_MAP_TO_SDR),
            sampleAvailability(VideoCodecOption.HEVC)
        )
        assertFalse(sdrPlan.willKeepHdr)
    }

    @Test
    fun calibrateSafetyMarginReturnsNullWhenWithinTargetOrAlreadyAtFloor() {
        assertNull(
            BitratePlanner.calibrateSafetyMarginPercent(
                currentMarginPercent = 94,
                targetBytes = 20_000_000L,
                actualBytes = 20_000_000L
            )
        )
        assertNull(
            BitratePlanner.calibrateSafetyMarginPercent(
                currentMarginPercent = 94,
                targetBytes = 20_000_000L,
                actualBytes = 19_000_000L
            )
        )
        assertNull(
            BitratePlanner.calibrateSafetyMarginPercent(
                currentMarginPercent = BitratePlanner.MIN_SAFETY_MARGIN_PERCENT,
                targetBytes = 20_000_000L,
                actualBytes = 25_000_000L
            )
        )
    }

    @Test
    fun calibrateSafetyMarginTightensWithHeadroomAndClamps() {
        // 94 * (20 / 21) * 0.98 = 87.73 -> floor = 87
        assertEquals(
            87,
            BitratePlanner.calibrateSafetyMarginPercent(
                currentMarginPercent = 94,
                targetBytes = 20_000_000L,
                actualBytes = 21_000_000L
            )
        )
        // Tiny overshoot still lowers margin by at least 1%
        assertEquals(
            91,
            BitratePlanner.calibrateSafetyMarginPercent(
                currentMarginPercent = 94,
                targetBytes = 20_000_000L,
                actualBytes = 20_100_000L
            )
        )
        // Large overshoot clamps to MIN_SAFETY_MARGIN_PERCENT (75)
        assertEquals(
            BitratePlanner.MIN_SAFETY_MARGIN_PERCENT,
            BitratePlanner.calibrateSafetyMarginPercent(
                currentMarginPercent = 94,
                targetBytes = 20_000_000L,
                actualBytes = 40_000_000L
            )
        )
    }
}
