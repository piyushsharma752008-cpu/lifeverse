package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultExamCatalog
import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.countries.DefaultProfessionCatalog
import com.lifeverse.core.model.AchievementRecord
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.core.model.TransitionImpactAssessment
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.CrimeActionDefinition
import com.lifeverse.core.model.DefenseCounselTier
import com.lifeverse.core.model.DeferredEventTrigger
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.DynastyState
import com.lifeverse.core.model.EducationRecord
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventDefinition
import com.lifeverse.core.model.EventEvalContext
import com.lifeverse.core.model.EventRepository
import com.lifeverse.core.model.ExamCatalog
import com.lifeverse.core.model.ExamDefinition
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LifePathType
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PendingEventPrompt
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.PrisonJobType
import com.lifeverse.core.model.PrisonProgramType
import com.lifeverse.core.model.ProfessionCatalog
import com.lifeverse.core.model.PropertyInteriorStyle
import com.lifeverse.core.model.PropertyRecord
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SchoolClubType
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SocialPost
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.SuccessorCandidate
import com.lifeverse.core.model.WillStrategy
import com.lifeverse.core.model.WorldState
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToLong
import kotlin.time.TimeSource

/**
 * Primary simulation orchestrator coordinating time, character, education & exams, careers,
 * 9-sector business cycles, finance & real estate, independent NPCs, world diplomacy/macro,
 * activities, events, and SQLite persistence.
 */
class SimulationEngine(
  private val countryRepository: CountryRepository,
  private val eventRepository: EventRepository,
  private val saveRepository: SaveRepository,
  private val examCatalog: ExamCatalog = DefaultExamCatalog(),
  private val professionCatalog: ProfessionCatalog = DefaultProfessionCatalog(),
  private val politicalEconomyCatalog: PoliticalEconomyCatalog = DefaultPoliticalEconomyCatalog(),
) {

  private val timeEngine = TimeEngine()
  private val characterEngine = CharacterEngine()
  private val economyEngine = EconomyEngine(characterEngine)
  private val worldEngine = WorldEngine()
  private val activityEngine = ActivityEngine(characterEngine)
  private val educationAndExamEngine = EducationAndExamEngine(examCatalog, characterEngine, worldEngine)
  private val careerEngine = CareerEngine(professionCatalog, examCatalog)
  private val wagePolicyEngine = WagePolicyEngine(politicalEconomyCatalog)
  private val businessEngine = BusinessEngine(wagePolicyEngine)
  private val financeAndPropertyEngine = FinanceAndPropertyEngine(professionCatalog, characterEngine)
  private val relationshipAndNpcEngine = RelationshipAndNpcEngine()
  private val politicsGovernanceEngine = PoliticsGovernanceEngine()
  private val compensationEngine = CompensationEngine(politicalEconomyCatalog)
  private val budgetEngine = BudgetEngine()
  private val treasuryEngine = TreasuryEngine(politicalEconomyCatalog, budgetEngine)
  private val publicEnterpriseEngine = PublicEnterpriseEngine(politicalEconomyCatalog)
  private val industrialPolicyEngine = IndustrialPolicyEngine(politicalEconomyCatalog, budgetEngine)
  private val subsidyEngine = SubsidyEngine(politicalEconomyCatalog, budgetEngine)
  private val ownershipTransitionEngine = OwnershipTransitionEngine(politicalEconomyCatalog, budgetEngine)
  private val economicConsequenceEngine = EconomicConsequenceEngine(budgetEngine)
  private val childhoodEducationEngine = ChildhoodEducationEngine()
  private val crimeAndPrisonEngine = CrimeAndPrisonEngine()
  private val lifestyleAndFameEngine = LifestyleAndFameEngine()
  private val generationalEngine = GenerationalEngine()

  /**
   * Initializes a brand-new life simulation [GameSnapshot] deterministically from [request].
   */
  fun createNewLife(request: CharacterCreationRequest, slotId: String): GameSnapshot {
    val rng = DeterministicRng(request.seed)
    val country = countryRepository.findCountry(request.countryId)
    val (player, relationships) = characterEngine.initializeCharacter(request, country, rng)
    val politicalProfile = createInitialPoliticalProfile(player.id, request)

    val allCountries = countryRepository.getAllCountries()
      .ifEmpty { listOf(country) }
      .let { list -> if (list.any { it.id == country.id }) list else list + country }
    val allCountriesState = worldEngine.seedCountriesState(allCountries, request.birthDate.year, rng)
    val activeCountryState = allCountriesState.first { it.countryId == country.id }
    val parties = worldEngine.seedPartiesForCountry(country, rng)
    val diplomacyRelations = worldEngine.seedDiplomacyRelations(allCountries, rng)
    val npcDetails = relationshipAndNpcEngine.ensureNpcDetails(
      relationships = relationships,
      existingDetails = emptyList(),
      player = player,
      country = country,
      currentYear = request.birthDate.year,
      rng = rng,
    )

    val cityName = country.findCity(player.cityId).name
    val birthEvent = LifeEventRecord(
      id = 1L,
      sequenceNo = 1L,
      year = request.birthDate.year,
      month = request.birthDate.month,
      day = request.birthDate.day,
      category = EventCategory.LIFE_MILESTONE,
      title = "A New Life Begins",
      description = "${player.fullName} was born in $cityName, ${country.name} (${request.familyBackgroundLabel}).",
      choiceMade = null,
      deltaSummary = "",
      isMajor = true,
      isPolitical = false,
      isNews = false,
    )

    val openingNews = NewsItem(
      id = 1L,
      year = request.birthDate.year,
      month = request.birthDate.month,
      countryId = country.id,
      category = "National",
      headline = "${country.name} Outlook: ${country.systemName} Enters ${request.birthDate.year}",
      summary = "GDP growth stands at ${activeCountryState.gdpGrowthPct}% with inflation at ${activeCountryState.inflationPct}%.",
      impactTag = "OPENING",
    )

    val world = WorldState(
      saveSlotId = slotId,
      saveVersion = SAVE_VERSION,
      seed = request.seed,
      rngState = rng.snapshot(),
      currentDate = request.birthDate,
      difficulty = request.difficulty,
      scenario = request.scenario,
      playerCharacterId = player.id,
      activeCountryId = country.id,
      inflationIndex = 1.0,
      globalGdpGrowthPct = allCountriesState.map { it.gdpGrowthPct }.average(),
      nextSequenceNo = 2L,
    )

    val initialSnapshot = GameSnapshot(
      world = world,
      player = player,
      politicalProfile = politicalProfile,
      countryState = activeCountryState,
      countryConfig = country,
      allCountriesState = allCountriesState,
      relationships = relationships,
      parties = parties,
      achievements = buildInitialAchievements(),
      recentEvents = listOf(birthEvent),
      totalEventCount = 1,
      recentNews = listOf(openingNews),
      pendingEvent = null,
      triggeredEventIds = emptySet(),
      lastAgeUpDurationMs = 0L,
      npcDetails = npcDetails,
      diplomacyRelations = diplomacyRelations,
      dynastyState = DynastyState(
        generationNumber = 1,
        dynastyName = "${player.fullName.substringAfterLast(" ")} Lineage",
        familyReputation = player.reputation,
        familyPrestige = 10 + request.economicTier.prestigeBonus / 2,
      ),
    )
    return ensurePoliticalEconomySeeded(initialSnapshot)
  }

  /**
   * Advances the simulation by [years] annual ticks, updating character aging, education & degrees,
   * career growth, quarterly business P&L, investment/property markets, independent NPC lives,
   * global macro/diplomacy, events, and achievements.
   */
  fun ageUp(snapshot: GameSnapshot, years: Int = 1): AgeUpResult {
    require(years >= 1) { "years must be at least 1, got $years" }
    val startMark = TimeSource.Monotonic.markNow()

    if (!snapshot.player.isAlive) {
      val elapsed = startMark.elapsedNow().inWholeMilliseconds
      return AgeUpResult(
        snapshot = snapshot.copy(lastAgeUpDurationMs = elapsed),
        newEvents = emptyList(),
        newNews = emptyList(),
        elapsedMs = elapsed,
      )
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val allCountries = countryRepository.getAllCountries()
      .ifEmpty { listOf(snapshot.countryConfig) }
      .let { list -> if (list.any { it.id == snapshot.countryConfig.id }) list else list + snapshot.countryConfig }

    var currentWorld = snapshot.world.copy(saveVersion = maxOf(snapshot.world.saveVersion, SAVE_VERSION))
    var currentPlayer = snapshot.player
    var currentPolitics = snapshot.politicalProfile
    var currentCountryState = snapshot.countryState
    var currentAllCountriesState = snapshot.allCountriesState
    var currentDiplomacy = snapshot.diplomacyRelations.ifEmpty {
      if (allCountries.size >= 2) worldEngine.seedDiplomacyRelations(allCountries, rng) else emptyList()
    }
    var currentRelationships = snapshot.relationships
    var currentNpcDetails = snapshot.npcDetails
    var currentEdu = snapshot.educationHistory
    var currentCareer = snapshot.careerHistory
    var currentParties = snapshot.parties
    var currentBusinesses = snapshot.businesses
    var currentBuyoutOffers = snapshot.pendingBuyoutOffers
    var currentAccounts = snapshot.accounts
    var currentLoans = snapshot.loans
    var currentProperties = snapshot.properties
    var currentAchievements = mergeWithLatestAchievements(snapshot.achievements)
    var currentSocialPosts = snapshot.socialPosts
    var currentTriggeredIds = snapshot.triggeredEventIds
    var currentPendingEvent: PendingEventPrompt? = null
    var currentStage4 = ensurePoliticalEconomySeeded(snapshot)
    var currentDynasty = snapshot.dynastyState
    var currentCriminal = snapshot.criminalProfile
    var currentPrison = snapshot.prisonState
    var currentFame = snapshot.fameProfile
    var currentVehicles = snapshot.vehicles
    var currentLuxury = snapshot.luxuryAssets
    var currentChildhood = snapshot.childhoodProfile
    var currentWorkplace = snapshot.workplaceState
    var currentDeferred = snapshot.deferredEvents
    var currentStoryFlags = snapshot.storyFlags

    val generatedEvents = mutableListOf<LifeEventRecord>()
    val generatedNews = mutableListOf<NewsItem>()
    var nextSeq = currentWorld.nextSequenceNo
    var nextNewsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L

    for (tickIndex in 0 until years) {
      if (!currentPlayer.isAlive) break

      val prevDate = currentWorld.currentDate
      val nextDate = timeEngine.advanceByYears(prevDate, 1)
      val previousAge = currentPlayer.ageAt(prevDate)
      val newAge = currentPlayer.ageAt(nextDate)

      // 1. Biological aging & mortality check
      currentPlayer = characterEngine.processAnnualAging(
        player = currentPlayer,
        newAge = newAge,
        difficulty = currentWorld.difficulty,
        rng = rng,
      )

      if (!currentPlayer.isAlive) {
        currentPlayer = currentPlayer.copy(deathYear = nextDate.year)
        val cityName = snapshot.countryConfig.findCity(currentPlayer.cityId).name
        generatedEvents.add(
          LifeEventRecord(
            id = nextSeq,
            sequenceNo = nextSeq++,
            year = nextDate.year,
            month = nextDate.month,
            day = nextDate.day,
            category = EventCategory.LIFE_MILESTONE,
            title = "End of a Life",
            description = "${currentPlayer.fullName} passed away at age $newAge in $cityName, ${snapshot.countryConfig.name}.",
            isMajor = true,
          )
        )
        if (currentPlayer.reputation >= 65 || currentPolitics.isActiveInPolitics) {
          generatedNews.add(
            NewsItem(
              id = nextNewsId++,
              year = nextDate.year,
              month = nextDate.month,
              countryId = currentWorld.activeCountryId,
              category = "Obituary",
              headline = "Remembering ${currentPlayer.fullName} ($newAge)",
              summary = "Community figures across ${snapshot.countryConfig.name} paid tribute following the passing of ${currentPlayer.fullName}.",
              impactTag = "OBITUARY",
            )
          )
        }
        currentWorld = currentWorld.copy(currentDate = nextDate)
        currentPendingEvent = null
        break
      }

      // 2. School progression & life milestones (paused during prison)
      if (!currentPrison.isIncarcerated) {
        val timeOutcome = timeEngine.processAnnualProgression(
          player = currentPlayer,
          previousAge = previousAge,
          newAge = newAge,
          currentDate = nextDate,
          country = snapshot.countryConfig,
          educationHistory = currentEdu,
          careerHistory = currentCareer,
          rng = rng,
        )
        currentPlayer = timeOutcome.updatedPlayer
        currentEdu = timeOutcome.updatedEducationHistory
        currentCareer = timeOutcome.updatedCareerHistory
        for (milestone in timeOutcome.milestones) {
          generatedEvents.add(
            LifeEventRecord(
              id = nextSeq,
              sequenceNo = nextSeq++,
              year = nextDate.year,
              month = nextDate.month,
              day = nextDate.day,
              category = milestone.category,
              title = milestone.title,
              description = milestone.description,
              isMajor = milestone.isMajor,
              isPolitical = milestone.isPolitical,
            )
          )
        }

        // 3. Higher education annual tuition & automatic graduation
        val eduOutcome = educationAndExamEngine.processAnnualEducationTick(
          player = currentPlayer,
          currentDate = nextDate,
          country = snapshot.countryConfig,
          educationHistory = currentEdu,
          loans = currentLoans,
          rng = rng,
        )
        currentPlayer = eduOutcome.updatedPlayer
        currentEdu = eduOutcome.updatedEducationHistory
        currentLoans = eduOutcome.updatedLoans
        for (milestone in eduOutcome.milestones) {
          generatedEvents.add(
            LifeEventRecord(
              id = nextSeq,
              sequenceNo = nextSeq++,
              year = nextDate.year,
              month = nextDate.month,
              day = nextDate.day,
              category = milestone.category,
              title = milestone.title,
              description = milestone.description,
              isMajor = milestone.isMajor,
              isPolitical = milestone.isPolitical,
            )
          )
        }
      }

      // 4. World macro, diplomacy, elections, & holidays
      val worldOutcome = worldEngine.processAnnualWorldTick(
        currentDate = nextDate,
        countries = allCountries,
        allCountriesState = currentAllCountriesState,
        activeCountry = snapshot.countryConfig,
        parties = currentParties,
        relationships = currentRelationships,
        difficulty = currentWorld.difficulty,
        nextNewsIdStart = nextNewsId,
        rng = rng,
        diplomacyRelations = currentDiplomacy,
        ageRelationshipsInternally = false,
      )
      currentAllCountriesState = worldOutcome.updatedCountriesState
      currentCountryState = worldOutcome.activeCountryState
      currentParties = worldOutcome.updatedParties
      if (worldOutcome.updatedDiplomacyRelations.isNotEmpty()) {
        currentDiplomacy = worldOutcome.updatedDiplomacyRelations
      }
      generatedNews.addAll(worldOutcome.newNews)
      nextNewsId += worldOutcome.newNews.size
      if (worldOutcome.newSocialPosts.isNotEmpty()) {
        currentSocialPosts = appendSocialPosts(currentSocialPosts, worldOutcome.newSocialPosts)
      }

      // 5. Independent NPC lives (careers, marriages, births, mortality & inheritance + prison strain)
      val npcSnapshot = snapshot.copy(
        world = currentWorld.copy(currentDate = nextDate, nextSequenceNo = nextSeq),
        player = currentPlayer,
        countryState = currentCountryState,
        relationships = currentRelationships,
        npcDetails = currentNpcDetails,
        prisonState = currentPrison,
      )
      val npcOutcome = relationshipAndNpcEngine.processAnnualNpcLives(
        snapshot = npcSnapshot,
        countryRepository = countryRepository,
        rng = rng,
      )
      currentPlayer = npcOutcome.updatedPlayer
      currentRelationships = npcOutcome.updatedRelationships
      currentNpcDetails = npcOutcome.updatedNpcDetails
      generatedEvents.addAll(npcOutcome.newEvents)
      nextSeq = npcOutcome.nextSequenceNo
      if (npcOutcome.newSocialPosts.isNotEmpty()) {
        currentSocialPosts = appendSocialPosts(currentSocialPosts, npcOutcome.newSocialPosts)
      }

      // 6. Career salary progression & retirement contributions
      val (careerPlayer, updatedCareerHistory) = careerEngine.processAnnualCareerTick(
        player = currentPlayer,
        countryState = currentCountryState,
        careerHistory = currentCareer,
        rng = rng,
      )
      currentPlayer = careerPlayer
      currentCareer = updatedCareerHistory

      // 7. Quarterly business cycles (4 quarters per year)
      if (currentBusinesses.any { it.status == BusinessEngine.STATUS_ACTIVE } || currentBuyoutOffers.isNotEmpty()) {
        for (quarter in 1..4) {
          val bizWorkingSnapshot = snapshot.copy(
            world = currentWorld.copy(currentDate = nextDate, nextSequenceNo = nextSeq),
            player = currentPlayer,
            countryState = currentCountryState,
            diplomacyRelations = currentDiplomacy,
            businesses = currentBusinesses,
            pendingBuyoutOffers = currentBuyoutOffers,
            recentNews = (snapshot.recentNews + generatedNews).takeLast(MAX_RECENT_NEWS),
          )
          val bizOutcome = businessEngine.processQuarterlyCycles(
            snapshot = bizWorkingSnapshot,
            rng = rng,
            quarter = quarter,
          )
          currentBusinesses = bizOutcome.updatedBusinesses
          currentPlayer = bizOutcome.updatedPlayer
          currentBuyoutOffers = bizOutcome.updatedBuyoutOffers
          generatedEvents.addAll(bizOutcome.newEvents)
          generatedNews.addAll(bizOutcome.newNews)
          nextSeq = bizOutcome.nextSequenceNo
          nextNewsId += bizOutcome.newNews.size
        }
      }

      // 8. Economy, taxes, living costs, savings & loan amortization
      val economyOutcome = economyEngine.processAnnualEconomy(
        player = currentPlayer,
        age = newAge,
        country = snapshot.countryConfig,
        countryState = currentCountryState,
        world = currentWorld,
        accounts = currentAccounts,
        loans = currentLoans,
        properties = currentProperties,
      )
      currentPlayer = economyOutcome.updatedPlayer
      currentAccounts = economyOutcome.updatedAccounts
      currentLoans = economyOutcome.updatedLoans
      currentProperties = economyOutcome.updatedProperties

      // 9. Macro market volatility & property condition drift
      val (marketAccounts, marketProperties) = financeAndPropertyEngine.processAnnualMarketAndPropertyTick(
        accounts = currentAccounts,
        properties = currentProperties,
        countryState = currentCountryState,
        rng = rng,
      )
      currentAccounts = marketAccounts
      currentProperties = marketProperties

      // 9.5. Stage 4 Political Economy & Government Fiscal Cycle
      val peTick = runAnnualPoliticalEconomyTick(
        stage4Holder = currentStage4,
        tickWorld = currentWorld.copy(currentDate = nextDate, nextSequenceNo = nextSeq),
        player = currentPlayer,
        politics = currentPolitics,
        countryState = currentCountryState,
        allCountriesState = currentAllCountriesState,
        parties = currentParties,
        businesses = currentBusinesses,
        accounts = currentAccounts,
        loans = currentLoans,
        properties = currentProperties,
        diplomacy = currentDiplomacy,
        recentNews = (snapshot.recentNews + generatedNews).takeLast(MAX_RECENT_NEWS),
        socialPosts = currentSocialPosts,
        rng = rng,
      )
      currentStage4 = peTick.updatedStage4Holder
      currentPlayer = currentStage4.player
      currentBusinesses = currentStage4.businesses
      currentCountryState = currentStage4.countryState
      currentAllCountriesState = currentStage4.allCountriesState
      currentParties = currentStage4.parties
      generatedEvents.addAll(peTick.events)
      nextSeq = peTick.nextSequenceNo

      // 9.6 Crime, Court, Prison, Lifestyle, Fame & Childhood expansion ticks
      val crimeWorkingSnap = snapshot.copy(
        world = currentWorld.copy(currentDate = nextDate, nextSequenceNo = nextSeq),
        player = currentPlayer,
        criminalProfile = currentCriminal,
        prisonState = currentPrison,
        fameProfile = currentFame,
        vehicles = currentVehicles,
        luxuryAssets = currentLuxury,
        childhoodProfile = currentChildhood,
        workplaceState = currentWorkplace,
        dynastyState = currentDynasty,
      )
      val (afterCrimeSnap, crimeEvents) = crimeAndPrisonEngine.processAnnualCrimeAndPrisonTick(crimeWorkingSnap, rng)
      currentPlayer = afterCrimeSnap.player
      currentCriminal = afterCrimeSnap.criminalProfile
      currentPrison = afterCrimeSnap.prisonState
      nextSeq = afterCrimeSnap.world.nextSequenceNo
      generatedEvents.addAll(crimeEvents)

      val (afterLifestyleSnap, lifestyleEvents) = lifestyleAndFameEngine.processAnnualLifestyleAndFameTick(afterCrimeSnap, rng)
      currentPlayer = afterLifestyleSnap.player
      currentFame = afterLifestyleSnap.fameProfile
      currentVehicles = afterLifestyleSnap.vehicles
      currentLuxury = afterLifestyleSnap.luxuryAssets
      nextSeq = afterLifestyleSnap.world.nextSequenceNo
      generatedEvents.addAll(lifestyleEvents)

      val afterChildhoodSnap = childhoodEducationEngine.processAnnualChildhoodTick(afterLifestyleSnap, newAge, rng)
      currentPlayer = afterChildhoodSnap.player
      currentChildhood = afterChildhoodSnap.childhoodProfile

      currentWorld = currentWorld.copy(
        currentDate = nextDate,
        inflationIndex = economyOutcome.updatedInflationIndex,
        globalGdpGrowthPct = worldOutcome.globalGdpGrowthPct,
      )

      // 10. Dynamic & deferred multi-stage event evaluation via EventRepository
      val recentCategories = (snapshot.recentEvents + generatedEvents)
        .takeLast(8)
        .map { it.category }
      val evalContext = EventEvalContext(
        player = currentPlayer,
        politicalProfile = currentPolitics,
        currentDate = nextDate,
        country = snapshot.countryConfig,
        triggeredEventIds = currentTriggeredIds,
        recentCategories = recentCategories,
        fameLevel = currentFame.fameScore,
        criminalRank = currentCriminal.criminalRank,
        isIncarcerated = currentPrison.isIncarcerated,
        generationNumber = currentDynasty.generationNumber,
        storyFlags = currentStoryFlags,
      )

      val dueDeferred = currentDeferred.filter { it.triggerYear <= nextDate.year }
      if (dueDeferred.isNotEmpty()) {
        currentDeferred = currentDeferred.filter { it.triggerYear > nextDate.year }
      }
      val deferredDefs = dueDeferred.mapNotNull { eventRepository.findEvent(it.eventId) }

      var pickedEvents = if (deferredDefs.isNotEmpty()) {
        deferredDefs.take(1) + eventRepository.pickEventsForTick(evalContext, rng, maxEvents = 1)
      } else {
        eventRepository.pickEventsForTick(evalContext, rng, maxEvents = 2)
      }
      if (pickedEvents.isEmpty() && rng.chance(0.55)) {
        val procedural = eventRepository.buildProceduralEvent(evalContext, rng)
        if (procedural != null) pickedEvents = listOf(procedural)
      }

      val isFinalTick = tickIndex == years - 1
      for (eventDef in pickedEvents) {
        if (!currentPlayer.isAlive) break
        if (!eventDef.isRepeatable) {
          currentTriggeredIds = currentTriggeredIds + eventDef.id
        }

        if (isFinalTick && currentPendingEvent == null && eventDef.choices.isNotEmpty()) {
          currentPendingEvent = eventDef.toPendingPrompt()
        } else {
          val resolution = autoResolveEvent(
            eventDef = eventDef,
            player = currentPlayer,
            politicalProfile = currentPolitics,
            date = nextDate,
            country = snapshot.countryConfig,
            seqNo = nextSeq++,
            newsId = nextNewsId,
            rng = rng,
          )
          currentPlayer = resolution.updatedPlayer
          currentPolitics = resolution.updatedPolitics
          currentFame = currentFame.copy(
            fameScore = (currentFame.fameScore + resolution.fameDelta).coerceIn(0, 100),
          )
          currentCriminal = currentCriminal.copy(
            notoriety = (currentCriminal.notoriety + resolution.notorietyDelta).coerceIn(0, 100),
            investigationHeat = (currentCriminal.investigationHeat + resolution.heatDelta).coerceIn(0, 100),
          )
          resolution.storyFlag?.let { currentStoryFlags = currentStoryFlags + it }
          resolution.deferredTrigger?.let { currentDeferred = currentDeferred + it }
          generatedEvents.add(resolution.eventRecord)
          resolution.newsItem?.let {
            generatedNews.add(it)
            nextNewsId++
          }
        }
      }

      // 11. Stage 2..6 Achievement checks
      val achOutcome = evaluateAchievements(
        achievements = currentAchievements,
        player = currentPlayer,
        politicalProfile = currentPolitics,
        educationHistory = currentEdu,
        relationships = currentRelationships,
        examRecords = snapshot.examRecords,
        businesses = currentBusinesses,
        properties = currentProperties,
        country = snapshot.countryConfig,
        currentDate = nextDate,
        nextSeqStart = nextSeq,
        relocatedAbroad = false,
        dynastyState = currentDynasty,
        criminalProfile = currentCriminal,
        prisonState = currentPrison,
        fameProfile = currentFame,
        vehicles = currentVehicles,
        luxuryAssets = currentLuxury,
        childhoodProfile = currentChildhood,
      )
      currentAchievements = achOutcome.first
      generatedEvents.addAll(achOutcome.second)
      nextSeq += achOutcome.second.size
    }

    val elapsedMs = startMark.elapsedNow().inWholeMilliseconds
    val finalWorld = currentWorld.copy(
      rngState = rng.snapshot(),
      nextSequenceNo = nextSeq,
    )
    val boundedEvents = (snapshot.recentEvents + generatedEvents).takeLast(MAX_RECENT_EVENTS)
    val boundedNews = (snapshot.recentNews + generatedNews).takeLast(MAX_RECENT_NEWS)

    val updatedSnapshot = snapshot.copy(
      world = finalWorld,
      player = currentPlayer,
      politicalProfile = currentPolitics,
      countryState = currentCountryState,
      allCountriesState = currentAllCountriesState,
      relationships = currentRelationships,
      educationHistory = currentEdu,
      careerHistory = currentCareer,
      parties = currentParties,
      businesses = currentBusinesses,
      accounts = currentAccounts,
      loans = currentLoans,
      properties = currentProperties,
      achievements = currentAchievements,
      recentEvents = boundedEvents,
      totalEventCount = snapshot.totalEventCount + generatedEvents.size,
      recentNews = boundedNews,
      socialPosts = currentSocialPosts,
      pendingEvent = currentPendingEvent,
      triggeredEventIds = currentTriggeredIds,
      lastAgeUpDurationMs = elapsedMs,
      npcDetails = currentNpcDetails,
      diplomacyRelations = currentDiplomacy,
      pendingBuyoutOffers = currentBuyoutOffers,
      activeCampaign = currentStage4.activeCampaign,
      governanceRules = currentStage4.governanceRules,
      salaryStructures = currentStage4.salaryStructures,
      publicCompensationRecords = currentStage4.publicCompensationRecords,
      payCommissionProposals = currentStage4.payCommissionProposals,
      pensionPolicies = currentStage4.pensionPolicies,
      minimumWagePolicies = currentStage4.minimumWagePolicies,
      governmentBudgets = currentStage4.governmentBudgets,
      budgetAllocations = currentStage4.budgetAllocations,
      governmentRevenues = currentStage4.governmentRevenues,
      governmentDebt = currentStage4.governmentDebt,
      publicEnterprises = currentStage4.publicEnterprises,
      enterpriseOwnerships = currentStage4.enterpriseOwnerships,
      enterpriseFinancials = currentStage4.enterpriseFinancials,
      enterpriseEmployees = currentStage4.enterpriseEmployees,
      industrialPrograms = currentStage4.industrialPrograms,
      industrialZones = currentStage4.industrialZones,
      industrialSectors = currentStage4.industrialSectors,
      subsidyPrograms = currentStage4.subsidyPrograms,
      subsidyPayments = currentStage4.subsidyPayments,
      ppps = currentStage4.ppps,
      privatizationRecords = currentStage4.privatizationRecords,
      nationalizationRecords = currentStage4.nationalizationRecords,
      economicPolicyHistory = currentStage4.economicPolicyHistory,
      economicIndicators = currentStage4.economicIndicators,
      dynastyState = currentDynasty,
      criminalProfile = currentCriminal,
      prisonState = currentPrison,
      fameProfile = currentFame,
      vehicles = currentVehicles,
      luxuryAssets = currentLuxury,
      childhoodProfile = currentChildhood,
      workplaceState = currentWorkplace,
      deferredEvents = currentDeferred,
      storyFlags = currentStoryFlags,
    )

    return AgeUpResult(
      snapshot = updatedSnapshot,
      newEvents = generatedEvents,
      newNews = generatedNews,
      elapsedMs = elapsedMs,
    )
  }

  /**
   * Resolves the active [GameSnapshot.pendingEvent] using [choiceId], applying all stat, trait, financial,
   * and political consequences.
   */
  fun resolveEventChoice(snapshot: GameSnapshot, choiceId: String): EventResolutionResult {
    val pending = snapshot.pendingEvent
      ?: throw IllegalStateException("No pending event available to resolve.")
    val choice = pending.choices.firstOrNull { it.id == choiceId }
      ?: throw IllegalArgumentException("Unknown choiceId '$choiceId' for pending event '${pending.eventId}'.")

    require(snapshot.player.traits.intelligence >= choice.minIntelligence) {
      "Choice '${choice.label}' requires Intelligence >= ${choice.minIntelligence}."
    }
    require(snapshot.player.traits.charisma >= choice.minCharisma) {
      "Choice '${choice.label}' requires Charisma >= ${choice.minCharisma}."
    }
    require(snapshot.player.cash >= choice.minCash) {
      "Choice '${choice.label}' requires Cash >= ${choice.minCash}."
    }

    val currentDate = snapshot.world.currentDate
    val (conseqPlayer, updatedPolitics) = characterEngine.applyConsequence(
      player = snapshot.player,
      politicalProfile = snapshot.politicalProfile,
      consequence = choice.consequence,
    )
    val updatedPlayer = if (conseqPlayer.isAlive && conseqPlayer.health <= 0) {
      conseqPlayer.copy(
        isAlive = false,
        deathYear = currentDate.year,
        health = 0,
        stress = 0,
        monthlyIncome = 0L,
        occupationId = null,
        occupationTitle = "Deceased",
      )
    } else {
      conseqPlayer
    }

    var nextSeq = snapshot.world.nextSequenceNo
    val deltaSummary = characterEngine.buildDeltaSummary(choice.consequence, snapshot.countryConfig.currency)
    val loggedEvent = LifeEventRecord(
      id = nextSeq,
      sequenceNo = nextSeq++,
      year = currentDate.year,
      month = currentDate.month,
      day = currentDate.day,
      category = pending.category,
      title = pending.title,
      description = choice.consequence.outcomeLog,
      choiceMade = choice.label,
      deltaSummary = deltaSummary,
      isMajor = pending.category == EventCategory.LIFE_MILESTONE || pending.category == EventCategory.POLITICAL,
      isPolitical = pending.category == EventCategory.POLITICAL,
      isNews = choice.consequence.newsHeadline != null,
    )

    val newNews = mutableListOf<NewsItem>()
    val nextNewsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    choice.consequence.newsHeadline?.let { headline ->
      newNews.add(
        NewsItem(
          id = nextNewsId,
          year = currentDate.year,
          month = currentDate.month,
          countryId = snapshot.world.activeCountryId,
          category = pending.category.label,
          headline = headline,
          summary = choice.consequence.outcomeLog,
          impactTag = if (pending.category == EventCategory.POLITICAL) "POLITICS" else "COMMUNITY",
        )
      )
    }

    val updatedFame = snapshot.fameProfile.copy(
      fameScore = (snapshot.fameProfile.fameScore + choice.consequence.fameDelta).coerceIn(0, 100),
      followersCount = (snapshot.fameProfile.followersCount + choice.consequence.fameDelta.coerceAtLeast(0) * 320L).coerceAtLeast(0L),
    )
    val updatedCriminal = snapshot.criminalProfile.copy(
      notoriety = (snapshot.criminalProfile.notoriety + choice.consequence.notorietyDelta).coerceIn(0, 100),
      investigationHeat = (snapshot.criminalProfile.investigationHeat + choice.consequence.heatDelta).coerceIn(0, 100),
    )
    val updatedFlags = choice.consequence.setStoryFlag?.let { snapshot.storyFlags + it } ?: snapshot.storyFlags
    val scheduledDeferred = choice.consequence.scheduleDeferredEventId?.let { targetId ->
      val delay = choice.consequence.deferredDelayYears.coerceAtLeast(1)
      DeferredEventTrigger(
        id = "def_${targetId}_${currentDate.year}",
        triggerYear = currentDate.year + delay,
        eventId = targetId,
        category = pending.category,
        title = pending.title,
        contextTag = choice.id,
        originSummary = "Triggered by '${choice.label}' in ${currentDate.year}",
      )
    }
    val updatedDeferred = if (scheduledDeferred != null) snapshot.deferredEvents + scheduledDeferred else snapshot.deferredEvents

    val (updatedAchievements, achievementEvents) = evaluateAchievements(
      achievements = mergeWithLatestAchievements(snapshot.achievements),
      player = updatedPlayer,
      politicalProfile = updatedPolitics,
      educationHistory = snapshot.educationHistory,
      relationships = snapshot.relationships,
      examRecords = snapshot.examRecords,
      businesses = snapshot.businesses,
      properties = snapshot.properties,
      country = snapshot.countryConfig,
      currentDate = currentDate,
      nextSeqStart = nextSeq,
      dynastyState = snapshot.dynastyState,
      criminalProfile = updatedCriminal,
      prisonState = snapshot.prisonState,
      fameProfile = updatedFame,
      vehicles = snapshot.vehicles,
      luxuryAssets = snapshot.luxuryAssets,
      childhoodProfile = snapshot.childhoodProfile,
    )
    nextSeq += achievementEvents.size

    val appendedEvents = listOf(loggedEvent) + achievementEvents
    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = nextSeq),
      player = updatedPlayer,
      politicalProfile = updatedPolitics,
      fameProfile = updatedFame,
      criminalProfile = updatedCriminal,
      storyFlags = updatedFlags,
      deferredEvents = updatedDeferred,
      achievements = updatedAchievements,
      recentEvents = (snapshot.recentEvents + appendedEvents).takeLast(MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + appendedEvents.size,
      recentNews = (snapshot.recentNews + newNews).takeLast(MAX_RECENT_NEWS),
      pendingEvent = null,
    )

    return EventResolutionResult(
      snapshot = updatedSnapshot,
      loggedEvent = loggedEvent,
      newNews = newNews,
    )
  }

  /**
   * Executes a player-initiated [activity] deterministically and records the outcome.
   */
  fun performActivity(snapshot: GameSnapshot, activity: ActivityDefinition): ActivityResult {
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    var nextSeq = snapshot.world.nextSequenceNo

    val outcome = activityEngine.executeActivity(
      snapshot = snapshot,
      activity = activity,
      sequenceNo = nextSeq++,
      rng = rng,
    )

    val (updatedAchievements, achievementEvents) = evaluateAchievements(
      achievements = mergeWithLatestAchievements(snapshot.achievements),
      player = outcome.updatedPlayer,
      politicalProfile = outcome.updatedPolitics,
      educationHistory = snapshot.educationHistory,
      relationships = outcome.updatedRelationships,
      examRecords = snapshot.examRecords,
      businesses = snapshot.businesses,
      properties = snapshot.properties,
      country = snapshot.countryConfig,
      currentDate = snapshot.world.currentDate,
      nextSeqStart = nextSeq,
    )
    nextSeq += achievementEvents.size

    val appendedEvents = listOf(outcome.loggedEvent) + achievementEvents
    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(
        rngState = rng.snapshot(),
        nextSequenceNo = nextSeq,
      ),
      player = outcome.updatedPlayer,
      politicalProfile = outcome.updatedPolitics,
      relationships = outcome.updatedRelationships,
      achievements = updatedAchievements,
      recentEvents = (snapshot.recentEvents + appendedEvents).takeLast(MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + appendedEvents.size,
    )

    return ActivityResult(
      snapshot = updatedSnapshot,
      loggedEvent = outcome.loggedEvent,
      feedbackMessage = outcome.feedbackMessage,
    )
  }

  /**
   * Returns all activities eligible for the player's current age with localized currency costs.
   */
  fun getAvailableActivities(snapshot: GameSnapshot): List<ActivityDefinition> {
    val age = snapshot.player.ageAt(snapshot.world.currentDate)
    return activityEngine.getAvailableActivities(
      playerAlive = snapshot.player.isAlive,
      age = age,
      country = snapshot.countryConfig,
      cityId = snapshot.player.cityId,
    )
  }

  // ── Stage 2 Persistence Wrappers ───────────────────────────────────────────

  suspend fun createAndPersistNewLife(
    request: CharacterCreationRequest,
    slotId: String,
  ): Result<GameSnapshot> =
    try {
      val snapshot = createNewLife(request, slotId)
      saveRepository.createNewSave(slotId, request.slotName, snapshot).map { snapshot }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  suspend fun ageUpAndPersist(snapshot: GameSnapshot): Result<AgeUpResult> =
    try {
      val result = ageUp(snapshot, years = 1)
      saveRepository.appendTickResults(
        slotId = result.snapshot.world.saveSlotId,
        snapshot = result.snapshot,
        newEvents = result.newEvents,
        newNews = result.newNews,
        createBackup = true,
      ).map { result }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  suspend fun resolveEventAndPersist(
    snapshot: GameSnapshot,
    choiceId: String,
  ): Result<EventResolutionResult> =
    try {
      val result = resolveEventChoice(snapshot, choiceId)
      val appendedEvents = result.snapshot.recentEvents
        .filter { it.sequenceNo >= result.loggedEvent.sequenceNo }
      saveRepository.appendTickResults(
        slotId = result.snapshot.world.saveSlotId,
        snapshot = result.snapshot,
        newEvents = appendedEvents.ifEmpty { listOf(result.loggedEvent) },
        newNews = result.newNews,
        createBackup = true,
      ).map { result }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  suspend fun performActivityAndPersist(
    snapshot: GameSnapshot,
    activity: ActivityDefinition,
  ): Result<ActivityResult> =
    try {
      val result = performActivity(snapshot, activity)
      val appendedEvents = result.snapshot.recentEvents
        .filter { it.sequenceNo >= result.loggedEvent.sequenceNo }
      saveRepository.appendTickResults(
        slotId = result.snapshot.world.saveSlotId,
        snapshot = result.snapshot,
        newEvents = appendedEvents.ifEmpty { listOf(result.loggedEvent) },
        newNews = emptyList(),
        createBackup = false,
      ).map { result }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  // ── Stage 3: Education, Exams & International Relocation ───────────────────

  fun getAvailableEducationPrograms(snapshot: GameSnapshot): List<EducationProgramOption> =
    educationAndExamEngine.getAvailableEducationPrograms(snapshot)

  suspend fun enrollInEducation(
    snapshot: GameSnapshot,
    programId: String,
    useStudentLoan: Boolean = true,
  ): Result<EngineActionResult> =
    persistAction(snapshot) {
      educationAndExamEngine.enrollInEducation(it, programId, useStudentLoan = useStudentLoan)
    }

  fun getAvailableExams(snapshot: GameSnapshot): List<ExamDefinition> =
    examCatalog.getAllExams()

  suspend fun studyForExam(
    snapshot: GameSnapshot,
    examId: String,
    coaching: Boolean = false,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      educationAndExamEngine.studyForExam(it, examId, withCoaching = coaching)
    }

  suspend fun takeExam(
    snapshot: GameSnapshot,
    examId: String,
    quizCorrectCount: Int? = null,
    quizTotalCount: Int? = null,
  ): Result<ExamAttemptResult> =
    try {
      val rawResult = educationAndExamEngine.takeExam(
        snapshot = snapshot,
        examId = examId,
        quizCorrectCount = quizCorrectCount ?: 0,
        quizTotalCount = quizTotalCount ?: 0,
      )
      val enrichedResult = evaluateActionAchievementsAndSync(
        before = snapshot,
        after = rawResult.snapshot,
        relocatedAbroad = false,
      ).let { updatedSnap ->
        rawResult.copy(snapshot = updatedSnap)
      }
      val newEvents = enrichedResult.snapshot.recentEvents
        .filter { it.sequenceNo >= rawResult.loggedEvent.sequenceNo }
      val newNews = enrichedResult.snapshot.recentNews.drop(
        snapshot.recentNews.size.coerceAtMost(enrichedResult.snapshot.recentNews.size)
      )
      saveRepository.appendTickResults(
        slotId = enrichedResult.snapshot.world.saveSlotId,
        snapshot = enrichedResult.snapshot,
        newEvents = newEvents.ifEmpty { listOf(rawResult.loggedEvent) },
        newNews = newNews,
        createBackup = enrichedResult.passed,
      ).map { enrichedResult }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  fun canRelocateToCountry(snapshot: GameSnapshot, targetCountryId: String): RelocationEligibility =
    educationAndExamEngine.canRelocateToCountry(snapshot, targetCountryId)

  suspend fun relocateToCountry(
    snapshot: GameSnapshot,
    targetCountryId: String,
    targetCityId: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true, relocatedAbroad = true) {
      val moved = educationAndExamEngine.relocateToCountry(
        snapshot = it,
        targetCountryId = targetCountryId,
        countryRepository = countryRepository,
        targetCityId = targetCityId,
      )
      if (!moved.success) moved else moved.copy(snapshot = ensurePoliticalEconomySeeded(moved.snapshot))
    }

  // ── Stage 3: Careers (36+ Professions) ─────────────────────────────────────

  fun getProfessionEligibilities(snapshot: GameSnapshot): List<ProfessionEligibility> =
    careerEngine.getProfessionEligibilities(snapshot)

  suspend fun applyForProfession(
    snapshot: GameSnapshot,
    professionId: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      val hired = careerEngine.applyForProfession(it, professionId)
      if (!hired.success) {
        hired
      } else {
        hired.copy(snapshot = compensationEngine.syncPlayerPublicCompensation(ensurePoliticalEconomySeeded(hired.snapshot)))
      }
    }

  suspend fun workHarder(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      careerEngine.workHarder(it)
    }

  suspend fun requestRaiseOrPromotion(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      careerEngine.requestRaiseOrPromotion(it)
    }

  suspend fun switchToFreelance(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      careerEngine.switchToFreelance(it)
    }

  suspend fun resignFromJob(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      careerEngine.resignFromJob(it)
    }

  suspend fun retireFromCareer(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      careerEngine.retireFromCareer(it)
    }

  // ── Stage 3: Business Simulation (9 Sectors) ───────────────────────────────

  suspend fun foundBusiness(
    snapshot: GameSnapshot,
    name: String,
    sector: BusinessSector,
    initialCapital: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      businessEngine.foundBusiness(it, name, sector, initialCapital)
    }

  suspend fun hireBusinessStaff(
    snapshot: GameSnapshot,
    businessId: Long,
    count: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      businessEngine.hireStaff(it, businessId, count)
    }

  suspend fun layoffBusinessStaff(
    snapshot: GameSnapshot,
    businessId: Long,
    count: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      businessEngine.layoffStaff(it, businessId, count)
    }

  suspend fun openBusinessBranch(
    snapshot: GameSnapshot,
    businessId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      businessEngine.openBranch(it, businessId)
    }

  suspend fun takeBusinessLoan(
    snapshot: GameSnapshot,
    businessId: Long,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      businessEngine.takeBusinessLoan(it, businessId, amount)
    }

  suspend fun repayBusinessDebt(
    snapshot: GameSnapshot,
    businessId: Long,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      businessEngine.repayBusinessDebt(it, businessId, amount)
    }

  suspend fun issueBusinessShares(
    snapshot: GameSnapshot,
    businessId: Long,
    equityDilutionPct: Double,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      businessEngine.issueShares(it, businessId, equityDilutionPct)
    }

  suspend fun acceptBuyoutOffer(
    snapshot: GameSnapshot,
    businessId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      businessEngine.acceptBuyoutOffer(it, businessId)
    }

  suspend fun sellOrCloseBusiness(
    snapshot: GameSnapshot,
    businessId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      businessEngine.sellOrCloseBusiness(it, businessId)
    }

  // ── Stage 3 & 5: Family, Relationships & Independent NPCs ──────────────────

  suspend fun interactWithNpc(
    snapshot: GameSnapshot,
    relationshipId: Long,
    interactionType: NpcInteractionType,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) { current ->
      val resolvedTargetCharId = current.relationships
        .firstOrNull { it.id == relationshipId }
        ?.targetCharId
        ?: relationshipId
      relationshipAndNpcEngine.interactWithNpc(current, resolvedTargetCharId, interactionType)
    }

  suspend fun meetNewPerson(
    snapshot: GameSnapshot,
    relationType: RelationshipType,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      relationshipAndNpcEngine.meetNewPerson(it, relationType)
    }

  // ── Stage 3: Finance & Real Estate ─────────────────────────────────────────

  suspend fun openOrDepositAccount(
    snapshot: GameSnapshot,
    optionId: String,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      financeAndPropertyEngine.openOrDepositAccount(it, optionId, amount)
    }

  suspend fun withdrawFromAccount(
    snapshot: GameSnapshot,
    accountId: Long,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      financeAndPropertyEngine.withdrawFromAccount(it, accountId, amount)
    }

  suspend fun takePersonalLoan(
    snapshot: GameSnapshot,
    loanType: String,
    amount: Long,
    termMonths: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      financeAndPropertyEngine.takePersonalLoan(it, loanType, amount, termMonths)
    }

  suspend fun repayLoan(
    snapshot: GameSnapshot,
    loanId: Long,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      financeAndPropertyEngine.repayLoan(it, loanId, amount)
    }

  fun getAvailablePropertyListings(snapshot: GameSnapshot): List<LocalizedPropertyListing> =
    financeAndPropertyEngine.getAvailablePropertyListings(snapshot)

  suspend fun buyProperty(
    snapshot: GameSnapshot,
    templateId: String,
    useMortgage: Boolean,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      financeAndPropertyEngine.buyProperty(it, templateId, useMortgage)
    }

  suspend fun togglePropertyRental(
    snapshot: GameSnapshot,
    propertyId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      financeAndPropertyEngine.togglePropertyRental(it, propertyId)
    }

  suspend fun renovateProperty(
    snapshot: GameSnapshot,
    propertyId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      financeAndPropertyEngine.renovateProperty(it, propertyId)
    }

  suspend fun sellProperty(
    snapshot: GameSnapshot,
    propertyId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      financeAndPropertyEngine.sellProperty(it, propertyId)
    }

  // ── Stage 5: Social Media Feed ─────────────────────────────────────────────

  suspend fun publishSocialPost(
    snapshot: GameSnapshot,
    content: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) { current ->
      val player = current.player
      val trimmed = content.trim()
      if (!player.isAlive) {
        EngineActionResult(current, null, "${player.fullName} is no longer alive.", success = false)
      } else if (trimmed.isBlank()) {
        EngineActionResult(current, null, "Post content cannot be empty.", success = false)
      } else {
        val rng = DeterministicRng.fromState(current.world.rngState)
        val date = current.world.currentDate
        val nextPostId = (current.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L
        val reachBase = (player.reputation + player.traits.charisma + player.traits.sociability) / 3
        val likes = rng.nextInt(5 + reachBase / 3, 25 + reachBase * 2)
        val reposts = rng.nextInt(0, maxOf(2, likes / 4))
        val handleSlug = player.fullName.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "citizen" }
        val newPost = SocialPost(
          id = nextPostId,
          authorCharId = player.id,
          authorName = player.fullName,
          handle = "@$handleSlug",
          year = date.year,
          month = date.month,
          content = trimmed,
          likes = likes,
          reposts = reposts,
          isPlayerPost = true,
        )
        val repDelta = if (likes >= 60) 1 else 0
        val updatedPlayer = player.copy(
          reputation = (player.reputation + repDelta).coerceIn(0, 100),
          happiness = (player.happiness + 1).coerceIn(0, 100),
        )
        val seqNo = current.world.nextSequenceNo
        val event = LifeEventRecord(
          id = seqNo,
          sequenceNo = seqNo,
          year = date.year,
          month = date.month,
          day = date.day,
          category = EventCategory.RANDOM,
          title = "Posted Social Update",
          description = "\"$trimmed\" ($likes likes, $reposts reposts)",
          deltaSummary = if (repDelta > 0) "Reputation +$repDelta, Happiness +1" else "Happiness +1",
        )
        val updatedSnapshot = current.copy(
          world = current.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = updatedPlayer,
          socialPosts = appendSocialPosts(current.socialPosts, listOf(newPost)),
          recentEvents = (current.recentEvents + event).takeLast(MAX_RECENT_EVENTS),
          totalEventCount = current.totalEventCount + 1,
        )
        EngineActionResult(
          snapshot = updatedSnapshot,
          loggedEvent = event,
          feedbackMessage = "Published post ($likes likes).",
          success = true,
        )
      }
    }

  // ── Stage 4: Politics, Public Finance & Economic Governance ──────────────────

  fun ensurePoliticalEconomySeeded(snapshot: GameSnapshot): GameSnapshot {
    var working = treasuryEngine.ensureSeeded(snapshot)
    working = compensationEngine.ensureSeeded(working)
    working = wagePolicyEngine.ensureSeeded(working)
    working = publicEnterpriseEngine.ensureSeeded(working)
    working = industrialPolicyEngine.ensureSeeded(working)
    working = subsidyEngine.ensureSeeded(working)
    return working
  }

  fun assessPrivatization(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    transitionType: OwnershipTransitionType,
    salePct: Double,
  ): TransitionImpactAssessment? =
    ownershipTransitionEngine.assessPrivatization(ensurePoliticalEconomySeeded(snapshot), enterpriseId, transitionType, salePct)

  fun assessNationalization(
    snapshot: GameSnapshot,
    businessId: Long,
  ): TransitionImpactAssessment? =
    ownershipTransitionEngine.assessNationalization(ensurePoliticalEconomySeeded(snapshot), businessId)

  fun buildMultiYearBudgetProjections(
    snapshot: GameSnapshot,
    horizonYears: Int = 3,
  ): List<BudgetProjection> =
    budgetEngine.buildMultiYearProjections(ensurePoliticalEconomySeeded(snapshot), horizonYears)

  suspend fun setPrivateBusinessWage(
    snapshot: GameSnapshot,
    businessId: Long,
    newAnnualWagePerEmployee: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      wagePolicyEngine.setPrivateBusinessWage(ensurePoliticalEconomySeeded(it), businessId, newAnnualWagePerEmployee)
    }

  suspend fun joinPoliticalParty(
    snapshot: GameSnapshot,
    partyId: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      politicsGovernanceEngine.joinParty(it, partyId)
    }

  suspend fun leavePoliticalParty(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      politicsGovernanceEngine.leaveParty(it)
    }

  suspend fun performCivicPoliticalAction(
    snapshot: GameSnapshot,
    action: CivicPoliticalAction,
    donationAmount: Long = 0L,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      politicsGovernanceEngine.performCivicAction(it, action, donationAmount)
    }

  suspend fun startElectionCampaign(
    snapshot: GameSnapshot,
    officeId: String,
    slogan: String,
    campaignBudget: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      politicsGovernanceEngine.startElectionCampaign(it, officeId, slogan, campaignBudget)
    }

  suspend fun runCampaignActivity(
    snapshot: GameSnapshot,
    action: CampaignActionType,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      politicsGovernanceEngine.runCampaignActivity(it, action)
    }

  suspend fun resolvePlayerElection(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      val result = politicsGovernanceEngine.resolvePlayerElection(ensurePoliticalEconomySeeded(it))
      if (!result.success) result else result.copy(snapshot = compensationEngine.syncPlayerPublicCompensation(result.snapshot))
    }

  suspend fun seekExecutiveAppointment(
    snapshot: GameSnapshot,
    officeId: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      val result = politicsGovernanceEngine.seekExecutiveAppointment(ensurePoliticalEconomySeeded(it), officeId)
      if (!result.success) result else result.copy(snapshot = compensationEngine.syncPlayerPublicCompensation(result.snapshot))
    }

  suspend fun stepDownFromOffice(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      politicsGovernanceEngine.stepDownFromOffice(it)
    }

  suspend fun proposeAndVoteBill(
    snapshot: GameSnapshot,
    title: String,
    category: String,
    fiscalImpact: Long,
    approvalImpact: Int,
    summary: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      politicsGovernanceEngine.proposeAndVoteBill(ensurePoliticalEconomySeeded(it), title, category, fiscalImpact, approvalImpact, summary)
    }

  suspend fun proposeSalaryAdjustment(
    snapshot: GameSnapshot,
    category: PublicServiceCategory,
    adjustmentPct: Double,
    regionalMultiplier: Double? = null,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      compensationEngine.proposeSalaryAdjustment(ensurePoliticalEconomySeeded(it), category, adjustmentPct, regionalMultiplier)
    }

  suspend fun updatePensionPolicy(
    snapshot: GameSnapshot,
    replacementRatePct: Double,
    employerContribPct: Double,
    eligibilityAge: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      compensationEngine.updatePensionPolicy(ensurePoliticalEconomySeeded(it), replacementRatePct, employerContribPct, eligibilityAge)
    }

  suspend fun enactMinimumWagePolicy(
    snapshot: GameSnapshot,
    policyId: String?,
    regionId: String?,
    sector: String?,
    newMonthlyWage: Long,
    overtimeMultiplier: Double,
    maxWeeklyHours: Int,
    employerContributionPct: Double,
    mandatoryPensionPct: Double,
    paidLeaveDays: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      wagePolicyEngine.enactOrUpdateMinimumWage(
        snapshot = ensurePoliticalEconomySeeded(it),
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

  suspend fun allocateDepartmentBudget(
    snapshot: GameSnapshot,
    department: BudgetDepartment,
    newAllocatedAmount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      budgetEngine.allocateDepartmentBudget(ensurePoliticalEconomySeeded(it), department, newAllocatedAmount)
    }

  suspend fun approveAnnualBudget(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      budgetEngine.approveAnnualBudget(ensurePoliticalEconomySeeded(it))
    }

  suspend fun issueGovernmentDebt(
    snapshot: GameSnapshot,
    amount: Long,
    purpose: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      treasuryEngine.issueGovernmentDebt(ensurePoliticalEconomySeeded(it), amount, purpose)
    }

  suspend fun repayGovernmentDebt(
    snapshot: GameSnapshot,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      treasuryEngine.repayGovernmentDebt(ensurePoliticalEconomySeeded(it), amount)
    }

  suspend fun establishPublicEnterprise(
    snapshot: GameSnapshot,
    name: String,
    sector: PublicEnterpriseSector,
    ownershipStructure: PublicOwnershipStructure,
    initialCapital: Long,
    strategicMandate: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      publicEnterpriseEngine.establishEnterprise(
        snapshot = ensurePoliticalEconomySeeded(it),
        name = name,
        sector = sector,
        ownershipStructure = ownershipStructure,
        initialCapital = initialCapital,
        strategicMandate = strategicMandate,
      )
    }

  suspend fun appointEnterpriseDirector(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    directorName: String,
    competenceScore: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      publicEnterpriseEngine.appointDirector(ensurePoliticalEconomySeeded(it), enterpriseId, directorName, competenceScore)
    }

  suspend fun recruitEnterpriseWorkforce(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    additionalWorkers: Int,
    annualWagePerEmployee: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      publicEnterpriseEngine.recruitWorkforce(ensurePoliticalEconomySeeded(it), enterpriseId, additionalWorkers, annualWagePerEmployee)
    }

  suspend fun investInEnterpriseInfrastructure(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    amount: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      publicEnterpriseEngine.investInEnterpriseInfrastructure(ensurePoliticalEconomySeeded(it), enterpriseId, amount)
    }

  suspend fun launchIndustrialProgram(
    snapshot: GameSnapshot,
    name: String,
    focus: IndustrialProgramFocus,
    targetSector: String,
    regionId: String?,
    totalBudget: Long,
    durationYears: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      industrialPolicyEngine.launchIndustrialProgram(
        snapshot = ensurePoliticalEconomySeeded(it),
        name = name,
        focus = focus,
        targetSector = targetSector,
        regionId = regionId,
        totalBudget = totalBudget,
        durationYears = durationYears,
      )
    }

  suspend fun establishIndustrialZone(
    snapshot: GameSnapshot,
    name: String,
    regionId: String?,
    primarySector: String,
    taxIncentivePct: Double,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      industrialPolicyEngine.establishIndustrialZone(ensurePoliticalEconomySeeded(it), name, regionId, primarySector, taxIncentivePct)
    }

  suspend fun launchSubsidyProgram(
    snapshot: GameSnapshot,
    name: String,
    category: SubsidyCategory,
    regionId: String?,
    annualBudget: Long,
    durationYears: Int,
    eligibilityRule: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      subsidyEngine.launchSubsidyProgram(
        snapshot = ensurePoliticalEconomySeeded(it),
        name = name,
        category = category,
        regionId = regionId,
        annualBudget = annualBudget,
        durationYears = durationYears,
        eligibilityRule = eligibilityRule,
      )
    }

  suspend fun createPublicPrivatePartnership(
    snapshot: GameSnapshot,
    name: String,
    regionId: String?,
    sector: PublicEnterpriseSector,
    privatePartnerName: String,
    publicContribution: Long,
    privateContribution: Long,
    revenueSharePublicPct: Double,
    durationYears: Int,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      subsidyEngine.createPublicPrivatePartnership(
        snapshot = ensurePoliticalEconomySeeded(it),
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

  suspend fun executePrivatization(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    transitionType: OwnershipTransitionType,
    salePct: Double,
    buyerName: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      ownershipTransitionEngine.executePrivatization(
        snapshot = ensurePoliticalEconomySeeded(it),
        enterpriseId = enterpriseId,
        transitionType = transitionType,
        salePct = salePct,
        buyerName = buyerName,
      )
    }

  suspend fun executeNationalization(
    snapshot: GameSnapshot,
    targetBusinessId: Long,
    justification: String,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      ownershipTransitionEngine.executeNationalization(
        snapshot = ensurePoliticalEconomySeeded(it),
        targetBusinessId = targetBusinessId,
        justification = justification,
      )
    }

  suspend fun restructurePublicEnterprise(
    snapshot: GameSnapshot,
    enterpriseId: Long,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      ownershipTransitionEngine.restructureEnterprise(ensurePoliticalEconomySeeded(it), enterpriseId)
    }

  private data class Stage4TickBundle(
    val updatedStage4Holder: GameSnapshot,
    val events: List<LifeEventRecord>,
    val nextSequenceNo: Long,
  )

  private fun runAnnualPoliticalEconomyTick(
    stage4Holder: GameSnapshot,
    tickWorld: WorldState,
    player: Character,
    politics: PoliticalProfile,
    countryState: CountryRuntimeState,
    allCountriesState: List<CountryRuntimeState>,
    parties: List<PoliticalParty>,
    businesses: List<com.lifeverse.core.model.BusinessRecord>,
    accounts: List<com.lifeverse.core.model.FinancialAccount>,
    loans: List<com.lifeverse.core.model.LoanRecord>,
    properties: List<PropertyRecord>,
    diplomacy: List<com.lifeverse.core.model.DiplomacyRelation>,
    recentNews: List<NewsItem>,
    socialPosts: List<SocialPost>,
    rng: DeterministicRng,
  ): Stage4TickBundle {
    var working = stage4Holder.copy(
      world = tickWorld,
      player = player,
      politicalProfile = politics,
      countryState = countryState,
      allCountriesState = allCountriesState,
      parties = parties,
      businesses = businesses,
      accounts = accounts,
      loans = loans,
      properties = properties,
      diplomacyRelations = diplomacy,
      recentNews = recentNews,
      socialPosts = socialPosts,
    )
    working = ensurePoliticalEconomySeeded(working)
    working = budgetEngine.ensureAnnualBudget(working)
    working = compensationEngine.syncPlayerPublicCompensation(working)

    val countryId = working.countryConfig.id
    val fiscalYear = tickWorld.currentDate.year
    fun remainingFor(dept: BudgetDepartment): Long =
      working.budgetAllocations.firstOrNull {
        it.countryId == countryId && it.fiscalYear == fiscalYear && it.department == dept
      }?.remainingBudget ?: 0L

    val rawEvents = mutableListOf<LifeEventRecord>()

    val compOutcome = compensationEngine.processAnnualCompensationTick(
      snapshot = working,
      availablePayrollBudget = remainingFor(BudgetDepartment.PUBLIC_PAYROLL),
      availablePensionBudget = remainingFor(BudgetDepartment.PENSIONS),
      rng = rng,
    )
    working = compOutcome.updatedSnapshot
    rawEvents.addAll(compOutcome.events)

    val soeOutcome = publicEnterpriseEngine.processAnnualEnterpriseOperations(
      snapshot = working,
      availableBailoutBudget = remainingFor(BudgetDepartment.SOE_SUPPORT),
      rng = rng,
    )
    working = soeOutcome.updatedSnapshot
    rawEvents.addAll(soeOutcome.events)

    val indOutcome = industrialPolicyEngine.processAnnualIndustrialTick(
      snapshot = working,
      availablePublicInvestmentBudget = remainingFor(BudgetDepartment.PUBLIC_INVESTMENTS),
      availableInfraBudget = remainingFor(BudgetDepartment.INFRASTRUCTURE),
      rng = rng,
    )
    working = indOutcome.updatedSnapshot
    rawEvents.addAll(indOutcome.events)

    val subOutcome = subsidyEngine.processAnnualSubsidyAndPppTick(
      snapshot = working,
      availableSubsidyBudget = remainingFor(BudgetDepartment.SUBSIDIES),
      availableGrantBudget = remainingFor(BudgetDepartment.GRANTS),
      rng = rng,
    )
    working = subOutcome.updatedSnapshot
    rawEvents.addAll(subOutcome.events)

    val yearAssetSales = working.privatizationRecords
      .filter { it.countryId == countryId && it.year == fiscalYear }
      .sumOf { it.saleProceedsToTreasury }

    val treasuryOutcome = treasuryEngine.processAnnualTreasuryCycle(
      snapshot = working,
      payrollSpent = compOutcome.totalPayrollCost,
      pensionSpent = compOutcome.totalPensionCost,
      subsidySpent = subOutcome.totalSubsidiesDisbursed,
      industrialSpent = indOutcome.totalSpent,
      soeDividends = soeOutcome.totalDividendsToTreasury + subOutcome.totalPppReturnToTreasury,
      soeSupportSpent = soeOutcome.totalTreasuryBailouts,
      assetSaleProceeds = yearAssetSales,
    )
    working = treasuryOutcome.updatedSnapshot
    rawEvents.addAll(treasuryOutcome.events)

    val wageEffects = wagePolicyEngine.evaluateWageMacroEffects(working)
    val activeSoes = working.publicEnterprises.filter { it.countryId == countryId && it.status == "ACTIVE" }
    val soeCompImpact = if (activeSoes.isEmpty()) {
      0.0
    } else {
      ((activeSoes.map { it.productivityIndex - 100.0 }.average()) * 0.10).coerceIn(-5.0, 5.0)
    }
    val transitionCompDelta =
      working.privatizationRecords.count { it.countryId == countryId && it.year == fiscalYear } -
        working.nationalizationRecords.count { it.countryId == countryId && it.year == fiscalYear } * 2

    working = economicConsequenceEngine.propagateAnnualConsequences(
      snapshot = working,
      inputs = EconomicTickInputs(
        yearPayrollSpent = compOutcome.totalPayrollCost,
        yearPensionSpent = compOutcome.totalPensionCost,
        yearSubsidySpent = subOutcome.totalSubsidiesDisbursed,
        yearIndustrialSpent = indOutcome.totalSpent,
        yearSoeDividends = soeOutcome.totalDividendsToTreasury + subOutcome.totalPppReturnToTreasury,
        yearSoeSupportSpent = soeOutcome.totalTreasuryBailouts,
        yearAssetSales = yearAssetSales,
        wageMacroEffects = wageEffects,
        industrialGdpBoostPct = indOutcome.activeGdpBoostPct,
        industrialProductivityGainPct = indOutcome.activeProductivityGainPct,
        industrialJobsCreated = indOutcome.activeJobsCreated,
        regionalDevDelta = indOutcome.regionalDevelopmentDelta,
        soeCompetitivenessImpact = soeCompImpact,
        transitionCompetitionDelta = transitionCompDelta,
        subsidyHouseholdSupportBoostPct = subOutcome.totalHouseholdSupportBoostPct,
        subsidyBusinessProfitBoostPct = subOutcome.totalBusinessProfitBoostPct,
        rng = rng,
      ),
    )

    var seq = tickWorld.nextSequenceNo
    val normalizedEvents = rawEvents.map { ev ->
      ev.copy(id = seq, sequenceNo = seq++)
    }
    val minRetainedFiscalYear = fiscalYear - 9
    val prunedHolder = working.copy(
      world = working.world.copy(nextSequenceNo = seq),
      governmentBudgets = working.governmentBudgets.filter { it.fiscalYear >= minRetainedFiscalYear },
      budgetAllocations = working.budgetAllocations.filter { it.fiscalYear >= minRetainedFiscalYear },
      governmentRevenues = working.governmentRevenues.filter { it.fiscalYear >= minRetainedFiscalYear },
      enterpriseFinancials = working.enterpriseFinancials.takeLast(60),
      economicPolicyHistory = working.economicPolicyHistory.takeLast(60),
      economicIndicators = working.economicIndicators.takeLast(40),
      industrialSectors = working.industrialSectors.filter { it.fiscalYear >= fiscalYear - 2 },
    )
    return Stage4TickBundle(
      updatedStage4Holder = prunedHolder,
      events = normalizedEvents,
      nextSequenceNo = seq,
    )
  }

  // ── Expansion Systems: Generational Dynasty, Crime & Prison, Lifestyle & Fame, Childhood & Interactive Careers ──

  fun getEligibleSuccessors(snapshot: GameSnapshot): List<SuccessorCandidate> =
    generationalEngine.getEligibleSuccessors(snapshot)

  fun evaluateActiveLifePaths(snapshot: GameSnapshot): List<LifePathType> =
    generationalEngine.evaluateActiveLifePaths(snapshot)

  suspend fun setWillStrategy(
    snapshot: GameSnapshot,
    strategy: WillStrategy,
    designatedHeirCharId: Long? = null,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      generationalEngine.setWillStrategy(it, strategy, designatedHeirCharId)
    }

  suspend fun continueAsSuccessor(
    snapshot: GameSnapshot,
    successorCharId: Long,
  ): Result<EngineActionResult> =
    try {
      val raw = generationalEngine.continueAsSuccessor(snapshot, successorCharId)
      if (!raw.success) {
        Result.success(raw)
      } else {
        val enriched = evaluateActionAchievementsAndSync(snapshot, raw.snapshot, relocatedAbroad = false)
        val result = raw.copy(snapshot = enriched)
        saveRepository.saveSnapshot(enriched, createBackup = true).map { result }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  suspend fun resolveFamilySecret(
    snapshot: GameSnapshot,
    secretId: String,
    embraceTransparency: Boolean,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      generationalEngine.resolveFamilySecret(it, secretId, embraceTransparency)
    }

  fun getAvailableCrimes(snapshot: GameSnapshot): List<CrimeActionDefinition> =
    crimeAndPrisonEngine.availableCrimes(snapshot)

  suspend fun joinCriminalSyndicate(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      crimeAndPrisonEngine.joinSyndicate(it)
    }

  suspend fun commitCrime(snapshot: GameSnapshot, crimeId: String): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      crimeAndPrisonEngine.commitCrime(it, crimeId)
    }

  suspend fun hireDefenseAndBail(
    snapshot: GameSnapshot,
    counselTier: DefenseCounselTier,
    postBail: Boolean,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      crimeAndPrisonEngine.hireDefenseAndBail(it, counselTier, postBail)
    }

  suspend fun resolveTrial(snapshot: GameSnapshot, pleadGuilty: Boolean): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      crimeAndPrisonEngine.resolveTrial(it, pleadGuilty)
    }

  suspend fun assignPrisonJob(snapshot: GameSnapshot, job: PrisonJobType): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      crimeAndPrisonEngine.assignPrisonJob(it, job)
    }

  suspend fun completePrisonProgram(snapshot: GameSnapshot, program: PrisonProgramType): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      crimeAndPrisonEngine.completePrisonProgram(it, program)
    }

  suspend fun interactWithPrisonInmate(
    snapshot: GameSnapshot,
    inmateId: Long,
    befriend: Boolean,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      crimeAndPrisonEngine.interactWithInmate(it, inmateId, befriend)
    }

  suspend fun requestPrisonFamilyVisit(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      crimeAndPrisonEngine.requestPrisonFamilyVisit(it)
    }

  suspend fun petitionParoleOrAppeal(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      crimeAndPrisonEngine.petitionParoleOrAppeal(it)
    }

  suspend fun expungeCriminalRecord(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      crimeAndPrisonEngine.expungeCriminalRecord(it)
    }

  fun getVehicleCatalog(): List<LifestyleAndFameEngine.VehicleListing> = lifestyleAndFameEngine.vehicleCatalog
  fun getLuxuryCatalog(): List<LifestyleAndFameEngine.LuxuryListing> = lifestyleAndFameEngine.luxuryCatalog
  fun getBrandDealCatalog(): List<LifestyleAndFameEngine.BrandDealTemplate> = lifestyleAndFameEngine.brandDealTemplates

  suspend fun buyVehicle(snapshot: GameSnapshot, listingId: String): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.buyVehicle(it, listingId)
    }

  suspend fun sellVehicle(snapshot: GameSnapshot, vehicleId: Long): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.sellVehicle(it, vehicleId)
    }

  suspend fun serviceOrDriveVehicle(
    snapshot: GameSnapshot,
    vehicleId: Long,
    serviceRepair: Boolean,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.serviceOrDriveVehicle(it, vehicleId, serviceRepair)
    }

  suspend fun customizePropertyInterior(
    snapshot: GameSnapshot,
    propertyId: Long,
    style: PropertyInteriorStyle,
  ): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.customizePropertyInterior(it, propertyId, style)
    }

  suspend fun buyLuxuryAsset(snapshot: GameSnapshot, listingId: String): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.buyLuxuryAsset(it, listingId)
    }

  suspend fun sellLuxuryAsset(snapshot: GameSnapshot, assetId: Long): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.sellLuxuryAsset(it, assetId)
    }

  suspend fun goViralOrInterview(snapshot: GameSnapshot, isInterview: Boolean): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.goViralOrInterview(it, isInterview)
    }

  suspend fun signBrandDeal(snapshot: GameSnapshot, templateId: String): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = true) {
      lifestyleAndFameEngine.signBrandDeal(it, templateId)
    }

  suspend fun resolveFameControversy(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      lifestyleAndFameEngine.resolveControversy(it)
    }

  suspend fun joinSchoolClub(snapshot: GameSnapshot, clubType: SchoolClubType): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      childhoodEducationEngine.joinClub(it, clubType)
    }

  suspend fun competeInSchoolClub(snapshot: GameSnapshot, clubType: SchoolClubType): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      childhoodEducationEngine.competeInClubEvent(it, clubType)
    }

  suspend fun meetSchoolPeerOrMentor(snapshot: GameSnapshot, asRival: Boolean): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      childhoodEducationEngine.meetSchoolPeerOrTeacher(it, asRival)
    }

  suspend fun startJobInterview(snapshot: GameSnapshot, professionId: String): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      careerEngine.startJobInterview(it, professionId)
    }

  suspend fun answerJobInterviewQuestion(snapshot: GameSnapshot, optionIndex: Int): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      careerEngine.answerJobInterviewQuestion(it, optionIndex)
    }

  suspend fun performSpecialtyWorkAction(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      careerEngine.performSpecialtyWorkAction(it)
    }

  suspend fun interactWorkplace(snapshot: GameSnapshot, confrontRival: Boolean): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      careerEngine.interactWorkplace(it, confrontRival)
    }

  suspend fun runPerformanceReview(snapshot: GameSnapshot): Result<EngineActionResult> =
    persistAction(snapshot, createBackup = false) {
      careerEngine.runPerformanceReview(it)
    }

  // ── Internal Persistence & Achievement Helpers ─────────────────────────────

  private suspend fun persistAction(
    snapshot: GameSnapshot,
    createBackup: Boolean = true,
    relocatedAbroad: Boolean = false,
    block: (GameSnapshot) -> EngineActionResult,
  ): Result<EngineActionResult> =
    try {
      val rawResult = block(snapshot)
      if (!rawResult.success) {
        Result.success(rawResult)
      } else {
        val enrichedSnapshot = evaluateActionAchievementsAndSync(
          before = snapshot,
          after = rawResult.snapshot,
          relocatedAbroad = relocatedAbroad,
        )
        val finalResult = rawResult.copy(snapshot = enrichedSnapshot)
        val newEvents = enrichedSnapshot.recentEvents.filter {
          it.sequenceNo >= snapshot.world.nextSequenceNo
        }
        val maxBeforeNewsId = snapshot.recentNews.maxOfOrNull { it.id } ?: 0L
        val newNews = enrichedSnapshot.recentNews.filter { it.id > maxBeforeNewsId }
        saveRepository.appendTickResults(
          slotId = enrichedSnapshot.world.saveSlotId,
          snapshot = enrichedSnapshot,
          newEvents = newEvents.ifEmpty { listOfNotNull(finalResult.loggedEvent) },
          newNews = newNews,
          createBackup = createBackup,
        ).map { finalResult }
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Result.failure(e)
    }

  private fun evaluateActionAchievementsAndSync(
    before: GameSnapshot,
    after: GameSnapshot,
    relocatedAbroad: Boolean,
  ): GameSnapshot {
    val (updatedAch, achEvents) = evaluateAchievements(
      achievements = mergeWithLatestAchievements(after.achievements),
      player = after.player,
      politicalProfile = after.politicalProfile,
      educationHistory = after.educationHistory,
      relationships = after.relationships,
      examRecords = after.examRecords,
      businesses = after.businesses,
      properties = after.properties,
      country = after.countryConfig,
      currentDate = after.world.currentDate,
      nextSeqStart = after.world.nextSequenceNo,
      relocatedAbroad = relocatedAbroad || before.countryConfig.id != after.countryConfig.id,
      dynastyState = after.dynastyState,
      criminalProfile = after.criminalProfile,
      prisonState = after.prisonState,
      fameProfile = after.fameProfile,
      vehicles = after.vehicles,
      luxuryAssets = after.luxuryAssets,
      childhoodProfile = after.childhoodProfile,
    )
    if (achEvents.isEmpty() && updatedAch == after.achievements) {
      return after
    }
    return after.copy(
      world = after.world.copy(nextSequenceNo = after.world.nextSequenceNo + achEvents.size),
      achievements = updatedAch,
      recentEvents = (after.recentEvents + achEvents).takeLast(MAX_RECENT_EVENTS),
      totalEventCount = after.totalEventCount + achEvents.size,
    )
  }

  private fun appendSocialPosts(existing: List<SocialPost>, additions: List<SocialPost>): List<SocialPost> {
    if (additions.isEmpty()) return existing
    var nextId = (existing.maxOfOrNull { it.id } ?: 0L) + 1L
    val normalizedAdditions = additions.map { post ->
      if (existing.any { it.id == post.id } || post.id <= 0L) {
        post.copy(id = nextId++)
      } else {
        nextId = maxOf(nextId, post.id + 1L)
        post
      }
    }
    return (existing + normalizedAdditions).takeLast(MAX_SOCIAL_POSTS)
  }

  private fun createInitialPoliticalProfile(
    playerId: Long,
    request: CharacterCreationRequest,
  ): PoliticalProfile =
    when (request.scenario) {
      StartingScenario.POLITICAL_DYNASTY -> PoliticalProfile(
        characterId = playerId,
        politicalInfluence = 18,
        publicTrust = 55,
        politicalReputation = 60,
        politicalConnections = 22,
        politicalExperience = 1,
      )
      StartingScenario.CIVIC_ACTIVIST -> PoliticalProfile(
        characterId = playerId,
        politicalInfluence = 10,
        publicTrust = 58,
        politicalReputation = 55,
        politicalConnections = 12,
      )
      else -> PoliticalProfile(characterId = playerId)
    }

  private fun EventDefinition.toPendingPrompt(): PendingEventPrompt =
    PendingEventPrompt(
      eventId = id,
      title = title,
      description = description,
      category = category,
      sourceType = sourceType,
      choices = choices,
    )

  private data class AutoResolvedEvent(
    val updatedPlayer: Character,
    val updatedPolitics: PoliticalProfile,
    val eventRecord: LifeEventRecord,
    val newsItem: NewsItem?,
    val fameDelta: Int = 0,
    val notorietyDelta: Int = 0,
    val heatDelta: Int = 0,
    val storyFlag: String? = null,
    val deferredTrigger: DeferredEventTrigger? = null,
  )

  private fun autoResolveEvent(
    eventDef: EventDefinition,
    player: Character,
    politicalProfile: PoliticalProfile,
    date: SimDate,
    country: CountryConfig,
    seqNo: Long,
    newsId: Long,
    rng: DeterministicRng,
  ): AutoResolvedEvent {
    val eligibleChoices = eventDef.choices.filter { choice ->
      player.traits.intelligence >= choice.minIntelligence &&
        player.traits.charisma >= choice.minCharisma &&
        player.cash >= choice.minCash
    }
    val chosen: EventChoice? = when {
      eligibleChoices.isNotEmpty() -> rng.pick(eligibleChoices)
      eventDef.choices.isNotEmpty() -> eventDef.choices.first()
      else -> null
    }

    if (chosen == null) {
      return AutoResolvedEvent(
        updatedPlayer = player,
        updatedPolitics = politicalProfile,
        eventRecord = LifeEventRecord(
          id = seqNo,
          sequenceNo = seqNo,
          year = date.year,
          month = date.month,
          day = date.day,
          category = eventDef.category,
          title = eventDef.title,
          description = eventDef.description,
          isMajor = eventDef.category == EventCategory.LIFE_MILESTONE,
          isPolitical = eventDef.category == EventCategory.POLITICAL,
        ),
        newsItem = null,
      )
    }

    val (conseqPlayer, nextPolitics) = characterEngine.applyConsequence(
      player = player,
      politicalProfile = politicalProfile,
      consequence = chosen.consequence,
    )
    val nextPlayer = if (conseqPlayer.isAlive && conseqPlayer.health <= 0) {
      conseqPlayer.copy(
        isAlive = false,
        deathYear = date.year,
        health = 0,
        stress = 0,
        monthlyIncome = 0L,
        occupationId = null,
        occupationTitle = "Deceased",
      )
    } else {
      conseqPlayer
    }

    val deltaSummary = characterEngine.buildDeltaSummary(chosen.consequence, country.currency)
    val record = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = eventDef.category,
      title = eventDef.title,
      description = chosen.consequence.outcomeLog,
      choiceMade = chosen.label,
      deltaSummary = deltaSummary,
      isMajor = eventDef.category == EventCategory.LIFE_MILESTONE || eventDef.category == EventCategory.POLITICAL,
      isPolitical = eventDef.category == EventCategory.POLITICAL,
      isNews = chosen.consequence.newsHeadline != null,
    )
    val newsItem = chosen.consequence.newsHeadline?.let { headline ->
      NewsItem(
        id = newsId,
        year = date.year,
        month = date.month,
        countryId = country.id,
        category = eventDef.category.label,
        headline = headline,
        summary = chosen.consequence.outcomeLog,
        impactTag = if (eventDef.category == EventCategory.POLITICAL) "POLITICS" else "COMMUNITY",
      )
    }
    val deferred = chosen.consequence.scheduleDeferredEventId?.let { targetId ->
      val delay = chosen.consequence.deferredDelayYears.coerceAtLeast(1)
      DeferredEventTrigger(
        id = "def_${targetId}_${date.year}",
        triggerYear = date.year + delay,
        eventId = targetId,
        category = eventDef.category,
        title = eventDef.title,
        contextTag = chosen.id,
        originSummary = "Triggered in ${date.year}",
      )
    }
    return AutoResolvedEvent(
      updatedPlayer = nextPlayer,
      updatedPolitics = nextPolitics,
      eventRecord = record,
      newsItem = newsItem,
      fameDelta = chosen.consequence.fameDelta,
      notorietyDelta = chosen.consequence.notorietyDelta,
      heatDelta = chosen.consequence.heatDelta,
      storyFlag = chosen.consequence.setStoryFlag,
      deferredTrigger = deferred,
    )
  }

  private fun mergeWithLatestAchievements(existing: List<AchievementRecord>): List<AchievementRecord> {
    val catalog = buildInitialAchievements()
    if (existing.isEmpty()) return catalog
    val byCode = existing.associateBy { it.code }
    return catalog.map { base -> byCode[base.code] ?: base }
  }

  private fun evaluateAchievements(
    achievements: List<AchievementRecord>,
    player: Character,
    politicalProfile: PoliticalProfile,
    educationHistory: List<EducationRecord>,
    relationships: List<RelationshipRecord>,
    examRecords: List<com.lifeverse.core.model.ExamRecord>,
    businesses: List<com.lifeverse.core.model.BusinessRecord>,
    properties: List<PropertyRecord>,
    country: CountryConfig,
    currentDate: SimDate,
    nextSeqStart: Long,
    relocatedAbroad: Boolean = false,
    dynastyState: DynastyState = DynastyState(),
    criminalProfile: com.lifeverse.core.model.CriminalProfile = com.lifeverse.core.model.CriminalProfile(),
    prisonState: com.lifeverse.core.model.PrisonState = com.lifeverse.core.model.PrisonState(),
    fameProfile: com.lifeverse.core.model.FameProfile = com.lifeverse.core.model.FameProfile(),
    vehicles: List<com.lifeverse.core.model.VehicleRecord> = emptyList(),
    luxuryAssets: List<com.lifeverse.core.model.LuxuryAssetRecord> = emptyList(),
    childhoodProfile: com.lifeverse.core.model.ChildhoodProfile = com.lifeverse.core.model.ChildhoodProfile(),
  ): Pair<List<AchievementRecord>, List<LifeEventRecord>> {
    val age = player.ageAt(currentDate)
    val wealthTarget = (100_000.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val tycoonTarget = (1_000_000.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val passedIds = examRecords.filter { it.passed }.map { it.examId }.toSet()

    var seq = nextSeqStart
    val unlockEvents = mutableListOf<LifeEventRecord>()

    val updated = achievements.map { ach ->
      if (ach.isUnlocked) {
        ach
      } else {
        val unlockedNow = when (ach.code) {
          ACH_FIRST_STEPS -> age >= 1
          ACH_SCHOOL_DAYS -> player.educationStage.rank >= EducationStage.PRIMARY.rank
          ACH_GRADUATE -> age >= 18 && educationHistory.any { it.stage == EducationStage.SECONDARY && it.completed }
          ACH_CIVIC_VOICE -> politicalProfile.isActiveInPolitics || politicalProfile.politicalInfluence >= 12
          ACH_WEALTH_MILESTONE -> player.netWorth() >= wealthTarget
          ACH_CAREER_BUILDER -> player.workExperienceYears >= 5
          ACH_FAMILY_BOND -> age >= 10 && relationships.any { it.targetAlive && it.closeness >= 92 }
          ACH_CENTENARIAN -> player.isAlive && age >= 100
          ACH_EXAM_ACE -> passedIds.isNotEmpty()
          ACH_GLOBAL_PHYSICIAN -> (
            ("USMLE_STEP_2" in passedIds || "PLAB_2" in passedIds || "AMC_CLINICAL" in passedIds) &&
              (player.occupationId in MEDICAL_DOCTOR_PROFESSION_IDS)
            )
          ACH_ENTREPRENEUR -> businesses.isNotEmpty()
          ACH_M_AND_A_EXIT -> businesses.any { it.status == BusinessEngine.STATUS_ACQUIRED }
          ACH_TYCOON -> player.netWorth() >= tycoonTarget
          ACH_PROPERTY_MOGUL -> properties.size >= 2
          ACH_WORLD_TRAVELER -> relocatedAbroad
          ACH_GEN_DYNASTY -> dynastyState.generationNumber >= 2
          ACH_MULTI_GEN_LEGACY -> dynastyState.generationNumber >= 3
          ACH_CLUB_CAPTAIN -> childhoodProfile.clubs.any { it.competitionsWon >= 3 }
          ACH_SUPERSTAR -> fameProfile.fameScore >= 75
          ACH_BRAND_ICON -> fameProfile.activeBrandDeals.isNotEmpty()
          ACH_GARAGE_FLEET -> vehicles.size >= 2
          ACH_COLLECTOR -> luxuryAssets.size >= 2
          ACH_SYNDICATE_BOSS -> criminalProfile.criminalRank >= 4
          ACH_REHABILITATED -> criminalProfile.rehabilitationScore >= 50 || (criminalProfile.criminalRecords.isNotEmpty() && !criminalProfile.hasActiveConvictionRecord)
          ACH_PRISON_SCHOLAR -> prisonState.completedPrograms.size >= 2
          else -> false
        }
        if (unlockedNow) {
          unlockEvents.add(
            LifeEventRecord(
              id = seq,
              sequenceNo = seq++,
              year = currentDate.year,
              month = currentDate.month,
              day = currentDate.day,
              category = EventCategory.LIFE_MILESTONE,
              title = "Achievement Unlocked: ${ach.title}",
              description = ach.description,
              isMajor = ach.code in MAJOR_ACHIEVEMENTS,
            )
          )
          ach.copy(isUnlocked = true, unlockedYear = currentDate.year)
        } else {
          ach
        }
      }
    }

    return updated to unlockEvents
  }

  private fun buildInitialAchievements(): List<AchievementRecord> =
    listOf(
      AchievementRecord(ACH_FIRST_STEPS, "First Steps", "Completed your first year of life.", "Milestone"),
      AchievementRecord(ACH_SCHOOL_DAYS, "School Days", "Started formal primary education.", "Education"),
      AchievementRecord(ACH_CLUB_CAPTAIN, "Campus Captain", "Won 3+ competitions to become captain of a school or university club.", "Education"),
      AchievementRecord(ACH_GRADUATE, "Graduate", "Completed secondary school and unlocked adult pathways.", "Education"),
      AchievementRecord(ACH_EXAM_ACE, "Exam Qualifier", "Cleared a competitive entrance or licensing exam.", "Education"),
      AchievementRecord(ACH_GLOBAL_PHYSICIAN, "Global Physician", "Cleared an international medical board (USMLE/PLAB/AMC) and practiced medicine.", "Career"),
      AchievementRecord(ACH_CAREER_BUILDER, "Seasoned Professional", "Accumulated 5 years of active work experience.", "Career"),
      AchievementRecord(ACH_ENTREPRENEUR, "Founder", "Incorporated your own company.", "Business"),
      AchievementRecord(ACH_M_AND_A_EXIT, "Strategic Exit", "Completed a corporate acquisition buyout deal.", "Business"),
      AchievementRecord(ACH_WEALTH_MILESTONE, "Wealth Milestone", "Built net worth exceeding the \$100K USD local equivalent.", "Finance"),
      AchievementRecord(ACH_TYCOON, "Millionaire Tycoon", "Built net worth exceeding the \$1M USD local equivalent.", "Finance"),
      AchievementRecord(ACH_PROPERTY_MOGUL, "Property Portfolio", "Owned at least two real estate properties simultaneously.", "Real Estate"),
      AchievementRecord(ACH_GARAGE_FLEET, "Car Collector", "Owned two or more vehicles in your personal garage.", "Lifestyle"),
      AchievementRecord(ACH_COLLECTOR, "Luxury Connoisseur", "Acquired multiple luxury timepieces, art, or collectibles.", "Lifestyle"),
      AchievementRecord(ACH_SUPERSTAR, "National Icon", "Built Celebrity Fame above 75% across media and social feeds.", "Fame"),
      AchievementRecord(ACH_BRAND_ICON, "Brand Ambassador", "Signed an official commercial brand partnership.", "Fame"),
      AchievementRecord(ACH_FAMILY_BOND, "Deep Family Roots", "Nurtured an extraordinary lifelong bond with a loved one.", "Social"),
      AchievementRecord(ACH_GEN_DYNASTY, "Torchbearer", "Continued the family lineage into Generation II.", "Dynasty"),
      AchievementRecord(ACH_MULTI_GEN_LEGACY, "Three-Generation Dynasty", "Guided your bloodline and assets through 3+ generations.", "Dynasty"),
      AchievementRecord(ACH_WORLD_TRAVELER, "Global Citizen", "Relocated internationally on a skilled or investor visa.", "World"),
      AchievementRecord(ACH_CIVIC_VOICE, "Civic Voice", "Became actively engaged in public and civic affairs.", "Politics"),
      AchievementRecord(ACH_SYNDICATE_BOSS, "Underworld Boss", "Rose to Underboss or Kingpin in the criminal underworld.", "Crime"),
      AchievementRecord(ACH_PRISON_SCHOLAR, "Behind-Bars Scholar", "Completed multiple rehabilitation & education programs inside prison.", "Crime"),
      AchievementRecord(ACH_REHABILITATED, "Clean Slate", "Rehabilitated or expunged a past criminal record cleanly.", "Crime"),
      AchievementRecord(ACH_CENTENARIAN, "Centenarian", "Celebrated your 100th birthday.", "Milestone"),
    )

  companion object {
    const val SAVE_VERSION: Int = 2
    const val MAX_RECENT_EVENTS: Int = 60
    const val MAX_RECENT_NEWS: Int = 40
    const val MAX_SOCIAL_POSTS: Int = 50

    const val ACH_FIRST_STEPS: String = "FIRST_STEPS"
    const val ACH_SCHOOL_DAYS: String = "SCHOOL_DAYS"
    const val ACH_GRADUATE: String = "GRADUATE"
    const val ACH_EXAM_ACE: String = "EXAM_ACE"
    const val ACH_GLOBAL_PHYSICIAN: String = "GLOBAL_PHYSICIAN"
    const val ACH_CIVIC_VOICE: String = "CIVIC_VOICE"
    const val ACH_WEALTH_MILESTONE: String = "WEALTH_MILESTONE"
    const val ACH_TYCOON: String = "TYCOON"
    const val ACH_CAREER_BUILDER: String = "CAREER_BUILDER"
    const val ACH_ENTREPRENEUR: String = "ENTREPRENEUR"
    const val ACH_M_AND_A_EXIT: String = "M_AND_A_EXIT"
    const val ACH_PROPERTY_MOGUL: String = "PROPERTY_MOGUL"
    const val ACH_FAMILY_BOND: String = "FAMILY_BOND"
    const val ACH_WORLD_TRAVELER: String = "WORLD_TRAVELER"
    const val ACH_CENTENARIAN: String = "CENTENARIAN"
    const val ACH_GEN_DYNASTY: String = "GEN_DYNASTY"
    const val ACH_MULTI_GEN_LEGACY: String = "MULTI_GEN_LEGACY"
    const val ACH_CLUB_CAPTAIN: String = "CLUB_CAPTAIN"
    const val ACH_SUPERSTAR: String = "SUPERSTAR"
    const val ACH_BRAND_ICON: String = "BRAND_ICON"
    const val ACH_GARAGE_FLEET: String = "GARAGE_FLEET"
    const val ACH_COLLECTOR: String = "COLLECTOR"
    const val ACH_SYNDICATE_BOSS: String = "SYNDICATE_BOSS"
    const val ACH_REHABILITATED: String = "REHABILITATED"
    const val ACH_PRISON_SCHOLAR: String = "PRISON_SCHOLAR"

    private val MAJOR_ACHIEVEMENTS = setOf(
      ACH_GRADUATE,
      ACH_GLOBAL_PHYSICIAN,
      ACH_ENTREPRENEUR,
      ACH_M_AND_A_EXIT,
      ACH_WEALTH_MILESTONE,
      ACH_TYCOON,
      ACH_WORLD_TRAVELER,
      ACH_CENTENARIAN,
      ACH_GEN_DYNASTY,
      ACH_MULTI_GEN_LEGACY,
      ACH_SUPERSTAR,
    )

    private val MEDICAL_DOCTOR_PROFESSION_IDS = setOf(
      "prof_physician",
      "prof_surgeon",
      "prof_pediatrician",
      "prof_psychiatrist",
    )
  }
}
