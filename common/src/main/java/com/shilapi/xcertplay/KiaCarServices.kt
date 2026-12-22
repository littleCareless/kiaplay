package com.shilapi.xcertplay

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.shilapi.xcertplay.hud.KiaVehiclePlatform
import java.lang.reflect.Proxy
import java.io.File

/** Optional observers, never app-focus owners. Missing OEM/system APIs do not block CarPlay. */
internal object KiaCarServices {
    private val main = Handler(Looper.getMainLooper())
    private var car: Any? = null
    private var generation = 0
    private val remove = mutableListOf<() -> Unit>()
    @Volatile private var driving = "not connected"
    @Volatile private var focus = "not connected"
    @Volatile private var connected = false
    fun start(context: Context) {
        if (!KiaVehiclePlatform.detected() || car != null) return
        val token = ++generation
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (generation != token) return
                connected = true
                observe(token)
            }
            override fun onServiceDisconnected(name: ComponentName) {
                if (generation == token) { connected=false; driving="disconnected"; focus="disconnected" }
            }
        }
        runCatching {
            val type = Class.forName("android.car.Car")
            val created = type.getMethod("createCar", Context::class.java, ServiceConnection::class.java, Handler::class.java)
                .invoke(null, context.applicationContext, connection, main) ?: return
            car = created
            type.getMethod("connect").invoke(created)
        }.onFailure {
            driving = "unavailable: ${reason(it)}"; focus = driving
            stopConnection()
        }
    }
    private fun observe(token: Int) {
        val current = car ?: return
        fun manager(service: String): Any = current.javaClass.getMethod("getCarManager", String::class.java)
            .invoke(current, service) ?: error("service unavailable")
        runCatching {
            val service = current.javaClass.getField("CAR_DRIVING_STATE_SERVICE").get(null) as String
            val manager = manager(service)
            val listenerType = Class.forName("android.car.drivingstate.CarDrivingStateManager\$CarDrivingStateEventListener")
            val listener = listener(listenerType) { args ->
                if (generation == token) driving = "event=${eventValue(args.firstOrNull())}"
            }
            manager.javaClass.getMethod("registerListener", listenerType).invoke(manager, listener)
            remove += { manager.javaClass.getMethod("unregisterListener", listenerType).invoke(manager, listener) }
            val event = manager.javaClass.getMethod("getCurrentCarDrivingState").invoke(manager)
            driving = "subscribed event=${eventValue(event)}"
        }.onFailure { driving = "unavailable: ${reason(it)}" }
        runCatching {
            val manager = manager("app_focus")
            val listenerType = Class.forName("android.car.CarAppFocusManager\$OnAppFocusChangedListener")
            val listener = listener(listenerType) { args ->
                if (generation == token) focus = "type=${args.getOrNull(0)} active=${args.getOrNull(1)}"
            }
            val register = manager.javaClass.getMethod("addFocusListener",listenerType,Int::class.javaPrimitiveType)
            // Public constants verified in SDK30 android.car.jar; listeners only, no requestAppFocus.
            register.invoke(manager,listener,1); register.invoke(manager,listener,2)
            remove += { manager.javaClass.getMethod("removeFocusListener",listenerType).invoke(manager,listener) }
            focus = "subscribed navigation/voice (initial owner unknown)"
        }.onFailure { focus = "unavailable: ${reason(it)}" }
    }
    private fun listener(type: Class<*>, event: (Array<out Any?>) -> Unit): Any =
        Proxy.newProxyInstance(type.classLoader,arrayOf(type)) { proxy,method,args ->
            when(method.name) {
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "KiaPlay platform observer"
                else -> { event(args ?: emptyArray()); null }
            }
        }
    private fun eventValue(event: Any?): Any? = event?.let {
        listOf("eventValue","drivingState").firstNotNullOfOrNull { field ->
            runCatching { it.javaClass.getField(field).get(it) as? Int }.getOrNull()
        }
    }
    private fun reason(error: Throwable): String = (error.cause ?: error).javaClass.simpleName
    fun stop() {
        generation++
        remove.forEach { runCatching(it) }; remove.clear()
        stopConnection()
        connected=false; driving="stopped"; focus="stopped"
    }
    private fun stopConnection() {
        car?.let { runCatching { it.javaClass.getMethod("disconnect").invoke(it) } }
        car=null
    }
    fun report(): String = buildString {
        appendLine("CarService observers: connected=$connected driving=$driving appFocus=$focus")
        val names=listOf("android.car.CarProjectionManager","android.extension.car.CarSystemManager",
            "android.extension.car.CarTMSManager","android.extension.car.CarBLEManager",
            "android.extension.car.CarCameraManager","android.extension.car.CarInfoManagerEx")
        for(name in names) appendLine("$name present="+runCatching {Class.forName(name,false,KiaCarServices::class.java.classLoader)}.isSuccess)
        appendLine("EVS binary installed="+File("/system/bin/android.automotive.evs.manager@1.0").isFile+"; camera IDs/streams not probed")
        appendLine("No projection runner registered without a verified signature API; no TMS/SOS/VIN/reset/upgrade commands issued")
    }
}
