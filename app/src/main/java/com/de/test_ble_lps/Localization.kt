package com.de.test_ble_lps

import android.util.Log
import org.apache.commons.math3.fitting.leastsquares.LeastSquaresBuilder
import org.apache.commons.math3.fitting.leastsquares.LeastSquaresOptimizer
import org.apache.commons.math3.fitting.leastsquares.LevenbergMarquardtOptimizer
import org.apache.commons.math3.fitting.leastsquares.MultivariateJacobianFunction
import org.apache.commons.math3.linear.Array2DRowRealMatrix
import org.apache.commons.math3.linear.ArrayRealVector
import org.apache.commons.math3.linear.DiagonalMatrix
import kotlin.math.sqrt

// 1. Deklarasi Konstanta Global UWB
const val REPLY_DELAY_UWB_B = 638976000L
const val REPLY_DELAY_UWB_C = 1277952000L
const val TICK_TO_METER = 0.004694260264

const val OFFSET_D12 = 77.200
const val OFFSET_D13 = 92.400

const val SPEED_OF_LIGHT = 299792458.0
const val DW1000_TICK_TO_SEC = 15.65e-12

class Localication(
    private val a1: Pair<Double, Double>, // Anchor 1 (0,0)
    private val a2: Pair<Double, Double>, // Anchor 2 (10,0)
    private val a3: Pair<Double, Double>  // Anchor 3 (10,10)
) {

    // OPTIMASI 1: Dynamic Tracking Variables
    // Menyimpan posisi terakhir yang sukses agar iterasi berikutnya hanya butuh 2-5 kali perputaran (Super Cepat)
    private var lastKnownX = 2.5
    private var lastKnownY = 2.5
    private var isFirstRun = true

    fun solveLocation(deltaD12: Double, deltaD13: Double, batasAtas: Double, batasBawah: Double): Pair<Double, Double> {

        val distancesAndJacobian = MultivariateJacobianFunction { point ->
            val x = point.getEntry(0)
            val y = point.getEntry(1)

            val r1 = sqrt(Math.pow(x - a1.first, 2.0) + Math.pow(y - a1.second, 2.0))
            val r2 = sqrt(Math.pow(x - a2.first, 2.0) + Math.pow(y - a2.second, 2.0))
            val r3 = sqrt(Math.pow(x - a3.first, 2.0) + Math.pow(y - a3.second, 2.0))

            // Proteksi pembagian dengan nol (jika titik tebakan tepat berada di atas koordinat Anchor)
            val den1 = if (r1 == 0.0) 1e-6 else r1
            val den2 = if (r2 == 0.0) 1e-6 else r2
            val den3 = if (r3 == 0.0) 1e-6 else r3

            val values = doubleArrayOf(r2 - r1, r3 - r1)
            val jacobian = Array2DRowRealMatrix(2, 2)

            jacobian.setEntry(0, 0, ((x - a2.first) / den2) - ((x - a1.first) / den1))
            jacobian.setEntry(0, 1, ((y - a2.second) / den2) - ((y - a1.second) / den1))
            jacobian.setEntry(1, 0, ((x - a3.first) / den3) - ((x - a1.first) / den1))
            jacobian.setEntry(1, 1, ((y - a3.second) / den3) - ((y - a1.second) / den1))

            org.apache.commons.math3.util.Pair(ArrayRealVector(values), jacobian)
        }

        val targetValues = doubleArrayOf(deltaD12, deltaD13)

        // OPTIMASI 2: Set Titik Awal Tebakan secara dinamis
        if (isFirstRun) {
            // Jika pertama kali berjalan, tebak di tengah ruangan berdasarkan batas input
            lastKnownX = (batasAtas + batasBawah) / 2.0
            lastKnownY = (batasAtas + batasBawah) / 2.0
            isFirstRun = false
        }
        val initialGuess = doubleArrayOf(lastKnownX, lastKnownY)

        // OPTIMASI 3: Pengaturan Batas Maksimal Evaluasi yang Tinggi & Hapus SimpleBounds
        // LevenbergMarquardt tidak mendukung SimpleBounds (bisa memicu crash), kita ganti dengan Hard Clamping di akhir.
        val problem = LeastSquaresBuilder()
            .model(distancesAndJacobian)
            .target(targetValues)
            .weight(DiagonalMatrix(doubleArrayOf(1.0, 1.0)))
            .start(initialGuess)
            .maxEvaluations(20000) // Dinaikkan ke 20.000 agar tidak mudah TooManyEvaluationsException
            .maxIterations(20000)
            .build()

        val optimizer = LevenbergMarquardtOptimizer()
        val optimum: LeastSquaresOptimizer.Optimum = optimizer.optimize(problem)

        val optimalPoint = optimum.point
        val rawX = optimalPoint.getEntry(0)
        val rawY = optimalPoint.getEntry(1)

        // OPTIMASI 4: Hard Clamping Dinamis Berdasarkan Parameter Batas Ruangan
        lastKnownX = rawX.coerceIn(batasBawah, batasAtas)
        lastKnownY = rawY.coerceIn(batasBawah, batasAtas)

        return Pair(lastKnownX, lastKnownY)
    }

    fun localizeFromBle(rawString: String) : Pair<Double, Double> {
        // Implementasi default Anda tetap aman
        return Pair(0.0, 0.0)
    }

    // OPTIMASI 5: Pemindahan Try-Catch yang Sempurna & Pengamanan Aliran Data
    fun Multilateration(D12: Long, D13: Long, batasAtas: Double, batasBawah: Double) : Pair<Double, Double> {
        return try {
            val deltaD12 = D12 * DW1000_TICK_TO_SEC * SPEED_OF_LIGHT
            val deltaD13 = D13 * DW1000_TICK_TO_SEC * SPEED_OF_LIGHT

            solveLocation(deltaD12, deltaD13, batasAtas, batasBawah)
        } catch (e: org.apache.commons.math3.exception.TooManyEvaluationsException) {
            Log.e("LPS_MATH", "Kalkulasi posisi gagal konvergen (Terjebak Noise / Invalid Jarak), melewati paket ini.")
            // Kembalikan posisi terakhir yang diketahui agar tracker tidak lompat ke (0,0) saat error
            Pair(lastKnownX, lastKnownY)
        } catch (e: Exception) {
            Log.e("LPS_ERROR", "Error tidak terduga pada solver: ${e.message}")
            Pair(lastKnownX, lastKnownY)
        }
    }
}

interface LPSSerial{
    fun onDataReceived(D12: Long, D13:Long)
}


class LPSUtils{
    private var listener: LPSSerial? = null
    fun setSerialListener(listener: LPSSerial){
        this.listener = listener
    }

    fun serialUpdate(D12: Long, D13: Long){
        listener?.onDataReceived(D12, D13)
    }
}