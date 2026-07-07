package com.de.test_ble_lps

class KalmanFilter(private var Q :Float = 0.3f,
                   private var R :Float = 0.03f
) {
    private var xEst: Double = 0.0
    private var K: Float = 1.0f
    private var pCov : Float = 1.0f

    fun filter(input: Float) : Double {
        pCov += Q
        K = pCov / (pCov + R)
        xEst += K * (input - xEst)
        pCov = (1.0f -K) * pCov
        return xEst
    }
}
