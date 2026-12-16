package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EnterpriseEmployeeSummary
import com.lifeverse.core.model.EnterpriseOwnershipRecord
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.GovernmentRevenueRecord
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.NationalizationRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PrivatizationRecord
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.TransitionImpactAssessment
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin sovereign ownership transition engine handling pre-transition impact assessments,
 * partial/majority/full privatizations, subsidiary divestments, joint-venture conversions,
 * constitutional nationalization workflows with budget & legislative supermajority enforcement,
 * and SOE turnaround restructuring.
 */
class OwnershipTransitionEngine(
  private val catalog: PoliticalEconomyCatalog = DefaultPoliticalEconomyCatalog(),
  private val budgetEngine: BudgetEngine = BudgetEngine(),
) {

  private data class LegislativeVoteResult(
    val votesFor: Int,
    val votesAgainst: Int,
    val totalSeats: Int,
    val requiredPct: Double,
    val passed: Boolean,
  ) {
    val supportPct: Double
      get() = if (totalSeats > 0) (votesFor.toDouble() / totalSeats.toDouble()) * 100.0 else 0.0
  }

  /**
   * Computes a pre-transition fiscal, competitive, employment, and legal impact assessment
   * for privatizing [salePct]% of [enterpriseId] via [transitionType] in `snapshot.countryConfig`.
   * Returns `null` if no matching [PublicEnterprise] exists in the active country.
   */
  fun assessPrivatization(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    transitionType: OwnershipTransitionType,
    salePct: Double,
  ): TransitionImpactAssessment? {
    val country = snapshot.countryConfig
    val enterprise = snapshot.publicEnterprises.firstOrNull {
      it.id == enterpriseId && it.countryId == country.id
    } ?: return null

    val rule = resolveGovernanceRule(snapshot)
    val strategicScore = computeSoeStrategicImportance(enterprise)
    val viabilityScore = computeSoeCommercialViability(enterprise, snapshot.countryState.macroCycle)
    val valuation = computeSoeValuation(enterprise, strategicScore, snapshot.countryState.macroCycle)

    val blockingReasons = mutableListOf<String>()
    if (transitionType !in PRIVATIZATION_TYPES) {
      blockingReasons.add("${transitionType.label} is not a valid privatization transition type.")
    }
    if (enterprise.status == PublicEnterpriseEngine.STATUS_PRIVATIZED ||
      enterprise.status == PublicEnterpriseEngine.STATUS_CLOSED
    ) {
      blockingReasons.add("${enterprise.name} is already ${enterprise.status.lowercase()}.")
    }
    if (enterprise.governmentOwnershipPct <= 0.0) {
      blockingReasons.add("Government holds 0% equity in ${enterprise.name}.")
    }
    if (salePct.isNaN() || salePct.isInfinite() || salePct <= 0.0) {
      blockingReasons.add("Sale percentage must be greater than 0%.")
    } else if (enterprise.governmentOwnershipPct > 0.0 && salePct > enterprise.governmentOwnershipPct + PCT_EPSILON) {
      blockingReasons.add(
        "Requested sale of ${formatOneDecimal(salePct)}% exceeds government stake (${formatOneDecimal(enterprise.governmentOwnershipPct)}%)."
      )
    } else if (enterprise.governmentOwnershipPct > 0.0) {
      val remainingGovPct = (enterprise.governmentOwnershipPct - salePct).coerceAtLeast(0.0)
      when (transitionType) {
        OwnershipTransitionType.FULL_PRIVATIZATION -> {
          if (abs(salePct - enterprise.governmentOwnershipPct) > PCT_EPSILON) {
            blockingReasons.add(
              "Full privatization must divest the entire remaining ${formatOneDecimal(enterprise.governmentOwnershipPct)}% government stake."
            )
          }
        }
        OwnershipTransitionType.PARTIAL_PRIVATIZATION -> {
          if (remainingGovPct <= PCT_EPSILON) {
            blockingReasons.add(
              "Partial privatization must retain positive state ownership; use Full Privatization to exit 100%."
            )
          }
        }
        OwnershipTransitionType.MAJORITY_SALE -> {
          if (enterprise.governmentOwnershipPct < 50.0 - PCT_EPSILON) {
            blockingReasons.add(
              "${enterprise.name} is already minority state-owned (${formatOneDecimal(enterprise.governmentOwnershipPct)}%); majority stake sale is unavailable."
            )
          } else if (remainingGovPct >= 50.0 - PCT_EPSILON) {
            blockingReasons.add(
              "Majority stake sale must transfer controlling ownership (reducing state stake below 50%)."
            )
          }
        }
        OwnershipTransitionType.JOINT_VENTURE_CONVERSION -> {
          if (remainingGovPct <= PCT_EPSILON) {
            blockingReasons.add("Joint venture conversion must retain an active state partner stake above 0%.")
          }
        }
        OwnershipTransitionType.SUBSIDIARY_SALE -> Unit
        else -> Unit
      }
    }

    val effectiveSalePct = if (salePct.isNaN() || salePct.isInfinite()) {
      0.0
    } else {
      salePct.coerceIn(0.0, enterprise.governmentOwnershipPct.coerceAtLeast(0.0))
    }
    val saleFraction = effectiveSalePct / 100.0
    val proceeds = if (effectiveSalePct > 0.0) {
      (valuation.toDouble() * saleFraction).roundToLong().coerceAtLeast(1L)
    } else {
      0L
    }
    val debtAssumed = if (transitionType == OwnershipTransitionType.FULL_PRIVATIZATION) {
      enterprise.debt
    } else {
      (enterprise.debt.toDouble() * saleFraction).roundToLong().coerceAtLeast(0L)
    }

    val employmentDelta = computePrivatizationEmploymentDelta(
      enterprise = enterprise,
      transitionType = transitionType,
      salePct = effectiveSalePct,
      viabilityScore = viabilityScore,
    )
    val competitionDelta = computePrivatizationCompetitionDelta(
      enterprise = enterprise,
      transitionType = transitionType,
      salePct = effectiveSalePct,
    )
    val priceEffectPct = computePrivatizationPriceEffectPct(
      enterprise = enterprise,
      transitionType = transitionType,
      salePct = effectiveSalePct,
    )
    val obligationNote = buildPrivatizationObligationNote(enterprise, transitionType)

    return TransitionImpactAssessment(
      targetName = enterprise.name,
      transitionType = transitionType,
      enterpriseValuation = valuation,
      commercialViabilityScore = viabilityScore,
      strategicImportanceScore = strategicScore,
      debtAssumed = debtAssumed,
      publicServiceObligationNote = obligationNote,
      projectedEmploymentDelta = employmentDelta,
      treasuryNetExposure = proceeds,
      marketCompetitionDelta = competitionDelta,
      consumerPriceEffectPct = priceEffectPct,
      legalPermitted = blockingReasons.isEmpty(),
      approvalRequirementLabel = rule.privatizationApprovalLabel,
      blockingReasons = blockingReasons,
    )
  }

  /**
   * Computes a pre-transition constitutional, fiscal, and economic impact assessment for
   * nationalizing an active private [BusinessRecord] ([businessId]) in `snapshot.countryConfig`.
   * Returns `null` if no active private business with [businessId] exists in the active country.
   */
  fun assessNationalization(
    snapshot: GameSnapshot,
    businessId: Long,
  ): TransitionImpactAssessment? {
    val country = snapshot.countryConfig
    val business = snapshot.businesses.firstOrNull {
      it.id == businessId &&
        it.countryId == country.id &&
        it.status == BusinessEngine.STATUS_ACTIVE &&
        !it.isPubliclyOwned
    } ?: return null

    val rule = resolveGovernanceRule(snapshot)
    val fairCompensation = computeFairCompensation(business, country.id)
    val assumedDebt = business.debt.coerceAtLeast(0L)
    val treasuryNetExposure = -(fairCompensation + assumedDebt)
    val viabilityScore = computeBusinessViability(business)
    val strategicScore = computeBusinessStrategicImportance(business)

    val blockingReasons = mutableListOf<String>()
    if (!rule.nationalizationPermitted) {
      blockingReasons.add(
        "${rule.nationalizationApprovalLabel}: private business nationalization is prohibited in ${country.name}."
      )
    }

    val employmentDelta = if (business.employeesCount >= 10) {
      (business.employeesCount * 0.05).roundToInt().coerceAtLeast(1)
    } else {
      0
    }
    val competitionDelta = when {
      business.branchesCount >= 8 -> -8
      business.branchesCount >= 4 -> -5
      else -> -3
    }
    val priceEffectPct = when (business.sector) {
      BusinessSector.HEALTHCARE,
      BusinessSector.TRANSPORTATION,
      BusinessSector.FINANCE -> -3.2
      BusinessSector.MANUFACTURING,
      BusinessSector.TECHNOLOGY -> -1.4
      else -> -0.8
    }

    val approvalLabel = if (rule.nationalizationPermitted && rule.nationalizationRequiresSupermajority) {
      "${rule.nationalizationApprovalLabel} (Requires >= 66.7% Supermajority)"
    } else {
      rule.nationalizationApprovalLabel
    }

    val obligationNote = buildString {
      append("Post-nationalization public mandate for ${business.sector.label}: ")
      if (rule.nationalizationPermitted) {
        append("regulated service continuity under ${rule.nationalizationApprovalLabel}.")
        if (rule.nationalizationRequiresSupermajority) {
          append(" Statutory >=66.7% legislative supermajority applies.")
        }
      } else {
        append("blocked by constitutional property protections.")
      }
    }

    return TransitionImpactAssessment(
      targetName = business.name,
      transitionType = OwnershipTransitionType.NATIONALIZATION,
      enterpriseValuation = fairCompensation,
      commercialViabilityScore = viabilityScore,
      strategicImportanceScore = strategicScore,
      debtAssumed = assumedDebt,
      publicServiceObligationNote = obligationNote,
      projectedEmploymentDelta = employmentDelta,
      treasuryNetExposure = treasuryNetExposure,
      marketCompetitionDelta = competitionDelta,
      consumerPriceEffectPct = roundTwoDecimals(priceEffectPct),
      legalPermitted = rule.nationalizationPermitted,
      approvalRequirementLabel = approvalLabel,
      blockingReasons = blockingReasons,
    )
  }

  /**
   * Executes a privatization or joint-venture equity divestment of [salePct]% in [enterpriseId]
   * to [buyerName], enforcing office authorization, equity bounds, and legislative/institutional
   * approval, updating ownership structures, treasury `assetSales` revenue, and policy logs.
   */
  fun executePrivatization(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    transitionType: OwnershipTransitionType,
    salePct: Double,
    buyerName: String,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    val cleanBuyer = buyerName.trim()
    if (cleanBuyer.isBlank()) {
      return EngineActionResult(snapshot, null, "Buyer or consortium name cannot be empty.", success = false)
    }

    val country = snapshot.countryConfig
    val enterprise = snapshot.publicEnterprises.firstOrNull {
      it.id == enterpriseId && it.countryId == country.id
    } ?: return EngineActionResult(
      snapshot = snapshot,
      loggedEvent = null,
      feedbackMessage = "Public enterprise #$enterpriseId not found in ${country.name}.",
      success = false,
    )

    val office = budgetEngine.resolveActiveOffice(snapshot)
    val requiredLevel = if (enterprise.ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE) {
      PoliticalLevel.REGIONAL
    } else {
      PoliticalLevel.NATIONAL_EXECUTIVE
    }
    if (office == null || office.level.tierRank < requiredLevel.tierRank) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Privatizing ${enterprise.name} requires ${requiredLevel.label} or higher authority.",
        success = false,
      )
    }

    val assessment = assessPrivatization(snapshot, enterpriseId, transitionType, salePct)
      ?: return EngineActionResult(snapshot, null, "Public enterprise #$enterpriseId not found.", success = false)
    if (!assessment.legalPermitted || assessment.blockingReasons.isNotEmpty()) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = assessment.blockingReasons.firstOrNull() ?: "Privatization is blocked.",
        success = false,
      )
    }

    val rule = resolveGovernanceRule(snapshot)
    val clampedSalePct = roundTwoDecimals(salePct.coerceIn(0.01, enterprise.governmentOwnershipPct))
    val rawRemainingGovPct = enterprise.governmentOwnershipPct - clampedSalePct
    val nextGovPct = if (rawRemainingGovPct <= PCT_EPSILON) 0.0 else roundTwoDecimals(rawRemainingGovPct)
    val nextPrivatePct = roundTwoDecimals((100.0 - nextGovPct).coerceIn(0.0, 100.0))

    val requiresLegislativeVote = shouldRequireLegislativeVoteForPrivatization(
      rule = rule,
      enterprise = enterprise,
      transitionType = transitionType,
      salePct = clampedSalePct,
      nextGovPct = nextGovPct,
    )

    val voteOutcome: LegislativeVoteResult? = if (requiresLegislativeVote) {
      val strategicDrag = when {
        assessment.strategicImportanceScore >= 85 -> 0.08
        assessment.strategicImportanceScore >= 70 -> 0.04
        else -> 0.0
      }
      val vote = simulateLegislativeFloorVote(
        snapshot = snapshot,
        targetIdeologyEconomic = 72,
        requireSupermajority = false,
        useRegionalSeats = enterprise.ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE &&
          office.level == PoliticalLevel.REGIONAL,
        strategicResistance = strategicDrag,
      )
      if (!vote.passed) {
        return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "${country.legislatureName} rejected ${transitionType.label} of ${enterprise.name} (${vote.votesFor}–${vote.votesAgainst}).",
          success = false,
        )
      }
      vote
    } else {
      null
    }

    var working = ensureGovernanceRuleSeeded(budgetEngine.ensureAnnualBudget(snapshot), rule)
    val date = working.world.currentDate
    val fiscalYear = date.year

    val proceeds = assessment.treasuryNetExposure.coerceAtLeast(1L)
    val debtAssumed = assessment.debtAssumed.coerceIn(0L, enterprise.debt)
    val nextDebt = (enterprise.debt - debtAssumed).coerceAtLeast(0L)
    val nextLiabilities = (enterprise.liabilities - debtAssumed).coerceAtLeast(nextDebt)

    val nextOwnershipStructure = resolvePostPrivatizationStructure(
      current = enterprise.ownershipStructure,
      transitionType = transitionType,
      nextGovPct = nextGovPct,
    )
    val nextStatus = if (nextGovPct <= 0.0) {
      PublicEnterpriseEngine.STATUS_PRIVATIZED
    } else {
      enterprise.status
    }

    val nextWorkforce = (enterprise.workforceCount + assessment.projectedEmploymentDelta)
      .coerceAtLeast(if (nextGovPct <= 0.0) 0 else 1)
    val nextProductivity = roundOneDecimal(
      (enterprise.productivityIndex + if (nextGovPct <= 0.0) 6.0 else 3.0).coerceAtMost(195.0)
    )
    val nextObligationScore = if (nextGovPct <= 0.0) {
      (enterprise.publicServiceObligationScore - 20).coerceAtLeast(10)
    } else {
      (enterprise.publicServiceObligationScore - (clampedSalePct * 0.18).roundToInt()).coerceAtLeast(15)
    }

    val updatedEnterprise = enterprise.copy(
      ownershipStructure = nextOwnershipStructure,
      governmentOwnershipPct = nextGovPct,
      privateOwnershipPct = nextPrivatePct,
      debt = nextDebt,
      liabilities = nextLiabilities,
      workforceCount = nextWorkforce,
      productivityIndex = nextProductivity,
      publicServiceObligationScore = nextObligationScore,
      status = nextStatus,
    )

    val updatedEnterprises = working.publicEnterprises.map {
      if (it.id == enterprise.id) updatedEnterprise else it
    }
    val employmentDelta = nextWorkforce - enterprise.workforceCount
    val updatedEmployeeRows = if (employmentDelta < 0) {
      adjustEmployeeSummariesAfterTrim(
        existingAll = working.enterpriseEmployees,
        enterpriseId = enterprise.id,
        trimmedWorkers = -employmentDelta,
      )
    } else {
      working.enterpriseEmployees
    }

    val updatedOwnerships = appendPrivatizationOwnershipRecords(
      existingAll = working.enterpriseOwnerships,
      enterprise = enterprise,
      country = country,
      buyerName = cleanBuyer,
      salePct = clampedSalePct,
      nextGovPct = nextGovPct,
      nextStructure = nextOwnershipStructure,
      effectiveYear = fiscalYear,
    )

    val approvalProcessLabel = if (voteOutcome != null) {
      "${rule.privatizationApprovalLabel} (${voteOutcome.votesFor}–${voteOutcome.votesAgainst})"
    } else {
      "${office.title} Institutional Sign-Off"
    }

    val nextPrivId = (working.privatizationRecords.maxOfOrNull { it.id } ?: 0L) + 1L
    val privatizationRecord = PrivatizationRecord(
      id = nextPrivId,
      countryId = country.id,
      enterpriseId = enterprise.id,
      enterpriseName = enterprise.name,
      transitionType = transitionType,
      ownershipSoldPct = clampedSalePct,
      saleProceedsToTreasury = proceeds,
      buyerName = cleanBuyer,
      valuationAtSale = assessment.enterpriseValuation,
      employmentImpact = assessment.projectedEmploymentDelta,
      approvalProcess = approvalProcessLabel,
      year = fiscalYear,
    )

    val updatedRevenues = addAssetSalesRevenue(
      existingRevenues = working.governmentRevenues,
      working = working,
      proceeds = proceeds,
      fiscalYear = fiscalYear,
    )
    val updatedBudgets = working.governmentBudgets.map { budget ->
      if (budget.countryId == country.id && budget.fiscalYear == fiscalYear) {
        budget.copy(
          actualRevenue = budget.actualRevenue + proceeds,
          surplusOrDeficit = budget.surplusOrDeficit + proceeds,
        )
      } else {
        budget
      }
    }
    val updatedDebt = working.governmentDebt?.let { debtRec ->
      if (debtRec.countryId == country.id) {
        debtRec.copy(
          deficitThisYear = debtRec.deficitThisYear - proceeds,
          fiscalYear = fiscalYear,
        )
      } else {
        debtRec
      }
    }

    val approvalDelta = computePrivatizationApprovalDelta(assessment, nextGovPct)
    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + approvalDelta).coerceIn(10, 95)
    )

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = fiscalYear,
      policyArea = POLICY_AREA_OWNERSHIP_TRANSITION,
      title = "${transitionType.label}: ${enterprise.name}",
      actorName = player.fullName,
      actorOfficeTitle = office.title,
      summary = "Sold ${formatOneDecimal(clampedSalePct)}% stake to $cleanBuyer for ${country.currency.format(proceeds)} ($approvalProcessLabel). Remaining state stake: ${formatOneDecimal(nextGovPct)}%.",
      fiscalImpact = proceeds,
      approvalImpact = approvalDelta,
      outcomeStatus = if (nextStatus == PublicEnterpriseEngine.STATUS_PRIVATIZED) "PRIVATIZED" else "ENACTED",
    )

    val seqNo = working.world.nextSequenceNo
    val lifeEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = "${transitionType.label}: ${enterprise.name}",
      description = "${player.fullName} (${office.title}) divested ${formatOneDecimal(clampedSalePct)}% of ${enterprise.name} to $cleanBuyer, raising ${country.currency.format(proceeds)} for the national treasury.",
      deltaSummary = "Treasury +${country.currency.format(proceeds)}, State Stake ${formatOneDecimal(nextGovPct)}%",
      isMajor = true,
      isPolitical = true,
      isNews = true,
    )

    val newsId = (working.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val newsItem = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Economy",
      headline = "${country.name} Completes ${transitionType.label} of ${enterprise.name}",
      summary = "$cleanBuyer acquired ${formatOneDecimal(clampedSalePct)}% equity for ${country.currency.format(proceeds)} (${if (nextGovPct <= 0.0) "full private exit" else "${formatOneDecimal(nextGovPct)}% state stake retained"}).",
      impactTag = "PRIVATIZATION",
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      governmentBudgets = updatedBudgets,
      governmentRevenues = updatedRevenues,
      governmentDebt = updatedDebt,
      publicEnterprises = updatedEnterprises,
      enterpriseOwnerships = updatedOwnerships,
      privatizationRecords = working.privatizationRecords + privatizationRecord,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + lifeEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
      recentNews = (working.recentNews + newsItem).takeLast(SimulationEngine.MAX_RECENT_NEWS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = lifeEvent,
      feedbackMessage = "${transitionType.label} of ${enterprise.name} completed (${formatOneDecimal(clampedSalePct)}% sold to $cleanBuyer for ${country.currency.format(proceeds)}).",
      success = true,
    )
  }

  /**
   * Executes statutory nationalization of an active private [BusinessRecord] ([targetBusinessId]),
   * strictly enforcing [GovernmentGovernanceRule] (`nationalizationPermitted`, executive office,
   * supermajority vote when `nationalizationRequiresSupermajority` is true), checking and deducting
   * fair compensation from [BudgetDepartment.PUBLIC_INVESTMENTS], compensating private owners,
   * converting the business into a managed [PublicEnterprise], and logging permanent records.
   */
  fun executeNationalization(
    snapshot: GameSnapshot,
    targetBusinessId: Long,
    justification: String,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    val cleanJustification = justification.trim()
    if (cleanJustification.isBlank()) {
      return EngineActionResult(snapshot, null, "Nationalization justification cannot be empty.", success = false)
    }

    val country = snapshot.countryConfig
    val office = budgetEngine.resolveActiveOffice(snapshot)
    if (office == null || office.level.tierRank < PoliticalLevel.NATIONAL_EXECUTIVE.tierRank) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Nationalization requires a National Cabinet/Executive or Head of State office.",
        success = false,
      )
    }

    val rawBusiness = snapshot.businesses.firstOrNull {
      it.id == targetBusinessId && it.countryId == country.id
    } ?: return EngineActionResult(
      snapshot = snapshot,
      loggedEvent = null,
      feedbackMessage = "Business #$targetBusinessId not found in ${country.name}.",
      success = false,
    )
    if (rawBusiness.isPubliclyOwned || rawBusiness.status != BusinessEngine.STATUS_ACTIVE) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${rawBusiness.name} is not an active private business.",
        success = false,
      )
    }

    val rule = resolveGovernanceRule(snapshot)
    if (!rule.nationalizationPermitted) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${rule.nationalizationApprovalLabel}: private business nationalization is barred in ${country.name}.",
        success = false,
      )
    }

    val assessment = assessNationalization(snapshot, targetBusinessId)
      ?: return EngineActionResult(snapshot, null, "Eligible private business not found.", success = false)
    val compensation = assessment.enterpriseValuation
    val assumedDebt = rawBusiness.debt.coerceAtLeast(0L)

    var working = ensureGovernanceRuleSeeded(budgetEngine.ensureAnnualBudget(snapshot), rule)
    val (canSpend, budgetError) = budgetEngine.canSpendWithinBudget(
      snapshot = working,
      department = BudgetDepartment.PUBLIC_INVESTMENTS,
      amount = compensation,
    )
    if (!canSpend) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetError ?: "Insufficient Public Investments budget for nationalization compensation.",
        success = false,
      )
    }

    val vote = simulateLegislativeFloorVote(
      snapshot = working,
      targetIdeologyEconomic = 22,
      requireSupermajority = rule.nationalizationRequiresSupermajority,
      useRegionalSeats = false,
      strategicResistance = if (assessment.strategicImportanceScore >= 70) -0.04 else 0.04,
    )
    if (!vote.passed) {
      val neededLabel = if (rule.nationalizationRequiresSupermajority) "2/3 supermajority (>=66.7%)" else "majority"
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${country.legislatureName} rejected nationalization of ${rawBusiness.name} (${vote.votesFor}–${vote.votesAgainst}; required $neededLabel).",
        success = false,
      )
    }

    working = budgetEngine.recordDepartmentSpend(
      snapshot = working,
      department = BudgetDepartment.PUBLIC_INVESTMENTS,
      amount = compensation,
    )

    val updatedPlayer = if (rawBusiness.ownerCharId == player.id) {
      val ownerShareRatio = rawBusiness.ownershipPct.coerceIn(0.0, 100.0) / 100.0
      val ownerPayout = (compensation.toDouble() * ownerShareRatio).roundToLong().coerceAtLeast(0L)
      working.player.copy(cash = working.player.cash + ownerPayout)
    } else {
      working.player
    }

    val convertedBusiness = rawBusiness.copy(
      ownershipPct = 0.0,
      isPubliclyOwned = true,
      publicOwnershipPct = 100.0,
      status = STATUS_NATIONALIZED,
    )
    val updatedBusinesses = working.businesses.map {
      if (it.id == rawBusiness.id) convertedBusiness else it
    }

    val date = working.world.currentDate
    val fiscalYear = date.year
    val mappedSector = mapBusinessSectorToPublicSector(rawBusiness.sector)
    val newEntId = (working.publicEnterprises.maxOfOrNull { it.id } ?: 0L) + 1L
    val cityRegionId = country.allCities().firstOrNull { it.id == rawBusiness.cityId }?.regionId
    val annualWage = if (rawBusiness.wagePerEmployeeAnnual > 0L) {
      rawBusiness.wagePerEmployeeAnnual
    } else {
      estimateDefaultAnnualWage(country, mappedSector)
    }
    val annualRevenue = (rawBusiness.quarterlyRevenue * 4L).coerceAtLeast(0L)
    val annualCosts = (rawBusiness.quarterlyExpenses * 4L).coerceAtLeast(0L)
    val newEnterprise = PublicEnterprise(
      id = newEntId,
      countryId = country.id,
      regionId = cityRegionId,
      name = rawBusiness.name,
      sector = mappedSector,
      ownershipStructure = PublicOwnershipStructure.FULL_STATE,
      governmentOwnershipPct = 100.0,
      privateOwnershipPct = 0.0,
      appointedDirectorName = "Public Transition Board",
      directorCompetence = (55 + (rawBusiness.reputation / 4)).coerceIn(45, 88),
      strategicMandate = cleanJustification,
      assets = maxOf(rawBusiness.valuation + assumedDebt, compensation),
      liabilities = assumedDebt,
      debt = assumedDebt,
      cashReserve = rawBusiness.cashReserve.coerceAtLeast(0L),
      annualRevenue = annualRevenue,
      annualCosts = annualCosts,
      annualProfitOrLoss = rawBusiness.quarterlyProfit * 4L,
      workforceCount = rawBusiness.employeesCount.coerceAtLeast(1),
      wagePerEmployeeAnnual = annualWage,
      productivityIndex = 100.0,
      productionOutputIndex = 100.0,
      marketSharePct = (5.0 + rawBusiness.branchesCount * 2.5).coerceIn(4.0, 45.0),
      publicServiceObligationScore = (assessment.strategicImportanceScore + 6).coerceIn(40, 95),
      foundedYear = rawBusiness.foundedYear,
      status = PublicEnterpriseEngine.STATUS_ACTIVE,
    )

    val nextOwnershipId = (working.enterpriseOwnerships.maxOfOrNull { it.id } ?: 0L) + 1L
    val newOwnershipRecord = EnterpriseOwnershipRecord(
      id = nextOwnershipId,
      enterpriseId = newEntId,
      ownerType = "GOVERNMENT",
      ownerName = "${country.name} National Treasury",
      ownershipPct = 100.0,
      effectiveYear = fiscalYear,
    )

    val newEmployeeRows = buildNationalizedEmployeeSummaries(
      existingAll = working.enterpriseEmployees,
      enterprise = newEnterprise,
    )

    val approvalDelta = computeNationalizationApprovalDelta(assessment)
    val voteMarginLabel = "${vote.votesFor}–${vote.votesAgainst} (${formatOneDecimal(vote.supportPct)}%)"
    val nextNatId = (working.nationalizationRecords.maxOfOrNull { it.id } ?: 0L) + 1L
    val natRecord = NationalizationRecord(
      id = nextNatId,
      countryId = country.id,
      targetBusinessId = rawBusiness.id,
      targetName = rawBusiness.name,
      sector = rawBusiness.sector.label,
      compensationPaid = compensation,
      assumedDebt = assumedDebt,
      legalAuthority = rule.nationalizationApprovalLabel,
      legislatureVoteMargin = voteMarginLabel,
      publicApprovalDelta = approvalDelta,
      year = fiscalYear,
    )

    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + approvalDelta).coerceIn(10, 95)
    )

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = fiscalYear,
      policyArea = POLICY_AREA_OWNERSHIP_TRANSITION,
      title = "Nationalization: ${rawBusiness.name}",
      actorName = player.fullName,
      actorOfficeTitle = office.title,
      summary = "Nationalized ${rawBusiness.name} (${rawBusiness.sector.label}) via ${rule.nationalizationApprovalLabel}; vote $voteMarginLabel; fair compensation ${country.currency.format(compensation)}, debt assumed ${country.currency.format(assumedDebt)}.",
      fiscalImpact = -compensation,
      approvalImpact = approvalDelta,
      outcomeStatus = "ENACTED",
    )

    val seqNo = working.world.nextSequenceNo
    val lifeEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.POLITICAL,
      title = "Nationalized ${rawBusiness.name}",
      description = "${player.fullName} (${office.title}) enacted the nationalization of ${rawBusiness.name} ($voteMarginLabel), paying ${country.currency.format(compensation)} in compensation from Public Investments.",
      deltaSummary = "SOE Created, Compensation ${country.currency.format(compensation)}",
      isMajor = true,
      isPolitical = true,
      isNews = true,
    )

    val newsId = (working.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val newsItem = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Politics",
      headline = "${country.name} Nationalizes ${rawBusiness.name} in ${rawBusiness.sector.label} Sector",
      summary = "Following a $voteMarginLabel vote in ${country.legislatureName}, ${rawBusiness.name} enters state ownership with ${country.currency.format(compensation)} compensation.",
      impactTag = "NATIONALIZATION",
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      businesses = updatedBusinesses,
      publicEnterprises = working.publicEnterprises + newEnterprise,
      enterpriseOwnerships = working.enterpriseOwnerships + newOwnershipRecord,
      enterpriseEmployees = working.enterpriseEmployees + newEmployeeRows,
      nationalizationRecords = working.nationalizationRecords + natRecord,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + lifeEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
      recentNews = (working.recentNews + newsItem).takeLast(SimulationEngine.MAX_RECENT_NEWS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = lifeEvent,
      feedbackMessage = "Nationalized ${rawBusiness.name} (vote $voteMarginLabel; compensation ${country.currency.format(compensation)}).",
      success = true,
    )
  }

  /**
   * Executes a capital & operational turnaround restructuring for [enterpriseId] using remaining
   * [BudgetDepartment.SOE_SUPPORT] allocation, trimming debt and operating costs, improving director
   * competence and productivity, and recording restructuring audit entries.
   */
  fun restructureEnterprise(
    snapshot: GameSnapshot,
    enterpriseId: Long,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val office = budgetEngine.resolveActiveOffice(snapshot)
    if (office == null || office.level.tierRank < PoliticalLevel.REGIONAL.tierRank) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Enterprise restructuring requires a Regional, National Legislature, Cabinet, or Head of State office.",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    val enterprise = snapshot.publicEnterprises.firstOrNull {
      it.id == enterpriseId && it.countryId == country.id
    } ?: return EngineActionResult(
      snapshot = snapshot,
      loggedEvent = null,
      feedbackMessage = "Public enterprise #$enterpriseId not found in ${country.name}.",
      success = false,
    )

    if (enterprise.status != PublicEnterpriseEngine.STATUS_ACTIVE &&
      enterprise.status != PublicEnterpriseEngine.STATUS_RESTRUCTURING
    ) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${enterprise.name} cannot be restructured while ${enterprise.status.lowercase()}.",
        success = false,
      )
    }

    val debtRetirementTarget = (enterprise.debt * 0.25).roundToLong()
    val operatingTurnaroundCost = maxOf(
      (enterprise.annualCosts * 0.08).roundToLong(),
      (enterprise.assets * 0.03).roundToLong(),
    )
    val injectionCost = (debtRetirementTarget + operatingTurnaroundCost).coerceAtLeast(100_000L)

    var working = budgetEngine.ensureAnnualBudget(snapshot)
    val (canSpend, budgetError) = budgetEngine.canSpendWithinBudget(
      snapshot = working,
      department = BudgetDepartment.SOE_SUPPORT,
      amount = injectionCost,
    )
    if (!canSpend) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetError ?: "Insufficient SOE Support budget for restructuring injection.",
        success = false,
      )
    }

    working = budgetEngine.recordDepartmentSpend(
      snapshot = working,
      department = BudgetDepartment.SOE_SUPPORT,
      amount = injectionCost,
    )

    val preStrategic = computeSoeStrategicImportance(enterprise)
    val preValuation = computeSoeValuation(enterprise, preStrategic, working.countryState.macroCycle)

    val debtTrimmed = minOf(enterprise.debt, debtRetirementTarget + (injectionCost * 0.15).roundToLong())
    val nextDebt = (enterprise.debt - debtTrimmed).coerceAtLeast(0L)
    val nextLiabilities = (enterprise.liabilities - debtTrimmed).coerceAtLeast(nextDebt)
    val nextCosts = (enterprise.annualCosts * 0.88).roundToLong().coerceAtLeast(0L)
    val nextProfit = enterprise.annualRevenue - nextCosts
    val nextCompetence = (enterprise.directorCompetence + 10).coerceIn(0, 98)
    val nextProductivity = roundOneDecimal((enterprise.productivityIndex + 9.5).coerceAtMost(190.0))
    val nextOutput = roundOneDecimal((enterprise.productionOutputIndex + 6.0).coerceAtMost(195.0))
    val nextCashReserve = enterprise.cashReserve + (injectionCost * 0.20).roundToLong()

    val employmentDelta = if (enterprise.annualProfitOrLoss < 0L && enterprise.workforceCount > 25) {
      -(enterprise.workforceCount * 0.04).roundToInt().coerceAtLeast(1)
    } else {
      0
    }
    val nextWorkforce = (enterprise.workforceCount + employmentDelta).coerceAtLeast(1)

    val updatedEnterprise = enterprise.copy(
      directorCompetence = nextCompetence,
      debt = nextDebt,
      liabilities = nextLiabilities,
      cashReserve = nextCashReserve,
      annualCosts = nextCosts,
      annualProfitOrLoss = nextProfit,
      workforceCount = nextWorkforce,
      productivityIndex = nextProductivity,
      productionOutputIndex = nextOutput,
      status = PublicEnterpriseEngine.STATUS_ACTIVE,
    )

    val updatedEnterprises = working.publicEnterprises.map {
      if (it.id == enterprise.id) updatedEnterprise else it
    }
    val updatedEmployeeRows = if (employmentDelta < 0) {
      adjustEmployeeSummariesAfterTrim(
        existingAll = working.enterpriseEmployees,
        enterpriseId = enterprise.id,
        trimmedWorkers = -employmentDelta,
      )
    } else {
      working.enterpriseEmployees
    }

    val date = working.world.currentDate
    val nextPrivId = (working.privatizationRecords.maxOfOrNull { it.id } ?: 0L) + 1L
    val restructuringRecord = PrivatizationRecord(
      id = nextPrivId,
      countryId = country.id,
      enterpriseId = enterprise.id,
      enterpriseName = enterprise.name,
      transitionType = OwnershipTransitionType.RESTRUCTURING,
      ownershipSoldPct = 0.0,
      saleProceedsToTreasury = 0L,
      buyerName = "State Turnaround & Restructuring Authority",
      valuationAtSale = preValuation,
      employmentImpact = employmentDelta,
      approvalProcess = "${office.title} (${BudgetDepartment.SOE_SUPPORT.label})",
      year = date.year,
    )

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = date.year,
      policyArea = POLICY_AREA_OWNERSHIP_TRANSITION,
      title = "Corporate Restructuring: ${enterprise.name}",
      actorName = player.fullName,
      actorOfficeTitle = office.title,
      summary = "Injected ${country.currency.format(injectionCost)} from SOE Support: trimmed debt by ${country.currency.format(debtTrimmed)}, cut costs 12%, raised competence to $nextCompetence/100 and productivity to $nextProductivity.",
      fiscalImpact = -injectionCost,
      approvalImpact = 1,
      outcomeStatus = "RESTRUCTURED",
    )

    val seqNo = working.world.nextSequenceNo
    val lifeEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = "Restructured ${enterprise.name}",
      description = "${player.fullName} (${office.title}) funded a ${country.currency.format(injectionCost)} turnaround for ${enterprise.name}, reducing debt to ${country.currency.format(nextDebt)} and lifting productivity to $nextProductivity.",
      deltaSummary = "SOE Support -${country.currency.format(injectionCost)}, Debt -${country.currency.format(debtTrimmed)}, Productivity $nextProductivity",
      isMajor = true,
      isPolitical = true,
      isNews = false,
    )

    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + 1).coerceIn(10, 95)
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      publicEnterprises = updatedEnterprises,
      enterpriseEmployees = updatedEmployeeRows,
      privatizationRecords = working.privatizationRecords + restructuringRecord,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + lifeEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = lifeEvent,
      feedbackMessage = "Restructured ${enterprise.name} with ${country.currency.format(injectionCost)} SOE Support (Debt -${country.currency.format(debtTrimmed)}, Competence $nextCompetence/100).",
      success = true,
    )
  }

  // ── Valuation, Impact & Legislative Simulation Helpers ──────────────────────

  private fun resolveGovernanceRule(snapshot: GameSnapshot): GovernmentGovernanceRule {
    val countryId = snapshot.countryConfig.id
    return snapshot.governanceRules.firstOrNull { it.countryId == countryId }
      ?: catalog.getGovernanceRule(countryId)
  }

  private fun ensureGovernanceRuleSeeded(
    snapshot: GameSnapshot,
    rule: GovernmentGovernanceRule,
  ): GameSnapshot =
    if (snapshot.governanceRules.any { it.countryId == rule.countryId }) {
      snapshot
    } else {
      snapshot.copy(governanceRules = snapshot.governanceRules + rule)
    }

  private fun computeSoeStrategicImportance(enterprise: PublicEnterprise): Int {
    val sectorBase = when (enterprise.sector) {
      PublicEnterpriseSector.ENERGY,
      PublicEnterpriseSector.WATER,
      PublicEnterpriseSector.TRANSPORTATION,
      PublicEnterpriseSector.HEALTHCARE -> 84
      PublicEnterpriseSector.TELECOMMUNICATIONS,
      PublicEnterpriseSector.BANKING,
      PublicEnterpriseSector.PHARMACEUTICALS -> 76
      PublicEnterpriseSector.AGRICULTURE,
      PublicEnterpriseSector.LOGISTICS,
      PublicEnterpriseSector.STEEL,
      PublicEnterpriseSector.MINING -> 68
      PublicEnterpriseSector.INSURANCE,
      PublicEnterpriseSector.MANUFACTURING,
      PublicEnterpriseSector.TECHNOLOGY,
      PublicEnterpriseSector.HOUSING -> 58
      PublicEnterpriseSector.CONSTRUCTION,
      PublicEnterpriseSector.FOOD_PROCESSING -> 50
    }
    val raw = sectorBase * 0.45 +
      enterprise.publicServiceObligationScore.coerceIn(0, 100) * 0.38 +
      enterprise.marketSharePct.coerceIn(0.0, 100.0) * 0.25
    return raw.roundToInt().coerceIn(10, 99)
  }

  private fun computeSoeCommercialViability(
    enterprise: PublicEnterprise,
    macroCycle: MacroCycle,
  ): Int {
    val profitMarginPct = if (enterprise.annualRevenue > 0L) {
      (enterprise.annualProfitOrLoss.toDouble() / enterprise.annualRevenue.toDouble()) * 100.0
    } else if (enterprise.annualProfitOrLoss >= 0L) {
      5.0
    } else {
      -15.0
    }
    val marginScore = profitMarginPct.coerceIn(-25.0, 28.0)
    val leverageRatio = enterprise.debt.toDouble() / maxOf(1L, enterprise.assets).toDouble()
    val leveragePenalty = (leverageRatio * 34.0).coerceIn(0.0, 32.0)
    val productivityAdj = (enterprise.productivityIndex - 95.0) * 0.30
    val competenceAdj = (enterprise.directorCompetence - 55) * 0.25
    val cycleAdj = when (macroCycle) {
      MacroCycle.EXPANSION -> 5.0
      MacroCycle.STEADY -> 0.0
      MacroCycle.SLOWDOWN -> -4.0
      MacroCycle.RECESSION -> -9.0
    }
    return (54.0 + marginScore - leveragePenalty + productivityAdj + competenceAdj + cycleAdj)
      .roundToInt()
      .coerceIn(5, 98)
  }

  private fun computeSoeValuation(
    enterprise: PublicEnterprise,
    strategicScore: Int,
    macroCycle: MacroCycle,
  ): Long {
    val effectiveLiabilities = maxOf(enterprise.liabilities, enterprise.debt)
    val netAssetValue = (enterprise.assets - effectiveLiabilities).coerceAtLeast(0L)

    val cycleBonus = when (macroCycle) {
      MacroCycle.EXPANSION -> 0.8
      MacroCycle.STEADY -> 0.0
      MacroCycle.SLOWDOWN -> -0.6
      MacroCycle.RECESSION -> -1.2
    }
    val earningsMultiple = (
      5.0 +
        (enterprise.productivityIndex / 50.0) +
        (enterprise.directorCompetence / 50.0) +
        cycleBonus
      ).coerceIn(4.0, 12.0)

    val earningsValue = if (enterprise.annualProfitOrLoss > 0L) {
      (enterprise.annualProfitOrLoss.toDouble() * earningsMultiple).roundToLong()
    } else {
      val franchiseBase = (enterprise.annualRevenue * 0.45).roundToLong()
      val lossDrag = (enterprise.annualProfitOrLoss * 2.5).roundToLong()
      (franchiseBase + lossDrag).coerceAtLeast(0L)
    }

    val strategicRate = (strategicScore / 100.0) * 0.25 +
      (enterprise.marketSharePct.coerceIn(0.0, 100.0) / 100.0) * 0.15
    val strategicPremium = ((netAssetValue + earningsValue).toDouble() * strategicRate).roundToLong()

    val floorValuation = (enterprise.assets * 0.20).roundToLong().coerceAtLeast(1L)
    return (netAssetValue + earningsValue + strategicPremium).coerceAtLeast(floorValuation)
  }

  private fun computePrivatizationEmploymentDelta(
    enterprise: PublicEnterprise,
    transitionType: OwnershipTransitionType,
    salePct: Double,
    viabilityScore: Int,
  ): Int {
    val headcount = enterprise.workforceCount.coerceAtLeast(0)
    if (headcount == 0) return 0
    val saleFactor = (salePct / 100.0).coerceIn(0.05, 1.0)
    return when (transitionType) {
      OwnershipTransitionType.JOINT_VENTURE_CONVERSION -> {
        val growthRate = if (viabilityScore >= 65) 0.03 else -0.03
        (headcount * growthRate * saleFactor).roundToInt()
      }
      OwnershipTransitionType.SUBSIDIARY_SALE -> {
        -(headcount * 0.05 * saleFactor).roundToInt()
      }
      else -> {
        val inefficiencyGap = ((105.0 - enterprise.productivityIndex).coerceIn(0.0, 30.0)) / 30.0
        val trimRate = 0.03 + inefficiencyGap * 0.09
        -(headcount * trimRate * saleFactor).roundToInt()
      }
    }
  }

  private fun computePrivatizationCompetitionDelta(
    enterprise: PublicEnterprise,
    transitionType: OwnershipTransitionType,
    salePct: Double,
  ): Int {
    val isNaturalMonopoly = enterprise.marketSharePct >= 55.0 &&
      enterprise.sector in setOf(
        PublicEnterpriseSector.WATER,
        PublicEnterpriseSector.TRANSPORTATION,
        PublicEnterpriseSector.ENERGY,
      )
    if (isNaturalMonopoly && transitionType == OwnershipTransitionType.FULL_PRIVATIZATION) {
      return -4
    }
    val baseGain = when (transitionType) {
      OwnershipTransitionType.FULL_PRIVATIZATION -> 9
      OwnershipTransitionType.MAJORITY_SALE -> 7
      OwnershipTransitionType.JOINT_VENTURE_CONVERSION -> 5
      OwnershipTransitionType.PARTIAL_PRIVATIZATION -> 4
      OwnershipTransitionType.SUBSIDIARY_SALE -> 3
      else -> 0
    }
    val shareBonus = ((enterprise.marketSharePct / 20.0) * (salePct / 100.0)).roundToInt()
    return (baseGain + shareBonus).coerceIn(-6, 14)
  }

  private fun computePrivatizationPriceEffectPct(
    enterprise: PublicEnterprise,
    transitionType: OwnershipTransitionType,
    salePct: Double,
  ): Double {
    val saleScale = (salePct / 100.0).coerceIn(0.1, 1.0)
    val baseShift = if (enterprise.publicServiceObligationScore >= 78) {
      6.5
    } else if (enterprise.publicServiceObligationScore >= 60) {
      2.4
    } else {
      -1.8
    }
    val jvDamping = if (transitionType == OwnershipTransitionType.JOINT_VENTURE_CONVERSION) 0.65 else 1.0
    return roundTwoDecimals(baseShift * saleScale * jvDamping)
  }

  private fun buildPrivatizationObligationNote(
    enterprise: PublicEnterprise,
    transitionType: OwnershipTransitionType,
  ): String {
    val score = enterprise.publicServiceObligationScore
    return when {
      score >= 80 && transitionType == OwnershipTransitionType.FULL_PRIVATIZATION ->
        "High universal-service sensitivity ($score/100): full exit requires statutory tariff caps and service guarantees."
      score >= 65 ->
        "Moderate public-service obligation ($score/100): concession terms should preserve regional service coverage."
      else ->
        "Low public-service restriction ($score/100): commercial discipline aligns well with private capital."
    }
  }

  private fun computeFairCompensation(business: BusinessRecord, countryId: String): Long {
    val annualizedProfit = (business.quarterlyProfit * 4L).coerceAtLeast(0L)
    val earningsFloor = (annualizedProfit * 6L) + business.cashReserve.coerceAtLeast(0L)
    val marketBase = maxOf(business.valuation, earningsFloor, 1L)
    val solatiumRate = when (countryId) {
      CountryIds.AUSTRALIA -> 0.15
      CountryIds.UNITED_KINGDOM -> 0.12
      else -> 0.10
    }
    return (marketBase.toDouble() * (1.0 + solatiumRate)).roundToLong().coerceAtLeast(1L)
  }

  private fun computeBusinessViability(business: BusinessRecord): Int {
    val marginPct = if (business.quarterlyRevenue > 0L) {
      (business.quarterlyProfit.toDouble() / business.quarterlyRevenue.toDouble()) * 100.0
    } else {
      0.0
    }
    val debtRatio = business.debt.toDouble() / maxOf(1L, business.valuation).toDouble()
    val raw = 50.0 + marginPct.coerceIn(-20.0, 28.0) - (debtRatio * 30.0).coerceIn(0.0, 28.0) + (business.reputation - 50) * 0.25
    return raw.roundToInt().coerceIn(8, 98)
  }

  private fun computeBusinessStrategicImportance(business: BusinessRecord): Int {
    val sectorBase = when (business.sector) {
      BusinessSector.HEALTHCARE,
      BusinessSector.FINANCE,
      BusinessSector.TRANSPORTATION -> 78
      BusinessSector.MANUFACTURING,
      BusinessSector.TECHNOLOGY,
      BusinessSector.MEDIA -> 64
      BusinessSector.RETAIL,
      BusinessSector.REAL_ESTATE,
      BusinessSector.HOSPITALITY -> 42
    }
    val scaleBonus = minOf(16, (business.branchesCount * 2) + (business.employeesCount / 150))
    return (sectorBase + scaleBonus).coerceIn(15, 98)
  }

  private fun shouldRequireLegislativeVoteForPrivatization(
    rule: GovernmentGovernanceRule,
    enterprise: PublicEnterprise,
    transitionType: OwnershipTransitionType,
    salePct: Double,
    nextGovPct: Double,
  ): Boolean {
    if (!rule.legislativeApprovalForBudget) return false
    if (transitionType == OwnershipTransitionType.SUBSIDIARY_SALE &&
      salePct <= 25.0 &&
      nextGovPct >= 50.0
    ) {
      return false
    }
    if (enterprise.ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE &&
      salePct <= 20.0 &&
      nextGovPct >= 50.0
    ) {
      return false
    }
    return true
  }

  private fun simulateLegislativeFloorVote(
    snapshot: GameSnapshot,
    targetIdeologyEconomic: Int,
    requireSupermajority: Boolean,
    useRegionalSeats: Boolean,
    strategicResistance: Double,
  ): LegislativeVoteResult {
    val countryId = snapshot.countryConfig.id
    val approval = snapshot.countryState.governmentApproval.coerceIn(0, 100)
    val countryParties = snapshot.parties.filter { it.countryId == countryId }

    if (countryParties.isEmpty()) {
      val clout = (snapshot.politicalProfile.politicalInfluence * 0.20).coerceIn(0.0, 20.0)
      val forVotes = (approval + clout - strategicResistance * 40.0).roundToInt().coerceIn(10, 95)
      val total = 100
      val pct = (forVotes.toDouble() / total.toDouble()) * 100.0
      val passed = if (requireSupermajority) pct >= 66.7 else forVotes > 50
      return LegislativeVoteResult(
        votesFor = forVotes,
        votesAgainst = total - forVotes,
        totalSeats = total,
        requiredPct = if (requireSupermajority) 66.7 else 50.0,
        passed = passed,
      )
    }

    val seatsList = countryParties.map { party ->
      if (useRegionalSeats && party.seatsRegional > 0) {
        party.seatsRegional
      } else {
        party.seatsNational.coerceAtLeast(1)
      }
    }
    val totalSeats = seatsList.sum().coerceAtLeast(1)

    val rulingParty = countryParties.firstOrNull { it.id == snapshot.countryState.rulingPartyId }
      ?: countryParties.firstOrNull { it.isRuling }
      ?: countryParties.maxByOrNull { it.seatsNational }
    val playerPartyId = snapshot.politicalProfile.partyId
    val approvalShift = (approval - 50) * 0.0060
    val executiveClout = (
      snapshot.politicalProfile.politicalInfluence * 0.0020 +
        snapshot.politicalProfile.politicalConnections * 0.0012
      ).coerceIn(0.0, 0.25)

    var votesFor = 0
    for (i in countryParties.indices) {
      val party = countryParties[i]
      val seats = seatsList[i]
      val isRulingBloc = party.id == rulingParty?.id ||
        party.isRuling ||
        (rulingParty?.coalitionId != null && party.coalitionId == rulingParty.coalitionId)
      val isPlayerParty = playerPartyId != null && party.id == playerPartyId

      val econDist = abs(party.ideologyEconomic - targetIdeologyEconomic) / 100.0
      val ideologyFactor = (1.0 - econDist * 1.65).coerceIn(0.0, 1.0)
      val whipBase = when {
        isPlayerParty && snapshot.politicalProfile.isPartyLeader -> 0.38
        isPlayerParty -> 0.32
        isRulingBloc -> 0.28
        else -> 0.0
      }
      val cloutBonus = if (isRulingBloc || isPlayerParty) executiveClout else executiveClout * 0.35

      val supportRatio = (
        0.08 +
          ideologyFactor * 0.46 +
          whipBase +
          approvalShift +
          cloutBonus -
          strategicResistance
        ).coerceIn(0.03, 0.96)

      votesFor += (seats * supportRatio).roundToInt().coerceIn(0, seats)
    }

    val clampedFor = votesFor.coerceIn(0, totalSeats)
    val votesAgainst = totalSeats - clampedFor
    val supportPct = (clampedFor.toDouble() / totalSeats.toDouble()) * 100.0
    val passed = if (requireSupermajority) {
      supportPct >= 66.7
    } else {
      clampedFor > (totalSeats / 2)
    }

    return LegislativeVoteResult(
      votesFor = clampedFor,
      votesAgainst = votesAgainst,
      totalSeats = totalSeats,
      requiredPct = if (requireSupermajority) 66.7 else 50.0,
      passed = passed,
    )
  }

  private fun resolvePostPrivatizationStructure(
    current: PublicOwnershipStructure,
    transitionType: OwnershipTransitionType,
    nextGovPct: Double,
  ): PublicOwnershipStructure = when {
    nextGovPct <= 0.0 -> PublicOwnershipStructure.MINORITY_STATE
    transitionType == OwnershipTransitionType.JOINT_VENTURE_CONVERSION -> PublicOwnershipStructure.JOINT_VENTURE
    nextGovPct >= 99.9 -> current
    nextGovPct > 50.0 -> PublicOwnershipStructure.MAJORITY_STATE
    abs(nextGovPct - 50.0) <= PCT_EPSILON -> PublicOwnershipStructure.JOINT_VENTURE
    else -> PublicOwnershipStructure.MINORITY_STATE
  }

  private fun appendPrivatizationOwnershipRecords(
    existingAll: List<EnterpriseOwnershipRecord>,
    enterprise: PublicEnterprise,
    country: CountryConfig,
    buyerName: String,
    salePct: Double,
    nextGovPct: Double,
    nextStructure: PublicOwnershipStructure,
    effectiveYear: Int,
  ): List<EnterpriseOwnershipRecord> {
    var nextId = (existingAll.maxOfOrNull { it.id } ?: 0L) + 1L
    val otherEnterprises = existingAll.filter { it.enterpriseId != enterprise.id }
    val currentRows = existingAll.filter { it.enterpriseId == enterprise.id }.toMutableList()

    val govIdx = currentRows.indexOfFirst {
      it.ownerType == "GOVERNMENT" || it.ownerType == "MUNICIPAL_GOVERNMENT"
    }
    if (govIdx >= 0) {
      val prev = currentRows[govIdx]
      currentRows[govIdx] = prev.copy(
        ownershipPct = nextGovPct,
        effectiveYear = effectiveYear,
      )
    } else {
      if (enterprise.privateOwnershipPct > 0.0) {
        currentRows.add(
          EnterpriseOwnershipRecord(
            id = nextId++,
            enterpriseId = enterprise.id,
            ownerType = "PUBLIC_INVESTOR_FLOAT",
            ownerName = "Existing Private Shareholders",
            ownershipPct = enterprise.privateOwnershipPct,
            effectiveYear = enterprise.foundedYear,
          )
        )
      }
      currentRows.add(
        EnterpriseOwnershipRecord(
          id = nextId++,
          enterpriseId = enterprise.id,
          ownerType = if (enterprise.ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE) {
            "MUNICIPAL_GOVERNMENT"
          } else {
            "GOVERNMENT"
          },
          ownerName = "${country.name} Public Treasury",
          ownershipPct = nextGovPct,
          effectiveYear = effectiveYear,
        )
      )
    }

    val buyerOwnerType = if (nextStructure == PublicOwnershipStructure.JOINT_VENTURE) {
      "PRIVATE_PARTNER"
    } else {
      "PRIVATE_INVESTOR"
    }
    currentRows.add(
      EnterpriseOwnershipRecord(
        id = nextId,
        enterpriseId = enterprise.id,
        ownerType = buyerOwnerType,
        ownerName = buyerName,
        ownershipPct = salePct,
        effectiveYear = effectiveYear,
      )
    )

    return otherEnterprises + currentRows
  }

  private fun addAssetSalesRevenue(
    existingRevenues: List<GovernmentRevenueRecord>,
    working: GameSnapshot,
    proceeds: Long,
    fiscalYear: Int,
  ): List<GovernmentRevenueRecord> {
    val countryId = working.countryConfig.id
    val current = existingRevenues.firstOrNull {
      it.countryId == countryId && it.fiscalYear == fiscalYear
    }
    if (current != null) {
      return existingRevenues.map { rev ->
        if (rev.id == current.id) {
          rev.copy(
            assetSales = rev.assetSales + proceeds,
            totalRevenue = rev.totalRevenue + proceeds,
          )
        } else {
          rev
        }
      }
    }

    val nextRevId = (existingRevenues.maxOfOrNull { it.id } ?: 0L) + 1L
    val prior = existingRevenues
      .filter { it.countryId == countryId }
      .maxByOrNull { it.fiscalYear }
    val newRecord = if (prior != null) {
      val nonAssetBase = prior.incomeTax +
        prior.corporateTax +
        prior.consumptionTax +
        prior.customsDuties +
        prior.soeDividends +
        prior.serviceFees
      prior.copy(
        id = nextRevId,
        fiscalYear = fiscalYear,
        assetSales = proceeds,
        totalRevenue = nonAssetBase + proceeds,
      )
    } else {
      val projectedBase = working.governmentBudgets
        .firstOrNull { it.countryId == countryId && it.fiscalYear == fiscalYear }
        ?.projectedRevenue
        ?: 0L
      val incomeTax = (projectedBase * 0.35).roundToLong()
      val corporateTax = (projectedBase * 0.22).roundToLong()
      val consumptionTax = (projectedBase * 0.30).roundToLong()
      val customs = (projectedBase * 0.08).roundToLong()
      val fees = (projectedBase - incomeTax - corporateTax - consumptionTax - customs).coerceAtLeast(0L)
      GovernmentRevenueRecord(
        id = nextRevId,
        countryId = countryId,
        fiscalYear = fiscalYear,
        incomeTax = incomeTax,
        corporateTax = corporateTax,
        consumptionTax = consumptionTax,
        customsDuties = customs,
        soeDividends = 0L,
        serviceFees = fees,
        assetSales = proceeds,
        totalRevenue = projectedBase + proceeds,
      )
    }

    return existingRevenues + newRecord
  }

  private fun computePrivatizationApprovalDelta(
    assessment: TransitionImpactAssessment,
    nextGovPct: Double,
  ): Int = when {
    assessment.strategicImportanceScore >= 82 && nextGovPct <= 0.0 -> -2
    assessment.consumerPriceEffectPct >= 5.0 -> -1
    assessment.commercialViabilityScore < 45 -> 1
    else -> 0
  }

  private fun computeNationalizationApprovalDelta(assessment: TransitionImpactAssessment): Int =
    if (assessment.strategicImportanceScore >= 72) 2 else -1

  private fun mapBusinessSectorToPublicSector(sector: BusinessSector): PublicEnterpriseSector = when (sector) {
    BusinessSector.TECHNOLOGY -> PublicEnterpriseSector.TECHNOLOGY
    BusinessSector.HEALTHCARE -> PublicEnterpriseSector.HEALTHCARE
    BusinessSector.RETAIL -> PublicEnterpriseSector.LOGISTICS
    BusinessSector.MANUFACTURING -> PublicEnterpriseSector.MANUFACTURING
    BusinessSector.MEDIA -> PublicEnterpriseSector.TELECOMMUNICATIONS
    BusinessSector.HOSPITALITY -> PublicEnterpriseSector.FOOD_PROCESSING
    BusinessSector.FINANCE -> PublicEnterpriseSector.BANKING
    BusinessSector.TRANSPORTATION -> PublicEnterpriseSector.TRANSPORTATION
    BusinessSector.REAL_ESTATE -> PublicEnterpriseSector.HOUSING
  }

  private fun estimateDefaultAnnualWage(country: CountryConfig, sector: PublicEnterpriseSector): Long {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val scale = when (country.id) {
      CountryIds.INDIA -> 0.45 * fx
      CountryIds.UNITED_KINGDOM -> 0.85 * fx
      CountryIds.AUSTRALIA -> 0.80 * fx
      else -> 1.0 * fx
    }
    val usdBase = when (sector) {
      PublicEnterpriseSector.TECHNOLOGY,
      PublicEnterpriseSector.BANKING -> 58_000L
      PublicEnterpriseSector.HEALTHCARE,
      PublicEnterpriseSector.TELECOMMUNICATIONS -> 50_000L
      else -> 40_000L
    }
    return ((usdBase * scale * 0.65 / 100.0).roundToLong() * 100L).coerceAtLeast(1_500L)
  }

  private fun buildNationalizedEmployeeSummaries(
    existingAll: List<EnterpriseEmployeeSummary>,
    enterprise: PublicEnterprise,
  ): List<EnterpriseEmployeeSummary> {
    var nextId = (existingAll.maxOfOrNull { it.id } ?: 0L) + 1L
    val total = enterprise.workforceCount.coerceAtLeast(1)
    val avgWage = enterprise.wagePerEmployeeAnnual.coerceAtLeast(1L)
    if (total < 10) {
      return listOf(
        EnterpriseEmployeeSummary(
          id = nextId,
          enterpriseId = enterprise.id,
          gradeCode = "SOE-OP",
          roleCategory = PublicServiceCategory.SOE_EMPLOYEES,
          headcount = total,
          avgAnnualWage = avgWage,
        )
      )
    }

    val execCount = (total * 0.05).roundToInt().coerceAtLeast(1)
    val engCount = (total * 0.13).roundToInt().coerceAtLeast(1)
    val techCount = (total * 0.22).roundToInt().coerceAtLeast(1)
    val lineCount = (total - execCount - engCount - techCount).coerceAtLeast(1)
    val opsRole = if (enterprise.sector == PublicEnterpriseSector.HEALTHCARE) {
      PublicServiceCategory.GOVERNMENT_DOCTORS
    } else {
      PublicServiceCategory.INFRASTRUCTURE_STAFF
    }

    return listOf(
      EnterpriseEmployeeSummary(
        id = nextId++,
        enterpriseId = enterprise.id,
        gradeCode = "SOE-OP",
        roleCategory = PublicServiceCategory.SOE_EMPLOYEES,
        headcount = lineCount,
        avgAnnualWage = (avgWage * 0.88).roundToLong().coerceAtLeast(1L),
      ),
      EnterpriseEmployeeSummary(
        id = nextId++,
        enterpriseId = enterprise.id,
        gradeCode = "SOE-TECH",
        roleCategory = opsRole,
        headcount = techCount,
        avgAnnualWage = (avgWage * 1.05).roundToLong().coerceAtLeast(1L),
      ),
      EnterpriseEmployeeSummary(
        id = nextId++,
        enterpriseId = enterprise.id,
        gradeCode = "SOE-ENG",
        roleCategory = PublicServiceCategory.GOVT_ENGINEERS,
        headcount = engCount,
        avgAnnualWage = (avgWage * 1.28).roundToLong().coerceAtLeast(1L),
      ),
      EnterpriseEmployeeSummary(
        id = nextId,
        enterpriseId = enterprise.id,
        gradeCode = "SOE-EXEC",
        roleCategory = PublicServiceCategory.SENIOR_BUREAUCRATS,
        headcount = execCount,
        avgAnnualWage = (avgWage * 1.72).roundToLong().coerceAtLeast(1L),
      ),
    )
  }

  private fun adjustEmployeeSummariesAfterTrim(
    existingAll: List<EnterpriseEmployeeSummary>,
    enterpriseId: Long,
    trimmedWorkers: Int,
  ): List<EnterpriseEmployeeSummary> {
    if (trimmedWorkers <= 0) return existingAll
    val hasRows = existingAll.any { it.enterpriseId == enterpriseId }
    if (!hasRows) return existingAll
    var remainingToTrim = trimmedWorkers
    return existingAll.map { row ->
      if (row.enterpriseId != enterpriseId || remainingToTrim <= 0 || row.headcount <= 1) {
        row
      } else {
        val cut = minOf(remainingToTrim, row.headcount - 1)
        remainingToTrim -= cut
        row.copy(headcount = row.headcount - cut)
      }
    }
  }

  private fun roundOneDecimal(value: Double): Double =
    (value * 10.0).roundToLong() / 10.0

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  private fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToLong()
    val whole = tenths / 10L
    val frac = abs(tenths % 10L)
    return "$whole.$frac"
  }

  companion object {
    const val STATUS_NATIONALIZED: String = "NATIONALIZED"
    const val POLICY_AREA_OWNERSHIP_TRANSITION: String = "OWNERSHIP_TRANSITION"
    private const val PCT_EPSILON: Double = 0.01

    private val PRIVATIZATION_TYPES = setOf(
      OwnershipTransitionType.PARTIAL_PRIVATIZATION,
      OwnershipTransitionType.MAJORITY_SALE,
      OwnershipTransitionType.FULL_PRIVATIZATION,
      OwnershipTransitionType.SUBSIDIARY_SALE,
      OwnershipTransitionType.JOINT_VENTURE_CONVERSION,
    )
  }
}
