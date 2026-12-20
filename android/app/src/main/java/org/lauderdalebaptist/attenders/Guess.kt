package org.lauderdalebaptist.attenders

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object Guessing {
    val EASTERN: ZoneId = ZoneId.of("America/New_York")

    private val sundayWindows = listOf(
        LocalTime.MIDNIGHT to ("flbc" to "flbc-sunday-school"),
        LocalTime.of(10, 30) to ("flbc" to "flbc-sunday-morning"),
        LocalTime.of(12, 45) to ("mbbc" to "mbbc-sunday-afternoon"),
        LocalTime.of(15, 7) to ("mbbc" to "mbbc-sunday-school"),
        LocalTime.of(16, 22) to ("mbbc" to "mbbc-sunday-evening"),
        LocalTime.of(17, 30) to ("flbc" to "flbc-sunday-evening"),
    )

    fun nowEastern(): ZonedDateTime = ZonedDateTime.now(EASTERN)

    fun guess(whenTime: ZonedDateTime = nowEastern()): Guess {
        val current = whenTime.withZoneSameInstant(EASTERN)
        val date = current.toLocalDate().toString()
        return when (current.dayOfWeek.value) {
            7 -> {
                var church = sundayWindows.first().second.first
                var service = sundayWindows.first().second.second
                for ((start, pair) in sundayWindows) {
                    if (!current.toLocalTime().isBefore(start)) {
                        church = pair.first
                        service = pair.second
                    }
                }
                Guess(church, service, date)
            }
            3 -> Guess("flbc", "flbc-wednesday-evening", date)
            4 -> Guess("mbbc", "mbbc-thursday-evening", date)
            else -> nextService(current)
        }
    }

    private fun nextService(current: ZonedDateTime): Guess {
        for (daysAhead in 1..7) {
            val day = current.plusDays(daysAhead.toLong())
            val date = day.toLocalDate().toString()
            when (day.dayOfWeek.value) {
                3 -> return Guess("flbc", "flbc-wednesday-evening", date)
                4 -> return Guess("mbbc", "mbbc-thursday-evening", date)
                7 -> return Guess("flbc", "flbc-sunday-school", date)
            }
        }
        return Guess("flbc", "flbc-sunday-morning", current.toLocalDate().toString())
    }
}
