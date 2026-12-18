package com.myuntis.app.domain.model

import com.myuntis.app.data.repository.AccountCapabilities
import com.myuntis.app.ui.navigation.Screen
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

object DuckNodes {
    const val BASE = "Duck_Base"
    const val TUFT = "Duck_Tuft"

    val HEAD_COVERINGS = setOf(
        "Outfit_RaincoatHood",
        "Acc_Cap",
        "Acc_SunHat",
        "Acc_Beanie",
        "Acc_Nightcap",
        "Acc_PartyHat",
        "Acc_Headphones"
    )

    val ALL_WARDROBE_NODES = listOf(
        BASE,
        TUFT,
        "Face_Happy",
        "Face_Joy",
        "Face_Sad",
        "Face_Sleepy",
        "Face_Angry",
        "Face_Surprised",
        "Face_Stressed",
        "Face_Love",
        "Outfit_Raincoat",
        "Outfit_RaincoatHood",
        "Outfit_Hoodie",
        "Outfit_Tshirt",
        "Outfit_Sweater",
        "Outfit_Scarf",
        "Outfit_Pajama",
        "Acc_Cap",
        "Acc_SunHat",
        "Acc_Beanie",
        "Acc_Nightcap",
        "Acc_PartyHat",
        "Acc_Headphones",
        "Acc_Glasses",
        "Acc_Sunglasses",
        "Acc_Flower",
        "Acc_Umbrella",
        "Acc_RainBoots",
        "Acc_Backpack",
        "Acc_BowTie",
        "Acc_Book",
        "Acc_IceCream"
    )
}

enum class DuckFace(
    val nodeName: String,
    val displayLabel: String
) {
    HAPPY("Face_Happy", "Glücklich"),
    JOY("Face_Joy", "Super drauf"),
    SAD("Face_Sad", "Traurig"),
    SLEEPY("Face_Sleepy", "Müde"),
    ANGRY("Face_Angry", "Genervt"),
    SURPRISED("Face_Surprised", "Überrascht"),
    STRESSED("Face_Stressed", "Gestresst"),
    LOVE("Face_Love", "Verliebt");

    companion object {
        fun fromStoredName(name: String?): DuckFace? =
            name?.let { n -> entries.firstOrNull { it.name == n || it.nodeName == n } }
    }
}

enum class DuckPreset(
    val presetName: String,
    val displayLabel: String,
    val defaultFace: DuckFace,
    val nodes: Set<String>
) {
    DEFAULT(
        presetName = "Default",
        displayLabel = "Standard",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf(DuckNodes.TUFT)
    ),
    SONNIG(
        presetName = "Sonnig",
        displayLabel = "Sonnig",
        defaultFace = DuckFace.JOY,
        nodes = setOf("Outfit_Tshirt", "Acc_Sunglasses", "Acc_Cap", "Acc_IceCream")
    ),
    SONNIG_STROHHUT(
        presetName = "Sonnig_Strohhut",
        displayLabel = "Sommerhut",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf("Outfit_Tshirt", "Acc_Sunglasses", "Acc_SunHat")
    ),
    REGEN(
        presetName = "Regen",
        displayLabel = "Regenwetter",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf("Outfit_Raincoat", "Outfit_RaincoatHood", "Acc_RainBoots", "Acc_Umbrella")
    ),
    KALT_SCHNEE(
        presetName = "Kalt_Schnee",
        displayLabel = "Kalt & Schnee",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf("Outfit_Sweater", "Outfit_Scarf", "Acc_Beanie")
    ),
    SCHULE(
        presetName = "Schule",
        displayLabel = "Schule",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf(DuckNodes.TUFT, "Acc_Backpack", "Acc_BowTie", "Acc_Glasses")
    ),
    LERNEN(
        presetName = "Lernen",
        displayLabel = "Lernen",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf("Outfit_Hoodie", "Acc_Headphones", "Acc_Glasses", "Acc_Book")
    ),
    PRUEFUNG(
        presetName = "Pruefung",
        displayLabel = "Prüfungsstress",
        defaultFace = DuckFace.STRESSED,
        nodes = setOf(DuckNodes.TUFT, "Acc_Glasses", "Acc_Book")
    ),
    MUEDE(
        presetName = "Muede",
        displayLabel = "Müde",
        defaultFace = DuckFace.SLEEPY,
        nodes = setOf("Outfit_Pajama", "Acc_Nightcap")
    ),
    PARTY(
        presetName = "Party",
        displayLabel = "Party",
        defaultFace = DuckFace.JOY,
        nodes = setOf("Acc_PartyHat", "Acc_BowTie")
    ),
    CHILL(
        presetName = "Chill",
        displayLabel = "Chill",
        defaultFace = DuckFace.HAPPY,
        nodes = setOf("Outfit_Hoodie", "Acc_Headphones")
    ),
    GENERVT(
        presetName = "Genervt",
        displayLabel = "Genervt",
        defaultFace = DuckFace.ANGRY,
        nodes = setOf(DuckNodes.TUFT, "Outfit_Hoodie")
    ),
    TRAURIG(
        presetName = "Traurig",
        displayLabel = "Traurig",
        defaultFace = DuckFace.SAD,
        nodes = setOf(DuckNodes.TUFT, "Outfit_Hoodie")
    ),
    VERLIEBT(
        presetName = "Verliebt",
        displayLabel = "Verliebt",
        defaultFace = DuckFace.LOVE,
        nodes = setOf(DuckNodes.TUFT, "Acc_Flower")
    ),
    UEBERRASCHT(
        presetName = "Ueberrascht",
        displayLabel = "Überrascht",
        defaultFace = DuckFace.SURPRISED,
        nodes = setOf(DuckNodes.TUFT)
    );

    companion object {
        fun fromStoredName(name: String?): DuckPreset? =
            name?.let { n -> entries.firstOrNull { it.name == n || it.presetName == n } }
    }
}

enum class DuckAnimation(
    val clipName: String,
    val displayLabel: String,
    val isLoop: Boolean,
    val durationSeconds: Float
) {
    IDLE("Idle", "Idle", isLoop = true, durationSeconds = 4.0f),
    WALK("Walk", "Watscheln", isLoop = true, durationSeconds = 0.9f),
    RUN("Run", "Rennen", isLoop = true, durationSeconds = 0.5f),
    FLAP("Flap", "Flattern", isLoop = true, durationSeconds = 0.5f),
    WAVE("Wave", "Winken", isLoop = false, durationSeconds = 2.4f),
    JUMP("Jump", "Springen", isLoop = false, durationSeconds = 1.3f),
    DANCE("Dance", "Tanzen", isLoop = true, durationSeconds = 2.0f),
    QUACK("Quack", "Quaken", isLoop = false, durationSeconds = 1.6f),
    SPIN("Spin", "Drehen", isLoop = false, durationSeconds = 1.2f),
    SHIVER("Shiver", "Zittern", isLoop = true, durationSeconds = 0.5f),
    SLEEP("Sleep", "Schlafen", isLoop = true, durationSeconds = 5.0f),
    SAD("Sad", "Traurig", isLoop = true, durationSeconds = 4.0f);

    companion object {
        val TAP_REACTIONS = listOf(WAVE, QUACK, JUMP, SPIN)
    }
}

enum class GradeMood {
    NONE,
    GREAT,
    GOOD,
    BAD
}

data class DuckAppearanceState(
    val preset: DuckPreset,
    val face: DuckFace,
    val visibleNodes: Set<String>,
    val ambientAnimation: DuckAnimation,
    val statusText: String
)

sealed interface DuckCommandResult {
    data class Navigate(
        val route: String,
        val openAbsencesTab: Boolean = false,
        val openNotesTab: Boolean = false,
        val replyText: String
    ) : DuckCommandResult

    data class PlayAnimation(
        val animation: DuckAnimation,
        val replyText: String
    ) : DuckCommandResult

    data class SwitchPreset(
        val preset: DuckPreset,
        val replyText: String
    ) : DuckCommandResult

    data class Reply(val replyText: String) : DuckCommandResult
}

object DuckPersonaEngine {

    fun buildVisibleNodes(preset: DuckPreset, face: DuckFace = preset.defaultFace): Set<String> {
        val nodes = LinkedHashSet<String>()
        nodes.add(DuckNodes.BASE)
        nodes.add(face.nodeName)
        nodes.addAll(preset.nodes)
        // Hide tuft whenever a hat, hood, beanie, nightcap, or headphones is equipped
        if (nodes.any { it in DuckNodes.HEAD_COVERINGS }) {
            nodes.remove(DuckNodes.TUFT)
        }
        return nodes
    }

    fun evaluateLatestGradeMood(subjects: List<SubjectWithGrades>): GradeMood {
        val newest = subjects
            .flatMap { it.entries }
            .maxWithOrNull(compareBy<GradeEntry> { it.date }.thenBy { it.id })
            ?: return GradeMood.NONE

        val v = newest.markValue
        if (v <= 0f) return GradeMood.NONE
        return when {
            v >= 8.0f -> GradeMood.GREAT
            v >= 6.0f -> GradeMood.GOOD
            else -> GradeMood.BAD
        }
    }

    fun resolve(
        weather: WeatherSnapshot?,
        exams: List<Exam>,
        grades: List<SubjectWithGrades>,
        today: LocalDate = LocalDate.now(),
        now: LocalTime = LocalTime.now(),
        overridePreset: DuckPreset? = null,
        overrideFace: DuckFace? = null
    ): DuckAppearanceState {
        // 1. Check upcoming exams within 0..3 days
        val nearestExamDays = exams
            .filter { !it.isPast && !it.date.isBefore(today) }
            .minOfOrNull { ChronoUnit.DAYS.between(today, it.date) }

        val weatherPreset = when {
            weather == null -> null
            weather.condition == WeatherCondition.RAIN || weather.condition == WeatherCondition.STORM ->
                DuckPreset.REGEN
            weather.condition == WeatherCondition.SNOW || weather.temperatureC < 5.0 ->
                DuckPreset.KALT_SCHNEE
            weather.condition == WeatherCondition.CLEAR && weather.temperatureC >= 20.0 ->
                DuckPreset.SONNIG
            else -> null
        }

        val isNightSleepTime = now.hour < 6 || now.hour >= 22
        val isSchoolDayTime = today.dayOfWeek.value in 1..5 && now.hour in 7..16

        val autoPreset = when {
            nearestExamDays == 0L -> DuckPreset.PRUEFUNG
            nearestExamDays in 1L..3L -> DuckPreset.LERNEN
            isNightSleepTime -> DuckPreset.MUEDE
            weatherPreset != null -> weatherPreset
            isSchoolDayTime -> DuckPreset.SCHULE
            else -> DuckPreset.DEFAULT
        }

        val gradeMood = evaluateLatestGradeMood(grades)
        val autoFace = when {
            nearestExamDays == 0L -> DuckFace.STRESSED
            gradeMood == GradeMood.BAD -> DuckFace.SAD
            gradeMood == GradeMood.GREAT -> DuckFace.JOY
            gradeMood == GradeMood.GOOD && autoPreset.defaultFace == DuckFace.SLEEPY -> DuckFace.SLEEPY
            gradeMood == GradeMood.GOOD -> DuckFace.HAPPY
            else -> autoPreset.defaultFace
        }

        val chosenPreset = overridePreset ?: autoPreset
        val chosenFace = overrideFace ?: if (overridePreset != null) {
            overridePreset.defaultFace
        } else {
            autoFace
        }

        val ambientAnim = when {
            chosenPreset == DuckPreset.MUEDE -> DuckAnimation.SLEEP
            chosenPreset == DuckPreset.KALT_SCHNEE -> DuckAnimation.SHIVER
            chosenPreset == DuckPreset.PARTY -> DuckAnimation.DANCE
            chosenFace == DuckFace.SAD -> DuckAnimation.SAD
            else -> DuckAnimation.IDLE
        }

        val statusText = if (overridePreset != null || overrideFace != null) {
            buildList {
                if (overridePreset != null) add("Skin: ${chosenPreset.displayLabel}")
                if (overrideFace != null) add("Gesicht: ${chosenFace.displayLabel}")
                if (overridePreset == null) add(chosenPreset.displayLabel)
            }.joinToString(" · ")
        } else {
            val statusParts = buildList {
                when (nearestExamDays) {
                    0L -> add("Prüfung heute!")
                    in 1L..3L -> add("Prüfung in $nearestExamDays Tagen")
                }
                if (weather != null) {
                    add("${weather.condition.label}, ${weather.formattedTemperature}")
                }
                when (gradeMood) {
                    GradeMood.GREAT -> add("Top Note!")
                    GradeMood.GOOD -> add("Gute Note")
                    GradeMood.BAD -> add("Kopf hoch!")
                    GradeMood.NONE -> Unit
                }
            }
            statusParts.joinToString(" · ").ifBlank { chosenPreset.displayLabel }
        }

        return DuckAppearanceState(
            preset = chosenPreset,
            face = chosenFace,
            visibleNodes = buildVisibleNodes(chosenPreset, chosenFace),
            ambientAnimation = ambientAnim,
            statusText = statusText
        )
    }
}

object DuckCommandParser {

    fun parse(
        rawInput: String,
        capabilities: AccountCapabilities,
        mensaAvailable: Boolean,
        schoolInfoAvailable: Boolean,
        isStudent: Boolean
    ): DuckCommandResult {
        val text = rawInput.trim().lowercase()
        if (text.isEmpty()) {
            return DuckCommandResult.PlayAnimation(
                animation = DuckAnimation.QUACK,
                replyText = "Quak! Tipp mir einfach, wohin du möchtest."
            )
        }

        // Navigation commands
        return when {
            "abwesen" in text || "fehlzeit" in text || "entschuldig" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Grades.route,
                    openAbsencesTab = true,
                    replyText = "Ich bringe dich zu den Abwesenheiten!"
                )
            "notiz" in text || "erinnerung" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Homework.route,
                    openNotesTab = true,
                    replyText = "Auf zu deinen Notizen!"
                )
            "hausaufgabe" in text || "aufgabe" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Homework.route,
                    replyText = "Hier sind deine Aufgaben!"
                )
            "note" in text || "zensur" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Grades.route,
                    replyText = "Ich zeige dir deine Noten!"
                )
            "stundenplan" in text || "plan" in text || "unterricht" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Timetable.route,
                    replyText = "Los geht's zum Stundenplan!"
                )
            "prüfung" in text || "pruefung" in text || "test" in text || "klausur" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Exams.route,
                    replyText = "Hier sind die anstehenden Prüfungen!"
                )
            "schwarzes brett" in text || "brett" in text || "board" in text -> {
                if (isStudent) {
                    DuckCommandResult.Navigate(
                        route = Screen.Board.route,
                        replyText = "Ich öffne das Schwarze Brett!"
                    )
                } else {
                    DuckCommandResult.Reply("Das Schwarze Brett ist nur für Schüler-Konten verfügbar.")
                }
            }
            "mensa" in text || "essen" in text || "speiseplan" in text -> {
                if (mensaAvailable) {
                    DuckCommandResult.Navigate(
                        route = Screen.Mensa.route,
                        replyText = "Guten Appetit! Auf zur Mensa!"
                    )
                } else {
                    DuckCommandResult.Reply("Für deine Schule ist aktuell kein Mensaplan hinterlegt.")
                }
            }
            "klassenbuch" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.ClassReg.route,
                    replyText = "Ich öffne das Klassenbuch!"
                )
            "nachricht" in text || "postfach" in text || "mail" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Messages.route,
                    replyText = "Ab ins Nachrichten-Postfach!"
                )
            "schulinformation" in text || "schule" in text && "info" in text -> {
                if (schoolInfoAvailable) {
                    DuckCommandResult.Navigate(
                        route = Screen.SchoolInfo.route,
                        replyText = "Hier sind die Schulinformationen!"
                    )
                } else {
                    DuckCommandResult.Reply("Schulinformationen sind für diese Schule nicht verfügbar.")
                }
            }
            "einstellung" in text || "personalisierung" in text || "settings" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Settings.route,
                    replyText = "Ab zu den Einstellungen!"
                )
            "start" in text || "home" in text || "übersicht" in text ->
                DuckCommandResult.Navigate(
                    route = Screen.Dashboard.route,
                    replyText = "Zurück zur Startseite!"
                )

            // Playful animations
            "tanz" in text || "dance" in text ->
                DuckCommandResult.PlayAnimation(DuckAnimation.DANCE, "Los geht die Enten-Party!")
            "wink" in text || "hallo" in text || "hi" in text ->
                DuckCommandResult.PlayAnimation(DuckAnimation.WAVE, "Hallo! Schön, dass du da bist!")
            "spring" in text || "hüpf" in text || "jump" in text ->
                DuckCommandResult.PlayAnimation(DuckAnimation.JUMP, "Hopp!")
            "dreh" in text || "spin" in text ->
                DuckCommandResult.PlayAnimation(DuckAnimation.SPIN, "Huiii!")
            "quak" in text ->
                DuckCommandResult.PlayAnimation(DuckAnimation.QUACK, "Quak quak!")
            "flatter" in text || "flieg" in text || "flap" in text ->
                DuckCommandResult.PlayAnimation(DuckAnimation.FLAP, "Flatter flatter!")

            // Preset switches
            "lernen" in text || "lern" in text ->
                DuckCommandResult.SwitchPreset(DuckPreset.LERNEN, "Lernmodus an: Brille, Kopfhörer & Buch!")
            "regen" in text || "schirm" in text ->
                DuckCommandResult.SwitchPreset(DuckPreset.REGEN, "Regenjacke und Schirm sind bereit!")
            "sonne" in text || "sommer" in text || "eis" in text ->
                DuckCommandResult.SwitchPreset(DuckPreset.SONNIG, "Sonnenbrille auf und Eis in der Hand!")
            "schnee" in text || "kalt" in text || "winter" in text ->
                DuckCommandResult.SwitchPreset(DuckPreset.KALT_SCHNEE, "Mütze & Schal eingepackt!")
            "party" in text || "feier" in text ->
                DuckCommandResult.SwitchPreset(DuckPreset.PARTY, "Partyhut auf!")
            "müde" in text || "schlaf" in text ->
                DuckCommandResult.SwitchPreset(DuckPreset.MUEDE, "Gute Nacht ... Zzz")
            "auto" in text || "normal" in text || "zurück" in text ->
                DuckCommandResult.Reply("Sag z. B. „Bring mich zu den Abwesenheiten“, „Noten“, „tanz“ oder „Party“.")

            else -> DuckCommandResult.PlayAnimation(
                DuckAnimation.QUACK,
                "Quak? Probier z. B. „Abwesenheiten“, „Noten“, „Stundenplan“ oder „tanz“."
            )
        }
    }
}
