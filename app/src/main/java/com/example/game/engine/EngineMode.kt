package com.example.game.engine

/**
 * Selects the runtime engine inside TarmacZero.
 *
 * MATRIX_ENGINE is the primary proprietary engine driven by .mrf and .mrf.pak assets.
 * LEGACY_ENGINE preserves the previous procedural pipeline exclusively for unlocked Dev Mode.
 */
enum class EngineMode(val key: String, val label: String) {
    MATRIX_ENGINE("matrix", "Matrix Engine (.mrf)"),
    LEGACY_ENGINE("legacy", "Legacy Engine (Procedural)");

    companion object {
        fun fromKey(raw: String?): EngineMode =
            entries.firstOrNull { it.key == raw || it.name == raw } ?: MATRIX_ENGINE

        /**
         * Hard security/UX gate: non-dev builds and locked Dev Mode always run MATRIX_ENGINE.
         */
        fun resolveEffective(requested: EngineMode, devModeUnlocked: Boolean): EngineMode {
            return if (devModeUnlocked) requested else MATRIX_ENGINE
        }
    }
}
