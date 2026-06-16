package com.de.test_ble_lps

import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.text.LoginFilter
import android.util.Log
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresPermission
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.log
import kotlin.math.pow

class MainActivity : AppCompatActivity() {

    private val TAG = "BLE_LPS"
    private val PERMISSION_REQUEST_CODE = 101

    // UUID target yang kita pasang di ESP32 (Format String tanpa tanda strip untuk pencocokan biner)
    private val TARGET_UUID_HEX = "4fafc201-1fb5-459e-8fcc-c5c9c331914b"
    private val TARGET_UUID_CHR = "beb5483e-36e1-4688-b7f5-ea07361b26a8"

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bleScanner: BluetoothLeScanner? = null
    private var bluetoothGatt: BluetoothGatt? = null
    private var isScanning = false
    private lateinit var text: android.widget.TextView

    val dataset = ArrayList<String>()
    private lateinit var adapter: CustomAdapter
    private lateinit var recyclerView: RecyclerView


    // Ukuran jendela filter (Makin besar angkanya, jarak makin stabil tapi sedikit lambat merespons perpindahan)
    // Nilai 8 - 12 sangat ideal untuk pemindaian konstan interval 100ms
    private val FILTER_WINDOW_SIZE = 10

    // Array / Queue untuk menyimpan histori data RSSI khusus untuk Anchor 1
    private val anchor1RssiHistory = ArrayList<Int>()

    private var isAuto = true;

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main) // Sesuaikan layout Anda

        // Inisialisasi Bluetooth Adapter
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = bluetoothManager.adapter

        //text = findViewById(R.id.text1)

        if (bluetoothAdapter == null) {
            Toast.makeText(this, "Perangkat tidak mendukung Bluetooth", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        // Periksa dan minta izin secara dinamis sebelum memulai scan
        if (checkPermissions()) {
            startBLEScanning()
        } else {
            requestPermissions()
        }

        dataset.add("BLE Terminal")

        adapter = CustomAdapter(dataset)
//        Ini data dummy
        CoordinateStore.update(1.5f, 2.3f)
        CoordinateStore.update(2.2f, 3.3f)
        CoordinateStore.update(0.5f, -2.3f)
        CoordinateStore.update(-2.3f, -1.5f)
//        Bisa juga ambil dari value dataset, trus dimodif biar masuk CoordinateStore kaya gini:
//        dataset.add("1.5,2.3")
//        dataset.add("-2.3,1.5")
//        dataset.drop(1).forEach { item ->   // .drop(1) buat ngilangin si "BLE Terminal" di line 97
//            val parts = item.trim().split(",")
//            if (parts.size == 2) {
//                val nx = parts[0].toFloatOrNull()
//                val ny = parts[1].toFloatOrNull()
//                if (nx != null && ny != null) CoordinateStore.update(nx, ny)
//            }
//        }

        recyclerView = findViewById(R.id.recycler_view)
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        val checkBox = findViewById<CheckBox>(R.id.autoscroll)

        checkBox.isChecked = true

        checkBox.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isChecked) {
                isAuto = true
            } else {
                isAuto = false
            }
        }

        findViewById<FloatingActionButton>(R.id.open_map_fab).setOnClickListener {
            startActivity(Intent(this, CoordinatesActivity::class.java))
        }

    }

    private fun filterRssiAnchor1(newRssi: Int): Double {
        // 1. Masukkan data RSSI terbaru ke dalam histori
        anchor1RssiHistory.add(newRssi)

        // 2. Jika ukuran histori melebihi batas jendela, buang data yang paling lama (indeks 0)
        if (anchor1RssiHistory.size > FILTER_WINDOW_SIZE) {
            anchor1RssiHistory.removeAt(0)
        }

        // 3. Hitung rata-rata dari seluruh isi buffer saat ini
        val sum = anchor1RssiHistory.sum()
        return sum.toDouble() / anchor1RssiHistory.size
    }

    /**
     * Fungsi untuk mengonversi nilai RSSI hasil filter menjadi estimasi jarak dalam meter
     * Menggunakan Log-Distance Path Loss Model
     */
    private fun convertRssiToDistance(filteredRssi: Double, txPower: Int): Double {
        if (filteredRssi == 0.0) return -1.0

        // Konstanta lingkungan (Path Loss Exponent)
        // 2.0 = Ruang hampa/laboratorium | 2.5 - 3.0 = Kamar/Rumah berpenghuni banyak sekat
        val n = 2.8

        // Rumus: d = 10 ^ ((TxPower - RSSI_Filtered) / (10 * n))
        return 10.0.pow((txPower - filteredRssi) / (10.0 * n))
    }

    private fun startBLEScanning() {
        if (isScanning) return

        bleScanner = bluetoothAdapter?.bluetoothLeScanner
        if (bleScanner == null) {
            Log.e(TAG, "Gagal mendapatkan BluetoothLeScanner")
            return
        }

        // Konfigurasi scan agar agresif/cepat menangkap data (Cocok untuk posisi real-time)
//        val settings = ScanSettings.Builder()
//            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
//            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY) // Maksimalkan kecepatan tangkap
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES) // Wajibkan laporkan SEMUA paket, termasuk yang lemah
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE) // Paksa hardware meloloskan sinyal meskipun sedikit noise
            .build()

        // Jalankan scan tanpa filter hardware bawaan, kita filter manual di callback
        try {
            bleScanner?.startScan(null, settings, scanCallback)
            isScanning = true
            Log.d(TAG, "BLE Scanning dimulai...")
        } catch (e: SecurityException) {
            Log.e(TAG, "Izin Bluetooth tidak diberikan: ${e.message}")
        }
    }

    // Callback saat ada sinyal BLE yang tertangkap oleh HP
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            result?.let { parseAndFilteriBeacon(it) }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>?) {
            results?.forEach { result -> parseAndFilteriBeacon(result) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "BLE Scan Gagal, Error Code: $errorCode")
        }
    }

    private val bluetoothGattCallback = object : BluetoothGattCallback() {
        @RequiresPermission(allOf = [Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN])
        override fun onConnectionStateChange(gatt: BluetoothGatt?, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                // successfully connected to the GATT Server
                Log.i(TAG, "BLE Connected!")
                gatt?.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                // disconnected from the GATT Server
                Log.i(TAG, "BLE Disconnected!")
                gatt?.close()
                bleScanner?.startScan(scanCallback)
            }
        }

        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        override fun onServicesDiscovered(gatt: BluetoothGatt?, status: Int) {
            super.onServicesDiscovered(gatt, status)
            if (status == BluetoothGatt.GATT_SUCCESS && gatt != null) {
                val service = gatt.getService(UUID.fromString(TARGET_UUID_HEX))
                Log.i(TAG, "onServicesDiscovered: "+service.toString())

                if(service!=null){
                    val characteristics = service.getCharacteristic(UUID.fromString(TARGET_UUID_CHR))
                    gatt.setCharacteristicNotification(characteristics, true)
                    //00002902-0000-1000-8000-00805f9b34fb
                    //fb349b5f-8000-0080-0010-000002290000
                    val uuidDeskriptorClient = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb") // ID standar internasional untuk NOTIFY
                    val descriptor = characteristics.getDescriptor(uuidDeskriptorClient)

                    if (descriptor != null) {
                        descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        gatt.writeDescriptor(descriptor)
                    }

                }
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            super.onCharacteristicChanged(gatt, characteristic, value)
            val data = value.toString(Charsets.US_ASCII)
            dataset.add(data)


            adapter.notifyDataSetChanged()
            if(isAuto){
                val lastItemIndex = adapter.itemCount - 1
                recyclerView.smoothScrollToPosition(lastItemIndex)
            }
            else{
                recyclerView.invalidate()
            }

            val parts = data.trim().split(",")
            if (parts.size == 2) {
                val nx = parts[0].toFloatOrNull()
                val ny = parts[1].toFloatOrNull()
                if (nx != null && ny != null) CoordinateStore.update(nx, ny)
            }

            //Log.i(TAG, data.toString(Charsets.US_ASCII))
//            data.forEach {
//                Log.i(TAG, "data : "+it.toString())
//            }

        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            super.onCharacteristicRead(gatt, characteristic, value, status)
            //Log.i(TAG, "DATA :"+value.toString())
        }
    }

    // Fungsi inti untuk membedah paket biner iBeacon dari ESP32
    @SuppressLint("MissingPermission")
    private fun parseAndFilteriBeacon(result: ScanResult) {
        val scanRecord = result.scanRecord?.bytes ?: return
        val rssi = result.rssi
        val output = result.scanRecord?.serviceUuids
        val device = result.device

        //val data = result.scanRecord?.getServiceData(ParcelUuid.fromString(TARGET_UUID_HEX))
        //Log.i(TAG, "DATA: "+data.toString())

        output?.forEach {
            if(it.toString().equals(TARGET_UUID_HEX)){
                Log.i(TAG, "UUID Terdeteksi!!!")
                bleScanner?.stopScan(scanCallback)
                bluetoothGatt = device.connectGatt(this, false, bluetoothGattCallback)
            }
        }


        /*
        // Cari pola struktur iBeacon di dalam data mentah (Manufacturer Data)
        // iBeacon standar selalu diawali dengan 0x02 dan 0x15 pada indeks spesifik di dalam payload
        for (i in 0 until scanRecord.size - 23) {
            // Cek kecocokan pola penanda iBeacon (Apple Prefix)
            if (scanRecord[i].toInt() == 0x02 && scanRecord[i + 1].toInt() == 0x15) {

                // 1. Ekstrak UUID (16 bytes dari indeks i+2 sampai i+17)
                val uuidBytes = scanRecord.copyOfRange(i + 2, i + 18)
                val uuidHex = bytesToHex(uuidBytes)
                //Log.i(TAG, "parseAndFilteriBeacon: " + uuidHex)
                // Filter: Apakah UUID ini milik proyek LPS kita?
                if (uuidHex.equals(TARGET_UUID_HEX, ignoreCase = true)) {

                    // 2. Ekstrak Major ID (2 bytes pada indeks i+18 & i+19)
                    val major = ((scanRecord[i + 18].toInt() and 0xFF) shl 8) or (scanRecord[i + 19].toInt() and 0xFF)

                    // 3. Ekstrak Minor ID (2 bytes pada indeks i+20 & i+21)
                    val minor = ((scanRecord[i + 20].toInt() and 0xFF) shl 8) or (scanRecord[i + 21].toInt() and 0xFF)

                    // 4. Ekstrak Terkalibrasi Tx Power (1 byte pada indeks i+22)
                    val txPower = scanRecord[i + 22].toInt()

                    // Identifikasi nama Anchor berdasarkan nilai Major & Minor
                    if (major == 1 && minor == 1) {
//                        Log.d(TAG, "TERDETEKSI -> ANCHOR 1 | RSSI: $rssi dBm | TxPower: $txPower dBm")
//                        text.text = "TERDETEKSI -> ANCHOR 1 | RSSI: $rssi dBm | TxPower: $txPower dBm"
                        // Di sini Anda bisa memasukkan data RSSI ke algoritma filter Anda
                        // untuk menghitung estimasi jarak meter secara real-time.

                        // STEP 1: Saring nilai RSSI mentah masuk ke dalam mesin filter
                        val rssiTersaring = filterRssiAnchor1(rssi)

                        // STEP 2: Hitung jarak menggunakan nilai RSSI yang sudah mulus hasil filter
                        val distance = convertRssiToDistance(rssiTersaring, txPower)

                        // Format visual untuk tampilan
                        val formattedDistance = String.format("%.2f meter", distance)
                        val formattedRssi = String.format("%.1f dBm", rssiTersaring)

                        text.text = "ANCHOR 1 | RSSI: $rssi"

                    } else {
                        Log.d(TAG, "Terdeteksi Anchor Lain -> Major: $major, Minor: $minor | RSSI: $rssi dBm")
                    }
                }

            }
        }
        */
    }

//    private fun bleReadCycle(gatt : BluetoothGatt){
//        lifecycleScope.launch {
//            while(true){
//
//                delay(1000)
//            }
//        }
//    }

    // Fungsi pembantu untuk mengubah array byte biner menjadi string Hex agar mudah dicocokkan
    private fun bytesToHex(bytes: ByteArray): String {
        val hexChars = CharArray(bytes.size * 2)
        for (j in bytes.indices) {
            val v = bytes[j].toInt() and 0xFF
            hexChars[j * 2] = Character.forDigit(v ushr 4, 16)
            hexChars[j * 2 + 1] = Character.forDigit(v and 0x0F, 16)
        }
        return String(hexChars)
    }

    // --- Manajemen Izin Runtime (Runtime Permissions) ---
    private fun checkPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        ActivityCompat.requestPermissions(this, permissions, PERMISSION_REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startBLEScanning()
            } else {
                Toast.makeText(this, "Aplikasi butuh izin lokasi & Bluetooth untuk mendeteksi Anchor!", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Hentikan pemindaian saat aplikasi ditutup agar hemat baterai HP
        try {
            if (isScanning) {
                bleScanner?.stopScan(scanCallback)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Gagal menghentikan scan: ${e.message}")
        }
    }
}