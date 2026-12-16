package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicPrivatePartnership
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.core.model.SubsidyPaymentRecord
import com.lifeverse.core.model.SubsidyProgram
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Summary of one fiscal year of active [SubsidyProgram] disbursements, recipient financial
 * transfers, and [PublicPrivatePartnership] service and treasury return outcomes.
 */
data class SubsidyAnnualOutcome(
  val updatedSnapshot: GameSnapshot,
  val totalSubsidiesDisbursed: Long,
  val totalPppReturnToTreasury: Long,
  val totalHouseholdSupportBoostPct: Double,
  val totalBusinessProfitBoostPct: Double,
  val events: List<LifeEventRecord>,
)

/**
 * Pure-Kotlin sovereign subsidy, grant, and public-private partnership (PPP) engine.
 *
 * Enforces office authorization and approved [BudgetDepartment] spending limits via
 * [BudgetEngine] when launching new programs or capitalizing PPPs, and simulates annual
 * budget-bounded disbursements directly to eligible [BusinessRecord]s, household [Character]
 * cash balances, aggregate recipient tranches, and PPP service/revenue returns.
 */
class SubsidyEngine(
  private val catalog: PoliticalEconomyCatalog = DefaultPoliticalEconomyCatalog(),
  private val budgetEngine: BudgetEngine = BudgetEngine(),
) {

  private val governanceEngine = PoliticsGovernanceEngine()

  /**
   * Seeds country-specific baseline [SubsidyProgram]s via [catalog] if none exist yet for
   * `snapshot.countryConfig.id`.
   */
  fun ensureSeeded(snapshot: GameSnapshot): GameSnapshot {
    val country = snapshot.countryConfig
    if (snapshot.subsidyPrograms.any { it.countryId == country.id }) {
      return snapshot
    }

    val currentYear = snapshot.world.currentDate.year
    val usedIds = snapshot.subsidyPrograms.map { it.id }.toMutableSet()
    var nextId = (snapshot.subsidyPrograms.maxOfOrNull { it.id } ?: 0L) + 1L

    val additions = catalog.seedSubsidyPrograms(country, currentYear).map { raw ->
      val assignedId = if (raw.id > 0L && raw.id !in usedIds) {
        raw.id
      } else {
        while (nextId in usedIds) nextId++
        nextId++
      }
      usedIds.add(assignedId)
      if (assignedId == raw.id) raw else raw.copy(id = assignedId)
    }

    if (additions.isEmpty()) return snapshot
    return snapshot.copy(subsidyPrograms = snapshot.subsidyPrograms + additions)
  }

  /**
   * Launches a new national or regional [SubsidyProgram] after verifying political authority,
   * validating parameters, and checking [BudgetEngine.canSpendWithinBudget] against either
   * [BudgetDepartment.GRANTS] or [BudgetDepartment.SUBSIDIES].
   */
  fun launchSubsidyProgram(
    snapshot: GameSnapshot,
    name: String,
    category: SubsidyCategory,
    regionId: String?,
    annualBudget: Long,
    durationYears: Int,
    eligibilityRule: String,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val cleanRegionId = regionId?.trim()?.takeIf { it.isNotEmpty() }
    val requiredLevel = if (cleanRegionId != null) {
      PoliticalLevel.REGIONAL
    } else {
      PoliticalLevel.NATIONAL_LEGISLATURE
    }
    if (!governanceEngine.isAuthorizedForPolicy(snapshot, requiredLevel)) {
      val scope = if (cleanRegionId != null) "regional" else "national"
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Requires ${requiredLevel.label} or higher authority to launch a $scope subsidy program.",
        success = false,
      )
    }

    val cleanName = name.trim()
    if (cleanName.isBlank()) {
      return EngineActionResult(snapshot, null, "Subsidy program name cannot be empty.", success = false)
    }
    if (annualBudget <= 0L) {
      return EngineActionResult(snapshot, null, "Annual subsidy budget must be positive.", success = false)
    }
    if (durationYears !in MIN_SUBSIDY_DURATION_YEARS..MAX_SUBSIDY_DURATION_YEARS) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Subsidy program duration must be between $MIN_SUBSIDY_DURATION_YEARS and $MAX_SUBSIDY_DURATION_YEARS years.",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    val targetRegion = if (cleanRegionId != null) {
      country.regions.firstOrNull { it.id == cleanRegionId }
        ?: return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "Region '$cleanRegionId' not found in ${country.name}.",
          success = false,
        )
    } else {
      null
    }

    var working = budgetEngine.ensureAnnualBudget(ensureSeeded(snapshot))
    val department = departmentForCategory(category)
    val (canSpend, budgetReason) = budgetEngine.canSpendWithinBudget(working, department, annualBudget)
    if (!canSpend) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetReason
          ?: "Insufficient ${department.label} budget for ${country.currency.formatExact(annualBudget)}.",
        success = false,
      )
    }

    working = budgetEngine.recordDepartmentSpend(working, department, annualBudget)

    val date = working.world.currentDate
    val currentYear = date.year
    val scopeLabel = targetRegion?.name ?: "National"
    val cleanEligibility = eligibilityRule.trim().ifBlank {
      "Eligible ${category.label.lowercase()} recipients in ${targetRegion?.name ?: country.name}."
    }

    val nextProgramId = (working.subsidyPrograms.maxOfOrNull { it.id } ?: 0L) + 1L
    val newProgram = SubsidyProgram(
      id = nextProgramId,
      countryId = country.id,
      regionId = cleanRegionId,
      name = cleanName,
      category = category,
      eligibilityRule = cleanEligibility,
      annualBudget = annualBudget,
      disbursedThisYear = 0L,
      totalDisbursed = 0L,
      durationYears = durationYears,
      startYear = currentYear,
      nextReviewYear = currentYear + minOf(2, durationYears),
      recipientCount = estimateProgramRecipientCount(working, category, cleanRegionId, annualBudget),
      outcomeScore = 62,
      isActive = true,
    )

    val officeTitle = governanceEngine.getHeldOfficeConfig(working)?.title ?: requiredLevel.label
    val deptAlloc = working.budgetAllocations.firstOrNull {
      it.countryId == country.id && it.fiscalYear == currentYear && it.department == department
    }
    val isNotableScale = deptAlloc != null && deptAlloc.allocatedAmount > 0L &&
      annualBudget >= (deptAlloc.allocatedAmount / 8L).coerceAtLeast(1L)
    val approvalImpact = if (
      category == SubsidyCategory.HOUSEHOLD_SUPPORT ||
      category == SubsidyCategory.SMALL_BUSINESS_GRANTS ||
      category == SubsidyCategory.EMPLOYMENT_INCENTIVES ||
      isNotableScale
    ) {
      1
    } else {
      0
    }

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = currentYear,
      policyArea = if (department == BudgetDepartment.GRANTS) "GRANTS" else "SUBSIDIES",
      title = "Launched $cleanName",
      actorName = player.fullName,
      actorOfficeTitle = officeTitle,
      summary = "Enacted ${category.label} program '$cleanName' ($scopeLabel) funded at ${country.currency.format(annualBudget)}/yr for $durationYears year(s) via ${department.label}. Eligibility: $cleanEligibility",
      fiscalImpact = -annualBudget,
      approvalImpact = approvalImpact,
      outcomeStatus = STATUS_ACTIVE,
    )

    val seqNo = working.world.nextSequenceNo
    val event = buildEvent(
      sequenceNo = seqNo,
      date = date,
      category = EventCategory.ECONOMIC,
      title = "Launched $cleanName",
      description = "${player.fullName} ($officeTitle) launched ${category.label} program '$cleanName' ($scopeLabel) at ${country.currency.format(annualBudget)}/yr for $durationYears years.",
      deltaSummary = "${department.label} -${country.currency.format(annualBudget)}/yr",
      isMajor = true,
      isPolitical = true,
    )

    val updatedCountryState = if (approvalImpact != 0) {
      working.countryState.copy(
        governmentApproval = (working.countryState.governmentApproval + approvalImpact).coerceIn(0, 100)
      )
    } else {
      working.countryState
    }

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      subsidyPrograms = working.subsidyPrograms + newProgram,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Launched $cleanName (${country.currency.formatExact(annualBudget)}/yr for $durationYears yrs).",
      success = true,
    )
  }

  /**
   * Establishes a [PublicPrivatePartnership] concession after verifying `REGIONAL`+ authority,
   * validating contribution and share bounds, and charging [publicContribution] against
   * [BudgetDepartment.INFRASTRUCTURE].
   */
  fun createPublicPrivatePartnership(
    snapshot: GameSnapshot,
    name: String,
    regionId: String?,
    sector: PublicEnterpriseSector,
    privatePartnerName: String,
    publicContribution: Long,
    privateContribution: Long,
    revenueSharePublicPct: Double,
    durationYears: Int,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    if (!governanceEngine.isAuthorizedForPolicy(snapshot, PoliticalLevel.REGIONAL)) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Requires ${PoliticalLevel.REGIONAL.label} or higher authority to establish a Public-Private Partnership.",
        success = false,
      )
    }

    val cleanName = name.trim()
    if (cleanName.isBlank()) {
      return EngineActionResult(snapshot, null, "Partnership name cannot be empty.", success = false)
    }
    val cleanPartner = privatePartnerName.trim()
    if (cleanPartner.isBlank()) {
      return EngineActionResult(snapshot, null, "Private partner name cannot be empty.", success = false)
    }
    if (publicContribution <= 0L) {
      return EngineActionResult(snapshot, null, "Public contribution must be positive.", success = false)
    }
    if (privateContribution <= 0L) {
      return EngineActionResult(snapshot, null, "Private contribution must be positive.", success = false)
    }
    if (revenueSharePublicPct.isNaN() ||
      revenueSharePublicPct.isInfinite() ||
      revenueSharePublicPct < MIN_PPP_PUBLIC_SHARE_PCT ||
      revenueSharePublicPct > MAX_PPP_PUBLIC_SHARE_PCT
    ) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Public revenue share must be between $MIN_PPP_PUBLIC_SHARE_PCT% and $MAX_PPP_PUBLIC_SHARE_PCT%.",
        success = false,
      )
    }
    if (durationYears !in MIN_PPP_DURATION_YEARS..MAX_PPP_DURATION_YEARS) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "PPP duration must be between $MIN_PPP_DURATION_YEARS and $MAX_PPP_DURATION_YEARS years.",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    val cleanRegionId = regionId?.trim()?.takeIf { it.isNotEmpty() }
    val targetRegion = if (cleanRegionId != null) {
      country.regions.firstOrNull { it.id == cleanRegionId }
        ?: return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "Region '$cleanRegionId' not found in ${country.name}.",
          success = false,
        )
    } else {
      null
    }

    var working = budgetEngine.ensureAnnualBudget(ensureSeeded(snapshot))
    val (canSpend, budgetReason) = budgetEngine.canSpendWithinBudget(
      snapshot = working,
      department = BudgetDepartment.INFRASTRUCTURE,
      amount = publicContribution,
    )
    if (!canSpend) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetReason
          ?: "Insufficient Infrastructure budget for ${country.currency.formatExact(publicContribution)}.",
        success = false,
      )
    }

    working = budgetEngine.recordDepartmentSpend(
      snapshot = working,
      department = BudgetDepartment.INFRASTRUCTURE,
      amount = publicContribution,
    )

    val date = working.world.currentDate
    val currentYear = date.year
    val totalCapital = (publicContribution + privateContribution).coerceAtLeast(1L)
    val privateShare = privateContribution.toDouble() / totalCapital.toDouble()
    val profile = pppSectorProfile(sector)
    val initialQuality = (profile.baseQuality + (privateShare * 14.0).roundToInt()).coerceIn(50, 84)
    val normalizedPublicSharePct = roundTwoDecimals(revenueSharePublicPct)

    val nextPppId = (working.ppps.maxOfOrNull { it.id } ?: 0L) + 1L
    val newPpp = PublicPrivatePartnership(
      id = nextPppId,
      countryId = country.id,
      regionId = cleanRegionId,
      name = cleanName,
      sector = sector,
      privatePartnerName = cleanPartner,
      publicContribution = publicContribution,
      privateContribution = privateContribution,
      revenueSharePublicPct = normalizedPublicSharePct,
      durationYears = durationYears,
      startYear = currentYear,
      serviceQualityIndex = initialQuality,
      annualPublicReturn = 0L,
      status = STATUS_ACTIVE,
    )

    val officeTitle = governanceEngine.getHeldOfficeConfig(working)?.title ?: PoliticalLevel.REGIONAL.label
    val scopeLabel = targetRegion?.name ?: "National"
    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = currentYear,
      policyArea = "PUBLIC_PRIVATE_PARTNERSHIP",
      title = "Chartered PPP: $cleanName",
      actorName = player.fullName,
      actorOfficeTitle = officeTitle,
      summary = "Established ${durationYears}-yr ${sector.label} PPP '$cleanName' ($scopeLabel) with $cleanPartner (Public ${country.currency.format(publicContribution)}, Private ${country.currency.format(privateContribution)}, Public Revenue Share $normalizedPublicSharePct%).",
      fiscalImpact = -publicContribution,
      approvalImpact = 1,
      outcomeStatus = STATUS_ACTIVE,
    )

    val seqNo = working.world.nextSequenceNo
    val event = buildEvent(
      sequenceNo = seqNo,
      date = date,
      category = EventCategory.ECONOMIC,
      title = "Launched PPP: $cleanName",
      description = "${player.fullName} ($officeTitle) formed ${sector.label} PPP '$cleanName' with $cleanPartner (${country.currency.format(publicContribution)} public + ${country.currency.format(privateContribution)} private capital).",
      deltaSummary = "Infrastructure -${country.currency.format(publicContribution)}",
      isMajor = true,
      isPolitical = true,
    )

    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + 1).coerceIn(0, 100)
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      ppps = working.ppps + newPpp,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Established PPP '$cleanName' with $cleanPartner ($normalizedPublicSharePct% public revenue share).",
      success = true,
    )
  }

  /**
   * Simulates one fiscal year of active [SubsidyProgram] disbursements bounded by
   * [availableSubsidyBudget] and [availableGrantBudget], transferring eligible slices directly
   * to active domestic [BusinessRecord]s and eligible household [Character.cash], summarizing
   * aggregate tranches in bounded [SubsidyPaymentRecord] history, and updating all active
   * [PublicPrivatePartnership]s to compute treasury revenue returns.
   */
  fun processAnnualSubsidyAndPppTick(
    snapshot: GameSnapshot,
    availableSubsidyBudget: Long,
    availableGrantBudget: Long,
    rng: DeterministicRng,
  ): SubsidyAnnualOutcome {
    val country = snapshot.countryConfig
    val countryId = country.id
    val date = snapshot.world.currentDate
    val currentYear = date.year

    var workingPlayer = snapshot.player
    var workingBusinesses = snapshot.businesses
    val generatedEvents = mutableListOf<LifeEventRecord>()
    val newPayments = mutableListOf<SubsidyPaymentRecord>()
    var nextSeq = snapshot.world.nextSequenceNo
    var nextPaymentId = (snapshot.subsidyPayments.maxOfOrNull { it.id } ?: 0L) + 1L

    val subsidyPool = availableSubsidyBudget.coerceAtLeast(0L)
    val grantPool = availableGrantBudget.coerceAtLeast(0L)

    val disbursementState = MutableDisbursementState(
      player = workingPlayer,
      businesses = workingBusinesses,
      nextSeq = nextSeq,
      nextPaymentId = nextPaymentId,
    )

    val subsidyResult = disburseProgramsForDepartment(
      snapshot = snapshot,
      department = BudgetDepartment.SUBSIDIES,
      availableBudget = subsidyPool,
      rng = rng,
      state = disbursementState,
    )
    val grantResult = disburseProgramsForDepartment(
      snapshot = snapshot,
      department = BudgetDepartment.GRANTS,
      availableBudget = grantPool,
      rng = rng,
      state = disbursementState,
    )

    workingPlayer = disbursementState.player
    workingBusinesses = disbursementState.businesses
    nextSeq = disbursementState.nextSeq
    nextPaymentId = disbursementState.nextPaymentId
    newPayments.addAll(subsidyResult.payments)
    newPayments.addAll(grantResult.payments)
    generatedEvents.addAll(subsidyResult.events)
    generatedEvents.addAll(grantResult.events)

    val updatedProgramById = (subsidyResult.updatedById + grantResult.updatedById)
    val updatedPrograms = snapshot.subsidyPrograms.map { program ->
      updatedProgramById[program.id] ?: program
    }

    val totalSubsidiesDisbursed = subsidyResult.totalDisbursed + grantResult.totalDisbursed
    val disbursedByCategory = mergeCategoryMaps(subsidyResult.disbursedByCategory, grantResult.disbursedByCategory)

    if (disbursementState.totalDirectBusinessGrant > 0L) {
      generatedEvents.add(
        buildEvent(
          sequenceNo = nextSeq++,
          date = date,
          category = EventCategory.FINANCE,
          title = "Business Subsidy & Grant Disbursements",
          description = "Eligible domestic businesses received ${country.currency.format(disbursementState.totalDirectBusinessGrant)} in public grants and subsidies across ${disbursementState.directBusinessIds.size} enterprise(s).",
          deltaSummary = "Business Reserves +${country.currency.format(disbursementState.totalDirectBusinessGrant)}",
          isMajor = false,
        )
      )
    }
    if (disbursementState.totalDirectHouseholdCredit > 0L) {
      generatedEvents.add(
        buildEvent(
          sequenceNo = nextSeq++,
          date = date,
          category = EventCategory.FINANCE,
          title = "Household Subsidy Support Received",
          description = "${workingPlayer.fullName} received ${country.currency.formatExact(disbursementState.totalDirectHouseholdCredit)} in household support payments.",
          deltaSummary = "Cash +${country.currency.formatExact(disbursementState.totalDirectHouseholdCredit)}",
          isMajor = false,
        )
      )
    }

    // Process Public-Private Partnerships
    val pppOutcome = processPublicPrivatePartnerships(
      snapshot = snapshot,
      rng = rng,
      nextSeqStart = nextSeq,
    )
    nextSeq = pppOutcome.nextSeq
    generatedEvents.addAll(pppOutcome.events)

    if (totalSubsidiesDisbursed > 0L &&
      generatedEvents.none { it.isMajor } &&
      snapshot.politicalProfile.isActiveInPolitics
    ) {
      generatedEvents.add(
        buildEvent(
          sequenceNo = nextSeq++,
          date = date,
          category = EventCategory.ECONOMIC,
          title = "Annual Subsidy & Grant Execution ($currentYear)",
          description = "Disbursed ${country.currency.format(totalSubsidiesDisbursed)} across active national and regional programs in ${country.name}.",
          deltaSummary = "Disbursed ${country.currency.format(totalSubsidiesDisbursed)}",
          isMajor = false,
          isPolitical = true,
        )
      )
    }

    val householdBoostPct = computeHouseholdBoostPct(
      snapshot = snapshot,
      disbursedByCategory = disbursedByCategory,
      directHouseholdCredit = disbursementState.totalDirectHouseholdCredit,
    )
    val businessBoostPct = computeBusinessBoostPct(
      snapshot = snapshot,
      disbursedByCategory = disbursedByCategory,
      directBusinessGrant = disbursementState.totalDirectBusinessGrant,
    )

    val boundedPayments = (snapshot.subsidyPayments + newPayments).takeLast(MAX_SUBSIDY_PAYMENT_HISTORY)
    val boundedEvents = (snapshot.recentEvents + generatedEvents).takeLast(SimulationEngine.MAX_RECENT_EVENTS)

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(
        rngState = rng.snapshot(),
        nextSequenceNo = nextSeq,
      ),
      player = workingPlayer,
      businesses = workingBusinesses,
      subsidyPrograms = updatedPrograms,
      subsidyPayments = boundedPayments,
      ppps = pppOutcome.updatedPpps,
      recentEvents = boundedEvents,
      totalEventCount = snapshot.totalEventCount + generatedEvents.size,
    )

    return SubsidyAnnualOutcome(
      updatedSnapshot = updatedSnapshot,
      totalSubsidiesDisbursed = totalSubsidiesDisbursed,
      totalPppReturnToTreasury = pppOutcome.totalReturnToTreasury,
      totalHouseholdSupportBoostPct = householdBoostPct,
      totalBusinessProfitBoostPct = businessBoostPct,
      events = generatedEvents,
    )
  }

  // ── Internal Helpers ───────────────────────────────────────────────────────

  private class MutableDisbursementState(
    var player: Character,
    var businesses: List<BusinessRecord>,
    var nextSeq: Long,
    var nextPaymentId: Long,
    var totalDirectBusinessGrant: Long = 0L,
    val directBusinessIds: MutableSet<Long> = mutableSetOf(),
    var totalDirectHouseholdCredit: Long = 0L,
  )

  private data class DepartmentDisbursementResult(
    val updatedById: Map<Long, SubsidyProgram>,
    val payments: List<SubsidyPaymentRecord>,
    val events: List<LifeEventRecord>,
    val totalDisbursed: Long,
    val disbursedByCategory: Map<SubsidyCategory, Long>,
  )

  private data class PppTickOutcome(
    val updatedPpps: List<PublicPrivatePartnership>,
    val totalReturnToTreasury: Long,
    val events: List<LifeEventRecord>,
    val nextSeq: Long,
  )

  private data class PppSectorProfile(
    val baseYieldRate: Double,
    val baseQuality: Int,
  )

  private fun disburseProgramsForDepartment(
    snapshot: GameSnapshot,
    department: BudgetDepartment,
    availableBudget: Long,
    rng: DeterministicRng,
    state: MutableDisbursementState,
  ): DepartmentDisbursementResult {
    val country = snapshot.countryConfig
    val countryId = country.id
    val date = snapshot.world.currentDate
    val currentYear = date.year

    val baselineNames = catalog.seedSubsidyPrograms(country, currentYear).mapTo(mutableSetOf()) { it.name }
    val activeDeptPrograms = snapshot.subsidyPrograms.filter {
      it.countryId == countryId &&
        departmentForCategory(it.category) == department &&
        (it.isActive || it.name in baselineNames)
    }
    if (activeDeptPrograms.isEmpty()) {
      return DepartmentDisbursementResult(
        updatedById = emptyMap(),
        payments = emptyList(),
        events = emptyList(),
        totalDisbursed = 0L,
        disbursedByCategory = emptyMap(),
      )
    }

    val (rawStillRunning, expired) = activeDeptPrograms.partition {
      it.isActive && currentYear < it.startYear + it.durationYears
    }
    val renewedBaseline = mutableListOf<SubsidyProgram>()
    val permanentlyExpired = mutableListOf<SubsidyProgram>()
    for (program in expired) {
      if (program.name in baselineNames) {
        renewedBaseline.add(
          program.copy(
            startYear = currentYear,
            disbursedThisYear = 0L,
            nextReviewYear = currentYear + (program.durationYears / 2).coerceAtLeast(1),
            isActive = true,
          )
        )
      } else {
        permanentlyExpired.add(program)
      }
    }
    val stillRunning = rawStillRunning + renewedBaseline

    val updatedById = mutableMapOf<Long, SubsidyProgram>()
    val payments = mutableListOf<SubsidyPaymentRecord>()
    val events = mutableListOf<LifeEventRecord>()
    val disbursedByCategory = mutableMapOf<SubsidyCategory, Long>()

    for (program in permanentlyExpired) {
      updatedById[program.id] = program.copy(
        disbursedThisYear = 0L,
        isActive = false,
      )
      events.add(
        buildEvent(
          sequenceNo = state.nextSeq++,
          date = date,
          category = EventCategory.ECONOMIC,
          title = "Subsidy Program Completed: ${program.name}",
          description = "${program.name} concluded its ${program.durationYears}-year term with ${country.currency.format(program.totalDisbursed)} total disbursed.",
          deltaSummary = "Term Complete",
          isMajor = true,
          isPolitical = snapshot.politicalProfile.isActiveInPolitics,
        )
      )
    }

    val totalDemand = stillRunning.sumOf { it.annualBudget.coerceAtLeast(0L) }
    val pool = availableBudget.coerceAtLeast(0L)
    val scale = if (totalDemand > pool && totalDemand > 0L) {
      pool.toDouble() / totalDemand.toDouble()
    } else {
      1.0
    }

    var remainingPool = pool
    var totalDisbursed = 0L
    val reviewTitles = mutableListOf<String>()
    var underfundedCount = 0

    for (program in stillRunning) {
      val requestedBudget = program.annualBudget.coerceAtLeast(0L)
      val target = if (scale >= 1.0) {
        requestedBudget
      } else {
        (requestedBudget * scale).roundToLong().coerceAtLeast(0L)
      }
      val actualDisbursed = minOf(target, requestedBudget, remainingPool).coerceAtLeast(0L)
      remainingPool -= actualDisbursed
      totalDisbursed += actualDisbursed
      disbursedByCategory[program.category] =
        (disbursedByCategory[program.category] ?: 0L) + actualDisbursed

      var remainingProgramFunds = actualDisbursed
      if (remainingProgramFunds > 0L && program.category in BUSINESS_ELIGIBLE_CATEGORIES) {
        val bizDisbursed = allocateDirectBusinessGrants(
          country = country,
          program = program,
          availableFunds = remainingProgramFunds,
          currentYear = currentYear,
          state = state,
          paymentsOut = payments,
        )
        remainingProgramFunds -= bizDisbursed
      }

      if (remainingProgramFunds > 0L && program.category in HOUSEHOLD_ELIGIBLE_CATEGORIES) {
        val householdDisbursed = allocatePlayerHouseholdSupport(
          country = country,
          snapshot = snapshot,
          program = program,
          availableFunds = remainingProgramFunds,
          date = date,
          state = state,
          paymentsOut = payments,
        )
        remainingProgramFunds -= householdDisbursed
      }

      if (remainingProgramFunds > 0L) {
        val regionLabel = program.regionId?.let { rid ->
          country.regions.firstOrNull { it.id == rid }?.name
        } ?: country.name
        payments.add(
          SubsidyPaymentRecord(
            id = state.nextPaymentId++,
            programId = program.id,
            countryId = countryId,
            recipientType = RECIPIENT_TYPE_AGGREGATE,
            recipientRefId = null,
            recipientName = "$regionLabel ${program.category.label} Recipients",
            amount = remainingProgramFunds,
            fiscalYear = currentYear,
            outcomeNote = "National aggregate tranche across ~${program.recipientCount} eligible recipients.",
          )
        )
      }

      val deliveryRatio = if (requestedBudget > 0L) {
        actualDisbursed.toDouble() / requestedBudget.toDouble()
      } else {
        0.0
      }
      val cycleAdjust = when (snapshot.countryState.macroCycle) {
        MacroCycle.EXPANSION -> 1
        MacroCycle.STEADY -> 1
        MacroCycle.SLOWDOWN -> 0
        MacroCycle.RECESSION -> if (program.category == SubsidyCategory.HOUSEHOLD_SUPPORT ||
          program.category == SubsidyCategory.EMPLOYMENT_INCENTIVES
        ) {
          1
        } else {
          -1
        }
      }
      val fundingDelta = when {
        actualDisbursed == 0L -> -6
        deliveryRatio < 0.70 -> {
          underfundedCount++
          -3
        }
        deliveryRatio >= 0.90 -> 1
        else -> 0
      }
      val rngJitter = rng.nextInt(-2, 3)
      val nextScore = (program.outcomeScore + cycleAdjust + fundingDelta + rngJitter).coerceIn(10, 98)

      val reachedReview = currentYear >= program.nextReviewYear
      val nextReviewYear = if (reachedReview) {
        minOf(program.startYear + program.durationYears, currentYear + 2)
      } else {
        program.nextReviewYear
      }
      if (reachedReview) {
        reviewTitles.add("${program.name} ($nextScore/100)")
      }

      val isStillActive = currentYear < program.startYear + program.durationYears
      updatedById[program.id] = program.copy(
        disbursedThisYear = actualDisbursed,
        totalDisbursed = program.totalDisbursed + actualDisbursed,
        outcomeScore = nextScore,
        nextReviewYear = nextReviewYear,
        isActive = isStillActive,
      )
    }

    if (reviewTitles.isNotEmpty()) {
      events.add(
        buildEvent(
          sequenceNo = state.nextSeq++,
          date = date,
          category = EventCategory.ECONOMIC,
          title = "${department.label} Program Performance Review ($currentYear)",
          description = "Completed scheduled review for ${reviewTitles.joinToString(", ")}.",
          deltaSummary = "${reviewTitles.size} program(s) reviewed",
          isMajor = false,
          isPolitical = snapshot.politicalProfile.isActiveInPolitics,
        )
      )
    }

    if (underfundedCount > 0 || (totalDemand > 0L && pool == 0L)) {
      events.add(
        buildEvent(
          sequenceNo = state.nextSeq++,
          date = date,
          category = EventCategory.ECONOMIC,
          title = "${department.label} Budget Cap Enforced ($currentYear)",
          description = "${department.label} demand (${country.currency.format(totalDemand)}) exceeded available budget (${country.currency.format(pool)}); disbursements were prorated.",
          deltaSummary = "Disbursed ${country.currency.format(totalDisbursed)}",
          isMajor = true,
          isPolitical = snapshot.politicalProfile.isActiveInPolitics,
        )
      )
    }

    return DepartmentDisbursementResult(
      updatedById = updatedById,
      payments = payments,
      events = events,
      totalDisbursed = totalDisbursed,
      disbursedByCategory = disbursedByCategory,
    )
  }

  private fun allocateDirectBusinessGrants(
    country: CountryConfig,
    program: SubsidyProgram,
    availableFunds: Long,
    currentYear: Int,
    state: MutableDisbursementState,
    paymentsOut: MutableList<SubsidyPaymentRecord>,
  ): Long {
    if (availableFunds <= 0L) return 0L

    val eligibleIndices = state.businesses.indices.filter { idx ->
      val business = state.businesses[idx]
      business.countryId == country.id &&
        business.status == STATUS_ACTIVE &&
        isBusinessEligibleForProgram(country, business, program)
    }
    if (eligibleIndices.isEmpty()) return 0L

    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val effectiveRecipients = maxOf(program.recipientCount, eligibleIndices.size, 1)
    val perRecipientShare = availableFunds / effectiveRecipients.toLong()

    var remainingFunds = availableFunds
    var totalDistributed = 0L
    val updatedList = state.businesses.toMutableList()

    for (idx in eligibleIndices) {
      if (remainingFunds <= 0L) break
      val business = updatedList[idx]
      val annualizedScale = maxOf(
        business.valuation,
        business.quarterlyRevenue * 4L,
        (business.employeesCount.coerceAtLeast(1) * 25_000.0 * fx).roundToLong(),
      )
      val absorptionCap = maxOf(
        (annualizedScale * 0.35).roundToLong(),
        (4_000.0 * fx).roundToLong(),
      )
      val fallbackSlice = minOf(
        remainingFunds,
        maxOf(1L, availableFunds / eligibleIndices.size.coerceAtLeast(1)),
      )
      val rawTarget = if (perRecipientShare > 0L) perRecipientShare else fallbackSlice
      val grant = minOf(rawTarget, absorptionCap, remainingFunds).coerceAtLeast(0L)
      if (grant <= 0L) continue

      updatedList[idx] = business.copy(
        cashReserve = business.cashReserve + grant,
        subsidyReceivedTotal = business.subsidyReceivedTotal + grant,
      )
      remainingFunds -= grant
      totalDistributed += grant
      state.totalDirectBusinessGrant += grant
      state.directBusinessIds.add(business.id)

      paymentsOut.add(
        SubsidyPaymentRecord(
          id = state.nextPaymentId++,
          programId = program.id,
          countryId = country.id,
          recipientType = RECIPIENT_TYPE_BUSINESS,
          recipientRefId = business.id,
          recipientName = business.name,
          amount = grant,
          fiscalYear = currentYear,
          outcomeNote = "${program.category.label} grant credited to ${business.name} (${business.sector.label}).",
        )
      )
    }

    state.businesses = updatedList
    return totalDistributed
  }

  private fun isBusinessEligibleForProgram(
    country: CountryConfig,
    business: BusinessRecord,
    program: SubsidyProgram,
  ): Boolean {
    if (program.regionId != null) {
      val businessRegionId = resolveRegionIdForCity(country, business.cityId)
      if (businessRegionId != program.regionId) return false
    }

    return when (program.category) {
      SubsidyCategory.SMALL_BUSINESS_GRANTS ->
        !business.isPubliclyOwned && business.employeesCount <= 50
      SubsidyCategory.MANUFACTURING ->
        business.sector == BusinessSector.MANUFACTURING
      SubsidyCategory.RESEARCH_GRANTS ->
        business.sector in setOf(
          BusinessSector.TECHNOLOGY,
          BusinessSector.HEALTHCARE,
          BusinessSector.MANUFACTURING,
        )
      SubsidyCategory.EXPORT_INCENTIVES ->
        business.sector in setOf(
          BusinessSector.TECHNOLOGY,
          BusinessSector.MANUFACTURING,
          BusinessSector.TRANSPORTATION,
          BusinessSector.MEDIA,
        )
      SubsidyCategory.ENERGY ->
        business.sector in setOf(
          BusinessSector.MANUFACTURING,
          BusinessSector.TRANSPORTATION,
          BusinessSector.TECHNOLOGY,
          BusinessSector.REAL_ESTATE,
        )
      SubsidyCategory.EMPLOYMENT_INCENTIVES ->
        business.employeesCount >= 1
      SubsidyCategory.REGIONAL_DEVELOPMENT -> true
      SubsidyCategory.AGRICULTURAL,
      SubsidyCategory.PUBLIC_SERVICE_FUNDING,
      SubsidyCategory.HOUSEHOLD_SUPPORT -> false
    }
  }

  private fun allocatePlayerHouseholdSupport(
    country: CountryConfig,
    snapshot: GameSnapshot,
    program: SubsidyProgram,
    availableFunds: Long,
    date: SimDate,
    state: MutableDisbursementState,
    paymentsOut: MutableList<SubsidyPaymentRecord>,
  ): Long {
    if (availableFunds <= 0L) return 0L
    val player = state.player
    if (!isPlayerEligibleForHouseholdProgram(country, snapshot, player, program, date)) {
      return 0L
    }

    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val annualIncomeUsd = (player.monthlyIncome * 12L).toDouble() / fx
    val baseSupportUsd = when {
      player.backgroundTier == BackgroundTier.IMPOVERISHED ||
        player.occupationId == null ||
        annualIncomeUsd < 24_000.0 -> 2_200.0
      player.backgroundTier == BackgroundTier.WORKING_CLASS || annualIncomeUsd < 48_000.0 -> 1_450.0
      else -> 950.0
    }
    val cycleMult = when (snapshot.countryState.macroCycle) {
      MacroCycle.RECESSION -> 1.25
      MacroCycle.SLOWDOWN -> 1.12
      MacroCycle.STEADY -> 1.00
      MacroCycle.EXPANSION -> 0.90
    }
    val categoryMult = when (program.category) {
      SubsidyCategory.HOUSEHOLD_SUPPORT -> 1.0
      SubsidyCategory.AGRICULTURAL -> 0.95
      SubsidyCategory.EMPLOYMENT_INCENTIVES -> 0.75
      else -> 0.75
    }
    val targetLocalSupport = (baseSupportUsd * cycleMult * categoryMult * fx).roundToLong().coerceAtLeast(1L)

    val effectiveRecipients = maxOf(program.recipientCount, 1)
    val perRecipientShare = availableFunds / effectiveRecipients.toLong()
    val ceiling = if (perRecipientShare > 0L) {
      minOf(targetLocalSupport, perRecipientShare)
    } else {
      targetLocalSupport
    }
    val payout = minOf(ceiling, availableFunds).coerceAtLeast(0L)
    if (payout <= 0L) return 0L

    state.player = player.copy(cash = player.cash + payout)
    state.totalDirectHouseholdCredit += payout

    paymentsOut.add(
      SubsidyPaymentRecord(
        id = state.nextPaymentId++,
        programId = program.id,
        countryId = country.id,
        recipientType = RECIPIENT_TYPE_HOUSEHOLD,
        recipientRefId = player.id,
        recipientName = player.fullName,
        amount = payout,
        fiscalYear = date.year,
        outcomeNote = "${program.category.label} household credit deposited to ${player.fullName}.",
      )
    )
    return payout
  }

  private fun isPlayerEligibleForHouseholdProgram(
    country: CountryConfig,
    snapshot: GameSnapshot,
    player: Character,
    program: SubsidyProgram,
    date: SimDate,
  ): Boolean {
    if (!player.isAlive || player.countryId != country.id) return false
    if (player.ageAt(date) < 18) return false

    if (program.regionId != null) {
      val playerRegionId = resolveRegionIdForCity(country, player.cityId)
      if (playerRegionId != program.regionId) return false
    }

    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val annualIncomeUsd = (player.monthlyIncome * 12L).toDouble() / fx
    val netWorthUsd = player.netWorth().toDouble() / fx
    if (netWorthUsd >= 500_000.0) return false

    return when (program.category) {
      SubsidyCategory.HOUSEHOLD_SUPPORT ->
        player.backgroundTier in LOWER_MIDDLE_TIERS ||
          annualIncomeUsd <= 75_000.0 ||
          player.occupationId == null

      SubsidyCategory.AGRICULTURAL -> {
        val currentCareer = snapshot.careerHistory.firstOrNull {
          it.characterId == player.id && it.isCurrent
        }
        val textToCheck = listOfNotNull(
          player.occupationTitle,
          player.occupationId,
          currentCareer?.sector,
          currentCareer?.title,
        ).joinToString(" ").lowercase()
        AGRICULTURAL_KEYWORDS.any { keyword -> keyword in textToCheck }
      }

      SubsidyCategory.EMPLOYMENT_INCENTIVES ->
        (player.occupationId != null && annualIncomeUsd in 1.0..70_000.0) ||
          (player.occupationId == null && player.ageAt(date) < country.retirementAge)

      else -> false
    }
  }

  private fun processPublicPrivatePartnerships(
    snapshot: GameSnapshot,
    rng: DeterministicRng,
    nextSeqStart: Long,
  ): PppTickOutcome {
    val country = snapshot.countryConfig
    val countryId = country.id
    val date = snapshot.world.currentDate
    val currentYear = date.year

    var nextSeq = nextSeqStart
    var totalReturn = 0L
    val events = mutableListOf<LifeEventRecord>()
    val completedNames = mutableListOf<String>()
    var activeCount = 0

    val cycleRevFactor = when (snapshot.countryState.macroCycle) {
      MacroCycle.EXPANSION -> 1.15
      MacroCycle.STEADY -> 1.02
      MacroCycle.SLOWDOWN -> 0.90
      MacroCycle.RECESSION -> 0.78
    }
    val cycleQualityDrift = when (snapshot.countryState.macroCycle) {
      MacroCycle.EXPANSION -> 2
      MacroCycle.STEADY -> 1
      MacroCycle.SLOWDOWN -> -1
      MacroCycle.RECESSION -> -2
    }

    val updatedPpps = snapshot.ppps.map { ppp ->
      if (ppp.countryId != countryId || ppp.status != STATUS_ACTIVE) {
        ppp
      } else if (currentYear >= ppp.startYear + ppp.durationYears) {
        completedNames.add(ppp.name)
        ppp.copy(
          annualPublicReturn = 0L,
          status = STATUS_COMPLETED,
        )
      } else {
        activeCount++
        val totalCapital = (ppp.publicContribution + ppp.privateContribution).coerceAtLeast(1L)
        val privateShare = ppp.privateContribution.toDouble() / totalCapital.toDouble()
        val profile = pppSectorProfile(ppp.sector)

        val incentiveDelta = when {
          ppp.revenueSharePublicPct > 75.0 -> -1
          ppp.revenueSharePublicPct in 20.0..55.0 && privateShare >= 0.35 -> 1
          else -> 0
        }
        val nextQuality = (
          ppp.serviceQualityIndex +
            cycleQualityDrift +
            incentiveDelta +
            rng.nextInt(-2, 3)
          ).coerceIn(20, 98)

        val qualityFactor = 0.65 + (nextQuality / 100.0) * 0.55
        val privateEfficiencyFactor = 0.90 + (privateShare * 0.25)
        val rngNoise = 0.93 + (rng.nextDouble() * 0.14)

        val grossRevenue = totalCapital.toDouble() *
          profile.baseYieldRate *
          cycleRevFactor *
          qualityFactor *
          privateEfficiencyFactor *
          rngNoise
        val publicReturn = (grossRevenue * (ppp.revenueSharePublicPct / 100.0))
          .roundToLong()
          .coerceAtLeast(0L)

        totalReturn += publicReturn

        ppp.copy(
          serviceQualityIndex = nextQuality,
          annualPublicReturn = publicReturn,
          status = STATUS_ACTIVE,
        )
      }
    }

    if (completedNames.isNotEmpty()) {
      events.add(
        buildEvent(
          sequenceNo = nextSeq++,
          date = date,
          category = EventCategory.ECONOMIC,
          title = "PPP Concession Completed",
          description = "${completedNames.joinToString(", ")} completed its concession term and transferred public infrastructure assets back to ${country.name}.",
          deltaSummary = "${completedNames.size} PPP(s) completed",
          isMajor = true,
          isPolitical = snapshot.politicalProfile.isActiveInPolitics,
        )
      )
    }

    if (totalReturn > 0L && (snapshot.politicalProfile.isActiveInPolitics || activeCount > 0)) {
      events.add(
        buildEvent(
          sequenceNo = nextSeq++,
          date = date,
          category = EventCategory.ECONOMIC,
          title = "PPP Infrastructure Revenue ($currentYear)",
          description = "Active public-private partnerships remitted ${country.currency.format(totalReturn)} in revenue share to the ${country.name} treasury.",
          deltaSummary = "PPP Return +${country.currency.format(totalReturn)}",
          isMajor = false,
          isPolitical = snapshot.politicalProfile.isActiveInPolitics,
        )
      )
    }

    return PppTickOutcome(
      updatedPpps = updatedPpps,
      totalReturnToTreasury = totalReturn,
      events = events,
      nextSeq = nextSeq,
    )
  }

  private fun computeHouseholdBoostPct(
    snapshot: GameSnapshot,
    disbursedByCategory: Map<SubsidyCategory, Long>,
    directHouseholdCredit: Long,
  ): Double {
    val weightedOutlay =
      (disbursedByCategory[SubsidyCategory.HOUSEHOLD_SUPPORT] ?: 0L) * 1.00 +
        (disbursedByCategory[SubsidyCategory.EMPLOYMENT_INCENTIVES] ?: 0L) * 0.55 +
        (disbursedByCategory[SubsidyCategory.PUBLIC_SERVICE_FUNDING] ?: 0L) * 0.45 +
        (disbursedByCategory[SubsidyCategory.AGRICULTURAL] ?: 0L) * 0.35 +
        (disbursedByCategory[SubsidyCategory.REGIONAL_DEVELOPMENT] ?: 0L) * 0.30

    if (weightedOutlay <= 0.0 && directHouseholdCredit <= 0L) return 0.0

    val scaleDenominator = computeSubsidyScaleDenominator(snapshot)
    val macroBoost = (weightedOutlay / scaleDenominator) * 2.4
    val playerBonus = if (directHouseholdCredit > 0L) 0.35 else 0.0
    return roundTwoDecimals((macroBoost + playerBonus).coerceIn(0.01, 15.0))
  }

  private fun computeBusinessBoostPct(
    snapshot: GameSnapshot,
    disbursedByCategory: Map<SubsidyCategory, Long>,
    directBusinessGrant: Long,
  ): Double {
    val weightedOutlay =
      (disbursedByCategory[SubsidyCategory.SMALL_BUSINESS_GRANTS] ?: 0L) * 1.00 +
        (disbursedByCategory[SubsidyCategory.MANUFACTURING] ?: 0L) * 0.95 +
        (disbursedByCategory[SubsidyCategory.EXPORT_INCENTIVES] ?: 0L) * 0.85 +
        (disbursedByCategory[SubsidyCategory.RESEARCH_GRANTS] ?: 0L) * 0.80 +
        (disbursedByCategory[SubsidyCategory.ENERGY] ?: 0L) * 0.75 +
        (disbursedByCategory[SubsidyCategory.REGIONAL_DEVELOPMENT] ?: 0L) * 0.60 +
        (disbursedByCategory[SubsidyCategory.EMPLOYMENT_INCENTIVES] ?: 0L) * 0.55 +
        (disbursedByCategory[SubsidyCategory.AGRICULTURAL] ?: 0L) * 0.50

    if (weightedOutlay <= 0.0 && directBusinessGrant <= 0L) return 0.0

    val countryId = snapshot.countryConfig.id
    val scaleDenominator = computeSubsidyScaleDenominator(snapshot)
    val macroBoost = (weightedOutlay / scaleDenominator) * 2.8
    val directBonus = if (directBusinessGrant > 0L) {
      val activeBusinessCapital = snapshot.businesses
        .filter { it.countryId == countryId && it.status == STATUS_ACTIVE }
        .sumOf { maxOf(it.valuation, 1L) }
        .coerceAtLeast(1L)
      ((directBusinessGrant.toDouble() / activeBusinessCapital.toDouble()) * 8.0).coerceIn(0.25, 3.0)
    } else {
      0.0
    }
    return roundTwoDecimals((macroBoost + directBonus).coerceIn(0.01, 15.0))
  }

  private fun computeSubsidyScaleDenominator(snapshot: GameSnapshot): Double {
    val countryId = snapshot.countryConfig.id
    val fiscalYear = snapshot.world.currentDate.year
    val budgetPool = snapshot.budgetAllocations
      .filter {
        it.countryId == countryId &&
          it.fiscalYear == fiscalYear &&
          (it.department == BudgetDepartment.SUBSIDIES || it.department == BudgetDepartment.GRANTS)
      }
      .sumOf { it.allocatedAmount }
    val macroBaseline = (budgetEngine.estimateMacroGdp(snapshot) * 0.012).roundToLong()
    return maxOf(budgetPool, macroBaseline, 1L).toDouble()
  }

  private fun departmentForCategory(category: SubsidyCategory): BudgetDepartment = when (category) {
    SubsidyCategory.RESEARCH_GRANTS,
    SubsidyCategory.SMALL_BUSINESS_GRANTS,
    SubsidyCategory.REGIONAL_DEVELOPMENT -> BudgetDepartment.GRANTS

    SubsidyCategory.AGRICULTURAL,
    SubsidyCategory.MANUFACTURING,
    SubsidyCategory.ENERGY,
    SubsidyCategory.EXPORT_INCENTIVES,
    SubsidyCategory.EMPLOYMENT_INCENTIVES,
    SubsidyCategory.PUBLIC_SERVICE_FUNDING,
    SubsidyCategory.HOUSEHOLD_SUPPORT -> BudgetDepartment.SUBSIDIES
  }

  private fun pppSectorProfile(sector: PublicEnterpriseSector): PppSectorProfile = when (sector) {
    PublicEnterpriseSector.TELECOMMUNICATIONS,
    PublicEnterpriseSector.TECHNOLOGY -> PppSectorProfile(0.18, 68)

    PublicEnterpriseSector.ENERGY,
    PublicEnterpriseSector.LOGISTICS,
    PublicEnterpriseSector.BANKING,
    PublicEnterpriseSector.PHARMACEUTICALS -> PppSectorProfile(0.16, 66)

    PublicEnterpriseSector.TRANSPORTATION,
    PublicEnterpriseSector.MANUFACTURING,
    PublicEnterpriseSector.MINING,
    PublicEnterpriseSector.STEEL,
    PublicEnterpriseSector.CONSTRUCTION,
    PublicEnterpriseSector.INSURANCE -> PppSectorProfile(0.13, 64)

    PublicEnterpriseSector.AGRICULTURE,
    PublicEnterpriseSector.FOOD_PROCESSING -> PppSectorProfile(0.11, 63)

    PublicEnterpriseSector.HEALTHCARE,
    PublicEnterpriseSector.HOUSING,
    PublicEnterpriseSector.WATER -> PppSectorProfile(0.09, 67)
  }

  private fun estimateProgramRecipientCount(
    snapshot: GameSnapshot,
    category: SubsidyCategory,
    regionId: String?,
    annualBudget: Long,
  ): Int {
    val fx = snapshot.countryConfig.currency.usdExchangeRate.coerceAtLeast(0.5)
    val usdBudget = annualBudget.toDouble() / fx
    val perRecipientUsd = when (category) {
      SubsidyCategory.HOUSEHOLD_SUPPORT -> 1_800.0
      SubsidyCategory.EMPLOYMENT_INCENTIVES -> 2_400.0
      SubsidyCategory.AGRICULTURAL -> 4_500.0
      SubsidyCategory.SMALL_BUSINESS_GRANTS -> 35_000.0
      SubsidyCategory.PUBLIC_SERVICE_FUNDING -> 40_000.0
      SubsidyCategory.RESEARCH_GRANTS -> 120_000.0
      SubsidyCategory.REGIONAL_DEVELOPMENT -> 85_000.0
      SubsidyCategory.EXPORT_INCENTIVES -> 95_000.0
      SubsidyCategory.MANUFACTURING -> 180_000.0
      SubsidyCategory.ENERGY -> 250_000.0
    }
    val regionalDamp = if (regionId != null) 0.7 else 1.0
    return ((usdBudget / perRecipientUsd) * regionalDamp).roundToInt().coerceIn(5, 250_000)
  }

  private fun resolveRegionIdForCity(country: CountryConfig, cityId: String): String? =
    country.allCities().firstOrNull { it.id == cityId }?.regionId

  private fun mergeCategoryMaps(
    first: Map<SubsidyCategory, Long>,
    second: Map<SubsidyCategory, Long>,
  ): Map<SubsidyCategory, Long> {
    if (second.isEmpty()) return first
    val merged = first.toMutableMap()
    for ((k, v) in second) {
      merged[k] = (merged[k] ?: 0L) + v
    }
    return merged
  }

  private fun buildEvent(
    sequenceNo: Long,
    date: SimDate,
    category: EventCategory,
    title: String,
    description: String,
    deltaSummary: String,
    isMajor: Boolean,
    isPolitical: Boolean = false,
  ): LifeEventRecord = LifeEventRecord(
    id = sequenceNo,
    sequenceNo = sequenceNo,
    year = date.year,
    month = date.month,
    day = date.day,
    category = category,
    title = title,
    description = description,
    deltaSummary = deltaSummary,
    isMajor = isMajor,
    isPolitical = isPolitical,
  )

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  companion object {
    const val STATUS_ACTIVE: String = "ACTIVE"
    const val STATUS_COMPLETED: String = "COMPLETED"
    const val RECIPIENT_TYPE_BUSINESS: String = "BUSINESS"
    const val RECIPIENT_TYPE_HOUSEHOLD: String = "HOUSEHOLD"
    const val RECIPIENT_TYPE_AGGREGATE: String = "NATIONAL_AGGREGATE"

    const val MIN_SUBSIDY_DURATION_YEARS: Int = 1
    const val MAX_SUBSIDY_DURATION_YEARS: Int = 15
    const val MIN_PPP_DURATION_YEARS: Int = 2
    const val MAX_PPP_DURATION_YEARS: Int = 35
    const val MIN_PPP_PUBLIC_SHARE_PCT: Double = 5.0
    const val MAX_PPP_PUBLIC_SHARE_PCT: Double = 90.0
    const val MAX_SUBSIDY_PAYMENT_HISTORY: Int = 120

    private val BUSINESS_ELIGIBLE_CATEGORIES = setOf(
      SubsidyCategory.SMALL_BUSINESS_GRANTS,
      SubsidyCategory.MANUFACTURING,
      SubsidyCategory.RESEARCH_GRANTS,
      SubsidyCategory.EXPORT_INCENTIVES,
      SubsidyCategory.ENERGY,
      SubsidyCategory.EMPLOYMENT_INCENTIVES,
      SubsidyCategory.REGIONAL_DEVELOPMENT,
    )

    private val HOUSEHOLD_ELIGIBLE_CATEGORIES = setOf(
      SubsidyCategory.HOUSEHOLD_SUPPORT,
      SubsidyCategory.AGRICULTURAL,
      SubsidyCategory.EMPLOYMENT_INCENTIVES,
    )

    private val LOWER_MIDDLE_TIERS = setOf(
      BackgroundTier.IMPOVERISHED,
      BackgroundTier.WORKING_CLASS,
      BackgroundTier.MIDDLE_CLASS,
    )

    private val AGRICULTURAL_KEYWORDS = listOf(
      "agri",
      "farm",
      "rural",
      "food",
      "crop",
      "dairy",
      "livestock",
      "ranch",
      "fish",
      "forest",
      "horticult",
      "agronom",
    )
  }
}
