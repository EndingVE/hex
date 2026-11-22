package ly.anoma.hex.keyboard

/** Pure-Kotlin visibility and timing rules for the flat themes' clean chrome. */
internal object FlatChrome {
    const val SPACE_HOLD_MS = 1200L
    const val SPACE_FADE_MS = 250L
    const val MIN_CONTRAST_RATIO = 3.0

    /** Flat themes always draw the thin-stroke ⏎ icon on the enter key, never action text. */
    fun enterShowsText(flat: Boolean): Boolean = !flat

    /** Flat themes keep the idle strip free of hint text unless a menu page title is shown. */
    fun showIdleHint(flat: Boolean, choosing: Boolean): Boolean = !flat || choosing

    /** Alpha of the spacebar's language label [elapsedMs] after opening or switching language. */
    fun spaceLabelAlpha(elapsedMs: Long, fadeMs: Long = SPACE_FADE_MS, holdMs: Long = SPACE_HOLD_MS): Float {
        if (elapsedMs <= holdMs) return 1f
        if (fadeMs <= 0L) return 0f
        return (1f - (elapsedMs - holdMs).toFloat() / fadeMs).coerceIn(0f, 1f)
    }
}
