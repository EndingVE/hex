package ly.anoma.hex.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTrimTest {
    private fun pcm(seconds: Int, rate: Int = 16_000) = ShortArray(seconds * rate)

    private fun speak(pcm: ShortArray, start: Int, end: Int, amplitude: Short = 2_000) {
        for (i in start until end) pcm[i] = amplitude
    }

    @Test fun keepsOneHundredFiftyMillisecondsBeforeAndTwoHundredAfterSpeech() {
        val rate = 16_000
        val pcm = pcm(4)
        speak(pcm, rate, rate * 2)
        assertEquals((rate - rate * 150 / 1000) until (rate * 2 + rate * 200 / 1000), AudioTrim.trim(pcm, pcm.size, rate))
    }

    @Test fun clipsTheLeadingPadAtTheStartOfTheCapture() {
        val rate = 16_000
        val pcm = pcm(3)
        speak(pcm, rate / 10, rate)
        val trimmed = AudioTrim.trim(pcm, pcm.size, rate)
        assertEquals(0, trimmed.first)
    }

    @Test fun padsAShortUtteranceToAtLeastOneSecond() {
        val rate = 16_000
        val pcm = pcm(4)
        speak(pcm, rate, rate + rate / 4)
        val trimmed = AudioTrim.trim(pcm, pcm.size, rate)
        assertEquals(rate, trimmed.last - trimmed.first + 1)
    }

    @Test fun trailingPaddingMayUseTheZeroesAfterRecordingStopped() {
        val rate = 16_000
        val pcm = ShortArray(rate * 60)
        val count = rate * 2 + rate / 2
        speak(pcm, rate + rate / 2, count)
        val trimmed = AudioTrim.trim(pcm, count, rate)
        assertEquals(count + rate * 200 / 1000, trimmed.last + 1)
    }

    @Test fun allSilenceTrimsAway() {
        assertTrue(AudioTrim.trim(pcm(2), pcm(2).size).isEmpty())
    }

    @Test fun theVoiceThresholdIsStrictlyAbovePointZeroZeroFive() {
        val rate = 16_000
        val quiet = pcm(1)
        speak(quiet, rate / 2, rate / 2 + rate / 50, 163)
        assertTrue(AudioTrim.trim(quiet, quiet.size, rate).isEmpty())
        val voiced = pcm(1)
        speak(voiced, rate / 2, rate / 2 + rate / 50, 164)
        assertTrue(!AudioTrim.trim(voiced, voiced.size, rate).isEmpty())
    }
}
