package dev.lily.companion

import java.util.Calendar
import java.util.Locale
import kotlin.random.Random

/**
 * Greeting ritual + clock nudges — the phone port of the desktop main process's
 * copy (src/main.js): same lines, same time-of-day buckets, same reunion gap.
 * Clock + local state only: no model calls, no GPU cost beyond the one spoken line.
 */
data class Greeting(val text: String, val reunion: Boolean)

private val GREETING_LINES = mapOf(
    "morning" to listOf(
        "good morning - new day, fresh start. what is on the list today?",
        "morning! the coffee is imaginary but the encouragement is real. what are we tackling today?",
    ),
    "afternoon" to listOf(
        "afternoon check-in - how is the day treating you?",
        "hey, afternoon. middle of the grind - how is it going?",
    ),
    "evening" to listOf(
        "good evening - wind-down territory or deep in it? tell me about your day.",
        "hey, evening. how was today?",
    ),
    "night" to listOf("it is getting late - what is keeping you up tonight?"),
    "latenight" to listOf(
        "hey... it is the middle of the night. i will keep it quiet. you ok?",
        "late one, huh. be gentle with yourself tonight.",
    ),
)

const val STRETCH_NUDGE =
    "you have been at it for a couple of hours - stand up, stretch, roll your shoulders. five minutes now saves an hour of burnout later."
const val LATE_NIGHT_NUDGE =
    "past midnight already - be kind to yourself tonight. the screen will still be here tomorrow."

fun timeOfDayBucket(hour: Int): String = when {
    hour in 5..11 -> "morning"
    hour in 12..16 -> "afternoon"
    hour in 17..21 -> "evening"
    hour >= 22 -> "night"
    else -> "latenight"
}

fun hourOfDay(nowMillis: Long): Int =
    Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.HOUR_OF_DAY)

fun localDayKey(nowMillis: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = nowMillis }
    return String.format(
        Locale.US, "%04d-%02d-%02d",
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
    )
}

fun composeGreeting(
    gapHours: Double,
    freshFact: String,
    hour: Int,
    pick: (List<String>) -> String = { it[Random.nextInt(it.size)] },
): Greeting {
    if (gapHours >= 20.0) {
        if (gapHours >= 48.0) {
            val days = (gapHours / 24.0).toInt()
            return Greeting("hey, you are back! $days days without you - catch me up?", true)
        }
        return Greeting(
            pick(
                listOf(
                    "hey, you are back! catch me up - what have you been up to?",
                    "you are back! it has been a while - tell me everything.",
                )
            ),
            true,
        )
    }
    var line = pick(GREETING_LINES[timeOfDayBucket(hour)] ?: GREETING_LINES.getValue("afternoon"))
    val f = freshFact.trim()
    if (f.isNotEmpty()) {
        val first3 = f.split(Regex("\\s+")).take(3).joinToString(" ")
        if (Regex("\\w+ing\\b", RegexOption.IGNORE_CASE).containsMatchIn(first3)) {
            line += " i still remember you were " + f[0].lowercaseChar() + f.substring(1) + " - any updates?"
        }
    }
    return Greeting(line, false)
}
