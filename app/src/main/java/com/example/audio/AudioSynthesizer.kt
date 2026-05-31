package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.sin

class AudioSynthesizer {
  var isMuted: Boolean = false

  private val playScope = CoroutineScope(Dispatchers.Default)

  fun playJump() {
    if (isMuted) return
    playScope.launch {
      generateToneSweep(380.0, 720.0, 0.12)
    }
  }

  fun playLand() {
    if (isMuted) return
    playScope.launch {
      generateToneSweep(150.0, 100.0, 0.08)
    }
  }

  fun playStarCollect() {
    if (isMuted) return
    playScope.launch {
      generateToneSweep(600.0, 1100.0, 0.15)
    }
  }

  fun playPowerUpTrigger() {
    if (isMuted) return
    playScope.launch {
      generateToneSweep(400.0, 1600.0, 0.45)
    }
  }

  fun playDeath() {
    if (isMuted) return
    playScope.launch {
      generateDeathSound()
    }
  }

  private fun generateToneSweep(startFreq: Double, endFreq: Double, durationSec: Double) {
    val sampleRate = 22050
    val numSamples = (durationSec * sampleRate).toInt()
    val sample = FloatArray(numSamples)

    for (i in 0 until numSamples) {
      val t = i.toDouble() / sampleRate
      val progress = i.toDouble() / numSamples
      val freq = startFreq + (endFreq - startFreq) * progress
      val envelope = 1.0 - progress
      sample[i] = (sin(2.0 * Math.PI * freq * t) * envelope * 0.4).toFloat()
    }

    playPcm(sample, sampleRate)
  }

  private fun generateDeathSound() {
    val sampleRate = 22050
    val durationSec = 0.35
    val numSamples = (durationSec * sampleRate).toInt()
    val sample = FloatArray(numSamples)

    for (i in 0 until numSamples) {
      val t = i.toDouble() / sampleRate
      val progress = i.toDouble() / numSamples
      val freq = 130.0 - progress * 90.0
      val noise = sin(2.0 * Math.PI * freq * t)
      val envelope = (1.0 - progress) * (1.0 - progress)
      sample[i] = (noise * envelope * 0.5).toFloat()
    }

    playPcm(sample, sampleRate)
  }

  private fun playPcm(sample: FloatArray, sampleRate: Int) {
    var audioTrack: AudioTrack? = null
    try {
      val minBufferSize = AudioTrack.getMinBufferSize(
        sampleRate,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_FLOAT
      )
      val bufferSize = minBufferSize.coerceAtLeast(sample.size * 4)

      audioTrack = AudioTrack.Builder()
        .setAudioAttributes(
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        )
        .setAudioFormat(
          AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        )
        .setBufferSizeInBytes(bufferSize)
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()

      audioTrack.write(sample, 0, sample.size, AudioTrack.WRITE_BLOCKING)
      audioTrack.play()

      Thread.sleep((sample.size * 1000L / sampleRate) + 80L)
    } catch (e: Exception) {
      e.printStackTrace()
    } finally {
      try {
        audioTrack?.stop()
      } catch (ex: Exception) {
        // ignore
      }
      try {
        audioTrack?.release()
      } catch (ex: Exception) {
        // ignore
      }
    }
  }
}
