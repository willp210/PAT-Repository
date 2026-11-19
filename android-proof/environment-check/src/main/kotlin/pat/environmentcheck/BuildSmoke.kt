package pat.environmentcheck

/** Compilation and DEX input only; no PAT persistence or application UI. */
object BuildSmoke {
    fun marker(): String = "fictional-build-smoke"
}
