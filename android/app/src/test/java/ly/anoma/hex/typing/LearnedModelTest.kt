package ly.anoma.hex.typing

import java.io.File
import ly.anoma.hex.keyboard.KeyboardLetters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LearnedModelTest {
    @get:Rule val temp = TemporaryFolder()

    private fun model(code: String) = File("src/main/assets/typing/$code.hextm").let {
        TypingModel.file(if (it.exists()) it else File("src/main/assets/typing/en.hextm"), if (it.exists()) code else "en")
    }

    @Test fun learnsUnigramsBigramsAndPersistsToDisk() {
        val file = File(temp.root, "learned.bin")
        val lm = LearnedModel(file)
        repeat(3) {
            lm.recordWord("es", "GanaderiAPP", previousWord = "abrir")
        }
        lm.recordWord("es", "finca", previousWord = "abrir")
        lm.flush()

        val reloaded = LearnedModel(file)
        reloaded.loadSync()
        assertTrue(reloaded.isLearned("es", "GanaderiAPP"))
        assertEquals("GanaderiAPP", reloaded.nextWords("es", "abrir").first())
        assertTrue(reloaded.completions("es", "gan").contains("GanaderiAPP"))
        assertTrue(reloaded.unigramBonus("es", "GanaderiAPP") > 0.0)
    }

    @Test fun literalAcceptanceLearnsWordImmediately() {
        val lm = LearnedModel(File(temp.root, "learned.bin"))
        lm.recordLiteralAcceptance("en", "Zorbex")
        assertTrue(lm.isLearned("en", "Zorbex"))
        assertTrue(lm.completions("en", "zor").contains("Zorbex"))
    }

    @Test fun neverLearnsLongNumericSequencesOrInvalidTokens() {
        val lm = LearnedModel(File(temp.root, "learned.bin"))
        lm.recordWord("en", "1234")
        lm.recordWord("en", "4111111111111111")
        lm.recordWord("en", "pin9876")
        assertFalse(lm.isLearned("en", "1234"))
        assertFalse(lm.isLearned("en", "4111111111111111"))
        assertFalse(lm.isLearned("en", "pin9876"))
    }

    @Test fun clearRemovesAllLearnedDataAndFile() {
        val file = File(temp.root, "learned.bin")
        val lm = LearnedModel(file)
        lm.recordWord("en", "customword", previousWord = "hello")
        lm.recordEmail("stefano@example.com")
        lm.flush()
        assertTrue(file.exists())

        lm.clear()
        assertFalse(lm.isLearned("en", "customword"))
        assertTrue(lm.nextWords("en", "hello").isEmpty())
        assertTrue(lm.emailSuggestions("").isEmpty())
        assertFalse(file.exists())
    }

    @Test fun learnedWordBoostsFlowDecoder() {
        val m = model("en")
        val lm = LearnedModel(File(temp.root, "learned.bin"))
        repeat(4) { lm.recordWord("en", "Zorbex") }
        val decoder = FlowDecoder(m, learned = lm)

        val rows = KeyboardLetters.rows("en").take(3)
        val columns = maxOf(rows[0].length, rows[1].length)
        val pitchX = 100.0
        val pitchY = 150.0
        val centres = buildMap {
            for ((r, letters) in rows.withIndex()) {
                val first = (columns - letters.length) / 2.0
                for ((i, c) in letters.withIndex()) put(c, KeyPoint((first + i + 0.5) * pitchX, (r + 0.5) * pitchY))
            }
        }
        val grid = KeyGrid(centres, pitchX, pitchY)
        val path = "zorbex".map { centres.getValue(it) }
        val candidates = decoder.decode(grid, path)
        assertTrue("Expected Zorbex in ${candidates.map { it.text }}", candidates.any { it.text == "Zorbex" })
    }
}
