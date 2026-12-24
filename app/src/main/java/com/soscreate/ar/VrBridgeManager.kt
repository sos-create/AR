package com.soscreate.ar

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.FileKeyProvider
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.NetworkInterface
import java.util.concurrent.Executors

/**
 * Boots the privileged VR display host from this APK using Android Wireless Debugging.
 * No Shizuku/Termux/ADB APK is installed; Android itself still requires the user to
 * enable Wireless Debugging and authorize this app once.
 */
object VrBridgeManager {
    private const val PREFS = "vr_bridge_settings"
    private const val KEY_HOST = "host"
    private const val KEY_PORT = "connect_port"
    private const val ADB_KEY_FILE = "vr_bridge/adbkey"
    private const val PACKAGE = "com.soscreate.ar"
    private const val PROCESS_NAME = "ar_vrbridge"
    private const val ENTRY_CLASS = "com.soscreate.ar.VrPanelHostDaemon"

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AR-ADB-Bridge").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var connecting = false

    data class PairingSettings(
        val host: String,
        val pairingPort: Int,
        val pairingCode: String,
        val connectPort: Int
    )

    fun suggestedHost(): String = runCatching {
        val interfaces = mutableListOf<NetworkInterface>()
        val enumeration = NetworkInterface.getNetworkInterfaces()
        while (enumeration != null && enumeration.hasMoreElements()) {
            interfaces += enumeration.nextElement()
        }
        val ordered = interfaces.sortedBy { if (it.name.startsWith("wlan", true)) 0 else 1 }
        for (network in ordered) {
            val addresses = network.inetAddresses
            while (addresses.hasMoreElements()) {
                val address = addresses.nextElement()
                if (address is java.net.Inet4Address &&
                    !address.isLoopbackAddress &&
                    !address.isLinkLocalAddress &&
                    address.isSiteLocalAddress
                ) return@runCatching address.hostAddress
            }
        }
        "127.0.0.1"
    }.getOrDefault("127.0.0.1")

    fun savedSettings(context: Context): Pair<String, Int>? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val host = prefs.getString(KEY_HOST, null)?.takeIf { it.isNotBlank() } ?: return null
        val port = prefs.getInt(KEY_PORT, 0).takeIf { it in 1..65535 } ?: return null
        return host to port
    }

    fun pairAndStart(
        context: Context,
        settings: PairingSettings,
        callback: (String?) -> Unit
    ) {
        if (settings.host.isBlank()) {
            callback("Укажи IP-адрес телефона из раздела «Беспроводная отладка».")
            return
        }
        if (settings.pairingPort !in 1..65535 || settings.connectPort !in 1..65535) {
            callback("Порт должен быть числом от 1 до 65535.")
            return
        }
        if (!settings.pairingCode.matches(Regex("[0-9]{6}"))) {
            callback("Код сопряжения должен состоять из шести цифр.")
            return
        }
        runWorker(callback) {
            val app = context.applicationContext
            val keyProvider = keyProvider(app)
            val pairing = AdbClient.pairTls(
                host = settings.host,
                port = settings.pairingPort,
                pairingCode = settings.pairingCode,
                keyProvider = keyProvider
            )
            pairing.getOrElse { throw IllegalStateException("ADB-сопряжение не прошло: ${it.message}", it) }
            connectAndStart(app, settings.host, settings.connectPort, keyProvider)
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_HOST, settings.host)
                .putInt(KEY_PORT, settings.connectPort)
                .apply()
        }
    }

    fun ensureStarted(context: Context, callback: (String?) -> Unit) {
        val saved = savedSettings(context)
        if (saved == null) {
            callback("Сначала подключи встроенный мост AR: включи «Беспроводную отладку» в настройках Android и выполни сопряжение в главном меню AR.")
            return
        }
        if (VrBridgeProvider.currentBinder() != null) {
            callback(null)
            return
        }
        runWorker(callback) {
            connectAndStart(context.applicationContext, saved.first, saved.second, keyProvider(context))
        }
    }

    private fun runWorker(callback: (String?) -> Unit, work: () -> Unit) {
        synchronized(this) {
            if (connecting) {
                main.post { callback("Подключение системного моста уже выполняется.") }
                return
            }
            connecting = true
        }
        worker.execute {
            val error = runCatching { work(); null }
                .getOrElse { it.message ?: it.javaClass.simpleName }
            synchronized(this) { connecting = false }
            main.post { callback(error) }
        }
    }

    private fun keyProvider(context: Context): FileKeyProvider {
        val keyFile = File(context.filesDir, ADB_KEY_FILE)
        keyFile.parentFile?.mkdirs()
        return FileKeyProvider(
            keyFile = keyFile,
            identityComment = "AR-Headset"
        )
    }

    private fun connectAndStart(
        context: Context,
        host: String,
        port: Int,
        keyProvider: FileKeyProvider
    ) {
        if (VrBridgeProvider.currentBinder() != null) return

        runBlocking {
            AdbClient.connectTls(host, port, keyProvider).use { client ->
                val identity = client.shell("id")
                val identityText = identity.stdoutText + identity.stderrText
                if (!identityText.contains("uid=2000")) {
                    throw IllegalStateException("Беспроводная отладка подключилась, но Android не выдал ADB shell UID. Ответ: ${identityText.trim()}")
                }

                val currentBinder = VrBridgeProvider.currentBinder()
                if (currentBinder != null) return@use

                val pathResult = client.shell("pm path $PACKAGE")
                val apkPath = pathResult.stdoutText.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("package:") }
                    ?.removePrefix("package:")
                    ?.takeIf { it.startsWith("/") && it.endsWith(".apk") && !it.contains("'") && !it.contains(" ") }
                    ?: throw IllegalStateException("Не удалось получить путь к установленному AR Headset. Переустанови основной APK.")

                val startCommand = "oldPid=\$(pidof $PROCESS_NAME 2>/dev/null); " +
                    "if [ -n \"\$oldPid\" ]; then kill \$oldPid 2>/dev/null; sleep 1; fi; " +
                    "nohup env CLASSPATH='$apkPath' /system/bin/app_process -Djava.class.path='$apkPath' " +
                    "/system/bin --nice-name=$PROCESS_NAME $ENTRY_CLASS >/dev/null 2>&1 </dev/null & " +
                    "echo bridge-start-requested"
                val startResult = client.shell(startCommand)
                if (startResult.exitCode != 0 || !startResult.stdoutText.contains("bridge-start-requested")) {
                    throw IllegalStateException(
                        "Не удалось запустить встроенный системный мост: ${(startResult.stderrText + startResult.stdoutText).trim()}"
                    )
                }
            }
        }

        // The shell process calls our exported, shell-only ContentProvider and transfers its Binder.
        repeat(40) {
            if (VrBridgeProvider.currentBinder() != null) return
            Thread.sleep(250)
        }
        throw IllegalStateException(
            "ADB подключился, но системный мост не ответил. Проверь поддержку виртуальных дисплеев прошивкой Android."
        )
    }
}
