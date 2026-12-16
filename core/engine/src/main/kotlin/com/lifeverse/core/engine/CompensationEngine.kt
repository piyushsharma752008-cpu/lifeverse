package com.lifeverse.core.engine

import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PensionPolicy
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import com.lifeverse.core.model.PublicEmployeeCompensationRecord
import com.lifeverse.core.model.PublicPayCommissionProposal
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SalaryStructure
import com.lifeverse.core.model.SimDate
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Result of executing one annual public compensation & pension tick.
 */
data class CompensationAnnualOutcome(
  val updatedSnapshot: GameSnapshot,
  val totalPayrollCost: Long,
  val totalPensionCost: Long,
  val events: List<LifeEventRecord>,
)

/**
 * Pure-Kotlin public-sector compensation, independent pay-commission governance,
 * conflict-of-interest enforcement, statutory pension policy, and payroll budget engine.
 */
class CompensationEngine(
  private val catalog: PoliticalEconomyCatalog,
) {

  /**
   * Ensures [GameSnapshot.governanceRules], [GameSnapshot.salaryStructures], and
   * [GameSnapshot.pensionPolicies] are populated for the active country via [catalog].
   */
  fun ensureSeeded(snapshot: GameSnapshot): GameSnapshot {
    val country = snapshot.countryConfig
    val year = snapshot.world.currentDate.year

    val hasRule = snapshot.governanceRules.any { it.countryId == country.id }
    val hasStructures = snapshot.salaryStructures.any { it.countryId == country.id }
    val hasPension = snapshot.pensionPolicies.any { it.countryId == country.id }
    if (hasRule && hasStructures && hasPension) return snapshot

    val updatedRules = if (hasRule) {
      snapshot.governanceRules
    } else {
      snapshot.governanceRules + catalog.getGovernanceRule(country.id)
    }

    val updatedStructures = if (hasStructures) {
      snapshot.salaryStructures
    } else {
      snapshot.salaryStructures + catalog.seedSalaryStructures(country, year)
    }

    val updatedPensions = if (hasPension) {
      snapshot.pensionPolicies
    } else {
      snapshot.pensionPolicies + catalog.seedPensionPolicy(country, year)
    }

    return snapshot.copy(
      governanceRules = updatedRules,
      salaryStructures = updatedStructures,
      pensionPolicies = updatedPensions,
    )
  }

  /**
   * Proposes a public-sector salary band adjustment (and optional regional cost multiplier)
   * for [category], enforcing country-specific constitutional rules, conflict-of-interest bars,
   * office authority tiers, and independent pay-commission review queues.
   */
  fun proposeSalaryAdjustment(
    snapshot: GameSnapshot,
    category: PublicServiceCategory,
    adjustmentPct: Double,
    regionalMultiplier: Double? = null,
  ): EngineActionResult {
    val seeded = ensureSeeded(snapshot)
    val player = seeded.player
    val date = seeded.world.currentDate
    val country = seeded.countryConfig

    if (!player.isAlive) {
      return EngineActionResult(seeded, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (adjustmentPct.isNaN() || adjustmentPct < -30.0 || adjustmentPct > 50.0) {
      return EngineActionResult(
        snapshot = seeded,
        loggedEvent = null,
        feedbackMessage = "Proposed salary adjustment must be between -30% and +50%.",
        success = false,
      )
    }
    if (regionalMultiplier != null && (regionalMultiplier.isNaN() || regionalMultiplier < 0.5 || regionalMultiplier > 2.5)) {
      return EngineActionResult(
        snapshot = seeded,
        loggedEvent = null,
        feedbackMessage = "Regional cost multiplier must be between 0.50x and 2.50x.",
        success = false,
      )
    }

    val rule = seeded.governanceRules.firstOrNull { it.countryId == country.id }
      ?: catalog.getGovernanceRule(country.id)
    val structure = seeded.salaryStructures.firstOrNull {
      it.countryId == country.id && it.category == category
    } ?: return EngineActionResult(
      snapshot = seeded,
      loggedEvent = null,
      feedbackMessage = "No salary structure found for ${category.label} in ${country.name}.",
      success = false,
    )

    val heldOffice = resolveHeldOffice(seeded)
      ?: return EngineActionResult(
        snapshot = seeded,
        loggedEvent = null,
        feedbackMessage = "You must hold an active public office to propose public-sector compensation changes.",
        success = false,
      )

    val targetMult = (regionalMultiplier ?: structure.regionalCostMultiplier).coerceIn(0.6, 2.0)
    val projectedBase = (structure.baseAnnualSalary * (1.0 + adjustmentPct / 100.0))
      .roundToLong()
      .coerceIn(structure.minBandAnnual, structure.maxBandAnnual)
    val projectedStructure = structure.copy(
      baseAnnualSalary = projectedBase,
      regionalCostMultiplier = targetMult,
      lastReviewedYear = date.year,
    )
    val fiscalDelta = projectedStructure.totalAnnualPayrollCost() - structure.totalAnnualPayrollCost()

    // Conflict-of-interest guard: elected officials cannot unilaterally raise their own pay
    val isPayIncrease = adjustmentPct > 0.0 ||
      (regionalMultiplier != null && regionalMultiplier > structure.regionalCostMultiplier)
    if (category == PublicServiceCategory.MINISTERS_ELECTED && rule.selfPayRaiseBlocked && isPayIncrease) {
      val proposalId = (seeded.payCommissionProposals.maxOfOrNull { it.id } ?: 0L) + 1L
      val conflictNotes =
        "Conflict-of-interest violation: ${rule.commissionName} rules forbid elected officials from directly raising ministerial or legislative pay."
      val rejectedProposal = PublicPayCommissionProposal(
        id = proposalId,
        countryId = country.id,
        proposedByCharId = player.id,
        proposerOfficeTitle = heldOffice.title,
        targetCategory = category,
        proposedAdjustmentPct = roundTwoDecimals(adjustmentPct),
        status = STATUS_REJECTED_CONFLICT,
        commissionReviewNotes = conflictNotes,
        fiscalCostAnnual = fiscalDelta,
        proposedYear = date.year,
        resolvedYear = date.year,
      )
      val seqNo = seeded.world.nextSequenceNo
      val event = buildCompEvent(
        sequenceNo = seqNo,
        date = date,
        title = "Pay Raise Blocked: Conflict of Interest",
        description = "${heldOffice.title} ${player.fullName} attempted a +${formatOneDecimal(adjustmentPct)}% adjustment for ${category.label}; blocked under ${rule.commissionName} ethics rules.",
        deltaSummary = "Status: REJECTED_CONFLICT",
        isMajor = true,
      )
      val updatedSnapshot = seeded.copy(
        world = seeded.world.copy(nextSequenceNo = seqNo + 1L),
        payCommissionProposals = seeded.payCommissionProposals + rejectedProposal,
        recentEvents = (seeded.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = seeded.totalEventCount + 1,
      )
      return EngineActionResult(
        snapshot = updatedSnapshot,
        loggedEvent = event,
        feedbackMessage = conflictNotes,
        success = false,
      )
    }

    val requiredLevel = requiredOfficeLevelForCategory(category)
    if (heldOffice.level.tierRank < requiredLevel.tierRank) {
      return EngineActionResult(
        snapshot = seeded,
        loggedEvent = null,
        feedbackMessage = "${heldOffice.title} lacks authority over ${category.label} (requires ${requiredLevel.label} or higher).",
        success = false,
      )
    }

    val nextProposalId = (seeded.payCommissionProposals.maxOfOrNull { it.id } ?: 0L) + 1L
    val multiplierTag = if (regionalMultiplier != null) " [$MULT_TAG_PREFIX${roundTwoDecimals(targetMult)}]" else ""

    return if (rule.compensationCommissionIndependent || structure.requiresCommissionApproval) {
      val proposal = PublicPayCommissionProposal(
        id = nextProposalId,
        countryId = country.id,
        proposedByCharId = player.id,
        proposerOfficeTitle = heldOffice.title,
        targetCategory = category,
        proposedAdjustmentPct = roundTwoDecimals(adjustmentPct),
        status = STATUS_PENDING_COMMISSION,
        commissionReviewNotes = "Referred to ${rule.commissionName} for independent fiscal, inflation, and benchmark review.$multiplierTag",
        fiscalCostAnnual = fiscalDelta,
        proposedYear = date.year,
        resolvedYear = null,
      )
      val seqNo = seeded.world.nextSequenceNo
      val event = buildCompEvent(
        sequenceNo = seqNo,
        date = date,
        title = "Submitted Pay Proposal to ${rule.commissionName}",
        description = "Proposed ${formatSignedPct(adjustmentPct)} salary adjustment for ${category.label} (est. annual cost ${country.currency.format(fiscalDelta)}).",
        deltaSummary = "Status: PENDING_COMMISSION",
      )
      val updatedSnapshot = seeded.copy(
        world = seeded.world.copy(nextSequenceNo = seqNo + 1L),
        payCommissionProposals = seeded.payCommissionProposals + proposal,
        recentEvents = (seeded.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = seeded.totalEventCount + 1,
      )
      EngineActionResult(
        snapshot = updatedSnapshot,
        loggedEvent = event,
        feedbackMessage = "Proposal submitted to ${rule.commissionName} for independent review (${category.label}: ${formatSignedPct(adjustmentPct)}).",
        success = true,
      )
    } else {
      val updatedStructures = seeded.salaryStructures.map { s ->
        if (s.id == structure.id) projectedStructure else s
      }
      val proposal = PublicPayCommissionProposal(
        id = nextProposalId,
        countryId = country.id,
        proposedByCharId = player.id,
        proposerOfficeTitle = heldOffice.title,
        targetCategory = category,
        proposedAdjustmentPct = roundTwoDecimals(adjustmentPct),
        status = STATUS_APPROVED_DIRECT,
        commissionReviewNotes = "Applied directly within statutory band [${country.currency.format(structure.minBandAnnual)}–${country.currency.format(structure.maxBandAnnual)}].",
        fiscalCostAnnual = fiscalDelta,
        proposedYear = date.year,
        resolvedYear = date.year,
      )
      val nextPolicyId = (seeded.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
      val policyEntry = EconomicPolicyHistoryEntry(
        id = nextPolicyId,
        countryId = country.id,
        year = date.year,
        policyArea = "Public Compensation",
        title = "${category.label} Pay Adjustment (${formatSignedPct(adjustmentPct)})",
        actorName = player.fullName,
        actorOfficeTitle = heldOffice.title,
        summary = "Adjusted base salary to ${country.currency.format(projectedBase)} (regional ${roundTwoDecimals(targetMult)}x).",
        fiscalImpact = -fiscalDelta,
        approvalImpact = if (adjustmentPct > 0.0) 1 else -1,
        outcomeStatus = STATUS_APPROVED_DIRECT,
      )
      val seqNo = seeded.world.nextSequenceNo
      val event = buildCompEvent(
        sequenceNo = seqNo,
        date = date,
        title = "Updated ${category.label} Pay Structure",
        description = "Applied ${formatSignedPct(adjustmentPct)} adjustment to ${category.label}; base salary is now ${country.currency.format(projectedBase)}.",
        deltaSummary = "Annual Payroll Impact ${country.currency.format(fiscalDelta)}",
      )
      val updatedSnapshot = syncPlayerPublicCompensation(
        seeded.copy(
          world = seeded.world.copy(nextSequenceNo = seqNo + 1L),
          salaryStructures = updatedStructures,
          payCommissionProposals = seeded.payCommissionProposals + proposal,
          economicPolicyHistory = seeded.economicPolicyHistory + policyEntry,
          recentEvents = (seeded.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = seeded.totalEventCount + 1,
        )
      )
      EngineActionResult(
        snapshot = updatedSnapshot,
        loggedEvent = event,
        feedbackMessage = "Applied ${formatSignedPct(adjustmentPct)} adjustment to ${category.label}.",
        success = true,
      )
    }
  }

  /**
   * Evaluates all [STATUS_PENDING_COMMISSION] proposals for the active country against fiscal
   * balance, inflation, public trust, macro cycle, and conflict-of-interest safeguards.
   */
  fun reviewPendingCommissionProposals(
    snapshot: GameSnapshot,
    rng: DeterministicRng,
  ): Pair<GameSnapshot, List<LifeEventRecord>> {
    val seeded = ensureSeeded(snapshot)
    val country = seeded.countryConfig
    val date = seeded.world.currentDate
    val pending = seeded.payCommissionProposals.filter {
      it.countryId == country.id && it.status == STATUS_PENDING_COMMISSION
    }
    if (pending.isEmpty()) return seeded to emptyList()

    val rule = seeded.governanceRules.firstOrNull { it.countryId == country.id }
      ?: catalog.getGovernanceRule(country.id)
    val latestBudget = seeded.governmentBudgets
      .filter { it.countryId == country.id }
      .maxByOrNull { it.fiscalYear }
    val deficitRatio = if (latestBudget != null && latestBudget.projectedRevenue > 0L) {
      latestBudget.surplusOrDeficit.toDouble() / latestBudget.projectedRevenue.toDouble()
    } else {
      0.0
    }
    val inflationPct = seeded.countryState.inflationPct
    val publicTrust = seeded.politicalProfile.publicTrust
    val macroCycle = seeded.countryState.macroCycle

    var structures = seeded.salaryStructures
    var policyHistory = seeded.economicPolicyHistory
    val updatedProposals = seeded.payCommissionProposals.toMutableList()
    val events = mutableListOf<LifeEventRecord>()
    var seqNo = seeded.world.nextSequenceNo

    for (proposal in pending) {
      val idx = updatedProposals.indexOfFirst { it.id == proposal.id }
      if (idx < 0) continue

      val structure = structures.firstOrNull {
        it.countryId == country.id && it.category == proposal.targetCategory
      }
      if (structure == null) {
        updatedProposals[idx] = proposal.copy(
          status = STATUS_REJECTED_COMMISSION,
          commissionReviewNotes = "${rule.commissionName}: No matching salary band found.",
          resolvedYear = date.year,
        )
        continue
      }

      // Conflict-of-interest re-check
      if (proposal.targetCategory == PublicServiceCategory.MINISTERS_ELECTED &&
        rule.selfPayRaiseBlocked &&
        proposal.proposedAdjustmentPct > 0.0
      ) {
        updatedProposals[idx] = proposal.copy(
          status = STATUS_REJECTED_CONFLICT,
          commissionReviewNotes = "${rule.commissionName} rejected self-directed pay increase under conflict-of-interest bar.",
          resolvedYear = date.year,
        )
        val ev = buildCompEvent(
          sequenceNo = seqNo++,
          date = date,
          title = "${rule.commissionName}: Rejected ${proposal.targetCategory.label}",
          description = "${rule.commissionName} blocked a +${formatOneDecimal(proposal.proposedAdjustmentPct)}% raise for ${proposal.targetCategory.label} due to conflict-of-interest rules.",
          deltaSummary = "Status: REJECTED_CONFLICT",
        )
        events.add(ev)
        continue
      }

      val requestedMult = extractRequestedMultiplier(proposal.commissionReviewNotes)
        ?.coerceIn(0.6, 2.0) ?: structure.regionalCostMultiplier
      val multDeltaPct = ((requestedMult / structure.regionalCostMultiplier.coerceAtLeast(0.5)) - 1.0) * 100.0
      val effectiveAdjPct = proposal.proposedAdjustmentPct + multDeltaPct

      val approved = evaluateCommissionApproval(
        adjustmentPct = effectiveAdjPct,
        deficitRatio = deficitRatio,
        inflationPct = inflationPct,
        publicTrust = publicTrust,
        macroCycle = macroCycle,
        rng = rng,
      )

      if (approved) {
        val newBase = (structure.baseAnnualSalary * (1.0 + proposal.proposedAdjustmentPct / 100.0))
          .roundToLong()
          .coerceIn(structure.minBandAnnual, structure.maxBandAnnual)
        val newStructure = structure.copy(
          baseAnnualSalary = newBase,
          regionalCostMultiplier = requestedMult,
          lastReviewedYear = date.year,
        )
        val actualFiscalCost = newStructure.totalAnnualPayrollCost() - structure.totalAnnualPayrollCost()
        structures = structures.map { if (it.id == structure.id) newStructure else it }

        updatedProposals[idx] = proposal.copy(
          status = STATUS_APPROVED,
          fiscalCostAnnual = actualFiscalCost,
          commissionReviewNotes = "${rule.commissionName} endorsed ${formatSignedPct(proposal.proposedAdjustmentPct)} within band (inflation ${formatOneDecimal(inflationPct)}%, trust $publicTrust).",
          resolvedYear = date.year,
        )
        val nextHistoryId = (policyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
        policyHistory = policyHistory + EconomicPolicyHistoryEntry(
          id = nextHistoryId,
          countryId = country.id,
          year = date.year,
          policyArea = "Pay Commission Review",
          title = "${rule.commissionName}: ${proposal.targetCategory.label} (${formatSignedPct(proposal.proposedAdjustmentPct)})",
          actorName = rule.commissionName,
          actorOfficeTitle = proposal.proposerOfficeTitle,
          summary = "Endorsed adjustment; base pay set to ${country.currency.format(newBase)}.",
          fiscalImpact = -actualFiscalCost,
          approvalImpact = 1,
          outcomeStatus = STATUS_APPROVED,
        )
        events.add(
          buildCompEvent(
            sequenceNo = seqNo++,
            date = date,
            title = "${rule.commissionName} Approved ${proposal.targetCategory.label} Pay",
            description = "Endorsed ${formatSignedPct(proposal.proposedAdjustmentPct)} adjustment; base pay is now ${country.currency.format(newBase)}.",
            deltaSummary = "Payroll ${country.currency.format(actualFiscalCost)}/yr",
          )
        )
      } else {
        val reason = when {
          deficitRatio < -0.05 -> "fiscal deficit pressure"
          inflationPct >= 7.5 && proposal.proposedAdjustmentPct > inflationPct -> "inflationary risk"
          proposal.proposedAdjustmentPct > 15.0 -> "excessive payroll expansion"
          else -> "tight fiscal headroom and low public trust"
        }
        updatedProposals[idx] = proposal.copy(
          status = STATUS_REJECTED_COMMISSION,
          commissionReviewNotes = "${rule.commissionName} rejected ${formatSignedPct(proposal.proposedAdjustmentPct)} citing $reason.",
          resolvedYear = date.year,
        )
        events.add(
          buildCompEvent(
            sequenceNo = seqNo++,
            date = date,
            title = "${rule.commissionName} Rejected ${proposal.targetCategory.label} Raise",
            description = "Declined ${formatSignedPct(proposal.proposedAdjustmentPct)} proposal due to $reason.",
            deltaSummary = "Status: REJECTED",
          )
        )
      }
    }

    val synced = syncPlayerPublicCompensation(
      seeded.copy(
        world = seeded.world.copy(nextSequenceNo = seqNo),
        salaryStructures = structures,
        payCommissionProposals = updatedProposals,
        economicPolicyHistory = policyHistory,
        recentEvents = (seeded.recentEvents + events).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = seeded.totalEventCount + events.size,
      )
    )
    return synced to events
  }

  /**
   * Updates the active country's statutory [PensionPolicy], requiring national legislative,
   * executive, or Head of State authority.
   */
  fun updatePensionPolicy(
    snapshot: GameSnapshot,
    replacementRatePct: Double,
    employerContribPct: Double,
    eligibilityAge: Int,
  ): EngineActionResult {
    val seeded = ensureSeeded(snapshot)
    val player = seeded.player
    val date = seeded.world.currentDate
    val country = seeded.countryConfig

    if (!player.isAlive) {
      return EngineActionResult(seeded, null, "${player.fullName} is no longer alive.", success = false)
    }

    val heldOffice = resolveHeldOffice(seeded)
    if (heldOffice == null || heldOffice.level.tierRank < PoliticalLevel.NATIONAL_LEGISLATURE.tierRank) {
      return EngineActionResult(
        snapshot = seeded,
        loggedEvent = null,
        feedbackMessage = "Updating national pension policy requires National Legislature, National Executive, or Head of State office.",
        success = false,
      )
    }

    if (replacementRatePct.isNaN() || replacementRatePct < 20.0 || replacementRatePct > 85.0) {
      return EngineActionResult(seeded, null, "Pension replacement rate must be between 20% and 85%.", success = false)
    }
    if (employerContribPct.isNaN() || employerContribPct < 2.0 || employerContribPct > 25.0) {
      return EngineActionResult(seeded, null, "Employer pension contribution must be between 2% and 25%.", success = false)
    }
    if (eligibilityAge !in 55..72) {
      return EngineActionResult(seeded, null, "Pension eligibility age must be between 55 and 72.", success = false)
    }

    val currentPolicy = seeded.pensionPolicies.firstOrNull { it.countryId == country.id }
      ?: catalog.seedPensionPolicy(country, date.year)

    val repRatio = (replacementRatePct / currentPolicy.replacementRatePct.coerceAtLeast(10.0)).coerceIn(0.4, 2.2)
    val contribFactor = (1.0 + (employerContribPct - currentPolicy.employerContributionPct) * 0.025).coerceIn(0.7, 1.5)
    val ageFactor = (1.0 + (currentPolicy.eligibilityAge - eligibilityAge) * 0.04).coerceIn(0.72, 1.40)
    val updatedCost = (currentPolicy.annualBudgetCost * repRatio * contribFactor * ageFactor)
      .roundToLong()
      .coerceAtLeast(1_000_000L)
    val budgetDelta = updatedCost - currentPolicy.annualBudgetCost

    val updatedPolicy = currentPolicy.copy(
      eligibilityAge = eligibilityAge,
      replacementRatePct = roundTwoDecimals(replacementRatePct),
      employerContributionPct = roundTwoDecimals(employerContribPct),
      annualBudgetCost = updatedCost,
      lastUpdatedYear = date.year,
    )
    val updatedPolicies = if (seeded.pensionPolicies.any { it.countryId == country.id }) {
      seeded.pensionPolicies.map { if (it.countryId == country.id) updatedPolicy else it }
    } else {
      seeded.pensionPolicies + updatedPolicy
    }

    val approvalShift = (
      (if (replacementRatePct > currentPolicy.replacementRatePct) 2 else if (replacementRatePct < currentPolicy.replacementRatePct) -2 else 0) +
        (if (eligibilityAge < currentPolicy.eligibilityAge) 2 else if (eligibilityAge > currentPolicy.eligibilityAge) -2 else 0)
      ).coerceIn(-4, 4)

    val updatedCountryState = seeded.countryState.copy(
      governmentApproval = (seeded.countryState.governmentApproval + approvalShift).coerceIn(10, 95),
    )
    val updatedAllCountries = seeded.allCountriesState.map { st ->
      if (st.countryId == country.id) updatedCountryState else st
    }
    val updatedPolitics = seeded.politicalProfile.copy(
      publicApproval = (seeded.politicalProfile.publicApproval + approvalShift).coerceIn(0, 100),
      politicalExperience = seeded.politicalProfile.politicalExperience + 2,
    )

    val nextHistoryId = (seeded.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val historyEntry = EconomicPolicyHistoryEntry(
      id = nextHistoryId,
      countryId = country.id,
      year = date.year,
      policyArea = "Pensions & Retirement",
      title = "Reformed ${updatedPolicy.name}",
      actorName = player.fullName,
      actorOfficeTitle = heldOffice.title,
      summary = "Replacement ${formatOneDecimal(replacementRatePct)}%, Employer ${formatOneDecimal(employerContribPct)}%, Eligibility age $eligibilityAge.",
      fiscalImpact = -budgetDelta,
      approvalImpact = approvalShift,
      outcomeStatus = "ENACTED",
    )

    val seqNo = seeded.world.nextSequenceNo
    val event = buildCompEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Updated National Pension Policy",
      description = "${heldOffice.title} ${player.fullName} set ${updatedPolicy.name} replacement to ${formatOneDecimal(replacementRatePct)}%, employer contrib ${formatOneDecimal(employerContribPct)}%, eligibility age $eligibilityAge.",
      deltaSummary = "Annual Cost ${country.currency.format(updatedCost)}",
      isMajor = true,
      isNews = true,
    )
    val newsId = (seeded.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val news = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Economy",
      headline = "${country.name} Updates Pension Eligibility to $eligibilityAge (${formatOneDecimal(replacementRatePct)}% Replacement)",
      summary = "Projected annual pension outlays stand at ${country.currency.format(updatedCost)}.",
      impactTag = "PENSION_REFORM",
    )

    val updatedSnapshot = syncPlayerPublicCompensation(
      seeded.copy(
        world = seeded.world.copy(nextSequenceNo = seqNo + 1L),
        politicalProfile = updatedPolitics,
        countryState = updatedCountryState,
        allCountriesState = updatedAllCountries,
        pensionPolicies = updatedPolicies,
        economicPolicyHistory = seeded.economicPolicyHistory + historyEntry,
        recentEvents = (seeded.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = seeded.totalEventCount + 1,
        recentNews = (seeded.recentNews + news).takeLast(SimulationEngine.MAX_RECENT_NEWS),
      )
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Updated ${updatedPolicy.name}: ${formatOneDecimal(replacementRatePct)}% replacement at age $eligibilityAge.",
      success = true,
    )
  }

  /**
   * Computes or refreshes [PublicEmployeeCompensationRecord] entries for the current year when the
   * player holds a public office and/or a public-sector job, factoring salary band, allowances,
   * bonus, overtime, seniority increments, regional multiplier, and pension accrual.
   */
  fun syncPlayerPublicCompensation(snapshot: GameSnapshot): GameSnapshot {
    val seeded = ensureSeeded(snapshot)
    val player = seeded.player
    val year = seeded.world.currentDate.year
    val country = seeded.countryConfig

    val historicalRecords = seeded.publicCompensationRecords.filter {
      !(it.characterId == player.id && it.effectiveYear == year)
    }

    if (!player.isAlive) {
      return seeded.copy(publicCompensationRecords = historicalRecords)
    }

    val heldOffice = resolveHeldOffice(seeded)
    val activeCareer = seeded.careerHistory.firstOrNull { it.isCurrent && it.characterId == player.id }
    val jobCategory = resolvePublicJobCategory(
      occupationId = player.occupationId,
      employerName = player.employerName,
      careerSector = activeCareer?.sector,
      careerLevel = player.careerLevel,
      isFreelance = activeCareer?.isFreelance == true,
    )

    if (heldOffice == null && jobCategory == null) {
      return seeded.copy(publicCompensationRecords = historicalRecords)
    }

    val city = country.findCity(player.cityId)
    val region = country.regions.firstOrNull { it.id == city.regionId } ?: country.regions.firstOrNull()
    val regionId = region?.id ?: city.regionId
    val pensionPolicy = seeded.pensionPolicies.firstOrNull { it.countryId == country.id }
    var nextRecordId = (historicalRecords.maxOfOrNull { it.id } ?: 0L) + 1L

    val newRecords = mutableListOf<PublicEmployeeCompensationRecord>()

    if (heldOffice != null) {
      val officeStructure = seeded.salaryStructures.firstOrNull {
        it.countryId == country.id && it.category == PublicServiceCategory.MINISTERS_ELECTED
      }
      if (officeStructure != null) {
        val seniorityYears = (year - (seeded.politicalProfile.officeStartYear ?: year)).coerceAtLeast(0)
        val tierFactor = when (heldOffice.level) {
          PoliticalLevel.LOCAL -> 0.65
          PoliticalLevel.REGIONAL -> 0.85
          PoliticalLevel.NATIONAL_LEGISLATURE -> 1.00
          PoliticalLevel.NATIONAL_EXECUTIVE -> 1.25
          PoliticalLevel.HEAD_OF_STATE -> 1.45
        }
        val roleBase = (officeStructure.baseAnnualSalary * tierFactor)
          .roundToLong()
          .coerceIn(officeStructure.minBandAnnual, officeStructure.maxBandAnnual)

        newRecords.add(
          buildCompensationRecord(
            id = nextRecordId++,
            characterId = player.id,
            countryId = country.id,
            regionId = regionId,
            structure = officeStructure,
            roleBaseSalary = roleBase,
            cityCostOfLivingIndex = city.costOfLivingIndex,
            seniorityYears = seniorityYears,
            performanceRating = seeded.politicalProfile.publicApproval.coerceIn(0, 100),
            stress = player.stress,
            pensionPolicy = pensionPolicy,
            effectiveYear = year,
            allowOvertime = false,
          )
        )
      }
    }

    if (jobCategory != null) {
      val jobStructure = seeded.salaryStructures.firstOrNull {
        it.countryId == country.id && it.category == jobCategory
      }
      if (jobStructure != null) {
        val careerYears = activeCareer?.let { year - it.startYear } ?: 0
        val seniorityYears = maxOf(player.workExperienceYears, careerYears).coerceAtLeast(0)
        val levelStep = 1.0 + ((player.careerLevel - 1).coerceIn(0, 4) * 0.12)
        val roleBase = (jobStructure.baseAnnualSalary * levelStep)
          .roundToLong()
          .coerceIn(jobStructure.minBandAnnual, jobStructure.maxBandAnnual)

        newRecords.add(
          buildCompensationRecord(
            id = nextRecordId++,
            characterId = player.id,
            countryId = country.id,
            regionId = regionId,
            structure = jobStructure,
            roleBaseSalary = roleBase,
            cityCostOfLivingIndex = city.costOfLivingIndex,
            seniorityYears = seniorityYears,
            performanceRating = player.jobPerformance.coerceIn(0, 100),
            stress = player.stress,
            pensionPolicy = pensionPolicy,
            effectiveYear = year,
            allowOvertime = jobStructure.overtimeMultiplier > 1.0 &&
              jobCategory != PublicServiceCategory.JUDGES_COURTS,
          )
        )
      }
    }

    return seeded.copy(
      publicCompensationRecords = historicalRecords + newRecords,
    )
  }

  /**
   * Executes one annual compensation & pension cycle: reviews pending pay commission proposals,
   * applies periodic pay reviews & seniority step progression within band limits, enforces
   * [availablePayrollBudget] and [availablePensionBudget] caps, and updates player public pay.
   */
  fun processAnnualCompensationTick(
    snapshot: GameSnapshot,
    availablePayrollBudget: Long,
    availablePensionBudget: Long,
    rng: DeterministicRng,
  ): CompensationAnnualOutcome {
    val seeded = ensureSeeded(snapshot)
    val country = seeded.countryConfig
    val date = seeded.world.currentDate
    val events = mutableListOf<LifeEventRecord>()

    // 1. Resolve pending independent pay commission proposals
    val (afterProposals, proposalEvents) = reviewPendingCommissionProposals(seeded, rng)
    events.addAll(proposalEvents)

    val rule = afterProposals.governanceRules.firstOrNull { it.countryId == country.id }
      ?: catalog.getGovernanceRule(country.id)
    val inflationPct = afterProposals.countryState.inflationPct
    val macroCycle = afterProposals.countryState.macroCycle

    var seqNo = afterProposals.world.nextSequenceNo
    var periodicReviewApplied = false
    val countryStructuresBefore = afterProposals.salaryStructures.filter { it.countryId == country.id }

    // 2. Apply periodic pay reviews and cohort seniority progression
    val proposedStructures = afterProposals.salaryStructures.map { structure ->
      if (structure.countryId != country.id) {
        structure
      } else {
        val reviewDue = (date.year - structure.lastReviewedYear) >= rule.payReviewCycleYears.coerceAtLeast(1)
        val seniorityDriftPct = if (structure.category == PublicServiceCategory.MINISTERS_ELECTED) {
          0.0
        } else {
          (structure.seniorityStepPct * 0.25).coerceIn(0.0, 1.2)
        }
        val colaPct = if (reviewDue) {
          periodicReviewApplied = true
          val baseCola = (inflationPct * 0.55).coerceIn(1.0, 6.0)
          when (macroCycle) {
            MacroCycle.EXPANSION -> baseCola * 1.15
            MacroCycle.STEADY -> baseCola
            MacroCycle.SLOWDOWN -> baseCola * 0.70
            MacroCycle.RECESSION -> baseCola * 0.45
          }
        } else {
          0.0
        }
        val totalPct = seniorityDriftPct + colaPct
        val nextBase = if (totalPct > 0.0) {
          (structure.baseAnnualSalary * (1.0 + totalPct / 100.0))
            .roundToLong()
            .coerceIn(structure.minBandAnnual, structure.maxBandAnnual)
        } else {
          structure.baseAnnualSalary.coerceIn(structure.minBandAnnual, structure.maxBandAnnual)
        }
        structure.copy(
          baseAnnualSalary = nextBase,
          lastReviewedYear = if (reviewDue) date.year else structure.lastReviewedYear,
        )
      }
    }

    val projectedPayroll = proposedStructures
      .filter { it.countryId == country.id }
      .sumOf { it.totalAnnualPayrollCost() }
    val baselinePayroll = countryStructuresBefore.sumOf { it.totalAnnualPayrollCost() }

    // 3. Enforce payroll budget cap
    val finalStructures: List<SalaryStructure>
    val actualPayrollCost: Long
    if (availablePayrollBudget >= 0L && projectedPayroll > availablePayrollBudget) {
      // Freeze periodic/seniority raises first so payroll does not grow beyond cap
      finalStructures = afterProposals.salaryStructures
      actualPayrollCost = minOf(baselinePayroll, availablePayrollBudget).coerceAtLeast(0L)
      val capEvent = buildCompEvent(
        sequenceNo = seqNo++,
        date = date,
        title = "Public Payroll Budget Cap Enforced",
        description = "Payroll demand (${country.currency.format(projectedPayroll)}) exceeded approved budget (${country.currency.format(availablePayrollBudget)}); automatic pay increments were paused.",
        deltaSummary = "Payroll Capped at ${country.currency.format(actualPayrollCost)}",
        isMajor = true,
      )
      events.add(capEvent)
    } else {
      finalStructures = proposedStructures
      actualPayrollCost = projectedPayroll.coerceAtLeast(0L)
      if (periodicReviewApplied) {
        events.add(
          buildCompEvent(
            sequenceNo = seqNo++,
            date = date,
            title = "Periodic Public-Sector Pay Review Completed",
            description = "${rule.commissionName} completed its ${rule.payReviewCycleYears}-year public pay band indexation within approved payroll budget.",
            deltaSummary = "Annual Payroll ${country.currency.format(actualPayrollCost)}",
          )
        )
      }
    }

    // 4. Compute pension obligation and enforce pension budget cap
    val currentPension = afterProposals.pensionPolicies.firstOrNull { it.countryId == country.id }
      ?: catalog.seedPensionPolicy(country, date.year)
    val pensionIndexPct = (inflationPct * 0.35).coerceIn(0.0, 4.0)
    val projectedPensionCost = (currentPension.annualBudgetCost * (1.0 + pensionIndexPct / 100.0))
      .roundToLong()
      .coerceAtLeast(1_000_000L)
    val actualPensionCost: Long
    val updatedPensionPolicy: PensionPolicy

    if (availablePensionBudget >= 0L && projectedPensionCost > availablePensionBudget) {
      actualPensionCost = availablePensionBudget.coerceAtLeast(0L)
      updatedPensionPolicy = currentPension.copy(
        annualBudgetCost = currentPension.annualBudgetCost,
        lastUpdatedYear = date.year,
      )
      events.add(
        buildCompEvent(
          sequenceNo = seqNo++,
          date = date,
          title = "Public Pension Budget Shortfall",
          description = "Statutory pension outlays (${country.currency.format(projectedPensionCost)}) exceeded pension budget cap (${country.currency.format(availablePensionBudget)}).",
          deltaSummary = "Disbursed ${country.currency.format(actualPensionCost)}",
          isMajor = true,
        )
      )
    } else {
      actualPensionCost = projectedPensionCost
      updatedPensionPolicy = currentPension.copy(
        annualBudgetCost = projectedPensionCost,
        lastUpdatedYear = date.year,
      )
    }

    val updatedPolicies = if (afterProposals.pensionPolicies.any { it.countryId == country.id }) {
      afterProposals.pensionPolicies.map { if (it.countryId == country.id) updatedPensionPolicy else it }
    } else {
      afterProposals.pensionPolicies + updatedPensionPolicy
    }

    // 5. Re-sync player public compensation & accrue office pension if player holds public office without primary job
    var nextSnapshot = syncPlayerPublicCompensation(
      afterProposals.copy(
        world = afterProposals.world.copy(nextSequenceNo = seqNo),
        salaryStructures = finalStructures,
        pensionPolicies = updatedPolicies,
        recentEvents = (afterProposals.recentEvents + events).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = afterProposals.totalEventCount + events.size,
      )
    )

    if (nextSnapshot.player.isAlive && nextSnapshot.player.occupationId == null) {
      val officePensionAccrual = nextSnapshot.publicCompensationRecords
        .filter {
          it.characterId == nextSnapshot.player.id &&
            it.effectiveYear == date.year &&
            it.salaryStructureId.endsWith(PublicServiceCategory.MINISTERS_ELECTED.name)
        }
        .sumOf { it.pensionAccruedAnnual }
      if (officePensionAccrual > 0L) {
        nextSnapshot = nextSnapshot.copy(
          player = nextSnapshot.player.copy(
            retirementSavings = nextSnapshot.player.retirementSavings + officePensionAccrual,
          )
        )
      }
    }

    return CompensationAnnualOutcome(
      updatedSnapshot = nextSnapshot,
      totalPayrollCost = actualPayrollCost,
      totalPensionCost = actualPensionCost,
      events = events,
    )
  }

  private fun buildCompensationRecord(
    id: Long,
    characterId: Long,
    countryId: String,
    regionId: String,
    structure: SalaryStructure,
    roleBaseSalary: Long,
    cityCostOfLivingIndex: Double,
    seniorityYears: Int,
    performanceRating: Int,
    stress: Int,
    pensionPolicy: PensionPolicy?,
    effectiveYear: Int,
    allowOvertime: Boolean,
  ): PublicEmployeeCompensationRecord {
    val seniorityFactor = 1.0 + (seniorityYears.coerceIn(0, 20) * (structure.seniorityStepPct / 100.0))
    val bandedBase = (roleBaseSalary * seniorityFactor)
      .roundToLong()
      .coerceIn(structure.minBandAnnual, structure.maxBandAnnual)

    val effectiveRegionalMult = (structure.regionalCostMultiplier * cityCostOfLivingIndex.coerceIn(0.85, 1.35))
      .coerceIn(0.70, 1.80)
    val annualSalary = (bandedBase * effectiveRegionalMult).roundToLong().coerceAtLeast(1_000L)
    val allowancesAnnual = (annualSalary * (structure.allowancePct / 100.0)).roundToLong().coerceAtLeast(0L)

    val perfShare = ((performanceRating - 40).coerceIn(0, 60) / 60.0)
    val bonusesAnnual = (annualSalary * (structure.bonusMaxPct / 100.0) * perfShare)
      .roundToLong()
      .coerceAtLeast(0L)

    val overtimeAnnual = if (allowOvertime) {
      val hoursFactor = (stress.coerceIn(10, 70) / 1000.0)
      (annualSalary * hoursFactor * structure.overtimeMultiplier).roundToLong().coerceAtLeast(0L)
    } else {
      0L
    }

    val effectivePensionPct = maxOf(
      structure.pensionContributionPct,
      pensionPolicy?.employerContributionPct ?: 0.0,
    )
    val pensionAccruedAnnual = (annualSalary * (effectivePensionPct / 100.0))
      .roundToLong()
      .coerceAtLeast(0L)

    val monthlySalary = ((annualSalary + allowancesAnnual) / 12L).coerceAtLeast(1L)

    return PublicEmployeeCompensationRecord(
      id = id,
      characterId = characterId,
      countryId = countryId,
      regionId = regionId,
      salaryStructureId = structure.id,
      gradeCode = structure.gradeCode,
      monthlySalary = monthlySalary,
      annualSalary = annualSalary,
      allowancesAnnual = allowancesAnnual,
      bonusesAnnual = bonusesAnnual,
      overtimeAnnual = overtimeAnnual,
      pensionAccruedAnnual = pensionAccruedAnnual,
      performanceRating = performanceRating,
      seniorityYears = seniorityYears,
      effectiveYear = effectiveYear,
    )
  }

  private fun evaluateCommissionApproval(
    adjustmentPct: Double,
    deficitRatio: Double,
    inflationPct: Double,
    publicTrust: Int,
    macroCycle: MacroCycle,
    rng: DeterministicRng,
  ): Boolean {
    if (adjustmentPct <= 0.0) {
      return adjustmentPct >= -25.0
    }
    // Fiscally reckless raises or deficit-inflating spikes are rejected
    if (adjustmentPct > 22.0) return false
    if (deficitRatio < -0.08 && adjustmentPct > 6.0) return false
    if (macroCycle == MacroCycle.RECESSION && adjustmentPct > 8.0) return false

    val fiscalScore = (deficitRatio * 180.0).coerceIn(-32.0, 20.0)
    val inflationHeadroom = if (adjustmentPct <= inflationPct + 4.0) {
      8.0
    } else {
      -((adjustmentPct - (inflationPct + 4.0)) * 2.5)
    }
    val trustScore = (publicTrust - 50) * 0.25
    val cycleScore = when (macroCycle) {
      MacroCycle.EXPANSION -> 6.0
      MacroCycle.STEADY -> 2.0
      MacroCycle.SLOWDOWN -> -6.0
      MacroCycle.RECESSION -> -14.0
    }
    val variance = (rng.nextDouble() - 0.5) * 6.0
    val composite = 62.0 + fiscalScore + inflationHeadroom + trustScore + cycleScore + variance
    return composite >= 50.0
  }

  private fun resolvePublicJobCategory(
    occupationId: String?,
    employerName: String,
    careerSector: String?,
    careerLevel: Int,
    isFreelance: Boolean,
  ): PublicServiceCategory? {
    if (occupationId == null || isFreelance) return null
    val lowerEmployer = employerName.lowercase()
    val hasExplicitPublicEmployer = PUBLIC_EMPLOYER_KEYWORDS.any { lowerEmployer.contains(it) }

    return when (occupationId) {
      "prof_civil_servant" -> if (careerLevel >= 3) {
        PublicServiceCategory.SENIOR_BUREAUCRATS
      } else {
        PublicServiceCategory.CIVIL_SERVANTS
      }
      "prof_diplomat" -> PublicServiceCategory.COUNTRY_SPECIALIST
      "prof_urban_planner" -> PublicServiceCategory.MUNICIPAL_REGIONAL
      "prof_judge", "prof_public_prosecutor" -> PublicServiceCategory.JUDGES_COURTS
      "prof_school_teacher", "prof_university_professor" -> PublicServiceCategory.PUBLIC_TEACHERS
      "prof_civil_engineer" -> if (hasExplicitPublicEmployer) PublicServiceCategory.GOVT_ENGINEERS else null
      "prof_physician", "prof_surgeon", "prof_pediatrician", "prof_psychiatrist", "prof_registered_nurse" ->
        if (hasExplicitPublicEmployer) PublicServiceCategory.GOVERNMENT_DOCTORS else null
      else -> when {
        careerSector == "Public Service" -> PublicServiceCategory.CIVIL_SERVANTS
        hasExplicitPublicEmployer -> PublicServiceCategory.CIVIL_SERVANTS
        else -> null
      }
    }
  }

  private fun requiredOfficeLevelForCategory(category: PublicServiceCategory): PoliticalLevel =
    when (category) {
      PublicServiceCategory.MUNICIPAL_REGIONAL -> PoliticalLevel.LOCAL
      PublicServiceCategory.PUBLIC_TEACHERS,
      PublicServiceCategory.POLICE_EMERGENCY,
      PublicServiceCategory.INFRASTRUCTURE_STAFF,
      PublicServiceCategory.GOVERNMENT_DOCTORS,
      PublicServiceCategory.GOVT_ENGINEERS -> PoliticalLevel.REGIONAL
      PublicServiceCategory.CIVIL_SERVANTS,
      PublicServiceCategory.SENIOR_BUREAUCRATS,
      PublicServiceCategory.JUDGES_COURTS,
      PublicServiceCategory.SOE_EMPLOYEES,
      PublicServiceCategory.MINISTERS_ELECTED,
      PublicServiceCategory.COUNTRY_SPECIALIST -> PoliticalLevel.NATIONAL_LEGISLATURE
    }

  private fun resolveHeldOffice(snapshot: GameSnapshot): PoliticalOfficeConfig? {
    val officeId = snapshot.politicalProfile.currentOfficeId ?: return null
    return snapshot.countryConfig.politicalOffices.firstOrNull { it.id == officeId }
  }

  private fun extractRequestedMultiplier(notes: String): Double? {
    if (!notes.contains(MULT_TAG_PREFIX)) return null
    val raw = notes.substringAfter(MULT_TAG_PREFIX).substringBefore("]")
    return raw.toDoubleOrNull()
  }

  private fun buildCompEvent(
    sequenceNo: Long,
    date: SimDate,
    title: String,
    description: String,
    deltaSummary: String,
    isMajor: Boolean = false,
    isNews: Boolean = false,
  ): LifeEventRecord =
    LifeEventRecord(
      id = sequenceNo,
      sequenceNo = sequenceNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = title,
      description = description,
      choiceMade = null,
      deltaSummary = deltaSummary,
      isMajor = isMajor,
      isPolitical = true,
      isNews = isNews,
    )

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  private fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToLong()
    val whole = tenths / 10L
    val frac = abs(tenths % 10L)
    return "$whole.$frac"
  }

  private fun formatSignedPct(value: Double): String =
    if (value >= 0.0) "+${formatOneDecimal(value)}%" else "${formatOneDecimal(value)}%"

  companion object {
    const val STATUS_PENDING_COMMISSION: String = "PENDING_COMMISSION"
    const val STATUS_APPROVED: String = "APPROVED"
    const val STATUS_APPROVED_DIRECT: String = "APPROVED_DIRECT"
    const val STATUS_REJECTED_COMMISSION: String = "REJECTED"
    const val STATUS_REJECTED_CONFLICT: String = "REJECTED_CONFLICT"

    private const val MULT_TAG_PREFIX: String = "mult="

    private val PUBLIC_EMPLOYER_KEYWORDS = listOf(
      "government",
      "public",
      "ministry",
      "municipal",
      "federal",
      "state",
      "nhs",
      "council",
      "department",
      "civic",
    )
  }
}
