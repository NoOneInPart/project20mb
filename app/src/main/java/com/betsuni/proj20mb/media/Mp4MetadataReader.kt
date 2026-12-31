package com.betsuni.proj20mb.media

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import kotlin.math.abs

data class MdtaEntry(
    val key: String,
    val value: ByteArray,
    val localeIndicator: Int,
    val typeIndicator: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MdtaEntry) return false
        return key == other.key &&
            localeIndicator == other.localeIndicator &&
            typeIndicator == other.typeIndicator &&
            value.contentEquals(other.value)
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + value.contentHashCode()
        result = 31 * result + localeIndicator
        result = 31 * result + typeIndicator
        return result
    }
}

data class ExtraMp4Metadata(
    val mdtaEntries: List<MdtaEntry> = emptyList(),
    val xmpData: ByteArray? = null,
    val creationTimestampSeconds: Long? = null,
    val modificationTimestampSeconds: Long? = null,
    val locationLatitude: Float? = null,
    val locationLongitude: Float? = null
) {
    val creationTimeMs: Long?
        get() = creationTimestampSeconds
            ?.takeIf { it > Mp4MetadataReader.MP4_EPOCH_OFFSET_SECONDS }
            ?.let { (it - Mp4MetadataReader.MP4_EPOCH_OFFSET_SECONDS) * 1000L }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExtraMp4Metadata) return false
        return mdtaEntries == other.mdtaEntries &&
            xmpData.contentEquals(other.xmpData) &&
            creationTimestampSeconds == other.creationTimestampSeconds &&
            modificationTimestampSeconds == other.modificationTimestampSeconds &&
            locationLatitude == other.locationLatitude &&
            locationLongitude == other.locationLongitude
    }

    override fun hashCode(): Int {
        var result = mdtaEntries.hashCode()
        result = 31 * result + (xmpData?.contentHashCode() ?: 0)
        result = 31 * result + (creationTimestampSeconds?.hashCode() ?: 0)
        result = 31 * result + (modificationTimestampSeconds?.hashCode() ?: 0)
        result = 31 * result + (locationLatitude?.hashCode() ?: 0)
        result = 31 * result + (locationLongitude?.hashCode() ?: 0)
        return result
    }
}

/**
 * Lightweight ISO BMFF / QuickTime box reader that extracts metadata entries supported by
 * Media3's `Mp4Muxer`: `meta` (`mdta` string/float32 keys), `uuid` XMP, `mvhd` timestamps,
 * and `udta`/`©xyz` GPS location. Skips `mdat` via O(1) seek so large clips stay fast.
 */
object Mp4MetadataReader {

    // Seconds between 1904-01-01 (MP4 epoch) and 1970-01-01 (Unix epoch).
    const val MP4_EPOCH_OFFSET_SECONDS = 2_082_844_800L
    const val UNSIGNED_INT_MAX_VALUE = 0xFFFF_FFFFL

    // Matches MdtaMetadataEntry type indicators supported by Mp4Muxer.
    const val TYPE_INDICATOR_STRING = 1
    const val TYPE_INDICATOR_FLOAT32 = 23

    const val KEY_ANDROID_CAPTURE_FPS = "com.android.capture.fps"

    private const val MAX_META_BOX_BYTES = 1024 * 1024
    private const val MAX_XMP_BYTES = 512 * 1024
    private const val MAX_LEAF_BYTES = 64 * 1024
    private const val MAX_MDTA_ENTRIES = 256

    private val TYPE_MOOV = fourCc("moov")
    private val TYPE_META = fourCc("meta")
    private val TYPE_HDLR = fourCc("hdlr")
    private val TYPE_MDTA = fourCc("mdta")
    private val TYPE_KEYS = fourCc("keys")
    private val TYPE_ILST = fourCc("ilst")
    private val TYPE_DATA = fourCc("data")
    private val TYPE_MVHD = fourCc("mvhd")
    private val TYPE_UDTA = fourCc("udta")
    private val TYPE_UUID = fourCc("uuid")
    private val TYPE_XYZ = (0xA9 shl 24) or ('x'.code shl 16) or ('y'.code shl 8) or 'z'.code

    // Standard Adobe XMP UUID (BE7ACFCB-97A9-42E8-9C71-999491E3AFAC) used by Media3 Mp4Muxer.
    private val XMP_UUID = byteArrayOf(
        0xBE.toByte(), 0x7A.toByte(), 0xCF.toByte(), 0xCB.toByte(),
        0x97.toByte(), 0xA9.toByte(), 0x42.toByte(), 0xE8.toByte(),
        0x9C.toByte(), 0x71.toByte(), 0x99.toByte(), 0x94.toByte(),
        0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte()
    )

    // Keys containing byte offsets into the original file; copying them would corrupt the output.
    private val AUXILIARY_TRACK_KEYS = setOf(
        "auxiliary.tracks.offset",
        "auxiliary.tracks.length",
        "auxiliary.tracks.map",
        "auxiliary.tracks.interleaved"
    )

    // Keys that describe the source encode's bitrate, encoder, or muxer rather than the clip itself.
    private val DENIED_KEY_TOKENS = listOf(
        "encoder",
        "bitrate",
        "bit_rate",
        "bit-rate",
        "maxrate",
        "avg_bitrate",
        "writing",
        "muxer",
        "compressor",
        "software",
        "encoding",
        "codec",
        "lavf",
        "lavc",
        "ffmpeg"
    )

    fun read(context: Context, uri: Uri): ExtraMp4Metadata {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val channel = fis.channel
                    val size = channel.size()
                    if (size <= 8L) return ExtraMp4Metadata()
                    read(FileChannelByteSource(channel, size))
                }
            } ?: ExtraMp4Metadata()
        } catch (_: Exception) {
            ExtraMp4Metadata()
        }
    }

    fun read(bytes: ByteArray): ExtraMp4Metadata {
        return if (bytes.size <= 8) {
            ExtraMp4Metadata()
        } else {
            read(ByteArrayByteSource(bytes))
        }
    }

    /**
     * Returns whether an `mdta` metadata key is safe to copy into the re-encoded MP4 without
     * overwriting or contradicting the output's encoder, bitrate, frame rate, or file offsets.
     */
    fun shouldCopyMdtaKey(
        key: String,
        sourceFps: Float? = null,
        targetFps: Int? = null
    ): Boolean {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        if (lower in AUXILIARY_TRACK_KEYS) return false
        if (DENIED_KEY_TOKENS.any { lower.contains(it) }) return false
        if (lower == KEY_ANDROID_CAPTURE_FPS && sourceFps != null && targetFps != null) {
            if (abs(targetFps - sourceFps) > 2f) return false
        }
        return true
    }

    /**
     * Parses ISO 6709 location strings such as `+37.7749-122.4194/` or `+37.7749-122.4194+015.2/`.
     */
    fun parseIso6709Location(raw: String?): Pair<Float, Float>? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = Regex("^([+-]\\d+(?:\\.\\d+)?)([+-]\\d+(?:\\.\\d+)?)").find(text) ?: return null
        val lat = match.groupValues[1].toFloatOrNull() ?: return null
        val lon = match.groupValues[2].toFloatOrNull() ?: return null
        if (lat !in -90f..90f || lon !in -180f..180f) return null
        return lat to lon
    }

    internal fun read(source: ByteSource): ExtraMp4Metadata {
        val mdtaEntries = mutableListOf<MdtaEntry>()
        var xmpData: ByteArray? = null
        var moovXmpData: ByteArray? = null
        var creationSec: Long? = null
        var modificationSec: Long? = null
        var locationLat: Float? = null
        var locationLon: Float? = null

        val header = ByteArray(16)
        var offset = 0L
        val fileEnd = source.size

        while (offset + 8L <= fileEnd) {
            val box = readBoxHeader(source, offset, fileEnd, header) ?: break
            val payloadStart = offset + box.headerSize
            val payloadSize = box.end - payloadStart

            when (box.type) {
                TYPE_MOOV -> {
                    var childOffset = payloadStart
                    while (childOffset + 8L <= box.end) {
                        val child = readBoxHeader(source, childOffset, box.end, header) ?: break
                        val childPayloadStart = childOffset + child.headerSize
                        val childPayloadSize = child.end - childPayloadStart

                        when (child.type) {
                            TYPE_META -> {
                                if (childPayloadSize in 12L..MAX_META_BOX_BYTES.toLong()) {
                                    source.readBytes(childPayloadStart, childPayloadSize.toInt())?.let {
                                        mdtaEntries.addAll(parseMetaBox(it))
                                    }
                                }
                            }

                            TYPE_MVHD -> {
                                if (childPayloadSize in 20L..MAX_LEAF_BYTES.toLong()) {
                                    source.readBytes(childPayloadStart, childPayloadSize.toInt())?.let {
                                        parseMvhd(it)?.let { (created, modified) ->
                                            creationSec = created
                                            modificationSec = modified
                                        }
                                    }
                                }
                            }

                            TYPE_UDTA -> {
                                if (childPayloadSize in 8L..MAX_META_BOX_BYTES.toLong()) {
                                    source.readBytes(childPayloadStart, childPayloadSize.toInt())?.let {
                                        val udta = parseUdtaBox(it)
                                        if (locationLat == null && udta.location != null) {
                                            locationLat = udta.location.first
                                            locationLon = udta.location.second
                                        }
                                        mdtaEntries.addAll(udta.mdtaEntries)
                                    }
                                }
                            }

                            TYPE_UUID -> {
                                if (moovXmpData == null && childPayloadSize in 17L..(16L + MAX_XMP_BYTES)) {
                                    source.readBytes(childPayloadStart, childPayloadSize.toInt())?.let {
                                        moovXmpData = extractSafeXmp(it)
                                    }
                                }
                            }
                        }

                        childOffset = child.end
                    }
                }

                TYPE_UUID -> {
                    if (xmpData == null && payloadSize in 17L..(16L + MAX_XMP_BYTES)) {
                        source.readBytes(payloadStart, payloadSize.toInt())?.let {
                            xmpData = extractSafeXmp(it)
                        }
                    }
                }
            }

            offset = box.end
        }

        return ExtraMp4Metadata(
            mdtaEntries = mdtaEntries.distinctBy { it.key }.take(MAX_MDTA_ENTRIES),
            xmpData = xmpData ?: moovXmpData,
            creationTimestampSeconds = creationSec,
            modificationTimestampSeconds = modificationSec,
            locationLatitude = locationLat,
            locationLongitude = locationLon
        )
    }

    private fun parseMetaBox(payload: ByteArray): List<MdtaEntry> {
        // ISO BMFF `meta` is a FullBox (4-byte version+flags); QuickTime `meta` omits it.
        // Try both offsets without assuming `hdlr` is the first child box (e.g., `free` may precede it).
        val quickTimeResult = parseMetaChildren(payload, start = 0)
        if (quickTimeResult.isNotEmpty()) return quickTimeResult
        return parseMetaChildren(payload, start = 4)
    }

    private fun parseMetaChildren(payload: ByteArray, start: Int): List<MdtaEntry> {
        if (start >= payload.size) return emptyList()
        var isMdtaHandler = false
        var keysSlice: Pair<Int, Int>? = null
        var ilstSlice: Pair<Int, Int>? = null

        var offset = start
        while (offset + 8 <= payload.size) {
            val box = readInMemoryBox(payload, offset, payload.size) ?: return emptyList()
            when (box.type) {
                TYPE_HDLR -> {
                    // hdlr FullBox: version/flags (4) + pre_defined (4) + handler_type (4)
                    if (box.payloadEnd - box.payloadStart >= 12) {
                        isMdtaHandler = readIntBE(payload, box.payloadStart + 8) == TYPE_MDTA
                    }
                }

                TYPE_KEYS -> keysSlice = box.payloadStart to box.payloadEnd
                TYPE_ILST -> ilstSlice = box.payloadStart to box.payloadEnd
            }
            offset = box.end
        }

        if (!isMdtaHandler || keysSlice == null || ilstSlice == null) return emptyList()

        val keys = parseKeysBox(payload, keysSlice.first, keysSlice.second)
        if (keys.isEmpty()) return emptyList()

        return parseIlstBox(payload, ilstSlice.first, ilstSlice.second, keys)
    }

    private fun parseKeysBox(payload: ByteArray, start: Int, end: Int): List<String> {
        // FullBox header (4) + entry_count (4)
        if (end - start < 8) return emptyList()
        val entryCount = readIntBE(payload, start + 4)
        if (entryCount <= 0 || entryCount > MAX_MDTA_ENTRIES) return emptyList()

        val keys = ArrayList<String>(entryCount)
        var offset = start + 8
        var count = 0
        while (count < entryCount) {
            if (offset + 8 > end) return emptyList()
            val keySize = readIntBE(payload, offset)
            if (keySize < 8 || offset.toLong() + keySize > end) return emptyList()
            val nameStart = offset + 8
            val nameLen = keySize - 8
            val key = String(payload, nameStart, nameLen, StandardCharsets.UTF_8)
            keys.add(key)
            offset += keySize
            count++
        }
        return keys
    }

    private fun parseIlstBox(
        payload: ByteArray,
        start: Int,
        end: Int,
        keys: List<String>
    ): List<MdtaEntry> {
        val entries = mutableListOf<MdtaEntry>()
        var offset = start
        while (offset + 8 <= end && entries.size < MAX_MDTA_ENTRIES) {
            val itemBox = readInMemoryBox(payload, offset, end) ?: break
            val keyIndex = itemBox.type - 1 // 1-based index into `keys`
            if (keyIndex in keys.indices) {
                val key = keys[keyIndex]
                var inner = itemBox.payloadStart
                while (inner + 8 <= itemBox.payloadEnd) {
                    val dataBox = readInMemoryBox(payload, inner, itemBox.payloadEnd) ?: break
                    if (dataBox.type == TYPE_DATA && dataBox.payloadEnd - dataBox.payloadStart >= 8) {
                        val rawType = readIntBE(payload, dataBox.payloadStart)
                        val normalizedType = rawType and 0x00FF_FFFF
                        val locale = readIntBE(payload, dataBox.payloadStart + 4)
                        val valueStart = dataBox.payloadStart + 8
                        val valueSize = dataBox.payloadEnd - valueStart

                        val isSupported = when (normalizedType) {
                            TYPE_INDICATOR_STRING -> valueSize >= 0
                            TYPE_INDICATOR_FLOAT32 -> valueSize == 4
                            else -> false
                        }
                        if (isSupported && shouldCopyMdtaKey(key)) {
                            entries.add(
                                MdtaEntry(
                                    key = key,
                                    value = payload.copyOfRange(valueStart, dataBox.payloadEnd),
                                    localeIndicator = locale,
                                    typeIndicator = normalizedType
                                )
                            )
                        }
                        break
                    }
                    inner = dataBox.end
                }
            }
            offset = itemBox.end
        }
        return entries
    }

    private fun parseMvhd(payload: ByteArray): Pair<Long, Long>? {
        if (payload.isEmpty()) return null
        val version = payload[0].toInt() and 0xFF
        val (created, modified) = when (version) {
            0 -> {
                if (payload.size < 12) return null
                readUInt32BE(payload, 4) to readUInt32BE(payload, 8)
            }

            1 -> {
                if (payload.size < 20) return null
                readInt64BE(payload, 4) to readInt64BE(payload, 12)
            }

            else -> return null
        }
        if (created <= 0L || created > UNSIGNED_INT_MAX_VALUE) return null
        val validModified = modified.takeIf { it in 1L..UNSIGNED_INT_MAX_VALUE } ?: created
        return created to validModified
    }

    private data class UdtaResult(
        val location: Pair<Float, Float>?,
        val mdtaEntries: List<MdtaEntry>
    )

    private fun parseUdtaBox(payload: ByteArray): UdtaResult {
        var location: Pair<Float, Float>? = null
        val mdtaEntries = mutableListOf<MdtaEntry>()
        var offset = 0
        while (offset + 8 <= payload.size) {
            val box = readInMemoryBox(payload, offset, payload.size) ?: break
            when (box.type) {
                TYPE_XYZ -> {
                    if (location == null && box.payloadEnd - box.payloadStart >= 4) {
                        val textLen = ((payload[box.payloadStart].toInt() and 0xFF) shl 8) or
                            (payload[box.payloadStart + 1].toInt() and 0xFF)
                        val textStart = box.payloadStart + 4
                        val textEnd = (textStart + textLen).coerceAtMost(box.payloadEnd)
                        if (textLen > 0 && textEnd > textStart) {
                            val text = String(payload, textStart, textEnd - textStart, StandardCharsets.UTF_8)
                            location = parseIso6709Location(text)
                        }
                    }
                }

                TYPE_META -> {
                    val metaSize = box.payloadEnd - box.payloadStart
                    if (metaSize in 12..MAX_META_BOX_BYTES) {
                        mdtaEntries.addAll(parseMetaBox(payload.copyOfRange(box.payloadStart, box.payloadEnd)))
                    }
                }
            }
            offset = box.end
        }
        return UdtaResult(location = location, mdtaEntries = mdtaEntries)
    }

    private fun extractSafeXmp(uuidPayload: ByteArray): ByteArray? {
        if (uuidPayload.size <= XMP_UUID.size) return null
        for (i in XMP_UUID.indices) {
            if (uuidPayload[i] != XMP_UUID[i]) return null
        }
        val xmpBytes = uuidPayload.copyOfRange(XMP_UUID.size, uuidPayload.size)
        if (xmpBytes.isEmpty()) return null
        // Skip Motion Photo XMP packets whose byte offsets reference trailing JPEG data not present after re-encode.
        val text = String(xmpBytes, StandardCharsets.UTF_8)
        if (text.contains("MicroVideoOffset", ignoreCase = true) ||
            text.contains("Container:Directory", ignoreCase = true)
        ) {
            return null
        }
        return xmpBytes
    }

    private data class BoxHeader(
        val type: Int,
        val headerSize: Long,
        val end: Long
    )

    private data class InMemoryBox(
        val type: Int,
        val payloadStart: Int,
        val payloadEnd: Int,
        val end: Int
    )

    private fun readBoxHeader(
        source: ByteSource,
        offset: Long,
        parentEnd: Long,
        scratch: ByteArray
    ): BoxHeader? {
        if (offset + 8L > parentEnd) return null
        if (!source.readInto(offset, scratch, 8)) return null
        val size32 = readUInt32BE(scratch, 0)
        val type = readIntBE(scratch, 4)
        val (boxSize, headerSize) = when (size32) {
            0L -> (parentEnd - offset) to 8L
            1L -> {
                if (offset + 16L > parentEnd) return null
                if (!source.readInto(offset + 8L, scratch, 8)) return null
                val largeSize = readInt64BE(scratch, 0)
                if (largeSize < 16L) return null
                largeSize to 16L
            }

            else -> {
                if (size32 < 8L) return null
                size32 to 8L
            }
        }
        val end = offset + boxSize
        if (end <= offset + headerSize - 1L || end > parentEnd) return null
        return BoxHeader(type = type, headerSize = headerSize, end = end)
    }

    private fun readInMemoryBox(payload: ByteArray, offset: Int, limit: Int): InMemoryBox? {
        if (offset + 8 > limit) return null
        val size32 = readUInt32BE(payload, offset)
        val type = readIntBE(payload, offset + 4)
        val (boxSize, headerSize) = when (size32) {
            0L -> (limit - offset).toLong() to 8
            1L -> {
                if (offset + 16 > limit) return null
                val largeSize = readInt64BE(payload, offset + 8)
                if (largeSize < 16L) return null
                largeSize to 16
            }

            else -> {
                if (size32 < 8L) return null
                size32 to 8
            }
        }
        val endLong = offset.toLong() + boxSize
        if (endLong > limit || endLong < offset.toLong() + headerSize) return null
        val end = endLong.toInt()
        return InMemoryBox(type = type, payloadStart = offset + headerSize, payloadEnd = end, end = end)
    }

    private fun readIntBE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun readUInt32BE(bytes: ByteArray, offset: Int): Long =
        readIntBE(bytes, offset).toLong() and 0xFFFF_FFFFL

    private fun readInt64BE(bytes: ByteArray, offset: Int): Long =
        ByteBuffer.wrap(bytes, offset, 8).order(ByteOrder.BIG_ENDIAN).long

    private fun fourCc(code: String): Int =
        ((code[0].code and 0xFF) shl 24) or
            ((code[1].code and 0xFF) shl 16) or
            ((code[2].code and 0xFF) shl 8) or
            (code[3].code and 0xFF)

    internal interface ByteSource {
        val size: Long
        fun readInto(offset: Long, dest: ByteArray, length: Int): Boolean
        fun readBytes(offset: Long, length: Int): ByteArray?
    }

    private class FileChannelByteSource(
        private val channel: FileChannel,
        override val size: Long
    ) : ByteSource {
        override fun readInto(offset: Long, dest: ByteArray, length: Int): Boolean {
            if (offset < 0L || length < 0 || offset + length > size) return false
            val buffer = ByteBuffer.wrap(dest, 0, length)
            var pos = offset
            while (buffer.hasRemaining()) {
                val read = channel.read(buffer, pos)
                if (read <= 0) return false
                pos += read
            }
            return true
        }

        override fun readBytes(offset: Long, length: Int): ByteArray? {
            if (length < 0) return null
            val dest = ByteArray(length)
            return if (readInto(offset, dest, length)) dest else null
        }
    }

    private class ByteArrayByteSource(private val data: ByteArray) : ByteSource {
        override val size: Long get() = data.size.toLong()

        override fun readInto(offset: Long, dest: ByteArray, length: Int): Boolean {
            if (offset < 0L || length < 0 || offset + length > size) return false
            System.arraycopy(data, offset.toInt(), dest, 0, length)
            return true
        }

        override fun readBytes(offset: Long, length: Int): ByteArray? {
            if (offset < 0L || length < 0 || offset + length > size) return null
            return data.copyOfRange(offset.toInt(), (offset + length).toInt())
        }
    }
}
