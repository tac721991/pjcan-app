package ru.tac721991.pjcancc4

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * One outstanding GATT operation at a time; all state changes on main looper.
 * On a hung operation close the connection instead of retrying against a stuck queue.
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class BleClient(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun log(message: String)
        fun state(state: State)
        fun found(device: BluetoothDevice, name: String, rssi: Int)
        fun reading(query: Protocol.Query, reading: Protocol.Reading)
        fun unavailable(query: Protocol.Query, reason: String)
        fun polling(active: Boolean, live: Boolean)
    }

    enum class State { IDLE, SCANNING, CONNECTING, DISCOVERING, MTU, SUBSCRIBING, READY, QUERYING }
    private val handler = Handler(Looper.getMainLooper())
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var currentGatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var scanner: BluetoothLeScanner? = null
    private var scanCallback: ScanCallback? = null
    private var timer: Runnable? = null
    private var state = State.IDLE
    private var sentAt = 0L
    private var writeConfirmed = false
    private var reply: Protocol.Reading? = null
    private var pending: Protocol.Query? = null
    private var version: Protocol.Reading.Version? = null
    private val queue = ArrayDeque<Protocol.Query>()
    private val timedOut = mutableSetOf<Protocol.Query>()
    private var batch = false
    private var live = false
    private val nextQuery = Runnable { advanceBatch() }
    private fun log(msg: String) = listener.log(msg)
    private fun setState(value: State) { state = value; listener.state(value) }

    private fun cancelTimer() {
        timer?.let(handler::removeCallbacks)
        timer = null
    }

    private fun timeout(ms: Long, action: () -> Unit) {
        cancelTimer()
        timer = Runnable { timer = null; action() }.also { handler.postDelayed(it, ms) }
    }

    fun scan() {
        if (state != State.IDLE) return
        try {
            val a = adapter ?: error("Bluetooth недоступен")
            check(a.isEnabled) { "Включи Bluetooth в настройках устройства" }
            val s = a.bluetoothLeScanner ?: error("BLE scanner недоступен")
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post {
                        if (scanCallback !== this || state != State.SCANNING) return@post
                        val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                        if (name?.startsWith("PJCAN", ignoreCase = true) == true) {
                            listener.found(result.device, name, result.rssi)
                        }
                    }
                }
                override fun onScanFailed(errorCode: Int) {
                    handler.post { if (scanCallback === this) { log("Ошибка сканирования: $errorCode"); stopScan() } }
                }
            }
            scanner = s
            scanCallback = cb
            setState(State.SCANNING)
            log("Поиск PJCAN, 15 сек.")
            s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            timeout(15_000) { stopScan() }
        } catch (e: Exception) {
            log("Ошибка сканирования: $e")
            stopScan()
        }
    }

    fun stopScan() {
        if (state != State.SCANNING) return
        cancelTimer()
        val cb = scanCallback
        scanCallback = null
        if (cb != null) runCatching { scanner?.stopScan(cb) }.onFailure { log("stopScan: $it") }
        scanner = null
        log("Поиск завершён")
        setState(State.IDLE)
    }

    fun connect(device: BluetoothDevice) {
        if (state == State.SCANNING) stopScan()
        if (state != State.IDLE) return
        try {
            characteristic = null
            setState(State.CONNECTING)
            log("GATT: connectGatt, LE")
            currentGatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                ?: error("connectGatt вернул null")
            timeout(15_000) { fail("Таймаут подключения") }
        } catch (e: Exception) { fail("Ошибка подключения: $e") }
    }

    private fun onGatt(gatt: BluetoothGatt, action: () -> Unit) {
        handler.post {
            if (currentGatt !== gatt) return@post
            try { action() } catch (e: Exception) { fail("Исключение GATT: $e") }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = onGatt(gatt) {
            log("onConnectionStateChange: status=$status, state=$newState")
            if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                disconnect("Соединение завершено, status=$status")
            } else if (newState == BluetoothProfile.STATE_CONNECTED && state == State.CONNECTING) {
                setState(State.DISCOVERING)
                check(gatt.discoverServices()) { "discoverServices не запущен" }
                timeout(10_000) { fail("Таймаут discoverServices") }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = onGatt(gatt) {
            if (state != State.DISCOVERING) return@onGatt
            log("onServicesDiscovered: status=$status")
            check(status == BluetoothGatt.GATT_SUCCESS) { "Не удалось получить сервисы" }
            for (service in gatt.services) {
                log("Сервис ${service.uuid}")
                for (ch in service.characteristics) {
                    log("  Характеристика ${ch.uuid} props=0x${ch.properties.toString(16)}")
                    for (descriptor in ch.descriptors) log("    Дескриптор ${descriptor.uuid}")
                }
            }
            val ch = gatt.getService(Protocol.SERVICE)?.getCharacteristic(Protocol.CHARACTERISTIC)
                ?: error("Характеристика PJCAN не найдена")
            check(ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) { "Нет WRITE" }
            check(ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) { "Нет NOTIFY" }
            characteristic = ch
            setState(State.MTU)
            log("requestMtu(247)")
            if (gatt.requestMtu(247)) timeout(10_000) { fail("Таймаут MTU") }
            else { log("MTU запрос не запущен, пробуем стандартный MTU"); subscribe(gatt) }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = onGatt(gatt) {
            log("onMtuChanged: mtu=$mtu, status=$status")
            if (state == State.MTU) subscribe(gatt)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = onGatt(gatt) {
            log("onDescriptorWrite: ${descriptor.uuid}, status=$status")
            if (state != State.SUBSCRIBING || descriptor.uuid != Protocol.CCCD ||
                descriptor.characteristic.uuid != Protocol.CHARACTERISTIC) return@onGatt
            check(status == BluetoothGatt.GATT_SUCCESS) { "Подписка отклонена: $status" }
            cancelTimer()
            log("Notify (01 00) включён")
            setState(State.READY)
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) = onGatt(gatt) {
            log("onCharacteristicWrite: ${ch.uuid}, status=$status")
            if (state != State.QUERYING || ch.uuid != Protocol.CHARACTERISTIC) return@onGatt
            check(status == BluetoothGatt.GATT_SUCCESS) { "Запрос отклонён: $status" }
            writeConfirmed = true
            log("TX подтверждён: ${SystemClock.elapsedRealtime() - sentAt} мс")
            if (reply != null) completeQuery()
            else timeout(3_000) { responseTimeout() }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            receive(gatt, ch.uuid, value.copyOf())
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            receive(gatt, ch.uuid, ch.value?.copyOf() ?: byteArrayOf())
        }
    }

    private fun subscribe(gatt: BluetoothGatt) {
        cancelTimer()
        val ch = characteristic ?: error("Нет характеристики")
        val cccd = ch.getDescriptor(Protocol.CCCD) ?: error("Нет дескриптора 2902")
        setState(State.SUBSCRIBING)
        log("setCharacteristicNotification(true)")
        check(gatt.setCharacteristicNotification(ch, true)) { "Не удалось включить локальные уведомления" }
        log("CCCD TX: 01 00")
        val data = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE.copyOf()
        val started = if (Build.VERSION.SDK_INT >= 33) {
            val result = gatt.writeDescriptor(cccd, data)
            log("writeDescriptor: $result")
            result == BluetoothStatusCodes.SUCCESS
        } else {
            cccd.value = data
            gatt.writeDescriptor(cccd)
        }
        check(started) { "writeDescriptor не запущен" }
        timeout(10_000) { fail("Таймаут подписки") }
    }

    fun requestVersion() {
        if (state == State.READY && !batch) send(Protocol.Query.VERSION)
    }

    /** Explicit foreground read-only snapshot or periodic polling. */
    fun startTelemetry(continuous: Boolean) {
        if (state != State.READY || batch) return
        if (version != null && version?.supported != true) {
            log("Версия протокола не проверена для телеметрии: $version")
            return
        }
        queue.clear()
        if (version == null) queue.addLast(Protocol.Query.VERSION)
        queue.addAll(Protocol.telemetryQueries)
        batch = true
        live = continuous
        listener.polling(true, live)
        log(if (live) "Начато наблюдение (только чтение)" else "Чтение снимка телеметрии")
        advanceBatch()
    }

    fun stopTelemetry(reason: String = "Чтение остановлено") {
        handler.removeCallbacks(nextQuery)
        queue.clear()
        if (!batch) return
        batch = false
        live = false
        log(reason)
        listener.polling(false, false)
    }

    private fun advanceBatch() {
        if (!batch || state != State.READY) return
        if (queue.isEmpty() && live) {
            queue.addAll(Protocol.telemetryQueries.filterNot { it in timedOut })
        }
        while (queue.isNotEmpty()) {
            val query = queue.removeFirst()
            if (query in timedOut) {
                listener.unavailable(query, "Нет ответа; повтор после переподключения")
                if (query == Protocol.Query.VERSION || query == Protocol.Query.DEVICE) {
                    stopTelemetry("Нет обязательного ответа")
                    return
                }
                continue
            }
            send(query)
            return
        }
        stopTelemetry("Снимок завершён")
    }

    private fun scheduleNext() {
        if (batch) handler.postDelayed(nextQuery, if (queue.isEmpty()) 1000 else 250)
    }

    private fun send(query: Protocol.Query) {
        if (state != State.READY) return
        if (query in timedOut) {
            log("Повтор запроса после переподключения: ${query.title}")
            return
        }
        try {
            val gatt = currentGatt ?: error("Нет соединения")
            val ch = characteristic ?: error("Нет характеристики")
            val data = Protocol.request(query)
            pending = query
            writeConfirmed = false
            reply = null
            sentAt = SystemClock.elapsedRealtime()
            setState(State.QUERYING)
            log("TX ${query.title}: ${Protocol.hex(data)}")
            val started = if (Build.VERSION.SDK_INT >= 33) {
                val result = gatt.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                log("writeCharacteristic: $result")
                result == BluetoothStatusCodes.SUCCESS
            } else {
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ch.value = data
                gatt.writeCharacteristic(ch)
            }
            check(started) { "Запись не запущена" }
            timeout(10_000) { fail("Таймаут подтверждения записи: ${query.title}") }
        } catch (e: Exception) { fail("Ошибка запроса: $e") }
    }

    private fun receive(gatt: BluetoothGatt, uuid: java.util.UUID, data: ByteArray) = onGatt(gatt) {
        log("RX $uuid: ${Protocol.hex(data)}")
        val query = pending
        if (uuid != Protocol.CHARACTERISTIC || state != State.QUERYING || query == null) return@onGatt
        val decoded = Protocol.decode(query, data)
        if (decoded == null) {
            log("Пакет не соответствует запросу ${query.title}; ожидаем корректный ответ")
            return@onGatt
        }
        if (reply != null) return@onGatt
        reply = decoded
        log("${query.title}: $decoded; RX через ${SystemClock.elapsedRealtime() - sentAt} мс")
        completeQuery()
    }

    private fun completeQuery() {
        val reading = reply ?: return
        val query = pending ?: return
        if (!writeConfirmed || state != State.QUERYING) return
        cancelTimer()
        pending = null
        reply = null
        if (reading is Protocol.Reading.Version) version = reading
        listener.reading(query, reading)
        setState(State.READY)
        if (reading is Protocol.Reading.Version && !reading.supported) {
            stopTelemetry("Неизвестная версия протокола; телеметрия не запрашивается")
        } else if (reading is Protocol.Reading.Device && !reading.activated) {
            stopTelemetry("Устройство не активировано; чтение остановлено")
        } else scheduleNext()
    }

    private fun responseTimeout() {
        val query = pending ?: return
        // Confirmed GATT write but no valid app reply. Avoid another query of this ID until reconnect.
        timedOut.add(query)
        pending = null
        reply = null
        log("Нет корректного ответа: ${query.title}")
        listener.unavailable(query, "Таймаут ответа")
        setState(State.READY)
        if (query == Protocol.Query.VERSION || query == Protocol.Query.DEVICE) {
            stopTelemetry("Нет обязательного ответа")
        } else scheduleNext()
    }

    private fun fail(reason: String) { log("ОШИБКА: $reason"); disconnect("Отключение после ошибки") }

    fun disconnect(reason: String = "Отключение пользователем") {
        if (state == State.SCANNING) { stopScan(); return }
        cancelTimer()
        stopTelemetry()
        queue.clear()
        timedOut.clear()
        pending = null
        version = null
        val g = currentGatt
        currentGatt = null
        characteristic = null
        reply = null
        writeConfirmed = false
        if (g != null) {
            runCatching { g.disconnect() }.onFailure { log("disconnect: $it") }
            runCatching { g.close() }.onFailure { log("close: $it") }
            log(reason)
        }
        setState(State.IDLE)
    }
}
