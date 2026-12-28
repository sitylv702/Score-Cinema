package com.niteowltv.player

import android.app.DatePickerDialog
import android.content.Context
import java.util.Calendar

/** The same Pacific calendar drives Home and Game Day, including both DST transitions. */
internal object ScheduleDates {
    const val EXTRA = "home-schedule-day"
    fun key(day: Long) = GameCalendar.format(day, "yyyyMMdd")
    fun dayAt(anchor: Long, offset: Int) = GameCalendar.shift(anchor, offset)
    fun today() = dayAt(System.currentTimeMillis(), 0)
    fun label(day: Long, today: Long) =
        (if (key(day) == key(today)) "Today" else GameCalendar.format(day, "EEE")) + "\n" + GameCalendar.format(day, "MMM d")
    fun pick(context: Context, day: Long, select: (Long) -> Unit) {
        val c = Calendar.getInstance(GameCalendar.zone).apply { timeInMillis = day }
        DatePickerDialog(context, { _, year, month, date ->
            c.set(year, month, date, 12, 0, 0)
            select(dayAt(c.timeInMillis, 0))
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }
}
