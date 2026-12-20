package com.danielealbano.androidremotecontrolmcp.services.calendar

/** The writes of one batch, built in order; [add] returns the index an insert's back-references use. */
internal class WritePlan {
    val writes = mutableListOf<CalendarWrite>()

    fun add(write: CalendarWrite): Int {
        writes += write
        return writes.lastIndex
    }
}
