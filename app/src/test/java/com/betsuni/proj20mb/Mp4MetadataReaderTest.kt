package com.betsuni.proj20mb

import com.betsuni.proj20mb.media.Mp4MetadataReader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class Mp4MetadataReaderTest {

    private val xmpUuid = byteArrayOf(
        0xBE.toByte(), 0x7A.toByte(), 0xCF.toByte(), 0xCB.toByte(),
        0x97.toByte(), 0xA9.toByte(), 0x42.toByte(), 0xE8.toByte(),
        0x9C.toByte(), 0x71.toByte(), 0x99.toByte(), 0x94.toByte(),
        0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte()
    )

    @Test
    fun parsesIsoMetaMvhdLocationAndFiltersEncoderBitrateKeys() {
        val creationMp4Sec = Mp4MetadataReader.MP4_EPOCH_OFFSET_SECONDS + 1_700_000_000L
        val entries = listOf(
            "com.apple.quicktime.make" to stringData("Google"),
            "com.apple.quicktime.model" to stringData("Pixel 9"),
            "com.android.capture.fps" to floatData(60f),
            "com.apple.quicktime.software" to stringData("Android 16"),
            "encoder" to stringData("Lavc60"),
            "avg_bitrate" to stringData("24000000"),
            "auxiliary.tracks.offset" to stringData("12345"),
            "unsupported.int" to int32Data(42)
        )
        val xmpBytes = "<x:xmpmeta><dc:title>Clip</dc:title></x:xmpmeta>".toByteArray(StandardCharsets.UTF_8)

        val mp4 = concat(
            box("ftyp", "isom".toByteArray(StandardCharsets.ISO_8859_1)),
            box(
                "moov",
                concat(
                    mvhdV0(creationMp4Sec, creationMp4Sec + 10L),
                    udtaWithXyz("+37.7749-122.4194/"),
                    metaBox(entries, fullBoxHeader = true)
                )
            ),
            box("mdat", ByteArray(64)),
            box("uuid", xmpUuid + xmpBytes)
        )

        val result = Mp4MetadataReader.read(mp4)

        assertEquals(creationMp4Sec, result.creationTimestampSeconds)
        assertEquals(1_700_000_000_000L, result.creationTimeMs)
        assertEquals(37.7749f, result.locationLatitude ?: 0f, 0.0001f)
        assertEquals(-122.4194f, result.locationLongitude ?: 0f, 0.0001f)

        val keys = result.mdtaEntries.map { it.key }
        assertEquals(
            listOf(
                "com.apple.quicktime.make",
                "com.apple.quicktime.model",
                "com.android.capture.fps"
            ),
            keys
        )
        assertEquals("Google", String(result.mdtaEntries[0].value, StandardCharsets.UTF_8))
        assertEquals(Mp4MetadataReader.TYPE_INDICATOR_FLOAT32, result.mdtaEntries[2].typeIndicator)
        assertArrayEquals(xmpBytes, result.xmpData)
    }

    @Test
    fun parsesQuickTimeMetaWithoutFullBoxHeader() {
        val mp4 = box(
            "moov",
            metaBox(
                listOf("com.android.version" to stringData("16")),
                fullBoxHeader = false
            )
        )

        val result = Mp4MetadataReader.read(mp4)
        assertEquals(1, result.mdtaEntries.size)
        assertEquals("com.android.version", result.mdtaEntries[0].key)
        assertEquals("16", String(result.mdtaEntries[0].value, StandardCharsets.UTF_8))
    }

    @Test
    fun parsesMetaInsideUdtaAndHandlesFreeBoxBeforeHdlr() {
        val entries = listOf(
            "com.android.manufacturer" to stringData("Samsung"),
            "com.android.model" to stringData("SM-S928B")
        )
        val innerMeta = metaBox(entries, fullBoxHeader = true, leadingFree = true)
        val mp4 = box("moov", box("udta", innerMeta))

        val result = Mp4MetadataReader.read(mp4)
        assertEquals(
            listOf("com.android.manufacturer", "com.android.model"),
            result.mdtaEntries.map { it.key }
        )
        assertEquals("Samsung", String(result.mdtaEntries[0].value, StandardCharsets.UTF_8))
        assertEquals("SM-S928B", String(result.mdtaEntries[1].value, StandardCharsets.UTF_8))
    }

    @Test
    fun parsesMvhdV1Timestamps() {
        val created = Mp4MetadataReader.MP4_EPOCH_OFFSET_SECONDS + 1_710_000_000L
        val mp4 = box("moov", mvhdV1(created, created))

        val result = Mp4MetadataReader.read(mp4)
        assertEquals(created, result.creationTimestampSeconds)
        assertEquals(1_710_000_000_000L, result.creationTimeMs)
    }

    @Test
    fun skipsMotionPhotoXmpWithTrailingOffsets() {
        val xmp = """<x:xmpmeta GCamera:MicroVideoOffset="123456" />""".toByteArray(StandardCharsets.UTF_8)
        val mp4 = concat(
            box("moov", ByteArray(0)),
            box("uuid", xmpUuid + xmp)
        )

        val result = Mp4MetadataReader.read(mp4)
        assertNull(result.xmpData)
    }

    @Test
    fun filtersCaptureFpsOnlyWhenTargetFrameRateDiffers() {
        assertTrue(Mp4MetadataReader.shouldCopyMdtaKey("com.android.capture.fps", 60f, 60))
        assertFalse(Mp4MetadataReader.shouldCopyMdtaKey("com.android.capture.fps", 60f, 30))
        assertFalse(Mp4MetadataReader.shouldCopyMdtaKey("com.android.capture.fps", 120f, 60))
        assertFalse(Mp4MetadataReader.shouldCopyMdtaKey("encoder", 30f, 30))
        assertFalse(Mp4MetadataReader.shouldCopyMdtaKey("com.example.video_bitrate", 30f, 30))
        assertFalse(Mp4MetadataReader.shouldCopyMdtaKey("com.apple.quicktime.software", 30f, 30))
        assertFalse(Mp4MetadataReader.shouldCopyMdtaKey("auxiliary.tracks.map", 30f, 30))
        assertTrue(Mp4MetadataReader.shouldCopyMdtaKey("com.apple.quicktime.make", 60f, 30))
        assertNotNull(Mp4MetadataReader.parseIso6709Location("+51.5074-000.1278+012.0/"))
    }

    private data class DataPayload(val typeIndicator: Int, val value: ByteArray)

    private fun stringData(text: String) =
        DataPayload(Mp4MetadataReader.TYPE_INDICATOR_STRING, text.toByteArray(StandardCharsets.UTF_8))

    private fun floatData(value: Float): DataPayload {
        val buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putFloat(value)
        return DataPayload(Mp4MetadataReader.TYPE_INDICATOR_FLOAT32, buf.array())
    }

    private fun int32Data(value: Int): DataPayload {
        val buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value)
        return DataPayload(67, buf.array())
    }

    private fun metaBox(
        entries: List<Pair<String, DataPayload>>,
        fullBoxHeader: Boolean,
        leadingFree: Boolean = false
    ): ByteArray {
        val hdlr = box(
            "hdlr",
            concat(
                ByteArray(8), // version/flags + pre_defined
                "mdta".toByteArray(StandardCharsets.ISO_8859_1),
                ByteArray(12)
            )
        )

        val keysOut = ByteArrayOutputStream()
        keysOut.write(ByteArray(4)) // version/flags
        keysOut.write(intBE(entries.size))
        entries.forEach { (key, _) ->
            keysOut.write(box("mdta", key.toByteArray(StandardCharsets.UTF_8)))
        }
        val keysBox = box("keys", keysOut.toByteArray())

        val ilstOut = ByteArrayOutputStream()
        entries.forEachIndexed { idx, (_, data) ->
            val dataPayload = concat(intBE(data.typeIndicator), intBE(0), data.value)
            val dataBox = box("data", dataPayload)
            ilstOut.write(intBE(8 + dataBox.size))
            ilstOut.write(intBE(idx + 1)) // 1-based key index
            ilstOut.write(dataBox)
        }
        val ilstBox = box("ilst", ilstOut.toByteArray())

        val children = if (leadingFree) {
            concat(box("free", ByteArray(8)), hdlr, keysBox, ilstBox)
        } else {
            concat(hdlr, keysBox, ilstBox)
        }
        return box("meta", if (fullBoxHeader) concat(ByteArray(4), children) else children)
    }

    private fun mvhdV0(createdSec: Long, modifiedSec: Long): ByteArray {
        val buf = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(0) // version 0 + flags
        buf.putInt(createdSec.toInt())
        buf.putInt(modifiedSec.toInt())
        buf.putInt(1000) // timescale
        buf.putInt(5000) // duration
        return box("mvhd", buf.array())
    }

    private fun mvhdV1(createdSec: Long, modifiedSec: Long): ByteArray {
        val buf = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(0x01000000) // version 1 + flags
        buf.putLong(createdSec)
        buf.putLong(modifiedSec)
        buf.putInt(1000) // timescale
        buf.putLong(5000L) // duration
        return box("mvhd", buf.array())
    }

    private fun udtaWithXyz(iso6709: String): ByteArray {
        val textBytes = iso6709.toByteArray(StandardCharsets.UTF_8)
        val payload = ByteBuffer.allocate(4 + textBytes.size).order(ByteOrder.BIG_ENDIAN)
            .putShort(textBytes.size.toShort())
            .putShort(0x15C7) // eng
            .put(textBytes)
            .array()
        val xyzType = byteArrayOf(0xA9.toByte(), 'x'.code.toByte(), 'y'.code.toByte(), 'z'.code.toByte())
        val xyzBox = concat(intBE(8 + payload.size), xyzType, payload)
        return box("udta", xyzBox)
    }

    private fun box(type: String, payload: ByteArray): ByteArray =
        concat(intBE(8 + payload.size), type.toByteArray(StandardCharsets.ISO_8859_1), payload)

    private fun intBE(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()

    private fun concat(vararg arrays: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        arrays.forEach { out.write(it) }
        return out.toByteArray()
    }
}
