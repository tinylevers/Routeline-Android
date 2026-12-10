package dev.kosuke.routeline.core

/**
 * Which of two timetables to use on a given day. Transit agencies often publish the next season's timetable days
 * before it starts, and a timetable that has not started yet has no service: switching to it early empties stop boards
 * and leaves live buses unmatched.
 */
object FeedSelection {
    /** True when a feed with these dates has service on [day]. A feed without dates is taken to cover any day. */
    fun covers(start: ServiceDate?, end: ServiceDate?, day: ServiceDate): Boolean {
        if (start != null && day < start) return false
        if (end != null && end < day) return false
        return true
    }

    /**
     * Whether a timetable with [newStart] should replace the current one on [today]. One that has already started
     * always does; one that starts later does only when the current one cannot serve [today] either.
     */
    fun shouldReplace(
        currentStart: ServiceDate?,
        currentEnd: ServiceDate?,
        newStart: ServiceDate?,
        today: ServiceDate,
    ): Boolean {
        if (newStart == null || today >= newStart) return true
        return !covers(start = currentStart, end = currentEnd, day = today)
    }

    /**
     * The feed index to read a recorded [day] with: the newest one that covers it, else the newest one that had
     * started, else the newest. [feeds] is ordered oldest first.
     */
    fun index(day: ServiceDate, feeds: List<Pair<ServiceDate?, ServiceDate?>>): Int? {
        val covering = feeds.indexOfLast { (start, end) -> covers(start = start, end = end, day = day) }
        if (covering >= 0) return covering
        val started = feeds.indexOfLast { (start, _) -> start == null || start <= day }
        if (started >= 0) return started
        return if (feeds.isEmpty()) null else feeds.lastIndex
    }
}
