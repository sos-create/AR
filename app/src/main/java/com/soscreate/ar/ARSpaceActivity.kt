package com.soscreate.ar

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.app.ActivityOptions
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.view.WindowManager
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import kotlin.math.min

class ARSpaceActivity : ComponentActivity(), ARTrackingRuntime.Listener {

    companion object {
        const val EXTRA_URL = "ar_space_url"
        const val EXTRA_APP_PACKAGE = "ar_space_app_package"
        private const val CAMERA_PERMISSION_REQUEST = 702
        private const val PANEL_WIDTH = 960
        private const val PANEL_HEIGHT = 540
    }

    private lateinit var root: FrameLayout
    private lateinit var scene: StereoSceneView
    private lateinit var webView: WebView
    private val handler = Handler(Looper.getMainLooper())
    private var captureRunnable: Runnable? = null
    private var panelBitmap: Bitmap? = null
    private var browserVisible = false
    private var browserLoaded = false
    private var spatialWindowsListener: ((List<VrSpatialWindow>) -> Unit)? = null
    private var arCoreInstallRequested = false
    private var trackingRequestStarted = false

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        hideSystemUi()
        // The AR scene renders its own virtual keyboard. Do not let the phone IME
        // appear over the headset display or resize the VR scene.
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )
        // Upgrade existing installs that still had the browser stored in room coordinates.
        ARSettings.setPanelHeadLocked(this, true)

        root = FrameLayout(this)

        // Keep the WebView attached to a real, visible layout region. A WebView placed outside
        // the parent bounds can stop producing frames on some Android/WebView versions.
        webView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            visibility = View.GONE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mediaPlaybackRequiresUserGesture = true
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (browserVisible) scene.setBrowserKeyboardVisible(true)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (browserVisible) {
                        // Keep the keybed visible while browsing ordinary pages as well as search.
                        scene.setBrowserKeyboardVisible(true)
                        scheduleSnapshot()
                    }
                }
            }
        }

        val displayWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val displayHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val viewWidth = min(displayWidth, (displayHeight * 16f / 9f).toInt())
            .coerceAtLeast(1)
        val viewHeight = (viewWidth * 9f / 16f).toInt().coerceAtLeast(1)
        root.addView(
            webView,
            FrameLayout.LayoutParams(viewWidth, viewHeight, Gravity.CENTER)
        )

        scene = StereoSceneView(this, SceneKind.SPACE)
        root.addView(
            scene,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        VrKeyboardService.setSpatialVisibilityListener { visible ->
            runOnUiThread {
                if (::scene.isInitialized && !isFinishing && !isDestroyed) {
                    scene.setSpatialKeyboardVisible(SpatialPanelController.focusedDisplay(), visible)
                }
            }
        }

        scene.onKeyboardPitchTrackingChanged = { enabled ->
            ARTrackingRuntime.setKeyboardPitchTracking(enabled)
        }
        scene.onExit = { finish() }
        scene.onClosePanel = { finish() }
        scene.onRecenter = {
            if (scene.currentWorldCameraPose() == null) {
                scene.prepareForHeadRecenter()
                ARTrackingRuntime.recenter()
            } else {
                scene.setCameraStatus("Мировая привязка активна · направление комнаты не сбрасывалось")
            }
        }
        scene.onHomeAction = { action ->
            when {
                action.startsWith("app:") -> launchInstalledApp(action.removePrefix("app:"))
                action == "browser" -> openBrowser()
                action == "settings" -> {
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                }
                action == "exit" -> finish()
            }
        }
        scene.onSpatialWindowTap = { displayId, x, y ->
            SpatialPanelController.tap(displayId, x, y)
        }
        scene.onSpatialWindowTouch = { displayId, action, x, y ->
            SpatialPanelController.injectTouch(displayId, action, x, y)
        }
        scene.onSpatialWindowClose = { displayId ->
            SpatialPanelController.closeWindow(displayId)
        }
        scene.onSpatialWindowPoseChanged = { displayId, anchorYaw, anchorPitch, scale, headLocked, anchorX, anchorY, anchorZ ->
            SpatialPanelController.updatePose(displayId, anchorYaw, anchorPitch, scale, headLocked, anchorX, anchorY, anchorZ)
        }
        scene.onSpatialKeyboardText = { displayId, value ->
            if (displayId == StereoSceneView.BROWSER_KEYBOARD_DISPLAY_ID) {
                sendBrowserKeyboardText(value)
            } else {
                // App-window typing is injected into its own virtual display.
                when (value) {
                    "__BACKSPACE__" -> SpatialPanelController.sendKey(displayId, KeyEvent.KEYCODE_DEL)
                    "__ENTER__" -> SpatialPanelController.sendKey(displayId, KeyEvent.KEYCODE_ENTER)
                    else -> SpatialPanelController.sendText(displayId, value)
                }
            }
        }
        spatialWindowsListener = { windows ->
            if (::scene.isInitialized && !isDestroyed) scene.setSpatialWindows(windows)
        }
        SpatialPanelController.addFrameListener(spatialWindowsListener!!)
        scene.setInstalledApps(loadInstalledApps())
        scene.onPanelTap = { x, y -> dispatchWebTap(x, y) }
        scene.onPanelScroll = { verticalDelta ->
            if (browserVisible) {
                val scrollPixels = (-verticalDelta * PANEL_HEIGHT * 1.8f).toInt()
                if (scrollPixels != 0) {
                    webView.evaluateJavascript("window.scrollBy(0, $scrollPixels)", null)
                }
            }
        }

        ARTrackingRuntime.addListener(this)

        val requestedUrl = intent.getStringExtra(EXTRA_URL).orEmpty().trim()
        val initialPackage = intent.getStringExtra(EXTRA_APP_PACKAGE).orEmpty().takeIf { it.isNotBlank() }
        scene.post {
            if (isFinishing || isDestroyed) return@post
            when {
                initialPackage != null -> launchInstalledApp(initialPackage)
                requestedUrl.isNotBlank() -> openBrowser(requestedUrl)
                else -> scene.invalidate()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        ensureHandTracking()
        if (browserVisible) {
            scene.setBrowserKeyboardVisible(true)
            scheduleSnapshot()
        }
    }

    override fun onPause() {
        // Camera tracking is owned by HandTrackingForegroundService. Do not stop it here:
        // virtual-display app windows can take focus while gestures must continue in the scene.
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        captureRunnable?.let { handler.removeCallbacks(it) }
        captureRunnable = null
        ARTrackingRuntime.setKeyboardPitchTracking(false)
        ARTrackingRuntime.removeListener(this)
        ARTrackingRuntime.stop(this)
        webView.stopLoading()
        webView.destroy()
        panelBitmap?.recycle()
        panelBitmap = null
        VrKeyboardService.setSpatialVisibilityListener(null)
        spatialWindowsListener?.let { SpatialPanelController.removeFrameListener(it) }
        spatialWindowsListener = null
        SpatialPanelController.closeAll()
        super.onDestroy()
    }

    private fun scheduleSnapshot() {
        if (!browserVisible || isFinishing || isDestroyed) return
        captureRunnable?.let { handler.removeCallbacks(it) }
        val task = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                capturePanel()
                handler.postDelayed(this, 33L)
            }
        }
        captureRunnable = task
        handler.postDelayed(task, 100L)
    }

    private fun capturePanel() {
        if (!browserVisible || !::webView.isInitialized || webView.width <= 0 || webView.height <= 0) return
        try {
            val bitmap = panelBitmap ?: Bitmap.createBitmap(
                PANEL_WIDTH,
                PANEL_HEIGHT,
                Bitmap.Config.RGB_565
            ).also { panelBitmap = it }

            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            canvas.save()
            canvas.scale(
                PANEL_WIDTH.toFloat() / webView.width.toFloat(),
                PANEL_HEIGHT.toFloat() / webView.height.toFloat()
            )
            webView.draw(canvas)
            canvas.restore()
            scene.setPanelFrame(bitmap)
        } catch (_: IllegalArgumentException) {
            scene.setCameraStatus("Не удалось обновить виртуальную панель")
        } catch (_: RuntimeException) {
            scene.setCameraStatus("Браузер ещё загружает изображение")
        }
    }

    private fun openBrowser(requestedUrl: String? = null) {
        browserVisible = true
        webView.visibility = View.VISIBLE
        scene.setBrowserKeyboardVisible(true)
        scene.clearPanelFrame()

        val requested = requestedUrl?.trim().orEmpty()
        val url = when {
            requested.isBlank() && browserLoaded -> null
            requested.isBlank() -> "https://www.google.com"
            requested.startsWith("https://", ignoreCase = true) ||
                requested.startsWith("http://", ignoreCase = true) -> requested
            else -> "https://$requested"
        }
        if (url != null) {
            browserLoaded = true
            webView.loadUrl(url)
        }
        scheduleSnapshot()
    }

    private fun hideBrowserPanel() {
        browserVisible = false
        scene.setBrowserKeyboardVisible(false)
        captureRunnable?.let(handler::removeCallbacks)
        captureRunnable = null
        webView.stopLoading()
        webView.visibility = View.GONE
        // clearPanelFrame owns and recycles the last rendered bitmap.
        scene.clearPanelFrame()
        panelBitmap = null
    }

    private fun loadInstalledApps(): List<VrAppItem> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcherIntent, 0)
            .asSequence()
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .map {
                VrAppItem(
                    it.loadLabel(packageManager).toString(),
                    it.activityInfo.packageName
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    private fun launchInstalledApp(packageName: String) {
        hideBrowserPanel()
        val app = loadInstalledApps().firstOrNull { it.packageName == packageName }
        val label = app?.label ?: packageName
        SpatialPanelController.openApp(
            activity = this,
            packageName = packageName,
            title = label,
            headYaw = scene.currentHeadYaw(),
            headPitch = scene.currentHeadPitch(),
            cameraPose = scene.currentWorldCameraPose()
        ) { status ->
            scene.setCameraStatus(status)
        }
    }

    /**
     * Inserts text directly into the focused WebView element. This deliberately does not
     * depend on Android IME visibility or KeyCharacterMap (which misses Cyrillic on some ROMs).
     */
    private fun sendBrowserKeyboardText(value: String) {
        if (!browserVisible || !::webView.isInitialized || webView.visibility != View.VISIBLE) return
        val argument = JSONObject.quote(value)
        val script = """
            (function(value) {
                var element = document.activeElement;
                if (!element || element === document.body || element === document.documentElement) return;
                function keyEvent(type, key) {
                    var event = new KeyboardEvent(type, { key: key, bubbles: true, cancelable: true });
                    element.dispatchEvent(event);
                    return event;
                }
                function inputEvent(data, inputType) {
                    var event;
                    try {
                        event = new InputEvent('input', {
                            bubbles: true, data: data, inputType: inputType
                        });
                    } catch (error) {
                        event = new Event('input', { bubbles: true });
                    }
                    element.dispatchEvent(event);
                }
                if (value === '__BACKSPACE__') {
                    keyEvent('keydown', 'Backspace');
                    if (element.isContentEditable) {
                        document.execCommand('delete', false);
                    } else if (typeof element.setRangeText === 'function') {
                        var start = element.selectionStart || 0;
                        var end = element.selectionEnd || start;
                        if (start === end && start > 0) start--;
                        element.setRangeText('', start, end, 'end');
                        inputEvent(null, 'deleteContentBackward');
                    }
                    keyEvent('keyup', 'Backspace');
                    return;
                }
                if (value === '__ENTER__') {
                    var enter = keyEvent('keydown', 'Enter');
                    if (element.tagName === 'TEXTAREA') {
                        var start = element.selectionStart || 0;
                        var end = element.selectionEnd || start;
                        element.setRangeText('\n', start, end, 'end');
                        inputEvent('\n', 'insertLineBreak');
                    } else if (element.isContentEditable) {
                        document.execCommand('insertLineBreak', false);
                    } else if (element.form && !enter.defaultPrevented) {
                        if (typeof element.form.requestSubmit === 'function') element.form.requestSubmit();
                        else element.form.submit();
                    }
                    keyEvent('keyup', 'Enter');
                    return;
                }
                keyEvent('keydown', value);
                if (element.isContentEditable) {
                    document.execCommand('insertText', false, value);
                } else if (typeof element.setRangeText === 'function') {
                    var start = element.selectionStart || 0;
                    var end = element.selectionEnd || start;
                    element.setRangeText(value, start, end, 'end');
                    inputEvent(value, 'insertText');
                } else {
                    document.execCommand('insertText', false, value);
                }
                keyEvent('keyup', value);
            })(""" + argument + """);
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    private fun dispatchWebTap(x: Float, y: Float) {
        if (!browserVisible || !::webView.isInitialized || webView.width <= 0 || webView.height <= 0) return

        webView.requestFocus()
        val px = x.coerceIn(0f, 1f) * webView.width
        val py = y.coerceIn(0f, 1f) * webView.height
        val now = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, px, py, 0)
        val up = MotionEvent.obtain(now, now + 55L, MotionEvent.ACTION_UP, px, py, 0)
        try {
            webView.dispatchTouchEvent(down)
            webView.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    @Suppress("DEPRECATION")
    private fun ensureHandTracking() {
        if (trackingRequestStarted) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
            return
        }
        val rotation = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            display?.rotation ?: android.view.Surface.ROTATION_0
        } else {
            (getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.rotation
        }
        val availability = runCatching { com.google.ar.core.ArCoreApk.getInstance().checkAvailability(this) }
            .getOrNull()
        if (availability?.isTransient == true) {
            handler.postDelayed({ ensureHandTracking() }, 650L)
            return
        }
        if (availability?.isSupported == true) {
            try {
                val installStatus = com.google.ar.core.ArCoreApk.getInstance()
                    .requestInstall(this, !arCoreInstallRequested)
                if (installStatus == com.google.ar.core.ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    arCoreInstallRequested = true
                    scene.setCameraStatus("Android предлагает установить системный AR-компонент. После возврата AR Headset продолжит запуск автоматически.")
                    return
                }
                trackingRequestStarted = true
                ARTrackingRuntime.start(this, rotation, useArCore = true)
                return
            } catch (error: Throwable) {
                scene.setCameraStatus("ARCore недоступен: ${error.message ?: "ошибка"} · использую 3DoF")
            }
        } else {
            scene.setCameraStatus("На этом устройстве ARCore недоступен · экран будет закреплён по ориентации 3DoF, без компенсации перемещения")
        }
        trackingRequestStarted = true
        runCatching { ARTrackingRuntime.start(this, rotation, useArCore = false) }
            .onFailure { scene.setCameraStatus("Не удалось запустить службу отслеживания: ${it.message}") }
    }

    override fun onTrackingFrame(bitmap: Bitmap) {
        if (::scene.isInitialized && !isDestroyed) scene.setCameraFrame(bitmap)
        else if (!bitmap.isRecycled) bitmap.recycle()
    }

    override fun onTrackingInput(input: HandInput) {
        if (::scene.isInitialized && !isDestroyed) scene.onHandInput(input)
    }

    override fun onTrackingPose(yaw: Float, pitch: Float, roll: Float) {
        if (::scene.isInitialized && !isDestroyed) {
            scene.setHeadPose(yaw, pitch, roll)
            scene.setWorldCameraPose(ARTrackingRuntime.currentWorldPose())
        }
    }

    override fun onTrackingWorldPose(pose: WorldCameraPose) {
        // Room rotation is intentionally not applied to the scene. The active keyboard
        // receives pitch-only head movement from HeadPoseTracker.
    }

    override fun onTrackingCameraStatus(status: String) {
        if (::scene.isInitialized && !isDestroyed) scene.setCameraStatus(status)
    }

    override fun onTrackingGestureStatus(status: String) {
        if (::scene.isInitialized && !isDestroyed) scene.setGestureStatus(status)
    }

    @Deprecated("Deprecated in Android SDK; required for runtime camera permission callback")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                ensureHandTracking()
            } else {
                scene.setCameraStatus("Нет доступа к камере: жесты отключены")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            scene.prepareForHeadRecenter()
            ARTrackingRuntime.recenter()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_BACK) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
