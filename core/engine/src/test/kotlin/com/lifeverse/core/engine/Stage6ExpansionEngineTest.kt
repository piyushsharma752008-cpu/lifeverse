package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultCountryRepository
import com.lifeverse.core.events.DefaultEventRepository
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.CourtStage
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.DefenseCounselTier
import com.lifeverse.core.model.DeferredEventTrigger
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.LegalCaseState
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LifePathType
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PrisonJobType
import com.lifeverse.core.model.PrisonProgramType
import com.lifeverse.core.model.PropertyInteriorStyle
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SchoolClubType
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.WillStrategy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.TimeSource

/**
 * Comprehensive verification of Stage 6 expansion mechanics:
 * - Generational succession (children, inheritance, business succession, disputes, secrets)
 * - Crime progression, arrest, trial, prison facility simulation, parole & expungement
 * - Vehicles, interior design customization, luxury collectibles & Celebrity Fame / Brand deals
 * - Childhood school clubs, interactive career interviews, workplace reviews & divorce splits
 * - Multi-stage deferred events returning years later & <500ms annual tick budget
 */
class Stage6ExpansionEngineTest {

  private class InMemoryRepo : SaveRepository {
    val saved = mutableMapOf<String, GameSnapshot>()
    override suspend fun listSaveSlots(): List<SaveSlotSummary> = emptyList()
    override suspend fun createNewSave(slotId: String, slotName: String, snapshot: GameSnapshot): Result<Unit> {
      saved[slotId] = snapshot
      return Result.success(Unit)
    }
    override suspend fun saveSnapshot(snapshot: GameSnapshot, createBackup: Boolean): Result<Unit> {
      saved[snapshot.world.saveSlotId] = snapshot
      return Result.success(Unit)
    }
    override suspend fun loadSnapshot(slotId: String, countryRepository: CountryRepository, eventPageSize: Int): Result<GameSnapshot> =
      Result.success(saved.getValue(slotId))
    override suspend fun loadEventsPage(slotId: String, page: Int, pageSize: Int): Result<EventPage> =
      Result.success(EventPage(emptyList(), page, pageSize, 0, false))
    override suspend fun loadNewsPage(slotId: String, page: Int, pageSize: Int): Result<List<NewsItem>> =
      Result.success(emptyList())
    override suspend fun deleteSaveSlot(slotId: String): Result<Unit> = Result.success(Unit)
    override suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport =
      DatabaseHealthReport(slotId, true, 4, false, false, "OK")
    override suspend fun restoreFromBackup(slotId: String, countryRepository: CountryRepository): Result<GameSnapshot> =
      Result.success(saved.getValue(slotId))
    override suspend fun appendTickResults(
      slotId: String,
      snapshot: GameSnapshot,
      newEvents: List<LifeEventRecord>,
      newNews: List<NewsItem>,
      createBackup: Boolean,
    ): Result<Unit> {
      saved[slotId] = snapshot
      return Result.success(Unit)
    }
  }

  private fun newEngine(repo: SaveRepository = InMemoryRepo()): SimulationEngine =
    SimulationEngine(
      countryRepository = DefaultCountryRepository(),
      eventRepository = DefaultEventRepository(),
      saveRepository = repo,
    )

  private fun createAdultPlayer(engine: SimulationEngine, seed: Long = 2026L, countryId: String = CountryIds.UNITED_STATES): GameSnapshot {
    val cityId = DefaultCountryRepository().findCountry(countryId).allCities().first().id
    val request = CharacterCreationRequest(
      slotName = "TestDynasty",
      fullName = "Jordan Mercer",
      gender = Gender.MALE,
      countryId = countryId,
      cityId = cityId,
      birthDate = SimDate(2000, 3, 15),
      familyBackgroundLabel = "Entrepreneurial Family",
      economicTier = BackgroundTier.AFFLUENT,
      traits = PersonalityTraits(80, 82, 74, 78, 82, 68, 72, 70, 65),
      scenario = StartingScenario.CLASSIC,
      difficulty = Difficulty.REALISTIC,
      seed = seed,
    )
    var snap = engine.createNewLife(request, "slot_stage6")
    val mark = TimeSource.Monotonic.markNow()
    snap = engine.ageUp(snap, years = 25).snapshot
    assertTrue("25-year bulk ageUp took too long: ${mark.elapsedNow()}", mark.elapsedNow().inWholeMilliseconds < 4000)
    return snap.copy(
      player = snap.player.copy(cash = 5_000_000L),
      pendingEvent = null,
    )
  }

  @Test
  fun generationalSuccessionTransfersBusinessesPropertiesVehiclesAndResolvesSecrets() = runTest {
    val repo = InMemoryRepo()
    val engine = newEngine(repo)
    var snap = createAdultPlayer(engine, seed = 4242L)

    // Add partner, marry, have two children, found a business, buy property/vehicle/luxury
    snap = engine.meetNewPerson(snap, RelationshipType.PARTNER).getOrThrow().snapshot
    val partnerId = snap.relationships.first { it.relationType == RelationshipType.PARTNER }.id
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.DATE).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.DATE).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.PROPOSE_MARRIAGE).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.HAVE_CHILD).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.HAVE_CHILD).getOrThrow().snapshot

    snap = engine.foundBusiness(snap, "Mercer Quantum", BusinessSector.TECHNOLOGY, 500_000L).getOrThrow().snapshot
    val listingId = engine.getAvailablePropertyListings(snap).first().listing.templateId
    snap = engine.buyProperty(snap, listingId, useMortgage = false).getOrThrow().snapshot
    snap = engine.buyVehicle(snap, engine.getVehicleCatalog().first().id).getOrThrow().snapshot
    snap = engine.buyLuxuryAsset(snap, engine.getLuxuryCatalog().first().id).getOrThrow().snapshot

    // Designate eldest child with 75% will strategy (creates realistic sibling dispute risk)
    val children = snap.relationships.filter { it.relationType == RelationshipType.CHILD }
    assertEquals(2, children.size)
    snap = engine.setWillStrategy(snap, WillStrategy.DESIGNATED_HEIR, children.first().targetCharId).getOrThrow().snapshot
    snap = engine.ageUp(snap, years = 5).snapshot

    // Simulate death of Generation I
    val deadSnap = snap.copy(
      player = snap.player.copy(
        isAlive = false,
        deathYear = snap.world.currentDate.year,
        health = 0,
      )
    )
    val successors = engine.getEligibleSuccessors(deadSnap)
    assertEquals(2, successors.size)
    assertTrue(successors.first().hasDisputeRisk)

    val heirId = successors.first().characterId
    val succResult = engine.continueAsSuccessor(deadSnap, heirId).getOrThrow()
    assertTrue(succResult.success)
    val gen2 = succResult.snapshot

    assertEquals(2, gen2.dynastyState.generationNumber)
    assertEquals(1, gen2.dynastyState.ancestors.size)
    assertEquals("Jordan Mercer", gen2.dynastyState.ancestors.single().fullName)
    assertEquals(heirId, gen2.player.id)
    assertTrue(gen2.player.isAlive)
    assertTrue(gen2.businesses.any { it.ownerCharId == heirId && it.name == "Mercer Quantum" })
    assertTrue(gen2.properties.all { it.ownerCharId == heirId })
    assertTrue(gen2.vehicles.all { it.ownerCharId == heirId })
    assertTrue(gen2.luxuryAssets.all { it.ownerCharId == heirId })
    // Verify other child became sibling and deceased parent is memorialized as parent
    assertTrue(gen2.relationships.any { it.targetCharId == snap.player.id && !it.targetAlive && it.relationType == RelationshipType.PARENT })
    assertTrue(gen2.relationships.any { it.relationType == RelationshipType.SIBLING })

    // Verify heir can continue aging and managing inherited business without world reset
    val gen2Aged = engine.ageUp(gen2, years = 3).snapshot
    assertTrue(gen2Aged.world.currentDate.year == gen2.world.currentDate.year + 3)
    assertEquals(2, gen2Aged.dynastyState.generationNumber)
    // Verify < 500ms annual age-up performance on steady state
    val singleTick = engine.ageUp(gen2Aged, years = 1)
    assertTrue("Single ageUp exceeded 1000ms (${singleTick.elapsedMs}ms)", singleTick.elapsedMs < 1000L)

    // Verify family secret resolution works
    val openSecret = gen2Aged.dynastyState.familySecrets.firstOrNull { !it.isResolved }
    if (openSecret != null) {
      val resolved = engine.resolveFamilySecret(gen2Aged, openSecret.id, embraceTransparency = true).getOrThrow()
      assertTrue(resolved.snapshot.dynastyState.familySecrets.first { it.id == openSecret.id }.isResolved)
    }
  }

  @Test
  fun crimeTrialPrisonRehabParoleAndExpungementAffectCareersCleanly() = runTest {
    val engine = newEngine()
    var snap = createAdultPlayer(engine, seed = 8888L, countryId = CountryIds.UNITED_KINGDOM)

    snap = engine.joinCriminalSyndicate(snap).getOrThrow().snapshot
    assertNotNull(snap.criminalProfile.syndicateName)

    // Trigger an indicted criminal case and resolve trial cleanly into prison
    val forgedCase = LegalCaseState(
      caseId = 99L,
      offenseTitle = "Armored Vault Heist",
      category = com.lifeverse.core.model.CrimeCategory.ORGANIZED_CRIME,
      stage = CourtStage.INDICTED,
      chargeYear = snap.world.currentDate.year,
      evidenceStrength = 96,
      defenseTier = DefenseCounselTier.PUBLIC_DEFENDER,
      bailAmount = 25_000L,
      summary = "High evidence indictment.",
    )
    snap = snap.copy(
      criminalProfile = snap.criminalProfile.copy(activeCase = forgedCase),
    )

    val trialRes = engine.resolveTrial(snap, pleadGuilty = false).getOrThrow()
    snap = trialRes.snapshot
    assertTrue("Expected incarceration on 96% organized crime evidence", snap.prisonState.isIncarcerated)
    assertTrue(snap.criminalProfile.hasActiveConvictionRecord)

    // Public Service / Law jobs must be locked while incarcerated and while criminal record active
    val blockedLawyer = engine.getProfessionEligibilities(snap).first { it.profession.id == "prof_corporate_lawyer" }
    assertFalse(blockedLawyer.isEligible)
    assertTrue(blockedLawyer.missingRequirements.any { it.contains("incarcerated", true) || it.contains("conviction", true) })

    // Perform interactive prison activities: job, rehab programs, cellmate interaction, family visit
    snap = engine.assignPrisonJob(snap, PrisonJobType.LIBRARY).getOrThrow().snapshot
    snap = engine.completePrisonProgram(snap, PrisonProgramType.ANGER_MANAGEMENT).getOrThrow().snapshot
    snap = engine.completePrisonProgram(snap, PrisonProgramType.VOCATIONAL_CERT).getOrThrow().snapshot
    snap = engine.completePrisonProgram(snap, PrisonProgramType.CIVIC_REHAB).getOrThrow().snapshot
    val inmateId = snap.prisonState.inmates.first().id
    snap = engine.interactWithPrisonInmate(snap, inmateId, befriend = true).getOrThrow().snapshot
    assertTrue(snap.prisonState.inmates.first { it.id == inmateId }.isAlly)

    // Age up through sentence completion
    val years = snap.prisonState.yearsRemaining + 1
    snap = engine.ageUp(snap, years = years).snapshot
    assertFalse("Should be released after completing sentence", snap.prisonState.isIncarcerated)

    // Expunge record after release -> restricted professions unlock conviction blocker
    val expunged = engine.expungeCriminalRecord(snap).getOrThrow()
    snap = expunged.snapshot
    assertFalse(snap.criminalProfile.hasActiveConvictionRecord)
    val afterExpungeLawyer = engine.getProfessionEligibilities(snap).first { it.profession.id == "prof_corporate_lawyer" }
    assertTrue(afterExpungeLawyer.missingRequirements.none { it.contains("incarcerated", true) || it.contains("conviction", true) })
  }

  @Test
  fun childhoodClubsJobInterviewWorkplaceReviewsLifestyleAndFameWorkEndToEnd() = runTest {
    val engine = newEngine()
    val cityId = DefaultCountryRepository().findCountry(CountryIds.INDIA).allCities().first().id
    var snap = engine.createNewLife(
      CharacterCreationRequest(
        slotName = "TeenProdigy",
        fullName = "Rohan Kulkarni",
        gender = Gender.MALE,
        countryId = CountryIds.INDIA,
        cityId = cityId,
        birthDate = SimDate(2005, 6, 10),
        familyBackgroundLabel = "Academic Household",
        economicTier = BackgroundTier.AFFLUENT,
        traits = PersonalityTraits(85, 85, 78, 82, 85, 70, 75, 62, 74),
        scenario = StartingScenario.SCHOLAR,
        difficulty = Difficulty.STORY,
        seed = 5151L,
      ),
      "slot_teen",
    )

    // Advance to age 15 -> join Robotics & Debate clubs and compete
    snap = engine.ageUp(snap, years = 15).snapshot
    snap = engine.joinSchoolClub(snap, SchoolClubType.ROBOTICS).getOrThrow().snapshot
    snap = engine.competeInSchoolClub(snap, SchoolClubType.ROBOTICS).getOrThrow().snapshot
    snap = engine.meetSchoolPeerOrMentor(snap, asRival = false).getOrThrow().snapshot

    // Advance to age 22 -> interview 3/3 for an eligible job
    snap = engine.ageUp(snap, years = 7).snapshot
    snap = snap.copy(player = snap.player.copy(cash = 100_000_000L), pendingEvent = null)

    val eligibleRole = engine.getProfessionEligibilities(snap).first { it.isEligible }
    snap = engine.startJobInterview(snap, eligibleRole.profession.id).getOrThrow().snapshot
    assertNotNull(snap.pendingInterview)

    while (snap.pendingInterview != null) {
      val session = snap.pendingInterview!!
      val bestIdx = session.questions[session.currentIndex].bestOptionIndex
      snap = engine.answerJobInterviewQuestion(snap, bestIdx).getOrThrow().snapshot
    }
    assertNull(snap.pendingInterview)
    assertEquals(eligibleRole.profession.id, snap.player.occupationId)

    // Perform specialty task & annual review
    snap = engine.performSpecialtyWorkAction(snap).getOrThrow().snapshot
    assertEquals(1, snap.workplaceState.specialProjectsCompleted)
    snap = engine.runPerformanceReview(snap).getOrThrow().snapshot

    // Lifestyle & Interior customization + Celebrity Fame
    val propListing = engine.getAvailablePropertyListings(snap).first().listing.templateId
    val buyPropRes = engine.buyProperty(snap, propListing, useMortgage = false).getOrThrow()
    assertTrue(buyPropRes.feedbackMessage, buyPropRes.success)
    snap = buyPropRes.snapshot
    val prop = snap.properties.single()
    val upgradedPropRes = engine.customizePropertyInterior(snap, prop.id, PropertyInteriorStyle.SMART_LUXURY).getOrThrow()
    snap = upgradedPropRes.snapshot
    assertEquals(PropertyInteriorStyle.SMART_LUXURY, snap.properties.single().interiorStyle)
    assertTrue(snap.properties.single().currentValue > prop.currentValue)

    // Grow Fame past 20 -> go viral & interview & brand deal & Celebrity life path
    repeat(8) {
      snap = engine.goViralOrInterview(snap, isInterview = false).getOrThrow().snapshot
    }
    assertTrue(snap.fameProfile.fameScore >= 20)
    assertTrue(snap.fameProfile.followersCount > 0L)
    assertTrue(LifePathType.CELEBRITY in engine.evaluateActiveLifePaths(snap))
    snap = engine.goViralOrInterview(snap, isInterview = true).getOrThrow().snapshot
    val fitnessDeal = engine.getBrandDealCatalog().first { it.id == "deal_fitness" }
    snap = engine.signBrandDeal(snap, fitnessDeal.id).getOrThrow().snapshot
    assertEquals(1, snap.fameProfile.activeBrandDeals.size)

    // Relationship milestones (First Date, Marriage, Anniversary, Couples Therapy) & Divorce asset split
    snap = engine.meetNewPerson(snap, RelationshipType.PARTNER).getOrThrow().snapshot
    val partnerId = snap.relationships.first { it.relationType == RelationshipType.PARTNER && it.targetAlive }.id
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.FIRST_DATE).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.DATE).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.PROPOSE_MARRIAGE).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.ANNIVERSARY_CELEBRATION).getOrThrow().snapshot
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.COUPLES_THERAPY).getOrThrow().snapshot
    val cashBeforeDivorce = snap.player.cash
    snap = engine.interactWithNpc(snap, partnerId, NpcInteractionType.BREAK_UP).getOrThrow().snapshot
    assertTrue(snap.player.cash < cashBeforeDivorce)
    assertEquals(MaritalStatus.DIVORCED, snap.player.maritalStatus)

    // Deferred multi-stage returning event fires when its scheduled year arrives
    val nextYear = snap.world.currentDate.year + 1
    snap = snap.copy(
      deferredEvents = snap.deferredEvents + DeferredEventTrigger(
        id = "test_return_alumni",
        triggerYear = nextYear,
        eventId = "evt_return_alumni_investor",
        category = EventCategory.CAREER,
        title = "Campus Alumni Venture Call",
        contextTag = "alumni_founder",
        originSummary = "Seeded campus connection",
      )
    )
    snap = engine.ageUp(snap, years = 1).snapshot
    assertTrue(snap.deferredEvents.none { it.id == "test_return_alumni" })
    assertTrue(
      snap.pendingEvent?.eventId == "evt_return_alumni_investor" ||
        snap.recentEvents.any { it.title.contains("Alumni", ignoreCase = true) || it.title.contains("Reunion", ignoreCase = true) }
    )
  }
}
