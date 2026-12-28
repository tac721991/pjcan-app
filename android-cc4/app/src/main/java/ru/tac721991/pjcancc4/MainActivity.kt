package ru.tac721991.pjcancc4

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothDevice
import android.content.Intent
import org.json.JSONObject
import org.json.JSONArray
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.util.TypedValue
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Foreground telemetry, native BLE diagnostics, and manual onboard-display controls. */
@SuppressLint("MissingPermission")
class MainActivity : Activity(), BleClient.Listener {
    private lateinit var client: BleClient
    private lateinit var diagnostics:DeveloperDiagnostics
    private lateinit var appRoot:View
    private var diagnosticIndicator:TextView?=null
    private var lastMovementSeen=0L
    private var diagVolume:Int?=null
    private var diagMuted:Boolean?=null
    private var diagVolumeAt=0L
    private fun diagnosticParked()=reconnect.foreground && currentState==BleClient.State.STREAMING &&
        visual.live && lastMovementSeen>0 && SystemClock.elapsedRealtime()-lastMovementSeen in 0..1800 &&
        visual.movement?.speed==0.0
    private fun diagnosticState():JSONObject{
        val fresh=currentState==BleClient.State.STREAMING && visual.live && lastMovementSeen>0 &&
            SystemClock.elapsedRealtime()-lastMovementSeen in 0..1800
        val volumeFresh=diagVolumeAt>0 && SystemClock.elapsedRealtime()-diagVolumeAt in 0..5000
        fun JSONObject.field(key:String,value:Any?)=put(key,value ?: JSONObject.NULL)
        val metrics=JSONObject().field("speed",visual.movement?.speed?.takeIf{fresh})
            .field("rpm",visual.engine?.rpm?.takeIf{fresh})
            .field("voltage",visual.device?.voltage?.takeIf{fresh})
            .field("coolant",visual.engine?.coolant?.takeIf{fresh && visual.engine?.running==true})
            .field("setpoint",visual.setpointCelsius?.takeIf{fresh})
            .field("fan",visual.climate?.fan?.takeIf{fresh})
            .field("volume",diagVolume?.takeIf{volumeFresh && fresh})
            .field("androidVolume",runCatching{getSystemService(android.media.AudioManager::class.java)?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)}.getOrNull())
        val data=JSONObject()
        if(fresh)fullReadings.forEach{(q,v)->data.put(q.title,v)}
        data.put("Свет CC4",cc4LightState())
        if(volumeFresh && fresh)data.put("PJCAN E1 (последнее чтение)","Громкость: $diagVolume; mute: $diagMuted")
        return JSONObject().put("live",fresh).put("state",currentState.name)
            .put("page",pageButtons[selectedPage]?.contentDescription?.toString() ?: "")
            .put("version",versionText.text.toString())
            .put("device","Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
            .put("window","${appRoot.width}×${appRoot.height}px · density=${resources.displayMetrics.density} · fontScale=${resources.configuration.fontScale}")
            .put("ignition",if(fresh)visual.ignition.name else "UNKNOWN")
            .put("metrics",metrics).put("readings",data)
            .put("logs",JSONArray(entries.takeLast(60).map{DeveloperDiagnostics.redact(it)}))
    }
    override fun diagnosticFrame(direction:String,bytes:ByteArray,at:Long){
        if(::diagnostics.isInitialized)diagnostics.frame(direction,bytes,at)
    }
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
    private lateinit var board: LinearLayout
    private val visual = VisualTelemetry()
    private lateinit var climateView: ClimateArtView
    private lateinit var vehicleView: VehicleArtView
    private lateinit var connection: LinearLayout
    private lateinit var connectionStatus: TextView
    private lateinit var savedText: TextView
    private lateinit var retryText: TextView
    private lateinit var savedConnectButton: Button
    private lateinit var forgetButton: Button
    private lateinit var autoSwitch: Switch
    private val pageButtons = linkedMapOf<Int, ImageButton>()
    private var selectedPage = 6
    private val prefs by lazy { getSharedPreferences("pjcan_connection", MODE_PRIVATE) }
    private var savedAddress: String? = null
    private var savedName: String? = null
    private var savedVerified = false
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
    private lateinit var controls: LinearLayout
    private var settingsEditor:SettingsEditor?=null
    private var controlAccess=ControlAvailability.evaluate(false,null,false,false,false,null,false,false)
    private lateinit var settingsPage:LinearLayout
    private lateinit var controlStatus: TextView
    private lateinit var controlResult: TextView
    private val controlButtons = mutableMapOf<Protocol.OnboardButton,Button>()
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
    private val fullReadings = mutableMapOf<Protocol.Query, String>()
    private var detailDialog: AlertDialog? = null
    private var detailQuery: Protocol.Query? = null
    private var scanDialog: AlertDialog? = null
    private var lightDialog:AlertDialog?=null
    private var lightStatusView:TextView?=null
    private var lightLiveView:TextView?=null
    private var lightCaptureButton:Button?=null
    private var lightSampleButton:Button?=null
    private var lightBusy=false
    private var lightQuickButton:Button?=null
    private val lightMarkButtons=mutableListOf<Button>()
    private var lightContinuous=false
    private var lightTrace:CanTrace?=null
    private var lightTraceReport=""
    private var lightTraceStart=0L
    private val lightEntries=ArrayDeque<String>()
    private var lightMessage="Выберите реальное положение переключателя света."
    private var ignitionDiagnostic=false
    private var lastVolumeDiagnostic:String?=null
    private val lightModes=listOf("Выкл.","Габариты","Ближний","Дальний")
    private var currentState = BleClient.State.IDLE
    private var active = false
    private var live = false

    private val bg = AutomotiveColors.bg
    private val panel = AutomotiveColors.panel
    private val surface = AutomotiveColors.surface
    private val muted = AutomotiveColors.muted
    private val accent = AutomotiveColors.cyan
    private val amber = AutomotiveColors.amber
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun text(value: String, size: Float, color: Int = Color.WHITE): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color); includeFontPadding = false }
    private fun column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun rounded(color: Int, radius: Int = 9) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun darkCard(radius:Int=12,translucent:Boolean=true) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(
            Color.argb(if(translucent)230 else 255,18,24,28),
            Color.argb(if(translucent)215 else 255,10,14,17))
    ).apply { cornerRadius=dp(radius).toFloat();setStroke(dp(1),Color.argb(98,66,85,91)) }
    private fun controlBackground(): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled),rounded(Color.rgb(13,15,16),8))
        addState(intArrayOf(android.R.attr.state_pressed),rounded(Color.rgb(35,47,50),8))
        addState(intArrayOf(),rounded(surface,8))
    }
    private fun sectionHeading(label:String): LinearLayout = column().apply {
        addView(text(label,16f,AutomotiveColors.bright).apply { typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) })
        addView(View(this@MainActivity).apply { background=rounded(AutomotiveColors.red,1) },
            LinearLayout.LayoutParams(dp(27),dp(2)).apply { topMargin=dp(5);bottomMargin=dp(7) })
    }
    private fun pageHeader(label:String):LinearLayout=LinearLayout(this).apply {
        orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
        val heading=text(label,18f,AutomotiveColors.bright).apply {
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            setSingleLine(true)
            setHorizontallyScrolling(false)
        }
        val headingWidth=kotlin.math.ceil(heading.paint.measureText(label)).toInt()+dp(14)
        val title=column().apply {
            addView(heading,LinearLayout.LayoutParams(-1,-2))
            addView(View(this@MainActivity).apply {background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(AutomotiveColors.red,Color.TRANSPARENT))}, LinearLayout.LayoutParams(dp(54),dp(2)).apply {topMargin=dp(3)})
        }
        addView(title,LinearLayout.LayoutParams(maxOf(dp(80),headingWidth),-2).apply{marginEnd=dp(10)})
        addView(object:View(this@MainActivity){
            private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas:android.graphics.Canvas){
                if(width<=0 || height<=0)return
                val w=width.toFloat();val h=height.toFloat()
                val path=android.graphics.Path().apply{moveTo(0f,h*.65f);lineTo(w*.68f,h*.65f)
                    cubicTo(w*.72f,h*.65f,w*.72f,h*.35f,w*.76f,h*.35f);lineTo(w,h*.35f)}
                paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=dp(1).toFloat()
                paint.shader=android.graphics.LinearGradient(0f,0f,w,0f,intArrayOf(Color.TRANSPARENT,Color.rgb(44,100,110),accent),
                    floatArrayOf(0f,.65f,1f),android.graphics.Shader.TileMode.CLAMP)
                canvas.drawPath(path,paint)
            }
        },LinearLayout.LayoutParams(0,dp(22),1f))
        setPadding(dp(6),dp(5),dp(8),dp(9))
    }
    private fun styleDialog(dialog: AlertDialog) {
        dialog.window?.setBackgroundDrawable(darkCard(14,false))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(accent)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(muted)
        dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(AutomotiveColors.bright)
    }
    private fun fit(view: TextView, min: Int, max: Int, lines: Int = 1): TextView = view.apply {
        maxLines = lines
        if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private fun action(label: String, click: () -> Unit): Button =
        Button(this).apply {
            text = label; isAllCaps = false; textSize = 14f
            typeface=Typeface.create("sans-serif",Typeface.NORMAL)
            minHeight = dp(44); minimumHeight = dp(44)
            setPadding(dp(5), dp(2), dp(5), dp(2))
            backgroundTintList = null
            background = controlBackground()
            stateListAnimator = null
            elevation = 0f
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
        addView(b, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(5) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = BleClient(this, this)
        diagnostics=DeveloperDiagnostics(this,::diagnosticState,
            {settingsEditor?.diagnosticView() ?: lightDialog?.window?.decorView ?: detailDialog?.window?.decorView
                ?: scanDialog?.window?.decorView ?: appRoot},
            {cmd->
                if(settingsEditor!=null || lightDialog!=null || detailDialog?.isShowing==true || scanDialog?.isShowing==true)false
                else{
                    val page=mapOf("auto" to 6,"climate" to 5,"data" to 1,"journal" to 4)[cmd]
                    if(page==null)false else{showPage(page);true}
                }
            },::diagnosticParked,
            {enabled->diagnosticIndicator?.visibility=if(enabled)View.VISIBLE else View.GONE})
        savedAddress = prefs.getString("address", null)?.takeIf { android.bluetooth.BluetoothAdapter.checkBluetoothAddress(it) }
        savedName = prefs.getString("name", null)
        savedVerified = prefs.getBoolean("verified", savedAddress != null)
        reconnect.enabled = prefs.getBoolean("auto_connect", true)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(bg)
            setPadding(dp(3), dp(1), dp(5), dp(3))
        }
        val rail=column().apply{
            setBackgroundColor(bg)
            setPadding(dp(2),0,dp(2),dp(2))
        }
        status=text("●",15f,AutomotiveColors.red).apply{
            gravity=Gravity.TOP or Gravity.CENTER_HORIZONTAL
            contentDescription="Отключено"
            setOnClickListener {
                Toast.makeText(this@MainActivity, "${connectionStatus.text} · ${modeText.text}", Toast.LENGTH_SHORT).show()
            }
        }
        rail.addView(status,LinearLayout.LayoutParams(-1,dp(18)))
        diagnosticIndicator=text("DEV",10f,accent).apply{
            gravity=Gravity.CENTER;visibility=View.GONE
            contentDescription="Диагностический режим активен"
            setOnClickListener{diagnostics.show()}
        }
        rail.addView(diagnosticIndicator,LinearLayout.LayoutParams(-1,dp(20)))
        val labels=listOf(6 to "Авто",5 to "Климат",1 to "Данные",2 to "БК / часы",3 to "Связь",4 to "Журнал",7 to "Настройки")
        labels.forEach{(index,label)->
            val button=ImageButton(this).apply{
                contentDescription=label
                if(android.os.Build.VERSION.SDK_INT>=26)tooltipText=label
                scaleType=ImageView.ScaleType.CENTER
                setPadding(0,0,0,0);backgroundTintList=null;stateListAnimator=null;elevation=0f
                minimumHeight=0;minimumWidth=0
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener{showPage(index)}
            }
            pageButtons[index]=button
            rail.addView(button,LinearLayout.LayoutParams(-1,0,1f).apply{bottomMargin=dp(3)})
        }
        root.addView(rail,LinearLayout.LayoutParams(dp(66),-1))
        root.addView(View(this).apply{setBackgroundColor(Color.rgb(28,37,39))},LinearLayout.LayoutParams(dp(1),-1).apply{marginEnd=dp(5)})
        val content = column()
        // No permanent diagnostic header on visual pages. Detailed status lives in Связь.
        versionText = fit(text("v0.7.4",12f,muted),10,12,2)
        modeText = fit(text("Данные ещё не получены",12f,muted),10,12,3)

        val body = FrameLayout(this).apply { background=MazdaAtmosphere() }
        climateView = ClimateArtView(this, visual)
        body.addView(climateView, FrameLayout.LayoutParams(-1, -1))
        vehicleView = VehicleArtView(this, visual)
        body.addView(vehicleView, FrameLayout.LayoutParams(-1, -1))
        board = column()
        board.addView(pageHeader("ДАННЫЕ"),LinearLayout.LayoutParams(-1,-2))
        // Four columns × two equally sized rows, constrained by the actual app viewport.
        val groups = listOf(
            listOf(Protocol.Query.ENGINE to "Двигатель", Protocol.Query.FUEL to "Топливо",
                Protocol.Query.MOVEMENT to "Движение", Protocol.Query.DEVICE to "Адаптер"),
            listOf(Protocol.Query.CLIMATE to "Климат", Protocol.Query.DOORS to "Двери",
                Protocol.Query.TEMPERATURE to "Температура", Protocol.Query.SENSORS to "Сигналы"))
        groups.forEachIndexed { index, group ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            group.forEach { (query, label) -> addCard(row, query, label) }
            board.addView(row, LinearLayout.LayoutParams(-1, 0, 1f).apply { if (index == 0) bottomMargin = dp(5) })
        }
        body.addView(board, FrameLayout.LayoutParams(-1, -1))

        controls = createControlPage()
        body.addView(controls, FrameLayout.LayoutParams(-1, -1))
        controls.visibility = View.GONE
        connection = createConnectionPage()
        body.addView(connection, FrameLayout.LayoutParams(-1, -1))
        connection.visibility = View.GONE
        settingsPage=createSettingsPage()
        body.addView(settingsPage,FrameLayout.LayoutParams(-1,-1))
        settingsPage.visibility=View.GONE

        journal = column().apply {
            background = darkCard()
            setPadding(dp(9), dp(7), dp(9), dp(7))
        }
        logText = text("", 12f, Color.rgb(209, 224, 235)).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(false)
        }
        logScroll = ScrollView(this).apply { addView(logText); isFillViewport = true }
        journal.addView(pageHeader("ЖУРНАЛ"),LinearLayout.LayoutParams(-1,-2))
        journal.addView(text("Последние 36 строк • копирование всего журнала (до 700 строк)", 12f, muted))
        journal.addView(logScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        journal.addView(buttonRow(action("Копировать") { copyLog() }, action("Очистить") {
            entries.clear(); logText.text = ""
        }))
        body.addView(journal, FrameLayout.LayoutParams(-1, -1))
        journal.visibility = View.GONE
        content.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, LinearLayout.LayoutParams(0, -1, 1f))
        appRoot=root
        setContentView(root)
        root.post {
            log("Размер окна: ${root.width}×${root.height}px; область вкладок: ${body.width}×${body.height}px; density=${resources.displayMetrics.density}; fontScale=${resources.configuration.fontScale}")
        }
        state(BleClient.State.IDLE)
        showPage(6)
        onboardControls(controlAccess)
        log("PJCAN CC4 0.7.4, Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}")
        log("Перед тестом отключи PJCAN от телефона и nRF Connect.")
    }

    private fun createConnectionPage(): LinearLayout {
        val page=column().apply{addView(pageHeader("СВЯЗЬ"),LinearLayout.LayoutParams(-1,-2))}
        val columns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL }
        fun panelColumn(title: String): LinearLayout = column().apply {
            background = darkCard()
            setPadding(dp(10), dp(9), dp(10), dp(9))
            addView(sectionHeading(title))
        }
        val left = panelColumn("Подключение")
        connectionStatus = text("Отключено", 12f, muted)
        left.addView(connectionStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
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
        // Discovered devices use a separate selection dialog instead of pushing the page down.

        val middle = panelColumn("Автоподключение")
        autoSwitch = Switch(this).apply {
            text = "Включено"
            setTextColor(Color.WHITE)
            textSize = 13f
            minHeight = dp(44)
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
        middle.addView(autoSwitch)
        savedText = fit(text("", 13f, AutomotiveColors.bright), 10, 13, 3).apply { gravity=Gravity.CENTER_VERTICAL }
        retryText = fit(text("", 12f, muted), 10, 12, 3).apply { gravity=Gravity.TOP }
        middle.addView(savedText, LinearLayout.LayoutParams(-1, dp(64)).apply{topMargin=dp(6)})
        middle.addView(retryText, LinearLayout.LayoutParams(-1, dp(58)).apply{topMargin=dp(5)})
        forgetButton = action("Забыть устройство") {
            cancelRetry()
            reconnect.pause()
            savedAddress = null
            savedName = null
            savedVerified = false
            prefs.edit().remove("address").remove("name").remove("verified").apply()
            log("Сохранённый PJCAN удалён")
            updateButtons()
            updateConnectionInfo()
        }
        middle.addAction(forgetButton)

        val right = panelColumn("Телеметрия")
        right.addView(versionText,LinearLayout.LayoutParams(-1,dp(25)))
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
        right.addView(buttonRow(action("Проверка света"){showLightDiagnostics()},action("Ключ ACC / ON"){showLightDiagnostics(true)}))
        right.addView(modeText,LinearLayout.LayoutParams(-1,dp(49)).apply { topMargin=dp(6) })
        
        listOf(left, middle, right).forEachIndexed { index, view ->
            columns.addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply { if (index > 0) marginStart = dp(6) })
        }
        page.addView(columns,LinearLayout.LayoutParams(-1,0,1f))
        return page
    }

    private fun addLightEntry(message:String){
        lightEntries.addLast("${clock.format(Date())} $message")
        while(lightEntries.size>1600)lightEntries.removeFirst()
    }
    private fun lightSnapshot(label:String):Boolean{
        val d=visual.device;val sensors=visual.sensors
        if(currentState!=BleClient.State.STREAMING || !visual.live || d==null || sensors==null ||
            visual.movement?.speed!=0.0 || (!ignitionDiagnostic && (!sensors.acc || !sensors.handbrake))){
            lightStatusView?.text=if(ignitionDiagnostic)"Нужен онлайн-поток и свежая скорость 0." else "Сначала запустите онлайн-поток на стоянке с ACC и ручником."
            return false
        }
        val record="$label: RPM=${visual.engine?.rpm ?: "?"}, ДВС=${visual.engine?.running ?: "?"}, AMP_ILLUM=${if(d.ampOutput)1 else 0}, HIGH_BEAM=${if(sensors.highBeam)1 else 0}, " +
            "ACC=${if(sensors.acc)1 else 0}, Ручник=${if(sensors.handbrake)1 else 0}, ${cc4LightState()}"
        addLightEntry(record)
        diagnostics.event("mark",DiagnosticTrace.quote(record))
        log("${if(ignitionDiagnostic)"IGN" else "LIGHT"} $record")
        lightMessage="Зафиксировано: $record"
        lightStatusView?.text=lightMessage
        return true
    }
    private fun cc4LightState():String{
        val night=resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        val brightness=runCatching{android.provider.Settings.System.getInt(contentResolver,android.provider.Settings.System.SCREEN_BRIGHTNESS)}.getOrNull()
        return "CC4_UI_MODE=$night, CC4_BRIGHTNESS=${brightness ?: "?"}, WINDOW=${window.attributes.screenBrightness}"
    }
    private fun updateLightDialog(){
        val d=visual.device;val sensors=visual.sensors
        val online=currentState==BleClient.State.STREAMING && visual.live
        val shown=if(lightBusy && lightContinuous && lightTrace!=null){
            val left=(120-(SystemClock.elapsedRealtime()-lightTraceStart)/1000).coerceAtLeast(0L)
            "Запись: ${lightTrace?.currentLabel} • ${left} с • ${lightTrace?.frameCount} кадров"
        }else if(online && ignitionDiagnostic && sensors!=null)
            "ACC: ${if(sensors.acc)1 else 0} • Ручник (бит): ${if(sensors.handbrake)1 else 0} • RPM: ${visual.engine?.rpm ?: "?"}"
        else if(online && d!=null && sensors!=null)
            "AMP_ILLUM: ${if(d.ampOutput)1 else 0}  •  Дальний: ${if(sensors.highBeam)1 else 0}"
        else "Текущие сигналы: —"
        if(lightLiveView?.text?.toString()!=shown)lightLiveView?.text=shown
        lightSampleButton?.isEnabled=online && !lightBusy
        lightQuickButton?.isEnabled=online && !lightBusy
        lightCaptureButton?.isEnabled=lightBusy || online
        val captureText=if(lightBusy)"Остановить CAN" else "Запись CAN · 120 с"
        if(lightCaptureButton?.text?.toString()!=captureText)lightCaptureButton?.text=captureText
        lightMarkButtons.forEach{it.isEnabled=lightBusy && lightContinuous && lightTrace!=null}
    }
    private fun showLightDiagnostics(ignition:Boolean=false){
        if(lightDialog!=null)return
        if(ignitionDiagnostic!=ignition){lightEntries.clear();lightTraceReport="";lightMessage="Нет записей"}
        ignitionDiagnostic=ignition
        val modes=if(ignition)listOf("Ключ ACC","Ключ ON","ДВС запущен") else lightModes
        val body=column().apply{setPadding(dp(18),dp(8),dp(18),dp(8))}
        body.addView(text(if(ignition)"Только на стоянке. Подними ручник физически. Сними показания в ACC и ON. Для записи CAN начни в ON с ручником, затем отметь каждое положение ключа (10–15 с). Не отпускай ручник во время записи." else "Только на стоянке с ACC и ручником. Включите нужный свет вручную, сразу нажмите его отметку. Держите каждое положение 10–15 с; сначала повторите два режима, затем переходите к другим. Телеметрия на время записи приостановлена.",12f,muted))
        val selected=Spinner(this).apply{
            adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,modes)
        }
        body.addView(selected,LinearLayout.LayoutParams(-1,dp(43)))
        lightLiveView=text("Текущие сигналы: —",15f,accent)
        body.addView(lightLiveView,LinearLayout.LayoutParams(-1,dp(28)))
        lightSampleButton=action("Снимок сигналов"){lightSnapshot(modes[selected.selectedItemPosition])}
        fun startCapture(continuous:Boolean){
            val label=modes[selected.selectedItemPosition]
            if(!lightSnapshot(label))return
            if(visual.liveSensors?.handbrake!=true || visual.liveSensors?.acc!=true){lightStatusView?.text="Запуск CAN: нужен ON с подтверждённым ручником.";return}
            lightContinuous=continuous
            if(continuous){
                lightTrace=null;lightTraceReport=""
                val initial=lightEntries.lastOrNull();lightEntries.clear();initial?.let{lightEntries.addLast(it)}
                addLightEntry("BEGIN TRACE • $label")
            }
            else addLightEntry("BEGIN CAN • $label")
            client.captureLight(label,continuous)
        }
        lightCaptureButton=action("Запись CAN · 120 с"){
            if(lightBusy)client.stopLightCapture() else startCapture(true)
        }
        lightQuickButton=action("5 с"){startCapture(false)}
        body.addView(buttonRow(lightSampleButton!!,lightQuickButton!!,lightCaptureButton!!))
        lightMarkButtons.clear()
        fun markButton(label:String)=action(label){
            val trace=lightTrace
            if(lightBusy && lightContinuous && trace!=null &&
                trace.mark(label,SystemClock.elapsedRealtime())){
                addLightEntry("MARK $label • ${cc4LightState()}")
                diagnostics.event("mark",DiagnosticTrace.quote("$label • ${cc4LightState()}"))
                lightStatusView?.text="Отмечено: $label"
                updateLightDialog()
            }
        }.also{lightMarkButtons.add(it)}
        body.addView(buttonRow(*modes.map{markButton(it)}.toTypedArray()))
        if(!ignition)body.addView(buttonRow(markButton("Тормоз отпущен"),markButton("Тормоз нажат")))
        lightStatusView=fit(text(lightMessage,13f,AutomotiveColors.bright),11,13,3)
        body.addView(lightStatusView,LinearLayout.LayoutParams(-1,dp(54)).apply{topMargin=dp(6)})
        val copy=action("Копировать результаты"){
            if(lightBusy){Toast.makeText(this,"Сначала завершите запись",Toast.LENGTH_SHORT).show();return@action}
            val result=listOf(lightEntries.joinToString("\n"),lightTraceReport).filter{it.isNotBlank()}.joinToString("\n\n")
            if(result.isNotEmpty()){
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("PJCAN light diagnostics",result))
                Toast.makeText(this,"Результаты скопированы",Toast.LENGTH_SHORT).show()
            }else Toast.makeText(this,"Нет записей",Toast.LENGTH_SHORT).show()
        }
        val reset=action("Очистить"){if(!lightBusy){lightEntries.clear();lightTraceReport="";lightTrace=null;lightMessage="Записи очищены";lightStatusView?.text=lightMessage}}
        body.addView(buttonRow(copy,reset))
        val scroll=ScrollView(this).apply{addView(body)}
        val dialog=AlertDialog.Builder(this).setTitle(if(ignition)"Проверка зажигания" else "Проверка света").setView(scroll).setNegativeButton("Закрыть",null).create()
        lightDialog=dialog
        dialog.setOnDismissListener{
            client.stopLightCapture()
            lightDialog=null;lightStatusView=null;lightLiveView=null;lightCaptureButton=null;lightSampleButton=null;lightQuickButton=null;lightMarkButtons.clear()
        }
        dialog.show();styleDialog(dialog);updateLightDialog()
    }
    override fun lightScanStatus(message:String,active:Boolean){
        lightBusy=active;lightMessage=message
        if(!active && lightTrace!=null){
            lightTraceReport=lightTrace!!.report(SystemClock.elapsedRealtime())
            lightTrace=null
        }
        if(!active)lightContinuous=false
        addLightEntry(message);log("${if(ignitionDiagnostic)"IGN" else "LIGHT"} $message")
        lightStatusView?.text=message
        updateLightDialog()
    }
    override fun lightScanStarted(label:String,startedAt:Long){
        if(lightContinuous){
            lightTraceStart=startedAt;lightTrace=CanTrace(startedAt,label)
            lightStatusView?.text=if(ignitionDiagnostic)"Запись началась. Переключайте ключ и отмечайте положения." else "Запись началась. Переключайте свет и отмечайте положения."
        }
        updateLightDialog()
    }
    override fun lightScanFrames(label:String,frames:List<Protocol.CanFrame>,arrivedAt:Long){
        diagnostics.event("can",JSONObject().put("label",label).put("frames",JSONArray(frames.map{
            JSONObject().put("id",it.id.toString(16)).put("data",Protocol.hex(it.data)).put("timestamp",it.timestamp.toString())
        })).toString(),arrivedAt)
        if(lightContinuous){
            lightTrace?.receive(frames,arrivedAt)
            updateLightDialog()
        }else{
            frames.forEach{frame->
                addLightEntry("$label ID=${frame.id.toString(16).uppercase(Locale.ROOT)} DLC=${frame.data.size} ${Protocol.hex(frame.data)} t=${frame.timestamp}")
            }
            lightStatusView?.text="$label • получено кадров: ${frames.size} (последний пакет)"
        }
    }

    private fun updateConnectionInfo() {
        if (!::savedText.isInitialized || !::retryText.isInitialized) return
        val selected = savedAddress?.let { "${savedName ?: "PJCAN"}\n$it\n${if (savedVerified) "Проверен" else "Ожидает проверки"}" } ?: "Устройство ещё не сохранено"
        if (savedText.text.toString() != selected) savedText.text = selected
        val hint = when {
            !reconnect.enabled -> "Автоподключение выключено"
            savedAddress == null -> "Выбери PJCAN при первом подключении"
            reconnect.paused -> "Приостановлено до ручного подключения"
            !permissionsGranted() -> "Нажми «Подключить сохранённый» и разреши Bluetooth"
            currentState == BleClient.State.AUTO_SCANNING -> "Ищем сохранённый PJCAN в эфире…"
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
        if (manual) {
            if (address != savedAddress || name != savedName) {
                savedAddress = address
                savedName = name
                savedVerified = false
                prefs.edit().putString("address", address).putString("name", name).putBoolean("verified", false).apply()
                log("Выбран PJCAN $address; проверка будет выполнена при установлении связи")
            }
            reconnect.resume()
            updateConnectionInfo()
        }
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
        if (savedAddress != address) return
        if (!savedVerified) {
            savedVerified = true
            prefs.edit().putBoolean("verified", true).apply()
            log("PJCAN проверен: $address")
        }
        updateButtons()
        updateConnectionInfo()
        if (openDashboardOnVerified && selectedPage == 3) showPage(6)
        openDashboardOnVerified = false
    }

    private fun addCard(parent: LinearLayout, query: Protocol.Query, heading: String) {
        val c = column().apply {
            background = darkCard()
            setPadding(dp(9), dp(8), dp(9), dp(8))
            isClickable = true
            setOnClickListener {
                detailDialog?.dismiss()
                val dialog = AlertDialog.Builder(this@MainActivity, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle(heading)
                    .setMessage(fullReadings[query] ?: "Нет данных")
                    .setPositiveButton("Закрыть", null).create()
                detailDialog = dialog
                detailQuery = query
                dialog.setOnDismissListener { if (detailDialog === dialog) { detailDialog = null; detailQuery = null } }
                dialog.show()
                styleDialog(dialog)
            }
        }
        val cardHeader=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        cardHeader.addView(fit(text(heading,14f,AutomotiveColors.bright).apply{
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        },10,14),LinearLayout.LayoutParams(0,dp(28),1f))
        val options=AdapterSettings.forCard(query)
        if(options.isNotEmpty()){
            val menu=TextView(this).apply{
                text="☰";textSize=19f;setTextColor(accent);gravity=Gravity.CENTER
                contentDescription="Настройки LCD: $heading"
                isClickable=true;isFocusable=true
                if(Build.VERSION.SDK_INT>=26)tooltipText="Настройки LCD"
                background=controlBackground()
                setOnClickListener{showSettings("LCD · $heading",options)}
            }
            cardHeader.addView(menu,LinearLayout.LayoutParams(dp(42),dp(36)))
        }
        c.addView(cardHeader,LinearLayout.LayoutParams(-1,-2))
        c.addView(View(this).apply { setBackgroundColor(AutomotiveColors.edge) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin=dp(4) })
        val value = fit(text("—", 14f, muted), 10, 15, 4).apply { gravity = Gravity.CENTER_VERTICAL }
        val updated = fit(text("Нет данных", 10f, muted), 9, 11)
        c.addView(value, LinearLayout.LayoutParams(-1, 0, 1f))
        c.addView(updated, LinearLayout.LayoutParams(-1, dp(13)))
        cards[query] = value to updated
        parent.addView(c, LinearLayout.LayoutParams(0, -1, 1f).apply { if (parent.childCount > 0) marginStart = dp(5) })
    }

    private fun refreshVisuals() {
        if (::climateView.isInitialized && climateView.visibility == View.VISIBLE) climateView.invalidate()
        if (::vehicleView.isInitialized && vehicleView.visibility == View.VISIBLE) vehicleView.invalidate()
    }

    private fun clearReadings() {
        visual.clear()
        lastMovementSeen=0L;diagVolume=null;diagMuted=null;diagVolumeAt=0L
        refreshVisuals()
        fullReadings.clear()
        detailDialog?.setMessage("Нет данных")
        for ((value, updated) in cards.values) {
            value.text = "—"; value.setTextColor(muted); updated.text = "Нет данных"
        }
    }

    private fun createControlPage(): LinearLayout {
        val layout = column().apply {
            setPadding(dp(7), dp(5), dp(7), dp(5))
        }
        layout.addView(pageHeader("БК / ЧАСЫ"),LinearLayout.LayoutParams(-1,-2))
        val strip = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        controlStatus = fit(text("Ожидание подключения PJCAN.", 13f, muted), 10, 13, 2)
        strip.addView(controlStatus, LinearLayout.LayoutParams(0, dp(44), 2f))
        layout.addView(strip, LinearLayout.LayoutParams(-1, dp(44)))
        controlResult = fit(text("Команды ещё не отправлялись", 12f, muted), 10, 12, 2)
        layout.addView(controlResult, LinearLayout.LayoutParams(-1, dp(24)))
        val group = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun box(title: String): LinearLayout = column().apply {
            background = darkCard()
            setPadding(dp(10), dp(9), dp(10), dp(8))
            addView(sectionHeading(title))
        }
        fun command(button: Protocol.OnboardButton, label: String = button.title): Button = action(label) {
            if(button==Protocol.OnboardButton.HOLD_INFO){
                val d=AlertDialog.Builder(this,android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Удержание INFO")
                    .setMessage("Если на дисплее часы — вход в БК; если уже БК — возможно обнуление среднего расхода. Продолжить?")
                    .setNegativeButton("Отмена",null).setPositiveButton("Отправить"){_,_->client.pressOnboard(button)}.create()
                d.show();styleDialog(d)
            }else client.pressOnboard(button)
        }.also { controlButtons[button]=it }
        val clock = box("Штатные часы")
        clock.addAction(command(Protocol.OnboardButton.CLOCK, "CLOCK · часы"))
        clock.addAction(command(Protocol.OnboardButton.HOLD_CLOCK, "Уд. CLOCK · настройка"))
        clock.addView(fit(text("Дождись мигания часов.", 12f, muted), 10, 12, 2), LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin=dp(6) })
        val adjust = box("Настройка")
        adjust.addView(buttonRow(command(Protocol.OnboardButton.HOURS, "H · часы +"), command(Protocol.OnboardButton.MINUTES, "M · минуты +")),
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(3) })
        adjust.addAction(command(Protocol.OnboardButton.FORMAT))
        val trip = box("Бортовой компьютер")
        trip.addAction(command(Protocol.OnboardButton.HOLD_INFO, "Уд. INFO · вход в БК"))
        trip.addAction(command(Protocol.OnboardButton.INFO, "INFO · следующий"))
        trip.addView(fit(text("Вход в БК при остановке без ручника. Удержание INFO в режиме БК может сбросить расход.", 12f, muted), 10, 12, 3),
            LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin=dp(6) })
        listOf(clock, adjust, trip).forEachIndexed { index, view ->
            group.addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply { if (index > 0) marginStart = dp(5) })
        }
        layout.addView(group, LinearLayout.LayoutParams(-1, 0, 1f).apply{topMargin=dp(5);bottomMargin=dp(6)})
        layout.addView(fit(text("CLOCK / INFO — переключение. Настройка часов — при остановке в ACC или ON.", 12f, muted), 10, 12),
            LinearLayout.LayoutParams(-1, dp(18)))
        return layout
    }

    private fun createSettingsPage():LinearLayout=column().apply{
        addView(pageHeader("НАСТРОЙКИ"),LinearLayout.LayoutParams(-1,-2))
        val row=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.HORIZONTAL}
        AdapterSettings.generalGroups.forEachIndexed{index,(heading,items)->
            val group=column().apply{
                background=darkCard()
                setPadding(dp(10),dp(9),dp(10),dp(8))
                addView(sectionHeading(heading))
                items.forEach{item->
                    val label=if(item==AdapterSettings.Item.DATETIME)"Синхронизация даты и времени"
                        else item.title.removePrefix("LCD · ")
                    addAction(action(label){showSettings(item.title,listOf(item))})
                }
            }
            row.addView(ScrollView(this@MainActivity).apply{isFillViewport=true;addView(group)},
                LinearLayout.LayoutParams(0,-1,1f).apply{if(index>0)marginStart=dp(5)})
        }
        addView(row,LinearLayout.LayoutParams(-1,0,1f))
        addAction(action("Диагностика / LAN"){diagnostics.show()})
        addView(fit(text("Параметры вывода телеметрии на LCD — в карточках «Данные».",12f,muted),10,12,2),
            LinearLayout.LayoutParams(-1,dp(24)).apply{topMargin=dp(5)})
    }

    private fun showSettings(title:String,items:List<AdapterSettings.Item>){
        if(settingsEditor!=null || items.isEmpty())return
        val editor=SettingsEditor(this,title,items,client::readSetting,client::writeSetting,::styleDialog){settingsEditor=null}
        settingsEditor=editor
        lastVolumeDiagnostic=null
        editor.availability(controlAccess)
        editor.show()
    }
    override fun settingResult(item:AdapterSettings.Item,payload:ByteArray?,message:String){
        if(item==AdapterSettings.Item.VOLUME_STATUS){
            if(payload!=null){
                val sound=AdapterSettings.sound(payload)
                diagVolume=sound?.level;diagMuted=sound?.muted;diagVolumeAt=SystemClock.elapsedRealtime()
                val audio=getSystemService(android.media.AudioManager::class.java)
                val androidLevel=runCatching{audio?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)}.getOrNull()
                val line="E1=${Protocol.hex(payload)} volume=${sound?.level} mute=${sound?.muted} Android STREAM_MUSIC=$androidLevel"
                if(line!=lastVolumeDiagnostic){log("SOUND $line");lastVolumeDiagnostic=line}
            }else if(!message.endsWith("…"))log("SOUND $message")
        }else log("CFG ${item.name}: $message")
        settingsEditor?.result(item,payload,message)
    }
    override fun onboardControls(access:ControlAvailability){
        controlAccess=access
        settingsEditor?.availability(access)
        if(!::controlStatus.isInitialized)return
        controlButtons.forEach{(command,button)->button.isEnabled=access.permits(command)}
        if(controlStatus.text.toString()!=access.status)controlStatus.text=access.status
        controlStatus.setTextColor(if(access.navigate)accent else muted)
    }

    override fun onboardResult(message: String) {
        if (::controlResult.isInitialized) controlResult.text = message
    }

    private fun showPage(page: Int) {
        selectedPage = page
        board.visibility = if (page == 1) View.VISIBLE else View.GONE
        controls.visibility = if (page == 2) View.VISIBLE else View.GONE
        connection.visibility = if (page == 3) View.VISIBLE else View.GONE
        journal.visibility = if (page == 4) View.VISIBLE else View.GONE
        climateView.visibility = if (page == 5) View.VISIBLE else View.GONE
        vehicleView.visibility = if (page == 6) View.VISIBLE else View.GONE
        settingsPage.visibility = if (page == 7) View.VISIBLE else View.GONE
        pageButtons.forEach { (i,b)->
            val selected=page==i
            val tone=if(selected)AutomotiveColors.bright else muted
            b.background=if(selected)RailSelection() else rounded(Color.TRANSPARENT,9)
            b.setImageDrawable(NavGlyph(i,dp(32),tone))
            b.isSelected=selected
        }
        uiHandler.removeCallbacks(journalRefresh)
        journalRefreshPending = false
        if (page == 4) renderJournal()
        refreshVisuals()
    }

    private fun startRead(continuous: Boolean, changePage: Boolean = true) {
        autoReadPending = false
        uiHandler.removeCallbacks(initialRead)
        clearReadings()
        modeText.text = "Чтение…"
        if (changePage) showPage(6)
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
        (deviceList.parent as? android.view.ViewGroup)?.removeView(deviceList)
        val scroll = ScrollView(this).apply { addView(deviceList); setPadding(dp(12), dp(6), dp(12), dp(6)) }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Выбери PJCAN").setView(scroll)
            .setNegativeButton("Отмена", null).create()
        scanDialog = dialog
        dialog.setOnDismissListener {
            if (scanDialog === dialog) {
                scanDialog = null
                client.stopScan()
            }
        }
        dialog.show()
        styleDialog(dialog)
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
                scanDialog?.dismiss()
                scanDialog = null
                prepareConnection(address, name, true)
                client.connect(device)
            }
            devices[address] = btn
            deviceList.addAction(btn)
        }
    }

    override fun state(state: BleClient.State) {
        if(state!=BleClient.State.STREAMING)settingsEditor?.invalidate()
        currentState = state
        val message = when (state) {
            BleClient.State.IDLE -> "Отключено"
            BleClient.State.SCANNING -> "Поиск PJCAN…"
            BleClient.State.AUTO_SCANNING -> "Автопоиск PJCAN…"
            BleClient.State.CONNECTING -> "Подключение…"
            BleClient.State.DISCOVERING -> "Обнаружение GATT…"
            BleClient.State.MTU -> "Согласование MTU…"
            BleClient.State.SUBSCRIBING -> "Подписка Notify…"
            BleClient.State.SETTLING -> "Стабилизация BLE…"
            BleClient.State.READY -> "Подключено"
            BleClient.State.QUERYING -> "Подключено • обмен"
            BleClient.State.STREAM_START -> "Запуск потока…"
            BleClient.State.STREAMING -> "Подключено • онлайн"
            BleClient.State.STREAM_STOP -> "Остановка потока…"
            BleClient.State.CAN_SCAN -> "Подключено • CAN-диагностика"
        }
        val connected = state == BleClient.State.READY || state == BleClient.State.QUERYING ||
            state == BleClient.State.STREAM_START || state == BleClient.State.STREAMING || state == BleClient.State.STREAM_STOP || state == BleClient.State.CAN_SCAN
        status.contentDescription=message
        status.setTextColor(if (connected) Color.rgb(70,224,122) else AutomotiveColors.red)
        if (::connectionStatus.isInitialized && connectionStatus.text.toString() != message) connectionStatus.text = message
        if (active && live) {
            val mode = when (state) {
                BleClient.State.STREAMING -> "Онлайн • поток PJCAN / ${Protocol.STREAM_INTERVAL_MS} мс"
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
            versionText.text = "v0.7.4"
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
        updateLightDialog()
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
        visual.live = active && live
        refreshVisuals()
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
            versionText.text = "PJCAN $reading  ·  v0.7.4"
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
        if(query==Protocol.Query.MOVEMENT)lastMovementSeen=SystemClock.elapsedRealtime()
        visual.reading(query, reading)
        refreshVisuals()
        if(lightDialog!=null)updateLightDialog()
        val (value, updated) = cards[query] ?: return
        val display = when (reading) {
            is Protocol.Reading.Device -> "Напряжение   ${positive(reading.voltage, "В")}\nПлата   ${reading.hardware}\nАктивация   ${if (reading.activated) "да" else "нет"}\nВремя работы   ${duration(reading.uptimeSeconds)}\nREVERSE   ${flag(reading.reverseOutput)}  •  AMP_ILLUM   ${flag(reading.ampOutput)}"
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
                "Багажник" to reading.trunk
            ).joinToString("\n") { (name, opened) -> "$name   ${if (opened) "ОТКРЫТО" else "закрыто"}" }
            is Protocol.Reading.Sensors -> "ACC   ${flag(reading.acc)}\nРучник (бит)   ${flag(reading.handbrake)}\nРеверс   ${flag(reading.reverse)}\nРемни (сигнал)   ${flag(reading.driverBelt)} / ${flag(reading.passengerBelt)}\nПовороты   ${flag(reading.left)} / ${flag(reading.right)}\nДальний свет   ${flag(reading.highBeam)}"
            is Protocol.Reading.Temperature -> "Салон (датчик)   ${reading.inside?.let { "${number(it)} °C" } ?: "нет данных"}\nУлица   ${reading.outside?.let { "${number(it)} °C" } ?: "—"}"
            is Protocol.Reading.Version -> ""
        }
        val warning = reading is Protocol.Reading.Doors && (reading.frontLeft || reading.frontRight ||
            reading.rearLeft || reading.rearRight || reading.trunk)
        fullReadings[query] = display
        if (detailQuery == query) detailDialog?.setMessage(display)
        val summary = when (reading) {
            is Protocol.Reading.Device -> "Бортсеть ${positive(reading.voltage, "В")}\nПлата ${reading.hardware}\nРабота ${duration(reading.uptimeSeconds)}"
            is Protocol.Reading.Engine -> "${reading.rpm} об/мин · ${if (reading.running) "Вкл." else "Выкл."}\nОЖ ${if (reading.running) "${reading.coolant} °C" else "—"}\nНагрузка ${number(reading.load)} %"
            is Protocol.Reading.Climate -> display.lines().take(3).joinToString("\n")
            is Protocol.Reading.Doors -> display.lines().filter { it.endsWith("ОТКРЫТО") }.let { if (it.isEmpty()) "Все закрыты" else it.joinToString("\n") { line -> line.removeSuffix("   ОТКРЫТО") } }
            is Protocol.Reading.Sensors -> "ACC ${flag(reading.acc)} · R ${flag(reading.reverse)}\nРучник (бит) ${flag(reading.handbrake)}\nДальний ${flag(reading.highBeam)}"
            else -> display
        }
        if (value.text.toString() != summary) value.text = summary
        val color = if (warning) amber else AutomotiveColors.bright
        if (value.currentTextColor != color) value.setTextColor(color)
        val stamp = "Ответ ${shortClock.format(Date())}"
        if (updated.text.toString() != stamp) updated.text = stamp
    }

    override fun unavailable(query: Protocol.Query, reason: String) {
        if (query == Protocol.Query.VERSION) {
            versionText.text = "Версия PJCAN — $reason"; versionText.setTextColor(amber)
        }
        if(query==Protocol.Query.MOVEMENT)lastMovementSeen=0L
        visual.unavailable(query)
        refreshVisuals()
        if(lightDialog!=null)updateLightDialog()
        fullReadings.remove(query)
        if (detailQuery == query) detailDialog?.setMessage(reason)
        cards[query]?.let { (value, updated) ->
            value.text = "—"; value.setTextColor(muted); updated.text = reason
        }
    }

    override fun log(message: String) {
        if(::diagnostics.isInitialized)diagnostics.log(message)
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

    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==DeveloperDiagnostics.EXPORT_REQUEST && resultCode==Activity.RESULT_OK)
            data?.data?.let{diagnostics.exportTo(it)}
    }

    override fun onStop() {
        if(::diagnostics.isInitialized)diagnostics.background()
        reconnect.foreground = false
        cancelRetry()
        scanDialog?.dismiss()
        settingsEditor?.dismiss()
        lightDialog?.dismiss()
        uiHandler.removeCallbacks(initialRead)
        autoReadPending = false
        if (::client.isInitialized) client.disconnect("Приложение в фоне — соединение освобождено")
        super.onStop()
    }

    override fun onDestroy() {
        if(::diagnostics.isInitialized)diagnostics.background()
        reconnect.foreground = false
        cancelRetry()
        uiHandler.removeCallbacks(initialRead)
        uiHandler.removeCallbacks(journalRefresh)
        detailDialog?.dismiss()
        settingsEditor?.dismiss()
        lightDialog?.dismiss()
        scanDialog?.dismiss()
        if (::client.isInitialized) client.disconnect()
        super.onDestroy()
    }
}


