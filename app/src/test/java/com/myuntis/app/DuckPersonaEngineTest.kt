package com.myuntis.app

import com.myuntis.app.data.repository.AccountCapabilities
import com.myuntis.app.domain.model.DuckAnimation
import com.myuntis.app.domain.model.DuckCommandParser
import com.myuntis.app.domain.model.DuckCommandResult
import com.myuntis.app.domain.model.DuckFace
import com.myuntis.app.domain.model.DuckNodes
import com.myuntis.app.domain.model.DuckPersonaEngine
import com.myuntis.app.domain.model.DuckPreset
import com.myuntis.app.domain.model.Exam
import com.myuntis.app.domain.model.GradeEntry
import com.myuntis.app.domain.model.PersonalizationSettings
import com.myuntis.app.domain.model.SubjectWithGrades
import com.myuntis.app.domain.model.WeatherCondition
import com.myuntis.app.domain.model.WeatherSnapshot
import com.myuntis.app.ui.navigation.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DuckPersonaEngineTest {

    private fun sampleExam(date: LocalDate) = Exam(
        id = 1,
        name = "Mathe Schularbeit",
        date = date,
        startTime = LocalTime.of(8, 0),
        endTime = LocalTime.of(9, 50),
        subject = "M",
        teachers = listOf("Prof. A"),
        rooms = listOf("101"),
        description = "",
        grade = "",
        isPast = false
    )

    private fun sampleGrades(markValue: Float, date: LocalDate = LocalDate.of(2026, 4, 15)) = listOf(
        SubjectWithGrades(
            lessonId = 10,
            subjectShort = "M",
            subjectLong = "Mathematik",
            teachers = "Prof. A",
            entries = listOf(
                GradeEntry(
                    id = 101,
                    markName = markValue.toInt().toString(),
                    markValue = markValue,
                    description = "Test",
                    examType = "SA",
                    date = date
                )
            )
        )
    )

    private fun sampleWeather(condition: WeatherCondition, tempC: Double) = WeatherSnapshot(
        condition = condition,
        temperatureC = tempC,
        isDay = true,
        locationName = "Schulort",
        weatherCode = 0,
        updatedAtMs = 1L
    )

    @Test
    fun duckIsDisabledByDefault() {
        val defaults = PersonalizationSettings()
        assertFalse(defaults.duckEnabled)
    }

    @Test
    fun examTodaySelectsPruefungAndStressedFace() {
        val today = LocalDate.of(2026, 4, 16)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.CLEAR, 22.0),
            exams = listOf(sampleExam(today)),
            grades = sampleGrades(9.0f),
            today = today,
            now = LocalTime.of(10, 0)
        )
        assertEquals(DuckPreset.PRUEFUNG, state.preset)
        assertEquals(DuckFace.STRESSED, state.face)
        assertTrue(DuckNodes.TUFT in state.visibleNodes)
        assertTrue(DuckNodes.BASE in state.visibleNodes)
    }

    @Test
    fun examWithinThreeDaysSelectsLernenAndHidesTuftUnderHeadphones() {
        val today = LocalDate.of(2026, 4, 16)
        val state = DuckPersonaEngine.resolve(
            weather = null,
            exams = listOf(sampleExam(today.plusDays(2))),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(14, 0)
        )
        assertEquals(DuckPreset.LERNEN, state.preset)
        assertTrue("Acc_Headphones" in state.visibleNodes)
        assertTrue("Acc_Book" in state.visibleNodes)
        assertFalse(DuckNodes.TUFT in state.visibleNodes)
    }

    @Test
    fun rainWeatherSelectsRegenOutfitAndHidesTuft() {
        val today = LocalDate.of(2026, 4, 16)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.RAIN, 12.0),
            exams = emptyList(),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(11, 0)
        )
        assertEquals(DuckPreset.REGEN, state.preset)
        assertTrue("Outfit_Raincoat" in state.visibleNodes)
        assertTrue("Acc_Umbrella" in state.visibleNodes)
        assertFalse(DuckNodes.TUFT in state.visibleNodes)
    }

    @Test
    fun snowWeatherSelectsColdPresetAndShiverAnimation() {
        val today = LocalDate.of(2026, 1, 15)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.SNOW, -1.0),
            exams = emptyList(),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(11, 0)
        )
        assertEquals(DuckPreset.KALT_SCHNEE, state.preset)
        assertEquals(DuckAnimation.SHIVER, state.ambientAnimation)
        assertTrue("Acc_Beanie" in state.visibleNodes)
        assertFalse(DuckNodes.TUFT in state.visibleNodes)
    }

    @Test
    fun sunnyWarmWeatherSelectsSonnigPreset() {
        val today = LocalDate.of(2026, 6, 15)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.CLEAR, 25.0),
            exams = emptyList(),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(13, 0)
        )
        assertEquals(DuckPreset.SONNIG, state.preset)
        assertTrue("Acc_Sunglasses" in state.visibleNodes)
        assertFalse(DuckNodes.TUFT in state.visibleNodes)
    }

    @Test
    fun nightHoursSelectMuedeAndSleepAnimation() {
        val today = LocalDate.of(2026, 4, 16)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.CLEAR, 22.0),
            exams = emptyList(),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(23, 15)
        )
        assertEquals(DuckPreset.MUEDE, state.preset)
        assertEquals(DuckAnimation.SLEEP, state.ambientAnimation)
        assertFalse(DuckNodes.TUFT in state.visibleNodes)
    }

    @Test
    fun latestBadGradeTriggersSadFaceAndSadAnimation() {
        val today = LocalDate.of(2026, 4, 16)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.CLOUDY, 15.0),
            exams = emptyList(),
            grades = sampleGrades(4.0f),
            today = today,
            now = LocalTime.of(11, 0)
        )
        assertEquals(DuckFace.SAD, state.face)
        assertEquals(DuckAnimation.SAD, state.ambientAnimation)
    }

    @Test
    fun latestGreatGradeTriggersJoyFace() {
        val today = LocalDate.of(2026, 4, 16)
        val state = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.CLOUDY, 15.0),
            exams = emptyList(),
            grades = sampleGrades(9.5f),
            today = today,
            now = LocalTime.of(11, 0)
        )
        assertEquals(DuckFace.JOY, state.face)
    }

    @Test
    fun commandParserNavigatesAndTriggersAnimationsAndPresets() {
        val caps = AccountCapabilities()

        val absences = DuckCommandParser.parse(
            rawInput = "bring mich zu den Abwesenheiten",
            capabilities = caps,
            mensaAvailable = true,
            schoolInfoAvailable = true,
            isStudent = true
        )
        assertTrue(absences is DuckCommandResult.Navigate)
        val absNav = absences as DuckCommandResult.Navigate
        assertEquals(Screen.Grades.route, absNav.route)
        assertTrue(absNav.openAbsencesTab)

        val notes = DuckCommandParser.parse(
            rawInput = "zeig mir meine Notizen",
            capabilities = caps,
            mensaAvailable = true,
            schoolInfoAvailable = true,
            isStudent = true
        )
        assertTrue(notes is DuckCommandResult.Navigate)
        val notesNav = notes as DuckCommandResult.Navigate
        assertEquals(Screen.Homework.route, notesNav.route)
        assertTrue(notesNav.openNotesTab)

        val dance = DuckCommandParser.parse(
            rawInput = "tanz mal!",
            capabilities = caps,
            mensaAvailable = true,
            schoolInfoAvailable = true,
            isStudent = true
        )
        assertEquals(
            DuckAnimation.DANCE,
            (dance as DuckCommandResult.PlayAnimation).animation
        )

        val study = DuckCommandParser.parse(
            rawInput = "lernen",
            capabilities = caps,
            mensaAvailable = true,
            schoolInfoAvailable = true,
            isStudent = true
        )
        assertEquals(
            DuckPreset.LERNEN,
            (study as DuckCommandResult.SwitchPreset).preset
        )

        val blockedBoard = DuckCommandParser.parse(
            rawInput = "Schwarzes Brett öffnen",
            capabilities = caps,
            mensaAvailable = true,
            schoolInfoAvailable = true,
            isStudent = false
        )
        assertTrue(blockedBoard is DuckCommandResult.Reply)
    }

    @Test
    fun gitHubBlobUrlNormalizesToRawAndValidatesGlbMagic() {
        val raw = com.myuntis.app.data.repository.DuckModelStorage.normalizeGitHubUrl(
            "https://github.com/azidiu/Plush/blob/main/plushy_ente.glb"
        )
        assertEquals(
            "https://raw.githubusercontent.com/azidiu/Plush/main/plushy_ente.glb",
            raw
        )

        assertTrue(
            com.myuntis.app.data.repository.DuckModelStorage.isGlbMagic(
                byteArrayOf('g'.code.toByte(), 'l'.code.toByte(), 'T'.code.toByte(), 'F'.code.toByte())
            )
        )
        assertFalse(
            com.myuntis.app.data.repository.DuckModelStorage.isGlbMagic(byteArrayOf('\r'.code.toByte(), '\n'.code.toByte()))
        )
    }

    @Test
    fun manualSkinAndFaceOverridesCombineCleanly() {
        val today = LocalDate.of(2026, 4, 16)
        val combined = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.RAIN, 12.0),
            exams = emptyList(),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(11, 0),
            overridePreset = DuckPreset.PARTY,
            overrideFace = DuckFace.LOVE
        )
        assertEquals(DuckPreset.PARTY, combined.preset)
        assertEquals(DuckFace.LOVE, combined.face)
        assertTrue("Acc_PartyHat" in combined.visibleNodes)
        assertTrue("Face_Love" in combined.visibleNodes)
        assertFalse(DuckNodes.TUFT in combined.visibleNodes)

        val faceOnly = DuckPersonaEngine.resolve(
            weather = sampleWeather(WeatherCondition.RAIN, 12.0),
            exams = emptyList(),
            grades = emptyList(),
            today = today,
            now = LocalTime.of(11, 0),
            overridePreset = null,
            overrideFace = DuckFace.ANGRY
        )
        assertEquals(DuckPreset.REGEN, faceOnly.preset)
        assertEquals(DuckFace.ANGRY, faceOnly.face)
    }
}
