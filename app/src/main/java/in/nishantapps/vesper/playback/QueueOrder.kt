package `in`.nishantapps.vesper.playback

/** Queue edits must never move or remove the currently playing item or playback history. */
internal fun <T> moveUpcoming(items:List<T>,current:Int,from:Int,to:Int):List<T>? {
    if(current !in items.indices || from !in items.indices || to !in items.indices ||
        from<=current || to<=current || from==to) return null
    return items.toMutableList().apply { add(to,removeAt(from)) }
}

internal data class QueueDragSlot(val index:Int,val center:Float)

/** Move the gap only after the dragged center crosses a neighboring row's center. */
internal fun queueDragDestination(from:Int,center:Float,slots:List<QueueDragSlot>):Int {
    val down=slots.filter { it.index>from && center>=it.center }.maxOfOrNull { it.index }
    val up=slots.filter { it.index<from && center<=it.center }.minOfOrNull { it.index }
    return down ?: up ?: from
}
