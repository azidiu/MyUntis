package com.myuntis.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.notifications.AppForeground
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.data.repository.WeatherRepository
import com.myuntis.app.domain.model.PersonalizationSettings
import com.myuntis.app.domain.model.SeasonThemeResolver
import com.myuntis.app.ui.components.PersonalizationBackdrop
import com.myuntis.app.ui.navigation.AppNavGraph
import com.myuntis.app.ui.theme.MyUntisTheme
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalDate
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var dataStore: DataStoreManager

    @Inject
    lateinit var weatherRepository: WeatherRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val isDarkMode by dataStore.isDarkMode.collectAsState(initial = false)
            val personalization by dataStore.personalizationSettings.collectAsState(
                initial = PersonalizationSettings()
            )
            val weatherState by weatherRepository.weatherState.collectAsState()

            val activeWeather = if (personalization.weatherEnabled) weatherState.snapshot else null
            val today = LocalDate.now()
            val activeSeason = remember(personalization.seasonEnabled, today) {
                if (personalization.seasonEnabled) SeasonThemeResolver.resolve(today) else null
            }

            MyUntisTheme(
                darkTheme = isDarkMode,
                weatherCondition = activeWeather?.condition,
                weatherIsDay = activeWeather?.isDay ?: true,
                seasonTheme = activeSeason
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AppNavGraph()
                        PersonalizationBackdrop(
                            weatherCondition = activeWeather?.condition,
                            weatherIsDay = activeWeather?.isDay ?: true,
                            seasonTheme = activeSeason,
                            isDarkTheme = isDarkMode
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart();
        AppForeground.isForeground = true
    }

    override fun onStop()  {
        super.onStop();
        AppForeground.isForeground = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(NavRequests.EXTRA_ROUTE)?.let {
            NavRequests.request(it)
            intent.removeExtra(NavRequests.EXTRA_ROUTE)
        }
    }
}