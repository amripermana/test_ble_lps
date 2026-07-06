package com.de.test_ble_lps

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.floatingactionbutton.FloatingActionButton

class CoordinatesActivity : AppCompatActivity() {

    private lateinit var grid: GridMapView
    private lateinit var coordLabel: TextView
    private lateinit var inputX: EditText
    private lateinit var inputY: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_coordinates)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        grid = findViewById(R.id.grid_map)
        coordLabel = findViewById(R.id.coord_label)
        inputX = findViewById(R.id.input_x)
        inputY = findViewById(R.id.input_y)

        if (CoordinateStore.hasFix) {
            updateDisplay(CoordinateStore.x, CoordinateStore.y)
        } else {
            coordLabel.text = "x: -, y: -"
        }

        findViewById<Button>(R.id.btn_set).setOnClickListener {
            val xStr = inputX.text.toString().trim()
            val yStr = inputY.text.toString().trim()
            if (xStr.isEmpty() || yStr.isEmpty()) {
                Toast.makeText(this, "Masukkan nilai X dan Y", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val nx = xStr.toFloatOrNull()
            val ny = yStr.toFloatOrNull()
            if (nx == null || ny == null) {
                Toast.makeText(this, "Nilai tidak valid", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            CoordinateStore.update(nx, ny)
            updateDisplay(nx, ny)
            inputX.text.clear()
            inputY.text.clear()
        }

        findViewById<FloatingActionButton>(R.id.reset_track_fab).setOnClickListener {
            CoordinateStore.clearHistory()
            if (CoordinateStore.hasFix) {
                grid.setCoordinate(CoordinateStore.x, CoordinateStore.y, emptyList())
            }
        }
    }

    private fun updateDisplay(x: Float, y: Float) {
        grid.setCoordinate(x, y, CoordinateStore.history.toList())
        coordLabel.text = String.format("x: %.2f m, y: %.2f m", x, y)
    }
}
