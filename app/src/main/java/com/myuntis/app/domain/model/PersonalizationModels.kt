package com.myuntis.app.domain.model

import java.time.LocalDate

enum class WeatherCondition(val label: String) {
    CLEAR("Klar"),
    CLOUDY("Bewölkt"),
    FOG("Nebel"),
    RAIN("Regen"),
    SNOW("Schnee"),
    STORM("Gewitter")
}

data class WeatherSnapshot(
    val condition: WeatherCondition,
    val temperatureC: Double,
    val isDay: Boolean,
    val locationName: String,
    val weatherCode: Int,
    val updatedAtMs: Long
) {
    val formattedTemperature: String
        get() = "${Math.round(temperatureC)}°C"
}

enum class SeasonTheme(
    val displayTitle: String,
    val subtitle: String
) {
    CHRISTMAS(
        displayTitle = "Weihnachtszeit",
        subtitle = "Festliche Winter-Akzente & Lichter"
    ),
    EASTER(
        displayTitle = "Osterzeit",
        subtitle = "Frische Pastell- & Frühlingsfarben"
    ),
    SUMMER_CHILL(
        displayTitle = "Sommerbeginn",
        subtitle = "Entspannte, warme Sommerfarben"
    ),
    AUTUMN(
        displayTitle = "Herbst",
        subtitle = "Warme Herbst- & Laubtöne"
    ),
    SPRING(
        displayTitle = "Frühling",
        subtitle = "Leichte, helle Frühlingsakzente"
    ),
    WINTER(
        displayTitle = "Winter",
        subtitle = "Kühle, klare Wintertöne"
    )
}

data class PersonalizationSettings(
    val weatherEnabled: Boolean = false,
    val seasonEnabled: Boolean = false,
    val dashboardTileOrder: List<String> = emptyList(),
    val duckEnabled: Boolean = false,
    val duckSkinOverride: String? = null,
    val duckFaceOverride: String? = null
)

object SeasonThemeResolver {

    /**
     * Resolves the current seasonal/holiday theme for [date]:
     * - Nov 28 – Jan 6: CHRISTMAS
     * - 14 days before Easter Sunday .. 7 days after Easter Sunday: EASTER
     * - Jun 15 – Sep 10: SUMMER_CHILL (end of school year & summer vibe)
     * - Sep 11 – Nov 27: AUTUMN
     * - Mar 20 – Jun 14 (outside Easter): SPRING
     * - Jan 7 – Mar 19: WINTER
     */
    fun resolve(date: LocalDate = LocalDate.now()): SeasonTheme {
        val month = date.monthValue
        val day = date.dayOfMonth

        if ((month == 11 && day >= 28) || month == 12 || (month == 1 && day <= 6)) {
            return SeasonTheme.CHRISTMAS
        }

        val easter = gregorianEasterSunday(date.year)
        val easterStart = easter.minusDays(14)
        val easterEnd = easter.plusDays(7)
        if (!date.isBefore(easterStart) && !date.isAfter(easterEnd)) {
            return SeasonTheme.EASTER
        }

        if ((month == 6 && day >= 15) || month == 7 || month == 8 || (month == 9 && day <= 10)) {
            return SeasonTheme.SUMMER_CHILL
        }

        if ((month == 9 && day >= 11) || month == 10 || (month == 11 && day <= 27)) {
            return SeasonTheme.AUTUMN
        }

        if ((month == 3 && day >= 20) || month == 4 || month == 5 || (month == 6 && day <= 14)) {
            return SeasonTheme.SPRING
        }

        return SeasonTheme.WINTER
    }

    /** Anonymous Gregorian algorithm for Easter Sunday. */
    fun gregorianEasterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = ((h + l - 7 * m + 114) % 31) + 1
        return LocalDate.of(year, month, day)
    }
}
