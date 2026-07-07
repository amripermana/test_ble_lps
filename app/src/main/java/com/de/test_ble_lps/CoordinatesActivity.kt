package com.de.test_ble_lps

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.driver.UsbSerialDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CoordinatesActivity : AppCompatActivity() {

    private lateinit var grid: GridMapView
    private lateinit var coordLabel: TextView
    private lateinit var inputX: EditText
    private lateinit var inputY: EditText

    private companion object {
        const val TAG = "USB_SERIAL"
        const val BAUD_RATE = 115200
        const val ACTION_USB_PERMISSION = "com.de.test_ble_lps.USB_PERMISSION"
    }

    private var usbPort: UsbSerialPort? = null
    private var isReading = false
    private var isReceiverRegistered = false

    private lateinit var logText: TextView
    private lateinit var btn_open: Button

    val lpsUtils = LPSUtils()
    var A1Pos: Pair <Double, Double> = Pair(0.0, 0.0)
    var A2Pos: Pair <Double, Double> = Pair(1.6, 0.0)
    var A3Pos: Pair <Double, Double> = Pair(0.0, 1.6)
    val LPS = Localication(A1Pos, A2Pos, A3Pos)
    val kalmanX = KalmanFilter(0.3f, 0.03f)
    val kalmanY = KalmanFilter(0.3f, 0.03f)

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
        logText = findViewById(R.id.text_log)
        btn_open = findViewById(R.id.open_port)

        btn_open.setOnClickListener {
            initUsbSerial()
        }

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

        findViewById<FloatingActionButton>(R.id.setting_fab).setOnClickListener { view ->
            val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
            val popupView = inflater.inflate(R.layout.setting_layout, null)

            val width = ViewGroup.LayoutParams.MATCH_PARENT
            val height = ViewGroup.LayoutParams.WRAP_CONTENT
            val focusable = true // Allows clicking outside the window to dismiss it
            val popupWindow = PopupWindow(popupView, width, height, focusable)

            val btnSave = popupView.findViewById<Button>(R.id.save_setting)

            btnSave.setOnClickListener {
                val A1x = popupView.findViewById<EditText>(R.id.inputA1X).text.toString().toDouble()
                val A1y = popupView.findViewById<EditText>(R.id.inputA1Y).text.toString().toDouble()
                val A2x = popupView.findViewById<EditText>(R.id.inputA2X).text.toString().toDouble()
                val A2y = popupView.findViewById<EditText>(R.id.inputA2Y).text.toString().toDouble()
                val A3x = popupView.findViewById<EditText>(R.id.inputA3X).text.toString().toDouble()
                val A3y = popupView.findViewById<EditText>(R.id.inputA3Y).text.toString().toDouble()
                A1Pos = Pair(A1x, A1y)
                A2Pos = Pair(A2x, A2y)
                A3Pos = Pair(A3x, A3y)
                Toast.makeText(this, "Anchor diatur ulang", Toast.LENGTH_SHORT).show()

            }

            popupWindow.showAtLocation(view, Gravity.CENTER, 0, 0)
        }

        // Panggil inisialisasi otomatis saat activity dimulai
        initUsbSerial()

        lpsUtils.setSerialListener(object : LPSSerial{
            override fun onDataReceived(D12: Long, D13: Long){
                //val text = "D12 : $D12 , D13 : $D13"
                val koordinat : Pair<Double, Double> = LPS.Multilateration(D12, D13, 5.0, -5.0)
                val filteredX = kalmanX.filter(koordinat.first.toFloat()).toFloat()
                val filteredY = kalmanY.filter(koordinat.second.toFloat()).toFloat()
                val text = "X : ${filteredX} , Y : ${filteredY}"
                logText.text = text
                updateDisplay(filteredX, filteredY)
                CoordinateStore.update(filteredX, filteredY)
            }
        })
    }

    // Oper port aktif langsung sebagai parameter agar terhindar dari Timing/Null Issue
    private fun startReadingData(port: UsbSerialPort) {
        isReading = true
        var cnt = 0
        logText.text = "Memulai pembacaan data..."

        lifecycleScope.launch(Dispatchers.IO) {
            val buffer = ByteArray(1024)

            while (isReading) {
                try {
                    val numBytesRead = port.read(buffer, 1000)
                    if(numBytesRead >= 16) {
                        val buffer2 = ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN)
                        val D12: Long = buffer2.long
                        val D13: Long = buffer2.long
                        withContext(Dispatchers.Main) {
                            lpsUtils.serialUpdate(D12, D13)
                        }
                    }
                    /*
                    if (numBytesRead > 0) {
                        val incomingMessage = String(buffer, 0, numBytesRead)
//                        Log.d(TAG, "Data Masuk: $incomingMessage")
                        if(value.size >= 16){

                            val buffer = ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN)
                            val D12: Long = buffer.long
                            val D13: Long = buffer.long
                            }
                        // Wajib pindah ke Main Thread untuk memanipulasi TextView!
                        withContext(Dispatchers.Main) {
                            logText.text = incomingMessage
                        }
                    }
                    */
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Terjadi kesalahan saat membaca data: ${e.message}")
                    withContext(Dispatchers.Main) {
                        logText.text = "Terjadi kesalahan saat membaca data: ${e.message}"
                    }
                    isReading = false
                    break
                }
                delay(10)
            }
        }
    }

    private fun updateDisplay(x: Float, y: Float) {
        grid.setCoordinate(x, y, CoordinateStore.history.toList())
        coordLabel.text = String.format("x: %.2f m, y: %.2f m", x, y)
    }

    private fun initUsbSerial() {
        // Guard clause: Jika port sudah terbuka, jangan jalankan proses inisialisasi ulang
        if (usbPort != null && usbPort!!.isOpen) {
            logText.text = "Port Serial sudah aktif terhubung."
            return
        }

        val manager = getSystemService(Context.USB_SERVICE) as UsbManager
        val availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager)

        if (availableDrivers.isEmpty()) {
            Log.e(TAG, "Tidak ada perangkat USB/Serial yang terdeteksi.")
            logText.text = "Serial Not Detected"
            return
        }

        val driver = availableDrivers[0]
        val device = driver.device

        if (!manager.hasPermission(device)) {
            Log.d(TAG, "Belum ada izin, meminta izin ke pengguna...")
            logText.text = "Meminta Izin USB..."

            // Daftarkan BroadcastReceiver secara dinamis di sini
            val filter = IntentFilter(ACTION_USB_PERMISSION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
//                registerReceiver(usbReceiver, filter)
            }
            isReceiverRegistered = true

            val intent = Intent(ACTION_USB_PERMISSION).apply {
                setPackage(packageName)
            }

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            val permissionIntent = PendingIntent.getBroadcast(this, 0, intent, flags)
            manager.requestPermission(device, permissionIntent)
            return
        }

        openSerialPort(driver, manager)
    }

    private fun openSerialPort(driver: UsbSerialDriver, manager: UsbManager) {
        val connection = manager.openDevice(driver.device) ?: return
        val activePort = driver.ports[0]

        try {
            activePort.open(connection)
            activePort.setParameters(BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)

            // Isi ke variabel global SEBELUM fungsi loop berjalan
            usbPort = activePort

            Log.d(TAG, "Port Serial berhasil dibuka!")
            logText.text = "Serial Port Opened"

            // Oper langsung objek activePort ke fungsi pembaca
            startReadingData(activePort)
        } catch (e: IOException) {
            Log.e(TAG, "Gagal membuka port: ${e.message}")
            logText.text = "Serial Fail to Open"
            usbPort = null
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ACTION_USB_PERMISSION == intent.action) {
                synchronized(this) {
                    val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        device?.let {
                            Log.d(TAG, "Izin diberikan oleh pengguna!")
                            initUsbSerial()
                        }
                    } else {
                        Log.e(TAG, "Izin USB Ditolak oleh pengguna.")
                        logText.text = "Izin USB Ditolak"
                    }
                }
            }
        }
    }

    private fun closePort() {
        isReading = false
        try {
            usbPort?.close()
            Log.d(TAG, "Port Serial berhasil ditutup dengan aman.")
            logText.text = "Serial Port Closed"
        } catch (e: IOException) {
            // Abaikan
        }
        usbPort = null
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isReceiverRegistered) {
            try {
                unregisterReceiver(usbReceiver)
            } catch (e: Exception) {
                // Abaikan
            }
        }
        closePort()
    }

}
