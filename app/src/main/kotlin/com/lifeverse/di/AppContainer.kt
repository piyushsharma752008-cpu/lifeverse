package com.lifeverse.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.lifeverse.core.countries.DefaultCountryRepository
import com.lifeverse.core.countries.DefaultExamCatalog
import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.countries.DefaultProfessionCatalog
import com.lifeverse.core.database.SqliteSaveRepository
import com.lifeverse.core.engine.SimulationEngine
import com.lifeverse.core.events.DefaultEventRepository
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.EventRepository
import com.lifeverse.core.model.ExamCatalog
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.ProfessionCatalog
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.ui.LifeverseViewModel
import com.lifeverse.update.AppUpdateManager
import java.io.File

/**
 * Manual dependency injection container holding core repositories, simulation engine,
 * catalogs, and UI preference stores for LIFEVERSE.
 */
class AppContainer(context: Context) {
  private val appContext = context.applicationContext

  val countryRepository: CountryRepository = DefaultCountryRepository()
  val eventRepository: EventRepository = DefaultEventRepository()
  val examCatalog: ExamCatalog = DefaultExamCatalog()
  val professionCatalog: ProfessionCatalog = DefaultProfessionCatalog()
  val politicalEconomyCatalog: PoliticalEconomyCatalog = DefaultPoliticalEconomyCatalog()
  val saveRepository: SaveRepository = SqliteSaveRepository(
    databaseDirectory = File(appContext.filesDir, "lifeverse_saves").absolutePath,
    driverFactory = { AndroidSQLiteDriver() },
  )
  val simulationEngine: SimulationEngine = SimulationEngine(
    countryRepository,
    eventRepository,
    saveRepository,
    examCatalog,
    professionCatalog,
    politicalEconomyCatalog,
  )
  val themePrefs: ThemePreferenceStore = ThemePrefs(appContext)
  val appUpdateManager: AppUpdateManager = AppUpdateManager(appContext)

  fun viewModelFactory(): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      if (modelClass.isAssignableFrom(LifeverseViewModel::class.java)) {
        return LifeverseViewModel(
          countryRepository = countryRepository,
          saveRepository = saveRepository,
          simulationEngine = simulationEngine,
          themePrefs = themePrefs,
          examCatalog = examCatalog,
          professionCatalog = professionCatalog,
          appUpdateManager = appUpdateManager,
        ) as T
      }
      throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
  }
}
