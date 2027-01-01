/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.core

import android.app.ActivityTaskManager
import android.app.Service
import android.app.TaskStackListener
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.app.AlarmManager
import org.hlcyn.xiaomiparts.features.charginglimiter.ChargingLimiterController
import org.hlcyn.xiaomiparts.features.doubletap.DoubleTapController
import org.hlcyn.xiaomiparts.features.gametouch.GameTouchController
import org.hlcyn.xiaomiparts.features.hbm.HbmController
import org.hlcyn.xiaomiparts.features.refreshrate.RefreshRateController
import org.hlcyn.xiaomiparts.features.saturation.SaturationController
import org.hlcyn.xiaomiparts.features.stylus.StylusController
import org.hlcyn.xiaomiparts.features.thermal.ThermalController

class PartsMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var config: PartsConfig
    private lateinit var saturationController: SaturationController
    private lateinit var hbmController: HbmController
    private lateinit var thermalController: ThermalController
    private lateinit var gameTouchController: GameTouchController
    private lateinit var refreshRateController: RefreshRateController
    private lateinit var chargingLimiterController: ChargingLimiterController
    private var doubleTapController: DoubleTapController? = null
    private var stylusController: StylusController? = null

    private var displayManager: DisplayManager? = null
    private var sensorManager: SensorManager? = null
    private var lightSensor: Sensor? = null

    private var displayListenerRegistered = false
    private var lightListenerRegistered = false
    @Volatile
    private var screenOn = true
    private var lastForegroundPkg: String? = null

    private val taskStackListener = object : TaskStackListener() {
        override fun onTaskStackChanged() {
            scope.launch { dispatchForegroundChange() }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    updateLightSensorListener()
                    scope.launch {
                        hbmController.onScreenOff()
                        thermalController.onScreenOff()
                        gameTouchController.onScreenOff()
                        refreshRateController.onScreenOff()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    updateLightSensorListener()
                    scope.launch {
                        val fg = queryForegroundPackage()
                        lastForegroundPkg = fg
                        if (fg != null) {
                            saturationController.onForegroundApp(fg)
                        }
                        chargingLimiterController.recordInteractiveEvent()
                        thermalController.onScreenOn(fg)
                        refreshRateController.onScreenOn(fg)
                        // The panel loads its firmware again when it resumes and forgets
                        // everything that is set before that is done.
                        delay(TOUCH_RESUME_DELAY_MS)
                        if (screenOn) {
                            gameTouchController.onScreenOn(queryForegroundPackage())
                            stylusController?.onScreenOn()
                        }
                    }
                }
                Intent.ACTION_USER_SWITCHED -> doubleTapController?.apply()
            }
        }
    }

    private val chargingReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED ->
                    scope.launch { chargingLimiterController.onBatteryOrPowerChanged(intent) }
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED,
                ChargingLimiterController.ACTION_EVALUATE ->
                    scope.launch {
                        chargingLimiterController.onBatteryOrPowerChanged(
                            forceWrite = intent.action == Intent.ACTION_POWER_DISCONNECTED
                        )
                    }
                Intent.ACTION_SHUTDOWN -> chargingLimiterController.resetOnShutdown()
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == android.view.Display.DEFAULT_DISPLAY) {
                scope.launch { gameTouchController.updatePanelOrientationFromDisplay() }
            }
        }
    }

    private val lightSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val lux = event.values.firstOrNull() ?: return
            val elapsedMs = SystemClock.elapsedRealtime()
            scope.launch { hbmController.onAmbientLux(lux, elapsedMs) }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        config = PartsConfig.get(this)
        saturationController = SaturationController.get(this)
        hbmController = HbmController.get(this)
        thermalController = ThermalController.get(this)
        gameTouchController = GameTouchController.get(this)
        refreshRateController = RefreshRateController.get(this)
        chargingLimiterController = ChargingLimiterController.get(this)

        displayManager = getSystemService(DisplayManager::class.java)
        sensorManager = getSystemService(SensorManager::class.java)
        lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
        screenOn = getSystemService(PowerManager::class.java)?.isInteractive != false

        gameTouchController.setOnActiveChangedListener { active ->
            updateDisplayListener(active)
        }
        hbmController.setOnAutoHbmChangedListener {
            updateLightSensorListener()
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_SWITCHED)
        }
        registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)

        if (config.chargingLimiterSupported) {
            val chargingFilter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_SHUTDOWN)
                addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
                addAction(ChargingLimiterController.ACTION_EVALUATE)
            }
            registerReceiver(chargingReceiver, chargingFilter, Context.RECEIVER_NOT_EXPORTED)
            scope.launch { chargingLimiterController.evaluate(forceWrite = true) }
        }

        updateLightSensorListener()

        if (config.doubleTapToWakeSupported) {
            doubleTapController = DoubleTapController(this, scope).also { it.start() }
        }
        if (config.stylusSupported) {
            stylusController = StylusController.get(this).also { it.start() }
        }

        val needsTaskStack = config.saturationSupported ||
            config.thermalSupported ||
            config.gameTouchSupported ||
            config.perAppRefreshRateSupported
        if (needsTaskStack) {
            runCatching {
                ActivityTaskManager.getService().registerTaskStackListener(taskStackListener)
            }.onFailure { e ->
                Log.e(TAG, "Failed to register TaskStackListener: ${e.message}")
            }
            scope.launch { dispatchForegroundChange() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        hbmController.setOnAutoHbmChangedListener(null)
        hbmController.disposeOnShutdown()
        chargingLimiterController.resetOnShutdown()
        gameTouchController.setOnActiveChangedListener(null)
        doubleTapController?.stop()
        stylusController?.stop()
        updateLightSensorListener(forceOff = true)
        updateDisplayListener(false)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(chargingReceiver) }
        runCatching {
            ActivityTaskManager.getService().unregisterTaskStackListener(taskStackListener)
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun dispatchForegroundChange() {
        val pkg = queryForegroundPackage() ?: return
        if (pkg == lastForegroundPkg) return
        lastForegroundPkg = pkg

        if (config.saturationSupported) saturationController.onForegroundApp(pkg)
        if (config.thermalSupported) thermalController.onForegroundApp(pkg)
        if (config.gameTouchSupported) gameTouchController.onForegroundApp(pkg)
        if (config.perAppRefreshRateSupported) refreshRateController.onForegroundApp(pkg)
    }

    private fun queryForegroundPackage(): String? =
        runCatching {
            ActivityTaskManager.getService().focusedRootTaskInfo?.topActivity?.packageName
        }.getOrNull()

    @Synchronized
    private fun updateDisplayListener(enable: Boolean) {
        val dm = displayManager ?: return
        if (enable && !displayListenerRegistered) {
            dm.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
            displayListenerRegistered = true
        } else if (!enable && displayListenerRegistered) {
            dm.unregisterDisplayListener(displayListener)
            displayListenerRegistered = false
        }
    }

    @Synchronized
    private fun updateLightSensorListener(forceOff: Boolean = false) {
        val sm = sensorManager ?: return
        val sensor = lightSensor ?: return
        val shouldListen =
            !forceOff && screenOn && config.autoHbmSupported && hbmController.autoHbmEnabled.value
        if (shouldListen && !lightListenerRegistered) {
            sm.registerListener(lightSensorListener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            lightListenerRegistered = true
        } else if (!shouldListen && lightListenerRegistered) {
            sm.unregisterListener(lightSensorListener)
            lightListenerRegistered = false
        }
    }

    companion object {
        private const val TAG = "PartsMonitorService"
        private const val TOUCH_RESUME_DELAY_MS = 600L
    }
}
