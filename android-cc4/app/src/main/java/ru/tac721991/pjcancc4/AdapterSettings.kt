package ru.tac721991.pjcancc4

/**
 * PJCAN API 4.1.0 and 4.1 branch model definitions:
 * OnboardConfig, DatetimeConfig, ViewConfig, EngineViews, FuelViews, MovementViews,
 * DeviceConfig, HeadUnitConfig, DoorsConfig, FuelConfig.
 * Only tested firmware 4.1.8.1 is enabled by BleClient. All writes preserve reserved bits.
 */
object AdapterSettings {
    enum class Kind { LCD, DATE, VIEW, DOORS, HEAD, DEVICE, FUEL, ENGINE, VOLUME_STATUS }
    enum class Item(val title:String, val id:Int, val size:Int, val kind:Kind,
                    val readId:Int=id, val readSize:Int=size, val offset:Int=0) {
        LCD("LCD · логотип и приветствие",0x40,46,Kind.LCD),
        WELCOME("LCD · показ приветствия",0x43,4,Kind.VIEW),
        DATETIME("LCD · дата и время",0x4a,6,Kind.DATE),
        DATE_VIEW("LCD · показ даты и времени",0x4d,4,Kind.VIEW),
        MEDIA("LCD · текст магнитолы",0x53,4,Kind.VIEW),
        CLIMATE("LCD · климат",0x73,4,Kind.VIEW),
        DOOR_VIEW("LCD · двери",0x83,4,Kind.VIEW),
        TEMP("LCD · температура",0xd3,4,Kind.VIEW),
        VOLTAGE("LCD · напряжение",0x0b,4,Kind.VIEW),
        UPTIME("LCD · время работы адаптера",0x0a,4,Kind.VIEW),
        ENGINE_STATE("LCD · запуск / остановка ДВС",0x94,4,Kind.VIEW,0x93,28,0),
        ENGINE_HOURS("LCD · моточасы",0x95,4,Kind.VIEW,0x93,28,4),
        ENGINE_REV("LCD · счётчик оборотов",0x96,4,Kind.VIEW,0x93,28,8),
        COOLANT("LCD · антифриз",0x97,4,Kind.VIEW,0x93,28,12),
        RPM("LCD · обороты",0x98,4,Kind.VIEW,0x93,28,16),
        LOAD("LCD · нагрузка ДВС",0x99,4,Kind.VIEW,0x93,28,20),
        THROTTLE("LCD · дроссель",0x9a,4,Kind.VIEW,0x93,28,24),
        FUEL_NOW("LCD · мгновенный расход",0xa4,4,Kind.VIEW,0xa3,8,0),
        FUEL_AVG("LCD · средний расход",0xa5,4,Kind.VIEW,0xa3,8,4),
        SPEED("LCD · скорость",0xb4,4,Kind.VIEW,0xb3,12,0),
        AVG_SPEED("LCD · средняя скорость",0xb5,4,Kind.VIEW,0xb3,12,4),
        RANGE("LCD · запас хода",0xb6,4,Kind.VIEW,0xb3,12,8),
        SENSOR_BRAKE("LCD · ручник",0xc4,4,Kind.VIEW,0xc3,16,0),
        SENSOR_REVERSE("LCD · задний ход",0xc5,4,Kind.VIEW,0xc3,16,4),
        SENSOR_BELT("LCD · ремни",0xc6,4,Kind.VIEW,0xc3,16,8),
        SENSOR_TURN("LCD · поворотники",0xc7,4,Kind.VIEW,0xc3,16,12),
        VOLUME("LCD · громкость",0xe3,4,Kind.VIEW),
        VOLUME_STATUS("Громкость ГУ · диагностика",0xe1,2,Kind.VOLUME_STATUS),
        DOORS("Двери · соответствие сторон",0x80,1,Kind.DOORS),
        HEAD("Магнитола · параметры передачи",0x50,2,Kind.HEAD),
        DEVICE("Адаптер · выходы (чтение)",0x08,2,Kind.DEVICE),
        FUEL("Расход · коэффициент (чтение)",0xa0,2,Kind.FUEL),
        ENGINE("Двигатель · счётчики (чтение)",0x90,17,Kind.ENGINE);
        val editable get()=kind !in setOf(Kind.DEVICE,Kind.FUEL,Kind.ENGINE,Kind.VOLUME_STATUS)
        val displayOnly get()=kind in setOf(Kind.LCD,Kind.DATE,Kind.VIEW)
    }
    /** Only documented PJCAN LCD view groups. Every data card has its own menu. */
    fun forCard(query:Protocol.Query):List<Item> = when(query){
        Protocol.Query.ENGINE->listOf(Item.ENGINE_STATE,Item.ENGINE_HOURS,Item.ENGINE_REV,Item.COOLANT,Item.RPM,Item.LOAD,Item.THROTTLE)
        Protocol.Query.FUEL->listOf(Item.FUEL_NOW,Item.FUEL_AVG)
        Protocol.Query.MOVEMENT->listOf(Item.SPEED,Item.AVG_SPEED,Item.RANGE)
        Protocol.Query.DEVICE->listOf(Item.VOLTAGE,Item.UPTIME,Item.VOLUME_STATUS)
        Protocol.Query.CLIMATE->listOf(Item.CLIMATE)
        Protocol.Query.DOORS->listOf(Item.DOOR_VIEW)
        Protocol.Query.TEMPERATURE->listOf(Item.TEMP)
        Protocol.Query.SENSORS->listOf(Item.SENSOR_BRAKE,Item.SENSOR_REVERSE,Item.SENSOR_BELT,Item.SENSOR_TURN)
        else->emptyList()
    }
    val generalGroups=listOf(
        "Штатный LCD" to listOf(Item.LCD,Item.WELCOME,Item.DATETIME,Item.DATE_VIEW,Item.MEDIA,Item.VOLUME),
        "Адаптер / магнитола" to listOf(Item.DOORS,Item.HEAD,Item.DEVICE,Item.FUEL,Item.ENGINE)
    )
    data class Sound(val muted:Boolean,val level:Int)
    fun sound(payload:ByteArray):Sound?=if(payload.size==2)
        Sound(bit(payload[0],0),unsigned(payload[1])) else null
    fun unsigned(b:Byte)=b.toInt() and 255
    fun bit(b:Byte,bit:Int)=unsigned(b) and (1 shl bit)!=0
    fun updateBit(b:Byte,bit:Int,on:Boolean)=
        (if(on) unsigned(b) or (1 shl bit) else unsigned(b) and (1 shl bit).inv()).toByte()
    fun read(item:Item)=byteArrayOf(item.readId.toByte(),0,0)
    fun decode(item:Item,frame:ByteArray):ByteArray? {
        if(frame.size!=item.readSize+3 || unsigned(frame[0])!=item.readId ||
            unsigned(frame[1])!=item.readSize || frame[2].toInt()!=0)return null
        return frame.copyOfRange(3+item.offset,3+item.offset+item.size)
    }
    fun write(item:Item,base:ByteArray,target:ByteArray):ByteArray? {
        if(!validChange(item,base,target))return null
        return byteArrayOf(item.id.toByte(),item.size.toByte(),0)+target
    }
    fun text(payload:ByteArray, offset:Int,size:Int):String=
        payload.copyOfRange(offset,offset+size).map{unsigned(it)}.filter{it in 32..126}.map{it.toChar()}.joinToString("")
    fun putText(payload:ByteArray,offset:Int,size:Int,value:String):Boolean {
        if(value.length>size || value.any{it.code !in 32..126})return false
        for(i in 0 until size) payload[offset+i]=if(i<value.length)value[i].code.toByte() else 0
        return true
    }
    private fun unchangedMask(a:Byte,b:Byte,allowed:Int)=
        ((unsigned(a) xor unsigned(b)) and allowed.inv())==0
    private fun validChange(item:Item,base:ByteArray,target:ByteArray):Boolean {
        if(!item.editable || base.size!=item.size || target.size!=item.size)return false
        return when(item.kind){
            Kind.LCD -> unsigned(base[1])==Protocol.MAZDA_3_BK && target[1]==base[1] &&
                unchangedMask(base[0],target[0],3) &&
                (2 until 46).all { target[it]==base[it] || unsigned(target[it])==0 || unsigned(target[it]) in 32..126 }
            Kind.DATE -> unchangedMask(base[0],target[0],0x3f) && target[1].toInt() in -14..14
            Kind.VIEW -> unchangedMask(base[0],target[0],1) && unsigned(target[1]) in 0..2
            Kind.DOORS -> unchangedMask(base[0],target[0],7)
            // Keep protocol, UART reversal, and reserved bits unchanged.
            Kind.HEAD -> unchangedMask(base[0],target[0],0x5f) && base[1]==target[1]
            else -> false
        }
    }
    // The running Unix clock may change between reading it and writing a different option.
    fun sameBase(item:Item,a:ByteArray,b:ByteArray)=
        if(item.kind==Kind.DATE) a.size==6 && b.size==6 && a[0]==b[0] && a[1]==b[1]
        else a.contentEquals(b)
    fun verify(item:Item,expected:ByteArray,actual:ByteArray):Boolean =
        if(item.kind==Kind.DATE) sameBase(item,expected,actual) &&
            kotlin.math.abs(uint32(expected,2)-uint32(actual,2))<=10
        else expected.contentEquals(actual)
    fun uint32(p:ByteArray,at:Int):Long=(0..3).sumOf{unsigned(p[at+it]).toLong() shl (8*it)}
    fun syncClock(p:ByteArray,seconds:Long,offsetMillis:Int):Boolean {
        if(p.size!=6 || seconds !in 0..0xffffffffL || offsetMillis%3600000!=0)return false
        val hours=-offsetMillis/3600000 // same sign as the official JS getTimezoneOffset()/60
        if(hours !in -14..14)return false
        p[1]=hours.toByte()
        for(i in 0..3)p[i+2]=(seconds shr (8*i)).toByte()
        return true
    }
}
