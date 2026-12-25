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
    private var previousInputMethod: String? = null
    private var inputMethodChangedByBridge = false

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
            // The virtual display is the essential part. The bundled IME is optional:
            // a vendor ROM may refuse to switch keyboards, but must not prevent the app
            // itself from appearing as a spatial window.
            if (displays.size == 1) {
                runCatching { activateSpatialInputMethod() }
                    .onFailure { errorText = "Окно создано; клавиатура AR не активировалась: ${it.message}" }
            }
            runCatching { setImeFallbackPolicy(displayId) }
            if (errorText.isBlank()) errorText = ""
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

    override fun injectKey(
        displayId: Int,
        action: Int,
        keyCode: Int,
        metaState: Int,
        repeat: Int,
        downTime: Long
    ): String = runCatching {
        require(displays.containsKey(displayId)) { "Виртуальный экран уже закрыт" }
        val now = SystemClock.uptimeMillis()
        val event = android.view.KeyEvent(
            if (downTime > 0L) downTime else now,
            now,
            action,
            keyCode,
            repeat,
            metaState,
            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            0,
            InputDevice.SOURCE_KEYBOARD
        )
        injectInput(event, displayId, "key ${android.view.KeyEvent.keyCodeToString(keyCode)}")
            ?: ""
    }.getOrElse { "${it.javaClass.simpleName}: ${it.message ?: "не удалось передать клавишу"}" }

    override fun injectText(displayId: Int, text: String): String = runCatching {
        require(displays.containsKey(displayId)) { "Виртуальный экран уже закрыт" }
        require(text.length <= 256) { "Слишком длинная строка для одного ввода" }
        if (text.isEmpty()) return ""
        val events = android.view.KeyCharacterMap.load(
            android.view.KeyCharacterMap.VIRTUAL_KEYBOARD
        ).getEvents(text.toCharArray()) ?: return@runCatching "Раскладка Android не поддерживает эти символы"
        events.forEach { event ->
            val error = injectInput(event, displayId, "text input")
            if (error != null) return@runCatching error
        }
        ""
    }.getOrElse { "${it.javaClass.simpleName}: ${it.message ?: "не удалось ввести текст"}" }

    override fun focusDisplay(displayId: Int): String = runCatching {
        require(displays.containsKey(displayId)) { "Виртуальный экран уже закрыт" }
        val taskManager = systemInterface("activity_task", "android.app.IActivityTaskManager")
        val focusTop = taskManager.javaClass.methods.firstOrNull {
            it.name == "focusTopTask" && it.parameterTypes.size == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        if (focusTop != null) {
            focusTop.invoke(taskManager, displayId)
        } else {
            // Android 11 fallback: focus the top root task on this display.
            val rootMethod = taskManager.javaClass.methods.firstOrNull {
                (it.name == "getAllRootTaskInfosOnDisplay" || it.name == "getAllStackInfosOnDisplay") &&
                    it.parameterTypes.size == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
            } ?: error("Android не предоставляет список задач виртуального дисплея")
            val roots = rootMethod.invoke(taskManager, displayId) as? List<*>
                ?: error("На виртуальном дисплее пока нет запущенных задач")
            val top = roots.firstOrNull() ?: error("На виртуальном дисплее пока нет запущенных задач")
            val ids = readField(top, "taskIds") as? IntArray
            val taskId = ids?.lastOrNull()
                ?: readField(top, "taskId") as? Int
                ?: error("Не удалось определить верхнюю задачу виртуального дисплея")
            val setFocused = taskManager.javaClass.methods.firstOrNull {
                it.name == "setFocusedTask" && it.parameterTypes.size == 1
            } ?: error("Android не предоставляет setFocusedTask")
            setFocused.invoke(taskManager, taskId)
        }
        ""
    }.getOrElse { "${it.javaClass.simpleName}: ${it.message ?: "не удалось передать фокус виртуальному окну"}" }

    private fun readField(target: Any, name: String): Any? =
        runCatching { target.javaClass.getField(name).get(target) }.getOrNull()
            ?: runCatching { target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target) }.getOrNull()

    private fun systemInterface(serviceName: String, interfaceName: String): Any {
        val manager = Class.forName("android.os.ServiceManager")
        val binder = manager.getDeclaredMethod("getService", String::class.java)
            .invoke(null, serviceName) as? android.os.IBinder
            ?: error("Системная служба $serviceName недоступна")
        val stub = Class.forName("${interfaceName}\$Stub")
        return stub.getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
            ?: error("Не удалось подключить интерфейс $interfaceName")
    }

    private fun injectInput(event: InputEvent, displayId: Int, what: String): String? {
        return try {
            InputEvent::class.java.getDeclaredMethod("setDisplayId", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }
                .invoke(event, displayId)
            val managerClass = Class.forName("android.hardware.input.InputManager")
            val getInstance = managerClass.getDeclaredMethod("getInstance").apply { isAccessible = true }
            val manager = getInstance.invoke(null)
            val inject = managerClass.methods.firstOrNull {
                it.name == "injectInputEvent" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[0] == InputEvent::class.java
            } ?: error("InputManager.injectInputEvent недоступен")
            val accepted = inject.invoke(manager, event, 0) as? Boolean ?: false
            if (accepted) null else "Android отклонил $what на виртуальном дисплее $displayId"
        } catch (e: Throwable) {
            "${e.javaClass.simpleName}: ${e.message ?: "системный ввод недоступен"}"
        } finally {
            if (event is MotionEvent) event.recycle()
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
            injectInput(event, displayId, "касание") ?: ""
        } catch (e: Throwable) {
            "${e.javaClass.simpleName}: ${e.message ?: "не удалось передать касание"}"
        }
    }

    private fun runSystemCommand(vararg command: String): String {
        val process = Runtime.getRuntime().exec(command)
        val stdout = process.inputStream.bufferedReader().use { it.readText() }
        val stderr = process.errorStream.bufferedReader().use { it.readText() }
        val exitCode = process.waitFor()
        val output = (stdout + "\n" + stderr).trim()
        check(exitCode == 0) {
            "${command.joinToString(" ")} завершилась с кодом $exitCode: $output"
        }
        return output
    }

    /**
     * Temporarily selects the APK-bundled IME while spatial windows are open.
     * Its input surface is transparent; the actual keybed is drawn by StereoSceneView.
     */
    private fun activateSpatialInputMethod() {
        if (inputMethodChangedByBridge) return
        val current = runSystemCommand("/system/bin/settings", "get", "secure", "default_input_method").trim()
        if (current == VR_INPUT_METHOD) return
        previousInputMethod = current.takeIf { it.isNotBlank() && it != "null" }
        runSystemCommand("/system/bin/ime", "enable", VR_INPUT_METHOD)
        try {
            runSystemCommand("/system/bin/ime", "set", VR_INPUT_METHOD)
            inputMethodChangedByBridge = true
        } catch (error: Throwable) {
            previousInputMethod?.let { previous ->
                runCatching { runSystemCommand("/system/bin/ime", "set", previous) }
            }
            previousInputMethod = null
            throw error
        }
    }

    /** Restore the user's former phone keyboard when the last VR app window closes. */
    private fun restorePreviousInputMethod() {
        if (!inputMethodChangedByBridge) return
        val current = runCatching {
            runSystemCommand("/system/bin/settings", "get", "secure", "default_input_method").trim()
        }.getOrNull()
        if (current == VR_INPUT_METHOD) {
            previousInputMethod?.takeIf { it.isNotBlank() }?.let { previous ->
                runCatching { runSystemCommand("/system/bin/ime", "set", previous) }
            }
            runCatching { runSystemCommand("/system/bin/ime", "disable", VR_INPUT_METHOD) }
        }
        previousInputMethod = null
        inputMethodChangedByBridge = false
    }

    private fun setImeFallbackPolicy(displayId: Int) {
        // Keep IME_POLICY_LOCAL: DISPLAY_IME_POLICY_HIDE also prevents Android from creating
        // the InputConnection. VrKeyboardService hides only its own view, while AR draws the keybed.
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
                method?.invoke(windowManager, displayId, IME_POLICY_LOCAL)
            } else {
                val method = windowManager.javaClass.methods.firstOrNull {
                    it.name == "setShouldShowIme" && it.parameterTypes.size == 2
                }
                method?.invoke(windowManager, displayId, true)
            }
        }
    }

    override fun releaseDisplay(displayId: Int) {
        runCatching { displays.remove(displayId)?.release() }
        if (displays.isEmpty()) restorePreviousInputMethod()
    }

    override fun destroy() {
        displays.keys.toList().forEach { releaseDisplay(it) }
        System.exit(0)
    }

    private companion object {
        const val VR_INPUT_METHOD = "com.soscreate.ar/.VrKeyboardService"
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
        const val IME_POLICY_LOCAL = 0
    }
}
