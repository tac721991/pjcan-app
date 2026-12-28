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
        fun diagnosticFrame(direction:String, bytes:ByteArray, at:Long) {}
        fun log(message: String)
        fun state(state: State)
        fun found(device: BluetoothDevice, name: String, rssi: Int)
        fun reading(query: Protocol.Query, reading: Protocol.Reading)
        fun unavailable(query: Protocol.Query, reason: String)
        fun polling(active: Boolean, live: Boolean)
        fun onboardControls(access: ControlAvailability)
        fun onboardResult(message: String)
        fun settingResult(item:AdapterSettings.Item, payload:ByteArray?, message:String)
        fun lightScanStatus(message:String, active:Boolean)
        fun lightScanStarted(label:String, startedAt:Long)
        fun lightScanFrames(label:String, frames:List<Protocol.CanFrame>, arrivedAt:Long)
    }

    enum class State { IDLE, SCANNING, AUTO_SCANNING, CONNECTING, DISCOVERING, MTU, SUBSCRIBING, SETTLING, READY, QUERYING, STREAM_START, STREAMING, STREAM_STOP, CAN_SCAN }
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
    private var mtuSize = 23
    private var streamingFallback = false
    private var streamAck = false
    private var streamSeen = false
    private var stopRequested = false
    private var fallbackAfterStop = false
    private var disconnectAfterStop: String? = null
    private var streamStartedAt = 0L
    private var lastPacketAt = 0L
    private val lastSeen = mutableMapOf<Protocol.Query, Long>()
    private var onboard: Protocol.OnboardConfig? = null
    private var onboardExchange: Protocol.OnboardExchange? = null
    private var onboardTimer: Runnable? = null
    private var onboardCooldownUntil = 0L
    private var onboardSentAt = 0L
    private var lastDevice: Protocol.Reading.Device? = null
    private var lastMovement: Protocol.Reading.Movement? = null
    private var lastSensors: Protocol.Reading.Sensors? = null
    private var modelCheckAttempted=false
    private var lastOnboardUi: ControlAvailability? = null
    private enum class ConfigStage { READ, PREFLIGHT, WRITE, VERIFY }
    private data class ConfigTxn(val item:AdapterSettings.Item, val base:ByteArray?, val target:ByteArray?,
        var stage:ConfigStage, var ack:Boolean=false, var reply:ByteArray?=null)
    private var configTxn:ConfigTxn?=null
    private var configTimer:Runnable?=null
    private val configSnapshots=mutableMapOf<AdapterSettings.Item,ByteArray>()
    private val configVerify=Runnable {
        val txn=configTxn ?: return@Runnable
        if(stopRequested) finishConfig(null,"Запись отправлена, но проверка прервана. Считайте заново.")
        else configStage(txn,ConfigStage.VERIFY)
    }
    private val cooldownRefresh = Runnable { updateOnboardControls() }
    private val nextQuery = Runnable { advanceBatch() }
    private fun log(msg: String) = listener.log(msg)
    private fun setState(value: State) { state = value; listener.state(value); updateOnboardControls() }

    private enum class LightStage { MTU, START, POLL, STOP }
    private var lightLabel:String?=null
    private var lightStage:LightStage?=null
    private var lightWriteAck=false
    private var lightReply=false
    private var lightDeadline=0L
    private var lightCancel=false
    private var lightClose:String?=null
    private var lightCount=0
    private var lightDuration=4000L
    private val lightPoll=Runnable { nextLightPoll() }

    /** Only while stationary, with fresh verified telemetry. No CAN transmissions. */
    fun captureLight(label:String, continuous:Boolean=false) {
        if(lightLabel!=null || !streamEligible() || lastSensors?.handbrake!=true || onboardExchange!=null || configTxn!=null){
            listener.lightScanStatus("Нужны онлайн, ACC, скорость 0, ручник и свободный обмен БК (PJCAN 4.1.8.1).",false)
            return
        }
        lightLabel=label;lightCancel=false;lightClose=null;lightCount=0
        lightDuration=if(continuous)120000L else 4000L
        listener.lightScanStatus("Пауза телеметрии: $label",true)
        stopTelemetry("Пауза для пассивного CAN-сканирования")
    }
    fun stopLightCapture(){
        if(lightLabel==null)return
        lightCancel=true
        if(state==State.CAN_SCAN && lightStage==null)nextLightPoll()
    }
    private fun beginLightScan(){
        if(lightCancel){finishLightScan("Отменено");return}
        setState(State.CAN_SCAN)
        if(mtuSize>=Protocol.SCANNER_MTU){startLightScanner();return}
        lightStage=LightStage.MTU
        listener.lightScanStatus("Проверка MTU для полного CAN-пакета…",true)
        try{
            if(currentGatt?.requestMtu(517)==true)timeout(4000){closeNow("CAN: нет ответа на MTU; сканер не запускался")}
            else finishLightScan("CAN: не удалось запросить MTU; нужен MTU ≥343.")
        }catch(e:Exception){finishLightScan("CAN: MTU недоступен: ${e.message}")}
    }
    private fun startLightScanner(){
        if(lightCancel){finishLightScan("Отменено");return}
        listener.lightScanStatus("Запуск пассивного сканера…",true)
        sendLight(LightStage.START,Protocol.scannerAction(true))
    }
    private fun sendLight(stage:LightStage,bytes:ByteArray){
        handler.removeCallbacks(lightPoll)
        lightStage=stage;lightWriteAck=false;lightReply=false
        try{
            streamWrite(bytes,"CAN scanner")
            timeout(1800){closeNow("CAN: нет полного ответа/подтверждения. Сканер выключится после 5 с бездействия.")}
        }catch(e:Exception){closeNow("CAN: ошибка обмена: ${e.message}")}
    }
    private fun lightWritten(status:Int){
        if(lightStage==null || lightStage==LightStage.MTU)return
        if(status!=BluetoothGatt.GATT_SUCCESS){closeNow("CAN: GATT отклонил запрос ($status)");return}
        lightWriteAck=true
        // Official PJ41 scanner start/stop use the BLE write result, not a required
        // 07 notification (the model has no response payload). For 06, require
        // both GATT acknowledgement and a fully decoded value.
        if(lightStage==LightStage.START || lightStage==LightStage.STOP)lightReply=true
        completeLight()
    }
    private fun lightReceived(bytes:ByteArray,arrivedAt:Long){
        if(lightReply)return
        when(lightStage){
            LightStage.START,LightStage.STOP->if(!Protocol.isScannerAck(bytes))return
            LightStage.POLL->{
                val frames=Protocol.decodeScanner(bytes)?:return
                lightCount+=frames.size
                listener.lightScanFrames(lightLabel.orEmpty(),frames,arrivedAt)
            }
            else->return
        }
        lightReply=true;completeLight()
    }
    private fun completeLight(){
        if(!lightWriteAck || !lightReply)return
        cancelTimer()
        val stage=lightStage
        lightStage=null
        if(stage==LightStage.START){
            lightDeadline=SystemClock.elapsedRealtime()+lightDuration
            listener.lightScanStarted(lightLabel.orEmpty(),SystemClock.elapsedRealtime())
        }
        if(stage==LightStage.STOP){finishLightScan("Готово: $lightCount кадров • обычная телеметрия возобновляется");return}
        if(lightCancel || SystemClock.elapsedRealtime()>=lightDeadline)nextLightPoll()
        else handler.postDelayed(lightPoll,if(lightDuration>4000L)25L else 350L)
    }
    private fun nextLightPoll(){
        if(state!=State.CAN_SCAN || lightStage!=null)return
        if(lightCancel || SystemClock.elapsedRealtime()>=lightDeadline)
            sendLight(LightStage.STOP,Protocol.scannerAction(false))
        else sendLight(LightStage.POLL,Protocol.scannerRead())
    }
    private fun finishLightScan(message:String){
        cancelTimer();handler.removeCallbacks(lightPoll)
        val close=lightClose
        lightLabel=null;lightStage=null;lightClose=null;lightCancel=false
        listener.lightScanStatus(message,false)
        if(close!=null){closeNow(close);return}
        setState(State.READY);startTelemetry(true)
    }

    private fun fresh(q:Protocol.Query):Boolean =
        lastSeen[q]?.let{SystemClock.elapsedRealtime()-it <= 1800} == true

    private fun onlineEligible():Boolean =
        state==State.STREAMING && !stopRequested &&
        version==Protocol.Reading.Version(4,1,8,1) &&
        lastDevice?.activated==true && lastDevice?.hardware?.startsWith("4.2.")==true &&
        fresh(Protocol.Query.DEVICE)

    private fun accOn()=fresh(Protocol.Query.SENSORS) && lastSensors?.acc==true
    private fun parkingBrake()=fresh(Protocol.Query.SENSORS) && lastSensors?.handbrake==true
    private fun speed()=lastMovement?.speed?.takeIf{fresh(Protocol.Query.MOVEMENT)}
    private fun streamEligible()=onlineEligible() && accOn() && speed()==0.0
    private fun access()=ControlAvailability.evaluate(onlineEligible(),onboard?.carModel,
        onboardExchange?.let{it.button==null}==true, onboardExchange!=null || configTxn!=null,
        accOn(),speed(),parkingBrake(),SystemClock.elapsedRealtime()<onboardCooldownUntil)

    private fun updateOnboardControls() {
        val ui=access()
        if(lastOnboardUi!=ui){
            lastOnboardUi=ui
            listener.onboardControls(ui)
        }
    }

    /** Read once per streaming session. A missing reply after an ATT ACK must not
     * repeatedly tear down an otherwise healthy telemetry connection. */
    private fun maybeCheckOnboard(){
        if(modelCheckAttempted || onboard!=null || !onlineEligible() || onboardExchange!=null ||
            configTxn!=null || mtuSize<52)return
        modelCheckAttempted=true
        log("БК: автоматическая проверка модели")
        beginOnboard(Protocol.OnboardExchange(null))
    }

    fun pressOnboard(button:Protocol.OnboardButton){
        val ui=access()
        if(!ui.permits(button)){
            updateOnboardControls()
            listener.onboardResult("Команда не отправлена: "+when(button){
                Protocol.OnboardButton.HOLD_INFO->"вход в БК при остановке; дождись завершения обмена."
                Protocol.OnboardButton.INFO,Protocol.OnboardButton.CLOCK->ui.status
                else->"для настройки часов нужна остановка и ACC / ON."
            })
            return
        }
        beginOnboard(Protocol.OnboardExchange(button))
    }

    /** Read settings while connected; actual writes still require a confirmed model
     * and stationary vehicle. Recheck before entering WRITE. */
    private fun writeEligible(item:AdapterSettings.Item)=item.editable && streamEligible() &&
        (item.displayOnly || parkingBrake()) && onboardExchange==null && onboard?.carModel==Protocol.MAZDA_3_BK
    fun readSetting(item:AdapterSettings.Item){
        if(!access().read || mtuSize<item.readSize+6){
            listener.settingResult(item,null,if(mtuSize<item.readSize+6)
                "Недостаточный MTU для чтения." else "Чтение недоступно: нужен онлайн и свободный обмен.");return
        }
        configSnapshots.remove(item)
        val txn=ConfigTxn(item,null,null,ConfigStage.READ)
        configTxn=txn
        updateOnboardControls()
        configStage(txn,ConfigStage.READ)
    }
    fun writeSetting(item:AdapterSettings.Item,base:ByteArray,target:ByteArray){
        val snapshot=configSnapshots[item]
        if(!access().permitsSetting(item)){
            listener.settingResult(item,null,"Запись недоступна: "+access().reasonFor(item));return
        }
        if(snapshot==null || !snapshot.contentEquals(base) || mtuSize<maxOf(item.size,item.readSize)+6 ||
            AdapterSettings.write(item,base,target)==null){
            listener.settingResult(item,null,"Запись заблокирована: обнови настройки и проверь значения.");return
        }
        val txn=ConfigTxn(item,base.copyOf(),target.copyOf(),ConfigStage.PREFLIGHT)
        configTxn=txn
        configSnapshots.remove(item)
        updateOnboardControls()
        configStage(txn,ConfigStage.PREFLIGHT)
    }
    private fun cancelConfigTimer(){
        configTimer?.let(handler::removeCallbacks)
        configTimer=null
    }
    private fun configStage(txn:ConfigTxn,stage:ConfigStage){
        cancelConfigTimer()
        txn.stage=stage;txn.ack=false;txn.reply=null
        try {
            val data=if(stage==ConfigStage.WRITE)
                AdapterSettings.write(txn.item,txn.base!!,txn.target!!) ?: error("Недопустимая запись")
                else AdapterSettings.read(txn.item)
            listener.settingResult(txn.item,null,when(stage){
                ConfigStage.READ->"Чтение настроек…"
                ConfigStage.PREFLIGHT->"Проверка исходных значений…"
                ConfigStage.WRITE->"Запись настроек…"
                ConfigStage.VERIFY->"Контрольное чтение…"
            })
            streamWrite(data,"CFG ${txn.item.name} $stage")
            configTimer=Runnable {
                if(configTxn===txn){
                    configTimer=null
                    if(txn.item==AdapterSettings.Item.VOLUME_STATUS && stage==ConfigStage.READ && txn.ack){
                        log("CFG E1: адаптер не вернул уровень громкости")
                        finishConfig(null,"PJCAN не ответил на E1; телеметрия продолжится.")
                        return@Runnable
                    }
                    listener.settingResult(txn.item,null,
                        if(stage==ConfigStage.WRITE || stage==ConfigStage.VERIFY)
                            "Нет подтверждения записи. Не повторяем. Переподключись и считай заново."
                        else "Нет ответа конфигурации. Переподключение; запись не выполнялась.")
                    fail("CFG ${txn.item.name}: таймаут $stage")
                }
            }.also { handler.postDelayed(it,5000) }
        }catch(e:Exception){
            listener.settingResult(txn.item,null,"Ошибка обмена: ${e.message}. Не повторяем автоматически.")
            fail("CFG: $e")
        }
    }
    private fun configWritten(status:Int){
        val txn=configTxn ?: return
        if(status!=BluetoothGatt.GATT_SUCCESS){
            listener.settingResult(txn.item,null,"GATT: $status. Не повторяем. Считай заново.")
            fail("CFG: запись отклонена");return
        }
        txn.ack=true
        if(txn.stage==ConfigStage.WRITE){
            cancelConfigTimer()
            // Official config writes may also echo data. Keep the write stage open
            // during settling so an echo is not used as the verification reply.
            handler.postDelayed(configVerify,350)
        }else completeConfig()
    }
    private fun configReceived(data:ByteArray):Boolean{
        val txn=configTxn ?: return false
        if(data.isEmpty())return false
        val id=data[0].toInt() and 255
        if(id!=txn.item.readId && id!=txn.item.id)return false
        log("RX CFG ${txn.item.name} ${txn.stage}: ${Protocol.hex(data)}")
        if(txn.stage!=ConfigStage.WRITE && txn.reply==null){
            txn.reply=AdapterSettings.decode(txn.item,data)
            completeConfig()
        }
        return true
    }
    private fun completeConfig(){
        val txn=configTxn ?: return
        val payload=txn.reply ?: return
        if(!txn.ack || txn.stage==ConfigStage.WRITE)return
        cancelConfigTimer()
        when(txn.stage){
            ConfigStage.READ->finishConfig(payload,"Прочитано из PJCAN.")
            ConfigStage.PREFLIGHT->{
                if(!AdapterSettings.sameBase(txn.item,txn.base!!,payload)){
                    finishConfig(payload,"Настройка уже изменилась. Проверь новые значения; ничего не записано.")
                }else if(!writeEligible(txn.item)){
                    finishConfig(null,"Условия записи больше не выполняются. Ничего не записано.")
                }else configStage(txn,ConfigStage.WRITE)
            }
            ConfigStage.VERIFY->finishConfig(payload,
                if(AdapterSettings.verify(txn.item,txn.target!!,payload))"Сохранено · подтверждено обратным чтением."
                else "Запись не совпала с контрольным чтением. Показаны фактические значения; не повторяем.")
            else->Unit
        }
    }
    private fun finishConfig(payload:ByteArray?,message:String){
        val txn=configTxn ?: return
        cancelConfigTimer();handler.removeCallbacks(configVerify)
        configTxn=null
        if(payload!=null){
            configSnapshots[txn.item]=payload.copyOf()
            if(txn.item==AdapterSettings.Item.LCD){
                onboard=Protocol.decodeOnboardConfig(byteArrayOf(0x40,46,0)+payload)
            }
        }
        listener.settingResult(txn.item,payload?.copyOf(),message)
        updateOnboardControls()
        if(stopRequested)sendStreamStop()
    }

    private fun cancelOnboardTimer() {
        onboardTimer?.let(handler::removeCallbacks)
        onboardTimer = null
    }

    private fun armOnboardTimer(ms: Long, reason: String) {
        cancelOnboardTimer()
        onboardTimer = Runnable {
            onboardTimer = null
            val exchange=onboardExchange
            if(exchange!=null && exchange.button==null && exchange.writeConfirmed){
                onboardExchange=null
                log("БК: $reason. Телеметрия продолжится, управление не разрешено.")
                listener.onboardResult("Нет ответа проверки модели. Переподключи PJCAN.")
                updateOnboardControls()
                if(stopRequested)sendStreamStop()
            }else{
                listener.onboardResult("$reason. Проверь штатный дисплей; автоматического повтора нет.")
                fail(reason)
            }
        }.also { handler.postDelayed(it, ms) }
    }

    private fun beginOnboard(exchange: Protocol.OnboardExchange) {
        try {
            val gatt = currentGatt ?: error("Нет соединения")
            val ch = characteristic ?: error("Нет характеристики")
            onboardExchange = exchange
            updateOnboardControls()
            val name = exchange.button?.title ?: "проверка модели (чтение)"
            listener.onboardResult("Отправляется: $name")
            log("TX БК $name: ${Protocol.hex(exchange.data)}")
            onboardSentAt = SystemClock.elapsedRealtime()
            val started = if (Build.VERSION.SDK_INT >= 33) {
                val result = gatt.writeCharacteristic(ch, exchange.data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                log("writeCharacteristic БК: $result")
                result == BluetoothStatusCodes.SUCCESS
            } else {
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ch.value = exchange.data
                gatt.writeCharacteristic(ch)
            }
            check(started) { "Запись БК не запущена" }
            listener.diagnosticFrame("tx",exchange.data,onboardSentAt)
            armOnboardTimer(5000, "Таймаут подтверждения GATT БК")
        } catch (e: Exception) {
            listener.onboardResult("Ошибка отправки БК: $e. Не повторяем автоматически.")
            fail("Ошибка отправки БК: $e")
        }
    }

    private fun completeOnboard() {
        val exchange = onboardExchange ?: return
        if (!exchange.complete) return
        cancelOnboardTimer()
        onboardExchange = null
        val button = exchange.button
        if (button == null) {
            onboard = exchange.config
            listener.onboardResult("Модель PJCAN: ${if (onboard?.carModel == Protocol.MAZDA_3_BK) "Mazda 3 BK" else "ID ${onboard?.carModel}"}")
        } else {
            val elapsed = SystemClock.elapsedRealtime() - onboardSentAt
            log("БК ${button.title}: запись GATT подтверждена; задержка $elapsed мс; дополнительный ответ 42 не требуется")
            val hint = when (button) {
                Protocol.OnboardButton.HOLD_CLOCK -> "Дождись мигания штатных часов, затем H/M."
                Protocol.OnboardButton.HOLD_INFO -> "Дождись переключения штатного дисплея, затем INFO."
                else -> "Проверь штатный дисплей."
            }
            listener.onboardResult("${button.title}: отправлено по BLE. $hint")
            if (button.longPress) {
                onboardCooldownUntil = SystemClock.elapsedRealtime() + 2000
                handler.removeCallbacks(cooldownRefresh)
                handler.postDelayed(cooldownRefresh, 2000)
            }
        }
        updateOnboardControls()
        if (stopRequested) sendStreamStop()
    }

    private fun cancelTimer() {
        timer?.let(handler::removeCallbacks)
        timer = null
    }

    private fun timeout(ms: Long, action: () -> Unit) {
        cancelTimer()
        timer = Runnable { timer = null; action() }.also { handler.postDelayed(it, ms) }
    }

    fun scan() = startScan(null)

    /**
     * CC4 connects reliably to the BluetoothDevice returned by a live scan.
     * A direct getRemoteDevice(address) attempt can stall on this head unit.
     * Keep the manual scan and the targeted reconnect independent.
     */
    fun connectSaved(address: String) {
        if (state != State.IDLE) return
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            log("Автоподключение: некорректный адрес PJCAN")
            setState(State.IDLE)
            return
        }
        startScan(address)
    }

    private fun startScan(targetAddress: String?) {
        if (state != State.IDLE) return
        val scanState = if (targetAddress == null) State.SCANNING else State.AUTO_SCANNING
        val duration = if (targetAddress == null) 15_000L else SavedScan.TIMEOUT_MS
        try {
            val a = adapter ?: error("Bluetooth недоступен")
            check(a.isEnabled) { "Включи Bluetooth в настройках устройства" }
            val s = a.bluetoothLeScanner ?: error("BLE scanner недоступен")
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    handler.post {
                        if (scanCallback !== this || state != scanState) return@post
                        if (targetAddress != null) {
                            // Accept only the exact user-selected MAC. Name alone is not identity.
                            if (SavedScan.matches(targetAddress, result.device.address)) {
                                log("Автопоиск: найден сохранённый PJCAN, RSSI=${result.rssi} dBm")
                                // No transient IDLE callback: keep the prepared telemetry session
                                // and do not schedule another retry between scan and connection.
                                connect(result.device)
                            }
                        } else {
                            val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                            if (name?.startsWith("PJCAN", ignoreCase = true) == true) {
                                listener.found(result.device, name, result.rssi)
                            }
                        }
                    }
                }
                override fun onScanFailed(errorCode: Int) {
                    handler.post {
                        if (scanCallback === this && state == scanState) {
                            log("Ошибка сканирования: $errorCode")
                            stopScan()
                        }
                    }
                }
            }
            scanner = s
            scanCallback = cb
            setState(scanState)
            log(if (targetAddress == null) "Поиск PJCAN, 15 сек."
                else "Автопоиск сохранённого PJCAN $targetAddress, до ${duration / 1000} сек.")
            // Use the same scan mode as the proven manual flow; filter by exact MAC locally.
            s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
            timeout(duration) {
                if (state == State.AUTO_SCANNING) log("Автопоиск: сохранённый PJCAN пока не обнаружен")
                stopScan()
            }
        } catch (e: Exception) {
            log("Ошибка сканирования: $e")
            if (state == scanState) stopScan()
            else setState(State.IDLE) // Bluetooth may not be ready yet. Permit a scheduled retry.
        }
    }

    fun stopScan() {
        if (state != State.SCANNING && state != State.AUTO_SCANNING) return
        finishScan()
        setState(State.IDLE)
    }

    private fun finishScan() {
        cancelTimer()
        val cb = scanCallback
        scanCallback = null
        if (cb != null) runCatching { scanner?.stopScan(cb) }.onFailure { log("stopScan: $it") }
        scanner = null
        log("Поиск завершён")
    }

    fun connect(device: BluetoothDevice) {
        if (state != State.IDLE && state != State.SCANNING && state != State.AUTO_SCANNING) return
        if (state == State.SCANNING || state == State.AUTO_SCANNING) finishScan()
        try {
            characteristic = null
            mtuSize = 23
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
                closeNow("Соединение завершено, status=$status")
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
            if (status == BluetoothGatt.GATT_SUCCESS) mtuSize = mtu
            when (state) {
                State.MTU -> subscribe(gatt)
                State.SETTLING -> settleConnection() // CC4 may report a second MTU callback after CCCD.
                State.CAN_SCAN -> if(lightStage==LightStage.MTU){
                    cancelTimer()
                    if(status==BluetoothGatt.GATT_SUCCESS && mtuSize>=Protocol.SCANNER_MTU)startLightScanner()
                    else finishLightScan("CAN: MTU $mtuSize недостаточен (нужно ≥343); сканер не запускался.")
                }
                else -> Unit
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = onGatt(gatt) {
            log("onDescriptorWrite: ${descriptor.uuid}, status=$status")
            if (state != State.SUBSCRIBING || descriptor.uuid != Protocol.CCCD ||
                descriptor.characteristic.uuid != Protocol.CHARACTERISTIC) return@onGatt
            check(status == BluetoothGatt.GATT_SUCCESS) { "Подписка отклонена: $status" }
            cancelTimer()
            log("Notify (01 00) включён")
            setState(State.SETTLING)
            settleConnection()
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) = onGatt(gatt) {
            log("onCharacteristicWrite: ${ch.uuid}, status=$status")
            if (ch.uuid != Protocol.CHARACTERISTIC) return@onGatt
            if(state==State.CAN_SCAN){lightWritten(status);return@onGatt}
            if(configTxn!=null){configWritten(status);return@onGatt}
            val exchange = onboardExchange
            if (exchange != null) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    listener.onboardResult("GATT отклонил команду БК: $status. Повтора нет.")
                    fail("Запись БК отклонена: $status")
                    return@onGatt
                }
                exchange.acknowledgeWrite()
                log("БК: запись GATT подтверждена")
                if (exchange.complete) completeOnboard()
                else armOnboardTimer(5000, "Нет ответа конфигурации БК после успешной записи GATT")
                return@onGatt
            }
            if (state == State.STREAM_START || state == State.STREAM_STOP) {
                check(status == BluetoothGatt.GATT_SUCCESS) { "ChoiceValue отклонён: $status" }
                if (state == State.STREAM_STOP) {
                    finishStreamStop()
                } else {
                    streamAck = true
                    if (stopRequested) sendStreamStop()
                    else if (streamSeen) { enterStream(); maybeCheckOnboard() }
                    else timeout(3_000) { streamFailed("Нет пакетов ChoiceValue") }
                }
                return@onGatt
            }
            if (state != State.QUERYING) return@onGatt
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

    private fun settleConnection() {
        log("GATT: ожидание стабилизации ${GattStartup.QUIET_MS} мс после MTU/CCCD")
        timeout(GattStartup.QUIET_MS) {
            if (state == State.SETTLING) {
                log("GATT готов к обмену")
                setState(State.READY)
            }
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

    /** Explicit foreground read-only snapshot or adapter-side periodic stream. */
    fun startTelemetry(continuous: Boolean) {
        if (state != State.READY || batch) return
        if (version != null && version?.supported != true) {
            log("Версия протокола не проверена для телеметрии: $version")
            return
        }
        queue.clear()
        if (version == null) queue.addLast(Protocol.Query.VERSION)
        // Largest known aggregate is under 100 bytes. Reserve room for ATT overhead.
        streamingFallback = continuous && mtuSize < 110
        if (continuous && !streamingFallback) queue.addLast(Protocol.Query.DEVICE)
        else queue.addAll(Protocol.telemetryQueries)
        batch = true
        live = continuous
        listener.polling(true, live)
        log(if (live) "Начато наблюдение (только чтение)" else "Чтение снимка телеметрии")
        if (streamingFallback) log("MTU мал для ChoiceValue; последовательное чтение")
        advanceBatch()
    }

    fun stopTelemetry(reason: String = "Чтение остановлено") {
        handler.removeCallbacks(nextQuery)
        queue.clear()
        if (state == State.STREAM_START || state == State.STREAMING || state == State.STREAM_STOP) {
            fallbackAfterStop = false
            stopRequested = true
            updateOnboardControls()
            log(reason)
            if (state == State.STREAMING || (state == State.STREAM_START && streamAck)) sendStreamStop()
            return
        }
        finishBatch(reason)
    }

    private fun finishBatch(reason: String) {
        handler.removeCallbacks(nextQuery)
        queue.clear()
        if (batch) {
            batch = false
            live = false
            log(reason)
            listener.polling(false, false)
        }
    }

    private fun advanceBatch() {
        if (!batch || state != State.READY) return
        if (queue.isEmpty() && live && !streamingFallback) {
            startStream()
            return
        }
        if (queue.isEmpty() && live) {
            queue.addAll(Protocol.telemetryQueries.filterNot { it in timedOut })
        }
        while (queue.isNotEmpty()) {
            val query = queue.removeFirst()
            if (query in timedOut) {
                listener.unavailable(query, "Нет ответа; повтор после переподключения")
                if (query == Protocol.Query.VERSION || query == Protocol.Query.DEVICE) {
                    finishBatch("Нет обязательного ответа")
                    return
                }
                continue
            }
            send(query)
            return
        }
        finishBatch("Снимок завершён")
    }

    private fun scheduleNext() {
        if (batch) handler.postDelayed(nextQuery, if (live) 50 else 100)
    }

    private fun startStream() {
        try {
            streamAck = false
            streamSeen = false
            stopRequested = false
            fallbackAfterStop = false
            lastSeen.clear()
            lastDevice = null
            lastMovement = null
            lastSensors = null
            onboard = null
            modelCheckAttempted=false
            configSnapshots.clear()
            streamStartedAt = SystemClock.elapsedRealtime()
            lastPacketAt = 0L
            setState(State.STREAM_START)
            streamWrite(Protocol.streamStart())
            timeout(8_000) { fail("Таймаут записи ChoiceValue start") }
        } catch (e: Exception) { fail("Ошибка запуска потока: $e") }
    }

    private fun streamWrite(data: ByteArray,kind:String="ChoiceValue") {
        val gatt = currentGatt ?: error("Нет соединения")
        val ch = characteristic ?: error("Нет характеристики")
        log("TX $kind: ${Protocol.hex(data)}")
        val started = if (Build.VERSION.SDK_INT >= 33) {
            val result = gatt.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            log("writeCharacteristic: $result")
            result == BluetoothStatusCodes.SUCCESS
        } else {
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ch.value = data
            gatt.writeCharacteristic(ch)
        }
        check(started) { "Запись ChoiceValue не запущена" }
        listener.diagnosticFrame("tx",data,SystemClock.elapsedRealtime())
    }

    private fun enterStream() {
        if (state == State.STREAM_START) {
            log("ChoiceValue: поток принят, интервал запрошен ${Protocol.STREAM_INTERVAL_MS} мс")
            setState(State.STREAMING)
        }
        timeout(4_000) { streamFailed("Поток остановился (4 сек без данных)") }
    }

    private fun receiveStream(data: ByteArray, arrivedAt: Long) {
        if (stopRequested) return
        val decoded = Protocol.decodeChoice(data)
        if (decoded == null) {
            log("Некорректный пакет ChoiceValue: ${Protocol.hex(data)}")
            return
        }
        if (decoded.isEmpty()) { log("ChoiceValue: пустой ответ"); return }
        val now = SystemClock.elapsedRealtime()
        val interval = if (lastPacketAt == 0L) "первый за ${arrivedAt - streamStartedAt} мс" else "${arrivedAt - lastPacketAt} мс"
        lastPacketAt = arrivedAt
        streamSeen = true
        log("RX ChoiceValue ($interval, UI=${now - arrivedAt} мс, групп=${decoded.size}): ${Protocol.hex(data)}")
        (decoded[Protocol.Query.DEVICE] as? Protocol.Reading.Device)?.let { lastDevice = it }
        (decoded[Protocol.Query.MOVEMENT] as? Protocol.Reading.Movement)?.let { lastMovement = it }
        (decoded[Protocol.Query.SENSORS] as? Protocol.Reading.Sensors)?.let { lastSensors = it }
        val deviceReading = decoded[Protocol.Query.DEVICE] as? Protocol.Reading.Device
        if (deviceReading?.activated == false) {
            stopTelemetry("Устройство не активировано; чтение остановлено")
            return
        }
        decoded.forEach { (query, reading) ->
            lastSeen[query] = arrivedAt
            listener.reading(query, reading)
        }
        // Do not display stale values as live if a group disappears from a partial response.
        for (q in Protocol.telemetryQueries) {
            if (now - (lastSeen[q] ?: streamStartedAt) > 4000) listener.unavailable(q, "Нет свежего ответа")
        }
        if (streamAck) enterStream()
        maybeCheckOnboard()
        updateOnboardControls()
    }

    private fun streamFailed(reason: String) {
        log("$reason; возвращаемся к последовательному опросу")
        for (q in Protocol.telemetryQueries) listener.unavailable(q, "Поток прерван")
        fallbackAfterStop = true
        stopRequested = true
        sendStreamStop()
    }

    private fun sendStreamStop() {
        if (state == State.STREAM_STOP) return
        cancelTimer()
        updateOnboardControls()
        // Never start a second GATT operation while a display transaction is pending.
        if (onboardExchange != null || configTxn!=null) return
        try {
            setState(State.STREAM_STOP)
            streamWrite(Protocol.streamStop())
            timeout(4_000) { closeNow("Нет подтверждения остановки потока") }
        } catch (e: Exception) { closeNow("Ошибка остановки потока: $e") }
    }

    private fun finishStreamStop() {
        cancelTimer()
        log("ChoiceValue: запись остановки подтверждена GATT")
        val closeReason = disconnectAfterStop
        if (closeReason != null) { closeNow(closeReason); return }
        if(lightLabel!=null){finishBatch("Телеметрия приостановлена");beginLightScan();return}
        setState(State.READY)
        if (fallbackAfterStop && batch) {
            streamingFallback = true
            fallbackAfterStop = false
            stopRequested = false
            queue.addAll(Protocol.telemetryQueries)
            scheduleNext()
        } else finishBatch("Наблюдение остановлено")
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
            listener.diagnosticFrame("tx",data,sentAt)
            timeout(10_000) { fail("Таймаут подтверждения записи: ${query.title}") }
        } catch (e: Exception) { fail("Ошибка запроса: $e") }
    }

    private fun receive(gatt: BluetoothGatt, uuid: java.util.UUID, data: ByteArray) {
        val arrivedAt = SystemClock.elapsedRealtime()
        onGatt(gatt) {
        if (uuid == Protocol.CHARACTERISTIC && data.isNotEmpty()) {
            listener.diagnosticFrame("rx",data,arrivedAt)
            val id = data[0].toInt() and 0xff
            if(state==State.CAN_SCAN){lightReceived(data,arrivedAt);return@onGatt}
            if(configReceived(data))return@onGatt
            if(id==Protocol.SCANNER_VALUE_ID || id==Protocol.SCANNER_ACTION_ID)return@onGatt
            if (id == Protocol.ONBOARD_CONFIG_ID || id == Protocol.ONBOARD_ACTION_ID) {
                log("RX БК: ${Protocol.hex(data)}")
                val exchange = onboardExchange
                if (exchange != null && exchange.receive(data)) completeOnboard()
                else if (Protocol.isOnboardAck(data)) log("БК: дополнительный ответ 42 (без привязки к кнопке)")
                else log("БК: неожиданный или некорректный ответ")
                return@onGatt
            }
        }
        if (uuid == Protocol.CHARACTERISTIC && (state == State.STREAM_START || state == State.STREAMING) &&
            data.isNotEmpty() && (data[0].toInt() and 0xff) == Protocol.CHOICE_ID) {
            receiveStream(data, arrivedAt)
            return@onGatt
        }
        if (state == State.STREAM_STOP || (data.isNotEmpty() && (data[0].toInt() and 0xff) == Protocol.CHOICE_ID)) return@onGatt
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
        if (!writeConfirmed) {
            // A correct application reply proves this request arrived, but it does not
            // release Android's outstanding ATT write. Never start another write on it.
            timeout(GattStartup.REPLY_WITHOUT_ACK_MS) {
                fail("Получен ответ ${query.title}, но Android не подтвердил GATT-запись; переподключение")
            }
        }
        completeQuery()
        }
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
        if (query == Protocol.Query.VERSION || query == Protocol.Query.DEVICE) {
            fail("Нет обязательного ответа: ${query.title}")
        } else {
            setState(State.READY)
            scheduleNext()
        }
    }

    private fun fail(reason: String) { log("ОШИБКА: $reason"); closeNow("Отключение после ошибки") }

    fun disconnect(reason: String = "Отключение пользователем") {
        if(state==State.CAN_SCAN){lightClose=reason;stopLightCapture();return}
        if (state == State.STREAM_START || state == State.STREAMING || state == State.STREAM_STOP) {
            disconnectAfterStop = reason
            stopTelemetry("Остановка потока перед отключением")
            return
        }
        closeNow(reason)
    }

    private fun closeNow(reason: String) {
        if (state == State.SCANNING || state == State.AUTO_SCANNING) { log(reason); stopScan(); return }
        cancelTimer()
        handler.removeCallbacks(lightPoll)
        if(lightLabel!=null)listener.lightScanStatus("CAN: $reason",false)
        lightLabel=null;lightStage=null;lightCancel=false;lightClose=null
        cancelOnboardTimer()
        cancelConfigTimer();handler.removeCallbacks(configVerify)
        configTxn?.let{listener.settingResult(it.item,null,"Обмен прерван; состояние неизвестно. Считай заново.")}
        configTxn=null;configSnapshots.clear()
        handler.removeCallbacks(cooldownRefresh)
        onboardCooldownUntil = 0L
        if (onboardExchange != null) log("БК: ожидавшаяся операция прервана, не повторяем")
        onboardExchange = null
        onboard = null
        modelCheckAttempted=false
        lastDevice = null
        lastMovement = null
        lastSensors = null
        finishBatch("Чтение остановлено")
        disconnectAfterStop = null
        streamAck = false
        streamSeen = false
        stopRequested = false
        fallbackAfterStop = false
        lastSeen.clear()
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

