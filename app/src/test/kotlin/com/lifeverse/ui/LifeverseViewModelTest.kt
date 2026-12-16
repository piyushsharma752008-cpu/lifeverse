package com.lifeverse.ui

import com.lifeverse.core.countries.DefaultCountryRepository
import com.lifeverse.core.engine.CivicPoliticalAction
import com.lifeverse.core.engine.SimulationEngine
import com.lifeverse.core.events.DefaultEventRepository
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.di.ThemeMode
import com.lifeverse.di.ThemePreferenceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LifeverseViewModelTest {
  private val testDispatcher = UnconfinedTestDispatcher()
  private lateinit var countryRepository: DefaultCountryRepository
  private lateinit var eventRepository: DefaultEventRepository
  private lateinit var saveRepository: InMemorySaveRepository
  private lateinit var simulationEngine: SimulationEngine
  private lateinit var themeStore: FakeThemePreferenceStore

  @Before
  fun setup() {
    Dispatchers.setMain(testDispatcher)
    countryRepository = DefaultCountryRepository()
    eventRepository = DefaultEventRepository()
    saveRepository = InMemorySaveRepository()
    simulationEngine = SimulationEngine(countryRepository, eventRepository, saveRepository)
    themeStore = FakeThemePreferenceStore()
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun createViewModel(): LifeverseViewModel = LifeverseViewModel(
    countryRepository = countryRepository,
    saveRepository = saveRepository,
    simulationEngine = simulationEngine,
    themePrefs = themeStore,
    ioDispatcher = testDispatcher,
  )

  @Test
  fun createNewLife_transitionsToActiveGameAndPersistsSlot() = runTest {
    val vm = createViewModel()
    assertTrue(vm.uiState.value.screen is LifeverseScreen.SaveSlots)

    vm.openCharacterCreator()
    val creator = vm.uiState.value.screen as LifeverseScreen.CharacterCreator
    assertEquals(4, creator.countries.size)

    vm.selectCreatorCountry("US")
    vm.updateCreatorName("Maya Brooks")
    vm.updateCreatorTrait(TraitKind.INTELLIGENCE, 88)
    vm.createNewLife()

    val active = vm.uiState.value.screen as LifeverseScreen.ActiveGame
    assertEquals("Maya Brooks", active.snapshot.player.fullName)
    assertEquals("US", active.snapshot.countryConfig.id)
    assertEquals(88, active.snapshot.player.traits.intelligence)
    assertEquals(1, saveRepository.listSaveSlots().size)
  }

  @Test
  fun ageUp_andResolvePendingEvent_advancesYearAndSavesBackup() = runTest {
    val vm = createViewModel()
    vm.openCharacterCreator()
    vm.updateCreatorName("Aarav Rao")
    vm.createNewLife()

    val startYear = (vm.uiState.value.screen as LifeverseScreen.ActiveGame).snapshot.world.currentDate.year

    vm.ageUp()
    val afterAgeUp = vm.uiState.value.screen as LifeverseScreen.ActiveGame
    assertEquals(startYear + 1, afterAgeUp.snapshot.world.currentDate.year)

    val pending = afterAgeUp.snapshot.pendingEvent
    if (pending != null) {
      val firstChoice = pending.choices.first()
      vm.chooseEventOption(firstChoice.id)
      val afterChoice = vm.uiState.value.screen as LifeverseScreen.ActiveGame
      assertNull(afterChoice.snapshot.pendingEvent)
    }

    vm.saveNow()
    assertNotNull(vm.uiState.value.statusMessage)
  }

  @Test
  fun loadMoreEvents_paginatesEarlierEventsWithoutDuplicates() = runTest {
    val vm = createViewModel()
    vm.openCharacterCreator()
    vm.createNewLife()
    val initial = (vm.uiState.value.screen as LifeverseScreen.ActiveGame).snapshot
    val slotId = initial.world.saveSlotId

    val seededEvents = (1L..45L).map { seq ->
      LifeEventRecord(
        id = seq,
        sequenceNo = seq,
        year = 2004 + (seq.toInt() / 2),
        month = 5,
        day = 10,
        category = EventCategory.RANDOM,
        title = "Event $seq",
        description = "Recorded event $seq",
      )
    }
    saveRepository.seedEvents(slotId, seededEvents)

    vm.backToSaveSlots()
    vm.loadSaveSlot(slotId)

    assertEquals(30, vm.uiState.value.loadedEvents.size)
    assertTrue(vm.uiState.value.hasMoreEvents)
    assertEquals(45L, vm.uiState.value.loadedEvents.first().sequenceNo)

    vm.loadMoreEvents()
    assertEquals(45, vm.uiState.value.loadedEvents.size)
    assertFalse(vm.uiState.value.hasMoreEvents)
    assertEquals(1L, vm.uiState.value.loadedEvents.last().sequenceNo)
  }

  @Test
  fun themeMode_integrityCheck_andDeleteSlot_workCleanly() = runTest {
    val vm = createViewModel()
    vm.setThemeMode(ThemeMode.DARK)
    assertEquals(ThemeMode.DARK, vm.uiState.value.themeMode)

    vm.openCharacterCreator()
    vm.createNewLife()
    val slotId = (vm.uiState.value.screen as LifeverseScreen.ActiveGame).snapshot.world.saveSlotId

    vm.runIntegrityCheck(slotId)
    assertTrue(vm.uiState.value.healthReportBanner?.integrityOk == true)

    vm.openMoreSubScreen(MoreSubScreen.FINANCE)
    assertEquals(MoreSubScreen.FINANCE, vm.uiState.value.activeMoreSubScreen)
    vm.closeMoreSubScreen()
    assertNull(vm.uiState.value.activeMoreSubScreen)

    vm.backToSaveSlots()
    vm.deleteSaveSlot(slotId)
    assertTrue(saveRepository.listSaveSlots().isEmpty())
  }

  @Test
  fun stage4PoliticalEconomyViewModelActions_updateSnapshotCleanly() = runTest {
    val vm = createViewModel()
    vm.openCharacterCreator()
    vm.selectCreatorCountry("IN")
    vm.updateCreatorName("Nandini Joshi")
    vm.createNewLife()

    repeat(22) { vm.ageUp() }
    val initialPartyId = (vm.uiState.value.screen as LifeverseScreen.ActiveGame).snapshot.parties.first().id
    vm.joinPoliticalParty(initialPartyId)
    vm.performCivicPoliticalAction(CivicPoliticalAction.VOLUNTEER, 0L)

    val afterPolitical = (vm.uiState.value.screen as LifeverseScreen.ActiveGame).snapshot
    assertEquals(initialPartyId, afterPolitical.politicalProfile.partyId)
    assertTrue(afterPolitical.salaryStructures.isNotEmpty())
    assertTrue(afterPolitical.minimumWagePolicies.isNotEmpty())
    assertTrue(afterPolitical.governmentBudgets.isNotEmpty())
    assertTrue(afterPolitical.publicEnterprises.isNotEmpty())
    assertTrue(afterPolitical.industrialZones.isNotEmpty())
    assertTrue(afterPolitical.subsidyPrograms.isNotEmpty())

    // Non-office citizen attempting sovereign fiscal actions receives clear guard error feedback
    vm.proposeSalaryAdjustment(PublicServiceCategory.CIVIL_SERVANTS, 4.0, 1.0)
    assertNotNull(vm.uiState.value.errorMessage)
    vm.allocateDepartmentBudget(BudgetDepartment.INFRASTRUCTURE, 1_000_000L)
    assertNotNull(vm.uiState.value.errorMessage)
  }
}

private class FakeThemePreferenceStore : ThemePreferenceStore {
  private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
  override val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

  override fun setThemeMode(mode: ThemeMode) {
    _themeMode.value = mode
  }
}

private class InMemorySaveRepository : SaveRepository {
  private data class StoredSlot(
    val slotId: String,
    val slotName: String,
    var snapshot: GameSnapshot,
    var backup: GameSnapshot?,
    val events: MutableList<LifeEventRecord> = mutableListOf(),
    val news: MutableList<NewsItem> = mutableListOf(),
  )

  private val slots = linkedMapOf<String, StoredSlot>()

  fun seedEvents(slotId: String, list: List<LifeEventRecord>) {
    val slot = slots[slotId] ?: return
    slot.events.clear()
    slot.events.addAll(list)
    slot.snapshot = slot.snapshot.copy(
      recentEvents = list.takeLast(30),
      totalEventCount = list.size,
    )
  }

  override suspend fun listSaveSlots(): List<SaveSlotSummary> =
    slots.values.map { s ->
      val p = s.snapshot.player
      SaveSlotSummary(
        slotId = s.slotId,
        slotName = s.slotName,
        playerName = p.fullName,
        age = p.ageAt(s.snapshot.world.currentDate),
        countryId = s.snapshot.countryConfig.id,
        countryName = s.snapshot.countryConfig.name,
        occupationTitle = p.occupationTitle,
        wealth = p.netWorth(),
        currencySymbol = s.snapshot.countryConfig.currency.symbol,
        currentYear = s.snapshot.world.currentDate.year,
        isAlive = p.isAlive,
        updatedAtEpochMs = 1L,
        schemaVersion = 1,
        hasBackup = s.backup != null,
        isHealthy = true,
      )
    }

  override suspend fun createNewSave(slotId: String, slotName: String, snapshot: GameSnapshot): Result<Unit> {
    slots[slotId] = StoredSlot(
      slotId = slotId,
      slotName = slotName,
      snapshot = snapshot,
      backup = snapshot,
      events = snapshot.recentEvents.toMutableList(),
      news = snapshot.recentNews.toMutableList(),
    )
    return Result.success(Unit)
  }

  override suspend fun saveSnapshot(snapshot: GameSnapshot, createBackup: Boolean): Result<Unit> {
    val slot = slots[snapshot.world.saveSlotId]
      ?: return Result.failure(IllegalStateException("Missing slot"))
    slot.snapshot = snapshot
    if (createBackup) slot.backup = snapshot
    return Result.success(Unit)
  }

  override suspend fun loadSnapshot(
    slotId: String,
    countryRepository: CountryRepository,
    eventPageSize: Int,
  ): Result<GameSnapshot> {
    val slot = slots[slotId] ?: return Result.failure(IllegalStateException("Missing slot $slotId"))
    val sortedDesc = slot.events.sortedByDescending { it.sequenceNo }
    return Result.success(
      slot.snapshot.copy(
        recentEvents = sortedDesc.take(eventPageSize),
        totalEventCount = slot.events.size,
      )
    )
  }

  override suspend fun loadEventsPage(slotId: String, page: Int, pageSize: Int): Result<EventPage> {
    val slot = slots[slotId] ?: return Result.failure(IllegalStateException("Missing slot $slotId"))
    val sortedDesc = slot.events.sortedByDescending { it.sequenceNo }
    val from = (page * pageSize).coerceAtMost(sortedDesc.size)
    val to = ((page + 1) * pageSize).coerceAtMost(sortedDesc.size)
    val slice = sortedDesc.subList(from, to)
    return Result.success(
      EventPage(
        items = slice,
        page = page,
        pageSize = pageSize,
        totalCount = sortedDesc.size,
        hasMore = to < sortedDesc.size,
      )
    )
  }

  override suspend fun loadNewsPage(slotId: String, page: Int, pageSize: Int): Result<List<NewsItem>> {
    val slot = slots[slotId] ?: return Result.failure(IllegalStateException("Missing slot"))
    return Result.success(slot.news.take(pageSize))
  }

  override suspend fun deleteSaveSlot(slotId: String): Result<Unit> {
    slots.remove(slotId)
    return Result.success(Unit)
  }

  override suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport {
    val slot = slots[slotId]
    return DatabaseHealthReport(
      slotId = slotId,
      integrityOk = slot != null,
      schemaVersion = 1,
      backupExists = slot?.backup != null,
      recoveredFromBackup = false,
      message = "SQLite integrity verified.",
    )
  }

  override suspend fun restoreFromBackup(
    slotId: String,
    countryRepository: CountryRepository,
  ): Result<GameSnapshot> {
    val slot = slots[slotId] ?: return Result.failure(IllegalStateException("Missing slot"))
    val backup = slot.backup ?: return Result.failure(IllegalStateException("No backup"))
    slot.snapshot = backup
    return Result.success(backup)
  }

  override suspend fun appendTickResults(
    slotId: String,
    snapshot: GameSnapshot,
    newEvents: List<LifeEventRecord>,
    newNews: List<NewsItem>,
    createBackup: Boolean,
  ): Result<Unit> {
    val slot = slots[slotId] ?: return Result.failure(IllegalStateException("Missing slot"))
    slot.events.addAll(newEvents)
    slot.news.addAll(newNews)
    slot.snapshot = snapshot.copy(totalEventCount = slot.events.size)
    if (createBackup) slot.backup = slot.snapshot
    return Result.success(Unit)
  }
}
