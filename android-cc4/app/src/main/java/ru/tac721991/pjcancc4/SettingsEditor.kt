package ru.tac721991.pjcancc4

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.content.Context
import android.os.Build
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.Date
import java.util.TimeZone

/** Native editor, separate from the dashboard. No write on selection, typing or dismiss. */
internal class SettingsEditor(
    private val activity:Activity,
    private val read:(AdapterSettings.Item)->Unit,
    private val write:(AdapterSettings.Item,ByteArray,ByteArray)->Unit,
    private val style:(AlertDialog)->Unit,
    private val dismissed:()->Unit
) {
    private val items=AdapterSettings.Item.entries
    private var item=items.first()
    private var base:ByteArray?=null
    private var pending=false
    private var canRead=false
    private var canWrite=false
    private var dialog:AlertDialog?=null
    private var fallbackDialog:AlertDialog?=null
    private var form:LinearLayout?=null
    private var status:TextView?=null
    private var selector:Spinner?=null
    private var collect:(()->ByteArray?)?=null
    private fun dp(v:Int)=(v*activity.resources.displayMetrics.density+.5f).toInt()
    private fun column()=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
    private fun label(t:String)=TextView(activity).apply{
        text=t;textSize=14f;setTextColor(AutomotiveColors.bright);setPadding(dp(3),dp(5),dp(3),dp(5))
    }
    fun show(){
        val root=column().apply{
            setPadding(dp(14),dp(5),dp(14),dp(5))
            isFocusableInTouchMode=true
        }
        selector=Spinner(activity).apply{
            adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,items.map{it.title})
        }
        root.addView(selector,LinearLayout.LayoutParams(-1,dp(48)))
        status=label("Выбери раздел и считай текущие значения. Для записи: ACC, скорость 0, ручник, проверенная Mazda 3 BK.")
        root.addView(status)
        form=column()
        root.addView(ScrollView(activity).apply{isFillViewport=false;addView(form)},
            LinearLayout.LayoutParams(-1,0,1f))
        val d=AlertDialog.Builder(activity,android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Настройки PJCAN / LCD").setView(root)
            .setNegativeButton("Закрыть",null).setNeutralButton("Считать",null)
            .setPositiveButton("Применить",null).create()
        d.setOnDismissListener{
            fallbackDialog?.dismiss();fallbackDialog=null
            dialog=null;form=null;status=null;selector=null;base=null;collect=null;dismissed()
        }
        dialog=d;d.show();style(d)
        val viewHeight=(activity.window.decorView.height-dp(32)).coerceAtLeast(dp(230))
        d.window?.setLayout((activity.window.decorView.width*.90f).toInt(),viewHeight)
        // AlertDialog sees an empty form at show() and may set ALT_FOCUSABLE_IM.
        // The actual EditTexts arrive later, after a Bluetooth read.
        enableIme(d)
        root.requestFocus()
        selector?.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:AdapterView<*>?)=Unit
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){
                if(item==items[position] && base!=null)return
                item=items[position];base=null;collect=null;form?.removeAllViews()
                status?.text="Считай текущие значения: ${item.title}."
                refreshButtons()
            }
        }
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{
            pending=true;base=null;collect=null;form?.removeAllViews();refreshButtons()
            read(item)
        }
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{apply()}
        refreshButtons()
    }
    private fun enableIme(d:AlertDialog){
        d.window?.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
    }
    private fun hideIme(){
        val w=dialog?.window ?:return
        (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(w.decorView.windowToken,0)
    }
    private fun showIme(field:EditText){
        val d=dialog ?:return
        enableIme(d)
        field.requestFocus()
        field.post{
            if(dialog!==d || !field.isAttachedToWindow || !field.hasFocus())return@post
            val imm=activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(field,InputMethodManager.SHOW_IMPLICIT)
            if(Build.VERSION.SDK_INT>=30) d.window?.insetsController?.show(WindowInsets.Type.ime())
        }
    }
    /** Backup input for head units with a disabled or unreliable Android IME.
     * Only stages text in the existing editor; never sends a Bluetooth command. */
    private fun localKeyboard(target:EditText,title:String,limit:Int,numeric:Boolean){
        if(fallbackDialog!=null || dialog?.isShowing!=true)return
        hideIme()
        val root=column().apply{setPadding(dp(8),dp(4),dp(8),dp(4))}
        var value=target.text.toString()
        var lower=false
        var symbols=false
        val preview=TextView(activity).apply{
            textSize=20f;typeface=Typeface.MONOSPACE;setTextColor(Color.WHITE)
            setPadding(dp(8),dp(6),dp(8),dp(6));setSingleLine(true)
        }
        fun update(){preview.text=if(value.isEmpty()) "—" else value;preview.contentDescription=value}
        root.addView(preview,LinearLayout.LayoutParams(-1,dp(44)))
        val keys=column()
        root.addView(keys,LinearLayout.LayoutParams(-1,-2))
        fun addRow(names:List<String>,action:(String)->Unit){
            val row=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL}
            names.forEach{key->
                row.addView(Button(activity).apply{
                    text=key;isAllCaps=false;textSize=16f;minWidth=0;minimumWidth=0
                    minHeight=0;minimumHeight=0;setPadding(dp(1),0,dp(1),0)
                    contentDescription=key
                    setOnClickListener{action(key)}
                },LinearLayout.LayoutParams(0,dp(40),1f))
            }
            keys.addView(row,LinearLayout.LayoutParams(-1,-2))
        }
        fun append(s:String){if(value.length+s.length<=limit){value+=s;update()}}
        fun rebuild(){
            keys.removeAllViews()
            val rows=if(numeric)listOf("123","456","789","0")
                else if(symbols)listOf("!\"#\$%&'()*+","-,./:;<=?>","@[\\]^_`{|}","~")
                else listOf("1234567890","QWERTYUIOP","ASDFGHJKL","ZXCVBNM")
            rows.forEach{row->
                val chars=if(lower && !numeric && !symbols)row.lowercase() else row
                addRow(chars.map{it.toString()},::append)
            }
            val actions=if(numeric)listOf("⌫","Очистить")
                else listOf(if(lower)"ABC" else "abc",if(symbols)"Буквы" else "123 / #","Пробел","⌫","Очистить")
            addRow(actions){key->
                when(key){
                    "ABC","abc"->{lower=!lower;symbols=false;rebuild()}
                    "Буквы","123 / #"->{symbols=!symbols;rebuild()}
                    "Пробел"->append(" ")
                    "⌫"->{value=value.dropLast(1);update()}
                    "Очистить"->{value="";update()}
                }
            }
        }
        update();rebuild()
        val local=AlertDialog.Builder(activity,android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title).setView(root).setNegativeButton("Отмена",null)
            .setPositiveButton("Готово"){_,_->
                if(dialog?.isShowing==true && target.isAttachedToWindow){
                    target.setText(value);target.setSelection(target.length())
                }
            }.create()
        fallbackDialog=local
        local.setOnDismissListener{if(fallbackDialog===local)fallbackDialog=null}
        local.show();style(local)
        local.window?.setLayout((activity.window.decorView.width*.92f).toInt(),-2)
    }
    fun dismiss(){dialog?.dismiss()}
    fun availability(check:Boolean,send:Boolean){
        canRead=check;canWrite=send;refreshButtons()
    }
    fun invalidate(){
        pending=false;base=null;collect=null;form?.removeAllViews()
        status?.text="Соединение или поток остановлены. Считай настройки заново."
        refreshButtons()
    }
    private fun refreshButtons(){
        val d=dialog ?:return
        d.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled=canRead && !pending
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled=canWrite && !pending && item.editable && base!=null && collect!=null
        selector?.isEnabled=!pending
    }
    fun result(key:AdapterSettings.Item,payload:ByteArray?,message:String){
        if(key!=item || dialog==null)return
        status?.text=message
        pending=payload==null && message.endsWith("…")
        if(payload!=null){base=payload.copyOf();render(key,payload)}
        else if(!pending){base=null;collect=null;form?.removeAllViews()}
        refreshButtons()
    }
    private fun render(key:AdapterSettings.Item,p:ByteArray){
        val col=form ?:return
        dialog?.let(::enableIme)
        col.removeAllViews()
        collect=null
        fun flag(t:String,bit:Int):CheckBox=CheckBox(activity).apply{
            text=t;setTextColor(AutomotiveColors.bright);textSize=14f
            isChecked=AdapterSettings.bit(p[0],bit)
            minHeight=dp(38)
            col.addView(this,LinearLayout.LayoutParams(-1,-2))
        }
        fun flags(names:List<Pair<Int,String>>):List<Pair<Int,CheckBox>> = names.map{(bit,t)->bit to flag(t,bit)}
        fun editedFlags(controls:List<Pair<Int,CheckBox>>)=p.copyOf().also{a->
            controls.forEach{(bit,v)->a[0]=AdapterSettings.updateBit(a[0],bit,v.isChecked)}
        }
        fun field(title:String,current:String,limit:Int,numeric:Boolean=false):EditText{
            col.addView(label(title))
            val input=EditText(activity).apply{
                textSize=15f;setTextColor(Color.WHITE);setSingleLine(true)
                inputType=if(numeric)InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
                filters=arrayOf(InputFilter.LengthFilter(limit))
                setText(current)
                isFocusable=true;isFocusableInTouchMode=true;showSoftInputOnFocus=true
                setOnClickListener{showIme(this)}
            }
            val row=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL}
            row.addView(input,LinearLayout.LayoutParams(0,dp(46),1f))
            row.addView(Button(activity).apply{
                text=if(numeric)"123" else "ABC"
                contentDescription="Встроенная клавиатура: $title"
                isAllCaps=false;isFocusable=false
                setOnClickListener{localKeyboard(input,title,limit,numeric)}
            },LinearLayout.LayoutParams(dp(78),dp(46)))
            col.addView(row,LinearLayout.LayoutParams(-1,-2))
            return input
        }
        fun note(t:String){col.addView(label(t))}
        fun err(t:String):ByteArray?{status?.text=t;return null}
        when(key.kind){
            AdapterSettings.Kind.LCD->{
                val model=AdapterSettings.unsigned(p[1])
                note(if(model==Protocol.MAZDA_3_BK)"Модель: Mazda 3 BK" else "Модель PJCAN: ID $model · запись заблокирована")
                val f=flags(listOf(0 to "Вывод данных на штатный LCD",1 to "24-часовой формат PJCAN"))
                val oldLogo=AdapterSettings.text(p,2,12)
                val oldHello=AdapterSettings.text(p,14,32)
                val logo=field("Логотип · до 12 ASCII-символов",oldLogo,12)
                val hello=field("Приветствие · до 32 ASCII-символов",oldHello,32)
                collect={
                    val target=editedFlags(f)
                    val l=logo.text.toString();val h=hello.text.toString()
                    // Preserve the exact original bytes when the user did not edit that field.
                    if((l!=oldLogo && !AdapterSettings.putText(target,2,12,l)) ||
                        (h!=oldHello && !AdapterSettings.putText(target,14,32,h)))
                        err("Используй латиницу, цифры и обычные ASCII-символы.")
                    else target
                }
            }
            AdapterSettings.Kind.DATE->{
                val f=flags(listOf(0 to "Дата",1 to "Время",2 to "День недели",3 to "Дата и день недели",
                    4 to "Время и день недели",5 to "Полная дата и время"))
                note("Время PJCAN: ${Date(AdapterSettings.uint32(p,2)*1000)}. Применение синхронизирует дату, время и часовой пояс по CC4. Часы самой приборной панели настраиваются кнопками CLOCK / H / M.")
                collect={
                    val target=editedFlags(f);val now=System.currentTimeMillis()
                    if(AdapterSettings.syncClock(target,now/1000,TimeZone.getDefault().getOffset(now)))target
                    else err("Часовой пояс CC4 не поддерживается форматом PJCAN (целые часы).")
                }
            }
            AdapterSettings.Kind.VIEW->{
                val enabled=flag("Показывать на штатном LCD",0)
                note("Способ отображения")
                val type=Spinner(activity).apply{
                    adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,
                        listOf("Обычный текст","Мигающий текст","Бегущая строка","Неизвестный тип"))
                    setSelection(AdapterSettings.unsigned(p[1]).coerceAtMost(3))
                }
                col.addView(type,LinearLayout.LayoutParams(-1,dp(45)))
                val time=field("Длительность показа (сек)",AdapterSettings.unsigned(p[2]).toString(),3,true)
                val delay=field("Пауза (сек)",AdapterSettings.unsigned(p[3]).toString(),3,true)
                collect={
                    val t=time.text.toString().toIntOrNull();val d=delay.text.toString().toIntOrNull()
                    if(t==null || d==null || t !in 0..255 || d !in 0..255 || type.selectedItemPosition !in 0..2)
                        err("Выбери известный режим; длительность и пауза — 0…255 сек.")
                    else p.copyOf().apply{this[0]=AdapterSettings.updateBit(this[0],0,enabled.isChecked)
                        this[1]=type.selectedItemPosition.toByte();this[2]=t.toByte();this[3]=d.toByte()}
                }
            }
            AdapterSettings.Kind.DOORS->{
                val f=flags(listOf(0 to "Поменять передние левую / правую",1 to "Поменять задние левую / правую",
                    2 to "Поменять передние / задние двери"))
                note("Изменяет интерпретацию дверей в PJCAN и магнитоле.")
                collect={editedFlags(f)}
            }
            AdapterSettings.Kind.HEAD->{
                val f=flags(listOf(0 to "Текст ГУ вместо логотипа",1 to "Передавать кнопки руля",2 to "Передавать климат",
                    3 to "Передавать двери",4 to "Передавать данные БК",6 to "Повтор громкости при удержании"))
                note("Протокол: ID ${AdapterSettings.unsigned(p[1])} · RX/TX: ${if(AdapterSettings.bit(p[0],5))"инверсия" else "обычный"} (не меняем).")
                note("Влияет на штатную интеграцию TEYES. Меняй только при необходимости.")
                collect={editedFlags(f)}
            }
            AdapterSettings.Kind.DEVICE->{
                listOf("LED_WORK","REVERSE","R_POSITION","AMP_ILLUM","Вольтметр").forEachIndexed{i,name->
                    note("$name: ${if(AdapterSettings.bit(p[0],i))"отключён" else "управление разрешено"}")
                }
                note("Калибровка напряжения (сырое значение): ${p[1].toInt()}")
                note("Выходы адаптера не изменяются в этой версии.")
            }
            AdapterSettings.Kind.FUEL->note("Коэффициент расхода (сырое значение): ${AdapterSettings.unsigned(p[0]) or (AdapterSettings.unsigned(p[1]) shl 8)}")
            AdapterSettings.Kind.ENGINE->{
                fun u64(at:Int):ULong=(0..7).fold(0uL){n,i->n or (AdapterSettings.unsigned(p[at+i]).toULong() shl (8*i))}
                note("Показывать дни: ${if(AdapterSettings.bit(p[0],0))"да" else "нет"}")
                note("Накопленное время (сырое): ${u64(1)}")
                note("Накопленные обороты (сырое): ${u64(9)}")
                note("Сброс и запись накопленных счётчиков заблокированы.")
            }
        }
    }
    private fun apply(){
        val b=base?.copyOf() ?:return
        val selected=item
        val target=collect?.invoke() ?:return
        if(AdapterSettings.write(selected,b,target)==null){status?.text="Изменение не разрешено.";return}
        if(b.contentEquals(target)){status?.text="Нет изменений.";return}
        hideIme()
        val confirm=AlertDialog.Builder(activity,android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Применить настройки?")
            .setMessage("${selected.title}\nЗапись в PJCAN с последующим контрольным чтением. Не меняй положение автомобиля.")
            .setNegativeButton("Отмена",null).setPositiveButton("Записать"){_,_->
                if(item==selected && canWrite && !pending && dialog!=null){
                    val finalTarget=if(selected.kind==AdapterSettings.Kind.DATE)collect?.invoke() else target
                    if(finalTarget!=null){pending=true;refreshButtons();write(selected,b,finalTarget)}
                }else status?.text="Условия записи изменились. Считай заново."
            }.create()
        confirm.show();style(confirm)
    }
}
