package com.betsuni.proj20mb.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4TimestampData
import androidx.media3.container.XmpData
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.betsuni.proj20mb.model.CompressionJobState
import com.betsuni.proj20mb.model.CompressionResult
import com.betsuni.proj20mb.model.ScalingFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

@UnstableApi
class CompressionRunner(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeTransformer: Transformer? = null

    @Volatile
    private var cancelRequested = false

    fun cancel() {
        cancelRequested = true
        mainHandler.post {
            activeTransformer?.cancel()
            activeTransformer = null
        }
    }

    suspend fun run(
        request: CompressionRequest,
        onState: (CompressionJobState) -> Unit
    ): CompressionJobState {
        cancelRequested = false
        val startElapsed = SystemClock.elapsedRealtime()
        val outputDir = File(context.cacheDir, "exports").apply { mkdirs() }
        cleanOldExports(outputDir)

        val maxAttempts = if (request.config.isSizeTargeted && request.config.autoRetryOnOvershoot) 2 else 1
        var videoBitrateBps = request.plan.videoBitrateBps
        var lastResult: File? = null
        var lastHdrPreserved = false
        var calibratedMarginPercent: Int? = null
        val logCollector = LogCollector()
        logCollector.startLogcatCapture()

        val encoderLabel = request.plan.encoderCapability?.let { cap ->
            "${cap.encoderName} · ${if (cap.isHardwareAccelerated) "HW" else "SW"}"
        } ?: "Auto"

        try {
            val extraMetadata = if (request.config.preserveMetadata) {
                Mp4MetadataReader.read(context, Uri.parse(request.metadata.uriString)).also { extra ->
                    val keptCount = extra.mdtaEntries.count {
                        Mp4MetadataReader.shouldCopyMdtaKey(it.key, request.metadata.frameRate, request.plan.targetFrameRate)
                    }
                    val skippedKeys = extra.mdtaEntries
                        .filterNot {
                            Mp4MetadataReader.shouldCopyMdtaKey(it.key, request.metadata.frameRate, request.plan.targetFrameRate)
                        }
                        .map { it.key }
                    val hasDate = request.metadata.creationTimeMs != null || extra.creationTimestampSeconds != null
                    val hasGps = (request.metadata.locationLatitude != null && request.metadata.locationLongitude != null) ||
                        (extra.locationLatitude != null && extra.locationLongitude != null)
                    logCollector.log(
                        "meta: date=$hasDate gps=$hasGps xmp=${extra.xmpData != null} mdtaKept=$keptCount" +
                            if (skippedKeys.isNotEmpty()) " skipped=$skippedKeys" else ""
                    )
                }
            } else {
                logCollector.log("meta: preservation disabled")
                ExtraMp4Metadata()
            }

            request.plan.encoderCapability?.let { cap ->
                probeEncoderCapabilities(cap.encoderName, request.config.videoCodec.mimeType, logCollector)
            }

            for (attempt in 1..maxAttempts) {
                if (cancelRequested) {
                    logCollector.log("cancelled before attempt $attempt")
                    return CompressionJobState.Failed("Compression cancelled.", cancelled = true, debugLogs = logCollector.snapshot())
                }

                val outFile = File(outputDir, buildOutputFileName(request, attempt))
                if (outFile.exists()) outFile.delete()

                val attemptStartElapsed = SystemClock.elapsedRealtime()
                val statusPrefix = if (attempt == 1) {
                    "Compressing (${request.plan.targetWidth}×${request.plan.targetHeight} · ${request.config.videoCodec.label})"
                } else {
                    "Retrying at tighter bitrate to stay under limit"
                }

                val pipelineDetail = buildPipelineDetail(request, videoBitrateBps)
                logCollector.log(
                    "attempt $attempt/$maxAttempts: ${request.plan.targetWidth}x${request.plan.targetHeight} " +
                        "${request.plan.targetFrameRate}fps ${videoBitrateBps / 1000}kbps VBR " +
                        "maxBFrames=2 priority=1 opRate=unset gop=${request.config.iFrameIntervalSeconds}s " +
                        "main10=${request.plan.tenBitRequested} hdr=${request.plan.willKeepHdr}"
                )

                onState(
                    CompressionJobState.Encoding(
                        progressPercent = 0,
                        attempt = attempt,
                        maxAttempts = maxAttempts,
                        elapsedMs = SystemClock.elapsedRealtime() - startElapsed,
                        statusText = statusPrefix,
                        targetSizeBytes = request.plan.targetSizeBytes,
                        targetVideoBitrateBps = videoBitrateBps,
                        encoderLabel = encoderLabel,
                        pipelineDetail = pipelineDetail,
                        debugLogs = logCollector.snapshot()
                    )
                )

                val attemptOutcome = executeSingleAttempt(
                    request = request,
                    extraMetadata = extraMetadata,
                    videoBitrateBps = videoBitrateBps,
                    outFile = outFile,
                    logCollector = logCollector,
                    onProgress = { percent, bytesWritten ->
                        val now = SystemClock.elapsedRealtime()
                        val totalElapsedMs = now - startElapsed
                        val attemptElapsedMs = (now - attemptStartElapsed).coerceAtLeast(1L)
                        val fraction = (percent / 100.0).coerceIn(0.0, 1.0)
                        val encodedSec = (request.metadata.durationMs / 1000.0) * fraction

                        val projectedBytes = if (percent >= 3 && bytesWritten > 0L) {
                            (bytesWritten / fraction).toLong()
                        } else {
                            null
                        }
                        val avgBitrateBps = if (percent >= 3 && encodedSec > 0.25 && bytesWritten > 0L) {
                            ((bytesWritten * 8.0) / encodedSec).roundToInt()
                        } else {
                            null
                        }
                        val speedX = if (percent >= 2 && attemptElapsedMs >= 500L) {
                            (encodedSec / (attemptElapsedMs / 1000.0)).toFloat()
                        } else {
                            null
                        }
                        val etaMs = if (percent >= 3 && attemptElapsedMs >= 1000L && fraction < 1.0) {
                            ((attemptElapsedMs / fraction) - attemptElapsedMs).toLong().coerceAtLeast(0L)
                        } else {
                            null
                        }

                        onState(
                            CompressionJobState.Encoding(
                                progressPercent = percent,
                                attempt = attempt,
                                maxAttempts = maxAttempts,
                                elapsedMs = totalElapsedMs,
                                statusText = statusPrefix,
                                bytesWritten = bytesWritten,
                                projectedSizeBytes = projectedBytes,
                                targetSizeBytes = request.plan.targetSizeBytes,
                                currentAvgBitrateBps = avgBitrateBps,
                                targetVideoBitrateBps = videoBitrateBps,
                                speedMultiplier = speedX,
                                etaMs = etaMs,
                                encoderLabel = encoderLabel,
                                pipelineDetail = pipelineDetail,
                                debugLogs = logCollector.snapshot()
                            )
                        )
                    }
                )

                when (attemptOutcome) {
                    is AttemptOutcome.Cancelled -> {
                        outFile.delete()
                        logCollector.log("attempt $attempt cancelled")
                        return CompressionJobState.Failed(
                            "Compression cancelled.",
                            cancelled = true,
                            debugLogs = logCollector.snapshot()
                        )
                    }

                    is AttemptOutcome.Failed -> {
                        outFile.delete()
                        logCollector.log("attempt $attempt failed: ${attemptOutcome.message}")
                        return CompressionJobState.Failed(
                            attemptOutcome.message,
                            debugLogs = logCollector.snapshot()
                        )
                    }

                    is AttemptOutcome.Success -> {
                        lastResult?.delete()
                        lastResult = outFile
                        lastHdrPreserved = request.plan.willKeepHdr && attemptOutcome.outputHdr
                        val actualBytes = outFile.length()
                        logCollector.log(
                            "attempt $attempt done: ${actualBytes / 1024}KB " +
                                "${attemptOutcome.outputWidth}x${attemptOutcome.outputHeight} " +
                                "enc=${attemptOutcome.videoEncoderName} " +
                                "v=${attemptOutcome.averageVideoBitrateBps / 1000}kbps " +
                                "a=${attemptOutcome.averageAudioBitrateBps / 1000}kbps " +
                                "frames=${attemptOutcome.videoFrameCount}"
                        )

                        val targetBytes = request.plan.targetSizeBytes
                        if (
                            targetBytes != null &&
                            actualBytes > targetBytes &&
                            attempt < maxAttempts
                        ) {
                            val calibrated = BitratePlanner.calibrateSafetyMarginPercent(
                                currentMarginPercent = request.config.safetyMarginPercent,
                                targetBytes = targetBytes,
                                actualBytes = actualBytes
                            )
                            if (calibrated != null) {
                                calibratedMarginPercent = calibratedMarginPercent
                                    ?.let { minOf(it, calibrated) }
                                    ?: calibrated
                                logCollector.log(
                                    "calibrated safety margin: ${request.config.safetyMarginPercent}% -> $calibrated% (updated in Advanced)"
                                )
                            }
                            val correction = (targetBytes.toDouble() / actualBytes.toDouble()) * 0.90
                            val nextBitrate = max(120_000, (videoBitrateBps * correction).roundToInt())
                            logCollector.log("overshoot (${actualBytes / 1024}KB > ${targetBytes / 1024}KB), retrying at ${nextBitrate / 1000}kbps")
                            videoBitrateBps = nextBitrate
                            continue
                        }

                        return CompressionJobState.Completed(
                            buildResult(
                                request = request,
                                outFile = outFile,
                                outcome = attemptOutcome,
                                hdrPreserved = lastHdrPreserved,
                                attempt = attempt,
                                startElapsed = startElapsed,
                                recommendedSafetyMarginPercent = calibratedMarginPercent,
                                debugLogs = logCollector.snapshot()
                            )
                        )
                    }
                }
            }

            val finalFile = lastResult
            return if (finalFile != null && finalFile.exists()) {
                CompressionJobState.Completed(
                    CompressionResult(
                        outputPath = finalFile.absolutePath,
                        outputFileName = finalFile.name,
                        originalSizeBytes = request.metadata.sizeBytes,
                        outputSizeBytes = finalFile.length(),
                        targetSizeBytes = request.plan.targetSizeBytes,
                        outputWidth = request.plan.targetWidth,
                        outputHeight = request.plan.targetHeight,
                        videoCodec = request.config.videoCodec,
                        audioCodec = if (request.plan.includeAudio && !request.plan.copyAudioStream) {
                            request.plan.resolvedAudioCodec
                        } else {
                            null
                        },
                        audioCopied = request.plan.copyAudioStream,
                        container = request.plan.resolvedContainer,
                        hdrPreserved = lastHdrPreserved,
                        videoEncoderName = request.plan.encoderCapability?.encoderName,
                        averageVideoBitrateBps = videoBitrateBps,
                        averageAudioBitrateBps = request.plan.audioBitrateBps,
                        videoFrameCount = 0,
                        attemptsUsed = maxAttempts,
                        elapsedMs = SystemClock.elapsedRealtime() - startElapsed,
                        recommendedSafetyMarginPercent = calibratedMarginPercent,
                        debugLogs = logCollector.snapshot()
                    )
                )
            } else {
                CompressionJobState.Failed(
                    "Compression did not produce an output file.",
                    debugLogs = logCollector.snapshot()
                )
            }
        } finally {
            logCollector.stopLogcatCapture()
        }
    }

    private suspend fun probeEncoderCapabilities(
        encoderName: String,
        mimeType: String,
        logCollector: LogCollector
    ) = withContext(Dispatchers.IO) {
        var codec: MediaCodec? = null
        try {
            codec = MediaCodec.createByCodecName(encoderName)
            val caps = codec.codecInfo.getCapabilitiesForType(mimeType).encoderCapabilities
            caps?.complexityRange?.let { range ->
                logCollector.log("probe: $encoderName complexityRange=$range")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vendorParams = codec.supportedVendorParameters
                val interesting = vendorParams.filter { name ->
                    val lower = name.lowercase()
                    lower.contains("b-frame") ||
                        lower.contains("bframe") ||
                        lower.contains("qp") ||
                        lower.contains("adaptive") ||
                        lower.contains("low-latency") ||
                        lower.contains("complexity") ||
                        lower.contains("quality") ||
                        lower.contains("intra-period") ||
                        lower.contains("bitrate-mode")
                }
                logCollector.log("probe: ${vendorParams.size} vendor params; notable=${interesting.take(16)}")
            }
        } catch (t: Throwable) {
            logCollector.log("probe failed for $encoderName: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            try {
                codec?.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun buildPipelineDetail(request: CompressionRequest, videoBitrateBps: Int): String {
        val plan = request.plan
        val isScaling = plan.targetWidth != request.metadata.displayWidth ||
            plan.targetHeight != request.metadata.displayHeight
        val scalePart = if (isScaling) "${plan.activeFilter.label} scale" else "No scale"
        val depthPart = when {
            plan.willKeepHdr -> "HDR (${request.metadata.hdrLabel})"
            plan.tenBitRequested -> "Main10 pref"
            else -> "SDR 8-bit"
        }
        val audioPart = when {
            !plan.includeAudio -> "Muted"
            plan.copyAudioStream -> "Audio copy"
            else -> "${plan.resolvedAudioCodec?.label ?: "Audio"} ${plan.audioBitrateBps / 1000}k"
        }
        val gopPart = "GOP ${request.config.iFrameIntervalSeconds.roundToInt()}s"
        val targetPart = "${videoBitrateBps / 1000} kbps"
        return "${plan.targetWidth}×${plan.targetHeight} · ${plan.targetFrameRate} fps · $scalePart · $depthPart · $targetPart · $gopPart · B2 · P1 · $audioPart"
    }

    private fun buildResult(
        request: CompressionRequest,
        outFile: File,
        outcome: AttemptOutcome.Success,
        hdrPreserved: Boolean,
        attempt: Int,
        startElapsed: Long,
        recommendedSafetyMarginPercent: Int?,
        debugLogs: List<String>
    ): CompressionResult {
        return CompressionResult(
            outputPath = outFile.absolutePath,
            outputFileName = outFile.name,
            originalSizeBytes = request.metadata.sizeBytes,
            outputSizeBytes = outFile.length(),
            targetSizeBytes = request.plan.targetSizeBytes,
            outputWidth = outcome.outputWidth.takeIf { it > 0 } ?: request.plan.targetWidth,
            outputHeight = outcome.outputHeight.takeIf { it > 0 } ?: request.plan.targetHeight,
            videoCodec = request.config.videoCodec,
            audioCodec = if (request.plan.includeAudio && !request.plan.copyAudioStream) {
                request.plan.resolvedAudioCodec
            } else {
                null
            },
            audioCopied = request.plan.copyAudioStream,
            container = request.plan.resolvedContainer,
            hdrPreserved = hdrPreserved,
            videoEncoderName = outcome.videoEncoderName ?: request.plan.encoderCapability?.encoderName,
            averageVideoBitrateBps = outcome.averageVideoBitrateBps,
            averageAudioBitrateBps = outcome.averageAudioBitrateBps,
            videoFrameCount = outcome.videoFrameCount,
            attemptsUsed = attempt,
            elapsedMs = SystemClock.elapsedRealtime() - startElapsed,
            recommendedSafetyMarginPercent = recommendedSafetyMarginPercent,
            debugLogs = debugLogs
        )
    }

    private suspend fun executeSingleAttempt(
        request: CompressionRequest,
        extraMetadata: ExtraMp4Metadata,
        videoBitrateBps: Int,
        outFile: File,
        logCollector: LogCollector,
        onProgress: (Int, Long) -> Unit
    ): AttemptOutcome = suspendCancellableCoroutine { cont ->
        val videoEffects = buildList<Effect> {
            // Frame drop first so fewer frames pass through the scaling shader.
            if (request.plan.targetFrameRate < request.metadata.frameRate - 2f) {
                add(FrameDropEffect.createDefaultFrameDropEffect(request.plan.targetFrameRate.toFloat()))
            }

            val needsScaling =
                request.plan.targetWidth != request.metadata.displayWidth ||
                    request.plan.targetHeight != request.metadata.displayHeight
            if (needsScaling) {
                if (request.plan.activeFilter == ScalingFilter.BILINEAR) {
                    add(
                        Presentation.createForWidthAndHeight(
                            request.plan.targetWidth,
                            request.plan.targetHeight,
                            Presentation.LAYOUT_SCALE_TO_FIT
                        )
                    )
                } else {
                    addAll(
                        ResamplingEffects.create(
                            targetWidth = request.plan.targetWidth,
                            targetHeight = request.plan.targetHeight,
                            filter = request.plan.activeFilter
                        )
                    )
                }
            }
        }

        val mediaItem = MediaItem.fromUri(Uri.parse(request.metadata.uriString))
        val editedItem = EditedMediaItem.Builder(mediaItem)
            .setRemoveAudio(!request.plan.includeAudio)
            .setEffects(Effects(emptyList(), videoEffects))
            .build()

        val hdrMode = if (request.plan.willKeepHdr) {
            Composition.HDR_MODE_KEEP_HDR
        } else {
            Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
        }

        val sequence = if (request.plan.includeAudio) {
            EditedMediaItemSequence.withAudioAndVideoFrom(listOf(editedItem))
        } else {
            EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
                .addItem(editedItem)
                .build()
        }

        val composition = Composition.Builder(sequence)
            .setHdrMode(hdrMode)
            .build()

        val encoderCap = request.plan.encoderCapability
        val videoEncoderSettings = VideoEncoderSettings.Builder()
            .setBitrate(videoBitrateBps)
            .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            .setiFrameIntervalSeconds(request.config.iFrameIntervalSeconds)
            .setMaxBFrames(2)
            .setEncoderPerformanceParameters(VideoEncoderSettings.RATE_UNSET, 1)
            .apply {
                if (request.plan.tenBitRequested && encoderCap?.supportsMain10 == true) {
                    setEncodingProfileLevel(encoderCap.main10Profile, encoderCap.main10MaxLevel)
                }
            }
            .build()

        val encoderFactoryBuilder = DefaultEncoderFactory.Builder(context)
            .setVideoEncoderSelector(CodecDiscovery.buildEncoderSelector(request.config.encoderPreference))
            .setRequestedVideoEncoderSettings(videoEncoderSettings)
            .setEnableFallback(true)

        val audioCodecToEncode = request.plan.resolvedAudioCodec
        if (request.plan.includeAudio && !request.plan.copyAudioStream && audioCodecToEncode != null) {
            val audioEncoderSettings = AudioEncoderSettings.Builder().apply {
                setBitrate(request.plan.audioBitrateBps)
                if (audioCodecToEncode.profile > 0) {
                    setProfile(audioCodecToEncode.profile)
                }
            }.build()
            encoderFactoryBuilder.setRequestedAudioEncoderSettings(audioEncoderSettings)
        }

        val encoderFactory = encoderFactoryBuilder.build()

        val progressHolder = ProgressHolder()
        var pollingRunnable: Runnable? = null

        fun stopPolling() {
            pollingRunnable?.let { mainHandler.removeCallbacks(it) }
            pollingRunnable = null
        }

        mainHandler.post {
            if (cancelRequested || !cont.isActive) {
                if (cont.isActive) cont.resume(AttemptOutcome.Cancelled)
                return@post
            }

            val metadataProvider = if (request.config.preserveMetadata) {
                InAppMp4Muxer.MetadataProvider { entries ->
                    preserveSourceMetadata(request, extraMetadata, entries)
                }
            } else {
                null
            }

            val transformer = Transformer.Builder(context)
                .setVideoMimeType(request.config.videoCodec.mimeType)
                .apply {
                    // Omit setAudioMimeType when copying audio so Transformer transmuxes it untouched.
                    if (request.plan.includeAudio && !request.plan.copyAudioStream && audioCodecToEncode != null) {
                        setAudioMimeType(audioCodecToEncode.mimeType)
                    }
                }
                .setEncoderFactory(encoderFactory)
                .setMuxerFactory(
                    InAppMp4Muxer.Factory(metadataProvider)
                        .setAttemptStreamableOutputEnabled(true)
                )
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        stopPolling()
                        activeTransformer = null
                        if (cont.isActive) {
                            cont.resume(
                                AttemptOutcome.Success(
                                    outputWidth = exportResult.width,
                                    outputHeight = exportResult.height,
                                    outputHdr = exportResult.colorInfo?.let {
                                        it.colorTransfer == 6 || it.colorTransfer == 7
                                    } ?: false,
                                    videoEncoderName = exportResult.videoEncoderName,
                                    averageVideoBitrateBps = exportResult.averageVideoBitrate.coerceAtLeast(0),
                                    averageAudioBitrateBps = exportResult.averageAudioBitrate.coerceAtLeast(0),
                                    videoFrameCount = exportResult.videoFrameCount.coerceAtLeast(0)
                                )
                            )
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        stopPolling()
                        activeTransformer = null
                        logCollector.log(
                            "ExportException ${exportException.errorCodeName}: ${exportException.localizedMessage ?: "unknown"}" +
                                (exportException.cause?.let { " | cause=${it.javaClass.simpleName}: ${it.message}" } ?: "")
                        )
                        if (cont.isActive) {
                            if (cancelRequested) {
                                cont.resume(AttemptOutcome.Cancelled)
                            } else {
                                cont.resume(
                                    AttemptOutcome.Failed(
                                        exportException.localizedMessage
                                            ?: "Export failed (${exportException.errorCodeName})"
                                    )
                                )
                            }
                        }
                    }
                })
                .build()

            activeTransformer = transformer
            transformer.start(composition, outFile.absolutePath)

            val poller = object : Runnable {
                override fun run() {
                    val current = activeTransformer ?: return
                    if (cancelRequested) {
                        stopPolling()
                        return
                    }
                    val state = current.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        val bytesWritten = if (outFile.exists()) outFile.length() else 0L
                        onProgress(progressHolder.progress.coerceIn(0, 100), bytesWritten)
                    }
                    mainHandler.postDelayed(this, 250L)
                }
            }
            pollingRunnable = poller
            mainHandler.postDelayed(poller, 250L)
        }

        cont.invokeOnCancellation {
            stopPolling()
            cancel()
        }
    }

    private fun preserveSourceMetadata(
        request: CompressionRequest,
        extraMetadata: ExtraMp4Metadata,
        entries: MutableSet<Metadata.Entry>
    ) {
        val meta = request.metadata
        val targetFps = request.plan.targetFrameRate

        // Timestamp: prefer retriever-parsed capture date, fall back to source `mvhd`.
        val createdMp4Sec = meta.creationTimeMs
            ?.let { Mp4TimestampData.unixTimeToMp4TimeSeconds(it) }
            ?: extraMetadata.creationTimestampSeconds
        if (createdMp4Sec != null && createdMp4Sec in 1L..Mp4MetadataReader.UNSIGNED_INT_MAX_VALUE) {
            entries.removeAll { it is Mp4TimestampData }
            entries.add(Mp4TimestampData(createdMp4Sec, createdMp4Sec))
        }

        // GPS location: prefer retriever-parsed location, fall back to source `udta`/`©xyz`.
        val lat = meta.locationLatitude ?: extraMetadata.locationLatitude
        val lon = meta.locationLongitude ?: extraMetadata.locationLongitude
        if (lat != null && lon != null && lat in -90f..90f && lon in -180f..180f) {
            entries.removeAll { it is Mp4LocationData }
            entries.add(Mp4LocationData(lat, lon))
        }

        // Strip any stale encoder, bitrate, auxiliary-offset, or mismatched FPS mdta keys
        // (including ones Transformer forwarded from the source track format).
        entries.removeAll { entry ->
            entry is MdtaMetadataEntry &&
                !Mp4MetadataReader.shouldCopyMdtaKey(entry.key, meta.frameRate, targetFps)
        }

        val existingMdtaKeys = entries
            .filterIsInstance<MdtaMetadataEntry>()
            .mapTo(mutableSetOf()) { it.key.lowercase() }

        for (mdta in extraMetadata.mdtaEntries) {
            if (!Mp4MetadataReader.shouldCopyMdtaKey(mdta.key, meta.frameRate, targetFps)) continue
            if (!existingMdtaKeys.add(mdta.key.lowercase())) continue
            try {
                entries.add(
                    MdtaMetadataEntry(
                        mdta.key,
                        mdta.value,
                        mdta.localeIndicator,
                        mdta.typeIndicator
                    )
                )
            } catch (_: IllegalArgumentException) {
            }
        }

        // Copy XMP uuid packet when present (Motion Photo offset XMP is already filtered out).
        val xmp = extraMetadata.xmpData
        if (xmp != null && entries.none { it is XmpData }) {
            entries.add(XmpData(xmp))
        }
    }

    private fun buildOutputFileName(request: CompressionRequest, attempt: Int): String {
        val base = request.metadata.displayName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_')
            .take(40)
            .ifBlank { "clip" }
        val codecTag = request.config.videoCodec.label.lowercase()
        val suffix = if (attempt > 1) "_r$attempt" else ""
        return "${base}_${codecTag}${suffix}.${request.plan.resolvedContainer.extension}"
    }

    private fun cleanOldExports(dir: File) {
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    private sealed interface AttemptOutcome {
        data class Success(
            val outputWidth: Int,
            val outputHeight: Int,
            val outputHdr: Boolean,
            val videoEncoderName: String?,
            val averageVideoBitrateBps: Int,
            val averageAudioBitrateBps: Int,
            val videoFrameCount: Int
        ) : AttemptOutcome

        data class Failed(val message: String) : AttemptOutcome
        data object Cancelled : AttemptOutcome
    }

    private class LogCollector {
        private val lines = ArrayDeque<String>(MAX_LINES)
        @Volatile
        private var logcatProcess: java.lang.Process? = null
        private var readerThread: Thread? = null

        fun log(message: String) {
            Log.d(LOG_TAG, message)
            append(message)
        }

        private fun append(line: String) {
            val cleaned = line.trim().take(240)
            if (cleaned.isEmpty()) return
            synchronized(lines) {
                if (lines.size >= MAX_LINES) lines.removeFirst()
                lines.addLast(cleaned)
            }
        }

        fun snapshot(): List<String> = synchronized(lines) { lines.toList() }

        fun startLogcatCapture() {
            val pid = Process.myPid()
            val thread = Thread({
                try {
                    val process = ProcessBuilder(
                        "logcat",
                        "--pid=$pid",
                        "-v",
                        "tag",
                        "-T",
                        "1"
                    ).redirectErrorStream(true).start()
                    logcatProcess = process
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val current = line ?: continue
                            if (shouldIncludeLogcatLine(current)) {
                                append(current)
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }, "20mb-logcat").apply { isDaemon = true }
            readerThread = thread
            thread.start()
        }

        fun stopLogcatCapture() {
            try {
                logcatProcess?.destroy()
            } catch (_: Throwable) {
            } finally {
                logcatProcess = null
                readerThread = null
            }
        }

        private fun shouldIncludeLogcatLine(line: String): Boolean {
            if (line.startsWith("---------")) return false
            // Format with `-v tag` is: "W/StandardCaps: message"
            val tagPart = line.substringAfter('/', "").substringBefore(':').trim()
            if (tagPart == LOG_TAG || tagPart.isEmpty()) return false
            return WATCHED_TAGS.any { tagPart.contains(it, ignoreCase = true) } ||
                line.contains("b-frame", ignoreCase = true) ||
                line.contains("bframe", ignoreCase = true) ||
                line.contains("operating-rate", ignoreCase = true) ||
                line.contains("complexity", ignoreCase = true)
        }

        companion object {
            private const val LOG_TAG = "20mb"
            private const val MAX_LINES = 150
            private val WATCHED_TAGS = listOf(
                "StandardCaps",
                "CCodec",
                "MediaCodec",
                "ACodec",
                "QC2",
                "VENC",
                "Codec2",
                "Transformer",
                "DefaultCodec",
                "DefaultEncoderFactory",
                "InAppMp4Muxer",
                "Mp4Muxer",
                "ExportException"
            )
        }
    }
}
