package com.soscreate.ar

import android.app.AlertDialog
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {

    companion object {
        private const val REQUEST_BACKGROUND = 501
        private const val REQUEST_HOME_ROLE = 502
    }

    private val pageColor = Color.rgb(8, 10, 20)
    private val cardColor = Color.rgb(19, 23, 39)
    private val accentColor = Color.rgb(139, 124, 255)
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = pageColor
        window.navigationBarColor = pageColor
        buildScreen()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(pageColor)
            isFillViewport = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(32))
        }
        scroll.addView(content)
        setContentView(scroll)

        val title = TextView(this).apply {
            text = "AR HEADSET"
            textSize = 29f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }
        content.addView(title)

        val subtitle = TextView(this).apply {
            text = "Телефон превращается в стерео-экран для VR-очков"
            textSize = 14f
            setTextColor(Color.rgb(173, 180, 203))
            setPadding(0, dp(7), 0, dp(18))
        }
        content.addView(subtitle)

        addCard(
            "Быстрый запуск",
            "Два квадратных изображения для линз, управление поворотом головы и жестами."
        )
        addButton("Запустить VR-режим") {
            startActivity(Intent(this, StereoActivity::class.java))
        }
        addButton("VR-пространство с окнами Android-приложений") {
            startActivity(Intent(this, ARSpaceActivity::class.java))
        }
        addButton("Установить / настроить Shizuku для окон") {
            val installed = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (installed != null) {
                startActivity(installed)
            } else {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://shizuku.rikka.app/download/")
                    )
                )
            }
        }
        addCard(
            "Настоящие окна приложений в VR",
            "Чтобы запускать браузер, мессенджеры и другие сторонние Android-приложения прямо в стереосцене, установи Shizuku. На Android 11 и новее включи «Для разработчиков → Отладка по Wi‑Fi», запусти Shizuku через беспроводное сопряжение и выдай AR Headset разрешение. После этого открой VR-пространство и выбери приложения в быстром меню. После перезагрузки телефона службу Shizuku обычно нужно запускать снова."
        )
        addButton("Смешанный режим: камера + виртуальное окно 16:9") {
            askForUrl()
        }
        addButton("Запустить установленное приложение в системном окне") {
            showInstalledApps()
        }

        addButton("Включить VR-клавиатуру в настройках Android") {
            runCatching { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }
        addButton("Выбрать VR-клавиатуру для всех приложений") {
            val inputManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            inputManager.showInputMethodPicker()
        }
        addButton("Сделать AR Headset главным лаунчером") {
            requestHomeRole()
        }
        addButton("Калибровать мои руки для управления") {
            AlertDialog.Builder(this)
                .setTitle("Калибровка рук владельца")
                .setMessage("Покажи обе ладони целиком задней камере и держи их в кадре около 3–5 секунд. Приложение сохранит геометрию костей левой и правой руки и будет игнорировать руки, которые не совпадают с профилем. Это фильтр, а не биометрическая защита.")
                .setPositiveButton("Начать калибровку") { _, _ ->
                    ARSettings.requestOwnerHandCalibration(this)
                    startActivity(Intent(this, StereoActivity::class.java))
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
        addButton("Выйти из AR Headset / сменить главный лаунчер") {
            runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }

        addCard(
            "Изображение и окружение",
            "Выбери, что будет видно вокруг виртуальной панели. Камера нужна также для распознавания рук."
        )
        val modeNames = listOf(
            "Смешанный фон: камера + виртуальные окна",
            "Тёмный фон",
            "Звёздное пространство",
            "Синий фон",
            "Собственная картинка"
        )
        val modeValues = listOf(
            BackgroundMode.CAMERA,
            BackgroundMode.DARK,
            BackgroundMode.STARS,
            BackgroundMode.BLUE,
            BackgroundMode.IMAGE
        )
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                modeNames
            )
            setSelection(modeValues.indexOf(ARSettings.backgroundMode(this@MainActivity)).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    ARSettings.setBackgroundMode(this@MainActivity, modeValues[position])
                }
            }
        }
        content.addView(spinner, matchWrap().apply { topMargin = dp(8) })

        addButton("Выбрать изображение для фона") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(intent, REQUEST_BACKGROUND)
        }

        addCard(
            "Оптика и кадрирование",
            "Настройка под расстояние между линзами и размер видимого изображения. По умолчанию берётся нижняя часть кадра камеры. Все параметры ниже автоматически сохраняются на телефоне и восстанавливаются после перезапуска приложения."
        )
        addSlider(
            "Размер изображения в линзе",
            70,
            115,
            (ARSettings.lensScale(this) * 100f).toInt(),
            " %"
        ) { ARSettings.setLensScale(this, it / 100f) }

        addSlider(
            "Расстояние между центрами линз",
            44,
            56,
            (ARSettings.lensSpacing(this) * 100f).toInt(),
            " % ширины экрана"
        ) { ARSettings.setLensSpacing(this, it / 100f) }

        addSlider(
            "Сдвиг кадра камеры между глазами (псевдостерео)",
            0,
            9,
            (ARSettings.eyeShift(this) * 100f).toInt(),
            " %"
        ) { ARSettings.setEyeShift(this, it / 100f) }

        addSlider(
            "Смещение кадра к нижней части",
            0,
            100,
            (ARSettings.cropY(this) * 100f).toInt(),
            " %"
        ) { ARSettings.setCropY(this, it / 100f) }

        addCard(
            "VR-клавиатура",
            "После включения AR Headset Keyboard в настройках Android выбери её через системный переключатель клавиатур. Она работает как обычная системная клавиатура: вводит текст в поля браузера и других приложений. Раскладка продублирована для левой и правой линзы, поддерживает русский и английский языки."
        )
        addCard(
            "Управление",
            "Курсор — кончик указательного пальца. Клик — быстро коснуться большим и указательным пальцами два раза; удержание — второе касание оставить зажатым. В центре окна удержание двигает его, у края — изменяет размер. Потеря руки из кадра отменяет удержание. Быстрое меню приложений: правая рука, мизинец, безымянный и средний согнуты, указательный вверх, большой горизонтально; удерживать 3 секунды. В меню выбирается приложение двойным касанием. Кулак прокручивает страницу, большой палец вверх центрирует взгляд, V-жест выходит из VR."
        )
        val note = TextView(this).apply {
            text = "Важно: отслеживание головы использует датчики телефона и даёт 3DoF без отслеживания перемещения тела. Сторонние приложения могут открываться отдельными изогнутыми стереопанелями через Shizuku и доверенные виртуальные экраны Android; требуется Android 11+ и активная служба Shizuku. Окна можно закреплять относительно направления головы или пространства, перемещать за верхнюю полосу и менять размер за нижний правый угол. Это программная стереопроекция на экран телефона, а не аппаратный XR-композитор; точность привязки ограничена датчиками телефона."
            textSize = 13f
            setTextColor(Color.rgb(184, 190, 211))
            setPadding(0, dp(8), 0, dp(4))
        }
        content.addView(note)
    }

    private fun addCard(heading: String, description: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardColor, 18)
            setPadding(dp(16), dp(15), dp(16), dp(14))
        }
        val title = TextView(this).apply {
            text = heading
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        val body = TextView(this).apply {
            text = description
            textSize = 13f
            setTextColor(Color.rgb(174, 181, 205))
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(title)
        card.addView(body)
        content.addView(card, matchWrap().apply {
            topMargin = dp(20)
            bottomMargin = dp(8)
        })
    }

    private fun addButton(label: String, onClick: () -> Unit) {
        val button = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            background = rounded(accentColor, 14)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { onClick() }
        }
        content.addView(button, matchWrap().apply { topMargin = dp(9) })
    }

    private fun addSlider(
        label: String,
        minimum: Int,
        maximum: Int,
        initial: Int,
        suffix: String,
        onChange: (Int) -> Unit
    ) {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val labelView = TextView(this).apply {
            text = label + ": " + initial + suffix
            textSize = 14f
            setTextColor(Color.WHITE)
        }
        val seek = SeekBar(this).apply {
            max = maximum - minimum
            progress = (initial - minimum).coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
            thumbTintList = android.content.res.ColorStateList.valueOf(accentColor)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = minimum + progress
                    labelView.text = label + ": " + value + suffix
                    if (fromUser) onChange(value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
        wrapper.addView(labelView)
        wrapper.addView(seek)
        content.addView(wrapper, matchWrap())
    }

    private fun askForUrl() {
        val input = EditText(this).apply {
            setSingleLine(true)
            hint = "https://example.com"
            setText("https://www.google.com")
            setTextColor(Color.WHITE)
        }
        AlertDialog.Builder(this)
            .setTitle("Открыть сайт в AR-панели")
            .setView(input)
            .setPositiveButton("Открыть") { _, _ ->
                var url = input.text.toString().trim()
                if (url.isNotBlank()) {
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        url = "https://" + url
                    }
                    startActivity(
                        Intent(this, ARSpaceActivity::class.java)
                            .putExtra(ARSpaceActivity.EXTRA_URL, url)
                    )
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showInstalledApps() {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }

        if (apps.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage("Не удалось получить список приложений.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val labels = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Приложения телефона")
            .setItems(labels) { _, index ->
                val selectedPackage = apps[index].activityInfo.packageName
                val launch = packageManager.getLaunchIntentForPackage(selectedPackage)
                if (launch != null) {
                    runCatching {
                        val metrics = resources.displayMetrics
                        val marginX = (metrics.widthPixels * 0.06f).toInt()
                        val marginY = (metrics.heightPixels * 0.06f).toInt()
                        val bounds = Rect(
                            marginX,
                            marginY,
                            metrics.widthPixels - marginX,
                            metrics.heightPixels - marginY
                        )
                        val supportsFreeform = packageManager.hasSystemFeature(
                            PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT
                        )
                        if (supportsFreeform) {
                            val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
                            startActivity(launch, options.toBundle())
                        } else {
                            AlertDialog.Builder(this)
                                .setMessage("Эта прошивка не объявляет поддержку свободных окон Android. Приложение откроется обычным отдельным экраном.")
                                .setPositiveButton("Открыть") { _, _ -> startActivity(launch) }
                                .setNegativeButton("Отмена", null)
                                .show()
                        }
                    }.onFailure { runCatching { startActivity(launch) } }
                }
            }
            .setNegativeButton("Закрыть", null)
            .setMessage("Запрашивается запуск в свободном системном окне. Режим зависит от поддержки окон Android на телефоне; встроить любое стороннее приложение в VR-панель обычное Android-приложение не может.")
            .show()
    }

    private fun requestHomeRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val manager = getSystemService(RoleManager::class.java)
            if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if (manager.isRoleHeld(RoleManager.ROLE_HOME)) {
                    AlertDialog.Builder(this)
                        .setMessage("AR Headset уже выбран главным лаунчером.")
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    startActivityForResult(
                        manager.createRequestRoleIntent(RoleManager.ROLE_HOME),
                        REQUEST_HOME_ROLE
                    )
                }
            }
        } else {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    @Deprecated("Deprecated in Android SDK; retained for document-picker compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_BACKGROUND && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ARSettings.setBackgroundUri(this, uri.toString())
            ARSettings.setBackgroundMode(this, BackgroundMode.IMAGE)
            buildScreen()
        }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
