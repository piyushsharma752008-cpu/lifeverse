package com.lifeverse.core.engine

import com.lifeverse.core.model.BudgetAllocation
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentBudget
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Multi-year fiscal projection entry produced by [BudgetEngine.buildMultiYearProjections].
 */
data class BudgetProjection(
  val fiscalYear: Int,
  val projectedRevenue: Long,
  val projectedExpenditure: Long,
  val projectedDeficitOrSurplus: Long,
  val projectedDebt: Long,
)

/**
 * Pure-Kotlin sovereign & ministerial budget engine managing annual national budget initialization,
 * department allocations across all 11 [BudgetDepartment]s, legislative approval enforcement,
 * strict spending-cap validation, expenditure tracking, and multi-year fiscal projections.
 */
class BudgetEngine {

  private val economyEngine = EconomyEngine()

  /**
   * Ensures a [GovernmentBudget] and all 11 [BudgetDepartment] [BudgetAllocation] rows exist for
   * the active country and [snapshot.world.currentDate.year], initializing realistic macro-scaled
   * figures if missing.
   */
  fun ensureAnnualBudget(snapshot: GameSnapshot): GameSnapshot {
    val country = snapshot.countryConfig
    val countryId = country.id
    val fiscalYear = snapshot.world.currentDate.year

    val existingBudget = snapshot.governmentBudgets.firstOrNull {
      it.countryId == countryId && it.fiscalYear == fiscalYear
    }
    if (existingBudget != null) {
      val existingAllocs = snapshot.budgetAllocations.filter {
        it.budgetId == existingBudget.id && it.countryId == countryId && it.fiscalYear == fiscalYear
      }
      val presentDepartments = existingAllocs.map { it.department }.toSet()
      if (presentDepartments.size == BudgetDepartment.entries.size) {
        return snapshot
      }
      val missingDepts = BudgetDepartment.entries.filter { it !in presentDepartments }
      var nextAllocId = (snapshot.budgetAllocations.maxOfOrNull { it.id } ?: 0L) + 1L
      val cap = existingBudget.approvedExpenditureCap.coerceAtLeast(1L)
      val additions = missingDepts.map { dept ->
        val share = defaultDepartmentWeights(countryId).getValue(dept)
        val amount = (cap * share).roundToLong().coerceAtLeast(0L)
        BudgetAllocation(
          id = nextAllocId++,
          budgetId = existingBudget.id,
          countryId = countryId,
          fiscalYear = fiscalYear,
          department = dept,
          allocatedAmount = amount,
          spentAmount = 0L,
          multiYearTargetPct = roundTwoDecimals(share * 100.0),
        )
      }
      return snapshot.copy(budgetAllocations = snapshot.budgetAllocations + additions)
    }

    val rule = resolveGovernanceRule(snapshot)
    val macroGdp = estimateMacroGdp(snapshot)
    val projectedRevenue = estimateProjectedRevenue(snapshot, macroGdp, rule)

    val debtAmount = snapshot.governmentDebt
      ?.takeIf { it.countryId == countryId }
      ?.totalPublicDebt
      ?: estimateInitialPublicDebt(countryId, macroGdp)
    val debtYield = snapshot.governmentDebt
      ?.takeIf { it.countryId == countryId }
      ?.annualInterestRatePct
      ?: estimateInitialInterestRatePct(snapshot, debtAmount, macroGdp)
    val debtServiceAlloc = snapshot.governmentDebt
      ?.takeIf { it.countryId == countryId && it.annualDebtService > 0L }
      ?.annualDebtService
      ?: (debtAmount * (debtYield / 100.0)).roundToLong().coerceAtLeast(0L)

    // Modest counter-cyclical fiscal stance around projected revenue
    val stanceMultiplier = when (snapshot.countryState.macroCycle) {
      MacroCycle.EXPANSION -> 0.99
      MacroCycle.STEADY -> 1.025
      MacroCycle.SLOWDOWN -> 1.055
      MacroCycle.RECESSION -> 1.095
    }
    val nonDebtTarget = ((projectedRevenue * stanceMultiplier) - debtServiceAlloc)
      .roundToLong()
      .coerceAtLeast((projectedRevenue * 0.55).roundToLong())

    val weights = defaultDepartmentWeights(countryId)
    val nonDebtWeightSum = weights
      .filterKeys { it != BudgetDepartment.DEBT_SERVICE }
      .values
      .sum()
      .coerceAtLeast(0.01)

    val priorBudget = snapshot.governmentBudgets
      .filter { it.countryId == countryId && it.fiscalYear < fiscalYear }
      .maxByOrNull { it.fiscalYear }
    val priorAllocByDept = if (priorBudget != null) {
      snapshot.budgetAllocations
        .filter { it.budgetId == priorBudget.id }
        .associateBy { it.department }
    } else {
      emptyMap()
    }

    val seededPayrollCost = snapshot.salaryStructures
      .filter { it.countryId == countryId }
      .sumOf { it.totalAnnualPayrollCost() }
    val seededPensionCost = snapshot.pensionPolicies
      .filter { it.countryId == countryId }
      .sumOf { it.annualBudgetCost }
    val seededSubsidyCost = snapshot.subsidyPrograms
      .filter { it.countryId == countryId && it.isActive }
      .sumOf { it.annualBudget }

    val inflationDrift = 1.0 + ((snapshot.countryState.inflationPct + snapshot.countryState.gdpGrowthPct * 0.35) / 100.0)
      .coerceIn(0.0, 0.14)

    val rawAllocations = mutableMapOf<BudgetDepartment, Long>()
    for (dept in BudgetDepartment.entries) {
      if (dept == BudgetDepartment.DEBT_SERVICE) {
        rawAllocations[dept] = debtServiceAlloc
      } else {
        val normalizedShare = weights.getValue(dept) / nonDebtWeightSum
        val macroDeptAmount = (nonDebtTarget * normalizedShare).roundToLong()
        val priorDept = priorAllocByDept[dept]?.allocatedAmount
        val blended = if (priorDept != null && priorDept > 0L) {
          val escalatedPrior = (priorDept * inflationDrift).roundToLong()
          ((macroDeptAmount * 0.45) + (escalatedPrior * 0.55)).roundToLong()
        } else {
          macroDeptAmount
        }
        val floor = when (dept) {
          BudgetDepartment.PUBLIC_PAYROLL -> if (seededPayrollCost > 0L) (seededPayrollCost * 1.18).roundToLong() else 0L
          BudgetDepartment.PENSIONS -> if (seededPensionCost > 0L) (seededPensionCost * 1.18).roundToLong() else 0L
          BudgetDepartment.SUBSIDIES -> if (seededSubsidyCost > 0L) (seededSubsidyCost * 1.28).roundToLong() else 0L
          else -> 0L
        }
        rawAllocations[dept] = maxOf(blended, floor).coerceAtLeast(100_000L)
      }
    }

    val totalCap = rawAllocations.values.sum()
    val nextBudgetId = (snapshot.governmentBudgets.maxOfOrNull { it.id } ?: 0L) + 1L
    var nextAllocId = (snapshot.budgetAllocations.maxOfOrNull { it.id } ?: 0L) + 1L

    val allocations = BudgetDepartment.entries.map { dept ->
      val allocated = rawAllocations.getValue(dept)
      val pct = if (totalCap > 0L) roundTwoDecimals((allocated.toDouble() / totalCap.toDouble()) * 100.0) else 0.0
      BudgetAllocation(
        id = nextAllocId++,
        budgetId = nextBudgetId,
        countryId = countryId,
        fiscalYear = fiscalYear,
        department = dept,
        allocatedAmount = allocated,
        spentAmount = 0L,
        multiYearTargetPct = pct,
      )
    }

    val balanceNote = buildProjectionSummaryNote(snapshot, projectedRevenue, totalCap, debtAmount)
    val newBudget = GovernmentBudget(
      id = nextBudgetId,
      countryId = countryId,
      fiscalYear = fiscalYear,
      status = "APPROVED",
      projectedRevenue = projectedRevenue,
      actualRevenue = 0L,
      approvedExpenditureCap = totalCap,
      actualExpenditure = 0L,
      surplusOrDeficit = projectedRevenue - totalCap,
      approvedByLegislature = true,
      multiYearProjectionNote = balanceNote,
    )

    return snapshot.copy(
      governmentBudgets = snapshot.governmentBudgets + newBudget,
      budgetAllocations = snapshot.budgetAllocations + allocations,
    )
  }

  /**
   * Reallocates [department] to [newAllocatedAmount] for the active fiscal year.
   * Requires a political office at [PoliticalLevel.REGIONAL] (review proposal),
   * [PoliticalLevel.NATIONAL_LEGISLATURE], [PoliticalLevel.NATIONAL_EXECUTIVE], or [PoliticalLevel.HEAD_OF_STATE].
   */
  fun allocateDepartmentBudget(
    snapshot: GameSnapshot,
    department: BudgetDepartment,
    newAllocatedAmount: Long,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (newAllocatedAmount < 0L) {
      return EngineActionResult(snapshot, null, "Department allocation cannot be negative.", success = false)
    }

    val office = resolveActiveOffice(snapshot)
      ?: return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Must hold a Regional, National Legislature, Cabinet, or Head of State office to revise budget allocations.",
        success = false,
      )

    if (office.level !in ALLOWED_BUDGET_EDIT_LEVELS) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${office.title} (${office.level.label}) cannot modify national budget allocations.",
        success = false,
      )
    }

    val working = ensureAnnualBudget(snapshot)
    val country = working.countryConfig
    val date = working.world.currentDate
    val fiscalYear = date.year
    val budget = working.governmentBudgets.first {
      it.countryId == country.id && it.fiscalYear == fiscalYear
    }
    val targetAlloc = working.budgetAllocations.firstOrNull {
      it.budgetId == budget.id && it.department == department
    } ?: return EngineActionResult(
      snapshot = snapshot,
      loggedEvent = null,
      feedbackMessage = "No allocation row found for ${department.label} in FY $fiscalYear.",
      success = false,
    )

    if (newAllocatedAmount < targetAlloc.spentAmount) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Cannot cut ${department.label} below already spent ${country.currency.formatExact(targetAlloc.spentAmount)}.",
        success = false,
      )
    }

    val oldAmount = targetAlloc.allocatedAmount
    val delta = newAllocatedAmount - oldAmount

    val updatedAllocationsRaw = working.budgetAllocations.map { alloc ->
      if (alloc.id == targetAlloc.id) alloc.copy(allocatedAmount = newAllocatedAmount) else alloc
    }
    val newCap = updatedAllocationsRaw
      .filter { it.budgetId == budget.id }
      .sumOf { it.allocatedAmount }

    val updatedAllocations = updatedAllocationsRaw.map { alloc ->
      if (alloc.budgetId == budget.id) {
        val targetPct = if (newCap > 0L) roundTwoDecimals((alloc.allocatedAmount.toDouble() / newCap.toDouble()) * 100.0) else 0.0
        alloc.copy(multiYearTargetPct = targetPct)
      } else {
        alloc
      }
    }

    val rule = resolveGovernanceRule(working)
    val needsApproval = rule.legislativeApprovalForBudget || office.level == PoliticalLevel.REGIONAL
    val nextStatus = if (needsApproval) "PROPOSED" else "REVISED"
    val nextApprovedFlag = !needsApproval

    val updatedSurplusOrDeficit = if (budget.actualRevenue > 0L) {
      budget.actualRevenue - maxOf(budget.actualExpenditure, newCap)
    } else {
      budget.projectedRevenue - newCap
    }

    val updatedBudgets = working.governmentBudgets.map { b ->
      if (b.id == budget.id) {
        b.copy(
          status = nextStatus,
          approvedExpenditureCap = newCap,
          surplusOrDeficit = updatedSurplusOrDeficit,
          approvedByLegislature = nextApprovedFlag,
          multiYearProjectionNote = buildProjectionSummaryNote(
            working,
            b.projectedRevenue,
            newCap,
            working.governmentDebt?.totalPublicDebt ?: estimateInitialPublicDebt(country.id, estimateMacroGdp(working)),
          ),
        )
      } else {
        b
      }
    }

    val approvalImpact = computeBudgetAllocationApprovalImpact(department, delta, budget.approvedExpenditureCap)
    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = fiscalYear,
      policyArea = "FISCAL_BUDGET",
      title = "${department.label} Budget ${if (needsApproval) "Proposal" else "Revision"}",
      actorName = player.fullName,
      actorOfficeTitle = office.title,
      summary = "Adjusted ${department.label} from ${country.currency.format(oldAmount)} to ${country.currency.format(newAllocatedAmount)} ($nextStatus).",
      fiscalImpact = delta,
      approvalImpact = approvalImpact,
      outcomeStatus = nextStatus,
    )

    val seqNo = working.world.nextSequenceNo
    val isSignificantShift = abs(delta) >= (budget.approvedExpenditureCap / 20L).coerceAtLeast(1L)
    val lifeEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.POLITICAL,
      title = "${department.label} Allocation Updated",
      description = "${player.fullName} (${office.title}) set FY $fiscalYear ${department.label} budget to ${country.currency.formatExact(newAllocatedAmount)} ($nextStatus).",
      deltaSummary = "Cap ${formatSignedCurrency(delta, country.currency::format)}",
      isMajor = isSignificantShift,
      isPolitical = true,
    )

    val updatedCountryState = if (approvalImpact != 0) {
      working.countryState.copy(
        governmentApproval = (working.countryState.governmentApproval + approvalImpact).coerceIn(10, 90)
      )
    } else {
      working.countryState
    }

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = syncActiveCountryState(working.allCountriesState, updatedCountryState),
      governmentBudgets = updatedBudgets,
      budgetAllocations = updatedAllocations,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + lifeEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    val message = if (needsApproval) {
      "${department.label} revised to ${country.currency.formatExact(newAllocatedAmount)}; pending ${country.legislatureName} approval."
    } else {
      "${department.label} revised to ${country.currency.formatExact(newAllocatedAmount)} ($nextStatus)."
    }

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = lifeEvent,
      feedbackMessage = message,
      success = true,
    )
  }

  /**
   * Submits the active fiscal year's budget for enactment, enforcing [GovernmentGovernanceRule.legislativeApprovalForBudget]
   * based on [PoliticalParty] seat distribution, ideological coalition support, and [CountryRuntimeState.governmentApproval].
   */
  fun approveAnnualBudget(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val working = ensureAnnualBudget(snapshot)
    val country = working.countryConfig
    val date = working.world.currentDate
    val fiscalYear = date.year
    val budget = working.governmentBudgets.first {
      it.countryId == country.id && it.fiscalYear == fiscalYear
    }
    val rule = resolveGovernanceRule(working)
    val office = resolveActiveOffice(working)

    val actorName = if (office != null && office.level.tierRank >= PoliticalLevel.NATIONAL_LEGISLATURE.tierRank) {
      player.fullName
    } else {
      working.parties.firstOrNull { it.countryId == country.id && it.isRuling }?.leaderName
        ?: player.fullName
    }
    val actorOffice = if (office != null && office.level.tierRank >= PoliticalLevel.NATIONAL_LEGISLATURE.tierRank) {
      office.title
    } else {
      country.legislatureName
    }

    if (rule.legislativeApprovalForBudget) {
      val voteResult = evaluateLegislativeVote(working, budget)
      if (!voteResult.passed) {
        return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "${country.legislatureName} rejected the FY $fiscalYear budget (${voteResult.votesFor}–${voteResult.votesAgainst}; needed ${voteResult.majorityRequired}).",
          success = false,
        )
      }
    }

    val updatedBudgets = working.governmentBudgets.map { b ->
      if (b.id == budget.id) {
        b.copy(
          status = "APPROVED",
          approvedByLegislature = true,
        )
      } else {
        b
      }
    }

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = fiscalYear,
      policyArea = "FISCAL_BUDGET",
      title = "FY $fiscalYear National Budget Approved",
      actorName = actorName,
      actorOfficeTitle = actorOffice,
      summary = "${country.legislatureName} enacted the FY $fiscalYear budget with an expenditure cap of ${country.currency.format(budget.approvedExpenditureCap)}.",
      fiscalImpact = budget.approvedExpenditureCap,
      approvalImpact = 1,
      outcomeStatus = "APPROVED",
    )

    val seqNo = working.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.POLITICAL,
      title = "FY $fiscalYear National Budget Enacted",
      description = "${country.name} approved its FY $fiscalYear budget (${country.currency.format(budget.approvedExpenditureCap)} cap, projected revenue ${country.currency.format(budget.projectedRevenue)}).",
      deltaSummary = "Approval +1",
      isMajor = true,
      isPolitical = true,
    )

    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + 1).coerceIn(10, 90)
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = syncActiveCountryState(working.allCountriesState, updatedCountryState),
      governmentBudgets = updatedBudgets,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "FY $fiscalYear budget approved (${country.currency.format(budget.approvedExpenditureCap)} cap).",
      success = true,
    )
  }

  /**
   * Validates that spending [amount] in [department] does not bypass the active annual budget.
   * Returns `(false, reason)` if [amount] is negative, exceeds the department's [BudgetAllocation.remainingBudget],
   * or exceeds the [GovernmentBudget.approvedExpenditureCap].
   */
  fun canSpendWithinBudget(
    snapshot: GameSnapshot,
    department: BudgetDepartment,
    amount: Long,
  ): Pair<Boolean, String?> {
    if (amount < 0L) {
      return false to "Spending amount cannot be negative."
    }
    if (amount == 0L) {
      return true to null
    }

    val country = snapshot.countryConfig
    val fiscalYear = snapshot.world.currentDate.year
    val effectiveSnapshot = if (snapshot.governmentBudgets.any { it.countryId == country.id && it.fiscalYear == fiscalYear }) {
      snapshot
    } else {
      ensureAnnualBudget(snapshot)
    }

    val budget = effectiveSnapshot.governmentBudgets.firstOrNull {
      it.countryId == country.id && it.fiscalYear == fiscalYear
    } ?: return false to "No active government budget exists for ${country.name} in FY $fiscalYear."

    val allocation = effectiveSnapshot.budgetAllocations.firstOrNull {
      it.budgetId == budget.id && it.department == department
    } ?: effectiveSnapshot.budgetAllocations.firstOrNull {
      it.countryId == country.id && it.fiscalYear == fiscalYear && it.department == department
    } ?: return false to "No budget allocation exists for ${department.label} in FY $fiscalYear."

    if (amount > allocation.remainingBudget) {
      return false to "Insufficient ${department.label} budget: requested ${country.currency.formatExact(amount)}, remaining ${country.currency.formatExact(allocation.remainingBudget)}."
    }

    val capRemaining = (budget.approvedExpenditureCap - budget.actualExpenditure).coerceAtLeast(0L)
    if (amount > capRemaining) {
      return false to "Exceeds approved FY $fiscalYear expenditure cap: requested ${country.currency.formatExact(amount)}, cap headroom ${country.currency.formatExact(capRemaining)}."
    }

    return true to null
  }

  /**
   * Records [amount] spent under [department], updating [BudgetAllocation.spentAmount] and
   * [GovernmentBudget.actualExpenditure] for the active fiscal year.
   */
  fun recordDepartmentSpend(
    snapshot: GameSnapshot,
    department: BudgetDepartment,
    amount: Long,
  ): GameSnapshot {
    if (amount <= 0L) return snapshot

    val working = ensureAnnualBudget(snapshot)
    val countryId = working.countryConfig.id
    val fiscalYear = working.world.currentDate.year
    val budget = working.governmentBudgets.first {
      it.countryId == countryId && it.fiscalYear == fiscalYear
    }

    val targetAlloc = working.budgetAllocations.firstOrNull {
      it.budgetId == budget.id && it.department == department
    } ?: working.budgetAllocations.firstOrNull {
      it.countryId == countryId && it.fiscalYear == fiscalYear && it.department == department
    } ?: return working

    val updatedAllocations = working.budgetAllocations.map { alloc ->
      if (alloc.id == targetAlloc.id) {
        alloc.copy(spentAmount = alloc.spentAmount + amount)
      } else {
        alloc
      }
    }

    val nextActualExpenditure = budget.actualExpenditure + amount
    val nextSurplusOrDeficit = if (budget.actualRevenue > 0L) {
      budget.actualRevenue - nextActualExpenditure
    } else {
      budget.projectedRevenue - maxOf(budget.approvedExpenditureCap, nextActualExpenditure)
    }

    val updatedBudgets = working.governmentBudgets.map { b ->
      if (b.id == budget.id) {
        b.copy(
          actualExpenditure = nextActualExpenditure,
          surplusOrDeficit = nextSurplusOrDeficit,
        )
      } else {
        b
      }
    }

    return working.copy(
      governmentBudgets = updatedBudgets,
      budgetAllocations = updatedAllocations,
    )
  }

  /**
   * Generates a forward-looking [horizonYears]-year fiscal projection of revenue, expenditure,
   * budget balance, and sovereign debt based on current allocations and macroeconomic trends.
   */
  fun buildMultiYearProjections(
    snapshot: GameSnapshot,
    horizonYears: Int = 3,
  ): List<BudgetProjection> {
    if (horizonYears <= 0) return emptyList()

    val working = ensureAnnualBudget(snapshot)
    val countryId = working.countryConfig.id
    val baseYear = working.world.currentDate.year
    val baseBudget = working.governmentBudgets.first {
      it.countryId == countryId && it.fiscalYear == baseYear
    }
    val baseAllocs = working.budgetAllocations.filter { it.budgetId == baseBudget.id }
    val baseDebtServiceAlloc = baseAllocs
      .firstOrNull { it.department == BudgetDepartment.DEBT_SERVICE }
      ?.allocatedAmount
      ?: 0L

    val macroGdp = estimateMacroGdp(working)
    var runningDebt = working.governmentDebt
      ?.takeIf { it.countryId == countryId }
      ?.totalPublicDebt
      ?: estimateInitialPublicDebt(countryId, macroGdp)
    val yieldPct = working.governmentDebt
      ?.takeIf { it.countryId == countryId }
      ?.bondYieldPct
      ?: estimateInitialInterestRatePct(working, runningDebt, macroGdp)

    val cycleRevAdjust = when (working.countryState.macroCycle) {
      MacroCycle.EXPANSION -> 0.015
      MacroCycle.STEADY -> 0.0
      MacroCycle.SLOWDOWN -> -0.015
      MacroCycle.RECESSION -> -0.030
    }
    val cycleExpAdjust = when (working.countryState.macroCycle) {
      MacroCycle.EXPANSION -> -0.005
      MacroCycle.STEADY -> 0.0
      MacroCycle.SLOWDOWN -> 0.010
      MacroCycle.RECESSION -> 0.025
    }

    val revGrowthRate = ((working.countryState.gdpGrowthPct + working.countryState.inflationPct * 0.75) / 100.0 + cycleRevAdjust)
      .coerceIn(-0.06, 0.16)
    val expGrowthRate = ((working.countryState.inflationPct * 0.85 + working.countryState.gdpGrowthPct * 0.35) / 100.0 + cycleExpAdjust)
      .coerceIn(0.005, 0.14)

    var projectedRevenue = baseBudget.actualRevenue.takeIf { it > 0L } ?: baseBudget.projectedRevenue
    var projectedPrimaryExp = (baseBudget.approvedExpenditureCap - baseDebtServiceAlloc).coerceAtLeast(0L)

    return (1..horizonYears).map { offset ->
      val year = baseYear + offset
      // Cyclical drag mean-reverts gradually after year 1
      val damping = if (offset == 1) 1.0 else 0.75
      val effectiveRevGrowth = ((working.countryState.gdpGrowthPct + working.countryState.inflationPct * 0.75) / 100.0 + cycleRevAdjust * damping)
        .coerceIn(-0.06, 0.16)
      val effectiveExpGrowth = ((working.countryState.inflationPct * 0.85 + working.countryState.gdpGrowthPct * 0.35) / 100.0 + cycleExpAdjust * damping)
        .coerceIn(0.005, 0.14)

      val revStep = if (offset == 1) revGrowthRate else effectiveRevGrowth
      val expStep = if (offset == 1) expGrowthRate else effectiveExpGrowth

      projectedRevenue = (projectedRevenue * (1.0 + revStep)).roundToLong().coerceAtLeast(0L)
      projectedPrimaryExp = (projectedPrimaryExp * (1.0 + expStep)).roundToLong().coerceAtLeast(0L)

      val debtRatioPct = if (macroGdp > 0L) (runningDebt.toDouble() / macroGdp.toDouble()) * 100.0 else 60.0
      val dynamicYieldPct = (yieldPct + ((debtRatioPct - 75.0).coerceAtLeast(0.0) * 0.02)).coerceIn(1.5, 18.0)
      val projectedDebtService = (runningDebt * (dynamicYieldPct / 100.0)).roundToLong().coerceAtLeast(0L)

      val projectedExpenditure = projectedPrimaryExp + projectedDebtService
      val surplusOrDeficit = projectedRevenue - projectedExpenditure
      runningDebt = (runningDebt - surplusOrDeficit).coerceAtLeast(0L)

      BudgetProjection(
        fiscalYear = year,
        projectedRevenue = projectedRevenue,
        projectedExpenditure = projectedExpenditure,
        projectedDeficitOrSurplus = surplusOrDeficit,
        projectedDebt = runningDebt,
      )
    }
  }

  // ── Internal & Package-Shared Macro Helpers ────────────────────────────────

  internal fun estimateMacroGdp(snapshot: GameSnapshot): Long {
    val country = snapshot.countryConfig
    val state = snapshot.countryState
    val popMillions = state.populationMillions.takeIf { it > 0.0 }
      ?: country.regions.sumOf { it.populationMillions }.coerceAtLeast(10.0)
    val avgProsperity = if (country.regions.isNotEmpty()) {
      country.regions.map { it.prosperityIndex }.average()
    } else {
      1.0
    }
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val basePerCapitaUsd = when (country.id) {
      CountryIds.INDIA -> 500.0
      CountryIds.UNITED_KINGDOM -> 7_500.0
      CountryIds.AUSTRALIA -> 8_200.0
      CountryIds.UNITED_STATES -> 5_500.0
      else -> 4_500.0
    }
    val cycleFactor = when (state.macroCycle) {
      MacroCycle.EXPANSION -> 1.035
      MacroCycle.STEADY -> 1.0
      MacroCycle.SLOWDOWN -> 0.975
      MacroCycle.RECESSION -> 0.94
    }
    val inflationFactor = snapshot.world.inflationIndex.coerceIn(0.6, 8.0)
    val growthMomentum = (1.0 + (state.gdpGrowthPct - country.baseGdpGrowthPct) * 0.01).coerceIn(0.88, 1.15)
    val rawGdp = popMillions * 1_000_000.0 * avgProsperity * basePerCapitaUsd * fx * cycleFactor * inflationFactor * growthMomentum
    return rawGdp.roundToLong().coerceAtLeast(100_000_000L)
  }

  internal fun estimateProjectedRevenue(
    snapshot: GameSnapshot,
    macroGdp: Long,
    rule: GovernmentGovernanceRule,
  ): Long {
    val country = snapshot.countryConfig
    val state = snapshot.countryState
    val employmentFactor = ((100.0 - state.unemploymentPct).coerceIn(50.0, 98.0)) / 100.0
    val effectiveIncomeTaxPct = computeRepresentativeIncomeTaxPct(country.taxBrackets)
    val formalLaborShare = when (country.id) {
      CountryIds.INDIA -> 0.52
      CountryIds.UNITED_KINGDOM -> 0.64
      CountryIds.AUSTRALIA -> 0.56
      else -> 0.55
    }
    val incomeTax = macroGdp * formalLaborShare * employmentFactor * (effectiveIncomeTaxPct / 100.0)

    val corporateProfitShare = when (state.macroCycle) {
      MacroCycle.EXPANSION -> 0.165
      MacroCycle.STEADY -> 0.145
      MacroCycle.SLOWDOWN -> 0.125
      MacroCycle.RECESSION -> 0.105
    }
    val corporateTax = macroGdp * corporateProfitShare * (country.corporateTaxRatePct.coerceIn(5.0, 50.0) / 100.0)

    val consumptionShare = when (country.id) {
      CountryIds.INDIA -> 0.56
      CountryIds.UNITED_KINGDOM -> 0.62
      CountryIds.AUSTRALIA -> 0.56
      else -> 0.62
    }
    val consumptionTax = macroGdp * consumptionShare * (rule.baseConsumptionTaxRatePct.coerceIn(1.0, 30.0) / 100.0)

    val activeTradeOpenness = snapshot.diplomacyRelations
      .filter { it.countryAId == country.id || it.countryBId == country.id }
      .map { it.tradeOpennessScore }
      .takeIf { it.isNotEmpty() }
      ?.average()
      ?: state.diplomacyScore.toDouble()
    val tradeVolumeShare = (0.14 + (activeTradeOpenness / 100.0) * 0.14).coerceIn(0.10, 0.34)
    val customsDuties = macroGdp * tradeVolumeShare * (rule.baseCustomsDutyRatePct.coerceIn(0.5, 25.0) / 100.0)

    val serviceFees = macroGdp * when (country.id) {
      CountryIds.UNITED_KINGDOM -> 0.025
      CountryIds.AUSTRALIA -> 0.020
      CountryIds.INDIA -> 0.015
      else -> 0.016
    }

    return (incomeTax + corporateTax + consumptionTax + customsDuties + serviceFees)
      .roundToLong()
      .coerceAtLeast(1_000_000L)
  }

  internal fun computeRepresentativeIncomeTaxPct(taxBrackets: List<com.lifeverse.core.model.TaxBracket>): Double {
    if (taxBrackets.isEmpty()) return 12.0
    val upperThresholds = taxBrackets.mapNotNull { it.maxAnnualIncome }.sorted()
    val midAnchor = if (upperThresholds.isEmpty()) 50_000L else upperThresholds[upperThresholds.size / 2]
    val samples = listOf(
      (midAnchor * 0.5).roundToLong().coerceAtLeast(1_000L) to 0.45,
      midAnchor.coerceAtLeast(1_000L) to 0.35,
      (midAnchor * 2.2).roundToLong().coerceAtLeast(1_000L) to 0.20,
    )
    return samples.sumOf { (income, weight) ->
      economyEngine.effectiveTaxRatePct(income, taxBrackets) * weight
    }
  }

  internal fun estimateInitialPublicDebt(countryId: String, macroGdp: Long): Long {
    val debtToGdpRatio = when (countryId) {
      CountryIds.INDIA -> 0.72
      CountryIds.UNITED_STATES -> 0.85
      CountryIds.UNITED_KINGDOM -> 0.86
      CountryIds.AUSTRALIA -> 0.45
      else -> 0.65
    }
    return (macroGdp * debtToGdpRatio).roundToLong().coerceAtLeast(0L)
  }

  internal fun estimateInitialInterestRatePct(
    snapshot: GameSnapshot,
    debtAmount: Long,
    macroGdp: Long,
  ): Double {
    val countryId = snapshot.countryConfig.id
    val debtRatioPct = if (macroGdp > 0L) (debtAmount.toDouble() / macroGdp.toDouble()) * 100.0 else 65.0
    val basePolicyRate = maxOf(1.5, snapshot.countryState.inflationPct * 0.85 + 1.1)
    val riskSpread = when (countryId) {
      CountryIds.AUSTRALIA -> 0.0
      CountryIds.UNITED_STATES -> 0.28
      CountryIds.UNITED_KINGDOM -> 0.84
      CountryIds.INDIA -> 2.15
      else -> 1.10
    } + ((debtRatioPct - 80.0).coerceAtLeast(0.0) * 0.025)
    return roundTwoDecimals((basePolicyRate + riskSpread).coerceIn(1.5, 16.0))
  }

  internal fun resolveGovernanceRule(snapshot: GameSnapshot): GovernmentGovernanceRule {
    val countryId = snapshot.countryConfig.id
    return snapshot.governanceRules.firstOrNull { it.countryId == countryId }
      ?: defaultGovernanceRule(countryId)
  }

  internal fun resolveActiveOffice(snapshot: GameSnapshot): PoliticalOfficeConfig? {
    val country = snapshot.countryConfig
    val currentYear = snapshot.world.currentDate.year
    val holderOfficeId = snapshot.officeHolders
      .firstOrNull {
        it.holderCharId == snapshot.player.id &&
          it.countryId == country.id &&
          it.termEndYear >= currentYear
      }
      ?.officeTypeId
    val officeId = snapshot.politicalProfile.currentOfficeId ?: holderOfficeId ?: return null
    return country.politicalOffices.firstOrNull { it.id == officeId }
  }

  internal fun syncActiveCountryState(
    allCountriesState: List<com.lifeverse.core.model.CountryRuntimeState>,
    updatedActive: com.lifeverse.core.model.CountryRuntimeState,
  ): List<com.lifeverse.core.model.CountryRuntimeState> =
    if (allCountriesState.any { it.countryId == updatedActive.countryId }) {
      allCountriesState.map { if (it.countryId == updatedActive.countryId) updatedActive else it }
    } else {
      allCountriesState + updatedActive
    }

  private fun defaultDepartmentWeights(countryId: String): Map<BudgetDepartment, Double> = when (countryId) {
    CountryIds.INDIA -> mapOf(
      BudgetDepartment.PUBLIC_PAYROLL to 0.145,
      BudgetDepartment.PENSIONS to 0.130,
      BudgetDepartment.HEALTHCARE to 0.115,
      BudgetDepartment.EDUCATION to 0.110,
      BudgetDepartment.INFRASTRUCTURE to 0.135,
      BudgetDepartment.SUBSIDIES to 0.055,
      BudgetDepartment.GRANTS to 0.045,
      BudgetDepartment.PUBLIC_INVESTMENTS to 0.065,
      BudgetDepartment.SOE_SUPPORT to 0.030,
      BudgetDepartment.DEBT_SERVICE to 0.095,
      BudgetDepartment.DEFENSE_ADMIN to 0.075,
    )
    CountryIds.UNITED_KINGDOM -> mapOf(
      BudgetDepartment.PUBLIC_PAYROLL to 0.165,
      BudgetDepartment.PENSIONS to 0.145,
      BudgetDepartment.HEALTHCARE to 0.195,
      BudgetDepartment.EDUCATION to 0.120,
      BudgetDepartment.INFRASTRUCTURE to 0.080,
      BudgetDepartment.SUBSIDIES to 0.035,
      BudgetDepartment.GRANTS to 0.035,
      BudgetDepartment.PUBLIC_INVESTMENTS to 0.050,
      BudgetDepartment.SOE_SUPPORT to 0.025,
      BudgetDepartment.DEBT_SERVICE to 0.070,
      BudgetDepartment.DEFENSE_ADMIN to 0.080,
    )
    CountryIds.AUSTRALIA -> mapOf(
      BudgetDepartment.PUBLIC_PAYROLL to 0.215,
      BudgetDepartment.PENSIONS to 0.155,
      BudgetDepartment.HEALTHCARE to 0.175,
      BudgetDepartment.EDUCATION to 0.125,
      BudgetDepartment.INFRASTRUCTURE to 0.085,
      BudgetDepartment.SUBSIDIES to 0.035,
      BudgetDepartment.GRANTS to 0.035,
      BudgetDepartment.PUBLIC_INVESTMENTS to 0.055,
      BudgetDepartment.SOE_SUPPORT to 0.025,
      BudgetDepartment.DEBT_SERVICE to 0.035,
      BudgetDepartment.DEFENSE_ADMIN to 0.060,
    )
    else -> mapOf(
      BudgetDepartment.PUBLIC_PAYROLL to 0.135,
      BudgetDepartment.PENSIONS to 0.165,
      BudgetDepartment.HEALTHCARE to 0.175,
      BudgetDepartment.EDUCATION to 0.115,
      BudgetDepartment.INFRASTRUCTURE to 0.080,
      BudgetDepartment.SUBSIDIES to 0.040,
      BudgetDepartment.GRANTS to 0.035,
      BudgetDepartment.PUBLIC_INVESTMENTS to 0.055,
      BudgetDepartment.SOE_SUPPORT to 0.025,
      BudgetDepartment.DEBT_SERVICE to 0.075,
      BudgetDepartment.DEFENSE_ADMIN to 0.100,
    )
  }

  private data class LegislativeVoteOutcome(
    val votesFor: Int,
    val votesAgainst: Int,
    val majorityRequired: Int,
    val passed: Boolean,
  )

  private fun evaluateLegislativeVote(
    snapshot: GameSnapshot,
    budget: GovernmentBudget,
  ): LegislativeVoteOutcome {
    val countryId = snapshot.countryConfig.id
    val approval = snapshot.countryState.governmentApproval
    val countryParties = snapshot.parties.filter { it.countryId == countryId }
    if (countryParties.isEmpty()) {
      val passed = approval >= 45
      return LegislativeVoteOutcome(
        votesFor = if (passed) 55 else 42,
        votesAgainst = if (passed) 45 else 58,
        majorityRequired = 51,
        passed = passed,
      )
    }

    val totalSeats = countryParties.sumOf { it.seatsNational }.coerceAtLeast(1)
    val majorityRequired = (totalSeats / 2) + 1
    val rulingParty = countryParties.firstOrNull { it.id == snapshot.countryState.rulingPartyId }
      ?: countryParties.firstOrNull { it.isRuling }
      ?: countryParties.maxByOrNull { it.seatsNational }

    val macroGdp = estimateMacroGdp(snapshot)
    val deficit = (budget.approvedExpenditureCap - budget.projectedRevenue).coerceAtLeast(0L)
    val deficitRatio = deficit.toDouble() / macroGdp.coerceAtLeast(1L).toDouble()
    val excessiveDeficitPenalty = if (deficitRatio > 0.08) 0.12 else 0.0

    val playerPartyId = snapshot.politicalProfile.partyId
    val playerNationalOffice = resolveActiveOffice(snapshot)?.level?.tierRank?.let {
      it >= PoliticalLevel.NATIONAL_LEGISLATURE.tierRank
    } == true

    var votesFor = 0
    for (party in countryParties) {
      val isRulingBloc = party.id == rulingParty?.id ||
        party.isRuling ||
        (rulingParty?.coalitionId != null && party.coalitionId == rulingParty.coalitionId)

      val baseRatio = if (isRulingBloc) {
        when {
          approval >= 55 -> 0.99
          approval >= 40 -> 0.96
          approval >= 30 -> 0.88
          else -> 0.76
        }
      } else {
        val econDistance = abs(party.ideologyEconomic - (rulingParty?.ideologyEconomic ?: 50))
        when {
          econDistance <= 18 && approval >= 35 -> (0.45 + (approval - 35) / 100.0).coerceIn(0.40, 0.78)
          approval >= 62 && deficitRatio <= 0.05 -> 0.18
          else -> 0.04
        }
      }

      val playerWhipBonus = if (playerNationalOffice && playerPartyId != null && playerPartyId == party.id) {
        0.08
      } else {
        0.0
      }

      val effectiveRatio = (baseRatio + playerWhipBonus - excessiveDeficitPenalty).coerceIn(0.0, 1.0)
      votesFor += (party.seatsNational * effectiveRatio).roundToInt()
    }

    val clampedFor = votesFor.coerceIn(0, totalSeats)
    val votesAgainst = totalSeats - clampedFor
    return LegislativeVoteOutcome(
      votesFor = clampedFor,
      votesAgainst = votesAgainst,
      majorityRequired = majorityRequired,
      passed = clampedFor >= majorityRequired,
    )
  }

  private fun computeBudgetAllocationApprovalImpact(
    department: BudgetDepartment,
    delta: Long,
    totalCap: Long,
  ): Int {
    if (delta == 0L || totalCap <= 0L) return 0
    val relativeShiftPct = (abs(delta).toDouble() / totalCap.toDouble()) * 100.0
    if (relativeShiftPct < 1.0) return 0
    val sign = if (delta > 0L) 1 else -1
    val publicFacing = department in setOf(
      BudgetDepartment.HEALTHCARE,
      BudgetDepartment.EDUCATION,
      BudgetDepartment.PENSIONS,
      BudgetDepartment.INFRASTRUCTURE,
      BudgetDepartment.SUBSIDIES,
    )
    return when {
      publicFacing -> if (sign > 0) 1 else -1
      department == BudgetDepartment.DEFENSE_ADMIN || department == BudgetDepartment.SOE_SUPPORT -> 0
      else -> if (relativeShiftPct >= 4.0 && sign < 0) -1 else 0
    }
  }

  private fun buildProjectionSummaryNote(
    snapshot: GameSnapshot,
    projectedRevenue: Long,
    approvedCap: Long,
    publicDebt: Long,
  ): String {
    val currency = snapshot.countryConfig.currency
    val balance = projectedRevenue - approvedCap
    val label = if (balance >= 0L) "Surplus" else "Deficit"
    return "Projected Rev ${currency.format(projectedRevenue)} | Cap ${currency.format(approvedCap)} | $label ${currency.format(abs(balance))} | Debt ${currency.format(publicDebt)}"
  }

  private fun defaultGovernanceRule(countryId: String): GovernmentGovernanceRule = when (countryId.uppercase()) {
    CountryIds.INDIA -> GovernmentGovernanceRule(
      countryId = CountryIds.INDIA,
      compensationCommissionIndependent = true,
      commissionName = "Central Pay Commission",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = true,
      nationalizationApprovalLabel = "Parliamentary Act & Fair Compensation (Article 300A)",
      nationalizationRequiresSupermajority = false,
      privatizationApprovalLabel = "Cabinet Committee on Economic Affairs & Parliament",
      baseConsumptionTaxRatePct = 14.0,
      baseCustomsDutyRatePct = 8.5,
    )
    CountryIds.UNITED_KINGDOM -> GovernmentGovernanceRule(
      countryId = CountryIds.UNITED_KINGDOM,
      compensationCommissionIndependent = true,
      commissionName = "UK Pay Review Bodies & IPSA",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = true,
      nationalizationApprovalLabel = "Act of Parliament & Market-Value Compensation",
      nationalizationRequiresSupermajority = false,
      privatizationApprovalLabel = "HM Treasury Review & Parliamentary Consent",
      baseConsumptionTaxRatePct = 17.5,
      baseCustomsDutyRatePct = 5.2,
    )
    CountryIds.AUSTRALIA -> GovernmentGovernanceRule(
      countryId = CountryIds.AUSTRALIA,
      compensationCommissionIndependent = true,
      commissionName = "Remuneration Tribunal & Fair Work Commission",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = true,
      nationalizationApprovalLabel = "Parliamentary Statute on Just Terms (Section 51(xxxi))",
      nationalizationRequiresSupermajority = true,
      privatizationApprovalLabel = "Federal Treasury & Senate Approval",
      baseConsumptionTaxRatePct = 10.0,
      baseCustomsDutyRatePct = 4.5,
    )
    else -> GovernmentGovernanceRule(
      countryId = CountryIds.UNITED_STATES,
      compensationCommissionIndependent = true,
      commissionName = "Federal Salary & Ethics Review Board",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = false,
      nationalizationApprovalLabel = "Constitutional Takings Restriction (Private Nationalization Barred)",
      nationalizationRequiresSupermajority = true,
      privatizationApprovalLabel = "Congressional Authorization & Executive Signature",
      baseConsumptionTaxRatePct = 7.5,
      baseCustomsDutyRatePct = 4.8,
    )
  }

  private fun formatSignedCurrency(amount: Long, formatter: (Long) -> String): String =
    if (amount >= 0L) "+${formatter(amount)}" else formatter(amount)

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  companion object {
    private val ALLOWED_BUDGET_EDIT_LEVELS = setOf(
      PoliticalLevel.REGIONAL,
      PoliticalLevel.NATIONAL_LEGISLATURE,
      PoliticalLevel.NATIONAL_EXECUTIVE,
      PoliticalLevel.HEAD_OF_STATE,
    )
  }
}
