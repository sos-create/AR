package com.soscreate.ar

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat

class ARSpaceActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URL = "ar_space_url"
        private const val CAMERA_PERMISSION_REQUEST = 702
        private const val PANEL_WIDTH = 1280
        private const val PANEL_HEIGHT = 720
    }

    private lateinit var root: FrameLayout
    private lateinit var scene: StereoSceneView
    private lateinit var webView: WebView
    private lateinit var headTracker: HeadPoseTracker

    private val handler = Handler(Looper.getMainLooper())
    private var cameraFeed: CameraFeed? = null
    private var captureRunnable: Runnable? = null

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        hideSystemUi()

        root = FrameLayout(this)
        scene = StereoSceneView(this, SceneKind.SPACE)
        root.addView(
            scene,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        webView = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    scheduleSnapshot()
                }
            }
        }

        // The WebView is a first-party virtual browser panel, not a capture of arbitrary apps.
        val panelParams = FrameLayout.LayoutParams(PANEL_WIDTH, PANEL_HEIGHT)
        panelParams.leftMargin = resources.displayMetrics.widthPixels + PANEL_WIDTH
        root.addView(webView, panelParams)

        setContentView(root)

        scene.onExit = { finish() }
        scene.onRecenter = { headTracker.recenter() }
        scene.onPanelTap = { x, y -> dispatchWebTap(x, y) }

        headTracker = HeadPoseTracker(this) { yaw, pitch, roll ->
            scene.setHeadPose(yaw, pitch, roll)
        }

        var url = intent.getStringExtra(EXTRA_URL) ?: "https://www.google.com"
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            url = "https://" + url
        }
        webView.loadUrl(url)
        webView.post {
            webView.measure(
                View.MeasureSpec.makeMeasureSpec(PANEL_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PANEL_HEIGHT, View.MeasureSpec.EXACTLY)
            )
            webView.layout(0, 0, PANEL_WIDTH, PANEL_HEIGHT)
            scheduleSnapshot()
        }
    }

    override fun onResume() {
        super.onResume()
        headTracker.start()
        webView.onResume()
        ensureCamera()
        scheduleSnapshot()
    }

    override fun onPause() {
        cameraFeed?.stop()
        headTracker.stop()
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        captureRunnable?.let { handler.removeCallbacks(it) }
        cameraFeed?.close()
        cameraFeed = null
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private fun scheduleSnapshot() {
        captureRunnable?.let { handler.removeCallbacks(it) }
        val task = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                capturePanel()
                handler.postDelayed(this, 280L)
            }
        }
        captureRunnable = task
        handler.postDelayed(task, 250L)
    }

    private fun capturePanel() {
        if (!::webView.isInitialized || webView.width <= 0 || webView.height <= 0) return
        runCatching {
            val bitmap = android.graphics.Bitmap.createBitmap(
                PANEL_WIDTH,
                PANEL_HEIGHT,
                android.graphics.Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            webView.draw(canvas)
            scene.setPanelFrame(bitmap)
        }
    }

    private fun dispatchWebTap(x: Float, y: Float) {
        if (!::webView.isInitialized) return
        val px = x * PANEL_WIDTH
        val py = y * PANEL_HEIGHT
        val now = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, px, py, 0)
        val up = MotionEvent.obtain(now, now + 55L, MotionEvent.ACTION_UP, px, py, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun ensureCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
            return
        }

        if (cameraFeed == null) {
            cameraFeed = CameraFeed(
                this,
                this,
                { bitmap -> scene.setCameraFrame(bitmap) },
                { input -> scene.post { scene.onHandInput(input) } },
                { status -> scene.setCameraStatus(status) }
            )
        }
        cameraFeed?.start()
    }

    @Deprecated("Deprecated in Android SDK; required for runtime camera permission callback")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CAMERA_PERMISSION_REQUEST) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                ensureCamera()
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
            headTracker.recenter()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
