package fr.joycon.switchctl

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager

/**
 * Lit l'accéléromètre et le gyroscope du téléphone et les convertit dans les axes
 * d'une manette Switch tenue à l'horizontale (téléphone en mode paysage).
 *
 * Axes Switch (manette Pro tenue normalement, face à soi) :
 *  X = vers la droite, Y = vers l'avant (bord du haut de la manette), Z = vers le haut.
 * La correspondance est approximative : l'orientation exacte des capteurs d'un
 * Joy-Con diffère de celle d'une manette Pro.
 */
class MotionSource(private val context: Context, private val state: ControllerState) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    var enabled = false; private set

    val hasGyro get() = gyro != null
    val hasAccel get() = accel != null

    fun start() {
        if (enabled) return
        enabled = true
        accel?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        gyro?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        if (!enabled) return
        enabled = false
        sm.unregisterListener(this)
    }

    private fun rotation(): Int {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        return wm.defaultDisplay.rotation
    }

    /** Convertit un vecteur des axes du téléphone vers les axes de l'écran (paysage). */
    private fun toScreen(x: Float, y: Float): FloatArray = when (rotation()) {
        Surface.ROTATION_90 -> floatArrayOf(-y, x)    // bord gauche du téléphone en haut
        Surface.ROTATION_270 -> floatArrayOf(y, -x)
        Surface.ROTATION_180 -> floatArrayOf(-x, -y)
        else -> floatArrayOf(x, y)
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val s = toScreen(e.values[0], e.values[1])
                state.ax = s[0] / SensorManager.GRAVITY_EARTH
                state.ay = e.values[2] / SensorManager.GRAVITY_EARTH
                state.az = s[1] / SensorManager.GRAVITY_EARTH
            }
            Sensor.TYPE_GYROSCOPE -> {
                val s = toScreen(e.values[0], e.values[1])
                val k = (180.0 / Math.PI).toFloat()
                state.gx = s[0] * k
                state.gy = e.values[2] * k
                state.gz = s[1] * k
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
