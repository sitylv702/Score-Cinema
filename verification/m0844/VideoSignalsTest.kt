package com.niteowltv.player

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.Mp4Extractor
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Reads the actual MP4 track metadata. No codec, video surface or display is involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class VideoSignalsTest {
    @Test fun limitedRangeSdr() = verify("sdr-limited.mp4", MimeTypes.VIDEO_H264,
        C.COLOR_SPACE_BT709, C.COLOR_TRANSFER_SDR, C.COLOR_RANGE_LIMITED)

    @Test fun fullRangeSdr() = verify("sdr-full.mp4", MimeTypes.VIDEO_H264,
        C.COLOR_SPACE_BT709, C.COLOR_TRANSFER_SDR, C.COLOR_RANGE_FULL)

    @Test fun pqHdr10() = verify("hdr10.mp4", MimeTypes.VIDEO_H265,
        C.COLOR_SPACE_BT2020, C.COLOR_TRANSFER_ST2084, C.COLOR_RANGE_LIMITED)

    private fun verify(name: String, mime: String, space: Int, transfer: Int, range: Int) {
        val root = requireNotNull(System.getenv("V")) { "Set V to the m0844 verification directory" }
        val format = extract(File(root, "signals/$name").readBytes())
        val color = requireNotNull(format.colorInfo) { "$name has no extracted color information" }
        val version = MediaLibraryInfo::class.java.getField("VERSION").get(null)
        println("Media3 $version MP4 $name ${format.sampleMimeType} ${format.width}x${format.height} $color")
        assertEquals("$name codec", mime, format.sampleMimeType)
        assertEquals("$name width", 320, format.width)
        assertEquals("$name height", 180, format.height)
        assertEquals("$name color space", space, color.colorSpace)
        assertEquals("$name transfer", transfer, color.colorTransfer)
        assertEquals("$name range", range, color.colorRange)
    }

    private fun extract(bytes: ByteArray): Format {
        fun input(position: Long): DefaultExtractorInput {
            require(position in 0L..bytes.size.toLong())
            val offset = position.toInt()
            val stream = ByteArrayInputStream(bytes, offset, bytes.size - offset)
            val reader = DataReader { dst, start, count -> stream.read(dst, start, count) }
            return DefaultExtractorInput(reader, position, bytes.size.toLong())
        }

        val video = mutableMapOf<Int, Format>()
        val output = object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput =
                object : TrackOutput by DiscardingTrackOutput() {
                    override fun format(format: Format) {
                        if (type == C.TRACK_TYPE_VIDEO) video[id] = format
                    }
                }
            override fun endTracks() = Unit
            override fun seekMap(seekMap: SeekMap) = Unit
        }
        val extractor = Mp4Extractor()
        try {
            assertTrue("Unrecognized MP4", extractor.sniff(input(0L)))
            extractor.init(output)
            val seek = PositionHolder()
            var source = input(0L)
            // Bound the read loop in case a damaged fixture repeatedly requests the same seek.
            repeat(256) {
                when (extractor.read(source, seek)) {
                    Extractor.RESULT_SEEK -> source = input(seek.position)
                    Extractor.RESULT_END_OF_INPUT -> return video.values.single()
                    Extractor.RESULT_CONTINUE -> Unit
                    else -> error("Unexpected MP4 extractor result")
                }
            }
            error("MP4 extraction did not complete")
        } finally {
            extractor.release()
        }
    }
}
