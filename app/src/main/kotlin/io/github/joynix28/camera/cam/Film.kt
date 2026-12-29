// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaCodecInfo
import android.media.MediaRecorder
import android.media.MicrophoneDirection
import android.os.Build
import android.view.Surface
import io.github.joynix28.camera.core.Mic
import java.io.File
import java.io.FileDescriptor

/** How a film is written. [fps]: images a second in the file; [capture]: images a second taken, when it is not the same. */
data class Tape(val w: Int, val h: Int, val fps: Int, val capture: Double? = null, val hevc: Boolean = true, val hdr: Boolean = false, val mic: Mic = Mic.STEREO) {
    /** Bits a second. Generous: a film is taken once. */
    val bits: Int get() {
        val points = w.toLong() * h; val base = when { points >= 7680L * 4320 -> 120.0; points >= 3840L * 2160 -> 50.0; points >= 1920L * 1080 -> 18.0; else -> 10.0 }
        val speed = when { fps >= 120 -> 2.2; fps >= 60 -> 1.5; else -> 1.0 }
        return (base * speed * (if (hevc) 1.0 else 1.4) * (if (hdr) 1.15 else 1.0) * 1_000_000).toInt().coerceAtMost(200_000_000)
    }
}

/** One recorder for one film. [input] outlives it: the camera keeps writing to the same surface from one film to the next. */
class Film(private val ctx: Context, first: Tape, private val input: Surface) {
    private var tape = first
    private var r: MediaRecorder? = null

    /** Not every encoder takes every size: the older format is tried before giving up. */
    private fun make(turn: Int, out: MediaRecorder.() -> Unit): MediaRecorder = try { attempt(turn, out) } catch (e: Exception) { if (!tape.hevc) throw e; tape = tape.copy(hevc = false, hdr = false); attempt(turn, out) }

    private fun attempt(turn: Int, out: MediaRecorder.() -> Unit): MediaRecorder {
        @Suppress("DEPRECATION") val m = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        val sound = tape.mic != Mic.NONE && tape.capture == null && ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        try {
            if (sound) m.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
            m.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            m.out()
            m.setVideoEncodingBitRate(tape.bits); m.setVideoFrameRate(tape.fps); m.setVideoSize(tape.w, tape.h)
            m.setVideoEncoder(if (tape.hevc) MediaRecorder.VideoEncoder.HEVC else MediaRecorder.VideoEncoder.H264)
            if (tape.hdr && tape.hevc) m.setVideoEncodingProfileLevel(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10, if (tape.fps > 30) MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel52 else MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel51)
            if (sound) { m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); m.setAudioEncodingBitRate(256_000); m.setAudioSamplingRate(48_000); m.setAudioChannels(2) }
            tape.capture?.let(m::setCaptureRate)
            // Turned towards whoever films, or towards what is filmed, on phones with several microphones.
            if (sound && tape.mic != Mic.STEREO) runCatching { m.setPreferredMicrophoneDirection(if (tape.mic == Mic.FRONT) MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER else MicrophoneDirection.MIC_DIRECTION_AWAY_FROM_USER) }
            m.setInputSurface(input); m.setOrientationHint(turn); m.prepare()
            return m
        } catch (e: Exception) { m.release(); throw e }
    }

    /** Tells the surface how large the pictures will be, before the camera is connected to it. */
    fun warm() { val f = File(ctx.cacheDir, "warm.mp4"); make(0) { setOutputFile(f) }.release(); f.delete() }

    fun begin(fd: FileDescriptor, turn: Int, trouble: () -> Unit) { r = make(turn) { setOutputFile(fd) }.apply { setOnErrorListener { _, _, _ -> trouble() }; setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) trouble() } } }
    fun start() { r?.start() }
    fun loud(): Float = runCatching { (r?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0f)
    fun pause() { r?.pause() }
    fun resume() { r?.resume() }
    /** @return false when nothing was filmed */
    fun stop(): Boolean { val m = r ?: return false; r = null; return try { m.stop(); true } catch (_: RuntimeException) { false } finally { m.release() } }
}
