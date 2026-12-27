package ru.tac721991.pjcancc4

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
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

    private val bg = Color.rgb(13, 20, 29)
    private val panel = Color.rgb(24, 35, 49)
    private val surface = Color.rgb(33, 48, 65)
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
            text = label; isAllCaps = false; textSize = 14f
            minHeight = dp(42); minimumHeight = dp(42)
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
        val root = column().apply {
            setBackgroundColor(bg)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(text("PJCAN CC4", 23f).apply { setTypeface(typeface, Typeface.BOLD) },
            LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(text("PJCAN • v0.3.3", 13f, muted))
        root.addView(head)

        val content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = column().apply {
            background = rounded(panel)
            setPadding(dp(10), dp(9), dp(10), dp(9))
        }
        status = text("Отключено", 18f, muted)
        versionText = text("Версия PJCAN  —", 15f, muted)
        left.addView(status)
        left.addView(versionText)
        scanButton = action("Найти PJCAN") { checkPermissionsAndScan() }
        queryButton = action("Запросить версию") { client.requestVersion() }
        snapshotButton = action("Считать данные") { startRead(false) }
        liveButton = action("Наблюдение") {
            if (active) client.stopTelemetry() else startRead(true)
        }
        disconnectButton = action("Отключить / отменить") { client.disconnect() }
        for (b in listOf(scanButton, queryButton, snapshotButton, liveButton, disconnectButton)) left.addAction(b)
        deviceList = column()
        left.addView(deviceList)
        left.addView(text("Телеметрия — чтение. Команды часов и БК только во вкладке управления.", 12f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val leftScroll = ScrollView(this).apply { isFillViewport = true; addView(left) }
        content.addView(leftScroll, LinearLayout.LayoutParams(0, -1, 3f).apply { marginEnd = dp(9) })

        val right = column().apply { setPadding(0, 0, 0, 0) }
        right.addView(buttonRow(action("Показания") { showPage(0) }, action("Управление") { showPage(1) }, action("Журнал BLE") { showPage(2) }))
        modeText = text("Данные ещё не получены", 13f, muted)
        right.addView(modeText, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5); bottomMargin = dp(5) })

        val body = FrameLayout(this)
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
        right.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(right, LinearLayout.LayoutParams(0, -1, 7f))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(7) })
        setContentView(root)
        state(BleClient.State.IDLE)
        onboardControls(false, false, false, "Запусти наблюдение на стоящем автомобиле.")
        log("PJCAN CC4 0.3.3, Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        log("Перед тестом отключи PJCAN от телефона и nRF Connect.")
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
            if (button == Protocol.OnboardButton.HOLD_INFO) {
                AlertDialog.Builder(this).setTitle("Удерживать INFO?")
                    .setMessage("Штатный БК может сбросить накопленные показания расхода. Продолжить?")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Сбросить") { _, _ -> client.pressOnboard(button) }.show()
            } else client.pressOnboard(button)
        }.also { if (button.longPress) holdControlButtons.add(it) else controlButtons.add(it) }
        clock.addView(text("Штатные часы", 17f).apply { setTypeface(typeface, Typeface.BOLD) })
        clock.addAction(command(Protocol.OnboardButton.CLOCK, "CLOCK"))
        clock.addAction(command(Protocol.OnboardButton.HOLD_CLOCK, "Настройка (удержание CLOCK)"))
        clock.addView(buttonRow(command(Protocol.OnboardButton.HOURS), command(Protocol.OnboardButton.MINUTES)),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        clock.addAction(command(Protocol.OnboardButton.FORMAT))
        clock.addAction(command(Protocol.OnboardButton.ROUND_MINUTES, "Округлить до :00"))
        clock.addView(text("После удержания CLOCK дождись мигания часов. Округление до :00 — отдельная команда; если настройка завершилась, снова удерживай CLOCK.", 12f, muted))
        trip.addView(text("Бортовой компьютер", 17f).apply { setTypeface(typeface, Typeface.BOLD) })
        trip.addAction(action("Вход в БК · 3× INFO") { client.enterInfoMode() }.also { controlButtons.add(it) })
        trip.addAction(command(Protocol.OnboardButton.INFO, "INFO · следующий показатель"))
        trip.addAction(command(Protocol.OnboardButton.HOLD_INFO, "Сброс · удержание INFO"))
        trip.addView(text("Из режима часов — «Вход в БК», затем INFO. На часы — CLOCK. Проверяй результат на штатном дисплее.", 12f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        layout.addView(text("Используй только на стоянке. Серия INFO запускается только вручную. Записи настроек PJCAN нет.", 12f, muted),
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
        board.visibility = if (page == 0) View.VISIBLE else View.GONE
        controls.visibility = if (page == 1) View.VISIBLE else View.GONE
        journal.visibility = if (page == 2) View.VISIBLE else View.GONE
        uiHandler.removeCallbacks(journalRefresh)
        journalRefreshPending = false
        if (page == 2) renderJournal()
    }

    private fun startRead(continuous: Boolean) {
        clearReadings()
        modeText.text = "Чтение…"
        showPage(0)
        client.startTelemetry(continuous)
        if (!active) modeText.text = "Чтение не начато — см. журнал"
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
                deviceList.removeAllViews()
                devices.clear()
                client.connect(device)
            }
            devices[address] = btn
            deviceList.addAction(btn)
        }
    }

    override fun state(state: BleClient.State) {
        currentState = state
        status.text = when (state) {
            BleClient.State.IDLE -> "Отключено"
            BleClient.State.SCANNING -> "Поиск устройств…"
            BleClient.State.CONNECTING -> "Подключение…"
            BleClient.State.DISCOVERING -> "Обнаружение GATT…"
            BleClient.State.MTU -> "Согласование MTU…"
            BleClient.State.SUBSCRIBING -> "Подписка Notify…"
            BleClient.State.READY -> "Подключено • готово"
            BleClient.State.QUERYING -> "Подключено • обмен"
            BleClient.State.STREAM_START -> "Запуск потока…"
            BleClient.State.STREAMING -> "Подключено • поток"
            BleClient.State.STREAM_STOP -> "Остановка потока…"
        }
        status.setTextColor(if (state == BleClient.State.READY || state == BleClient.State.QUERYING ||
            state == BleClient.State.STREAMING) accent else muted)
        if (active && live) {
            val mode = when (state) {
                BleClient.State.STREAMING -> "Поток PJCAN • запрошено 500 мс"
                BleClient.State.STREAM_START -> "Запуск циклического потока…"
                BleClient.State.STREAM_STOP -> "Остановка потока…"
                else -> "Наблюдение • запрос данных"
            }
            if (modeText.text.toString() != mode) modeText.text = mode
        }
        if (state == BleClient.State.IDLE) {
            versionText.text = "Версия PJCAN  —"
            versionText.setTextColor(muted)
            clearReadings()
            modeText.text = "Данные ещё не получены"
        }
        updateButtons()
    }

    private fun updateButtons() {
        val ready = currentState == BleClient.State.READY
        scanButton.isEnabled = currentState == BleClient.State.IDLE
        disconnectButton.isEnabled = currentState != BleClient.State.IDLE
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
        } else "Чтение завершено / остановлено • время ответа в карточках"
        updateButtons()
    }

    private fun number(value: Double) = String.format(Locale.ROOT, "%.1f", value)
    private fun positive(value: Double, unit: String) = if (value > 0) "${number(value)} $unit" else "—"
    private fun flag(value: Boolean) = if (value) "вкл." else "выкл."
    private fun duration(seconds: Long) = String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

    override fun reading(query: Protocol.Query, reading: Protocol.Reading) {
        if (reading is Protocol.Reading.Version) {
            versionText.text = "Версия PJCAN  $reading"
            versionText.setTextColor(if (reading.supported) accent else amber)
            return
        }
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
                append("${if (reading.ambient) "Температура (AMB)" else "Температура"}   $t\n")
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
            is Protocol.Reading.Temperature -> "Салон   ${reading.inside?.let { "${number(it)} °C" } ?: "—"}\nУлица   ${reading.outside?.let { "${number(it)} °C" } ?: "—"}"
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

    override fun onStop() {
        if (::client.isInitialized) client.disconnect("Приложение в фоне — соединение освобождено")
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(journalRefresh)
        if (::client.isInitialized) client.disconnect()
        super.onDestroy()
    }
}
