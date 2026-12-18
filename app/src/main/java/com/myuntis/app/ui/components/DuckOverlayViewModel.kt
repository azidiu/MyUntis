package com.myuntis.app.ui.components

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.data.repository.AccountCapabilitiesRepository
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.DuckModelSource
import com.myuntis.app.data.repository.DuckModelStorage
import com.myuntis.app.data.repository.MensaRepository
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.data.repository.WeatherRepository
import com.myuntis.app.domain.model.DuckAnimation
import com.myuntis.app.domain.model.DuckAppearanceState
import com.myuntis.app.domain.model.DuckCommandParser
import com.myuntis.app.domain.model.DuckCommandResult
import com.myuntis.app.domain.model.DuckFace
import com.myuntis.app.domain.model.DuckPersonaEngine
import com.myuntis.app.domain.model.DuckPreset
import com.myuntis.app.domain.model.Exam
import com.myuntis.app.domain.model.SubjectWithGrades
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private data class DuckCapabilityFlags(
    val mensaAvailable: Boolean = false,
    val schoolInfoAvailable: Boolean = false,
    val isStudent: Boolean = false
)

@HiltViewModel
class DuckOverlayViewModel @Inject constructor(
    private val capabilitiesRepository: AccountCapabilitiesRepository,
    private val dataStore: DataStoreManager,
    mensaRepository: MensaRepository,
    schoolInfoRepository: SchoolInfoRepository,
    weatherRepository: WeatherRepository,
    cache: DataCache,
    val duckModelStorage: DuckModelStorage
) : ViewModel() {

    val duckEnabled: StateFlow<Boolean> = dataStore.personalizationSettings
        .map { it.duckEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val selectedSkinOverride: StateFlow<DuckPreset?> = dataStore.personalizationSettings
        .map { DuckPreset.fromStoredName(it.duckSkinOverride) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val selectedFaceOverride: StateFlow<DuckFace?> = dataStore.personalizationSettings
        .map { DuckFace.fromStoredName(it.duckFaceOverride) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val duckModelSource: StateFlow<DuckModelSource> = duckModelStorage.modelSource

    private val capabilityFlags: StateFlow<DuckCapabilityFlags> = combine(
        mensaRepository.supportedFlow,
        schoolInfoRepository.supportedFlow,
        dataStore.userProfile
    ) { mensa, schoolInfo, profile ->
        DuckCapabilityFlags(
            mensaAvailable = mensa,
            schoolInfoAvailable = schoolInfo,
            isStudent = profile.personType == 5
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DuckCapabilityFlags())

    val duckAppearance: StateFlow<DuckAppearanceState> = combine(
        weatherRepository.weatherState,
        cache.flow<List<Exam>>(CacheKeys.EXAMS),
        cache.flow<List<SubjectWithGrades>>(CacheKeys.grades(null)),
        selectedSkinOverride,
        selectedFaceOverride
    ) { weatherUi, cachedExams, cachedGrades, skinOverride, faceOverride ->
        DuckPersonaEngine.resolve(
            weather = weatherUi.snapshot,
            exams = cachedExams.orEmpty(),
            grades = cachedGrades.orEmpty(),
            overridePreset = skinOverride,
            overrideFace = faceOverride
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        DuckPersonaEngine.resolve(weather = null, exams = emptyList(), grades = emptyList())
    )

    private val _duckBubbleOpen = MutableStateFlow(false)
    val duckBubbleOpen: StateFlow<Boolean> = _duckBubbleOpen.asStateFlow()

    private val _duckReplyText = MutableStateFlow<String?>(null)
    val duckReplyText: StateFlow<String?> = _duckReplyText.asStateFlow()

    private val _duckOneShotAnimation = MutableStateFlow<DuckAnimation?>(null)
    val duckOneShotAnimation: StateFlow<DuckAnimation?> = _duckOneShotAnimation.asStateFlow()

    private val _duckPreviewLoopAnimation = MutableStateFlow<DuckAnimation?>(null)
    val duckPreviewLoopAnimation: StateFlow<DuckAnimation?> = _duckPreviewLoopAnimation.asStateFlow()

    private val _duckOneShotNonce = MutableStateFlow(0)
    val duckOneShotNonce: StateFlow<Int> = _duckOneShotNonce.asStateFlow()

    private var tapCycleIndex = 0

    fun onTapDuck() {
        val reactions = DuckAnimation.TAP_REACTIONS
        _duckOneShotAnimation.value = reactions[tapCycleIndex % reactions.size]
        tapCycleIndex++
        _duckOneShotNonce.value++
        val opening = !_duckBubbleOpen.value
        _duckBubbleOpen.value = opening
        if (opening && _duckReplyText.value.isNullOrBlank()) {
            _duckReplyText.value = "Quak! Frag mich etwas oder teste Skins & Gesichter."
        }
    }

    fun closeDuckBubble() {
        _duckBubbleOpen.value = false
    }

    fun onDuckOneShotFinished() {
        _duckOneShotAnimation.value = null
    }

    fun selectSkinOverride(preset: DuckPreset?) {
        _duckPreviewLoopAnimation.value = null
        viewModelScope.launch {
            dataStore.setDuckSkinOverride(preset?.name)
        }
    }

    fun selectFaceOverride(face: DuckFace?) {
        viewModelScope.launch {
            dataStore.setDuckFaceOverride(face?.name)
        }
    }

    fun selectTestAnimation(animation: DuckAnimation?) {
        if (animation == null) {
            _duckPreviewLoopAnimation.value = null
            _duckOneShotAnimation.value = null
            return
        }
        if (animation.isLoop) {
            _duckOneShotAnimation.value = null
            _duckPreviewLoopAnimation.value = animation
            _duckOneShotNonce.value++
        } else {
            _duckPreviewLoopAnimation.value = null
            _duckOneShotAnimation.value = animation
            _duckOneShotNonce.value++
        }
    }

    fun submitDuckCommand(rawInput: String, onNavigate: (String) -> Unit) {
        val trimmed = rawInput.trim()
        if (trimmed.lowercase().let { "auto" in it || "normal" in it || "zurück" in it }) {
            viewModelScope.launch {
                dataStore.setDuckSkinOverride(null)
                dataStore.setDuckFaceOverride(null)
            }
            _duckPreviewLoopAnimation.value = null
        }
        val flags = capabilityFlags.value
        val result = DuckCommandParser.parse(
            rawInput = trimmed,
            capabilities = capabilitiesRepository.capabilities.value,
            mensaAvailable = flags.mensaAvailable,
            schoolInfoAvailable = flags.schoolInfoAvailable,
            isStudent = flags.isStudent
        )
        when (result) {
            is DuckCommandResult.Navigate -> {
                if (result.openAbsencesTab) NavRequests.requestAbsencesTab()
                if (result.openNotesTab) NavRequests.requestNotesTab()
                _duckReplyText.value = result.replyText
                _duckBubbleOpen.value = false
                _duckOneShotAnimation.value = DuckAnimation.WAVE
                _duckOneShotNonce.value++
                onNavigate(result.route)
            }
            is DuckCommandResult.PlayAnimation -> {
                selectTestAnimation(result.animation)
                _duckReplyText.value = result.replyText
            }
            is DuckCommandResult.SwitchPreset -> {
                viewModelScope.launch {
                    dataStore.setDuckSkinOverride(result.preset.name)
                }
                _duckPreviewLoopAnimation.value = null
                _duckOneShotAnimation.value = DuckAnimation.SPIN
                _duckOneShotNonce.value++
                _duckReplyText.value = result.replyText
            }
            is DuckCommandResult.Reply -> {
                _duckOneShotAnimation.value = DuckAnimation.QUACK
                _duckOneShotNonce.value++
                _duckReplyText.value = result.replyText
            }
        }
    }
}
