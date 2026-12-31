package com.betsuni.proj20mb.media

import androidx.media3.common.MimeTypes
import com.betsuni.proj20mb.model.AudioCodecOption
import com.betsuni.proj20mb.model.AudioMode
import com.betsuni.proj20mb.model.CodecAvailability
import com.betsuni.proj20mb.model.CompressionConfig
import com.betsuni.proj20mb.model.EncodingPlan
import com.betsuni.proj20mb.model.HdrHandling
import com.betsuni.proj20mb.model.OutputContainer
import com.betsuni.proj20mb.model.ScalingFilter
import com.betsuni.proj20mb.model.VideoCodecOption
import com.betsuni.proj20mb.model.VideoMetadata
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object BitratePlanner {

    const val MAX_OUTPUT_FPS = 60
    const val MIN_SAFETY_MARGIN_PERCENT = 75
    const val MAX_SAFETY_MARGIN_PERCENT = 100

    // Resolution ladder defined by short edge (works cleanly for landscape & portrait).
    private val shortEdgeLadder = intArrayOf(2160, 1440, 1080, 720, 540, 480, 360, 240)

    // 30 fps max video bitrate ceilings (bps), independent of codec.
    // Scaled smoothly from 1.0x at <=30 fps to 1.2x at 60 fps.
    private val maxBitrate30FpsBps = listOf(
        240 to 600_000,
        360 to 1_200_000,
        480 to 2_000_000,
        540 to 2_600_000,
        720 to 4_500_000,
        1080 to 8_500_000,
        1440 to 16_000_000,
        2160 to 28_000_000
    )

    private val mp4SupportedAudioMimes = setOf(
        MimeTypes.AUDIO_AAC,
        MimeTypes.AUDIO_OPUS,
        MimeTypes.AUDIO_VORBIS,
        MimeTypes.AUDIO_AMR_NB,
        MimeTypes.AUDIO_AMR_WB
    )

    // Reference framerate used so resolution selection ignores source/target fps.
    private const val REFERENCE_FPS_FOR_RESOLUTION = 30.0
    private const val MIN_VIDEO_BPS = 150_000
    private const val MIN_AUDIO_BPS = 32_000
    const val MIN_AUDIO_BITRATE_KBPS = 32
    const val MAX_AUDIO_BITRATE_KBPS = 256
    const val HE_AAC_MAX_COERCE_KBPS = 96
    const val HE_AAC_V2_MAX_COERCE_KBPS = 48
    private const val DEFAULT_COPY_AUDIO_ESTIMATE_BPS = 256_000
    private const val CONTAINER_OVERHEAD_FRACTION = 0.015

    fun canCopyAudioInto(audioMimeType: String?, container: OutputContainer): Boolean {
        if (audioMimeType == null) return false
        return when (container) {
            OutputContainer.MP4 -> audioMimeType in mp4SupportedAudioMimes
            OutputContainer.WEBM -> audioMimeType == MimeTypes.AUDIO_OPUS ||
                audioMimeType == MimeTypes.AUDIO_VORBIS
        }
    }

    fun plan(
        metadata: VideoMetadata,
        config: CompressionConfig,
        availability: CodecAvailability?,
        availableAudioCodecs: Set<AudioCodecOption> = AudioCodecOption.entries.toSet()
    ): EncodingPlan {
        val durationSec = (metadata.durationMs / 1000.0).coerceAtLeast(0.5)
        val marginFactor = config.safetyMarginPercent
            .coerceIn(MIN_SAFETY_MARGIN_PERCENT, MAX_SAFETY_MARGIN_PERCENT) / 100.0
        val infoNotes = mutableListOf<String>()
        var warning: String? = null

        val resolvedContainer = OutputContainer.MP4

        // Resolve audio mode (Auto copies if source audio fits selected bitrate, else pairs HE-AAC / Opus).
        val (includeAudio, copyAudioStream, initialAudioCodec) = resolveAudio(
            metadata = metadata,
            config = config,
            container = resolvedContainer,
            availableAudioCodecs = availableAudioCodecs,
            infoNotes = infoNotes
        )

        val desiredAudioBps = when {
            !includeAudio -> 0
            copyAudioStream -> metadata.audioBitrateBps.takeIf { it > 0 } ?: DEFAULT_COPY_AUDIO_ESTIMATE_BPS
            else -> config.audioBitrateKbps.coerceIn(MIN_AUDIO_BITRATE_KBPS, MAX_AUDIO_BITRATE_KBPS) * 1000
        }

        val targetSizeBytes = config.targetSizeBytes
        var audioBps = desiredAudioBps
        val budgetVideoBps: Int

        if (targetSizeBytes != null) {
            val budgetBytes = targetSizeBytes * marginFactor * (1.0 - CONTAINER_OVERHEAD_FRACTION)
            val totalBps = (budgetBytes * 8.0 / durationSec)

            if (includeAudio && !copyAudioStream && totalBps < audioBps + MIN_VIDEO_BPS) {
                audioBps = min(audioBps, max(MIN_AUDIO_BPS, (totalBps * 0.25).roundToInt()))
            }

            val rawVideoBps = (totalBps - audioBps).roundToInt()
            if (rawVideoBps < MIN_VIDEO_BPS) {
                budgetVideoBps = MIN_VIDEO_BPS
                warning = "Clip is very long for this target size — consider trimming or lowering audio bitrate."
            } else {
                budgetVideoBps = rawVideoBps
            }
        } else {
            budgetVideoBps = config.customVideoBitrateKbps.coerceAtLeast(150) * 1000
        }

        val resolvedAudioCodec = if (includeAudio && !copyAudioStream && initialAudioCodec != null) {
            coerceAacCodecForBitrate(
                codec = initialAudioCodec,
                audioBps = audioBps,
                audioChannels = metadata.audioChannels,
                availableAudioCodecs = availableAudioCodecs
            )
        } else {
            initialAudioCodec
        }

        val srcWidth = metadata.displayWidth.coerceAtLeast(2)
        val srcHeight = metadata.displayHeight.coerceAtLeast(2)
        val cappedSrcFps = metadata.frameRate.coerceIn(1f, MAX_OUTPUT_FPS.toFloat())

        val equivalentAvcBps = budgetVideoBps / config.videoCodec.efficiencyFactor
        val targetFps = if (
            config.downshiftFpsWhenTight &&
            cappedSrcFps > 35f &&
            equivalentAvcBps < 2_500_000.0
        ) {
            30
        } else {
            cappedSrcFps.roundToInt().coerceIn(15, MAX_OUTPUT_FPS)
        }

        val minBppForCodec = config.resolutionBppThreshold.toDouble().coerceIn(0.015, 0.20) *
            config.videoCodec.efficiencyFactor
        val encoderCap = availability?.preferredEncoder(config.encoderPreference)
        val widthAlign = (encoderCap?.widthAlignment ?: 2).coerceAtLeast(2)
        val heightAlign = (encoderCap?.heightAlignment ?: 2).coerceAtLeast(2)
        val maxEncWidth = encoderCap?.maxWidth ?: 3840
        val maxEncHeight = encoderCap?.maxHeight ?: 2160

        val srcShortEdge = min(srcWidth, srcHeight)
        val cappedSrcShortEdge = config.maxResolution.maxShortEdge
            ?.let { min(srcShortEdge, it) }
            ?: srcShortEdge
        val (outWidth, outHeight) = chooseScaledDimensions(
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            srcShortEdge = cappedSrcShortEdge,
            videoBitrateBps = budgetVideoBps,
            minBpp = minBppForCodec,
            widthAlign = widthAlign,
            heightAlign = heightAlign,
            maxEncWidth = maxEncWidth,
            maxEncHeight = maxEncHeight
        )

        // Cap video bitrate by per-resolution ceiling (codec-independent; 1.2x at 60 fps vs 30 fps).
        val maxBitrateCapBps = maxVideoBitrateBps(
            shortEdge = min(outWidth, outHeight),
            fps = targetFps
        )
        val cappedByMaxBitrate = budgetVideoBps > maxBitrateCapBps
        val videoBitrateBps = min(budgetVideoBps, maxBitrateCapBps)

        val scalingRatio = outWidth.toDouble() / srcWidth.toDouble()
        // Report actual BPP using the real target framerate.
        val bpp = videoBitrateBps.toDouble() /
            (outWidth.toDouble() * outHeight.toDouble() * targetFps.toDouble())

        val estimatedTotalBps = (videoBitrateBps + audioBps).toDouble()
        val estimatedSizeBytes =
            ((estimatedTotalBps * durationSec / 8.0) * (1.0 + CONTAINER_OVERHEAD_FRACTION)).toLong()

        val alreadyMeetsTarget = when {
            targetSizeBytes != null -> metadata.sizeBytes in 1..targetSizeBytes
            metadata.videoBitrateBps > 0 -> metadata.videoBitrateBps <= config.customVideoBitrateKbps * 1000
            else -> false
        }
        if (alreadyMeetsTarget) {
            infoNotes.add(
                0,
                if (targetSizeBytes != null) {
                    "This clip already meets or is under the target file size — you may not need to re-encode it."
                } else {
                    "This clip is already at or below the target video bitrate."
                }
            )
        }

        val willKeepHdr = metadata.isHdr && config.hdrHandling == HdrHandling.KEEP_HDR
        val tenBitCapableCodec = config.videoCodec == VideoCodecOption.HEVC ||
            config.videoCodec == VideoCodecOption.AV1
        val tenBitRequested = config.preferTenBit &&
            tenBitCapableCodec &&
            encoderCap?.supportsMain10 == true

        val activeFilter = if (outWidth == srcWidth && outHeight == srcHeight) {
            ScalingFilter.BILINEAR
        } else {
            config.scalingFilter
        }

        if (willKeepHdr && warning == null && metadata.isPq) {
            warning = "HDR10/PQ clips may look washed out in players that ignore HDR metadata. HLG is usually safer to pass through."
        }

        return EncodingPlan(
            targetWidth = outWidth,
            targetHeight = outHeight,
            targetFrameRate = targetFps,
            videoBitrateBps = videoBitrateBps,
            maxBitrateCapBps = maxBitrateCapBps,
            cappedByMaxBitrate = cappedByMaxBitrate,
            audioBitrateBps = audioBps,
            includeAudio = includeAudio,
            resolvedAudioCodec = resolvedAudioCodec,
            copyAudioStream = copyAudioStream,
            resolvedContainer = resolvedContainer,
            estimatedSizeBytes = estimatedSizeBytes,
            targetSizeBytes = targetSizeBytes,
            safetyMarginFactor = marginFactor,
            scalingRatio = scalingRatio,
            bitsPerPixel = bpp,
            willKeepHdr = willKeepHdr,
            tenBitRequested = tenBitRequested,
            encoderCapability = encoderCap,
            activeFilter = activeFilter,
            alreadyMeetsTarget = alreadyMeetsTarget,
            infoNotice = infoNotes.takeIf { it.isNotEmpty() }?.joinToString("\n"),
            warningMessage = warning
        )
    }

    /**
     * Suggests a tighter safety margin percent after an overshoot retry, applying a small 2%
     * headroom factor and flooring to a whole percent. Returns null when no overshoot occurred
     * or when the margin is already at [MIN_SAFETY_MARGIN_PERCENT].
     */
    fun calibrateSafetyMarginPercent(
        currentMarginPercent: Int,
        targetBytes: Long,
        actualBytes: Long
    ): Int? {
        if (targetBytes <= 0L || actualBytes <= targetBytes) return null
        val clampedCurrent = currentMarginPercent.coerceIn(
            MIN_SAFETY_MARGIN_PERCENT,
            MAX_SAFETY_MARGIN_PERCENT
        )
        if (clampedCurrent <= MIN_SAFETY_MARGIN_PERCENT) return null
        val exactMargin = clampedCurrent * (targetBytes.toDouble() / actualBytes.toDouble())
        val suggested = floor(exactMargin * 0.98).toInt()
        return suggested.coerceIn(MIN_SAFETY_MARGIN_PERCENT, clampedCurrent - 1)
    }

    /**
     * Computes the max sensible video bitrate for the given short edge and framerate,
     * independent of codec. Scales smoothly from 1.0x at <=30 fps to 1.2x at 60 fps.
     */
    fun maxVideoBitrateBps(shortEdge: Int, fps: Int): Int {
        val base30 = interpolateMaxBitrate(shortEdge)
        val fpsMultiplier = 1.0 + 0.2 * ((fps - 30.0) / 30.0).coerceIn(0.0, 1.0)
        return (base30 * fpsMultiplier).roundToInt()
            .coerceAtLeast(MIN_VIDEO_BPS)
    }

    private fun interpolateMaxBitrate(shortEdge: Int): Double {
        if (shortEdge <= maxBitrate30FpsBps.first().first) {
            return maxBitrate30FpsBps.first().second.toDouble()
        }
        if (shortEdge >= maxBitrate30FpsBps.last().first) {
            return maxBitrate30FpsBps.last().second.toDouble()
        }
        for (i in 0 until maxBitrate30FpsBps.lastIndex) {
            val (h0, br0) = maxBitrate30FpsBps[i]
            val (h1, br1) = maxBitrate30FpsBps[i + 1]
            if (shortEdge in h0..h1) {
                val t = (shortEdge - h0).toDouble() / (h1 - h0).toDouble()
                return br0 + (br1 - br0) * t
            }
        }
        return maxBitrate30FpsBps.last().second.toDouble()
    }

    private data class AudioResolution(
        val includeAudio: Boolean,
        val copyStream: Boolean,
        val codec: AudioCodecOption?
    )

    private fun resolveAudio(
        metadata: VideoMetadata,
        config: CompressionConfig,
        container: OutputContainer,
        availableAudioCodecs: Set<AudioCodecOption>,
        infoNotes: MutableList<String>
    ): AudioResolution {
        if (!metadata.hasAudio || config.audioMode == AudioMode.MUTE) {
            return AudioResolution(includeAudio = false, copyStream = false, codec = null)
        }

        if (config.audioMode == AudioMode.COPY) {
            if (canCopyAudioInto(metadata.audioMimeType, container)) {
                return AudioResolution(includeAudio = true, copyStream = true, codec = null)
            }
            infoNotes += "Source audio format isn't supported for direct copy in ${container.label} — re-encoding instead."
        } else if (
            config.audioMode == AudioMode.AUTO &&
            canCopyAudioInto(metadata.audioMimeType, container) &&
            metadata.audioBitrateBps in 1..(config.audioBitrateKbps.coerceAtLeast(32) * 1000)
        ) {
            infoNotes += "Source audio (${metadata.audioBitrateBps / 1000} kbps) fits your target — copying without re-encoding."
            return AudioResolution(includeAudio = true, copyStream = true, codec = null)
        }

        val desired = when (config.audioMode) {
            AudioMode.AUTO, AudioMode.COPY -> config.videoCodec.defaultAudio
            AudioMode.AAC -> AudioCodecOption.AAC_LC
            AudioMode.OPUS -> AudioCodecOption.OPUS
            AudioMode.MUTE -> return AudioResolution(false, false, null)
        }

        val chosen = selectAvailableAacCodec(
            preferred = desired,
            fallback = desired,
            availableAudioCodecs = availableAudioCodecs
        )
        return AudioResolution(includeAudio = true, copyStream = false, codec = chosen)
    }

    private fun coerceAacCodecForBitrate(
        codec: AudioCodecOption,
        audioBps: Int,
        audioChannels: Int,
        availableAudioCodecs: Set<AudioCodecOption>
    ): AudioCodecOption {
        if (codec.mimeType != MimeTypes.AUDIO_AAC) return codec
        val target = when {
            audioBps < HE_AAC_V2_MAX_COERCE_KBPS * 1000 && audioChannels == 2 -> AudioCodecOption.HE_AAC_V2
            audioBps < HE_AAC_MAX_COERCE_KBPS * 1000 -> AudioCodecOption.HE_AAC
            else -> codec
        }
        return selectAvailableAacCodec(
            preferred = target,
            fallback = codec,
            availableAudioCodecs = availableAudioCodecs
        )
    }

    private fun selectAvailableAacCodec(
        preferred: AudioCodecOption,
        fallback: AudioCodecOption,
        availableAudioCodecs: Set<AudioCodecOption>
    ): AudioCodecOption = when {
        preferred in availableAudioCodecs -> preferred
        preferred == AudioCodecOption.HE_AAC_V2 && AudioCodecOption.HE_AAC in availableAudioCodecs ->
            AudioCodecOption.HE_AAC
        preferred != AudioCodecOption.AAC_LC && AudioCodecOption.AAC_LC in availableAudioCodecs ->
            AudioCodecOption.AAC_LC
        fallback in availableAudioCodecs -> fallback
        else -> availableAudioCodecs.firstOrNull() ?: preferred
    }

    private fun chooseScaledDimensions(
        srcWidth: Int,
        srcHeight: Int,
        srcShortEdge: Int,
        videoBitrateBps: Int,
        minBpp: Double,
        widthAlign: Int,
        heightAlign: Int,
        maxEncWidth: Int,
        maxEncHeight: Int
    ): Pair<Int, Int> {
        val isLandscape = srcWidth >= srcHeight
        val aspect = srcWidth.toDouble() / srcHeight.toDouble()

        val candidates = buildList {
            add(srcShortEdge)
            for (step in shortEdgeLadder) {
                if (step < srcShortEdge) add(step)
            }
        }

        var chosen = snapDimensions(
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            shortEdge = candidates.last(),
            isLandscape = isLandscape,
            aspect = aspect,
            widthAlign = widthAlign,
            heightAlign = heightAlign,
            maxEncWidth = maxEncWidth,
            maxEncHeight = maxEncHeight
        )

        for (step in candidates) {
            val (w, h) = snapDimensions(
                srcWidth = srcWidth,
                srcHeight = srcHeight,
                shortEdge = step,
                isLandscape = isLandscape,
                aspect = aspect,
                widthAlign = widthAlign,
                heightAlign = heightAlign,
                maxEncWidth = maxEncWidth,
                maxEncHeight = maxEncHeight
            )
            chosen = w to h
            // Ignore framerate: evaluate pixels against a fixed 30 fps reference.
            val referenceBpp = videoBitrateBps.toDouble() /
                (w.toDouble() * h.toDouble() * REFERENCE_FPS_FOR_RESOLUTION)
            if (referenceBpp >= minBpp) {
                break
            }
        }

        return chosen
    }

    private fun snapDimensions(
        srcWidth: Int,
        srcHeight: Int,
        shortEdge: Int,
        isLandscape: Boolean,
        aspect: Double,
        widthAlign: Int,
        heightAlign: Int,
        maxEncWidth: Int,
        maxEncHeight: Int
    ): Pair<Int, Int> {
        var rawW: Double
        var rawH: Double
        if (shortEdge >= min(srcWidth, srcHeight)) {
            rawW = srcWidth.toDouble()
            rawH = srcHeight.toDouble()
        } else if (isLandscape) {
            rawH = shortEdge.toDouble()
            rawW = rawH * aspect
        } else {
            rawW = shortEdge.toDouble()
            rawH = rawW / aspect
        }

        if (rawW > maxEncWidth) {
            val scale = maxEncWidth / rawW
            rawW *= scale
            rawH *= scale
        }
        if (rawH > maxEncHeight) {
            val scale = maxEncHeight / rawH
            rawW *= scale
            rawH *= scale
        }

        val w = alignDown(rawW.roundToInt(), widthAlign).coerceAtLeast(max(widthAlign, 64))
        val h = alignDown(rawH.roundToInt(), heightAlign).coerceAtLeast(max(heightAlign, 64))
        return w to h
    }

    private fun alignDown(value: Int, alignment: Int): Int {
        val aligned = (value / alignment) * alignment
        return if (aligned >= alignment) aligned else alignment
    }
}
