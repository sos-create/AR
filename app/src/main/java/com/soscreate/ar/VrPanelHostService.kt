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
            val flags = FLAG_PUBLIC or FLAG_PRESENTATION or FLAG_OWN_CONTENT_ONLY or
                FLAG_SUPPORTS_TOUCH or FLAG_TRUSTED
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
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(android.content.ComponentName(packageName, fullActivity))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            val options = android.app.ActivityOptions.makeBasic()
            options.setLaunchDisplayId(displayId)
            appContext().startActivity(intent, options.toBundle())
            ""
        } catch (e: Throwable) {
            // Compatibility fallback for OEM builds where startActivity from a UserService context is rejected.
            runCatching {
                val fullActivity = if (activityName.startsWith(".")) packageName + activityName else activityName
                val process = Runtime.getRuntime().exec(
                    arrayOf("/system/bin/am", "start", "--display", displayId.toString(), "-n", "$packageName/$fullActivity")
                )
                val output = process.inputStream.bufferedReader().use { it.readText() }
                val exit = process.waitFor()
                if (exit == 0 && !output.contains("Error:", ignoreCase = true)) "" else output.ifBlank {
                    "am start завершился с кодом $exit"
                }
            }.getOrElse { "${e.javaClass.simpleName}: ${e.message ?: it.message}" }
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
        const val FLAG_TRUSTED = 1 shl 10
    }
}
