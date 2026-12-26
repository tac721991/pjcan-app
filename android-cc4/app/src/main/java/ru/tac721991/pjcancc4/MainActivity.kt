package ru.tac721991.pjcancc4

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** First APK: isolated diagnostic screen. No configuration writes or network access. */
@SuppressLint("MissingPermission")
class MainActivity : Activity(), BleClient.Listener {
    private lateinit var client: BleClient
    private lateinit var status: TextView
    private lateinit var versionText: TextView
    private lateinit var scanButton: Button
    private lateinit var disconnectButton: Button
    private lateinit var queryButton: Button
    private lateinit var deviceList: LinearLayout
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private val devices = LinkedHashMap<String, Button>()
    private val entries = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    private val bg = Color.rgb(16, 23, 32)
    private val panel = Color.rgb(27, 38, 51)
    private val muted = Color.rgb(159, 177, 194)
    private val accent = Color.rgb(93, 224, 203)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun text(value: String, size: Float, color: Int = Color.WHITE): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color) }
    private fun column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun action(label: String, click: () -> Unit): Button =
        Button(this).apply { text = label; isAllCaps = false; setOnClickListener { click() } }
    private fun buttonRow(vararg buttons: Button): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (b in buttons) addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = BleClient(this, this)
        val root = column().apply {
            setBackgroundColor(bg)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val heading = text("PJCAN CC4", 24f).apply { setTypeface(typeface, Typeface.BOLD) }
        head.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(text("BLE диагностика  •  v0.1.0", 13f, muted))
        root.addView(head)

        val content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = column().apply {
            setBackgroundColor(panel)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        status = text("Отключено", 21f, muted)
        versionText = text("Версия PJCAN  —", 19f)
        left.addView(status)
        left.addView(versionText)
        scanButton = action("Найти PJCAN") { checkPermissionsAndScan() }
        disconnectButton = action("Отключить / отменить") { client.disconnect() }
        queryButton = action("Запросить версию") { client.requestVersion() }
        left.addView(scanButton)
        left.addView(queryButton)
        left.addView(disconnectButton)
        left.addView(text("Найденные устройства", 14f, muted))
        deviceList = column()
        val deviceScroll = ScrollView(this).apply { addView(deviceList) }
        left.addView(deviceScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        left.addView(text("Только запрос версии. Настройки адаптера и команды автомобилю не отправляются.", 12f, muted))
        content.addView(left, LinearLayout.LayoutParams(0, -1, 4f).apply { marginEnd = dp(12) })

        val right = column().apply {
            setBackgroundColor(panel)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        right.addView(text("Журнал обмена", 19f))
        logText = text("", 12f, Color.rgb(209, 224, 235)).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        logScroll = ScrollView(this).apply { addView(logText); isFillViewport = true }
        right.addView(logScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        right.addView(buttonRow(action("Копировать") { copyLog() }, action("Очистить") {
            entries.clear(); logText.text = ""
        }))
        content.addView(right, LinearLayout.LayoutParams(0, -1, 6f))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        setContentView(root)
        state(BleClient.State.IDLE)
        log("PJCAN CC4 0.1.0, Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        log("Устройство: ${Build.MANUFACTURER} ${Build.MODEL}")
        log("Перед тестом отключи PJCAN от телефона и nRF Connect.")
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun checkPermissionsAndScan() {
        val missing = requiredPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 100)
        else startScan()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 100) return
        if (requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) startScan()
        else log("Разрешения Bluetooth / поиска устройств не предоставлены.")
    }

    private fun startScan() {
        devices.clear()
        deviceList.removeAllViews()
        versionText.text = "Версия PJCAN  —"
        client.scan()
    }

    override fun found(device: BluetoothDevice, name: String, rssi: Int) {
        val address = device.address
        val title = "$name  •  $rssi dBm\n$address"
        val existing = devices[address]
        if (existing != null) existing.text = title
        else {
            log("Найден $name, RSSI=$rssi dBm")
            val b = action(title) {
                versionText.text = "Версия PJCAN  —"
                deviceList.removeAllViews()
                devices.clear()
                client.connect(device)
            }
            devices[address] = b
            deviceList.addView(b)
        }
    }

    override fun state(state: BleClient.State) {
        status.text = when (state) {
            BleClient.State.IDLE -> "Отключено"
            BleClient.State.SCANNING -> "Поиск устройств…"
            BleClient.State.CONNECTING -> "Подключение…"
            BleClient.State.DISCOVERING -> "Обнаружение GATT…"
            BleClient.State.MTU -> "Согласование MTU…"
            BleClient.State.SUBSCRIBING -> "Подписка Notify…"
            BleClient.State.READY -> "Подключено • готово"
            BleClient.State.QUERYING -> "Ожидание версии…"
        }
        status.setTextColor(if (state == BleClient.State.READY) accent else muted)
        scanButton.isEnabled = state == BleClient.State.IDLE
        disconnectButton.isEnabled = state != BleClient.State.IDLE
        queryButton.isEnabled = state == BleClient.State.READY
    }

    override fun version(version: String) {
        versionText.text = "Версия PJCAN  $version"
        versionText.setTextColor(accent)
    }

    override fun log(message: String) {
        entries.addLast("${clock.format(Date())}  $message")
        while (entries.size > 500) entries.removeFirst()
        logText.text = entries.joinToString("\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun copyLog() {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
            ClipData.newPlainText("PJCAN CC4", entries.joinToString("\n"))
        )
        Toast.makeText(this, "Журнал скопирован", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        if (::client.isInitialized) client.disconnect()
        super.onDestroy()
    }
}
