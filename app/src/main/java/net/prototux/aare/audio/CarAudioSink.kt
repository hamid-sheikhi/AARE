package net.prototux.aare.audio

import aap_protobuf.service.media.shared.message.AudioConfigurationOuterClass.AudioConfiguration
import aap_protobuf.service.media.sink.message.AudioStreamTypeOuterClass.AudioStreamType
import net.prototux.aare.aap.channels.AudioChannel

/**
 * What [CarAudioOut] needs of a car audio channel: the session's [AudioChannel] (through
 * [AudioChannelSink]), or a fake in tests. See AudioChannel for what each member means.
 */
interface CarAudioSink {
    val streamType: AudioStreamType
    val config: AudioConfiguration?
    /** The car's stream is open. */
    val started: Boolean
    /** The car's ack window has room for another message. */
    val hasRoom: Boolean
    fun startPlayback()
    fun stopPlayback()
    fun sendPcm(buf: ByteArray, offset: Int, length: Int, timestampUs: Long): Boolean

    // For the connection log.
    val ackless: Boolean
    val dropsOverflow: Boolean
    val underflows: Int
    val droppedChunks: Long
    val streamSent: Int
    val streamAcks: Int
    val maxUnacked: Int
    val maxAckGapMs: Long
}

/**
 * Soft-limited PCM16 (little-endian) audio boost applied to audio leaving AARE for the car head
 * unit. Applied inside [AudioChannelSink] so [CarAudioOut] and its fake-sink unit tests remain
 * byte-exact.
 */
object CarAudioBoost {
    /** Default boost for music/video (~+5.1 dB). Set to 1.0f to disable. */
    @Volatile var mediaGain: Float = 1.8f
    /** Default boost for navigation guidance (~+3.5 dB). Set to 1.0f to disable. */
    @Volatile var guidanceGain: Float = 1.5f

    private const val KNEE = 0.70f
    private const val HEAD = 1.0f - KNEE

    /** Applies [gain] in-place with a smooth soft-knee limiter to prevent digital clipping. */
    fun applyPcm16(buf: ByteArray, offset: Int, length: Int, gain: Float) {
        if (gain <= 1.001f || length < 2) return
        var i = maxOf(0, offset)
        val end = minOf(offset + length, buf.size) - 1
        while (i < end) {
            val lo = buf[i].toInt() and 0xff
            val hi = buf[i + 1].toInt() shl 8
            val sample = (lo or hi).toShort().toInt()
            if (sample != 0) {
                val scaled = (sample / 32768f) * gain
                val mag = if (scaled < 0f) -scaled else scaled
                val limited = if (mag <= KNEE) {
                    mag
                } else {
                    val over = mag - KNEE
                    KNEE + HEAD * (over / (HEAD + over))
                }
                val out = (if (scaled < 0f) -limited else limited) * 32767f
                val clamped = out.toInt().coerceIn(-32768, 32767)
                buf[i] = (clamped and 0xff).toByte()
                buf[i + 1] = ((clamped shr 8) and 0xff).toByte()
            }
            i += 2
        }
    }
}

/** [CarAudioSink] over a session's audio channel. */
class AudioChannelSink(private val channel: AudioChannel) : CarAudioSink {
    override val streamType get() = channel.streamType
    override val config get() = channel.config
    override val started get() = channel.started
    override val hasRoom get() = channel.hasRoom
    override fun startPlayback() = channel.startPlayback()
    override fun stopPlayback() = channel.stopPlayback()
    override fun sendPcm(buf: ByteArray, offset: Int, length: Int, timestampUs: Long): Boolean {
        val gain = if (channel.streamType == AudioStreamType.AUDIO_STREAM_GUIDANCE) {
            CarAudioBoost.guidanceGain
        } else {
            CarAudioBoost.mediaGain
        }
        CarAudioBoost.applyPcm16(buf, offset, length, gain)
        return channel.sendPcm(buf, offset, length, timestampUs)
    }
    override val ackless get() = channel.ackless
    override val dropsOverflow get() = channel.dropsOverflow
    override val underflows get() = channel.underflows
    override val droppedChunks get() = channel.droppedChunks
    override val streamSent get() = channel.streamSent
    override val streamAcks get() = channel.streamAcks
    override val maxUnacked get() = channel.maxUnacked
    override val maxAckGapMs get() = channel.maxAckGapMs
}
