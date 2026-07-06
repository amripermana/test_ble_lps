package com.de.test_ble_lps

object CoordinateStore {
    @Volatile
    var x: Float = 0f
        private set

    @Volatile
    var y: Float = 0f
        private set

    @Volatile
    var hasFix: Boolean = false
        private set

    val history = mutableListOf<Pair<Float, Float>>()

    fun update(nx: Float, ny: Float) {
        x = nx
        y = ny
        hasFix = true
        history.add(Pair(nx, ny))
        if (history.size > 500) history.removeAt(0)
    }

    fun clearHistory() {
        history.clear()
    }

    fun clear() {
        x = 0f
        y = 0f
        hasFix = false
        history.clear()
    }
}
