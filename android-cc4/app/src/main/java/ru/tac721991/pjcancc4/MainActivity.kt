package ru.tac721991.pjcancc4

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Foreground telemetry, native BLE diagnostics, and manual onboard-display controls. */
@SuppressLint("MissingPermission")
class MainActivity : Activity(), BleClient.Listener {
    private lateinit var client: BleClient
    private lateinit var status: TextView
    private lateinit var versionText: TextView
    private lateinit var scanButton: Button
    private lateinit var disconnectButton: Button
    private lateinit var queryButton: Button
    private lateinit var snapshotButton: Button
    private lateinit var liveButton: Button
    private lateinit var modeText: TextView
    private lateinit var deviceList: LinearLayout
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var board: ScrollView
    private lateinit var dashboard: DashboardView
    private lateinit var connection: ScrollView
    private lateinit var connectionStatus: TextView
    private lateinit var savedText: TextView
    private lateinit var retryText: TextView
    private lateinit var savedConnectButton: Button
    private lateinit var forgetButton: Button
    private lateinit var autoSwitch: Switch
    private val pageButtons = mutableListOf<Button>()
    private var selectedPage = 0
    private val prefs by lazy { getSharedPreferences("pjcan_connection", MODE_PRIVATE) }
    private var savedAddress: String? = null
    private var savedName: String? = null
    private val reconnect = ReconnectPolicy { savedAddress }
    private var retryPending = false
    private var candidateAddress: String? = null
    private var candidateName: String? = null
    private var verifiedVersion = false
    private var verifiedDevice = false
    private var autoReadPending = false
    private var openDashboardOnVerified = false
    private var readyAt = 0L
    private var stableRecorded = false
    private var permissionAction: (() -> Unit)? = null
    private val retry = Runnable {
        retryPending = false
        updateButtons()
        updateConnectionInfo()
        if (currentState == BleClient.State.IDLE && permissionsGranted()) {
            reconnect.target?.let { connectRemembered(it, false) }
        }
    }
    private val initialRead = Runnable {
        if (reconnect.foreground && autoReadPending && currentState == BleClient.State.READY && !active) {
            autoReadPending = false
            log("Автоматический запуск телеметрии")
            startRead(true, false)
        }
    }
    private lateinit var journal: LinearLayout
    private lateinit var controls: ScrollView
    private lateinit var controlStatus: TextView
    private lateinit var controlResult: TextView
    private lateinit var checkControlButton: Button
    private val controlButtons = mutableListOf<Button>()
    private val holdControlButtons = mutableListOf<Button>()
    private var copyingLog = false
    private val devices = LinkedHashMap<String, Button>()
    private val entries = ArrayDeque<String>()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var journalRefreshPending = false
    private val journalRefresh = Runnable {
        journalRefreshPending = false
        if (::journal.isInitialized && journal.visibility == View.VISIBLE) renderJournal()
    }
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)
    private val shortClock = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private val cards = mutableMapOf<Protocol.Query, Pair<TextView, TextView>>()
    private var currentState = BleClient.State.IDLE
    private var active = false
    private var live = false

    private val bg = Color.rgb(10, 17, 26)
    private val panel = Color.rgb(22, 33, 47)
    private val surface = Color.rgb(31, 47, 64)
    private val muted = Color.rgb(164, 184, 201)
    private val accent = Color.rgb(93, 224, 203)
    private val amber = Color.rgb(255, 190, 100)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun text(value: String, size: Float, color: Int = Color.WHITE): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color) }
    private fun column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun rounded(color: Int, radius: Int = 9) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun action(label: String, click: () -> Unit): Button =
        Button(this).apply {
            text = label; isAllCaps = false; textSize = 15f
            minHeight = dp(48); minimumHeight = dp(48)
            setPadding(dp(6), dp(3), dp(6), dp(3))
            background = rounded(surface)
            backgroundTintList = ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
                intArrayOf(panel, Color.rgb(57, 91, 108), surface))
            setTextColor(ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(muted, Color.WHITE)))
            setOnClickListener { click() }
        }
    private fun buttonRow(vararg buttons: Button): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((i, b) in buttons.withIndex()) addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i > 0) marginStart = dp(6)
            })
        }
    private fun LinearLayout.addAction(b: Button) {
        addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = BleClient(this, this)
        savedAddress = prefs.getString("address", null)?.takeIf { android.bluetooth.BluetoothAdapter.checkBluetoothAddress(it) }
        savedName = prefs.getString("name", null)
        reconnect.enabled = prefs.getBoolean("auto_connect", true)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = column().apply {
            setBackgroundColor(bg)
            setPadding(dp(13), dp(8), dp(13), dp(8))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val brand = column().apply {
            addView(text("PJCAN  /  CC4", 21f).apply { setTypeface(typeface, Typeface.BOLD) })
            addView(text("MAZDA 3 BK", 11f, muted).apply { letterSpacing = 0.08f })
        }
        head.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val headingStatus = column().apply { gravity = Gravity.END }
        status = text("Отключено", 15f, muted)
        versionText = text("v0.4.0", 11f, muted)
        headingStatus.addView(status)
        headingStatus.addView(versionText)
        head.addView(headingStatus)
        root.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        val labels = listOf("Обзор", "Данные", "БК / часы", "Связь", "Журнал")
        labels.forEachIndexed { index, label -> pageButtons.add(action(label) { showPage(index) }) }
        root.addView(buttonRow(*pageButtons.toTypedArray()))
        modeText = text("Данные ещё не получены", 12f, muted)
        root.addView(modeText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(7) })

        val body = FrameLayout(this)
        dashboard = DashboardView(this)
        body.addView(dashboard, FrameLayout.LayoutParams(-1, -1))
        val boardColumns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val a = column()
        val b = column()
        boardColumns.addView(a, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(7) })
        boardColumns.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        addCard(a, Protocol.Query.ENGINE, "Двигатель")
        addCard(a, Protocol.Query.FUEL, "Расход топлива")
        addCard(a, Protocol.Query.MOVEMENT, "Движение")
        addCard(a, Protocol.Query.DEVICE, "Адаптер")
        addCard(b, Protocol.Query.CLIMATE, "Климат")
        addCard(b, Protocol.Query.DOORS, "Двери")
        addCard(b, Protocol.Query.TEMPERATURE, "Температура")
        addCard(b, Protocol.Query.SENSORS, "Сигналы")
        board = ScrollView(this).apply { addView(boardColumns); isFillViewport = true }
        body.addView(board, FrameLayout.LayoutParams(-1, -1))

        controls = createControlPage()
        body.addView(controls, FrameLayout.LayoutParams(-1, -1))
        controls.visibility = View.GONE
        connection = createConnectionPage()
        body.addView(connection, FrameLayout.LayoutParams(-1, -1))
        connection.visibility = View.GONE

        journal = column().apply {
            background = rounded(panel)
            setPadding(dp(9), dp(7), dp(9), dp(7))
        }
        logText = text("", 12f, Color.rgb(209, 224, 235)).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(false)
        }
        logScroll = ScrollView(this).apply { addView(logText); isFillViewport = true }
        journal.addView(text("Последние 36 строк • копирование всего журнала (до 700 строк)", 12f, muted))
        journal.addView(logScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        journal.addView(buttonRow(action("Копировать") { copyLog() }, action("Очистить") {
            entries.clear(); logText.text = ""
        }))
        body.addView(journal, FrameLayout.LayoutParams(-1, -1))
        journal.visibility = View.GONE
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        state(BleClient.State.IDLE)
        showPage(if (savedAddress == null) 3 else 0)
        onboardControls(false, false, false, "Запусти наблюдение на стоящем автомобиле.")
        log("PJCAN CC4 0.4.0, Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        log("Перед тестом отключи PJCAN от телефона и nRF Connect.")
    }

    private fun createConnectionPage(): ScrollView {
        val columns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = column().apply {
            background = rounded(panel, 15)
            setPadding(dp(15), dp(12), dp(15), dp(12))
        }
        left.addView(text("Подключение", 20f).apply { setTypeface(typeface, Typeface.BOLD) })
        connectionStatus = text("Отключено", 15f, muted)
        left.addView(connectionStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        savedConnectButton = action("Подключить сохранённый") {
            val address = savedAddress ?: return@action
            cancelRetry()
            withPermissions { reconnect.resume(); connectRemembered(address, true) }
        }
        scanButton = action("Найти PJCAN") { checkPermissionsAndScan() }
        disconnectButton = action("Отключить / отменить") {
            reconnect.pause()
            cancelRetry()
            candidateAddress = null
            autoReadPending = false
            uiHandler.removeCallbacks(initialRead)
            client.disconnect()
            updateConnectionInfo()
        }
        for (button in listOf(savedConnectButton, scanButton, disconnectButton)) left.addAction(button)
        deviceList = column()
        left.addView(deviceList)

        val right = column().apply {
            background = rounded(panel, 15)
            setPadding(dp(15), dp(12), dp(15), dp(12))
        }
        right.addView(text("Автоподключение", 20f).apply { setTypeface(typeface, Typeface.BOLD) })
        autoSwitch = Switch(this).apply {
            text = "При открытии приложения"
            setTextColor(Color.WHITE)
            textSize = 15f
            minHeight = dp(48)
            isChecked = reconnect.enabled
            setOnCheckedChangeListener { _, checked ->
                reconnect.enabled = checked
                prefs.edit().putBoolean("auto_connect", checked).apply()
                cancelRetry()
                if (checked) {
                    reconnect.resume()
                    scheduleReconnect(true)
                }
                updateButtons()
                updateConnectionInfo()
            }
        }
        right.addView(autoSwitch)
        savedText = text("", 14f, muted)
        retryText = text("", 13f, muted)
        right.addView(savedText)
        right.addView(retryText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        forgetButton = action("Забыть сохранённый PJCAN") {
            cancelRetry()
            reconnect.pause()
            savedAddress = null
            savedName = null
            prefs.edit().remove("address").remove("name").apply()
            log("Сохранённый PJCAN удалён")
            updateButtons()
            updateConnectionInfo()
        }
        right.addAction(forgetButton)
        right.addView(text("Чтение данных", 18f).apply { setTypeface(typeface, Typeface.BOLD) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(13) })
        queryButton = action("Запросить версию") {
            autoReadPending = false
            uiHandler.removeCallbacks(initialRead)
            client.requestVersion()
        }
        snapshotButton = action("Считать снимок") { startRead(false, true) }
        liveButton = action("Наблюдение") {
            if (active) client.stopTelemetry() else startRead(true, true)
        }
        for (button in listOf(queryButton, snapshotButton, liveButton)) right.addAction(button)
        right.addView(text("При новом соединении чтение начинается автоматически. В фоне BLE освобождается. Команды БК не повторяются.", 12f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        columns.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10) })
        columns.addView(right, LinearLayout.LayoutParams(0, -2, 1f))
        return ScrollView(this).apply { addView(columns); isFillViewport = true }
    }

    private fun updateConnectionInfo() {
        if (!::savedText.isInitialized || !::retryText.isInitialized) return
        val selected = savedAddress?.let { "${savedName ?: "PJCAN"}\n$it" } ?: "Устройство ещё не сохранено"
        if (savedText.text.toString() != selected) savedText.text = selected
        val hint = when {
            !reconnect.enabled -> "Автоподключение выключено"
            savedAddress == null -> "Выбери PJCAN при первом подключении"
            reconnect.paused -> "Приостановлено до ручного подключения"
            !permissionsGranted() -> "Нажми «Подключить сохранённый» и разреши Bluetooth"
            retryPending -> "Ожидаем повторного подключения…"
            else -> "Автоподключение только при открытом приложении"
        }
        if (retryText.text.toString() != hint) retryText.text = hint
    }

    private fun cancelRetry() {
        uiHandler.removeCallbacks(retry)
        retryPending = false
    }

    private fun scheduleReconnect(immediate: Boolean = false) {
        if (retryPending || currentState != BleClient.State.IDLE || reconnect.target == null || !permissionsGranted()) {
            updateConnectionInfo()
            return
        }
        val wait = if (immediate) 0L else reconnect.nextDelayMs()
        retryPending = true
        updateButtons()
        log("Автоподключение: ${if (wait == 0L) "сейчас" else "через ${wait / 1000} сек."}")
        uiHandler.postDelayed(retry, wait)
        updateConnectionInfo()
    }

    private fun prepareConnection(address: String, name: String, manual: Boolean) {
        cancelRetry()
        candidateAddress = address
        candidateName = name
        verifiedVersion = false
        verifiedDevice = false
        stableRecorded = false
        autoReadPending = true
        openDashboardOnVerified = manual
        readyAt = 0L
        clearReadings()
        if (address == savedAddress) {
            if (manual) reconnect.resume()
        } else reconnect.pause()
    }

    private fun connectRemembered(address: String, manual: Boolean) {
        if (!reconnect.foreground || currentState != BleClient.State.IDLE || address != savedAddress) return
        prepareConnection(address, savedName ?: "PJCAN", manual)
        log("${if (manual) "Подключение" else "Автоподключение"} к сохранённому PJCAN $address")
        client.connectSaved(address)
    }

    private fun rememberVerifiedDevice() {
        val address = candidateAddress ?: return
        if (!verifiedVersion || verifiedDevice || !reconnect.foreground) return
        verifiedDevice = true
        val changed = savedAddress != address || savedName != candidateName
        savedAddress = address
        savedName = candidateName
        if (changed) {
            prefs.edit().putString("address", address).putString("name", candidateName).apply()
            reconnect.resume()
            log("PJCAN проверен и сохранён для автоподключения: $address")
        }
        updateButtons()
        updateConnectionInfo()
        if (openDashboardOnVerified && selectedPage == 3) showPage(0)
        openDashboardOnVerified = false
    }

    private fun addCard(parent: LinearLayout, query: Protocol.Query, heading: String) {
        val c = column().apply {
            background = rounded(panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        c.addView(text(heading, 16f).apply { setTypeface(typeface, Typeface.BOLD) })
        val value = text("—", 15f, muted)
        val updated = text("Нет данных", 11f, muted)
        c.addView(value, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        c.addView(updated, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        cards[query] = value to updated
        parent.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
    }

    private fun clearReadings() {
        if (::dashboard.isInitialized) dashboard.clear()
        for ((value, updated) in cards.values) {
            value.text = "—"; value.setTextColor(muted); updated.text = "Нет данных"
        }
    }

    private fun createControlPage(): ScrollView {
        val layout = column().apply {
            background = rounded(panel)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        controlStatus = text("Запусти наблюдение на стоящем автомобиле.", 14f, muted)
        layout.addView(controlStatus)
        checkControlButton = action("Проверить модель БК") { client.checkOnboard() }
        layout.addAction(checkControlButton)
        controlResult = text("Команды ещё не отправлялись", 13f, muted)
        layout.addView(controlResult, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        val group = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val clock = column().apply { background = rounded(bg); setPadding(dp(8), dp(7), dp(8), dp(7)) }
        val trip = column().apply { background = rounded(bg); setPadding(dp(8), dp(7), dp(8), dp(7)) }
        group.addView(clock, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        group.addView(trip, LinearLayout.LayoutParams(0, -2, 1f))
        layout.addView(group, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        fun command(button: Protocol.OnboardButton, label: String = button.title): Button = action(label) {
            client.pressOnboard(button)
        }.also { if (button.longPress) holdControlButtons.add(it) else controlButtons.add(it) }
        clock.addView(text("Штатные часы", 17f).apply { setTypeface(typeface, Typeface.BOLD) })
        clock.addAction(command(Protocol.OnboardButton.CLOCK, "CLOCK · часы"))
        clock.addAction(command(Protocol.OnboardButton.HOLD_CLOCK, "Уд. CLOCK · настройка"))
        clock.addView(buttonRow(command(Protocol.OnboardButton.HOURS, "H · часы +"), command(Protocol.OnboardButton.MINUTES, "M · минуты +")),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        clock.addAction(command(Protocol.OnboardButton.FORMAT))
        clock.addView(text("После уд. CLOCK дождись мигания часов.", 12f, muted))
        trip.addView(text("Бортовой компьютер", 17f).apply { setTypeface(typeface, Typeface.BOLD) })
        trip.addAction(command(Protocol.OnboardButton.HOLD_INFO, "Уд. INFO · вход в БК"))
        trip.addAction(command(Protocol.OnboardButton.INFO, "INFO · следующий показатель"))
        trip.addView(text("Уд. INFO — из режима часов. Если БК уже открыт, удержание INFO может сбросить расход. Для перелистывания — INFO.", 12f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        layout.addView(text("Используй только на стоянке. Действия удержания выполняются с задержкой. Записи настроек PJCAN нет.", 12f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        return ScrollView(this).apply { addView(layout); isFillViewport = true }
    }

    override fun onboardControls(canCheck: Boolean, canSend: Boolean, canHold: Boolean, status: String) {
        if (!::checkControlButton.isInitialized) return
        checkControlButton.isEnabled = canCheck
        controlButtons.forEach { it.isEnabled = canSend }
        holdControlButtons.forEach { it.isEnabled = canHold }
        if (controlStatus.text.toString() != status) controlStatus.text = status
        controlStatus.setTextColor(if (canSend) accent else muted)
    }

    override fun onboardResult(message: String) {
        if (::controlResult.isInitialized) controlResult.text = message
    }

    private fun showPage(page: Int) {
        selectedPage = page
        dashboard.visibility = if (page == 0) View.VISIBLE else View.GONE
        board.visibility = if (page == 1) View.VISIBLE else View.GONE
        controls.visibility = if (page == 2) View.VISIBLE else View.GONE
        connection.visibility = if (page == 3) View.VISIBLE else View.GONE
        journal.visibility = if (page == 4) View.VISIBLE else View.GONE
        pageButtons.forEachIndexed { i, b ->
            b.backgroundTintList = ColorStateList.valueOf(if (page == i) accent else surface)
            b.setTextColor(if (page == i) bg else Color.WHITE)
        }
        uiHandler.removeCallbacks(journalRefresh)
        journalRefreshPending = false
        if (page == 4) renderJournal()
    }

    private fun startRead(continuous: Boolean, changePage: Boolean = true) {
        autoReadPending = false
        uiHandler.removeCallbacks(initialRead)
        clearReadings()
        modeText.text = "Чтение…"
        if (changePage) showPage(0)
        client.startTelemetry(continuous)
        if (!active) modeText.text = "Чтение не начато — см. журнал"
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun permissionsGranted() = requiredPermissions().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun withPermissions(action: () -> Unit) {
        val missing = requiredPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            permissionAction = action
            requestPermissions(missing.toTypedArray(), 100)
        } else action()
    }

    private fun checkPermissionsAndScan() {
        reconnect.pause()
        cancelRetry()
        withPermissions { startScan() }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 100) return
        val action = permissionAction
        permissionAction = null
        if (permissionsGranted()) {
            if (reconnect.foreground) action?.invoke()
            else permissionAction = action
        } else log("Разрешения Bluetooth / поиска устройств не предоставлены.")
        updateConnectionInfo()
    }

    private fun startScan() {
        if (!reconnect.foreground || currentState != BleClient.State.IDLE) return
        devices.clear()
        deviceList.removeAllViews()
        client.scan()
    }

    override fun found(device: BluetoothDevice, name: String, rssi: Int) {
        val address = device.address
        val title = "$name  •  $rssi dBm\n$address"
        val existing = devices[address]
        if (existing != null) existing.text = title
        else {
            log("Найден $name, RSSI=$rssi dBm")
            val btn = action(title) {
                if (!reconnect.foreground ||
                    (currentState != BleClient.State.IDLE && currentState != BleClient.State.SCANNING)) return@action
                deviceList.removeAllViews()
                devices.clear()
                client.stopScan()
                prepareConnection(address, name, true)
                client.connect(device)
            }
            devices[address] = btn
            deviceList.addAction(btn)
        }
    }

    override fun state(state: BleClient.State) {
        currentState = state
        val message = when (state) {
            BleClient.State.IDLE -> "Отключено"
            BleClient.State.SCANNING -> "Поиск PJCAN…"
            BleClient.State.CONNECTING -> "Подключение…"
            BleClient.State.DISCOVERING -> "Обнаружение GATT…"
            BleClient.State.MTU -> "Согласование MTU…"
            BleClient.State.SUBSCRIBING -> "Подписка Notify…"
            BleClient.State.READY -> "Подключено"
            BleClient.State.QUERYING -> "Подключено • обмен"
            BleClient.State.STREAM_START -> "Запуск потока…"
            BleClient.State.STREAMING -> "Подключено • онлайн"
            BleClient.State.STREAM_STOP -> "Остановка потока…"
        }
        val connected = state == BleClient.State.READY || state == BleClient.State.QUERYING || state == BleClient.State.STREAMING
        if (status.text.toString() != message) status.text = message
        status.setTextColor(if (connected) accent else muted)
        if (::connectionStatus.isInitialized && connectionStatus.text.toString() != message) connectionStatus.text = message
        if (active && live) {
            val mode = when (state) {
                BleClient.State.STREAMING -> "Онлайн • поток PJCAN / 500 мс"
                BleClient.State.STREAM_START -> "Запуск циклического потока…"
                BleClient.State.STREAM_STOP -> "Остановка потока…"
                else -> "Наблюдение • запрос данных"
            }
            if (modeText.text.toString() != mode) modeText.text = mode
        }
        if (state == BleClient.State.IDLE) {
            uiHandler.removeCallbacks(initialRead)
            autoReadPending = false
            candidateAddress = null
            candidateName = null
            verifiedDevice = false
            verifiedVersion = false
            versionText.text = "v0.4.0"
            versionText.setTextColor(muted)
            clearReadings()
            modeText.text = "Нет соединения • данные не получены"
            scheduleReconnect()
        } else if (state == BleClient.State.READY && autoReadPending && reconnect.foreground) {
            readyAt = SystemClock.elapsedRealtime()
            // Avoid re-entering the BLE state machine inside its listener.
            uiHandler.removeCallbacks(initialRead)
            uiHandler.post(initialRead)
        }
        updateButtons()
        updateConnectionInfo()
    }

    private fun updateButtons() {
        val ready = currentState == BleClient.State.READY
        val idle = currentState == BleClient.State.IDLE
        scanButton.isEnabled = idle
        savedConnectButton.isEnabled = idle && savedAddress != null
        forgetButton.isEnabled = idle && savedAddress != null
        disconnectButton.isEnabled = !idle || retryPending
        queryButton.isEnabled = ready && !active
        snapshotButton.isEnabled = ready && !active
        liveButton.isEnabled = (active && currentState != BleClient.State.STREAM_STOP) || ready
        liveButton.text = if (active) "Остановить чтение" else "Наблюдение"
    }

    override fun polling(active: Boolean, live: Boolean) {
        this.active = active
        this.live = live
        modeText.text = if (active) {
            if (live) "Наблюдение • запуск" else "Чтение снимка…"
        } else "Не обновляется • последние полученные данные (время в разделе «Данные»)"
        updateButtons()
    }

    private fun number(value: Double) = String.format(Locale.ROOT, "%.1f", value)
    private fun positive(value: Double, unit: String) = if (value > 0) "${number(value)} $unit" else "—"
    private fun flag(value: Boolean) = if (value) "вкл." else "выкл."
    private fun duration(seconds: Long) = String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

    override fun reading(query: Protocol.Query, reading: Protocol.Reading) {
        if (reading is Protocol.Reading.Version) {
            verifiedVersion = reading.supported
            versionText.text = "PJCAN $reading  ·  v0.4.0"
            versionText.setTextColor(if (reading.supported) accent else amber)
            return
        }
        if (reading is Protocol.Reading.Device && reading.activated) {
            rememberVerifiedDevice()
            if (!stableRecorded && readyAt > 0L && SystemClock.elapsedRealtime() - readyAt >= 5000 && active && live) {
                reconnect.healthy()
                stableRecorded = true
            }
        }
        dashboard.reading(reading)
        val (value, updated) = cards[query] ?: return
        val display = when (reading) {
            is Protocol.Reading.Device -> "Напряжение   ${positive(reading.voltage, "В")}\nПлата   ${reading.hardware}\nАктивация   ${if (reading.activated) "да" else "нет"}\nВремя работы   ${duration(reading.uptimeSeconds)}\nREVERSE   ${flag(reading.reverseOutput)}  •  AMP   ${flag(reading.ampOutput)}"
            is Protocol.Reading.Engine -> buildString {
                append("${reading.rpm} об/мин  •  ${if (reading.running) "работает" else "остановлен"}\n")
                append("ОЖ   ${if (reading.running) "${reading.coolant} °C" else "—"}\n")
                append("Нагрузка   ${number(reading.load)} %\nДроссель   ${number(reading.throttle)} %\n")
                append("С запуска   ${duration(reading.tripSeconds)}\nВсего   ${duration(reading.totalSeconds)}\nОбороты всего   ${reading.totalThousandsRpm} тыс.")
                reading.oilPercent?.let { append("\nМасло (ресурс)   $it %") }
                reading.oilDistance?.let { append("\nМасло (остаток)   $it км") }
            }
            is Protocol.Reading.Fuel -> "Мгновенный   ${positive(reading.current, "л/100 км")}\nСредний   ${positive(reading.average, "л/100 км")}"
            is Protocol.Reading.Movement -> "Скорость   ${number(reading.speed)} км/ч\nСредняя   ${if (reading.average > 0) "${reading.average} км/ч" else "—"}\nЗапас хода   ${positive(reading.range, "км")}"
            is Protocol.Reading.Climate -> buildString {
                append(if (reading.on) "Включён" else "Выключен")
                append("  •  AUTO ${flag(reading.auto)}  •  A/C ${flag(reading.ac)}\n")
                val unit = when { reading.celsius -> "°C"; reading.fahrenheit -> "°F"; else -> "°" }
                val t = reading.temperature?.let { "${number(it)} $unit" } ?: "—"
                append("${if (reading.ambient) "Температура (AMB)" else "Уставка климата"}   $t\n")
                append("Вентилятор   ${if (reading.fan in 0..7) "${reading.fan}/7" else "—"}\n")
                val flow = listOf("ноги" to reading.feet, "лицо" to reading.body, "стекло" to reading.windshield)
                    .filter { it.second }.joinToString(", ") { it.first }
                append("Поток   ${flow.ifEmpty { "—" }}\n")
                val source = listOf("салон" to reading.inside, "улица" to reading.outside).filter { it.second }.joinToString(", ") { it.first }
                append("Забор   ${source.ifEmpty { "—" }}\nПодогрев заднего стекла   ${flag(reading.rearDefrost)}")
            }
            is Protocol.Reading.Doors -> listOf(
                "Передняя левая" to reading.frontLeft, "Передняя правая" to reading.frontRight,
                "Задняя левая" to reading.rearLeft, "Задняя правая" to reading.rearRight,
                "Багажник" to reading.trunk, "Капот" to reading.bonnet
            ).joinToString("\n") { (name, opened) -> "$name   ${if (opened) "ОТКРЫТО" else "закрыто"}" }
            is Protocol.Reading.Sensors -> "ACC   ${flag(reading.acc)}\nРучник   ${flag(reading.handbrake)}\nРеверс   ${flag(reading.reverse)}\nРемни (сигнал)   ${flag(reading.driverBelt)} / ${flag(reading.passengerBelt)}\nПовороты   ${flag(reading.left)} / ${flag(reading.right)}\nДальний свет   ${flag(reading.highBeam)}"
            is Protocol.Reading.Temperature -> "Салон (датчик)   ${reading.inside?.let { "${number(it)} °C" } ?: "нет данных"}\nУлица   ${reading.outside?.let { "${number(it)} °C" } ?: "—"}"
            is Protocol.Reading.Version -> ""
        }
        val warning = reading is Protocol.Reading.Doors && (reading.frontLeft || reading.frontRight ||
            reading.rearLeft || reading.rearRight || reading.trunk || reading.bonnet)
        if (value.text.toString() != display) value.text = display
        val color = if (warning) amber else accent
        if (value.currentTextColor != color) value.setTextColor(color)
        val stamp = "Ответ ${shortClock.format(Date())}"
        if (updated.text.toString() != stamp) updated.text = stamp
    }

    override fun unavailable(query: Protocol.Query, reason: String) {
        if (query == Protocol.Query.VERSION) {
            versionText.text = "Версия PJCAN — $reason"; versionText.setTextColor(amber)
        }
        dashboard.unavailable(query)
        cards[query]?.let { (value, updated) ->
            value.text = "—"; value.setTextColor(muted); updated.text = reason
        }
    }

    override fun log(message: String) {
        entries.addLast("${clock.format(Date())}  $message")
        while (entries.size > 700) entries.removeFirst()
        // Keep full diagnostics in the bounded buffer; don't lay out the invisible journal.
        if (!::journal.isInitialized || journal.visibility != View.VISIBLE || journalRefreshPending) return
        journalRefreshPending = true
        uiHandler.postDelayed(journalRefresh, 1000)
    }

    private fun renderJournal() {
        val tail = entries.takeLast(36).joinToString("\n")
        if (logText.text.toString() != tail) {
            val follow = logScroll.scrollY + logScroll.height >= logText.height - dp(24)
            logText.text = tail
            if (follow) logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun copyLog() {
        if (copyingLog) return
        copyingLog = true
        val snapshot = entries.toList()
        val clipboard = getSystemService(ClipboardManager::class.java)
        Thread {
            val result = runCatching {
                checkNotNull(clipboard).setPrimaryClip(ClipData.newPlainText("PJCAN CC4", snapshot.joinToString("\n")))
            }
            uiHandler.post {
                copyingLog = false
                if (!isDestroyed) Toast.makeText(this, if (result.isSuccess) "Журнал скопирован" else "Не удалось скопировать журнал", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    override fun onStart() {
        super.onStart()
        reconnect.foreground = true
        if (permissionsGranted() && permissionAction != null) {
            val action = permissionAction
            permissionAction = null
            action?.invoke()
        } else if (currentState == BleClient.State.IDLE) scheduleReconnect(true)
        updateConnectionInfo()
    }

    override fun onStop() {
        reconnect.foreground = false
        cancelRetry()
        uiHandler.removeCallbacks(initialRead)
        autoReadPending = false
        if (::client.isInitialized) client.disconnect("Приложение в фоне — соединение освобождено")
        super.onStop()
    }

    override fun onDestroy() {
        reconnect.foreground = false
        cancelRetry()
        uiHandler.removeCallbacks(initialRead)
        uiHandler.removeCallbacks(journalRefresh)
        if (::client.isInitialized) client.disconnect()
        super.onDestroy()
    }
}
