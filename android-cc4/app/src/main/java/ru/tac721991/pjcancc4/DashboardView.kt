package ru.tac721991.pjcancc4

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.roundToInt

/** Read-only CC4 overview. Values are exclusively from decoded PJCAN frames. */
internal class DashboardView(context: Context) : ScrollView(context) {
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
        background = shell(); setPadding(dp(15), dp(12), dp(15), dp(12))
    }
    private fun LinearLayout.split(vararg views: LinearLayout, weight: Float = 1f) {
        views.forEachIndexed { index, view ->
            addView(view, LinearLayout.LayoutParams(0, -2, weight).apply {
                if (index > 0) marginStart = dp(10)
            })
        }
    }
    private fun LinearLayout.section(view: LinearLayout) {
        addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }

    private fun metric(key: String, heading: String, unit: String = "", big: Boolean = false): LinearLayout =
        col().apply {
            addView(text(heading, if (big) 15f else 13f, label))
            val value = text("—", if (big) 48f else 25f, bright).apply {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 1
                gravity = Gravity.CENTER_VERTICAL
                if (Build.VERSION.SDK_INT >= 26) setAutoSizeTextTypeUniformWithConfiguration(
                    if (big) 24 else 15, if (big) 48 else 25, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            metrics[key] = value
            addView(value, LinearLayout.LayoutParams(-1, dp(if (big) 61 else 33)).apply { topMargin = dp(5) })
            if (unit.isNotEmpty()) addView(text(unit, 12f, label))
        }

    private fun line(key: String, heading: String): LinearLayout = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        val name = text(heading, 14f, label)
        addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        val value = text("—", 15f).apply { gravity = Gravity.END; maxLines = 3 }
        metrics[key] = value
        addView(value, LinearLayout.LayoutParams(0, -2, 1.15f).apply { marginStart = dp(7) })
        setPadding(0, dp(5), 0, dp(5))
    }

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        val content = col().apply { setBackgroundColor(canvas) }
        val top = row()
        val drive = container().apply {
            addView(text("ДВИЖЕНИЕ", 12f, aqua))
            val primary = row()
            primary.split(metric("speed", "Скорость", "км/ч", true), metric("rpm", "Обороты", "об/мин", true))
            addView(primary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            val second = row()
            second.split(metric("coolant", "Антифриз", "°C"), metric("voltage", "Бортсеть", "В"))
            addView(second, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(15) })
        }
        val trip = container().apply {
            addView(text("ПОЕЗДКА", 12f, aqua))
            val main = row()
            main.split(metric("range", "Запас хода", "км", true), metric("averageFuel", "Ср. расход", "л/100 км", true))
            addView(main, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            val second = row()
            second.split(metric("currentFuel", "Мгновенный", "л/100 км"), metric("averageSpeed", "Ср. скорость", "км/ч"))
            addView(second, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(15) })
        }
        top.split(drive, trip)
        content.section(top)

        val bottom = row()
        val climate = container().apply {
            addView(text("КЛИМАТ", 12f, aqua))
            val temperatures = row()
            temperatures.split(metric("setpoint", "Уставка климата"), metric("outside", "На улице", "°C"))
            addView(temperatures, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(line("fan", "Вентилятор"))
            addView(line("climate", "Режим"))
        }
        val vehicle = container().apply {
            addView(text("АВТОМОБИЛЬ", 12f, aqua))
            addView(line("doors", "Двери"))
            addView(line("acc", "ACC"))
            addView(line("engine", "Двигатель"))
            addView(line("uptime", "Адаптер включён"))
        }
        bottom.split(climate, vehicle)
        content.section(bottom)
        addView(content)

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
