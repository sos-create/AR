package com.soscreate.ar

import android.Manifest
import android.app.role.RoleManager
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat

class StereoActivity : ComponentActivity() {

    private lateinit var scene: StereoSceneView
    private lateinit var headTracker: HeadPoseTracker
    private var cameraFeed: CameraFeed? = null

    companion object {
        private const val CAMERA_PERMISSION_REQUEST = 701
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        hideSystemUi()

        scene = StereoSceneView(this, SceneKind.HOME)
        scene.onExit = { exitToAndroidHome() }
        scene.onRecenter = { scene.prepareForHeadRecenter(); headTracker.recenter() }
        scene.onHomeAction = { action -> handleHomeAction(action) }
        scene.setInstalledApps(loadInstalledApps())
        setContentView(scene)

        headTracker = HeadPoseTracker(this, onPose = { yaw, pitch, roll ->
            scene.setHeadPose(yaw, pitch, roll)
        })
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

    private fun handleHomeAction(action: String) {
        when {
            action == "browser" -> {
                startActivity(
                    Intent(this, ARSpaceActivity::class.java)
                        .putExtra(ARSpaceActivity.EXTRA_URL, "https://www.google.com")
                )
            }
            action == "settings" -> finish()
            action == "exit" -> exitToAndroidHome()
            action.startsWith("app:") -> {
                val packageName = action.removePrefix("app:")
                if (packageManager.getLaunchIntentForPackage(packageName) == null) {
                    scene.setCameraStatus("Приложение больше недоступно")
                    scene.setInstalledApps(loadInstalledApps())
                } else {
                    // Keep the phone's physical screen in AR Space; the selected app is
                    // launched on its own Shizuku virtual display from that scene.
                    startActivity(
                        Intent(this, ARSpaceActivity::class.java)
                            .putExtra(ARSpaceActivity.EXTRA_APP_PACKAGE, packageName)
                    )
                }
            }
        }
    }

    private fun exitToAndroidHome() {
        val roleManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(RoleManager::class.java)
        } else {
            null
        }
        val isDefaultHome = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            roleManager?.isRoleHeld(RoleManager.ROLE_HOME) == true

        if (isDefaultHome) {
            runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        } else {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            runCatching { startActivity(homeIntent) }
        }
        finish()
    }

    override fun onResume() {
        super.onResume()
        headTracker.start()
        ensureCamera()
    }

    override fun onPause() {
        cameraFeed?.stop()
        headTracker.stop()
        super.onPause()
    }

    override fun onDestroy() {
        cameraFeed?.close()
        cameraFeed = null
        super.onDestroy()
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
                { status -> scene.setCameraStatus(status) },
                { status -> scene.setGestureStatus(status) }
            )
        }
        cameraFeed?.start()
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
                ensureCamera()
            } else {
                scene.setCameraStatus("Нет доступа к камере: фоновые режимы доступны, жесты отключены")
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
            headTracker.recenter()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_BACK) {
            exitToAndroidHome()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
