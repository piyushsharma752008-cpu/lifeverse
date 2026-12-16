package com.lifeverse.core.engine

import com.lifeverse.core.model.ActivityCategory
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventCondition
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventDefinition
import com.lifeverse.core.model.EventEvalContext
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.EventRepository
import com.lifeverse.core.model.EventSourceType
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.HolidayConfig
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PartySeedConfig
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import com.lifeverse.core.model.RegionConfig
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.TaxBracket
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.TimeSource

class SimulationEngineTest {

  private class FakeCountryRepository : CountryRepository {
    private val us = CountryConfig(
      id = CountryIds.UNITED_STATES,
      name = "United States",
      flagEmoji = "🇺🇸",
      systemName = "Federal Presidential Republic",
      legislatureName = "U.S. Congress",
      configVersion = 1,
      currency = CurrencyConfig(
        code = "USD",
        symbol = "$",
        usdExchangeRate = 1.0,
        startingCashByTier = mapOf(
          BackgroundTier.IMPOVERISHED to 500L,
          BackgroundTier.WORKING_CLASS to 2_500L,
          BackgroundTier.MIDDLE_CLASS to 10_000L,
          BackgroundTier.AFFLUENT to 45_000L,
          BackgroundTier.WEALTHY to 250_000L,
        ),
      ),
      divisionLabel = "States",
      regions = listOf(
        RegionConfig(
          id = "us_ny",
          name = "New York",
          divisionType = "State",
          populationMillions = 19.5,
          prosperityIndex = 1.15,
          cities = listOf(
            CityConfig("nyc", "us_ny", "New York City", costOfLivingIndex = 1.45, jobMarketIndex = 1.3, crimeIndex = 0.45),
            CityConfig("buf", "us_ny", "Buffalo", costOfLivingIndex = 0.85, jobMarketIndex = 0.9, crimeIndex = 0.40),
          ),
        )
      ),
      primarySchoolLabel = "Elementary School",
      secondarySchoolLabel = "High School",
      universityLabel = "University",
      taxBrackets = listOf(
        TaxBracket(0L, 12_000L, 0.0),
        TaxBracket(12_000L, 50_000L, 12.0),
        TaxBracket(50_000L, 120_000L, 22.0),
        TaxBracket(120_000L, null, 32.0),
      ),
      corporateTaxRatePct = 21.0,
      baseInflationPct = 2.6,
      baseGdpGrowthPct = 2.4,
      baseUnemploymentPct = 4.1,
      votingAge = 18,
      retirementAge = 65,
      electionCycleYears = 4,
      politicalOffices = listOf(
        PoliticalOfficeConfig("us_mayor", "City Mayor", PoliticalLevel.LOCAL, 21, 4, 110_000L, true, false, "Municipal executive")
      ),
      holidays = listOf(
        HolidayConfig(7, 4, "Independence Day", "Nationwide civic parades and fireworks."),
        HolidayConfig(11, 24, "Thanksgiving", "National harvest gathering."),
      ),
      defaultParties = listOf(
        PartySeedConfig("us_dem", "Democratic Civic Coalition", "DCC", 1828, 40, 65, 48.0, 220, 180, true, "Moderate & Progressive"),
        PartySeedConfig("us_rep", "Liberty Heritage Party", "LHP", 1854, 72, 35, 47.0, 215, 175, false, "Fiscal & Traditional"),
      ),
      maleFirstNames = listOf("Liam", "Noah", "Ethan", "Mason", "Lucas"),
      femaleFirstNames = listOf("Emma", "Olivia", "Sophia", "Ava", "Clara"),
      neutralFirstNames = listOf("Jordan", "Taylor", "Riley", "Avery"),
      lastNames = listOf("Carter", "Hayes", "Brooks", "Bennett"),
      familyBackgroundOptions = listOf("Nuclear Family", "Single-Parent Home", "Multi-Generational"),
    )

    private val india = CountryConfig(
      id = CountryIds.INDIA,
      name = "India",
      flagEmoji = "🇮🇳",
      systemName = "Federal Parliamentary Republic",
      legislatureName = "Parliament of India",
      configVersion = 1,
      currency = CurrencyConfig(
        code = "INR",
        symbol = "₹",
        usdExchangeRate = 83.0,
        startingCashByTier = mapOf(
          BackgroundTier.IMPOVERISHED to 15_000L,
          BackgroundTier.WORKING_CLASS to 75_000L,
          BackgroundTier.MIDDLE_CLASS to 350_000L,
          BackgroundTier.AFFLUENT to 1_800_000L,
          BackgroundTier.WEALTHY to 12_000_000L,
        ),
      ),
      divisionLabel = "States",
      regions = listOf(
        RegionConfig(
          id = "in_mh",
          name = "Maharashtra",
          divisionType = "State",
          populationMillions = 126.0,
          prosperityIndex = 1.1,
          cities = listOf(
            CityConfig("mum", "in_mh", "Mumbai", costOfLivingIndex = 0.55, jobMarketIndex = 1.25, crimeIndex = 0.35),
          ),
        )
      ),
      primarySchoolLabel = "Primary School",
      secondarySchoolLabel = "Secondary School",
      universityLabel = "University",
      taxBrackets = listOf(
        TaxBracket(0L, 300_000L, 0.0),
        TaxBracket(300_001L, 700_000L, 5.0),
        TaxBracket(700_001L, 1_200_000L, 15.0),
        TaxBracket(1_200_001L, null, 30.0),
      ),
      corporateTaxRatePct = 25.0,
      baseInflationPct = 4.8,
      baseGdpGrowthPct = 6.5,
      baseUnemploymentPct = 5.2,
      votingAge = 18,
      retirementAge = 60,
      electionCycleYears = 5,
      politicalOffices = emptyList(),
      holidays = listOf(
        HolidayConfig(1, 26, "Republic Day", "Constitutional celebrations across India."),
        HolidayConfig(8, 15, "Independence Day", "National address and celebrations."),
      ),
      defaultParties = listOf(
        PartySeedConfig("in_nat", "National Progress Alliance", "NPA", 1980, 58, 45, 44.0, 272, 190, true, "Development & Reform"),
        PartySeedConfig("in_uni", "United Civic Front", "UCF", 1952, 42, 60, 41.0, 220, 165, false, "Social Welfare"),
      ),
      maleFirstNames = listOf("Aarav", "Vivaan", "Rohan", "Kabir"),
      femaleFirstNames = listOf("Ananya", "Diya", "Meera", "Kavya"),
      neutralFirstNames = listOf("Arya", "Kiran"),
      lastNames = listOf("Sharma", "Mehta", "Patel", "Rao"),
      familyBackgroundOptions = listOf("Joint Family", "Nuclear Family"),
    )

    private val uk = CountryConfig(
      id = CountryIds.UNITED_KINGDOM,
      name = "United Kingdom",
      flagEmoji = "🇬🇧",
      systemName = "Parliamentary Constitutional Monarchy",
      legislatureName = "Parliament",
      configVersion = 1,
      currency = CurrencyConfig(
        code = "GBP",
        symbol = "£",
        usdExchangeRate = 0.79,
        startingCashByTier = mapOf(
          BackgroundTier.IMPOVERISHED to 400L,
          BackgroundTier.WORKING_CLASS to 2_000L,
          BackgroundTier.MIDDLE_CLASS to 8_500L,
          BackgroundTier.AFFLUENT to 38_000L,
          BackgroundTier.WEALTHY to 200_000L,
        ),
      ),
      divisionLabel = "Nations & Counties",
      regions = listOf(
        RegionConfig(
          id = "uk_lon",
          name = "Greater London",
          divisionType = "Region",
          populationMillions = 9.0,
          prosperityIndex = 1.2,
          cities = listOf(
            CityConfig("lon", "uk_lon", "London", costOfLivingIndex = 1.35, jobMarketIndex = 1.25, crimeIndex = 0.38),
          ),
        )
      ),
      primarySchoolLabel = "Primary School",
      secondarySchoolLabel = "Secondary School",
      universityLabel = "University",
      taxBrackets = listOf(
        TaxBracket(0L, 12_570L, 0.0),
        TaxBracket(12_570L, 50_270L, 20.0),
        TaxBracket(50_270L, null, 40.0),
      ),
      corporateTaxRatePct = 25.0,
      baseInflationPct = 2.4,
      baseGdpGrowthPct = 1.7,
      baseUnemploymentPct = 4.3,
      votingAge = 18,
      retirementAge = 66,
      electionCycleYears = 5,
      politicalOffices = emptyList(),
      holidays = emptyList(),
      defaultParties = listOf(
        PartySeedConfig("uk_lab", "Civic Labour", "LAB", 1900, 38, 65, 45.0, 340, 140, true, "Public Investment"),
        PartySeedConfig("uk_con", "Union Conservative", "CON", 1834, 68, 40, 38.0, 240, 120, false, "Enterprise & Tradition"),
      ),
      maleFirstNames = listOf("Oliver", "Arthur", "George", "Harry"),
      femaleFirstNames = listOf("Amelia", "Charlotte", "Isla", "Poppy"),
      neutralFirstNames = listOf("Alex", "Charlie"),
      lastNames = listOf("Clarke", "Turner", "Wright", "Davies"),
      familyBackgroundOptions = listOf("Nuclear Family", "Extended Family"),
    )

    private val countries = listOf(us, india, uk)

    override fun getAllCountries(): List<CountryConfig> = countries

    override fun findCountry(countryId: String): CountryConfig =
      countries.firstOrNull { it.id == countryId } ?: us
  }

  private class FakeEventRepository : EventRepository {
    private val events = listOf(
      EventDefinition(
        id = "evt_childhood_fair",
        title = "Neighborhood Science Fair",
        description = "Your school is hosting an annual science & invention showcase.",
        category = EventCategory.EDUCATION,
        sourceType = EventSourceType.HANDWRITTEN,
        condition = EventCondition(minAge = 7, maxAge = 16),
        probabilityWeight = 1.5,
        priority = 20,
        isRepeatable = false,
        choices = listOf(
          EventChoice(
            id = "fair_build",
            label = "Build a solar water filter",
            hint = "Boosts intelligence and discipline",
            consequence = EventConsequence(
              intelligenceDelta = 4,
              disciplineDelta = 3,
              happinessDelta = 4,
              reputationDelta = 3,
              outcomeLog = "Won praise from judges for your clever solar filter prototype.",
            ),
          ),
          EventChoice(
            id = "fair_help",
            label = "Help organize booths with friends",
            hint = "Boosts sociability and empathy",
            consequence = EventConsequence(
              sociabilityDelta = 4,
              empathyDelta = 3,
              happinessDelta = 5,
              outcomeLog = "Made everyone welcome and kept the fair running smoothly.",
            ),
          ),
        ),
      ),
      EventDefinition(
        id = "evt_civic_forum",
        title = "Youth Civic Debate",
        description = "Local media invited emerging voices to debate city transit investments.",
        category = EventCategory.POLITICAL,
        sourceType = EventSourceType.HANDWRITTEN,
        condition = EventCondition(minAge = 16, maxAge = 35),
        probabilityWeight = 1.4,
        priority = 25,
        isRepeatable = false,
        choices = listOf(
          EventChoice(
            id = "debate_speak",
            label = "Deliver a passionate speech",
            consequence = EventConsequence(
              charismaDelta = 3,
              politicalInfluenceDelta = 8,
              politicalConnectionsDelta = 6,
              publicTrustDelta = 4,
              reputationDelta = 4,
              outcomeLog = "Your sharp transit proposal drew cheers from local council members.",
              newsHeadline = "Young Local Speaker Sparks Transit Reform Debate",
            ),
          ),
          EventChoice(
            id = "debate_listen",
            label = "Take notes from the audience",
            consequence = EventConsequence(
              intelligenceDelta = 2,
              patienceDelta = 3,
              politicalInfluenceDelta = 2,
              outcomeLog = "Gained perspective by listening closely to neighborhood stakeholders.",
            ),
          ),
        ),
      ),
      EventDefinition(
        id = "evt_adult_opportunity",
        title = "Community Grant Opportunity",
        description = "A civic innovation board is reviewing neighborhood micro-venture pitches.",
        category = EventCategory.ECONOMIC,
        sourceType = EventSourceType.HANDWRITTEN,
        condition = EventCondition(minAge = 20, maxAge = 65),
        probabilityWeight = 1.2,
        priority = 15,
        isRepeatable = true,
        choices = listOf(
          EventChoice(
            id = "grant_pitch",
            label = "Pitch an idea",
            minIntelligence = 40,
            consequence = EventConsequence(
              cashDelta = 2_500L,
              ambitionDelta = 2,
              stressDelta = 3,
              outcomeLog = "Secured a modest innovation micro-grant.",
            ),
          ),
          EventChoice(
            id = "grant_skip",
            label = "Focus on personal balance",
            consequence = EventConsequence(
              stressDelta = -3,
              happinessDelta = 2,
              outcomeLog = "Protected your downtime and avoided extra pressure.",
            ),
          ),
        ),
      ),
    )

    override fun getAllEvents(): List<EventDefinition> = events

    override fun findEvent(eventId: String): EventDefinition? = events.firstOrNull { it.id == eventId }

    override fun evaluateEligibleEvents(context: EventEvalContext): List<EventDefinition> {
      val age = context.player.ageAt(context.currentDate)
      return events.filter { event ->
        (event.isRepeatable || event.id !in context.triggeredEventIds) &&
          age in event.condition.minAge..event.condition.maxAge &&
          (event.condition.countryIds.isEmpty() || context.country.id in event.condition.countryIds)
      }
    }

    override fun pickEventsForTick(
      context: EventEvalContext,
      rng: DeterministicRng,
      maxEvents: Int,
    ): List<EventDefinition> {
      val eligible = evaluateEligibleEvents(context)
      if (eligible.isEmpty() || maxEvents <= 0) return emptyList()
      val picked = rng.pickWeighted(eligible) { it.probabilityWeight } ?: return emptyList()
      return listOf(picked)
    }

    override fun buildProceduralEvent(context: EventEvalContext, rng: DeterministicRng): EventDefinition? {
      val age = context.player.ageAt(context.currentDate)
      if (age < 5) return null
      return EventDefinition(
        id = "proc_seasonal_${context.currentDate.year}",
        title = "Seasonal Reflection",
        description = "A quiet turning point in ${context.country.findCity(context.player.cityId).name}.",
        category = EventCategory.RANDOM,
        sourceType = EventSourceType.PROCEDURAL,
        condition = EventCondition(minAge = 5, maxAge = 120),
        isRepeatable = true,
        choices = listOf(
          EventChoice(
            id = "proc_reflect",
            label = "Invest in wellness",
            consequence = EventConsequence(
              healthDelta = 2,
              happinessDelta = 2,
              stressDelta = -2,
              outcomeLog = "Took time to recharge physically and mentally.",
            ),
          )
        ),
      )
    }
  }

  private class FakeSaveRepository : SaveRepository {
    val snapshots = mutableMapOf<String, GameSnapshot>()
    val eventsBySlot = mutableMapOf<String, MutableList<LifeEventRecord>>()
    val newsBySlot = mutableMapOf<String, MutableList<NewsItem>>()

    override suspend fun listSaveSlots(): List<SaveSlotSummary> = emptyList()

    override suspend fun createNewSave(slotId: String, slotName: String, snapshot: GameSnapshot): Result<Unit> {
      snapshots[slotId] = snapshot
      eventsBySlot[slotId] = snapshot.recentEvents.toMutableList()
      newsBySlot[slotId] = snapshot.recentNews.toMutableList()
      return Result.success(Unit)
    }

    override suspend fun saveSnapshot(snapshot: GameSnapshot, createBackup: Boolean): Result<Unit> {
      snapshots[snapshot.world.saveSlotId] = snapshot
      return Result.success(Unit)
    }

    override suspend fun loadSnapshot(
      slotId: String,
      countryRepository: CountryRepository,
      eventPageSize: Int,
    ): Result<GameSnapshot> =
      snapshots[slotId]?.let { Result.success(it) } ?: Result.failure(IllegalStateException("Missing slot"))

    override suspend fun loadEventsPage(slotId: String, page: Int, pageSize: Int): Result<EventPage> {
      val list = eventsBySlot[slotId].orEmpty()
      return Result.success(EventPage(list, page, pageSize, list.size, false))
    }

    override suspend fun loadNewsPage(slotId: String, page: Int, pageSize: Int): Result<List<NewsItem>> =
      Result.success(newsBySlot[slotId].orEmpty())

    override suspend fun deleteSaveSlot(slotId: String): Result<Unit> {
      snapshots.remove(slotId)
      eventsBySlot.remove(slotId)
      newsBySlot.remove(slotId)
      return Result.success(Unit)
    }

    override suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport =
      DatabaseHealthReport(slotId, true, 1, false, false, "OK")

    override suspend fun restoreFromBackup(slotId: String, countryRepository: CountryRepository): Result<GameSnapshot> =
      loadSnapshot(slotId, countryRepository)

    override suspend fun appendTickResults(
      slotId: String,
      snapshot: GameSnapshot,
      newEvents: List<LifeEventRecord>,
      newNews: List<NewsItem>,
      createBackup: Boolean,
    ): Result<Unit> {
      snapshots[slotId] = snapshot
      eventsBySlot.getOrPut(slotId) { mutableListOf() }.addAll(newEvents)
      newsBySlot.getOrPut(slotId) { mutableListOf() }.addAll(newNews)
      return Result.success(Unit)
    }
  }

  private fun baseRequest(
    seed: Long = 123456789L,
    countryId: String = CountryIds.UNITED_STATES,
    cityId: String = "nyc",
    tier: BackgroundTier = BackgroundTier.MIDDLE_CLASS,
    scenario: StartingScenario = StartingScenario.CLASSIC,
    difficulty: Difficulty = Difficulty.REALISTIC,
  ): CharacterCreationRequest =
    CharacterCreationRequest(
      slotName = "Test Save",
      fullName = "Jordan Brooks",
      gender = Gender.NON_BINARY,
      countryId = countryId,
      cityId = cityId,
      birthDate = SimDate(2005, 5, 14),
      familyBackgroundLabel = "Nuclear Family",
      economicTier = tier,
      traits = PersonalityTraits(),
      scenario = scenario,
      difficulty = difficulty,
      seed = seed,
    )

  private fun createEngine(saveRepo: FakeSaveRepository = FakeSaveRepository()): SimulationEngine =
    SimulationEngine(
      countryRepository = FakeCountryRepository(),
      eventRepository = FakeEventRepository(),
      saveRepository = saveRepo,
    )

  @Test
  fun deterministicReproducibilityAcross35AgeUpsWithSameSeed() {
    val engineA = createEngine()
    val engineB = createEngine()
    val request = baseRequest(seed = 42424242L, scenario = StartingScenario.SCHOLAR)

    var snapA = engineA.createNewLife(request, "slot_a")
    var snapB = engineB.createNewLife(request, "slot_b")

    repeat(35) {
      val resA = engineA.ageUp(snapA)
      val resB = engineB.ageUp(snapB)
      snapA = resA.snapshot
      snapB = resB.snapshot

      // Also resolve pending events identically when triggered
      if (snapA.pendingEvent != null) {
        val choiceId = snapA.pendingEvent!!.choices.first().id
        snapA = engineA.resolveEventChoice(snapA, choiceId).snapshot
        snapB = engineB.resolveEventChoice(snapB, choiceId).snapshot
      }
    }

    assertEquals(snapA.player, snapB.player)
    assertEquals(snapA.politicalProfile, snapB.politicalProfile)
    assertEquals(snapA.countryState, snapB.countryState)
    assertEquals(snapA.allCountriesState, snapB.allCountriesState)
    assertEquals(snapA.relationships, snapB.relationships)
    assertEquals(snapA.parties, snapB.parties)
    assertEquals(snapA.educationHistory, snapB.educationHistory)
    assertEquals(snapA.recentEvents, snapB.recentEvents)
    assertEquals(snapA.recentNews, snapB.recentNews)
    assertEquals(snapA.achievements, snapB.achievements)
    assertEquals(snapA.world.rngState, snapB.world.rngState)
    assertEquals(snapA.totalEventCount, snapB.totalEventCount)

    // Verify a different seed produces divergent state
    val otherSnap = createEngine().let { otherEngine ->
      var s = otherEngine.createNewLife(baseRequest(seed = 99999999L, scenario = StartingScenario.SCHOLAR), "slot_c")
      repeat(35) { s = otherEngine.ageUp(s).snapshot }
      s
    }
    assertNotEquals(snapA.world.rngState, otherSnap.world.rngState)
  }

  @Test
  fun scenarioAndTierEffectsAndFamilyGenerationOnCreation() {
    val engine = createEngine()

    val scholarSnap = engine.createNewLife(
      baseRequest(scenario = StartingScenario.SCHOLAR, tier = BackgroundTier.AFFLUENT, countryId = CountryIds.INDIA, cityId = "mum"),
      "slot_scholar",
    )
    assertEquals(62, scholarSnap.player.traits.intelligence)
    assertEquals(60, scholarSnap.player.traits.discipline)
    assertEquals(1_800_000L, scholarSnap.player.cash)
    assertEquals(2, scholarSnap.relationships.count { it.relationType == RelationshipType.PARENT })
    val siblingsCount = scholarSnap.relationships.count { it.relationType == RelationshipType.SIBLING }
    assertTrue("Expected 0..2 siblings, got $siblingsCount", siblingsCount in 0..2)

    val dynastySnap = engine.createNewLife(
      baseRequest(scenario = StartingScenario.POLITICAL_DYNASTY, tier = BackgroundTier.WEALTHY),
      "slot_dynasty",
    )
    assertEquals(250_000L, dynastySnap.player.cash)
    assertTrue(dynastySnap.politicalProfile.politicalInfluence > 10)
    assertTrue(dynastySnap.politicalProfile.politicalConnections > 10)
    assertTrue(dynastySnap.player.reputation >= 50)
  }

  @Test
  fun schoolStageProgressionAndCountryMilestones() {
    val engine = createEngine()

    // US starts Secondary at 14, retires at 65
    var usSnap = engine.createNewLife(baseRequest(countryId = CountryIds.UNITED_STATES, cityId = "nyc"), "slot_us")
    assertEquals(EducationStage.NONE, usSnap.player.educationStage)

    usSnap = engine.ageUp(usSnap, years = 6).snapshot
    assertEquals(EducationStage.PRIMARY, usSnap.player.educationStage)

    usSnap = engine.ageUp(usSnap, years = 6).snapshot // age 12 -> still Primary in US
    assertEquals(EducationStage.PRIMARY, usSnap.player.educationStage)

    usSnap = engine.ageUp(usSnap, years = 2).snapshot // age 14 -> Secondary in US
    assertEquals(EducationStage.SECONDARY, usSnap.player.educationStage)

    usSnap = engine.ageUp(usSnap, years = 4).snapshot // age 18 -> Secondary Graduation & Voting
    assertTrue(usSnap.educationHistory.any { it.stage == EducationStage.SECONDARY && it.completed })
    assertTrue(usSnap.achievements.first { it.code == SimulationEngine.ACH_GRADUATE }.isUnlocked)
    assertTrue(usSnap.recentEvents.any { it.title.contains("Voting Age") })

    // UK starts Secondary at 12
    var ukSnap = engine.createNewLife(baseRequest(countryId = CountryIds.UNITED_KINGDOM, cityId = "lon"), "slot_uk")
    ukSnap = engine.ageUp(ukSnap, years = 12).snapshot
    assertEquals(EducationStage.SECONDARY, ukSnap.player.educationStage)
  }

  @Test
  fun eventChoiceResolutionClampsStatsAndEmitsNews() {
    val engine = createEngine()
    var snap = engine.createNewLife(baseRequest(seed = 777L), "slot_evt")

    // Advance until age 17 so evt_civic_forum can be encountered, or test directly with pending event
    snap = engine.ageUp(snap, years = 16).snapshot
    // Force an eligible tick or check pending event
    var guard = 0
    while (snap.pendingEvent == null && guard < 10) {
      snap = engine.ageUp(snap).snapshot
      guard++
    }
    assertNotNull("Expected a pending event to be triggered", snap.pendingEvent)

    val pending = snap.pendingEvent!!
    val firstChoice = pending.choices.first()
    val prevIntel = snap.player.traits.intelligence
    val prevInfluence = snap.politicalProfile.politicalInfluence

    val resolution = engine.resolveEventChoice(snap, firstChoice.id)
    assertEquals(null, resolution.snapshot.pendingEvent)
    assertEquals(firstChoice.label, resolution.loggedEvent.choiceMade)
    assertEquals(
      (prevIntel + firstChoice.consequence.intelligenceDelta).coerceIn(0, 100),
      resolution.snapshot.player.traits.intelligence,
    )
    assertEquals(
      (prevInfluence + firstChoice.consequence.politicalInfluenceDelta).coerceIn(0, 100),
      resolution.snapshot.politicalProfile.politicalInfluence,
    )
    if (firstChoice.consequence.newsHeadline != null) {
      assertTrue(resolution.newNews.isNotEmpty())
    }
  }

  @Test
  fun progressiveTaxAndMonthlyCashflowMath() {
    val economy = EconomyEngine()
    val brackets = listOf(
      TaxBracket(0L, 12_000L, 0.0),
      TaxBracket(12_000L, 50_000L, 12.0),
      TaxBracket(50_000L, 120_000L, 22.0),
      TaxBracket(120_000L, null, 32.0),
    )

    // 0 -> 0 tax
    assertEquals(0L, economy.calculateProgressiveTax(0L, brackets))
    // 10_000 -> 0 tax
    assertEquals(0L, economy.calculateProgressiveTax(10_000L, brackets))
    // 50_000 -> 38_000 * 12% = 4_560
    assertEquals(4_560L, economy.calculateProgressiveTax(50_000L, brackets))
    // 150_000 -> 4_560 + (70_000 * 22% = 15_400) + (30_000 * 32% = 9_600) = 29_560
    assertEquals(29_560L, economy.calculateProgressiveTax(150_000L, brackets))

    // Also verify +1 stepped brackets (Indian style)
    val steppedBrackets = listOf(
      TaxBracket(0L, 300_000L, 0.0),
      TaxBracket(300_001L, 700_000L, 5.0),
      TaxBracket(700_001L, null, 20.0),
    )
    // 900_000 -> 400_000 * 5% (20_000) + 200_000 * 20% (40_000) = 60_000
    assertEquals(60_000L, economy.calculateProgressiveTax(900_000L, steppedBrackets))

    // Monthly cashflow & loan/savings simulation
    val countryRepo = FakeCountryRepository()
    val us = countryRepo.findCountry(CountryIds.UNITED_STATES)
    val engine = createEngine()
    val baseSnap = engine.createNewLife(baseRequest(tier = BackgroundTier.MIDDLE_CLASS), "slot_econ")
    val workingPlayer = baseSnap.player.copy(
      occupationId = "eng_1",
      occupationTitle = "Systems Engineer",
      employerName = "CivicTech",
      careerLevel = 2,
      monthlyIncome = 8_000L, // $96,000/yr
      savings = 20_000L,
      retirementSavings = 10_000L,
    )
    val account = FinancialAccount(1L, 1L, "HIGH_YIELD", "Metro Bank", 10_000L, 5.0, 0L, 2025)
    val loan = LoanRecord(1L, 1L, "STUDENT", 12_000L, 6_000L, 6.0, 300L, 24, 2023)

    val econResult = economy.processAnnualEconomy(
      player = workingPlayer,
      age = 26,
      country = us,
      countryState = baseSnap.countryState,
      world = baseSnap.world,
      accounts = listOf(account),
      loans = listOf(loan),
      properties = emptyList(),
    )

    assertEquals(96_000L, econResult.annualGrossIncome)
    // Tax on 96k = 4_560 + (46_000 * 0.22 = 10_120) = 14_680
    assertEquals(14_680L, econResult.annualTaxPaid)
    assertEquals(81_320L, econResult.annualNetIncome)
    assertTrue(econResult.annualNetCashflow > 0L)
    assertTrue(econResult.updatedPlayer.cash > workingPlayer.cash)
    assertEquals(10_500L, econResult.updatedAccounts.first().balance)
    assertTrue(econResult.updatedLoans.first().remainingBalance < loan.remainingBalance)
    assertEquals(12, econResult.updatedLoans.first().remainingMonths)
  }

  @Test
  fun activitiesCatalogAndExecutionUpdateStatsAndAchievements() {
    val engine = createEngine()
    var snap = engine.createNewLife(baseRequest(seed = 555L), "slot_act")

    // Age 20 so all 18 adult activities are unlocked
    snap = engine.ageUp(snap, years = 20).snapshot
    val available = engine.getAvailableActivities(snap)
    assertTrue("Expected at least 16 activities, got ${available.size}", available.size >= 16)
    assertEquals(ActivityCategory.entries.toSet(), available.map { it.category }.toSet())

    val townHall = available.first { it.id == "act_town_hall" }
    val preInfluence = snap.politicalProfile.politicalInfluence
    val actRes = engine.performActivity(snap, townHall)

    assertTrue(actRes.snapshot.politicalProfile.politicalInfluence > preInfluence)
    assertTrue(actRes.snapshot.politicalProfile.isActiveInPolitics)
    assertTrue(actRes.feedbackMessage.isNotBlank())
    assertTrue(actRes.snapshot.achievements.first { it.code == SimulationEngine.ACH_CIVIC_VOICE }.isUnlocked)
  }

  @Test
  fun suspendPersistenceMethodsAppendResultsToSaveRepository() = runTest {
    val saveRepo = FakeSaveRepository()
    val engine = createEngine(saveRepo)
    val request = baseRequest(seed = 314159L)

    val created = engine.createAndPersistNewLife(request, "slot_persist").getOrThrow()
    assertTrue(saveRepo.snapshots.containsKey("slot_persist"))
    assertEquals(1, saveRepo.eventsBySlot["slot_persist"]?.size)

    val aged = engine.ageUpAndPersist(created).getOrThrow()
    assertTrue(saveRepo.eventsBySlot["slot_persist"]!!.size >= 2)
    assertTrue(aged.snapshot.achievements.first { it.code == SimulationEngine.ACH_FIRST_STEPS }.isUnlocked)

    val activity = engine.getAvailableActivities(aged.snapshot).first()
    val performed = engine.performActivityAndPersist(aged.snapshot, activity).getOrThrow()
    assertEquals(performed.snapshot, saveRepo.snapshots["slot_persist"])
  }

  @Test
  fun benchmark80YearSimulationCompletesFarBelow500MsPerTick() {
    val engine = createEngine()
    var snap = engine.createNewLife(
      baseRequest(seed = 202604L, tier = BackgroundTier.MIDDLE_CLASS, difficulty = Difficulty.STORY),
      "slot_bench",
    )

    val totalStart = TimeSource.Monotonic.markNow()
    var maxSingleTickMs = 0L
    var ticksSimulated = 0

    repeat(80) {
      if (!snap.player.isAlive) return@repeat
      val result = engine.ageUp(snap, years = 1)
      snap = result.snapshot
      ticksSimulated++
      if (result.elapsedMs > maxSingleTickMs) {
        maxSingleTickMs = result.elapsedMs
      }
      assertTrue(
        "Single ageUp took ${result.elapsedMs}ms, exceeding 500ms budget",
        result.elapsedMs < 500L,
      )
    }

    val totalElapsedMs = totalStart.elapsedNow().inWholeMilliseconds
    assertTrue("Expected at least 60 simulated years, got $ticksSimulated", ticksSimulated >= 60)
    assertTrue(
      "recentEvents must remain bounded <= ${SimulationEngine.MAX_RECENT_EVENTS}",
      snap.recentEvents.size <= SimulationEngine.MAX_RECENT_EVENTS,
    )
    assertTrue(
      "totalEventCount (${snap.totalEventCount}) should exceed bounded recentEvents (${snap.recentEvents.size})",
      snap.totalEventCount >= snap.recentEvents.size,
    )
    assertTrue("80-year simulation loop took ${totalElapsedMs}ms (expected < 2000ms)", totalElapsedMs < 2000L)
    assertFalse("All max tick times should be well under 500ms (max=${maxSingleTickMs}ms)", maxSingleTickMs >= 500L)
  }
}
