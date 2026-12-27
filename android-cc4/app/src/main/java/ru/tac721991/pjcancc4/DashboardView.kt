package ru.tac721991.pjcancc4

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/** Read-only CC4 overview. Values are exclusively from decoded PJCAN frames. */
internal class DashboardView(context: Context) : LinearLayout(context) {
    private val canvas = Color.rgb(10, 17, 26)
    private val card = Color.rgb(22, 33, 47)
    private val edge = Color.rgb(42, 59, 76)
    private val label = Color.rgb(171, 190, 207)
    private val bright = Color.rgb(238, 246, 251)
    private val aqua = Color.rgb(93, 224, 203)
    private val warn = Color.rgb(255, 190, 100)
    private val metrics = mutableMapOf<String, TextView>()
    private val fields = mutableMapOf<Protocol.Query, List<String>>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun col() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private fun text(s: String, size: Float, color: Int = bright) =
        TextView(context).apply { text = s; textSize = size; setTextColor(color); includeFontPadding = false }
    private fun shell() = GradientDrawable().apply {
        setColor(card); cornerRadius = dp(15).toFloat(); setStroke(dp(1), edge)
    }
    private fun container() = col().apply {
        background = shell(); setPadding(dp(10), dp(6), dp(10), dp(6))
    }
    private fun LinearLayout.split(vararg views: LinearLayout, weight: Float = 1f) {
        views.forEachIndexed { index, view ->
            addView(view, LinearLayout.LayoutParams(0, -1, weight).apply {
                if (index > 0) marginStart = dp(6)
            })
        }
    }
    private fun LinearLayout.section(view: LinearLayout, weight: Float = 1f) {
        addView(view, LinearLayout.LayoutParams(-1, 0, weight))
    }

    private fun flexibleText(value: TextView, min: Int, max: Int, lines: Int = 1): TextView =
        value.apply {
            maxLines = lines
            gravity = Gravity.CENTER_VERTICAL
            if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(min, max, 1, TypedValue.COMPLEX_UNIT_SP)
        }

    private fun metric(key: String, heading: String, unit: String = "", big: Boolean = false): LinearLayout =
        col().apply {
            val title = if (unit.isEmpty()) heading else "$heading · $unit"
            addView(flexibleText(text(title, 12f, label), 10, 13), LinearLayout.LayoutParams(-1, 0, 0.42f))
            val value = flexibleText(text("—", if (big) 36f else 24f, bright), 12, if (big) 38 else 25).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            metrics[key] = value
            addView(value, LinearLayout.LayoutParams(-1, 0, 1f))
        }

    private fun line(key: String, heading: String): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        addView(flexibleText(text(heading, 13f, label), 10, 14), LinearLayout.LayoutParams(0, -1, 1f))
        val value = flexibleText(text("—", 14f), 10, 14, 2).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        metrics[key] = value
        addView(value, LinearLayout.LayoutParams(0, -1, 1.2f).apply { marginStart = dp(4) })
    }

    private fun LinearLayout.heading(title: String) {
        addView(flexibleText(text(title, 12f, aqua), 10, 12), LinearLayout.LayoutParams(-1, dp(17)))
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(canvas)
        val top = row()
        val drive = container().apply {
            heading("ДВИЖЕНИЕ")
            val primary = row()
            primary.split(metric("speed", "Скорость", "км/ч", true), metric("rpm", "Обороты", "об/мин", true))
            section(primary, 1.15f)
            val second = row()
            second.split(metric("coolant", "Антифриз", "°C"), metric("voltage", "Бортсеть", "В"))
            section(second)
        }
        val trip = container().apply {
            heading("ПОЕЗДКА")
            val main = row()
            main.split(metric("range", "Запас хода", "км", true), metric("averageFuel", "Ср. расход", "л/100 км", true))
            section(main, 1.15f)
            val second = row()
            second.split(metric("currentFuel", "Мгновенный", "л/100 км"), metric("averageSpeed", "Ср. скорость", "км/ч"))
            section(second)
        }
        top.split(drive, trip)
        addView(top, LinearLayout.LayoutParams(-1, 0, 1.1f).apply { bottomMargin = dp(6) })

        val bottom = row()
        val climate = container().apply {
            heading("КЛИМАТ")
            val temperatures = row()
            temperatures.split(metric("setpoint", "Уставка климата"), metric("outside", "На улице", "°C"))
            section(temperatures, 2f)
            section(line("fan", "Вентилятор"))
            section(line("climate", "Режим"))
        }
        val vehicle = container().apply {
            heading("АВТОМОБИЛЬ")
            section(line("doors", "Двери"), 1.3f)
            section(line("acc", "ACC"))
            section(line("engine", "Двигатель"))
            section(line("uptime", "Адаптер включён"))
        }
        bottom.split(climate, vehicle)
        addView(bottom, LinearLayout.LayoutParams(-1, 0, 1f))

        fields[Protocol.Query.MOVEMENT] = listOf("speed", "range", "averageSpeed")
        fields[Protocol.Query.ENGINE] = listOf("rpm", "coolant", "engine")
        fields[Protocol.Query.DEVICE] = listOf("voltage", "uptime")
        fields[Protocol.Query.FUEL] = listOf("currentFuel", "averageFuel")
        fields[Protocol.Query.CLIMATE] = listOf("setpoint", "fan", "climate")
        fields[Protocol.Query.DOORS] = listOf("doors")
        fields[Protocol.Query.SENSORS] = listOf("acc")
        fields[Protocol.Query.TEMPERATURE] = listOf("outside")
    }

    private fun put(key: String, value: String, color: Int = bright) {
        val view = metrics[key] ?: return
        if (view.text.toString() != value) view.text = value
        val actual = if (value == "—") label else color
        if (view.currentTextColor != actual) view.setTextColor(actual)
    }

    private fun decimal(v: Double) = String.format(Locale.ROOT, "%.1f", v)
    private fun positive(v: Double) = if (v > 0) decimal(v) else "—"
    private fun integer(v: Double) = if (v > 0) v.roundToInt().toString() else "—"
    private fun duration(s: Long) = String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)

    fun clear() { metrics.keys.forEach { put(it, "—") } }
    fun unavailable(query: Protocol.Query) { fields[query]?.forEach { put(it, "—") } }

    fun reading(value: Protocol.Reading) {
        when (value) {
            is Protocol.Reading.Movement -> {
                put("speed", value.speed.roundToInt().toString())
                put("range", integer(value.range))
                put("averageSpeed", if (value.average > 0) value.average.toString() else "—")
            }
            is Protocol.Reading.Engine -> {
                put("rpm", value.rpm.toString())
                put("coolant", if (value.running) value.coolant.toString() else "—")
                put("engine", if (value.running) "Работает" else "Остановлен", if (value.running) aqua else label)
            }
            is Protocol.Reading.Device -> {
                put("voltage", positive(value.voltage))
                put("uptime", duration(value.uptimeSeconds))
            }
            is Protocol.Reading.Fuel -> {
                put("currentFuel", positive(value.current))
                put("averageFuel", positive(value.average))
            }
            is Protocol.Reading.Climate -> {
                // AMB is an ambient display, not a measured cabin or requested temperature.
                val unit = when { value.celsius -> "°C"; value.fahrenheit -> "°F"; else -> "°" }
                put("setpoint", if (value.on && !value.ambient) value.temperature?.let { "${decimal(it)}$unit" } ?: "—" else "—")
                put("fan", if (value.on && value.fan in 0..7) "${value.fan} / 7" else "—")
                val mode = if (!value.on) "Выключен"
                else listOfNotNull("AUTO".takeIf { value.auto }, "A/C".takeIf { value.ac }).joinToString(" · ").ifEmpty { "Включён" }
                put("climate", mode, if (value.on) aqua else label)
            }
            is Protocol.Reading.Doors -> {
                val opened = listOf("ПЛ" to value.frontLeft, "ПП" to value.frontRight,
                    "ЗЛ" to value.rearLeft, "ЗП" to value.rearRight, "багажник" to value.trunk, "капот" to value.bonnet)
                    .filter { it.second }.map { it.first }
                put("doors", if (opened.isEmpty()) "Закрыты" else opened.joinToString(", "), if (opened.isEmpty()) aqua else warn)
            }
            is Protocol.Reading.Sensors -> put("acc", if (value.acc) "Включён" else "Выключен", if (value.acc) aqua else label)
            is Protocol.Reading.Temperature -> put("outside", value.outside?.let(::decimal) ?: "—")
            is Protocol.Reading.Version -> Unit
        }
    }
}
