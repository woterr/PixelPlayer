package com.theveloper.pixelplay.data.playback.haptics

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow
import timber.log.Timber

/** Plays [Beat]s on the vibration motor at the moment they are heard. */
@Singleton
class BeatHaptics @Inject constructor(@ApplicationContext context: Context) {
    private val vibrator: Vibrator? = vibratorOf(context)?.takeIf { it.hasVibrator() }
    private val effects: Effects? = vibrator?.let(::Effects)
    private val worker by lazy {
        Handler(HandlerThread("beat-haptics", Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }.looper)
    }

    @Volatile
    var isOn = false
        private set

    @Volatile
    private var strength = 1f

    fun set(on: Boolean, strength: Float) {
        this.strength = strength
        isOn = on && vibrator != null
    }

    /** One beat, to feel the strength that was just picked. */
    fun preview() {
        worker.post { play(Beat(0, Beat.Kind.KICK, 1f, 90)) }
    }

    /** [beat] comes from the audio thread, some time before the speaker gets there. */
    internal fun schedule(beat: Beat, clock: SinkClock) {
        val generation = clock.generation
        worker.post(object : Runnable {
            override fun run() {
                if (!isOn || clock.generation != generation) return
                val wait = clock.millisUntil(beat.timeUs)
                when {
                    // Paused. It is still ahead when the music goes on.
                    wait == null -> worker.postDelayed(this, 60)
                    wait - LEAD_MS > 4 -> worker.postDelayed(this, (wait - LEAD_MS).coerceAtMost(120))
                    // One that comes too late feels wrong; the next is better.
                    wait > -LATE_MS && clock.volume > 0.2f -> play(beat)
                }
            }
        })
    }

    private fun play(beat: Beat) {
        val target = vibrator ?: return
        val effect = effects?.of(beat, strength) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                target.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
            } else {
                @Suppress("DEPRECATION")
                target.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            }
        } catch (e: RuntimeException) {
            Timber.w(e, "The beat could not be played")
        }
    }

    /** Uses the best the motor offers: shaped vibrations, then ready-made ones, then plain buzzing. */
    private class Effects(private val vibrator: Vibrator) {
        private val canShape = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && vibrator.areEnvelopeEffectsSupported()
        private val hasTick = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)
        private val hasClick = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)
        private val hasLevels = vibrator.hasAmplitudeControl()

        fun of(beat: Beat, strength: Float): VibrationEffect {
            // Bent so that a soft beat is a light tap and only a hard one uses the whole motor.
            val power = ((0.15f + 0.85f * beat.strength.pow(1.6f)) * strength).coerceIn(0.04f, 1f)
            return when (beat.kind) {
                Beat.Kind.KICK -> kick(power, beat.lengthMs.coerceIn(20, 120))
                Beat.Kind.SNARE -> snare(power * 0.75f)
            }
        }

        /** A hit that sinks into a deep hum for as long as the bass lasts. */
        private fun kick(power: Float, length: Int): VibrationEffect = when {
            canShape && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA -> shape(
                0.45f,
                Point(power, 0.35f, 10),
                Point(power * 0.7f, 0.1f, length),
                Point(0f, 0f, 45),
            )
            hasLevels -> VibrationEffect.createWaveform(
                longArrayOf(18, length.toLong(), 22, 22),
                intArrayOf(level(power), level(power * 0.65f), level(power * 0.35f), level(power * 0.15f)),
                -1,
            )
            else -> VibrationEffect.createOneShot(25L + length / 2, VibrationEffect.DEFAULT_AMPLITUDE)
        }

        /** Short and crisp, to tell it from a kick. */
        private fun snare(power: Float): VibrationEffect = when {
            hasClick -> VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, power).compose()
            hasTick -> VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, power).compose()
            hasLevels -> VibrationEffect.createOneShot(12, level(power))
            else -> VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)
        }

        private class Point(val intensity: Float, val sharpness: Float, val ms: Int)

        @RequiresApi(Build.VERSION_CODES.BAKLAVA)
        private fun shape(sharpness: Float, vararg points: Point): VibrationEffect {
            val limits = vibrator.envelopeEffectInfo
            val shortest = limits.minControlPointDurationMillis
            val longest = limits.maxControlPointDurationMillis.coerceAtLeast(shortest)
            return VibrationEffect.BasicEnvelopeBuilder().setInitialSharpness(sharpness).apply {
                for (point in points) addControlPoint(point.intensity, point.sharpness, point.ms.toLong().coerceIn(shortest, longest))
            }.build()
        }

        private fun level(power: Float) = (power * 255).toInt().coerceIn(1, 255)
    }

    companion object {
        /** From the call until the motor is felt. */
        private const val LEAD_MS = 25L
        private const val LATE_MS = 60L

        fun isSupported(context: Context): Boolean = vibratorOf(context)?.hasVibrator() == true

        private fun vibratorOf(context: Context): Vibrator? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
    }
}
