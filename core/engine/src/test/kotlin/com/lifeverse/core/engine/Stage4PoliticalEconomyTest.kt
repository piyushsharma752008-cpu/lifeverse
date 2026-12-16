package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultCountryRepository
import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.events.DefaultEventRepository
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SaveRepository
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.SubsidyCategory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verification tests for all Stage 4 Governance & Political Economy engines,
 * integrated into [SimulationEngine], [BusinessEngine], and [CareerEngine].
 */
class Stage4PoliticalEconomyTest {

  private class InMemoryStage4Repo : SaveRepository {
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
      saved[slotId]?.let { Result.success(it) } ?: Result.failure(IllegalStateException("Missing slot"))
    override suspend fun loadEventsPage(slotId: String, page: Int, pageSize: Int): Result<EventPage> =
      Result.success(EventPage(emptyList(), page, pageSize, 0, false))
    override suspend fun loadNewsPage(slotId: String, page: Int, pageSize: Int): Result<List<NewsItem>> =
      Result.success(emptyList())
    override suspend fun deleteSaveSlot(slotId: String): Result<Unit> = Result.success(Unit)
    override suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport =
      DatabaseHealthReport(slotId, true, 3, true, false, "OK")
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
      return Result.success(Unit)
    }
  }

  private fun createEngine(repo: InMemoryStage4Repo = InMemoryStage4Repo()): SimulationEngine =
    SimulationEngine(
      countryRepository = DefaultCountryRepository(),
      eventRepository = DefaultEventRepository(),
      saveRepository = repo,
    )

  private fun buildAdultPoliticalSnapshot(
    engine: SimulationEngine,
    countryId: String = CountryIds.INDIA,
    officeId: String? = null,
    asSupermajorityCoalition: Boolean = false,
  ): GameSnapshot {
    val birthDate = SimDate(1986, 4, 15)
    val countryRepo = DefaultCountryRepository()
    val countryCfg = countryRepo.findCountry(countryId)
    val selectedCityId = countryCfg.regions.first().cities.first().id
    val base = engine.createNewLife(
      CharacterCreationRequest(
        slotName = "Stage4 Test",
        fullName = "Rohan Kulkarni",
        gender = Gender.MALE,
        countryId = countryId,
        cityId = selectedCityId,
        birthDate = birthDate,
        familyBackgroundLabel = "Civic Legacy",
        economicTier = BackgroundTier.AFFLUENT,
        traits = PersonalityTraits(82, 85, 76, 80, 88, 72, 74, 65, 75),
        scenario = StartingScenario.SCHOLAR,
        difficulty = Difficulty.STORY,
        seed = 20260415L,
      ),
      slotId = "stage4_test",
    )
    val advanced = engine.ageUp(base, years = 36).snapshot
    val targetOffice = officeId?.let { id ->
      advanced.countryConfig.politicalOffices.firstOrNull { it.id == id }
    }
    val parties = if (asSupermajorityCoalition && advanced.parties.isNotEmpty()) {
      advanced.parties.mapIndexed { idx, p ->
        if (idx == 0) p.copy(isRuling = true, seatsNational = 420, popularityPct = 68.0)
        else p.copy(isRuling = false, seatsNational = 40, popularityPct = 10.0)
      }
    } else {
      advanced.parties
    }
    return advanced.copy(
      player = advanced.player.copy(
        cash = 500_000_000L,
        reputation = 82,
      ),
      parties = parties,
      politicalProfile = advanced.politicalProfile.copy(
        partyId = parties.firstOrNull()?.id,
        politicalInfluence = 85,
        publicTrust = 80,
        politicalReputation = 82,
        partyLoyalty = 84,
        publicApproval = 78,
        politicalConnections = 80,
        politicalExperience = 70,
        campaignExperience = 65,
        currentOfficeId = targetOffice?.id,
        currentOfficeTitle = targetOffice?.title,
        officeStartYear = targetOffice?.let { advanced.world.currentDate.year },
        officeTermEndYear = targetOffice?.let { advanced.world.currentDate.year + it.termYears },
      ),
    )
  }

  @Test
  fun compensationConflictsBlockSelfPayRaisesAndSalaryChangesAffectExpenditure() {
    val engine = createEngine()
    val snapshot = buildAdultPoliticalSnapshot(
      engine = engine,
      countryId = CountryIds.INDIA,
      officeId = "in_union_minister",
    )
    val compEngine = CompensationEngine(DefaultPoliticalEconomyCatalog())

    // Politician cannot arbitrarily raise Minister/Elected pay
    val selfRaiseResult = compEngine.proposeSalaryAdjustment(
      snapshot = snapshot,
      category = PublicServiceCategory.MINISTERS_ELECTED,
      adjustmentPct = 10.0,
    )
    assertFalse(selfRaiseResult.success)
    assertTrue(
      selfRaiseResult.snapshot.payCommissionProposals.any {
        it.targetCategory == PublicServiceCategory.MINISTERS_ELECTED && it.status == "REJECTED_CONFLICT"
      },
    )

    // Authorized Minister proposing Doctors pay hike submits to Independent Pay Commission in India
    val doctorProposal = compEngine.proposeSalaryAdjustment(
      snapshot = snapshot,
      category = PublicServiceCategory.GOVERNMENT_DOCTORS,
      adjustmentPct = 8.0,
    )
    assertTrue("Expected proposal creation to succeed: ${doctorProposal.feedbackMessage}", doctorProposal.success)
    assertTrue(
      doctorProposal.snapshot.payCommissionProposals.any {
        it.targetCategory == PublicServiceCategory.GOVERNMENT_DOCTORS && it.status == "PENDING_COMMISSION"
      },
    )

    // Verify public payroll spend increases when salary structure base rises
    val beforeTick = compEngine.processAnnualCompensationTick(
      snapshot = doctorProposal.snapshot,
      availablePayrollBudget = Long.MAX_VALUE / 4,
      availablePensionBudget = Long.MAX_VALUE / 4,
      rng = DeterministicRng(10L),
    )
    val boostedDoctors = beforeTick.updatedSnapshot.copy(
      salaryStructures = beforeTick.updatedSnapshot.salaryStructures.map { s ->
        if (s.category == PublicServiceCategory.GOVERNMENT_DOCTORS) {
          s.copy(baseAnnualSalary = (s.baseAnnualSalary * 1.15).toLong().coerceAtMost(s.maxBandAnnual))
        } else s
      },
    )
    val afterRaiseTick = compEngine.processAnnualCompensationTick(
      snapshot = boostedDoctors,
      availablePayrollBudget = Long.MAX_VALUE / 4,
      availablePensionBudget = Long.MAX_VALUE / 4,
      rng = DeterministicRng(10L),
    )
    assertTrue(
      "Higher public salary bands must raise total government payroll cost",
      afterRaiseTick.totalPayrollCost > beforeTick.totalPayrollCost,
    )
  }

  @Test
  fun minimumWageRegulationEnforcesPrivateComplianceAndOwnerWageChangeUpdatesPayroll() = runTest {
    val engine = createEngine()
    val startSnapshot = buildAdultPoliticalSnapshot(
      engine = engine,
      countryId = CountryIds.UNITED_STATES,
      officeId = "us_senator",
    )

    // Launch private firm while simultaneously holding political office
    val bizEngine = BusinessEngine()
    val bizResult = bizEngine.foundBusiness(startSnapshot, "Hudson Health Tech", BusinessSector.TECHNOLOGY, null)
    assertTrue(bizResult.success)
    val foundedSnapshot = bizResult.snapshot
    val firm = foundedSnapshot.businesses.first()
    val nationalFloorBefore = WagePolicyEngine(DefaultPoliticalEconomyCatalog())
      .applicableMinimumWageForBusiness(foundedSnapshot, firm)!!

    // Attempting to set wage below statutory floor fails
    val illegalLowResult = engine.setPrivateBusinessWage(foundedSnapshot, firm.id, nationalFloorBefore.minimumAnnualWage / 2)
      .getOrThrow()
    assertFalse(illegalLowResult.success)

    // Raise private wage legally above floor -> verify quarterly expenses rise and profit responds
    val highWage = nationalFloorBefore.minimumAnnualWage * 2L
    val highWageSnapshot = engine.setPrivateBusinessWage(foundedSnapshot, firm.id, highWage).getOrThrow().snapshot
    val qBase = bizEngine.processQuarterlyCycles(foundedSnapshot, DeterministicRng(77L), quarter = 1)
    val qHigh = bizEngine.processQuarterlyCycles(highWageSnapshot, DeterministicRng(77L), quarter = 1)
    assertTrue(
      "Higher private employee wage ($highWage) must increase quarterly expenses (${qHigh.updatedBusinesses.first().quarterlyExpenses} vs ${qBase.updatedBusinesses.first().quarterlyExpenses})",
      qHigh.updatedBusinesses.first().quarterlyExpenses > qBase.updatedBusinesses.first().quarterlyExpenses,
    )

    // Enact higher statutory national minimum wage -> pulls compliant floor upward on private firms cleanly
    val higherMonthlyFloor = (highWage / 12L) + 1_500L
    val enactedResult = engine.enactMinimumWagePolicy(
      snapshot = highWageSnapshot,
      policyId = null,
      regionId = null,
      sector = null,
      newMonthlyWage = higherMonthlyFloor,
      overtimeMultiplier = 1.5,
      maxWeeklyHours = 40,
      employerContributionPct = 10.0,
      mandatoryPensionPct = 6.0,
      paidLeaveDays = 14,
    ).getOrThrow()
    assertTrue(enactedResult.success)
    val updatedFirm = enactedResult.snapshot.businesses.first { it.id == firm.id }
    assertEquals(higherMonthlyFloor * 12L, updatedFirm.wagePerEmployeeAnnual)
  }

  @Test
  fun stateOwnedEnterprisesSimulateIndependentPnLAndDistressedLossesWithoutAutoProfit() = runTest {
    val engine = createEngine()
    val snapshot = buildAdultPoliticalSnapshot(
      engine = engine,
      countryId = CountryIds.UNITED_KINGDOM,
      officeId = "uk_cabinet_minister",
    )
    val soeEngine = PublicEnterpriseEngine(DefaultPoliticalEconomyCatalog())
    val distressedSnapshot = snapshot.copy(
      countryState = snapshot.countryState.copy(macroCycle = MacroCycle.RECESSION, gdpGrowthPct = -1.8),
      publicEnterprises = snapshot.publicEnterprises.mapIndexed { idx, e ->
        if (idx == 0) {
          e.copy(
            directorCompetence = 22,
            productivityIndex = 62.0,
            marketSharePct = 8.0,
            workforceCount = 9_500,
            wagePerEmployeeAnnual = 95_000L,
            debt = 15_000_000_000L,
            cashReserve = 250_000L,
            publicServiceObligationScore = 95,
          )
        } else e
      },
    )

    val outcome = soeEngine.processAnnualEnterpriseOperations(
      snapshot = distressedSnapshot,
      availableBailoutBudget = 0L,
      rng = DeterministicRng(99L),
    )
    val firstFin = outcome.updatedSnapshot.enterpriseFinancials
      .first { it.enterpriseId == distressedSnapshot.publicEnterprises.first().id }
    assertTrue("Overstaffed low-competence SOE in recession should post losses (${firstFin.profitOrLoss})", firstFin.profitOrLoss < 0L)
    assertEquals(0L, firstFin.dividendPaidToTreasury)
  }

  @Test
  fun industrialProgramsRespectBudgetLimitsAndHaveDelayedLagEffects() = runTest {
    val engine = createEngine()
    val snapshot = buildAdultPoliticalSnapshot(
      engine = engine,
      countryId = CountryIds.INDIA,
      officeId = "in_prime_minister",
    )
    val budgetEngine = BudgetEngine()
    val indEngine = IndustrialPolicyEngine(DefaultPoliticalEconomyCatalog(), budgetEngine)
    val withBudget = budgetEngine.ensureAnnualBudget(snapshot)
    val currentYear = withBudget.world.currentDate.year
    val pubInvRemaining = withBudget.budgetAllocations
      .first {
        it.countryId == CountryIds.INDIA &&
          it.fiscalYear == currentYear &&
          it.department == BudgetDepartment.PUBLIC_INVESTMENTS
      }
      .remainingBudget

    // Attempting to launch a program whose annual allocation exceeds remaining PUBLIC_INVESTMENTS budget MUST fail
    val excessProgram = indEngine.launchIndustrialProgram(
      snapshot = withBudget,
      name = "Unfunded Megaproject",
      focus = IndustrialProgramFocus.TECH_DEVELOPMENT,
      targetSector = "TECHNOLOGY",
      regionId = null,
      totalBudget = (pubInvRemaining + 1_000_000L) * 5L,
      durationYears = 5,
    )
    assertFalse("Spending must never bypass budget allocations", excessProgram.success)

    // Launch affordable R&D program (lagYears = 3)
    val validAnnual = (pubInvRemaining / 4L).coerceAtLeast(100_000L)
    val launched = indEngine.launchIndustrialProgram(
      snapshot = withBudget,
      name = "Photonics R&D Mission",
      focus = IndustrialProgramFocus.RESEARCH_INNOVATION,
      targetSector = "TECHNOLOGY",
      regionId = "in_mh",
      totalBudget = validAnnual * 5L,
      durationYears = 5,
    )
    assertTrue(launched.feedbackMessage, launched.success)
    val createdProgram = launched.snapshot.industrialPrograms.last()
    assertTrue("R&D should have lagYears >= 2", createdProgram.lagYears >= 2)

    // Tick Year + 1 (still in lagYears): GDP boost must still be near zero (delayed effect!)
    val year1Snapshot = launched.snapshot.copy(
      world = launched.snapshot.world.copy(
        currentDate = launched.snapshot.world.currentDate.copy(year = launched.snapshot.world.currentDate.year + 1),
      ),
    )
    val tickLag = indEngine.processAnnualIndustrialTick(year1Snapshot, validAnnual, validAnnual, DeterministicRng(5L))
    val laggedProg = tickLag.updatedSnapshot.industrialPrograms.first { it.id == createdProgram.id }
    assertEquals("Delayed program must not deliver instant GDP transformation before lagYears", 0.0, laggedProg.gdpImpactAccumulated, 0.001)

    // Fast-forward past lagYears: now GDP & productivity gains materialize!
    val matureSnapshot = tickLag.updatedSnapshot.copy(
      world = tickLag.updatedSnapshot.world.copy(
        currentDate = tickLag.updatedSnapshot.world.currentDate.copy(year = createdProgram.startYear + createdProgram.lagYears),
      ),
    )
    val tickMature = indEngine.processAnnualIndustrialTick(matureSnapshot, validAnnual, validAnnual, DeterministicRng(6L))
    val maturedProg = tickMature.updatedSnapshot.industrialPrograms.first { it.id == createdProgram.id }
    assertTrue("Mature industrial program should generate accumulated GDP & jobs", maturedProg.gdpImpactAccumulated > 0.0 && maturedProg.jobsCreated > 0)
  }

  @Test
  fun subsidiesAffectRecipientAndGovernmentAndPrivatizationNationalizationRespectLaws() = runTest {
    val engine = createEngine()
    val inSnapshot = buildAdultPoliticalSnapshot(
      engine = engine,
      countryId = CountryIds.INDIA,
      officeId = "in_prime_minister",
      asSupermajorityCoalition = true,
    )
    val bizCreated = BusinessEngine().foundBusiness(inSnapshot, "Deccan Precision", BusinessSector.MANUFACTURING, null)
    assertTrue(bizCreated.success)
    val withBiz = BudgetEngine().ensureAnnualBudget(bizCreated.snapshot)
    val biz = withBiz.businesses.first()

    // Subsidy tick pays active manufacturing business and increments disbursed total
    val subsidyOutcome = SubsidyEngine(DefaultPoliticalEconomyCatalog()).processAnnualSubsidyAndPppTick(
      snapshot = withBiz,
      availableSubsidyBudget = 500_000_000_000L,
      availableGrantBudget = 500_000_000_000L,
      rng = DeterministicRng(44L),
    )
    assertTrue("Treasury should disburse budgeted subsidies", subsidyOutcome.totalSubsidiesDisbursed > 0L)
    val subsidizedBiz = subsidyOutcome.updatedSnapshot.businesses.first { it.id == biz.id }
    assertTrue(
      "Business subsidyTotal & cashReserve should reflect subsidy receipt",
      subsidizedBiz.subsidyReceivedTotal > 0L && subsidizedBiz.cashReserve > biz.cashReserve,
    )

    // Privatization of an SOE changes ownership %, logs PrivatizationRecord, and credits Treasury assetSales
    val targetSoe = subsidyOutcome.updatedSnapshot.publicEnterprises.first { it.governmentOwnershipPct >= 50.0 }
    val privResult = engine.executePrivatization(
      snapshot = subsidyOutcome.updatedSnapshot,
      enterpriseId = targetSoe.id,
      transitionType = OwnershipTransitionType.PARTIAL_PRIVATIZATION,
      salePct = 25.0,
      buyerName = "Indus LongTerm Infrastructure Trust",
    ).getOrThrow()
    assertTrue("Privatization failed: ${privResult.feedbackMessage}", privResult.success)
    val updatedSoe = privResult.snapshot.publicEnterprises.first { it.id == targetSoe.id }
    assertEquals(targetSoe.governmentOwnershipPct - 25.0, updatedSoe.governmentOwnershipPct, 0.01)
    assertEquals(1, privResult.snapshot.privatizationRecords.size)
    assertTrue((privResult.snapshot.governmentRevenues.lastOrNull()?.assetSales ?: 0L) > 0L)

    // Nationalization in India passes Parliamentary Act when majority favors it,
    // is blocked when Parliament votes against it, and US constitutional rules bar nationalization outright.
    val oppositionDominated = privResult.snapshot.copy(
      parties = privResult.snapshot.parties.mapIndexed { idx, p ->
        if (idx == 0) p.copy(seatsNational = 80, isRuling = true, ideologyEconomic = 40)
        else p.copy(seatsNational = 260, isRuling = false, ideologyEconomic = 90)
      },
    )
    val blockedNat = engine.executeNationalization(oppositionDominated, biz.id, "Grid Emergency").getOrThrow()
    assertFalse("Opposition-controlled Parliament should reject nationalization bill", blockedNat.success)

    // Test US constitutional prohibition (`nationalizationPermitted = false`)
    val usGovSnapshot = buildAdultPoliticalSnapshot(
      engine = engine,
      countryId = CountryIds.UNITED_STATES,
      officeId = "us_president",
    )
    val usBizSnap = BusinessEngine().foundBusiness(usGovSnapshot, "Pacific Bio", BusinessSector.HEALTHCARE, null).snapshot
    val usBlocked = engine.executeNationalization(usBizSnap, usBizSnap.businesses.first().id, "Strategic Takeover").getOrThrow()
    assertFalse("US governance rules must prohibit private nationalization", usBlocked.success)

    // Ensure enough PUBLIC_INVESTMENTS headroom exists for fair compensation in India
    val currentIndSnap = privResult.snapshot
    val currentIndYear = currentIndSnap.world.currentDate.year
    val indAssetAlloc = currentIndSnap.budgetAllocations.first {
      it.countryId == CountryIds.INDIA &&
        it.fiscalYear == currentIndYear &&
        it.department == BudgetDepartment.PUBLIC_INVESTMENTS
    }
    val fundedForNat = if (indAssetAlloc.remainingBudget < biz.valuation * 2L) {
      val boostedAlloc = indAssetAlloc.copy(allocatedAmount = indAssetAlloc.spentAmount + biz.valuation * 10L)
      currentIndSnap.copy(
        budgetAllocations = currentIndSnap.budgetAllocations.map { if (it.id == boostedAlloc.id) boostedAlloc else it },
      )
    } else currentIndSnap
    val approvedNat = engine.executeNationalization(fundedForNat, biz.id, "Strategic Defence Supply").getOrThrow()
    assertTrue("Supermajority nationalization failed: ${approvedNat.feedbackMessage}", approvedNat.success)
    assertEquals(1, approvedNat.snapshot.nationalizationRecords.size)
    assertEquals("NATIONALIZED", approvedNat.snapshot.businesses.first { it.id == biz.id }.status)
    assertTrue(approvedNat.snapshot.player.cash > fundedForNat.player.cash)
  }

  @Test
  fun economicConsequencesDoNotForceNaiveInflationAndFullAgeUpRemainsFast() {
    val engine = createEngine()
    val snapshot = buildAdultPoliticalSnapshot(engine, CountryIds.UNITED_STATES, officeId = "us_president")
    val conseqEngine = EconomicConsequenceEngine()

    // Case A: Moderate wage pressure completely offset by productivity gain in RECESSION -> inflation should NOT surge
    val recessionSnap = snapshot.copy(
      countryState = snapshot.countryState.copy(macroCycle = MacroCycle.RECESSION, inflationPct = 3.2),
    )
    val outA = conseqEngine.propagateAnnualConsequences(
      snapshot = recessionSnap,
      inputs = EconomicTickInputs(
        yearPayrollSpent = 200_000_000_000L,
        yearPensionSpent = 300_000_000_000L,
        yearSubsidySpent = 120_000_000_000L,
        yearIndustrialSpent = 80_000_000_000L,
        yearSoeDividends = 15_000_000_000L,
        yearSoeSupportSpent = 5_000_000_000L,
        yearAssetSales = 0L,
        wageMacroEffects = WagePolicyEngine.WageMacroEffects(
          avgMinimumAnnualWage = 32_000L,
          avgEmployerBurdenPct = 14.0,
          householdIncomeBoostPct = 1.5,
          businessCostPressurePct = 1.8,
          employmentElasticityDeltaPct = 0.2,
          productivityGainPct = 2.4,
          consumptionBoostPct = 1.4,
        ),
        industrialGdpBoostPct = 0.8,
        industrialProductivityGainPct = 1.2,
        industrialJobsCreated = 50_000,
        regionalDevDelta = 0.4,
        rng = DeterministicRng(101L),
      ),
    )
    assertTrue(
      "Productive wage increases in a non-overheating recession must not automatically spike inflation (was ${outA.countryState.inflationPct}%)",
      outA.countryState.inflationPct <= 3.6,
    )
    assertNotNull(outA.economicIndicators.lastOrNull())

    // Performance check on integrated ageUp including all Stage 4 systems
    val tickOutcome = engine.ageUp(snapshot, years = 1)
    assertTrue(
      "Integrated Stage 4 ageUp should stay well under 500ms budget (measured ${tickOutcome.elapsedMs}ms)",
      tickOutcome.elapsedMs < 500L,
    )
  }
}
