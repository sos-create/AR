package com.soscreate.ar

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.Keep
import java.util.concurrent.ConcurrentHashMap

/** Shell-identity service: creates trusted virtual displays and injects input into them. */
@Keep
class VrPanelHostService : IVrPanelHost.Stub {
    @Volatile private var baseContext: Context? = null
    private val displays = ConcurrentHashMap<Int, VirtualDisplay>()
    @Volatile private var errorText: String = ""

    constructor() : super()

    @Keep
    constructor(context: Context) : super() {
        baseContext = context
    }

    private fun appContext(): Context {
        baseContext?.let { return it }
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val activityThread = activityThreadClass.getMethod("systemMain").invoke(null)
        val systemContext = activityThreadClass.getMethod("getSystemContext").invoke(activityThread) as Context
        baseContext = systemContext
        return systemContext
    }

    override fun createDisplay(name: String, width: Int, height: Int, densityDpi: Int, surface: Surface): Int {
        return try {
            if (Build.VERSION.SDK_INT < 30) {
                errorText = "Для доверенных окон требуется Android 11 или новее"
                return -1
            }
            require(surface.isValid) { "Поверхность захвата кадра недействительна" }
            var flags = FLAG_PUBLIC or FLAG_PRESENTATION or FLAG_OWN_CONTENT_ONLY or
                FLAG_SUPPORTS_TOUCH or FLAG_DESTROY_CONTENT_ON_REMOVAL
            // Android 13 introduced the public/trusted display flags used by Pocket XR.
            if (Build.VERSION.SDK_INT >= 33) {
                flags = flags or FLAG_TRUSTED or FLAG_OWN_DISPLAY_GROUP or
                    FLAG_ALWAYS_UNLOCKED or FLAG_TOUCH_FEEDBACK_DISABLED
            }
            if (Build.VERSION.SDK_INT >= 34) flags = flags or FLAG_OWN_FOCUS
            val manager = appContext().getSystemService(DisplayManager::class.java)
                ?: error("DisplayManager недоступен")
            val virtual = manager.createVirtualDisplay(
                name.take(60),
                width.coerceIn(480, 1280),
                height.coerceIn(270, 720),
                densityDpi.coerceIn(120, 420),
                surface,
                flags
            ) ?: error("Android не создал виртуальный дисплей")
            val displayId = virtual.display.displayId
            displays.put(displayId, virtual)?.release()
            setImeFallbackPolicy(displayId)
            errorText = ""
            displayId
        } catch (e: Throwable) {
            errorText = "${e.javaClass.simpleName}: ${e.message ?: "ошибка создания виртуального дисплея"}"
            -1
        }
    }

    override fun lastError(): String = errorText

    override fun launch(displayId: Int, packageName: String, activityName: String): String {
        return try {
            require(displays.containsKey(displayId)) { "Виртуальный экран уже закрыт" }
            require(packageName.matches(Regex("[A-Za-z0-9_.]+"))) { "Некорректный пакет приложения" }
            val fullActivity = if (activityName.startsWith(".")) packageName + activityName else activityName
            require(fullActivity.startsWith(packageName)) { "Некорректное имя Activity" }

            // Match the system-shell launch path used by spatial desktop implementations.
            // This preserves the app's normal task while placing it on the requested display.
            val process = Runtime.getRuntime().exec(
                arrayOf(
                    "/system/bin/am", "start", "--user", "current",
                    "--display", displayId.toString(),
                    "-a", Intent.ACTION_MAIN,
                    "-c", Intent.CATEGORY_LAUNCHER,
                    "-f", "0x10A00000",
                    "-n", "$packageName/$fullActivity"
                )
            )
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            val output = (stdout + "\n" + stderr).trim()
            if (exitCode == 0 && !output.contains("Error:", ignoreCase = true) &&
                !output.contains("Exception", ignoreCase = true)
            ) "" else output.ifBlank { "am start завершился с кодом $exitCode" }
        } catch (e: Throwable) {
            "${e.javaClass.simpleName}: ${e.message ?: "не удалось запустить приложение на виртуальном дисплее"}"
        }
    }

    override fun injectTouch(displayId: Int, action: Int, x: Float, y: Float, downTime: Long): String {
        return try {
            require(displays.containsKey(displayId)) { "Окно приложения уже закрыто" }
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(
                if (downTime > 0L) downTime else now,
                now,
                action,
                x.coerceIn(0f, 1279f),
                y.coerceIn(0f, 719f),
                0
            )
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                InputEvent::class.java.getDeclaredMethod("setDisplayId", Int::class.javaPrimitiveType).apply {
                    isAccessible = true
                }.invoke(event, displayId)
                val inputManagerClass = Class.forName("android.hardware.input.InputManager")
                val getInstance = inputManagerClass.getDeclaredMethod("getInstance").apply { isAccessible = true }
                val inputManager = getInstance.invoke(null)
                val inject = inputManagerClass.methods.firstOrNull {
                    it.name == "injectInputEvent" && it.parameterTypes.size == 2
                } ?: error("InputManager.injectInputEvent недоступен")
                val accepted = inject.invoke(inputManager, event, 0) as? Boolean ?: false
                if (accepted) "" else "Android отклонил касание для виртуального окна"
            } finally {
                event.recycle()
            }
        } catch (e: Throwable) {
            "${e.javaClass.simpleName}: ${e.message ?: "не удалось передать касание"}"
        }
    }

    private fun setImeFallbackPolicy(displayId: Int) {
        runCatching {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val binder = serviceManager.getDeclaredMethod("getService", String::class.java)
                .invoke(null, "window") as? android.os.IBinder ?: return
            val windowManagerClass = Class.forName("android.view.IWindowManager")
            val stubClass = windowManagerClass.declaredClasses.first { it.simpleName == "Stub" }
            val windowManager = stubClass.getMethod("asInterface", android.os.IBinder::class.java)
                .invoke(null, binder)
            if (Build.VERSION.SDK_INT >= 31) {
                val method = windowManager.javaClass.methods.firstOrNull {
                    it.name == "setDisplayImePolicy" && it.parameterTypes.size == 2
                }
                method?.invoke(windowManager, displayId, IME_POLICY_FALLBACK_DISPLAY)
            } else {
                val method = windowManager.javaClass.methods.firstOrNull {
                    it.name == "setShouldShowIme" && it.parameterTypes.size == 2
                }
                method?.invoke(windowManager, displayId, false)
            }
        }
    }

    override fun releaseDisplay(displayId: Int) {
        runCatching { displays.remove(displayId)?.release() }
    }

    override fun destroy() {
        displays.keys.toList().forEach { releaseDisplay(it) }
        System.exit(0)
    }

    private companion object {
        const val FLAG_PUBLIC = 1
        const val FLAG_PRESENTATION = 1 shl 1
        const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        const val FLAG_TRUSTED = 1 shl 10
        const val FLAG_OWN_DISPLAY_GROUP = 1 shl 11
        const val FLAG_ALWAYS_UNLOCKED = 1 shl 12
        const val FLAG_TOUCH_FEEDBACK_DISABLED = 1 shl 13
        const val FLAG_OWN_FOCUS = 1 shl 14
        const val IME_POLICY_FALLBACK_DISPLAY = 1
    }
}
