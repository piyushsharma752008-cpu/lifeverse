package com.lifeverse.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lifeverse.core.countries.DefaultExamCatalog
import com.lifeverse.core.countries.DefaultProfessionCatalog
import com.lifeverse.core.engine.CampaignActionType
import com.lifeverse.core.engine.CivicPoliticalAction
import com.lifeverse.core.engine.EducationProgramOption
import com.lifeverse.core.engine.EngineActionResult
import com.lifeverse.core.engine.ExamAttemptResult
import com.lifeverse.core.engine.LocalizedPropertyListing
import com.lifeverse.core.engine.NpcInteractionType
import com.lifeverse.core.engine.ProfessionEligibility
import com.lifeverse.core.engine.RelocationEligibility
import com.lifeverse.core.engine.SimulationEngine
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.ExamCatalog
import com.lifeverse.core.model.ExamDefinition
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.InvestmentOption
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.ProfessionCatalog
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.di.ThemeMode
import com.lifeverse.di.ThemePreferenceStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.random.Random

/** Bottom navigation tabs in the active portrait game shell. */
enum class MainTab(val label: String) {
  LIFE("Life"),
  PROFILE("Profile"),
  CAREER("Career"),
  POLITICS("Politics"),
  MORE("More"),
}

/** Internal segmented sub-tabs inside the Career tab. */
enum class CareerSubTab(val label: String) {
  JOBS("Current & Jobs"),
  EDUCATION("Education"),
  EXAMS("Exams & Visas"),
}

/** Sub-screens accessible from the More hub. */
@Serializable
enum class MoreSubScreen(val title: String, val subtitle: String, val emoji: String) {
  FINANCE("Finance", "Accounts, loans & tax brackets", "\uD83D\uDCB0"),
  BUSINESS("Business", "Companies, P&L, funding & exits", "\uD83C\uDFE2"),
  FAMILY_TREE("Family Tree", "Generations, kin & interactions", "\uD83C\uDF33"),
  RELATIONSHIPS("Relationships", "Bonds, NPC goals & romance", "\u2764\uFE0F"),
  PROPERTIES("Properties", "Real estate market, rentals & sales", "\uD83C\uDFE0"),
  WORLD_MAP("World Map", "4 nations, macro cycles & diplomacy", "\uD83C\uDF0D"),
  NEWS("News", "World & national headlines", "\uD83D\uDCF0"),
  SOCIAL_MEDIA("Social Media", "Public feed, reactions & posts", "\uD83D\uDCF1"),
  ACHIEVEMENTS("Achievements", "Unlocked & upcoming milestones", "\uD83C\uDFC6"),
  SETTINGS("Settings", "Theme, backups, integrity & seed", "\u2699\uFE0F"),
}

/** Trait index identifiers for editing the 9 personality sliders cleanly. */
enum class TraitKind(val label: String, val description: String) {
  AMBITION("Ambition", "Drive for career growth, status, and power."),
  INTELLIGENCE("Intelligence", "Academic sharpness, problem solving, and strategy."),
  CREATIVITY("Creativity", "Originality in arts, ventures, and problem framing."),
  DISCIPLINE("Discipline", "Consistency, follow-through, and study habits."),
  CHARISMA("Charisma", "Persuasion, stage presence, and public appeal."),
  EMPATHY("Empathy", "Emotional depth, kindness, and civic care."),
  SOCIABILITY("Sociability", "Ease with networking, friendships, and crowds."),
  RISK_TOLERANCE("Risk Tolerance", "Appetite for bold leaps and high-stakes bets."),
  PATIENCE("Patience", "Long-term composure and emotional steadiness."),
}

/** Official exam score report wrapper combining the catalog definition and engine attempt output. */
data class ExamResultModalState(
  val exam: ExamDefinition,
  val attemptResult: ExamAttemptResult,
)

/** Top-level screen state rendered by the LIFEVERSE shell. */
sealed interface LifeverseScreen {
  data class SaveSlots(
    val slots: List<SaveSlotSummary> = emptyList(),
    val countries: List<CountryConfig> = emptyList(),
  ) : LifeverseScreen

  data class CharacterCreator(
    val countries: List<CountryConfig>,
    val slotName: String,
    val fullName: String,
    val gender: Gender,
    val countryId: String,
    val cityId: String,
    val birthYear: Int,
    val birthMonth: Int,
    val birthDay: Int,
    val familyBackgroundLabel: String,
    val economicTier: BackgroundTier,
    val traits: PersonalityTraits,
    val scenario: StartingScenario,
    val difficulty: Difficulty,
    val seedText: String,
  ) : LifeverseScreen {
    val selectedCountry: CountryConfig?
      get() = countries.firstOrNull { it.id == countryId } ?: countries.firstOrNull()
  }

  data class ActiveGame(
    val snapshot: GameSnapshot,
    val availableActivities: List<ActivityDefinition> = emptyList(),
    val educationPrograms: List<EducationProgramOption> = emptyList(),
    val availableExams: List<ExamDefinition> = emptyList(),
    val allCatalogExams: List<ExamDefinition> = emptyList(),
    val professionEligibilities: List<ProfessionEligibility> = emptyList(),
    val relocationOptions: List<RelocationEligibility> = emptyList(),
    val propertyListings: List<LocalizedPropertyListing> = emptyList(),
    val investmentOptions: List<InvestmentOption> = emptyList(),
    val selectedTab: MainTab = MainTab.LIFE,
  ) : LifeverseScreen
}

/** Unified UI state for save management, character creation, and active life simulation. */
data class LifeverseUiState(
  val screen: LifeverseScreen = LifeverseScreen.SaveSlots(),
  val countries: List<CountryConfig> = emptyList(),
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val statusMessage: String? = null,
  val eventPage: Int = 0,
  val hasMoreEvents: Boolean = false,
  val loadedEvents: List<LifeEventRecord> = emptyList(),
  val selectedEventForInspection: LifeEventRecord? = null,
  val showActivitiesSheet: Boolean = false,
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val activeMoreSubScreen: MoreSubScreen? = null,
  val selectedCareerTab: CareerSubTab = CareerSubTab.JOBS,
  val activeExamQuiz: ExamDefinition? = null,
  val lastExamResult: ExamResultModalState? = null,
  val healthReportBanner: DatabaseHealthReport? = null,
)

/**
 * Coordinates simulation execution, SQLite save lifecycle, event pagination,
 * Stage 3 & Stage 5 interactive engines, and UI navigation state for LIFEVERSE.
 */
class LifeverseViewModel(
  private val countryRepository: CountryRepository,
  private val saveRepository: SaveRepository,
  private val simulationEngine: SimulationEngine,
  private val themePrefs: ThemePreferenceStore,
  private val examCatalog: ExamCatalog = DefaultExamCatalog(),
  private val professionCatalog: ProfessionCatalog = DefaultProfessionCatalog(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

  private val initialCountries = safeLoadCountries()

  private val _uiState = MutableStateFlow(
    LifeverseUiState(
      screen = LifeverseScreen.SaveSlots(countries = initialCountries),
      countries = initialCountries,
      themeMode = themePrefs.themeMode.value,
    )
  )
  val uiState: StateFlow<LifeverseUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      themePrefs.themeMode.collect { mode ->
        _uiState.update { it.copy(themeMode = mode) }
      }
    }
    refreshSaveSlots()
  }

  private fun safeLoadCountries(): List<CountryConfig> =
    runCatching { countryRepository.getAllCountries() }.getOrDefault(emptyList())

  /** Reloads all saved life slots from SQLite storage. */
  fun refreshSaveSlots() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val result = withContext(ioDispatcher) {
        runCatching {
          val slots = saveRepository.listSaveSlots()
          val countries = countryRepository.getAllCountries()
          slots to countries
        }
      }
      result.fold(
        onSuccess = { (slots, countries) ->
          _uiState.update { state ->
            val updatedScreen = if (state.screen is LifeverseScreen.SaveSlots) {
              LifeverseScreen.SaveSlots(slots = slots, countries = countries)
            } else {
              state.screen
            }
            state.copy(screen = updatedScreen, countries = countries, isLoading = false)
          }
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = error.message ?: "Unable to read saved lives.",
            )
          }
        },
      )
    }
  }

  /** Transitions from Save Slots (or Death Summary) to the Character Creator. */
  fun openCharacterCreator() {
    val countries = safeLoadCountries()
    val defaultCountry = countries.firstOrNull()
    val defaultGender = Gender.MALE
    val defaultName = defaultCountry?.let { pickRandomName(it, defaultGender) } ?: "Aarav Sharma"
    val defaultCityId = defaultCountry?.allCities()?.firstOrNull()?.id ?: ""
    val defaultFamily = defaultCountry?.familyBackgroundOptions?.firstOrNull() ?: "Nuclear Family"
    val seed = generateFreshSeed()

    _uiState.update { state ->
      state.copy(
        screen = LifeverseScreen.CharacterCreator(
          countries = countries,
          slotName = defaultName,
          fullName = defaultName,
          gender = defaultGender,
          countryId = defaultCountry?.id ?: "IN",
          cityId = defaultCityId,
          birthYear = 2004,
          birthMonth = 6,
          birthDay = 15,
          familyBackgroundLabel = defaultFamily,
          economicTier = BackgroundTier.MIDDLE_CLASS,
          traits = PersonalityTraits(),
          scenario = StartingScenario.CLASSIC,
          difficulty = Difficulty.REALISTIC,
          seedText = seed.toString(),
        ),
        errorMessage = null,
        statusMessage = null,
        healthReportBanner = null,
        activeMoreSubScreen = null,
        selectedCareerTab = CareerSubTab.JOBS,
        activeExamQuiz = null,
        lastExamResult = null,
        showActivitiesSheet = false,
        selectedEventForInspection = null,
      )
    }
  }

  /** Returns to the Save Slots screen and refreshes the slot list. */
  fun backToSaveSlots() {
    val countries = safeLoadCountries()
    _uiState.update {
      it.copy(
        screen = LifeverseScreen.SaveSlots(countries = countries),
        activeMoreSubScreen = null,
        selectedCareerTab = CareerSubTab.JOBS,
        activeExamQuiz = null,
        lastExamResult = null,
        showActivitiesSheet = false,
        selectedEventForInspection = null,
        errorMessage = null,
        statusMessage = null,
      )
    }
    refreshSaveSlots()
  }

  /** Updates fields inside [LifeverseScreen.CharacterCreator]. */
  fun updateCreator(transform: (LifeverseScreen.CharacterCreator) -> LifeverseScreen.CharacterCreator) {
    _uiState.update { state ->
      val current = state.screen as? LifeverseScreen.CharacterCreator ?: return@update state
      state.copy(screen = transform(current), errorMessage = null)
    }
  }

  fun updateCreatorName(name: String) {
    updateCreator { creator ->
      val syncSlot = creator.slotName == creator.fullName || creator.slotName.isBlank()
      creator.copy(
        fullName = name,
        slotName = if (syncSlot) name else creator.slotName,
      )
    }
  }

  fun updateCreatorSlotName(slotName: String) {
    updateCreator { it.copy(slotName = slotName) }
  }

  fun randomizeCreatorName() {
    updateCreator { creator ->
      val country = creator.selectedCountry ?: return@updateCreator creator
      val generated = pickRandomName(country, creator.gender)
      val syncSlot = creator.slotName == creator.fullName || creator.slotName.isBlank()
      creator.copy(
        fullName = generated,
        slotName = if (syncSlot) generated else creator.slotName,
      )
    }
  }

  fun selectCreatorGender(gender: Gender) {
    updateCreator { it.copy(gender = gender) }
  }

  fun selectCreatorCountry(countryId: String) {
    updateCreator { creator ->
      val country = creator.countries.firstOrNull { it.id == countryId } ?: return@updateCreator creator
      val firstCity = country.allCities().firstOrNull()?.id ?: ""
      val firstFamily = country.familyBackgroundOptions.firstOrNull() ?: creator.familyBackgroundLabel
      val generatedName = pickRandomName(country, creator.gender)
      val syncSlot = creator.slotName == creator.fullName || creator.slotName.isBlank()
      creator.copy(
        countryId = country.id,
        cityId = firstCity,
        familyBackgroundLabel = firstFamily,
        fullName = generatedName,
        slotName = if (syncSlot) generatedName else creator.slotName,
      )
    }
  }

  fun selectCreatorCity(cityId: String) {
    updateCreator { it.copy(cityId = cityId) }
  }

  fun updateCreatorBirthDate(year: Int, month: Int, day: Int) {
    val safeYear = year.coerceIn(1940, 2030)
    val safeMonth = month.coerceIn(1, 12)
    val maxDay = SimDate.daysInMonth(safeYear, safeMonth)
    val safeDay = day.coerceIn(1, maxDay)
    updateCreator { it.copy(birthYear = safeYear, birthMonth = safeMonth, birthDay = safeDay) }
  }

  fun updateCreatorTrait(kind: TraitKind, value: Int) {
    val clamped = value.coerceIn(0, 100)
    updateCreator { creator ->
      val t = creator.traits
      val updated = when (kind) {
        TraitKind.AMBITION -> t.copy(ambition = clamped)
        TraitKind.INTELLIGENCE -> t.copy(intelligence = clamped)
        TraitKind.CREATIVITY -> t.copy(creativity = clamped)
        TraitKind.DISCIPLINE -> t.copy(discipline = clamped)
        TraitKind.CHARISMA -> t.copy(charisma = clamped)
        TraitKind.EMPATHY -> t.copy(empathy = clamped)
        TraitKind.SOCIABILITY -> t.copy(sociability = clamped)
        TraitKind.RISK_TOLERANCE -> t.copy(riskTolerance = clamped)
        TraitKind.PATIENCE -> t.copy(patience = clamped)
      }
      creator.copy(traits = updated)
    }
  }

  fun randomizeCreatorTraits() {
    updateCreator { creator ->
      creator.copy(
        traits = PersonalityTraits(
          ambition = Random.nextInt(25, 86),
          intelligence = Random.nextInt(25, 86),
          creativity = Random.nextInt(25, 86),
          discipline = Random.nextInt(25, 86),
          charisma = Random.nextInt(25, 86),
          empathy = Random.nextInt(25, 86),
          sociability = Random.nextInt(25, 86),
          riskTolerance = Random.nextInt(25, 86),
          patience = Random.nextInt(25, 86),
        )
      )
    }
  }

  fun resetCreatorTraitsBalanced() {
    updateCreator { it.copy(traits = PersonalityTraits()) }
  }

  fun randomizeCreatorSeed() {
    updateCreator { it.copy(seedText = generateFreshSeed().toString()) }
  }

  /** Creates a new character via [SimulationEngine] and persists it into SQLite. */
  fun createNewLife() {
    val creator = _uiState.value.screen as? LifeverseScreen.CharacterCreator ?: return
    val trimmedName = creator.fullName.trim()
    if (trimmedName.isEmpty()) {
      _uiState.update { it.copy(errorMessage = "Please enter a character name.") }
      return
    }
    val safeSlotName = creator.slotName.trim().ifEmpty { trimmedName }
    val seed = creator.seedText.trim().toLongOrNull() ?: generateFreshSeed()
    val safeDay = creator.birthDay.coerceIn(1, SimDate.daysInMonth(creator.birthYear, creator.birthMonth))
    val request = CharacterCreationRequest(
      slotName = safeSlotName,
      fullName = trimmedName,
      gender = creator.gender,
      countryId = creator.countryId,
      cityId = creator.cityId,
      birthDate = SimDate(creator.birthYear, creator.birthMonth, safeDay),
      familyBackgroundLabel = creator.familyBackgroundLabel,
      economicTier = creator.economicTier,
      traits = creator.traits.clamped(),
      scenario = creator.scenario,
      difficulty = creator.difficulty,
      seed = seed,
    )
    val slotId = "life_${System.currentTimeMillis()}_${abs(seed % 10_000L)}"

    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
      val result = withContext(ioDispatcher) {
        simulationEngine.createAndPersistNewLife(request, slotId)
          .map { snapshot -> buildActiveGame(snapshot, MainTab.LIFE) }
      }
      result.fold(
        onSuccess = { activeGame ->
          applyNewActiveGame(
            activeGame = activeGame,
            status = "Started a new life as ${activeGame.snapshot.player.fullName}.",
          )
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Failed to create life.")
          }
        },
      )
    }
  }

  /** Verifies integrity and loads an existing save slot into active simulation. */
  fun loadSaveSlot(slotId: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
      val outcome = withContext(ioDispatcher) {
        val health = runCatching { saveRepository.verifyAndRecoverIfNeeded(slotId) }.getOrNull()
        val activeGameResult = saveRepository.loadSnapshot(slotId, countryRepository, EVENT_PAGE_SIZE)
          .map { snapshot -> buildActiveGame(snapshot, MainTab.LIFE) }
        health to activeGameResult
      }
      val (health, activeGameResult) = outcome
      activeGameResult.fold(
        onSuccess = { activeGame ->
          val banner = health?.takeIf { !it.integrityOk || it.recoveredFromBackup }
          applyNewActiveGame(activeGame = activeGame, healthBanner = banner)
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(
              isLoading = false,
              healthReportBanner = health,
              errorMessage = error.message ?: "Could not load save slot.",
            )
          }
        },
      )
    }
  }

  /** Loads the next page of earlier life events into the chronological feed. */
  fun loadMoreEvents() {
    val state = _uiState.value
    val active = state.screen as? LifeverseScreen.ActiveGame ?: return
    if (state.isLoading || !state.hasMoreEvents) return

    val nextPage = state.loadedEvents.size / EVENT_PAGE_SIZE
    val slotId = active.snapshot.world.saveSlotId

    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val pageResult = withContext(ioDispatcher) {
        saveRepository.loadEventsPage(slotId, nextPage, EVENT_PAGE_SIZE)
      }
      pageResult.fold(
        onSuccess = { page ->
          _uiState.update { current ->
            val merged = (current.loadedEvents + page.items)
              .distinctBy { it.sequenceNo }
              .sortedByDescending { it.sequenceNo }
            current.copy(
              isLoading = false,
              eventPage = page.page,
              hasMoreEvents = page.hasMore && merged.size < page.totalCount,
              loadedEvents = merged,
            )
          }
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Unable to load earlier events.")
          }
        },
      )
    }
  }

  /** Advances the character's life by 1 year and persists changes. */
  fun ageUp() {
    val active = _uiState.value.screen as? LifeverseScreen.ActiveGame ?: return
    if (!active.snapshot.player.isAlive || _uiState.value.isLoading) return

    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
      val currentTab = active.selectedTab
      val result = withContext(ioDispatcher) {
        simulationEngine.ageUpAndPersist(active.snapshot)
          .map { ageUpResult -> buildActiveGame(ageUpResult.snapshot, currentTab) }
      }
      result.fold(
        onSuccess = { activeGame -> applyUpdatedActiveGame(activeGame) },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Failed to advance year.")
          }
        },
      )
    }
  }

  /** Resolves the currently pending life event choice and persists the outcome. */
  fun chooseEventOption(choiceId: String) {
    val active = _uiState.value.screen as? LifeverseScreen.ActiveGame ?: return
    if (_uiState.value.isLoading) return

    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val currentTab = active.selectedTab
      val result = withContext(ioDispatcher) {
        simulationEngine.resolveEventAndPersist(active.snapshot, choiceId)
          .map { resolved ->
            val delta = resolved.loggedEvent.deltaSummary
            val status = if (delta.isNotBlank()) "${resolved.loggedEvent.title}: $delta" else resolved.loggedEvent.title
            status to buildActiveGame(resolved.snapshot, currentTab)
          }
      }
      result.fold(
        onSuccess = { (status, activeGame) -> applyUpdatedActiveGame(activeGame, status = status) },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Failed to resolve event.")
          }
        },
      )
    }
  }

  /** Executes an available activity and refreshes the snapshot and activity catalog. */
  fun performActivity(activity: ActivityDefinition) {
    val active = _uiState.value.screen as? LifeverseScreen.ActiveGame ?: return
    if (!active.snapshot.player.isAlive || _uiState.value.isLoading) return

    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, showActivitiesSheet = false) }
      val currentTab = active.selectedTab
      val result = withContext(ioDispatcher) {
        simulationEngine.performActivityAndPersist(active.snapshot, activity)
          .map { activityResult ->
            val message = activityResult.feedbackMessage.ifBlank { "Completed ${activity.title}." }
            message to buildActiveGame(activityResult.snapshot, currentTab)
          }
      }
      result.fold(
        onSuccess = { (message, activeGame) -> applyUpdatedActiveGame(activeGame, status = message) },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Unable to perform activity.")
          }
        },
      )
    }
  }

  // ── Stage 3: Education, Exams, Relocation & Career Commands ─────────────────

  /** Enrolls the player in an eligible vocational, university, or postgraduate program. */
  fun enrollInEducation(programId: String) =
    runEngineAction("Unable to enroll in education program.") {
      simulationEngine.enrollInEducation(it, programId)
    }

  /** Increases exam readiness via self-study or paid coaching. */
  fun studyForExam(examId: String, coaching: Boolean = false) =
    runEngineAction("Study session could not be completed.") {
      simulationEngine.studyForExam(it, examId, coaching)
    }

  /** Opens the interactive quiz modal for [exam]. */
  fun openExamQuiz(exam: ExamDefinition) {
    _uiState.update { it.copy(activeExamQuiz = exam, errorMessage = null) }
  }

  /** Dismisses the interactive exam quiz modal without submitting. */
  fun dismissExamQuiz() {
    _uiState.update { it.copy(activeExamQuiz = null) }
  }

  /** Dismisses the official exam score percentile report dialog. */
  fun dismissExamResult() {
    _uiState.update { it.copy(lastExamResult = null) }
  }

  /** Submits an official exam attempt (interactive quiz or auto-scored sitting). */
  fun submitExamAttempt(
    exam: ExamDefinition,
    quizCorrectCount: Int? = null,
    quizTotalCount: Int? = null,
  ) {
    val active = _uiState.value.screen as? LifeverseScreen.ActiveGame ?: return
    if (!active.snapshot.player.isAlive || _uiState.value.isLoading) return

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isLoading = true,
          errorMessage = null,
          statusMessage = null,
          activeExamQuiz = null,
        )
      }
      val currentTab = active.selectedTab
      val result = withContext(ioDispatcher) {
        simulationEngine.takeExam(active.snapshot, exam.id, quizCorrectCount, quizTotalCount)
          .map { attempt -> attempt to buildActiveGame(attempt.snapshot, currentTab) }
      }
      result.fold(
        onSuccess = { (attempt, activeGame) ->
          val sortedEvents = attempt.snapshot.recentEvents.sortedByDescending { it.sequenceNo }
          _uiState.update { state ->
            state.copy(
              screen = activeGame,
              isLoading = false,
              statusMessage = attempt.feedbackMessage.ifBlank { null },
              lastExamResult = ExamResultModalState(exam = exam, attemptResult = attempt),
              eventPage = 0,
              hasMoreEvents = sortedEvents.size < attempt.snapshot.totalEventCount,
              loadedEvents = sortedEvents,
            )
          }
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Exam sitting failed.")
          }
        },
      )
    }
  }

  /** Relocates the player and eligible practice/career to [targetCountryId] / [targetCityId]. */
  fun relocateToCountry(targetCountryId: String, targetCityId: String) =
    runEngineAction("Relocation could not be completed.") {
      simulationEngine.relocateToCountry(it, targetCountryId, targetCityId)
    }

  /** Applies for an eligible profession from the 36+ career board. */
  fun applyForProfession(professionId: String) =
    runEngineAction("Job application was unsuccessful.") {
      simulationEngine.applyForProfession(it, professionId)
    }

  /** Works extra hours to improve job performance and career standing. */
  fun workHarder() =
    runEngineAction("Unable to work harder right now.") {
      simulationEngine.workHarder(it)
    }

  /** Requests a salary raise or promotion from the current employer. */
  fun requestRaiseOrPromotion() =
    runEngineAction("Raise or promotion request declined.") {
      simulationEngine.requestRaiseOrPromotion(it)
    }

  /** Transitions a freelance-capable profession into independent practice. */
  fun switchToFreelance() =
    runEngineAction("Unable to switch to freelance mode.") {
      simulationEngine.switchToFreelance(it)
    }

  /** Resigns from the player's current job. */
  fun resignFromJob() =
    runEngineAction("Unable to resign from current position.") {
      simulationEngine.resignFromJob(it)
    }

  /** Retires from active employment with pension benefits. */
  fun retireFromCareer() =
    runEngineAction("Unable to retire at this time.") {
      simulationEngine.retireFromCareer(it)
    }

  // ── Stage 5: Business, Finance, Real Estate, NPCs & Social Commands ───────

  /** Founds a new business venture in the selected [BusinessSector]. */
  fun foundBusiness(name: String, sector: BusinessSector, initialCapital: Long) =
    runEngineAction("Unable to launch venture.") {
      simulationEngine.foundBusiness(it, name, sector, initialCapital)
    }

  fun hireBusinessStaff(businessId: Long, count: Int) =
    runEngineAction("Unable to hire staff.") {
      simulationEngine.hireBusinessStaff(it, businessId, count)
    }

  fun layoffBusinessStaff(businessId: Long, count: Int) =
    runEngineAction("Unable to lay off staff.") {
      simulationEngine.layoffBusinessStaff(it, businessId, count)
    }

  fun openBusinessBranch(businessId: Long) =
    runEngineAction("Unable to open new branch.") {
      simulationEngine.openBusinessBranch(it, businessId)
    }

  fun takeBusinessLoan(businessId: Long, amount: Long) =
    runEngineAction("Business credit application declined.") {
      simulationEngine.takeBusinessLoan(it, businessId, amount)
    }

  fun repayBusinessDebt(businessId: Long, amount: Long) =
    runEngineAction("Unable to repay corporate debt.") {
      simulationEngine.repayBusinessDebt(it, businessId, amount)
    }

  fun issueBusinessShares(businessId: Long, equityDilutionPct: Double) =
    runEngineAction("Unable to issue shares.") {
      simulationEngine.issueBusinessShares(it, businessId, equityDilutionPct)
    }

  fun acceptBuyoutOffer(businessId: Long) =
    runEngineAction("Unable to complete M&A buyout.") {
      simulationEngine.acceptBuyoutOffer(it, businessId)
    }

  fun sellOrCloseBusiness(businessId: Long) =
    runEngineAction("Unable to sell or close business.") {
      simulationEngine.sellOrCloseBusiness(it, businessId)
    }

  fun interactWithNpc(relationshipId: Long, interactionType: NpcInteractionType) =
    runEngineAction("Interaction could not be completed.") {
      simulationEngine.interactWithNpc(it, relationshipId, interactionType)
    }

  fun meetNewPerson(relationType: RelationshipType) =
    runEngineAction("Could not introduce someone new.") {
      simulationEngine.meetNewPerson(it, relationType)
    }

  fun openOrDepositAccount(optionId: String, amount: Long) =
    runEngineAction("Account deposit failed.") {
      simulationEngine.openOrDepositAccount(it, optionId, amount)
    }

  fun withdrawFromAccount(accountId: Long, amount: Long) =
    runEngineAction("Account withdrawal failed.") {
      simulationEngine.withdrawFromAccount(it, accountId, amount)
    }

  fun takePersonalLoan(loanType: String, amount: Long, termMonths: Int) =
    runEngineAction("Personal loan declined.") {
      simulationEngine.takePersonalLoan(it, loanType, amount, termMonths)
    }

  fun repayLoan(loanId: Long, amount: Long) =
    runEngineAction("Loan repayment failed.") {
      simulationEngine.repayLoan(it, loanId, amount)
    }

  fun buyProperty(templateId: String, useMortgage: Boolean) =
    runEngineAction("Property purchase failed.") {
      simulationEngine.buyProperty(it, templateId, useMortgage)
    }

  fun togglePropertyRental(propertyId: Long) =
    runEngineAction("Unable to update rental status.") {
      simulationEngine.togglePropertyRental(it, propertyId)
    }

  fun renovateProperty(propertyId: Long) =
    runEngineAction("Property renovation failed.") {
      simulationEngine.renovateProperty(it, propertyId)
    }

  fun sellProperty(propertyId: Long) =
    runEngineAction("Property sale failed.") {
      simulationEngine.sellProperty(it, propertyId)
    }

  fun publishSocialPost(content: String) =
    runEngineAction("Unable to publish social post.") {
      simulationEngine.publishSocialPost(it, content)
    }

  // ── Stage 4: Politics, Compensation, Treasury, SOEs & Industrial Policy ───

  fun setPrivateBusinessWage(businessId: Long, newAnnualWagePerEmployee: Long) =
    runEngineAction("Unable to update employee wage.") {
      simulationEngine.setPrivateBusinessWage(it, businessId, newAnnualWagePerEmployee)
    }

  fun joinPoliticalParty(partyId: String) =
    runEngineAction("Unable to join political party.") {
      simulationEngine.joinPoliticalParty(it, partyId)
    }

  fun leavePoliticalParty() =
    runEngineAction("Unable to leave political party.") {
      simulationEngine.leavePoliticalParty(it)
    }

  fun performCivicPoliticalAction(action: CivicPoliticalAction, donationAmount: Long = 0L) =
    runEngineAction("Unable to complete civic action.") {
      simulationEngine.performCivicPoliticalAction(it, action, donationAmount)
    }

  fun startElectionCampaign(officeId: String, slogan: String, campaignBudget: Long) =
    runEngineAction("Unable to launch election campaign.") {
      simulationEngine.startElectionCampaign(it, officeId, slogan, campaignBudget)
    }

  fun runCampaignActivity(action: CampaignActionType) =
    runEngineAction("Unable to run campaign activity.") {
      simulationEngine.runCampaignActivity(it, action)
    }

  fun resolvePlayerElection() =
    runEngineAction("Unable to resolve election.") {
      simulationEngine.resolvePlayerElection(it)
    }

  fun seekExecutiveAppointment(officeId: String) =
    runEngineAction("Unable to process executive appointment.") {
      simulationEngine.seekExecutiveAppointment(it, officeId)
    }

  fun stepDownFromOffice() =
    runEngineAction("Unable to step down from office.") {
      simulationEngine.stepDownFromOffice(it)
    }

  fun proposeAndVoteBill(
    title: String,
    category: String,
    fiscalImpact: Long,
    approvalImpact: Int,
    summary: String,
  ) = runEngineAction("Unable to table bill in legislature.") {
    simulationEngine.proposeAndVoteBill(it, title, category, fiscalImpact, approvalImpact, summary)
  }

  fun proposeSalaryAdjustment(
    category: PublicServiceCategory,
    adjustmentPct: Double,
    regionalMultiplier: Double,
  ) = runEngineAction("Unable to submit compensation adjustment.") {
    simulationEngine.proposeSalaryAdjustment(it, category, adjustmentPct, regionalMultiplier)
  }

  fun updatePensionPolicy(
    replacementRatePct: Double,
    employerContribPct: Double,
    eligibilityAge: Int,
  ) = runEngineAction("Unable to update pension policy.") {
    simulationEngine.updatePensionPolicy(it, replacementRatePct, employerContribPct, eligibilityAge)
  }

  fun enactMinimumWagePolicy(
    policyId: String?,
    regionId: String?,
    sector: String?,
    newMonthlyWage: Long,
    overtimeMultiplier: Double,
    maxWeeklyHours: Int,
    employerContributionPct: Double,
    mandatoryPensionPct: Double,
    paidLeaveDays: Int,
  ) = runEngineAction("Unable to update minimum wage policy.") {
    simulationEngine.enactMinimumWagePolicy(
      snapshot = it,
      policyId = policyId,
      regionId = regionId,
      sector = sector,
      newMonthlyWage = newMonthlyWage,
      overtimeMultiplier = overtimeMultiplier,
      maxWeeklyHours = maxWeeklyHours,
      employerContributionPct = employerContributionPct,
      mandatoryPensionPct = mandatoryPensionPct,
      paidLeaveDays = paidLeaveDays,
    )
  }

  fun allocateDepartmentBudget(department: BudgetDepartment, newAllocatedAmount: Long) =
    runEngineAction("Unable to allocate department budget.") {
      simulationEngine.allocateDepartmentBudget(it, department, newAllocatedAmount)
    }

  fun approveAnnualBudget() =
    runEngineAction("Unable to approve national budget.") {
      simulationEngine.approveAnnualBudget(it)
    }

  fun issueGovernmentDebt(amount: Long, purpose: String) =
    runEngineAction("Unable to issue government bonds.") {
      simulationEngine.issueGovernmentDebt(it, amount, purpose)
    }

  fun repayGovernmentDebt(amount: Long) =
    runEngineAction("Unable to repay public debt.") {
      simulationEngine.repayGovernmentDebt(it, amount)
    }

  fun establishPublicEnterprise(
    name: String,
    sector: PublicEnterpriseSector,
    ownershipStructure: PublicOwnershipStructure,
    initialCapital: Long,
    strategicMandate: String,
  ) = runEngineAction("Unable to establish state-owned enterprise.") {
    simulationEngine.establishPublicEnterprise(it, name, sector, ownershipStructure, initialCapital, strategicMandate)
  }

  fun appointEnterpriseDirector(enterpriseId: Long, directorName: String, competenceScore: Int) =
    runEngineAction("Unable to appoint enterprise director.") {
      simulationEngine.appointEnterpriseDirector(it, enterpriseId, directorName, competenceScore)
    }

  fun recruitEnterpriseWorkforce(enterpriseId: Long, additionalWorkers: Int, annualWagePerEmployee: Long) =
    runEngineAction("Unable to recruit SOE workforce.") {
      simulationEngine.recruitEnterpriseWorkforce(it, enterpriseId, additionalWorkers, annualWagePerEmployee)
    }

  fun investInEnterpriseInfrastructure(enterpriseId: Long, amount: Long) =
    runEngineAction("Unable to invest in SOE infrastructure.") {
      simulationEngine.investInEnterpriseInfrastructure(it, enterpriseId, amount)
    }

  fun launchIndustrialProgram(
    name: String,
    focus: IndustrialProgramFocus,
    targetSector: String,
    regionId: String?,
    totalBudget: Long,
    durationYears: Int,
  ) = runEngineAction("Unable to launch industrial program.") {
    simulationEngine.launchIndustrialProgram(it, name, focus, targetSector, regionId, totalBudget, durationYears)
  }

  fun establishIndustrialZone(
    name: String,
    regionId: String?,
    primarySector: String,
    taxIncentivePct: Double,
  ) = runEngineAction("Unable to create industrial development zone.") {
    simulationEngine.establishIndustrialZone(it, name, regionId, primarySector, taxIncentivePct)
  }

  fun launchSubsidyProgram(
    name: String,
    category: SubsidyCategory,
    regionId: String?,
    annualBudget: Long,
    durationYears: Int,
    eligibilityRule: String,
  ) = runEngineAction("Unable to launch subsidy program.") {
    simulationEngine.launchSubsidyProgram(it, name, category, regionId, annualBudget, durationYears, eligibilityRule)
  }

  fun createPublicPrivatePartnership(
    name: String,
    regionId: String?,
    sector: PublicEnterpriseSector,
    privatePartnerName: String,
    publicContribution: Long,
    privateContribution: Long,
    revenueSharePublicPct: Double,
    durationYears: Int,
  ) = runEngineAction("Unable to create public-private partnership.") {
    simulationEngine.createPublicPrivatePartnership(
      snapshot = it,
      name = name,
      regionId = regionId,
      sector = sector,
      privatePartnerName = privatePartnerName,
      publicContribution = publicContribution,
      privateContribution = privateContribution,
      revenueSharePublicPct = revenueSharePublicPct,
      durationYears = durationYears,
    )
  }

  fun executePrivatization(
    enterpriseId: Long,
    transitionType: OwnershipTransitionType,
    salePct: Double,
    buyerName: String,
  ) = runEngineAction("Unable to complete privatization.") {
    simulationEngine.executePrivatization(it, enterpriseId, transitionType, salePct, buyerName)
  }

  fun executeNationalization(targetBusinessId: Long, justification: String) =
    runEngineAction("Unable to process nationalization.") {
      simulationEngine.executeNationalization(it, targetBusinessId, justification)
    }

  fun restructurePublicEnterprise(enterpriseId: Long) =
    runEngineAction("Unable to restructure public enterprise.") {
      simulationEngine.restructurePublicEnterprise(it, enterpriseId)
    }

  // ── Save & System Controls ─────────────────────────────────────────────────

  /** Manually forces a snapshot save with backup creation. */
  fun saveNow() {
    val active = _uiState.value.screen as? LifeverseScreen.ActiveGame ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val result = withContext(ioDispatcher) {
        saveRepository.saveSnapshot(active.snapshot, createBackup = true)
      }
      result.fold(
        onSuccess = {
          _uiState.update { it.copy(isLoading = false, statusMessage = "Saved game and updated backup.") }
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Save failed.")
          }
        },
      )
    }
  }

  /** Runs database integrity verification and exposes the report banner. */
  fun runIntegrityCheck(slotId: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val reportResult = withContext(ioDispatcher) {
        runCatching { saveRepository.verifyAndRecoverIfNeeded(slotId) }
      }
      reportResult.fold(
        onSuccess = { report ->
          _uiState.update {
            it.copy(
              isLoading = false,
              healthReportBanner = report,
              statusMessage = report.message,
            )
          }
          if (_uiState.value.screen is LifeverseScreen.SaveSlots) {
            refreshSaveSlots()
          }
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Integrity check failed.")
          }
        },
      )
    }
  }

  /** Restores a slot from its backup file and loads it cleanly. */
  fun restoreBackup(slotId: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val restoreResult = withContext(ioDispatcher) {
        saveRepository.restoreFromBackup(slotId, countryRepository)
          .map { snapshot -> buildActiveGame(snapshot, MainTab.LIFE) }
      }
      restoreResult.fold(
        onSuccess = { activeGame ->
          val msg = if (_uiState.value.screen is LifeverseScreen.ActiveGame) {
            "Restored snapshot from backup."
          } else {
            "Restored ${activeGame.snapshot.player.fullName} from backup."
          }
          applyNewActiveGame(activeGame = activeGame, status = msg)
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Backup restore failed.")
          }
        },
      )
    }
  }

  /** Permanently deletes a save slot and refreshes the save slot list. */
  fun deleteSaveSlot(slotId: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val deleteResult = withContext(ioDispatcher) {
        saveRepository.deleteSaveSlot(slotId)
      }
      deleteResult.fold(
        onSuccess = {
          _uiState.update { it.copy(isLoading = false, statusMessage = "Save slot deleted.") }
          refreshSaveSlots()
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: "Unable to delete save slot.")
          }
        },
      )
    }
  }

  fun setThemeMode(mode: ThemeMode) {
    themePrefs.setThemeMode(mode)
    _uiState.update { it.copy(themeMode = mode) }
  }

  fun selectTab(tab: MainTab) {
    _uiState.update { state ->
      val active = state.screen as? LifeverseScreen.ActiveGame ?: return@update state
      state.copy(
        screen = active.copy(selectedTab = tab),
        activeMoreSubScreen = if (tab == MainTab.MORE) state.activeMoreSubScreen else null,
      )
    }
  }

  fun selectCareerTab(careerTab: CareerSubTab) {
    _uiState.update { state ->
      val active = state.screen as? LifeverseScreen.ActiveGame ?: return@update state
      state.copy(
        screen = active.copy(selectedTab = MainTab.CAREER),
        activeMoreSubScreen = null,
        selectedCareerTab = careerTab,
      )
    }
  }

  fun openMoreSubScreen(subScreen: MoreSubScreen?) {
    _uiState.update { state ->
      val active = state.screen as? LifeverseScreen.ActiveGame ?: return@update state
      state.copy(
        screen = active.copy(selectedTab = MainTab.MORE),
        activeMoreSubScreen = subScreen,
      )
    }
  }

  fun closeMoreSubScreen() {
    _uiState.update { it.copy(activeMoreSubScreen = null) }
  }

  fun setShowActivitiesSheet(show: Boolean) {
    _uiState.update { it.copy(showActivitiesSheet = show) }
  }

  fun inspectEvent(event: LifeEventRecord?) {
    _uiState.update { it.copy(selectedEventForInspection = event) }
  }

  fun dismissError() {
    _uiState.update { it.copy(errorMessage = null) }
  }

  fun dismissStatus() {
    _uiState.update { it.copy(statusMessage = null) }
  }

  fun dismissHealthReport() {
    _uiState.update { it.copy(healthReportBanner = null) }
  }

  // ── Internal Helpers ───────────────────────────────────────────────────────

  private fun runEngineAction(
    fallbackError: String,
    action: suspend (GameSnapshot) -> Result<EngineActionResult>,
  ) {
    val active = _uiState.value.screen as? LifeverseScreen.ActiveGame ?: return
    if (!active.snapshot.player.isAlive || _uiState.value.isLoading) return

    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, statusMessage = null) }
      val currentTab = active.selectedTab
      val result = withContext(ioDispatcher) {
        action(active.snapshot).map { actionResult ->
          actionResult to buildActiveGame(actionResult.snapshot, currentTab)
        }
      }
      result.fold(
        onSuccess = { (actionResult, activeGame) ->
          if (actionResult.success) {
            applyUpdatedActiveGame(
              activeGame = activeGame,
              status = actionResult.feedbackMessage.ifBlank { null },
            )
          } else {
            val sortedEvents = actionResult.snapshot.recentEvents.sortedByDescending { it.sequenceNo }
            _uiState.update { state ->
              state.copy(
                screen = activeGame,
                isLoading = false,
                errorMessage = actionResult.feedbackMessage.ifBlank { fallbackError },
                eventPage = 0,
                hasMoreEvents = sortedEvents.size < actionResult.snapshot.totalEventCount,
                loadedEvents = sortedEvents,
              )
            }
          }
        },
        onFailure = { error ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = error.message ?: fallbackError)
          }
        },
      )
    }
  }

  private fun buildActiveGame(snapshot: GameSnapshot, selectedTab: MainTab): LifeverseScreen.ActiveGame {
    val countriesList = _uiState.value.countries
      .ifEmpty { safeLoadCountries() }
      .ifEmpty { listOf(snapshot.countryConfig) }
    val availableActivities = runCatching { simulationEngine.getAvailableActivities(snapshot) }.getOrDefault(emptyList())
    val educationPrograms = runCatching { simulationEngine.getAvailableEducationPrograms(snapshot) }.getOrDefault(emptyList())
    val availableExams = runCatching { simulationEngine.getAvailableExams(snapshot) }.getOrDefault(emptyList())
    val allCatalogExams = runCatching { examCatalog.getAllExams() }.getOrDefault(emptyList())
    val professionEligibilities = runCatching { simulationEngine.getProfessionEligibilities(snapshot) }.getOrDefault(emptyList())
    val relocationOptions = runCatching {
      countriesList
        .filter { it.id != snapshot.world.activeCountryId }
        .map { simulationEngine.canRelocateToCountry(snapshot, it.id) }
    }.getOrDefault(emptyList())
    val propertyListings = runCatching { simulationEngine.getAvailablePropertyListings(snapshot) }.getOrDefault(emptyList())
    val investmentOptions = runCatching { professionCatalog.getInvestmentOptions() }.getOrDefault(emptyList())

    return LifeverseScreen.ActiveGame(
      snapshot = snapshot,
      availableActivities = availableActivities,
      educationPrograms = educationPrograms,
      availableExams = availableExams,
      allCatalogExams = allCatalogExams,
      professionEligibilities = professionEligibilities,
      relocationOptions = relocationOptions,
      propertyListings = propertyListings,
      investmentOptions = investmentOptions,
      selectedTab = selectedTab,
    )
  }

  private fun applyNewActiveGame(
    activeGame: LifeverseScreen.ActiveGame,
    status: String? = null,
    healthBanner: DatabaseHealthReport? = null,
  ) {
    val sortedEvents = activeGame.snapshot.recentEvents.sortedByDescending { it.sequenceNo }
    _uiState.update {
      it.copy(
        screen = activeGame,
        isLoading = false,
        statusMessage = status,
        healthReportBanner = healthBanner,
        eventPage = 0,
        hasMoreEvents = sortedEvents.size < activeGame.snapshot.totalEventCount,
        loadedEvents = sortedEvents,
        activeMoreSubScreen = null,
        selectedCareerTab = CareerSubTab.JOBS,
        activeExamQuiz = null,
        lastExamResult = null,
        showActivitiesSheet = false,
        selectedEventForInspection = null,
      )
    }
  }

  private fun applyUpdatedActiveGame(
    activeGame: LifeverseScreen.ActiveGame,
    status: String? = null,
  ) {
    val sortedEvents = activeGame.snapshot.recentEvents.sortedByDescending { it.sequenceNo }
    _uiState.update { state ->
      state.copy(
        screen = activeGame,
        isLoading = false,
        statusMessage = status ?: state.statusMessage,
        eventPage = 0,
        hasMoreEvents = sortedEvents.size < activeGame.snapshot.totalEventCount,
        loadedEvents = sortedEvents,
      )
    }
  }

  private fun pickRandomName(country: CountryConfig, gender: Gender): String {
    val pool = when (gender) {
      Gender.MALE -> country.maleFirstNames
      Gender.FEMALE -> country.femaleFirstNames
      Gender.NON_BINARY -> country.neutralFirstNames.ifEmpty {
        country.maleFirstNames + country.femaleFirstNames
      }
    }.ifEmpty { listOf("Alex") }
    val first = pool.random()
    val last = country.lastNames.ifEmpty { listOf("Morgan") }.random()
    return "$first $last"
  }

  private fun generateFreshSeed(): Long = Random.nextLong(100_000L, 999_999_999L)

  companion object {
    const val EVENT_PAGE_SIZE = 30
  }
}
