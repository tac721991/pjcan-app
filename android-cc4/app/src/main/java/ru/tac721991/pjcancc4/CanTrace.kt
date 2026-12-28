package ru.tac721991.pjcancc4

import java.util.Locale

/**
 * Passive scanner session. Every distinct received frame contributes to statistics;
 * repetitive payloads are compressed into per-marker counts instead of filling the log.
 * Host receipt times and the adapter's raw clock are deliberately separate.
 */
internal class CanTrace(private val startedAt:Long, initialLabel:String){
    private data class Key(val id:Long,val dlc:Int):Comparable<Key>{
        override fun compareTo(other:Key)=compareValuesBy(this,other,Key::id,Key::dlc)
        override fun toString()="ID=%03X DLC=%d".format(Locale.ROOT,id,dlc)
    }
    private data class Stamp(val key:Key,val time:ULong,val payload:String)
    private class Stats(val first:ByteArray){
        val and=first.copyOf()
        val or=first.copyOf()
        var count=0
        val variants=linkedMapOf<String,Int>()
        var other=0
        fun add(data:ByteArray){
            count++
            val hex=Protocol.hex(data)
            if(hex in variants || variants.size<16)variants[hex]=(variants[hex] ?: 0)+1
            else other++
            for(i in data.indices){
                and[i]=(and[i].toInt() and data[i].toInt()).toByte()
                or[i]=(or[i].toInt() or data[i].toInt()).toByte()
            }
        }
    }
    private data class Phase(val label:String,val at:Long,val priorAdapter:ULong?,
        val stats:MutableMap<Key,Stats> = sortedMapOf())
    private val phases=mutableListOf(Phase(initialLabel,startedAt,null))
    private val seen=HashSet<Stamp>()
    private val previous=mutableMapOf<Key,ByteArray>()
    private val changes=mutableListOf<String>()
    private var lostChanges=0
    private var firstAdapter:ULong?=null
    private var latestAdapter:ULong?=null
    private var newestReceipt=startedAt
    private var batchCount=0
    private var fullBatches=0
    private var repeats=0
    private var outOfOrder=0
    var frameCount=0
        private set
    val currentLabel get()=phases.last().label

    fun mark(label:String,at:Long):Boolean{
        if(phases.size>=48 || at<phases.last().at)return false
        phases.add(Phase(label,at,latestAdapter))
        return true
    }
    fun receive(frames:List<Protocol.CanFrame>,at:Long){
        batchCount++
        if(frames.size==16)fullBatches++
        newestReceipt=maxOf(newestReceipt,at)
        val phase=phases.lastOrNull{it.at<=at}?:return
        for(f in frames){
            val key=Key(f.id,f.data.size)
            val payload=Protocol.hex(f.data)
            val stamp=Stamp(key,f.timestamp,payload)
            if(seen.size<20000 && !seen.add(stamp)){repeats++;continue}
            frameCount++
            if(firstAdapter==null)firstAdapter=f.timestamp
            val last=latestAdapter
            if(last!=null && f.timestamp<last)outOfOrder++
            if(last==null || f.timestamp>last)latestAdapter=f.timestamp
            val old=previous.put(key,f.data.copyOf())
            if(old==null || !old.contentEquals(f.data)){
                if(changes.size<2200){
                    val xor=old?.let{a->ByteArray(a.size){i->(a[i].toInt() xor f.data[i].toInt()).toByte()}}
                    changes.add("+${at-startedAt} ms • ${phase.label} • $key $payload t=${f.timestamp}" +
                        (xor?.let{" XOR=${Protocol.hex(it)}"}?:" FIRST"))
                }else lostChanges++
            }
            // Exclude the switch transition and frames with an old/replayed timestamp.
            // Arrival time is not the CAN generation time; the margin is not proof of freshness.
            if(at-phase.at>=1500 && (phase.priorAdapter==null || f.timestamp>phase.priorAdapter))
                phase.stats.getOrPut(key){Stats(f.data)}.add(f.data)
        }
    }
    fun report(endedAt:Long):String=buildString{
        appendLine("CAN TRACE • elapsed=${endedAt-startedAt} ms • distinct=$frameCount • duplicate=$repeats")
        appendLine("batches=$batchCount full16=$fullBatches outOfOrder=$outOfOrder hostLast=${newestReceipt-startedAt}ms adapterFirst=$firstAdapter adapterLast=$latestAdapter")
        appendLine("Host ms = время получения, t = сырая метка адаптера. Полные буферы и несогласованные часы могут скрывать переходы.")
        appendLine("Первые 1500 ms после отметки исключены из статистики; повторы ID+данные+t исключены полностью.")
        for((i,phase) in phases.withIndex()){
            appendLine("MARK ${i+1} +${phase.at-startedAt} ms ${phase.label} • adapterBefore=${phase.priorAdapter}")
            for((key,v) in phase.stats){
                val variable=ByteArray(v.and.size){j->(v.and[j].toInt() xor v.or[j].toInt()).toByte()}
                appendLine("  $key n=${v.count} AND=${Protocol.hex(v.and)} VAR=${Protocol.hex(variable)}")
                if(v.variants.size>1 || v.other>0){
                    appendLine("    values "+v.variants.entries.sortedByDescending{it.value}.take(6).joinToString(" | "){"${it.key}: ${it.value}"}+
                        (if(v.other>0)" | другие=${v.other}" else ""))
                }
            }
        }
        appendLine("CANDIDATES • стабильные биты между отметками, не подтверждённые сигналы")
        // Ignore marks shorter than the transition margin; do not let a duplicate
        // initial marker suppress all candidates. Long phases with no data remain invalid.
        val usable=phases.filterIndexed{i,p->(phases.getOrNull(i+1)?.at ?: endedAt)-p.at>=1500}
        fun compare(group:List<Phase>,title:String,limit:Int){
            appendLine(title)
            val labels=group.map{it.label}.distinct()
            val keys=group.flatMap{it.stats.keys}.toSortedSet()
            var candidates=0
            if(labels.size>=2)for(key in keys){
                val stats=group.map{it.stats[key]?.takeIf{s->s.count>=2}}
                if(stats.any{it==null})continue
                for(i in 0 until key.dlc)for(bit in 0..7){
                    val mask=1 shl bit
                    val stable=stats.map{s->
                        val v=s!!
                        if(((v.and[i].toInt() xor v.or[i].toInt()) and mask)!=0)null
                        else if(v.and[i].toInt() and mask !=0)1 else 0
                    }
                    if(stable.any{it==null})continue
                    val byLabel=group.indices.groupBy{group[it].label}.mapValues{(_,indices)->indices.map{stable[it]}.distinct()}
                    if(byLabel.values.any{it.size!=1} || byLabel.values.flatten().distinct().size<2)continue
                    if(candidates++<limit)
                        appendLine("$key byte=${i+1} bit=$bit mask=%02X • ".format(Locale.ROOT,mask)+
                            byLabel.entries.joinToString(" | "){"${it.key}=${it.value.single()}"})
                }
            }
            if(candidates==0)appendLine("Нет устойчивых кандидатов по этим отметкам.")
            if(candidates>limit)appendLine("Показаны $limit из $candidates кандидатов.")
        }
        compare(usable,"Все достаточные фазы",256)
        val pairs=listOf("Выкл." to "Габариты","Габариты" to "Ближний","Ближний" to "Дальний",
            "Тормоз отпущен" to "Тормоз нажат")
        for((a,b) in pairs){
            val subset=usable.filter{it.label==a || it.label==b}
            if(subset.map{it.label}.distinct().size==2){
                val repeated=subset.count{it.label==a}>=2 && subset.count{it.label==b}>=2
                compare(subset,"Сравнение $a ↔ $b (${if(repeated)"повторено" else "один цикл, предварительно"})",64)
            }
        }
        appendLine("CHANGES • только изменение полезной нагрузки; первая запись каждого ID и XOR")
        changes.forEach{appendLine(it)}
        if(lostChanges>0)appendLine("Ограничение журнала: ещё $lostChanges переходов учтено в статистике, но текст сокращён.")
    }
}
