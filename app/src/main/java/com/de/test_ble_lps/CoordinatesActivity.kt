package com.de.test_ble_lps

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.floatingactionbutton.FloatingActionButton

class CoordinatesActivity : AppCompatActivity() {

    private lateinit var grid: GridMapView
    private lateinit var coordLabel: TextView

    private val listener: (Float, Float) -> Unit = { x, y ->
        grid.setCoordinate(x, y, CoordinateStore.history.toList())
        coordLabel.text = String.format("x: %.2f m, y: %.2f m", x, y)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_coordinates)
        grid = findViewById(R.id.grid_map)
        coordLabel = findViewById(R.id.coord_label)
        if (CoordinateStore.hasFix) {
            listener(CoordinateStore.x, CoordinateStore.y)
        } else {
            coordLabel.text = "x: -, y: -"
        }

        findViewById<FloatingActionButton>(R.id.reset_track_fab).setOnClickListener {
            CoordinateStore.clearHistory()
            if (CoordinateStore.hasFix) {
                grid.setCoordinate(CoordinateStore.x, CoordinateStore.y, emptyList())
            }
        }
    }

    override fun onStart() {
        super.onStart()
        CoordinateStore.register(listener)
    }

    override fun onStop() {
        super.onStop()
        CoordinateStore.unregister(listener)
    }
}
