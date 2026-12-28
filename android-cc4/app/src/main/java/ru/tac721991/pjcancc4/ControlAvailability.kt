package ru.tac721991.pjcancc4

/** Separate passive reads, normal display navigation, and configuration writes. */
data class ControlAvailability(
    val read:Boolean, val navigate:Boolean, val enterTrip:Boolean,
    val adjust:Boolean, val holdClock:Boolean, val write:Boolean, val protectedWrite:Boolean,
    val status:String, val settingsStatus:String
) {
    fun permitsSetting(item:AdapterSettings.Item)=item.editable &&
        if(item.displayOnly)write else protectedWrite
    fun reasonFor(item:AdapterSettings.Item)=if(item.editable && !item.displayOnly && write && !protectedWrite)
        "Для конфигурации адаптера включи ON и подними ручник." else settingsStatus
    fun permits(button:Protocol.OnboardButton)=when(button){
        Protocol.OnboardButton.INFO,Protocol.OnboardButton.CLOCK->navigate
        Protocol.OnboardButton.HOLD_INFO->enterTrip
        Protocol.OnboardButton.HOLD_CLOCK->holdClock
        else->adjust
    }
    companion object {
        fun evaluate(online:Boolean, model:Int?, checking:Boolean, busy:Boolean, acc:Boolean,
                     speed:Double?, handbrake:Boolean, cooldown:Boolean):ControlAvailability {
            val verified=model==Protocol.MAZDA_3_BK
            val ready=online && !busy
            val navigate=ready && verified && acc
            val stopped=navigate && speed==0.0
            val adjust=stopped
            val protectedWrite=stopped && handbrake
            val status=when{
                !online->"Ожидание онлайн-телеметрии PJCAN."
                checking->"Автоматическая проверка модели БК…"
                busy->"Обмен с PJCAN…"
                model==null->"Модель БК не подтверждена. При необходимости переподключи PJCAN."
                !verified->"Модель PJCAN: ID $model. Команды БК заблокированы."
                !acc->"Mazda 3 BK · нужен ACC или ON."
                else->"Mazda 3 BK · БК подключён."
            }
            val settingsStatus=when{
                !online->"Нужен онлайн-поток PJCAN 4.1.8.1 / 4.2."
                busy->"Обмен с PJCAN…"
                !verified->"Запись недоступна: модель Mazda 3 BK не подтверждена."
                !acc->"Для записи нужен ACC или ON."
                speed!=0.0->"Для записи нужна остановка и свежая скорость 0."
                else->"Можно сохранить изменения."
            }
            return ControlAvailability(ready,navigate,stopped && !cooldown,adjust,adjust && !cooldown,adjust,protectedWrite,status,settingsStatus)
        }
    }
}
