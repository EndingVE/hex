package ly.anoma.hex.keyboard

/** Where the theme choices live. Strings only: the Android side is a SharedPreferences, the tests a map. */
internal interface SettingsStore {
    operator fun get(key: String): String?
    operator fun set(key: String, value: String?)
}

/** The theme, its opacity level, the picture's private copy and the keyboard's height. The activity writes them and the
 * keyboard reads them; [signature] changes whenever the look does. [exists] says whether a stored
 * file is still there (the app's storage can be cleared). */
internal class ThemeSettings(private val store: SettingsStore, private val exists: (String) -> Boolean) {
    var theme: KeyboardTheme
        get() = KeyboardTheme.fromId(store[THEME])
        set(value) { store[THEME] = value.id }
    var opacity: Int
        get() = store[OPACITY]?.toIntOrNull()?.let(ThemeOpacity::nearest) ?: ThemeOpacity.DEFAULT
        set(value) { store[OPACITY] = ThemeOpacity.nearest(value).toString() }
    /** The path of the picture's copy in the app's private storage, if it is still there. */
    val image: String? get() = store[IMAGE]?.takeIf(exists)
    val imageLuma: Float get() = store[LUMA]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f
    /** The keyboard's height as a percent of the shipped one, snapped to the settings' levels. */
    var height: Int
        get() = store[HEIGHT]?.toIntOrNull()?.let(KeyboardHeight::nearest) ?: KeyboardHeight.DEFAULT
        set(value) { store[HEIGHT] = KeyboardHeight.nearest(value).toString() }

    fun setImage(path: String, luma: Float) { store[IMAGE] = path; store[LUMA] = luma.toString() }
    fun clearImage() { store[IMAGE] = null; store[LUMA] = null }

    /** The flat palette for the current choices, null on Classic. */
    fun palette() = ThemePalette.of(theme, opacity, image != null, imageLuma)

    val signature get() = listOf(theme.id, opacity, image.orEmpty(), imageLuma, height).joinToString("|")

    companion object {
        private const val THEME = "theme"
        private const val OPACITY = "themeOpacity"
        private const val IMAGE = "themeImage"
        private const val LUMA = "themeImageLuma"
        private const val HEIGHT = "keyboardHeight"
        /** The preference keys that change the look, for a listener. */
        val KEYS = setOf(THEME, OPACITY, IMAGE, LUMA, HEIGHT)
    }
}
