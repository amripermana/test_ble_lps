package com.de.test_ble_lps

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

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

    private val listeners = CopyOnWriteArrayList<(Float, Float) -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun update(nx: Float, ny: Float) {
        x = nx
        y = ny
        hasFix = true
        history.add(Pair(nx, ny))
        if (history.size > 500) history.removeAt(0)
        mainHandler.post {
            listeners.forEach { it(nx, ny) }
        }
    }

    fun clearHistory() {
        history.clear()
    }

    fun clear() {
        x = 0f
        y = 0f
        hasFix = false
        history.clear()
        mainHandler.post {
            listeners.forEach { it(0f, 0f) }
        }
    }

    fun register(l: (Float, Float) -> Unit) {
        listeners.add(l)
    }

    fun unregister(l: (Float, Float) -> Unit) {
        listeners.remove(l)
    }
}
