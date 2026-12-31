package com.personal.flacdriveplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.IOException

@OptIn(UnstableApi::class)
class WavpackExtractor : Extractor {
    private var output: ExtractorOutput? = null
    private var trackOutput: TrackOutput? = null
    private var handle: Long = 0L
    private var bytesPerSample: Int = 2
    private var channels: Int = 2
    private var sampleRate: Int = 44100
    private var totalBytesSent: Long = 0L
    private var initializedDecoder = false
    private val pcmBuffer = ByteArray(4096 * 8)

    override fun sniff(input: ExtractorInput): Boolean {
        val header = ByteArray(10)
        return try {
            input.resetPeekPosition()
            input.peekFully(header, 0, 4)

            if (header[0] == 'w'.code.toByte() &&
                header[1] == 'v'.code.toByte() &&
                header[2] == 'p'.code.toByte() &&
                header[3] == 'k'.code.toByte()
            ) {
                return true
            }

            if (header[0] == 'I'.code.toByte() &&
                header[1] == 'D'.code.toByte() &&
                header[2] == '3'.code.toByte()
            ) {
                input.resetPeekPosition()
                input.peekFully(header, 0, 10)
                val tagSize = ((header[6].toInt() and 0x7f) shl 21) or
                    ((header[7].toInt() and 0x7f) shl 14) or
                    ((header[8].toInt() and 0x7f) shl 7) or
                    (header[9].toInt() and 0x7f)
                val hasFooter = (header[5].toInt() and 0x10) != 0
                val skipTotal = tagSize + if (hasFooter) 10 else 0

                if (skipTotal > 0) {
                    input.advancePeekPosition(skipTotal)
                }
                val magic = ByteArray(4)
                input.peekFully(magic, 0, 4)
                return magic[0] == 'w'.code.toByte() &&
                    magic[1] == 'v'.code.toByte() &&
                    magic[2] == 'p'.code.toByte() &&
                    magic[3] == 'k'.code.toByte()
            }

            false
        } catch (_: Exception) {
            false
        } finally {
            try {
                input.resetPeekPosition()
            } catch (_: Exception) {
            }
        }
    }

    override fun init(output: ExtractorOutput) {
        this.output = output
        this.trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
        output.seekMap(SeekMap.Unseekable(C.TIME_UNSET))
        output.endTracks()
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val track = trackOutput ?: return Extractor.RESULT_END_OF_INPUT

        if (!initializedDecoder) {
            skipId3v2Tag(input)

            val bridge = WavpackNative.Reader { buffer, length ->
                try {
                    input.read(buffer, 0, length)
                } catch (_: Exception) {
                    READ_ERROR
                }
            }
            val h = WavpackNative.openStream(bridge)
            if (h == 0L) throw IOException("Не удалось открыть поток WavPack")
            val fmt = WavpackNative.getFormat(h) ?: run {
                WavpackNative.close(h)
                throw IOException("Не удалось прочитать формат WavPack")
            }

            handle = h
            sampleRate = fmt[0]
            channels = fmt[1]
            bytesPerSample = fmt[2]

            val pcmEncoding = when (bytesPerSample) {
                2 -> C.ENCODING_PCM_16BIT
                3 -> C.ENCODING_PCM_24BIT
                else -> C.ENCODING_PCM_32BIT
            }

            val format = Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setSampleRate(sampleRate)
                .setChannelCount(channels)
                .setPcmEncoding(pcmEncoding)
                .build()

            track.format(format)
            initializedDecoder = true
        }

        val bytesRead = WavpackNative.readPcm(handle, pcmBuffer)
        if (bytesRead == READ_ERROR) throw IOException("Сбой чтения потока WavPack")
        if (bytesRead <= 0) {
            return Extractor.RESULT_END_OF_INPUT
        }

        val frameBytes = (channels * bytesPerSample).coerceAtLeast(1)
        val timeUs = (totalBytesSent * 1_000_000L) / (sampleRate.coerceAtLeast(1).toLong() * frameBytes)

        track.sampleData(ParsableByteArray(pcmBuffer, bytesRead), bytesRead)
        track.sampleMetadata(timeUs, C.BUFFER_FLAG_KEY_FRAME, bytesRead, 0, null)
        totalBytesSent += bytesRead
        return Extractor.RESULT_CONTINUE
    }

    // libwavpack не пропускает ID3v2 сам, а sniff уже проверил, что за тегом идёт wvpk.
    private fun skipId3v2Tag(input: ExtractorInput) {
        val header = ByteArray(10)
        input.resetPeekPosition()
        input.peekFully(header, 0, 10)
        if (header[0] == 'I'.code.toByte() &&
            header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte()
        ) {
            val tagSize = ((header[6].toInt() and 0x7f) shl 21) or
                ((header[7].toInt() and 0x7f) shl 14) or
                ((header[8].toInt() and 0x7f) shl 7) or
                (header[9].toInt() and 0x7f)
            val hasFooter = (header[5].toInt() and 0x10) != 0
            input.resetPeekPosition()
            input.skipFully(10 + tagSize + if (hasFooter) 10 else 0)
        } else {
            input.resetPeekPosition()
        }
    }

    override fun seek(position: Long, uniqueId: Long) {
        // Перемотка не реализуется
    }

    override fun release() {
        if (handle != 0L) {
            WavpackNative.close(handle)
            handle = 0L
        }
        initializedDecoder = false
        totalBytesSent = 0L
        trackOutput = null
        output = null
    }

    companion object {
        private const val READ_ERROR = -2
    }
}
