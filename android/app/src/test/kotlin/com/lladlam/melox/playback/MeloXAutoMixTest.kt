package com.lladlam.melox.playback

import androidx.media3.common.Player
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeloXAutoMixTest {
    @Test
    fun periodicOnsetsProduceConfidentTempo() {
        val frameRate = 21.533203125
        val signal = List(640) { index ->
            when (index % 11) {
                0 -> 1.0
                1, 10 -> 0.45
                else -> 0.03
            }
        }

        val (bpm, confidence) = MeloXAutoMixAudioAnalyzer.estimateTempoSignal(signal, frameRate)

        assertTrue(bpm in 110.0..125.0)
        assertTrue("confidence=$confidence", confidence > .42)
    }

    @Test
    fun nonPeriodicActivityDoesNotGainConfidenceFromDensityAlone() {
        val frameRate = 21.533203125
        var state = 0x12345678
        val signal = List(640) {
            state = state * 1103515245 + 12345
            ((state ushr 8) and 0xffff) / 65535.0
        }

        val (_, confidence) = MeloXAutoMixAudioAnalyzer.estimateTempoSignal(signal, frameRate)

        assertTrue("confidence=$confidence", confidence < .42)
    }

    @Test
    fun transportCommandsHaveDistinctTransitionBehavior() {
        assertEquals(
            MeloXAutoMixTransportAction.PauseAndCancel,
            transportAction(Player.COMMAND_PLAY_PAUSE),
        )
        assertEquals(
            MeloXAutoMixTransportAction.CancelThenAllow,
            transportAction(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM),
        )
        assertEquals(
            MeloXAutoMixTransportAction.CancelThenAllow,
            transportAction(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM),
        )
        assertEquals(
            MeloXAutoMixTransportAction.ContinueOnIncoming,
            transportAction(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM),
        )
    }

    @Test
    fun nextBeforeTransitionStartsCancelsPreparedDeckAndUsesNormalSkip() {
        assertEquals(
            MeloXAutoMixTransportAction.CancelThenAllow,
            MeloXAutoMixTransportPolicy.action(
                command = Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                hasPreparedMix = true,
                transitionStarted = false,
                playWhenReady = true,
            ),
        )
    }

    private fun transportAction(command: Int) = MeloXAutoMixTransportPolicy.action(
        command = command,
        hasPreparedMix = true,
        transitionStarted = true,
        playWhenReady = true,
    )

    @Test
    fun equalPowerEnvelopeKeepsMidpointPowerConstant() {
        val gains = MeloXAutoMixEnvelope.gains(.5, MeloXAutoMixFadeCurve.EqualPower)
        assertEquals((sqrt(.5)).toFloat(), gains.outgoing, .001f)
        assertEquals((sqrt(.5)).toFloat(), gains.incoming, .001f)
    }

    @Test
    fun fallbackCrossfadeHonorsTailCut() {
        val plan = MeloXAutoMixPlanner.plan(
            settings = MeloXAutoMixSettings(
                fallback = MeloXAutoMixFallback.Crossfade,
                fixedDurationMs = 8_000L,
                tailCutBars = 4,
            ),
            outgoingRemainingMs = 20_000L,
        )
        assertEquals(8_000L, plan.durationMs)
        assertEquals(8_000L, plan.outgoingEndOffsetMs)
    }

    @Test
    fun fixedCrossfadeStartsAtRequestedRemainingTime() {
        val plan = MeloXAutoMixPlanner.plan(
            settings = MeloXAutoMixSettings(mode = MeloXAutoMixMode.Fixed, fixedDurationMs = 8_000L),
            outgoingRemainingMs = 7_980L,
        )
        assertEquals(7_980L, plan.durationMs)
        assertTrue(7_980L <= plan.durationMs + plan.outgoingEndOffsetMs)
    }

    @Test
    fun smartScorerProducesPhraseAlignedBoundedPlan() {
        val outgoing = analysis(durationMs = 180_000L, bpm = 120.0, rising = false)
        val incoming = analysis(durationMs = 180_000L, bpm = 122.0, rising = true)
        val plan = MeloXAutoMixTransitionScorer.plan(MeloXAutoMixSettings(), outgoing, incoming)

        requireNotNull(plan)
        assertTrue(plan.usedSmartAnalysis)
        assertTrue(plan.durationMs in 3_000L..32_000L)
        assertTrue(plan.outgoingStartMs > 90_000L)
        assertTrue(plan.incomingStartMs in 0L..45_000L)
        assertTrue(plan.outgoingStartRate in .90f..1.10f)
        assertEquals(120f / 122, plan.incomingStartRate, .0001f)
        assertEquals(122f / 120, plan.outgoingEndRate, .0001f)
    }

    @Test
    fun defaultConfidenceAcceptsLoggedBeatNetPairButStillRejectsWeakerPair() {
        val settings = MeloXAutoMixSettings()
        val outgoing = analysis(218_250L, 135.2, rising = false).copy(confidence = .293)
        val incoming = analysis(115_449L, 136.4, rising = true).copy(confidence = .238)
        val plan = requireNotNull(MeloXAutoMixTransitionScorer.plan(settings, outgoing, incoming))

        assertTrue(plan.usedSmartAnalysis)
        assertEquals((135.2 / 136.4).toFloat(), plan.incomingStartRate, .0001f)
        assertEquals(null, MeloXAutoMixTransitionScorer.plan(settings, outgoing, incoming.copy(confidence = .229)))
        assertEquals(null, MeloXAutoMixTransitionScorer.plan(settings.copy(minimumConfidence = .42), outgoing, incoming))
    }

    @Test
    fun audioReactivePulsePeaksOnBeatAndFallsOutsideWindow() {
        val beats = longArrayOf(1_000L, 2_000L)
        assertEquals(1f, MeloXAudioReactiveRuntime.pulseAt(beats, 1_000L, 200L), .001f)
        assertEquals(.5f, MeloXAudioReactiveRuntime.pulseAt(beats, 1_100L, 200L), .001f)
        assertEquals(0f, MeloXAudioReactiveRuntime.pulseAt(beats, 1_300L, 200L), .001f)
    }

    @Test
    fun audioReactivePulseUsesNearestEventOnEitherSide() {
        val beats = longArrayOf(1_000L, 2_000L)
        assertEquals(.75f, MeloXAudioReactiveRuntime.pulseAt(beats, 1_950L, 200L), .001f)
        assertEquals(0f, MeloXAudioReactiveRuntime.pulseAt(longArrayOf(), 1_000L, 200L), .001f)
    }

    @Test
    fun equalizerAcceptsEmptyPipelineInputBeforeFirstPcmFrame() {
        val processor = MeloXAutoMixEqualizerProcessor()
        val empty = androidx.media3.common.audio.AudioProcessor.EMPTY_BUFFER
        processor.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(44_100, 2,
            androidx.media3.common.C.ENCODING_PCM_16BIT))
        processor.flush(androidx.media3.common.audio.AudioProcessor.StreamMetadata.DEFAULT)
        processor.queueInput(empty)
        assertEquals(0, processor.getOutput().remaining())

        val pcm = java.nio.ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder())
        pcm.putShort(1_234).putShort((-1_234).toShort()).flip()
        processor.queueInput(pcm)
        val output = processor.getOutput()
        assertEquals(0, pcm.remaining())
        assertEquals(1_234, output.short.toInt())
        assertEquals(-1_234, output.short.toInt())
    }

    @Test
    fun equalizerPreservesHistoryAcrossSpeedFlushAndClearsItAtStreamBoundary() {
        val format = androidx.media3.common.audio.AudioProcessor.AudioFormat(48_000, 1,
            androidx.media3.common.C.ENCODING_PCM_16BIT)
        val metadata = androidx.media3.common.audio.AudioProcessor.StreamMetadata.DEFAULT
        val processor = MeloXAutoMixEqualizerProcessor()
        processor.configure(format)
        processor.flush(metadata)
        processor.gains = MeloXAutoMixEqualizerEnvelope.Gains(-12.0, 0.0, 0.0)

        fun process(sample: Short): Int {
            val pcm = java.nio.ByteBuffer.allocateDirect(2).order(java.nio.ByteOrder.nativeOrder())
            pcm.putShort(sample).flip()
            processor.queueInput(pcm)
            return processor.getOutput().short.toInt()
        }

        process(24_000)
        processor.queueEndOfStream()
        processor.flush(metadata)
        assertTrue(process(0) != 0)
        processor.markStreamBoundary()
        processor.flush(metadata)
        assertEquals(0, process(0))
    }

    @Test
    fun equalizerUsesThreeBandEnvelope() {
        val flat = MeloXAutoMixEqualizerEnvelope.Gains.Flat
        assertEquals(flat, MeloXAutoMixEqualizerEnvelope.gains(0.0).first)
        assertEquals(MeloXAutoMixEqualizerEnvelope.Gains(-12.0, -2.5, -1.0),
            MeloXAutoMixEqualizerEnvelope.gains(0.0).second)
        assertEquals(MeloXAutoMixEqualizerEnvelope.Gains(-12.0, -3.5, -1.5),
            MeloXAutoMixEqualizerEnvelope.gains(1.0).first)
        assertEquals(flat, MeloXAutoMixEqualizerEnvelope.gains(1.0).second)
    }

    @Test
    fun playbackPositionAccountsForBothDecksChangingTempo() {
        val duration = 16_000L
        for ((start, end) in listOf(1f to 1.08f, .925f to 1f)) {
            val position = MeloXAutoMixEnvelope.contentDuration(duration, start, end, .3).toLong()
            assertEquals(.3, MeloXAutoMixEnvelope.progress(position, duration, start, end), .0001)
        }
    }

    @Test
    fun beatNetRefinesBeatsAndUsesDownbeatActivations() {
        val beat = FloatArray(1600) { .01f }
        val downbeat = FloatArray(1600) { .01f }
        for (index in 0 until 63) {
            val nominal = 10 + index * 25
            beat[nominal] = .65f
            beat[nominal + if (index % 3 == 0) 1 else 0] = .99f
            if (index % 4 == 1) downbeat[nominal + if (index % 3 == 0) 1 else 0] = .99f
        }
        val result = MeloXBeatNet.decode(beat, downbeat)
        assertEquals(120.0, result.bpm, .001)
        assertTrue(result.confidence > .42)
        assertEquals(11, result.beats.first())
        assertEquals(35, result.downbeats.first())
    }

    private fun analysis(durationMs: Long, bpm: Double, rising: Boolean): MeloXAutoMixTrackAnalysis {
        val frames = (0L..durationMs step 250L).map { time ->
            val normalized = time.toFloat() / durationMs
            val energy = if (rising) .22f + normalized * .48f else .70f - normalized * .38f
            MeloXAutoMixFrame(
                timeMs = time,
                energy = energy,
                lowRatio = .32f,
                midRatio = .48f,
                highRatio = .20f,
                novelty = if (time % 2_000L == 0L) .85f else .10f,
                onset = if (time % 500L == 0L) .76f else .08f,
            )
        }
        val beats = (0L..durationMs step 500L).toList().toLongArray()
        return MeloXAutoMixTrackAnalysis(
            bpm = bpm,
            confidence = .82,
            firstAudibleMs = 0L,
            lastAudibleMs = durationMs,
            beatTimesMs = beats,
            downbeatTimesMs = beats.filterIndexed { index, _ -> index % 4 == 0 }.toLongArray(),
            phraseBoundariesMs = beats.filterIndexed { index, _ -> index % 16 == 0 }.toLongArray(),
            frames = frames,
        )
    }
}
