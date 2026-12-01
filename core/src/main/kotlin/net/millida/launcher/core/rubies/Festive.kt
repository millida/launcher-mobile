package net.millida.launcher.core.rubies

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Snow from 1 December to 20 January; snow with fireworks from 31 December to 2 January. */
enum class FestiveScene { WINTER, NEWYEAR }

/**
 * The New Year theme (desktop festive.ts, ambience.ts): on for everybody from
 * 01.12 to 20.01, by the service's day (`now` in /rubies/rules), not by the
 * phone's clock, or moving the date would switch it on early. A season the
 * service confirmed is remembered with its end and keeps going offline.
 */
object Festive {
    private val MSK: ZoneId = ZoneId.of("Europe/Moscow")

    fun seasonOf(day: LocalDate): FestiveScene? {
        val m = day.monthValue
        val d = day.dayOfMonth
        return when {
            (m == 12 && d >= 31) || (m == 1 && d <= 2) -> FestiveScene.NEWYEAR
            m == 12 || (m == 1 && d <= 20) -> FestiveScene.WINTER
            else -> null
        }
    }

    fun mskDay(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(MSK).toLocalDate()

    /** The end of the season the moment falls into: 21 January 00:00 Moscow time. */
    fun seasonEnd(ms: Long): Long {
        val day = mskDay(ms)
        val year = day.year + if (day.monthValue == 12) 1 else 0
        return LocalDate.of(year, 1, 21).atStartOfDay(MSK).toInstant().toEpochMilli()
    }

    /** The service's time, or null when the answer carried none. */
    fun serverTime(iso: String?): Long? = try {
        iso?.let { Instant.parse(it).toEpochMilli() }
    } catch (broken: DateTimeParseException) {
        null
    }

    /**
     * The scene now: by the service when it answered ([server]), else by the
     * phone only inside a season the service already confirmed ([until]).
     */
    fun scene(server: Long?, until: Long, phone: Long): FestiveScene? = when {
        server != null -> seasonOf(mskDay(server))
        phone < until -> seasonOf(mskDay(phone))
        else -> null
    }

    /** What to remember after the service named its time: the season's end, or 0 outside it. */
    fun until(server: Long): Long = if (seasonOf(mskDay(server)) != null) seasonEnd(server) else 0L
}
