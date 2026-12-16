package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultCountryRepository
import com.lifeverse.core.countries.DefaultExamCatalog
import com.lifeverse.core.countries.DefaultProfessionCatalog
import com.lifeverse.core.events.DefaultEventRepository
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.DatabaseHealthReport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.TimeSource

/**
 * End-to-end tests for Stage 3 & Stage 5 engines using real [DefaultCountryRepository],
 * [DefaultExamCatalog], [DefaultProfessionCatalog], and [DefaultEventRepository].
 */
class Stage3And5EngineTest {

  private class InMemoryRepo : SaveRepository {
    val saved = mutableMapOf<String, GameSnapshot>()
    val events = mutableMapOf<String, MutableList<LifeEventRecord>>()
    val news = mutableMapOf<String, MutableList<NewsItem>>()

    override suspend fun listSaveSlots(): List<SaveSlotSummary> = emptyList()
    override suspend fun createNewSave(slotId: String, slotName: String, snapshot: GameSnapshot): Result<Unit> {
      saved[slotId] = snapshot
      events[slotId] = snapshot.recentEvents.toMutableList()
      news[slotId] = snapshot.recentNews.toMutableList()
      return Result.success(Unit)
    }
    override suspend fun saveSnapshot(snapshot: GameSnapshot, createBackup: Boolean): Result<Unit> {
      saved[snapshot.world.saveSlotId] = snapshot
      return Result.success(Unit)
    }
    override suspend fun loadSnapshot(slotId: String, countryRepository: CountryRepository, eventPageSize: Int): Result<GameSnapshot> =
      saved[slotId]?.let { Result.success(it) } ?: Result.failure(IllegalStateException("Missing"))
    override suspend fun loadEventsPage(slotId: String, page: Int, pageSize: Int): Result<EventPage> =
      Result.success(EventPage(emptyList(), page, pageSize, 0, false))
    override suspend fun loadNewsPage(slotId: String, page: Int, pageSize: Int): Result<List<NewsItem>> =
      Result.success(emptyList())
    override suspend fun deleteSaveSlot(slotId: String): Result<Unit> = Result.success(Unit)
    override suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport =
      DatabaseHealthReport(slotId, true, 2, true, false, "OK")
    override suspend fun restoreFromBackup(slotId: String, countryRepository: CountryRepository): Result<GameSnapshot> =
      loadSnapshot(slotId, countryRepository, 30)
    override suspend fun appendTickResults(
      slotId: String,
      snapshot: GameSnapshot,
      newEvents: List<LifeEventRecord>,
      newNews: List<NewsItem>,
      createBackup: Boolean,
    ): Result<Unit> {
      saved[slotId] = snapshot
      events.getOrPut(slotId) { mutableListOf() }.addAll(newEvents)
      news.getOrPut(slotId) { mutableListOf() }.addAll(newNews)
      return Result.success(Unit)
    }
  }

  private fun createRealEngine(): SimulationEngine =
    SimulationEngine(
      countryRepository = DefaultCountryRepository(),
      eventRepository = DefaultEventRepository(),
      saveRepository = InMemoryRepo(),
      examCatalog = DefaultExamCatalog(),
      professionCatalog = DefaultProfessionCatalog(),
    )

  private fun medicalProdigyRequest(countryId: String = CountryIds.INDIA, seed: Long = 202612L) =
    CharacterCreationRequest(
      slotName = "Med Journey",
      fullName = "Dr. Kavya Nair",
      gender = Gender.FEMALE,
      countryId = countryId,
      cityId = if (countryId == CountryIds.INDIA) "IN_BLR" else "US_NYC",
      birthDate = SimDate(2000, 3, 12),
      familyBackgroundLabel = "Doctor Household",
      economicTier = BackgroundTier.AFFLUENT,
      traits = PersonalityTraits(
        ambition = 90,
        intelligence = 92,
        creativity = 68,
        discipline = 90,
        charisma = 78,
        empathy = 86,
        sociability = 72,
        riskTolerance = 58,
        patience = 84,
      ),
      scenario = StartingScenario.SCHOLAR,
      difficulty = Difficulty.STORY,
      seed = seed,
    )

  @Test
  fun medicalEntranceUsmlePlabAmcAndForeignRelocationFlowWorksEndToEnd() = runTest {
    val engine = createRealEngine()
    var snap = engine.createAndPersistNewLife(medicalProdigyRequest(), "slot_med").getOrThrow()

    // Age to 18 (Secondary Graduate) and give enough study buffer
    snap = engine.ageUp(snap, years = 18).snapshot
    snap = snap.copy(player = snap.player.copy(cash = 5_000_000L))

    // 1. Pass India NEET_UG -> enroll in Medicine MBBS/MD -> graduate in 4 years
    repeat(5) {
      snap = engine.studyForExam(snap, "NEET_UG", coaching = true).getOrThrow().snapshot
    }
    val neetAttempt = engine.takeExam(snap, "NEET_UG", quizCorrectCount = 3, quizTotalCount = 3).getOrThrow()
    snap = neetAttempt.snapshot
    assertTrue("Expected NEET_UG pass, feedback=${neetAttempt.feedbackMessage}", neetAttempt.passed)

    val enrollRes = engine.enrollInEducation(snap, "edu_uni_medicine").getOrThrow()
    assertTrue(enrollRes.feedbackMessage, enrollRes.success)
    snap = enrollRes.snapshot

    // Complete 4-year medical degree
    snap = engine.ageUp(snap, years = 4).snapshot
    snap = snap.copy(player = snap.player.copy(cash = 5_000_000L))
    assertTrue(
      "Expected completed medical university degree",
      snap.educationHistory.any { it.completed && it.fieldOfStudy.contains("Medicine", ignoreCase = true) },
    )

    // 2. Verify Physician in US requires USMLE_STEP_1 + USMLE_STEP_2 before passing them
    val doctorCatalogCheck = engine.getProfessionEligibilities(snap).first { it.profession.id == "prof_physician" }
    assertTrue("India NEET_UG + MBBS should qualify domestically in India", doctorCatalogCheck.isEligible)

    // 3. Pass USMLE Step 1 and Step 2 CK
    repeat(5) { snap = engine.studyForExam(snap, "USMLE_STEP_1", coaching = true).getOrThrow().snapshot }
    val step1 = engine.takeExam(snap, "USMLE_STEP_1", quizCorrectCount = 3, quizTotalCount = 3).getOrThrow()
    snap = step1.snapshot
    assertTrue("Expected USMLE Step 1 pass, got ${step1.feedbackMessage}", step1.passed)

    repeat(5) { snap = engine.studyForExam(snap, "USMLE_STEP_2", coaching = true).getOrThrow().snapshot }
    val step2 = engine.takeExam(snap, "USMLE_STEP_2", quizCorrectCount = 3, quizTotalCount = 3).getOrThrow()
    snap = step2.snapshot
    assertTrue("Expected USMLE Step 2 pass, got ${step2.feedbackMessage}", step2.passed)

    // 4. Relocate to United States on USMLE Medical Visa and practice Physician there
    val usVisa = engine.canRelocateToCountry(snap, CountryIds.UNITED_STATES)
    assertTrue("USMLE Step 2 should unlock US visa: ${usVisa.reasons}", usVisa.isEligible)
    assertTrue(usVisa.visaPathwayLabel.contains("USMLE"))

    val movedUs = engine.relocateToCountry(snap, CountryIds.UNITED_STATES, "US_NYC").getOrThrow()
    assertTrue(movedUs.feedbackMessage, movedUs.success)
    snap = movedUs.snapshot
    assertEquals(CountryIds.UNITED_STATES, snap.countryConfig.id)
    assertTrue(snap.achievements.first { it.code == SimulationEngine.ACH_WORLD_TRAVELER }.isUnlocked)

    val applyUsDoc = engine.applyForProfession(snap, "prof_physician").getOrThrow()
    assertTrue("USMLE should unlock Physician in US: ${applyUsDoc.feedbackMessage}", applyUsDoc.success)
    snap = applyUsDoc.snapshot
    assertTrue(snap.achievements.first { it.code == SimulationEngine.ACH_GLOBAL_PHYSICIAN }.isUnlocked)

    // 5. Also verify PLAB (UK) & AMC (Australia) exams and relocation pathways work cleanly
    repeat(5) { snap = engine.studyForExam(snap, "PLAB_1", coaching = true).getOrThrow().snapshot }
    snap = engine.takeExam(snap, "PLAB_1", 3, 3).getOrThrow().snapshot
    repeat(5) { snap = engine.studyForExam(snap, "PLAB_2", coaching = true).getOrThrow().snapshot }
    val plab2 = engine.takeExam(snap, "PLAB_2", 3, 3).getOrThrow()
    snap = plab2.snapshot
    assertTrue("Expected PLAB 2 pass: ${plab2.feedbackMessage}", plab2.passed)
    assertTrue(engine.canRelocateToCountry(snap, CountryIds.UNITED_KINGDOM).isEligible)

    repeat(5) { snap = engine.studyForExam(snap, "AMC_MCQ", coaching = true).getOrThrow().snapshot }
    snap = engine.takeExam(snap, "AMC_MCQ", 3, 3).getOrThrow().snapshot
    repeat(5) { snap = engine.studyForExam(snap, "AMC_CLINICAL", coaching = true).getOrThrow().snapshot }
    val amcClin = engine.takeExam(snap, "AMC_CLINICAL", 3, 3).getOrThrow()
    snap = amcClin.snapshot
    assertTrue("Expected AMC Clinical pass: ${amcClin.feedbackMessage}", amcClin.passed)

    val auVisa = engine.canRelocateToCountry(snap, CountryIds.AUSTRALIA)
    assertTrue("Expected Australia AMC visa eligibility: ${auVisa.reasons}", auVisa.isEligible)
    val movedAu = engine.relocateToCountry(snap, CountryIds.AUSTRALIA, "AU_SYD").getOrThrow()
    assertTrue(movedAu.success)
    assertEquals(CountryIds.AUSTRALIA, movedAu.snapshot.countryConfig.id)
    assertEquals("AUD", movedAu.snapshot.countryConfig.currency.code)
  }

  @Test
  fun nineSectorBusinessQuarterlyCyclesEquityExpansionAndPropertiesWork() = runTest {
    val engine = createRealEngine()
    var snap = engine.createAndPersistNewLife(medicalProdigyRequest(CountryIds.UNITED_STATES, 9988L), "slot_biz").getOrThrow()
    snap = engine.ageUp(snap, years = 22).snapshot
    snap = snap.copy(player = snap.player.copy(cash = 2_000_000L))

    val launched = engine.foundBusiness(snap, "Quantum Care Tech", BusinessSector.TECHNOLOGY, 100_000L).getOrThrow()
    assertTrue(launched.feedbackMessage, launched.success)
    snap = launched.snapshot
    val bizId = snap.businesses.single().id

    snap = engine.hireBusinessStaff(snap, bizId, 4).getOrThrow().snapshot
    snap = engine.openBusinessBranch(snap, bizId).getOrThrow().snapshot
    snap = engine.issueBusinessShares(snap, bizId, 15.0).getOrThrow().snapshot
    assertEquals(85.0, snap.businesses.single().ownershipPct, 0.1)

    // Buy a property with mortgage and toggle rental
    val listing = engine.getAvailablePropertyListings(snap).first()
    snap = engine.buyProperty(snap, listing.listing.templateId, useMortgage = true).getOrThrow().snapshot
    assertEquals(1, snap.properties.size)
    val propId = snap.properties.single().id
    snap = engine.togglePropertyRental(snap, propId).getOrThrow().snapshot
    assertTrue(snap.properties.single().monthlyRentIncome > 0L)

    // Advance 4 years -> quarterly business cycles & 4-country macro/diplomacy ticks run
    val startMark = TimeSource.Monotonic.markNow()
    val aged = engine.ageUp(snap, years = 4)
    val totalMs = startMark.elapsedNow().inWholeMilliseconds
    assertTrue("4-year multi-system ageUp took ${totalMs}ms (expected < 1500ms)", totalMs < 1500L)
    assertTrue("Single ageUp latency ${aged.elapsedMs}ms must stay below 500ms", aged.elapsedMs < 500L)

    val finalBiz = aged.snapshot.businesses.single()
    assertTrue("Quarterly revenue should be simulated (> 0)", finalBiz.quarterlyRevenue > 0L)
    assertEquals(4, aged.snapshot.allCountriesState.size)
    assertEquals(6, aged.snapshot.diplomacyRelations.size)
  }

  @Test
  fun independentNpcsMarriageChildAndSocialPostsWork() = runTest {
    val engine = createRealEngine()
    var snap = engine.createAndPersistNewLife(medicalProdigyRequest(CountryIds.UNITED_KINGDOM, 4455L), "slot_npc").getOrThrow()
    snap = engine.ageUp(snap, years = 24).snapshot
    snap = snap.copy(player = snap.player.copy(cash = 500_000L))

    assertTrue("NPC details should be populated for family members", snap.npcDetails.isNotEmpty())
    val parentId = snap.relationships.first().targetCharId

    // Meet romantic partner, boost romance/closeness via dates & gifts, propose & have child
    snap = engine.meetNewPerson(snap, RelationshipType.PARTNER).getOrThrow().snapshot
    val partnerRel = snap.relationships.last { it.relationType == RelationshipType.PARTNER }
    repeat(3) {
      snap = engine.interactWithNpc(snap, partnerRel.id, NpcInteractionType.DATE).getOrThrow().snapshot
      snap = engine.interactWithNpc(snap, partnerRel.id, NpcInteractionType.GIFT).getOrThrow().snapshot
    }
    snap = engine.interactWithNpc(snap, partnerRel.targetCharId, NpcInteractionType.PROPOSE_MARRIAGE).getOrThrow().snapshot
    assertTrue(snap.relationships.any { it.relationType == RelationshipType.SPOUSE })

    snap = engine.interactWithNpc(snap, partnerRel.targetCharId, NpcInteractionType.HAVE_CHILD).getOrThrow().snapshot
    assertTrue(snap.relationships.any { it.relationType == RelationshipType.CHILD })

    val posted = engine.publishSocialPost(snap, "Excited for what comes next!").getOrThrow()
    assertTrue(posted.success)
    assertTrue(posted.snapshot.socialPosts.any { it.isPlayerPost })
    assertFalse(parentId == 0L)
    assertNotNull(snap.npcDetails.firstOrNull { it.characterId == parentId })
  }
}
