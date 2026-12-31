package com.betsuni.proj20mb.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.betsuni.proj20mb.model.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt

object VideoProbe {

    suspend fun probe(context: Context, uri: Uri): Result<VideoMetadata> =
        withContext(Dispatchers.IO) {
            runCatching {
                val (displayName, sizeBytes) = queryFileInfo(context, uri)

                var durationMs = 0L
                var width = 0
                var height = 0
                var rotation = 0
                var frameRate = 30f
                var videoBitrateBps = 0
                var audioBitrateBps = 0
                var audioSampleRate = 0
                var audioChannels = 0
                var hasAudio = false
                var colorTransfer = 0
                var colorStandard = 0
                var videoMimeType: String? = null
                var audioMimeType: String? = null
                var creationTimeMs: Long? = null
                var locationLat: Float? = null
                var locationLon: Float? = null

                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    durationMs = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_DURATION
                    )?.toLongOrNull() ?: 0L
                    width = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
                    )?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
                    )?.toIntOrNull() ?: 0
                    rotation = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
                    )?.toIntOrNull() ?: 0
                    val overallBitrate = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_BITRATE
                    )?.toIntOrNull() ?: 0
                    videoBitrateBps = overallBitrate

                    hasAudio = retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO
                    ).equals("yes", ignoreCase = true)

                    retriever.extractMetadata(
                        MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE
                    )?.toFloatOrNull()?.let {
                        if (it > 0f) frameRate = it
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER
                        )?.toIntOrNull()?.let { colorTransfer = it }
                        retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_COLOR_STANDARD
                        )?.toIntOrNull()?.let { colorStandard = it }
                    }
                    creationTimeMs = parseCaptureDateMs(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                    )
                    Mp4MetadataReader.parseIso6709Location(
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
                    )?.let { (lat, lon) ->
                        locationLat = lat
                        locationLon = lon
                    }
                } finally {
                    retriever.release()
                }

                // Supplement with MediaExtractor for accurate fps, HDR metadata, and audio params.
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                        if (mime.startsWith("video/") && videoMimeType == null) {
                            videoMimeType = mime
                            if (width == 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                                width = format.getInteger(MediaFormat.KEY_WIDTH)
                            }
                            if (height == 0 && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                                height = format.getInteger(MediaFormat.KEY_HEIGHT)
                            }
                            if (format.containsKey(MediaFormat.KEY_ROTATION)) {
                                rotation = format.getInteger(MediaFormat.KEY_ROTATION)
                            }
                            if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                                val fps = readNumericAsFloat(format, MediaFormat.KEY_FRAME_RATE)
                                if (fps > 0f) frameRate = fps
                            }
                            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                val br = format.getInteger(MediaFormat.KEY_BIT_RATE)
                                if (br > 0) videoBitrateBps = br
                            }
                            if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                                colorTransfer = format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                            }
                            if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) {
                                colorStandard = format.getInteger(MediaFormat.KEY_COLOR_STANDARD)
                            }
                            if (durationMs <= 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                                durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                            }
                        } else if (mime.startsWith("audio/")) {
                            hasAudio = true
                            if (audioMimeType == null) audioMimeType = mime
                            if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                audioBitrateBps = format.getInteger(MediaFormat.KEY_BIT_RATE)
                            }
                            if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                audioSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                audioChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                        }
                    }
                } catch (_: Exception) {
                    // MetadataRetriever values already serve as fallback.
                } finally {
                    extractor.release()
                }

                // Fallback size estimate if content provider didn't report OpenableColumns.SIZE.
                var resolvedSize = sizeBytes
                if (resolvedSize <= 0L) {
                    try {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                            if (afd.length > 0) resolvedSize = afd.length
                        }
                    } catch (_: Exception) {
                    }
                }

                // Estimate video bitrate from file size & duration if container omits it.
                if (videoBitrateBps <= 0 && resolvedSize > 0L && durationMs > 0L) {
                    val totalBps = (resolvedSize * 8.0 / (durationMs / 1000.0)).roundToInt()
                    videoBitrateBps = max(totalBps - audioBitrateBps, 0)
                }

                require(durationMs > 0L) { "Could not determine video duration." }
                require(width > 0 && height > 0) { "Could not determine video dimensions." }

                val extraMetadata = Mp4MetadataReader.read(context, uri)
                if (creationTimeMs == null) creationTimeMs = extraMetadata.creationTimeMs
                if (locationLat == null || locationLon == null) {
                    if (extraMetadata.locationLatitude != null && extraMetadata.locationLongitude != null) {
                        locationLat = extraMetadata.locationLatitude
                        locationLon = extraMetadata.locationLongitude
                    }
                }

                VideoMetadata(
                    uriString = uri.toString(),
                    displayName = displayName,
                    sizeBytes = resolvedSize,
                    durationMs = durationMs,
                    width = width,
                    height = height,
                    rotationDegrees = ((rotation % 360) + 360) % 360,
                    frameRate = frameRate.coerceIn(1f, 240f),
                    videoBitrateBps = videoBitrateBps,
                    audioBitrateBps = audioBitrateBps,
                    audioSampleRate = audioSampleRate,
                    audioChannels = audioChannels,
                    hasAudio = hasAudio,
                    colorTransfer = colorTransfer,
                    colorStandard = colorStandard,
                    videoMimeType = videoMimeType,
                    audioMimeType = audioMimeType,
                    creationTimeMs = creationTimeMs,
                    locationLatitude = locationLat,
                    locationLongitude = locationLon,
                    extraMetadataKeys = extraMetadata.mdtaEntries.map { it.key },
                    hasXmpMetadata = extraMetadata.xmpData != null
                )
            }
        }

    suspend fun loadThumbnail(context: Context, uri: Uri): Bitmap? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    480,
                    480
                )
            } catch (_: Exception) {
                try {
                    retriever.getFrameAtTime(0L)
                } catch (_: Exception) {
                    null
                }
            } finally {
                retriever.release()
            }
        }

    private fun queryFileInfo(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "clip.mp4"
        var size = -1L
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                    name = cursor.getString(nameIdx)
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    size = cursor.getLong(sizeIdx)
                }
            }
        }
        return name to size
    }

    private fun readNumericAsFloat(format: MediaFormat, key: String): Float {
        return try {
            format.getInteger(key).toFloat()
        } catch (_: ClassCastException) {
            try {
                format.getFloat(key)
            } catch (_: Exception) {
                0f
            }
        }
    }

    private fun parseCaptureDateMs(raw: String?): Long? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val patterns = listOf(
            "yyyyMMdd'T'HHmmss.SSS'Z'",
            "yyyyMMdd'T'HHmmss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyyMMdd HHmmss"
        )
        for (pattern in patterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val date = parser.parse(text)
                if (date != null && date.time > 0L) return date.time
            } catch (_: Exception) {
            }
        }
        return null
    }
}
