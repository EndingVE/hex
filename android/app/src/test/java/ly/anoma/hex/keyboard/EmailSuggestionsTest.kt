package ly.anoma.hex.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.typing.LearnedModel
import ly.anoma.hex.typing.SpatialDecoder
import ly.anoma.hex.typing.Suggestion
import ly.anoma.hex.typing.TypingConfig
import ly.anoma.hex.typing.TypingModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EmailSuggestionsTest {
    @get:Rule val temp = TemporaryFolder()

    private class FakeTarget(var text: String = "") : KeyboardTextTarget {
        override val connected = true
        override fun before(length: Int) = text.takeLast(length)
        override fun after(length: Int) = ""
        override fun selected() = ""
        override fun capsMode(mask: Int) = 0
        override fun commit(value: String): Boolean { text += value; return true }
        override fun deleteBefore(length: Int): Boolean { text = text.dropLast(length); return true }
        override fun deleteCodePointsBefore(count: Int): Boolean { text = text.dropLast(count); return true }
        override fun beginBatch() {}
        override fun endBatch() {}
        override fun setSelection(start: Int, end: Int) = true
        override fun performEditorAction(id: Int) = true
        override fun defaultEditorAction() = true
        override fun sendKey(code: Int) {}
    }

    private class FakeConfig(
        override var glideTyping: Boolean = true,
        override var learnFromTyping: Boolean = true,
    ) : TypingConfig {
        override val autoCapitalize = false
        override val autocorrect = true
        override val suggestSwearWords = false
        override val spatial = true
        override fun blocked(language: String, original: String, replacement: String) = false
        override fun undo(language: String, original: String, replacement: String) {}
    }

    private fun model(code: String) = File("src/main/assets/typing/$code.hextm").let {
        TypingModel.file(if (it.exists()) it else File("src/main/assets/typing/en.hextm"), if (it.exists()) code else "en")
    }

    private fun editor(inputType: Int, imeOptions: Int = 0) = EditorInfo().apply {
        this.inputType = inputType
        this.imeOptions = imeOptions
    }

    @Test fun emailFieldSuggestsLearnedEmailsAndDomainsWithoutAutocorrect() {
        val learned = LearnedModel(File(temp.root, "learned.bin"))
        learned.recordEmail("stefano@anoma.ly")
        learned.recordEmail("ventas@ganaderiapp.com")
        val target = FakeTarget()
        var shown: List<Suggestion> = emptyList()
        val engine = KeyboardEngine(target, FakeConfig(), { Spoken.English }, { SpatialDecoder(model(it)) }, clock = { 1000L }, learned = learned)
        engine.surface = object : KeyboardSurface {
            override fun showPage(page: KeyboardPage) {}
            override fun suggestions(slots: List<Suggestion>) { shown = slots }
        }

        engine.startInput(editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        engine.configureTyping()
        assertFalse("Flow must be disabled in email field", engine.flowAllowed)
        assertTrue("Empty email field should suggest learned emails", shown.any { it.text == "stefano@anoma.ly" })

        // Type prefix and tap learned email
        for (c in "ste") engine.type(c.toString())
        assertTrue(shown.any { it.text == "stefano@anoma.ly" })
        engine.pickSuggestion("stefano@anoma.ly")
        assertEquals("stefano@anoma.ly", target.text)

        // New email: type user@ and pick domain
        target.text = "nuevo@"
        engine.type("") // or type('@')
        target.text = "nuevo"
        engine.type("@")
        assertTrue("Expected gmail.com in ${shown.map { it.text }}", shown.any { it.text == "gmail.com" })
        assertTrue("Expected anoma.ly in ${shown.map { it.text }}", shown.any { it.text == "anoma.ly" })
        engine.pickSuggestion("gmail.com")
        assertEquals("nuevo@gmail.com", target.text)
    }

    @Test fun ordinaryFieldSuggestsEmailPrefixOrDomainWithoutAutoReplacingOnSpace() {
        val learned = LearnedModel(File(temp.root, "learned.bin"))
        learned.recordEmail("stefano@anoma.ly")
        val target = FakeTarget()
        var shown: List<Suggestion> = emptyList()
        val engine = KeyboardEngine(target, FakeConfig(), { Spoken.English }, { SpatialDecoder(model(it)) }, clock = { 1000L }, learned = learned)
        engine.surface = object : KeyboardSurface {
            override fun showPage(page: KeyboardPage) {}
            override fun suggestions(slots: List<Suggestion>) { shown = slots }
        }

        engine.startInput(editor(InputType.TYPE_CLASS_TEXT))
        engine.configureTyping()

        for (c in "stef") engine.type(c.toString())
        assertTrue("Expected learned email suggestion in ordinary field: ${shown.map { it.text }}",
            shown.any { it.text == "stefano@anoma.ly" })
        // Pressing space must NOT auto-replace with email
        engine.space()
        assertEquals("stef ", target.text)

        // Typing texto@ offers domains
        for (c in "hola@") engine.type(c.toString())
        assertTrue("Expected gmail.com after @ in ordinary field: ${shown.map { it.text }}",
            shown.any { it.text == "gmail.com" })
        engine.pickSuggestion("gmail.com")
        assertEquals("stef hola@gmail.com", target.text)
    }

    @Test fun neverLearnsInSecureOrNoPersonalizedLearningFields() {
        val learned = LearnedModel(File(temp.root, "learned.bin"))
        val target = FakeTarget()
        val engine = KeyboardEngine(target, FakeConfig(), { Spoken.English }, { SpatialDecoder(model(it)) }, clock = { 1000L }, learned = learned)
        engine.surface = object : KeyboardSurface {
            override fun showPage(page: KeyboardPage) {}
            override fun suggestions(slots: List<Suggestion>) {}
        }

        engine.startInput(editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        engine.configureTyping()
        target.text = "secret@mail.com"
        engine.space()
        assertTrue(learned.emailSuggestions("").isEmpty())

        engine.startInput(editor(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        engine.configureTyping()
        target.text = "private@mail.com"
        engine.space()
        assertTrue(learned.emailSuggestions("").isEmpty())
    }
}
