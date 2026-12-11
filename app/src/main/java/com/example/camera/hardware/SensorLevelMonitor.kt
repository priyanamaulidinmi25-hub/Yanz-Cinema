package com.example.camera.hardware

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Low-pass filtered horizon roll monitor using hardware gravity/accelerometer sensor.
 */
class SensorLevelMonitor(context: Context) : SensorEventListener {
  private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
  private val gravitySensor: Sensor? =
    sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
      ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

  private val _rollDegrees = MutableStateFlow(0f)
  val rollDegrees: StateFlow<Float> = _rollDegrees.asStateFlow()

  private var filteredAngle = 0f
  private var isListening = false

  fun start() {
    if (isListening || gravitySensor == null) return
    sensorManager?.registerListener(this, gravitySensor, SensorManager.SENSOR_DELAY_UI)
    isListening = true
  }

  fun stop() {
    if (!isListening) return
    sensorManager?.unregisterListener(this)
    isListening = false
  }

  override fun onSensorChanged(event: SensorEvent) {
    val x = event.values[0]
    val y = event.values[1]
    // Portrait orientation roll relative to vertical axis
    val rawDegrees = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
    val alpha = 0.18f
    filteredAngle += alpha * (rawDegrees - filteredAngle)
    _rollDegrees.value = filteredAngle
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
