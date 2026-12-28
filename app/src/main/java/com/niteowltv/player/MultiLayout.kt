package com.niteowltv.player

internal object MultiLayout {
    val sizes=listOf(2,3,4,6,8,9,12)
    // A blank cell is a layout detail. It must never acquire a lease.
    fun rankedSize(count:Int):Int=when{
        count<=0->0
        count==1->1
        else->sizes.firstOrNull{it>=count}?:sizes.last()
    }
    fun cycle(current:Int,count:Int,assigned:Set<Int>,step:Int):Int =
        (1..count).map{(current+it*step+count)%count}.firstOrNull{it in assigned}?:current
    fun restoreSize(n:Int)=if(n==16)12 else n.takeIf{it in sizes}?:2
    fun restoreSlots(old:List<String>,size:Int):List<String>{
        val keep=old.take(size).toMutableList()
        val tail=old.drop(size).filter{it.isNotBlank() && it !in keep}.distinct().iterator()
        for(i in keep.indices)if(keep[i].isBlank() && tail.hasNext())keep[i]=tail.next()
        return keep
    }
    // Use all of the last row, including the wider final window in a three-screen layout.
    fun rows(count:Int,portrait:Boolean,sideBySide:Boolean=false):List<Int> {
        if(count==2)return if(sideBySide)listOf(2) else listOf(1,1)
        val columns=if(portrait)when(count){2,3->1;4,6,8->2;9,12->3;else->4}
            else when(count){2,3,4->2;6,9->3;8,12,16->4;else->2}
        return (0 until count step columns).map{minOf(columns,count-it)}
    }
    data class Cell(val left:Int,val top:Int,val right:Int,val bottom:Int)
    fun cells(count:Int,width:Int,top:Int,bottom:Int,portrait:Boolean,sideBySide:Boolean=false):List<Cell>{
        val rows=rows(count,portrait,sideBySide)
        val height=bottom-top
        return rows.flatMapIndexed{row,columns->
            (0 until columns).map{column->
                Cell(width*column/columns,top+height*row/rows.size,
                    width*(column+1)/columns,top+height*(row+1)/rows.size)
            }
        }
    }
    fun cap(count:Int,expanded:Boolean):Pair<Int,Int> = when{
        expanded->3840 to 2160
        count<=4->1280 to 720
        count<=9->854 to 480
        else->640 to 360
    }
}
