package com.lifeverse.core.engine

import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentDebtRecord
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.GovernmentRevenueRecord
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Sovereign treasury engine managing annual tax & non-tax revenue collection across all 7
 * fiscal categories, sovereign debt issuance and repayment, bond yields, credit ratings (`AAA`..`CCC`),
 * and annual treasury settlement reconciled with [BudgetEngine].
 */
class TreasuryEngine(
  private val catalog: PoliticalEconomyCatalog,
  private val budgetEngine: BudgetEngine = BudgetEngine(),
) {

  data class TreasuryAnnualOutcome(
    val updatedSnapshot: GameSnapshot,
    val revenueRecord: GovernmentRevenueRecord,
    val debtRecord: GovernmentDebtRecord,
    val events: List<LifeEventRecord>,
  )

  /**
   * Ensures [GovernmentGovernanceRule], [GovernmentDebtRecord], [GovernmentBudget] (with all 11
   * [BudgetDepartment] allocations), and an initial [GovernmentRevenueRecord] are seeded for the
   * active country.
   */
  fun ensureSeeded(snapshot: GameSnapshot): GameSnapshot {
    val country = snapshot.countryConfig
    val countryId = country.id
    val fiscalYear = snapshot.world.currentDate.year

    val rule = catalog.getGovernanceRule(countryId)
    val updatedRules = if (snapshot.governanceRules.any { it.countryId == countryId }) {
      snapshot.governanceRules
    } else {
      snapshot.governanceRules + rule
    }

    var working = snapshot.copy(governanceRules = updatedRules)
    val macroGdp = budgetEngine.estimateMacroGdp(working)

    val existingDebt = working.governmentDebt
    if (existingDebt == null || existingDebt.countryId != countryId) {
      val initialDebt = budgetEngine.estimateInitialPublicDebt(countryId, macroGdp)
      val existingYearBudget = working.governmentBudgets.firstOrNull {
        it.countryId == countryId && it.fiscalYear == fiscalYear
      }
      val estRevenue = existingYearBudget?.projectedRevenue
        ?: budgetEngine.estimateProjectedRevenue(working, macroGdp, rule)
      val estCap = existingYearBudget?.approvedExpenditureCap
        ?: (estRevenue * 1.025).roundToLong()
      val initialDeficit = (estCap - estRevenue)

      val credit = evaluateSovereignCredit(
        countryId = countryId,
        totalDebt = initialDebt,
        deficitThisYear = initialDeficit,
        macroGdp = macroGdp,
        countryState = working.countryState,
      )
      val annualDebtService = (initialDebt * (credit.annualInterestRatePct / 100.0))
        .roundToLong()
        .coerceAtLeast(0L)

      val nextDebtId = (working.governmentDebt?.id ?: 0L) + 1L
      working = working.copy(
        governmentDebt = GovernmentDebtRecord(
          id = nextDebtId,
          countryId = countryId,
          totalPublicDebt = initialDebt,
          annualInterestRatePct = credit.annualInterestRatePct,
          annualDebtService = annualDebtService,
          creditRating = credit.creditRating,
          bondYieldPct = credit.bondYieldPct,
          deficitThisYear = initialDeficit,
          fiscalYear = fiscalYear,
        )
      )
    }

    working = budgetEngine.ensureAnnualBudget(working)

    if (working.governmentRevenues.none { it.countryId == countryId }) {
      val nextRevId = (working.governmentRevenues.maxOfOrNull { it.id } ?: 0L) + 1L
      val seededRevenue = buildRevenueRecord(
        id = nextRevId,
        snapshot = working,
        macroGdp = macroGdp,
        rule = rule,
        soeDividends = 0L,
        assetSaleProceeds = 0L,
      )
      working = working.copy(governmentRevenues = working.governmentRevenues + seededRevenue)
    }

    return working
  }

  /**
   * Issues [amount] of new sovereign debt for [purpose].
   * Requires a national political office (`NATIONAL_LEGISLATURE`, `NATIONAL_EXECUTIVE`, or `HEAD_OF_STATE`).
   * Increases public debt, updates bond yields and credit rating, increases [GovernmentBudget.approvedExpenditureCap]
   * when an appropriation purpose is specified, and logs policy history and life events.
   */
  fun issueGovernmentDebt(
    snapshot: GameSnapshot,
    amount: Long,
    purpose: String,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (amount <= 0L) {
      return EngineActionResult(snapshot, null, "Bond issuance amount must be positive.", success = false)
    }
    if (amount > MAX_SINGLE_DEBT_ISSUANCE) {
      return EngineActionResult(snapshot, null, "Single debt issuance exceeds sovereign market capacity.", success = false)
    }

    val office = budgetEngine.resolveActiveOffice(snapshot)
    if (office == null || office.level.tierRank < PoliticalLevel.NATIONAL_LEGISLATURE.tierRank) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Issuing sovereign debt requires a National Legislature, Cabinet, or Head of State office.",
        success = false,
      )
    }

    val working = ensureSeeded(snapshot)
    val country = working.countryConfig
    val date = working.world.currentDate
    val fiscalYear = date.year
    val cleanPurpose = purpose.trim().ifBlank { "General Treasury Liquidity" }

    val prevDebt = working.governmentDebt!!
    val macroGdp = budgetEngine.estimateMacroGdp(working)
    val nextTotalDebt = prevDebt.totalPublicDebt + amount
    val nextDeficit = prevDebt.deficitThisYear + amount

    val credit = evaluateSovereignCredit(
      countryId = country.id,
      totalDebt = nextTotalDebt,
      deficitThisYear = nextDeficit,
      macroGdp = macroGdp,
      countryState = working.countryState,
      issuanceShockRatio = amount.toDouble() / macroGdp.coerceAtLeast(1L).toDouble(),
    )
    val nextDebtService = (nextTotalDebt * (credit.annualInterestRatePct / 100.0))
      .roundToLong()
      .coerceAtLeast(0L)

    val updatedDebt = prevDebt.copy(
      totalPublicDebt = nextTotalDebt,
      annualInterestRatePct = credit.annualInterestRatePct,
      annualDebtService = nextDebtService,
      creditRating = credit.creditRating,
      bondYieldPct = credit.bondYieldPct,
      deficitThisYear = nextDeficit,
      fiscalYear = fiscalYear,
    )

    val appropriateToBudget = purpose.isNotBlank() &&
      !cleanPurpose.contains("refinanc", ignoreCase = true) &&
      !cleanPurpose.equals("RESERVE", ignoreCase = true)

    val activeBudget = working.governmentBudgets.first {
      it.countryId == country.id && it.fiscalYear == fiscalYear
    }
    var updatedBudgets = working.governmentBudgets
    var updatedAllocations = working.budgetAllocations

    if (appropriateToBudget) {
      val targetDepartment = inferAppropriationDepartment(cleanPurpose)
      val rawAllocs = working.budgetAllocations.map { alloc ->
        if (alloc.budgetId == activeBudget.id && alloc.department == targetDepartment) {
          alloc.copy(allocatedAmount = alloc.allocatedAmount + amount)
        } else {
          alloc
        }
      }
      val newCap = activeBudget.approvedExpenditureCap + amount
      updatedAllocations = rawAllocs.map { alloc ->
        if (alloc.budgetId == activeBudget.id) {
          val pct = if (newCap > 0L) roundTwoDecimals((alloc.allocatedAmount.toDouble() / newCap.toDouble()) * 100.0) else 0.0
          alloc.copy(multiYearTargetPct = pct)
        } else {
          alloc
        }
      }
      updatedBudgets = working.governmentBudgets.map { b ->
        if (b.id == activeBudget.id) {
          b.copy(
            approvedExpenditureCap = newCap,
            surplusOrDeficit = b.surplusOrDeficit - amount,
          )
        } else {
          b
        }
      }
    }

    val borrowingShockPct = (amount.toDouble() / macroGdp.coerceAtLeast(1L).toDouble()) * 100.0
    val approvalDelta = when {
      creditIndex(credit.creditRating) > creditIndex(prevDebt.creditRating) -> -2
      borrowingShockPct >= 5.0 -> -1
      else -> 0
    }

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = fiscalYear,
      policyArea = "SOVEREIGN_DEBT",
      title = "Sovereign Debt Issuance: $cleanPurpose",
      actorName = player.fullName,
      actorOfficeTitle = office.title,
      summary = "Issued ${country.currency.format(amount)} in sovereign bonds for $cleanPurpose. Debt now ${country.currency.format(nextTotalDebt)} (Rating ${credit.creditRating}, Yield ${credit.bondYieldPct}%).",
      fiscalImpact = amount,
      approvalImpact = approvalDelta,
      outcomeStatus = "ISSUED",
    )

    val seqNo = working.world.nextSequenceNo
    val ratingChanged = credit.creditRating != prevDebt.creditRating
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.POLITICAL,
      title = "Issued ${country.currency.format(amount)} Sovereign Debt",
      description = "${player.fullName} (${office.title}) authorized ${country.currency.formatExact(amount)} in bonds for $cleanPurpose. Rating: ${credit.creditRating}, yield ${credit.bondYieldPct}%.",
      deltaSummary = "Debt +${country.currency.format(amount)}${if (ratingChanged) ", Rating ${credit.creditRating}" else ""}",
      isMajor = ratingChanged || borrowingShockPct >= 4.0,
      isPolitical = true,
      isNews = ratingChanged,
    )

    val updatedCountryState = if (approvalDelta != 0) {
      working.countryState.copy(
        governmentApproval = (working.countryState.governmentApproval + approvalDelta).coerceIn(10, 90)
      )
    } else {
      working.countryState
    }

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      governmentBudgets = updatedBudgets,
      budgetAllocations = updatedAllocations,
      governmentDebt = updatedDebt,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Issued ${country.currency.format(amount)} for $cleanPurpose (Rating ${credit.creditRating}, Yield ${credit.bondYieldPct}%).",
      success = true,
    )
  }

  /**
   * Repays up to [amount] of sovereign debt principal using remaining `DEBT_SERVICE` budget
   * allocation and/or available fiscal surplus, lowering debt service and improving credit standing.
   */
  fun repayGovernmentDebt(
    snapshot: GameSnapshot,
    amount: Long,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (amount <= 0L) {
      return EngineActionResult(snapshot, null, "Debt repayment amount must be positive.", success = false)
    }

    var working = ensureSeeded(snapshot)
    val country = working.countryConfig
    val date = working.world.currentDate
    val fiscalYear = date.year
    val prevDebt = working.governmentDebt!!
    if (prevDebt.totalPublicDebt <= 0L) {
      return EngineActionResult(snapshot, null, "${country.name} has no outstanding public debt.", success = false)
    }

    val repayAmount = minOf(amount, prevDebt.totalPublicDebt)
    val budget = working.governmentBudgets.first {
      it.countryId == country.id && it.fiscalYear == fiscalYear
    }
    val debtAlloc = working.budgetAllocations.firstOrNull {
      it.budgetId == budget.id && it.department == BudgetDepartment.DEBT_SERVICE
    }
    val capHeadroom = (budget.approvedExpenditureCap - budget.actualExpenditure).coerceAtLeast(0L)
    val debtServiceAvailable = minOf(debtAlloc?.remainingBudget ?: 0L, capHeadroom)
    val surplusAvailable = budget.surplusOrDeficit.coerceAtLeast(0L)
    val totalFundingAvailable = debtServiceAvailable + surplusAvailable

    if (repayAmount > totalFundingAvailable) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient DEBT_SERVICE budget (${country.currency.formatExact(debtServiceAvailable)}) and surplus (${country.currency.formatExact(surplusAvailable)}) to repay ${country.currency.formatExact(repayAmount)}.",
        success = false,
      )
    }

    val fromDebtService = minOf(repayAmount, debtServiceAvailable)
    val fromSurplus = repayAmount - fromDebtService
    if (fromSurplus > 0L) {
      val newCap = budget.approvedExpenditureCap + fromSurplus
      working = working.copy(
        governmentBudgets = working.governmentBudgets.map { b ->
          if (b.id == budget.id) {
            b.copy(
              approvedExpenditureCap = newCap,
              surplusOrDeficit = b.surplusOrDeficit - fromSurplus,
            )
          } else {
            b
          }
        },
        budgetAllocations = working.budgetAllocations.map { alloc ->
          if (alloc.budgetId == budget.id && alloc.department == BudgetDepartment.DEBT_SERVICE) {
            alloc.copy(allocatedAmount = alloc.allocatedAmount + fromSurplus)
          } else {
            alloc
          }
        },
      )
    }
    working = budgetEngine.recordDepartmentSpend(working, BudgetDepartment.DEBT_SERVICE, repayAmount)

    val nextTotalDebt = (prevDebt.totalPublicDebt - repayAmount).coerceAtLeast(0L)
    val nextDeficit = prevDebt.deficitThisYear + fromSurplus
    val macroGdp = budgetEngine.estimateMacroGdp(working)
    val repaymentBonus = (repayAmount.toDouble() / prevDebt.totalPublicDebt.coerceAtLeast(1L).toDouble()) * 14.0

    val rawCredit = evaluateSovereignCredit(
      countryId = country.id,
      totalDebt = nextTotalDebt,
      deficitThisYear = nextDeficit,
      macroGdp = macroGdp,
      countryState = working.countryState,
      repaymentConfidenceBonus = repaymentBonus,
    )
    // Debt principal repayment must never downgrade credit rating or raise bond yield
    val prevIdx = creditIndex(prevDebt.creditRating)
    val nextIdx = minOf(prevIdx, creditIndex(rawCredit.creditRating))
    val finalRating = RATING_LADDER[nextIdx]
    val finalYield = minOf(prevDebt.bondYieldPct, rawCredit.bondYieldPct)
    val finalRate = minOf(prevDebt.annualInterestRatePct, rawCredit.annualInterestRatePct)
    val nextDebtService = (nextTotalDebt * (finalRate / 100.0)).roundToLong().coerceAtLeast(0L)

    val updatedDebt = prevDebt.copy(
      totalPublicDebt = nextTotalDebt,
      annualInterestRatePct = finalRate,
      annualDebtService = nextDebtService,
      creditRating = finalRating,
      bondYieldPct = finalYield,
      deficitThisYear = nextDeficit,
      fiscalYear = fiscalYear,
    )

    val office = budgetEngine.resolveActiveOffice(working)
    val actorName = if (office != null) player.fullName else "National Treasury"
    val actorOffice = office?.title ?: "Ministry of Finance"
    val ratingUpgraded = nextIdx < prevIdx

    val nextPolicyId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val policyEntry = EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = country.id,
      year = fiscalYear,
      policyArea = "SOVEREIGN_DEBT",
      title = "Public Debt Principal Repayment",
      actorName = actorName,
      actorOfficeTitle = actorOffice,
      summary = "Retired ${country.currency.format(repayAmount)} of sovereign debt principal. Remaining debt: ${country.currency.format(nextTotalDebt)} (Rating $finalRating).",
      fiscalImpact = -repayAmount,
      approvalImpact = if (ratingUpgraded) 1 else 0,
      outcomeStatus = "EXECUTED",
    )

    val seqNo = working.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = "Repaid ${country.currency.format(repayAmount)} Public Debt",
      description = "$actorName ($actorOffice) reduced national debt to ${country.currency.formatExact(nextTotalDebt)} (Rating: $finalRating, Yield: $finalYield%).",
      deltaSummary = "Debt -${country.currency.format(repayAmount)}${if (ratingUpgraded) ", Rating $finalRating" else ""}",
      isMajor = ratingUpgraded,
      isPolitical = office != null,
    )

    val updatedCountryState = if (ratingUpgraded) {
      working.countryState.copy(
        governmentApproval = (working.countryState.governmentApproval + 1).coerceIn(10, 90)
      )
    } else {
      working.countryState
    }

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      governmentDebt = updatedDebt,
      economicPolicyHistory = working.economicPolicyHistory + policyEntry,
      recentEvents = (working.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Repaid ${country.currency.format(repayAmount)} of public debt (Rating $finalRating, Yield $finalYield%).",
      success = true,
    )
  }

  /**
   * Executes the annual sovereign treasury cycle for the active country and current fiscal year:
   * calculates all 7 revenue streams, tallies actual expenditure across all 11 [BudgetDepartment]s,
   * computes `surplusOrDeficit`, updates [GovernmentDebtRecord] and [GovernmentBudget], upserts
   * [GovernmentRevenueRecord], and logs notable fiscal events.
   */
  fun processAnnualTreasuryCycle(
    snapshot: GameSnapshot,
    payrollSpent: Long,
    pensionSpent: Long,
    subsidySpent: Long,
    industrialSpent: Long,
    soeDividends: Long,
    soeSupportSpent: Long,
    assetSaleProceeds: Long,
  ): TreasuryAnnualOutcome {
    val working = ensureSeeded(snapshot)
    val country = working.countryConfig
    val countryId = country.id
    val date = working.world.currentDate
    val fiscalYear = date.year
    val rule = budgetEngine.resolveGovernanceRule(working)
    val macroGdp = budgetEngine.estimateMacroGdp(working)

    val existingRev = working.governmentRevenues.firstOrNull {
      it.countryId == countryId && it.fiscalYear == fiscalYear
    }
    val revenueId = existingRev?.id ?: ((working.governmentRevenues.maxOfOrNull { it.id } ?: 0L) + 1L)
    val revenueRecord = buildRevenueRecord(
      id = revenueId,
      snapshot = working,
      macroGdp = macroGdp,
      rule = rule,
      soeDividends = soeDividends.coerceAtLeast(0L),
      assetSaleProceeds = assetSaleProceeds.coerceAtLeast(0L),
    )

    val budget = working.governmentBudgets.first {
      it.countryId == countryId && it.fiscalYear == fiscalYear
    }
    val prevDebt = working.governmentDebt!!
    val interestServiceDue = prevDebt.annualDebtService.coerceAtLeast(0L)

    val updatedAllocations = working.budgetAllocations.map { alloc ->
      if (alloc.budgetId != budget.id) {
        alloc
      } else {
        val settledSpend = when (alloc.department) {
          BudgetDepartment.PUBLIC_PAYROLL -> maxOf(alloc.spentAmount, payrollSpent.coerceAtLeast(0L))
          BudgetDepartment.PENSIONS -> maxOf(alloc.spentAmount, pensionSpent.coerceAtLeast(0L))
          BudgetDepartment.SUBSIDIES -> maxOf(alloc.spentAmount, subsidySpent.coerceAtLeast(0L))
          BudgetDepartment.PUBLIC_INVESTMENTS -> maxOf(alloc.spentAmount, industrialSpent.coerceAtLeast(0L))
          BudgetDepartment.SOE_SUPPORT -> maxOf(alloc.spentAmount, soeSupportSpent.coerceAtLeast(0L))
          BudgetDepartment.DEBT_SERVICE -> alloc.spentAmount + interestServiceDue
          BudgetDepartment.HEALTHCARE -> maxOf(
            alloc.spentAmount,
            computeBaselineServiceSpend(alloc.allocatedAmount, working.countryState.macroCycle, working.countryState.healthcareIndex),
          )
          BudgetDepartment.EDUCATION -> maxOf(
            alloc.spentAmount,
            computeBaselineServiceSpend(alloc.allocatedAmount, working.countryState.macroCycle, working.countryState.educationIndex),
          )
          BudgetDepartment.INFRASTRUCTURE -> maxOf(alloc.spentAmount, (alloc.allocatedAmount * 0.92).roundToLong())
          BudgetDepartment.GRANTS -> maxOf(alloc.spentAmount, (alloc.allocatedAmount * 0.90).roundToLong())
          BudgetDepartment.DEFENSE_ADMIN -> maxOf(alloc.spentAmount, (alloc.allocatedAmount * 0.96).roundToLong())
        }
        alloc.copy(spentAmount = settledSpend)
      }
    }

    val actualRevenue = revenueRecord.totalRevenue
    val actualExpenditure = updatedAllocations
      .filter { it.budgetId == budget.id }
      .sumOf { it.spentAmount }
    val surplusOrDeficit = actualRevenue - actualExpenditure
    val deficitThisYear = actualExpenditure - actualRevenue

    val nextTotalDebt = (prevDebt.totalPublicDebt + deficitThisYear).coerceAtLeast(0L)
    val credit = evaluateSovereignCredit(
      countryId = countryId,
      totalDebt = nextTotalDebt,
      deficitThisYear = deficitThisYear,
      macroGdp = macroGdp,
      countryState = working.countryState,
    )
    val nextDebtService = (nextTotalDebt * (credit.annualInterestRatePct / 100.0))
      .roundToLong()
      .coerceAtLeast(0L)

    val updatedDebtRecord = prevDebt.copy(
      totalPublicDebt = nextTotalDebt,
      annualInterestRatePct = credit.annualInterestRatePct,
      annualDebtService = nextDebtService,
      creditRating = credit.creditRating,
      bondYieldPct = credit.bondYieldPct,
      deficitThisYear = deficitThisYear,
      fiscalYear = fiscalYear,
    )

    val updatedBudgets = working.governmentBudgets.map { b ->
      if (b.id == budget.id) {
        val balanceLabel = if (surplusOrDeficit >= 0L) "Surplus" else "Deficit"
        b.copy(
          status = "EXECUTED",
          actualRevenue = actualRevenue,
          actualExpenditure = actualExpenditure,
          surplusOrDeficit = surplusOrDeficit,
          multiYearProjectionNote = "Settled FY $fiscalYear: Rev ${country.currency.format(actualRevenue)} | Exp ${country.currency.format(actualExpenditure)} | $balanceLabel ${country.currency.format(abs(surplusOrDeficit))} | Debt ${country.currency.format(nextTotalDebt)}",
        )
      } else {
        b
      }
    }

    val updatedRevenues = if (existingRev != null) {
      working.governmentRevenues.map { if (it.id == existingRev.id) revenueRecord else it }
    } else {
      working.governmentRevenues + revenueRecord
    }

    val generatedEvents = mutableListOf<LifeEventRecord>()
    var nextSeq = working.world.nextSequenceNo

    val prevRatingIdx = creditIndex(prevDebt.creditRating)
    val nextRatingIdx = creditIndex(credit.creditRating)
    if (prevRatingIdx != nextRatingIdx) {
      val upgraded = nextRatingIdx < prevRatingIdx
      generatedEvents.add(
        LifeEventRecord(
          id = nextSeq,
          sequenceNo = nextSeq++,
          year = date.year,
          month = date.month,
          day = date.day,
          category = EventCategory.ECONOMIC,
          title = "${country.name} Credit Rating ${if (upgraded) "Upgraded" else "Downgraded"} to ${credit.creditRating}",
          description = "Following FY $fiscalYear fiscal settlement (${if (surplusOrDeficit >= 0L) "surplus" else "deficit"} ${country.currency.format(abs(surplusOrDeficit))}), sovereign rating moved from ${prevDebt.creditRating} to ${credit.creditRating} (yield ${credit.bondYieldPct}%).",
          deltaSummary = "Rating ${credit.creditRating}, Yield ${credit.bondYieldPct}%",
          isMajor = true,
          isPolitical = working.politicalProfile.isActiveInPolitics,
          isNews = true,
        )
      )
    } else if (working.politicalProfile.isActiveInPolitics || deficitThisYear > (macroGdp * 0.06).roundToLong()) {
      val balanceWord = if (surplusOrDeficit >= 0L) "Surplus" else "Deficit"
      generatedEvents.add(
        LifeEventRecord(
          id = nextSeq,
          sequenceNo = nextSeq++,
          year = date.year,
          month = date.month,
          day = date.day,
          category = EventCategory.ECONOMIC,
          title = "FY $fiscalYear Treasury $balanceWord (${country.name})",
          description = "Revenue totaled ${country.currency.format(actualRevenue)} against expenditure of ${country.currency.format(actualExpenditure)} ($balanceWord ${country.currency.format(abs(surplusOrDeficit))}).",
          deltaSummary = "Public Debt ${country.currency.format(nextTotalDebt)}",
          isMajor = deficitThisYear > (macroGdp * 0.06).roundToLong(),
          isPolitical = working.politicalProfile.isActiveInPolitics,
        )
      )
    }

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = nextSeq),
      governmentBudgets = updatedBudgets,
      budgetAllocations = updatedAllocations,
      governmentRevenues = updatedRevenues,
      governmentDebt = updatedDebtRecord,
      recentEvents = (working.recentEvents + generatedEvents).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + generatedEvents.size,
    )

    return TreasuryAnnualOutcome(
      updatedSnapshot = updatedSnapshot,
      revenueRecord = revenueRecord,
      debtRecord = updatedDebtRecord,
      events = generatedEvents,
    )
  }

  // ── Internal Fiscal & Sovereign Credit Helpers ─────────────────────────────

  private fun buildRevenueRecord(
    id: Long,
    snapshot: GameSnapshot,
    macroGdp: Long,
    rule: GovernmentGovernanceRule,
    soeDividends: Long,
    assetSaleProceeds: Long,
  ): GovernmentRevenueRecord {
    val country = snapshot.countryConfig
    val countryId = country.id
    val state = snapshot.countryState
    val fiscalYear = snapshot.world.currentDate.year

    // 1. Income tax: progressive brackets, employment rate, and formal labor share
    val employmentFactor = ((100.0 - state.unemploymentPct).coerceIn(50.0, 98.0)) / 100.0
    val effectiveIncomeTaxPct = budgetEngine.computeRepresentativeIncomeTaxPct(country.taxBrackets)
    val formalLaborShare = when (countryId) {
      CountryIds.INDIA -> 0.52
      CountryIds.UNITED_KINGDOM -> 0.64
      CountryIds.AUSTRALIA -> 0.56
      else -> 0.55
    }
    val incomeTax = (macroGdp * formalLaborShare * employmentFactor * (effectiveIncomeTaxPct / 100.0))
      .roundToLong()
      .coerceAtLeast(0L)

    // 2. Corporate tax: macro profit pool + active industrial zones + domestic business profits
    val profitShare = when (state.macroCycle) {
      MacroCycle.EXPANSION -> 0.165
      MacroCycle.STEADY -> 0.145
      MacroCycle.SLOWDOWN -> 0.125
      MacroCycle.RECESSION -> 0.105
    }
    val corpRate = country.corporateTaxRatePct.coerceIn(5.0, 50.0) / 100.0
    val macroCorporateBase = macroGdp * profitShare * corpRate
    val zoneProfitTax = snapshot.industrialZones
      .filter { it.countryId == countryId }
      .sumOf { zone ->
        val netRate = (country.corporateTaxRatePct * (1.0 - zone.taxIncentivePct / 100.0)).coerceAtLeast(2.0) / 100.0
        (zone.annualOutputValue * 0.14 * netRate).roundToLong()
      }
    val privateBusinessTax = snapshot.businesses
      .filter { it.countryId == countryId && it.status == BusinessEngine.STATUS_ACTIVE && it.quarterlyProfit > 0L }
      .sumOf { biz -> (biz.quarterlyProfit * 4L * corpRate).roundToLong() }
    val corporateTax = (macroCorporateBase.roundToLong() + zoneProfitTax + privateBusinessTax).coerceAtLeast(0L)

    // 3. Consumption tax (VAT / GST / Sales Tax): consumption share, inflation, and statutory rate
    val consumptionShare = when (countryId) {
      CountryIds.INDIA -> 0.56
      CountryIds.UNITED_KINGDOM -> 0.62
      CountryIds.AUSTRALIA -> 0.56
      else -> 0.62
    }
    val demandIndex = when (state.macroCycle) {
      MacroCycle.EXPANSION -> 1.03
      MacroCycle.STEADY -> 1.00
      MacroCycle.SLOWDOWN -> 0.97
      MacroCycle.RECESSION -> 0.93
    }
    val consumptionTax = (macroGdp * consumptionShare * demandIndex * (rule.baseConsumptionTaxRatePct.coerceIn(1.0, 30.0) / 100.0))
      .roundToLong()
      .coerceAtLeast(0L)

    // 4. Customs duties: bilateral trade openness & customs rate
    val avgTradeOpenness = snapshot.diplomacyRelations
      .filter { it.countryAId == countryId || it.countryBId == countryId }
      .map { it.tradeOpennessScore }
      .takeIf { it.isNotEmpty() }
      ?.average()
      ?: state.diplomacyScore.toDouble()
    val tradeShareOfGdp = (0.14 + (avgTradeOpenness / 100.0) * 0.14).coerceIn(0.10, 0.34)
    val customsDuties = (macroGdp * tradeShareOfGdp * (rule.baseCustomsDutyRatePct.coerceIn(0.5, 25.0) / 100.0))
      .roundToLong()
      .coerceAtLeast(0L)

    // 5. SOE dividends (passed from StateEnterpriseEngine)
    val safeDividends = soeDividends.coerceAtLeast(0L)

    // 6. Service fees (public registry, licensing, healthcare/education admin & municipal services)
    val serviceShare = when (countryId) {
      CountryIds.UNITED_KINGDOM -> 0.025
      CountryIds.AUSTRALIA -> 0.020
      CountryIds.INDIA -> 0.015
      else -> 0.016
    }
    val serviceCapacityFactor = ((state.healthcareIndex + state.educationIndex) / 150.0).coerceIn(0.75, 1.25)
    val serviceFees = (macroGdp * serviceShare * serviceCapacityFactor)
      .roundToLong()
      .coerceAtLeast(0L)

    // 7. Asset sales (passed from privatization proceeds)
    val safeAssetSales = assetSaleProceeds.coerceAtLeast(0L)

    val totalRevenue = incomeTax + corporateTax + consumptionTax + customsDuties +
      safeDividends + serviceFees + safeAssetSales

    return GovernmentRevenueRecord(
      id = id,
      countryId = countryId,
      fiscalYear = fiscalYear,
      incomeTax = incomeTax,
      corporateTax = corporateTax,
      consumptionTax = consumptionTax,
      customsDuties = customsDuties,
      soeDividends = safeDividends,
      serviceFees = serviceFees,
      assetSales = safeAssetSales,
      totalRevenue = totalRevenue,
    )
  }

  private data class SovereignCreditEvaluation(
    val creditRating: String,
    val bondYieldPct: Double,
    val annualInterestRatePct: Double,
  )

  private fun evaluateSovereignCredit(
    countryId: String,
    totalDebt: Long,
    deficitThisYear: Long,
    macroGdp: Long,
    countryState: CountryRuntimeState,
    issuanceShockRatio: Double = 0.0,
    repaymentConfidenceBonus: Double = 0.0,
  ): SovereignCreditEvaluation {
    val safeGdp = macroGdp.coerceAtLeast(1L).toDouble()
    val debtRatioPct = (totalDebt.toDouble() / safeGdp) * 100.0
    val deficitRatioPct = (deficitThisYear.toDouble() / safeGdp) * 100.0

    val debtRisk = when {
      debtRatioPct <= 35.0 -> 5.0
      debtRatioPct <= 60.0 -> 5.0 + (debtRatioPct - 35.0) * 0.45
      debtRatioPct <= 100.0 -> 16.25 + (debtRatioPct - 60.0) * 0.65
      else -> 42.25 + (debtRatioPct - 100.0) * 0.85
    }

    val deficitRisk = if (deficitRatioPct > 0.0) {
      deficitRatioPct * 3.2
    } else {
      -minOf(10.0, (-deficitRatioPct) * 2.5)
    }

    val growthCredit = (countryState.gdpGrowthPct - 2.0).coerceIn(-4.0, 5.0) * 1.2
    val inflationRisk = (countryState.inflationPct - 3.5).coerceAtLeast(0.0) * 1.4
    val cycleRisk = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> -2.0
      MacroCycle.STEADY -> 0.0
      MacroCycle.SLOWDOWN -> 3.0
      MacroCycle.RECESSION -> 6.5
    }

    val structuralOffset = when (countryId) {
      CountryIds.UNITED_STATES -> -14.0
      CountryIds.AUSTRALIA -> -6.0
      CountryIds.UNITED_KINGDOM -> -8.0
      CountryIds.INDIA -> 18.0
      else -> 0.0
    }

    val shockPenalty = (issuanceShockRatio * 100.0 * 1.2).coerceAtLeast(0.0)
    val compositeScore = (
      debtRisk + deficitRisk + inflationRisk + cycleRisk + structuralOffset + shockPenalty -
        growthCredit - repaymentConfidenceBonus
      ).coerceIn(0.0, 145.0)

    val ratingIdx = when {
      compositeScore < 14.0 -> 0 // AAA
      compositeScore < 30.0 -> 1 // AA+
      compositeScore < 34.0 -> 2 // AA
      compositeScore < 38.0 -> 3 // AA-
      compositeScore < 42.0 -> 4 // A+
      compositeScore < 46.0 -> 5 // A
      compositeScore < 49.0 -> 6 // A-
      compositeScore < 52.0 -> 7 // BBB+
      compositeScore < 57.0 -> 8 // BBB
      compositeScore < 64.0 -> 9 // BBB-
      compositeScore < 72.0 -> 10 // BB+
      compositeScore < 80.0 -> 11 // BB
      compositeScore < 89.0 -> 12 // BB-
      compositeScore < 98.0 -> 13 // B+
      compositeScore < 108.0 -> 14 // B
      compositeScore < 120.0 -> 15 // B-
      else -> 16 // CCC
    }

    val rating = RATING_LADDER[ratingIdx]
    val basePolicyRate = maxOf(1.5, countryState.inflationPct * 0.85 + 1.1)
    val ratingSpreadPct = ratingIdx * 0.28
    val deficitYieldPremium = (deficitRatioPct.coerceAtLeast(0.0) * 0.12)
    val bondYield = roundTwoDecimals((basePolicyRate + ratingSpreadPct + deficitYieldPremium).coerceIn(1.5, 18.0))
    val avgInterestRate = roundTwoDecimals((bondYield * 0.92).coerceIn(1.2, 16.5))

    return SovereignCreditEvaluation(
      creditRating = rating,
      bondYieldPct = bondYield,
      annualInterestRatePct = avgInterestRate,
    )
  }

  private fun computeBaselineServiceSpend(
    allocatedAmount: Long,
    macroCycle: MacroCycle,
    serviceIndex: Int,
  ): Long {
    if (allocatedAmount <= 0L) return 0L
    val cycleRatio = when (macroCycle) {
      MacroCycle.EXPANSION -> 0.94
      MacroCycle.STEADY -> 0.95
      MacroCycle.SLOWDOWN -> 0.97
      MacroCycle.RECESSION -> 0.985
    }
    val qualityAdjustment = ((serviceIndex - 70) * 0.0005).coerceIn(-0.02, 0.02)
    return (allocatedAmount * (cycleRatio + qualityAdjustment).coerceIn(0.85, 0.995)).roundToLong()
  }

  private fun inferAppropriationDepartment(purpose: String): BudgetDepartment {
    val lower = purpose.lowercase()
    return when {
      "health" in lower || "hospital" in lower || "medical" in lower -> BudgetDepartment.HEALTHCARE
      "educat" in lower || "school" in lower || "universit" in lower -> BudgetDepartment.EDUCATION
      "infra" in lower || "rail" in lower || "road" in lower || "port" in lower || "grid" in lower ->
        BudgetDepartment.INFRASTRUCTURE
      "payroll" in lower || "salary" in lower || "wage" in lower -> BudgetDepartment.PUBLIC_PAYROLL
      "pension" in lower || "retire" in lower -> BudgetDepartment.PENSIONS
      "subsid" in lower -> BudgetDepartment.SUBSIDIES
      "grant" in lower -> BudgetDepartment.GRANTS
      "soe" in lower || "enterprise" in lower || "bailout" in lower -> BudgetDepartment.SOE_SUPPORT
      "debt" in lower || "interest" in lower -> BudgetDepartment.DEBT_SERVICE
      "defense" in lower || "defence" in lower || "justice" in lower || "police" in lower || "admin" in lower ->
        BudgetDepartment.DEFENSE_ADMIN
      else -> BudgetDepartment.PUBLIC_INVESTMENTS
    }
  }

  private fun creditIndex(rating: String): Int =
    RATING_LADDER.indexOf(rating).let { if (it >= 0) it else 8 }

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  companion object {
    private const val MAX_SINGLE_DEBT_ISSUANCE = 1_000_000_000_000_000L

    private val RATING_LADDER = listOf(
      "AAA", "AA+", "AA", "AA-",
      "A+", "A", "A-",
      "BBB+", "BBB", "BBB-",
      "BB+", "BB", "BB-",
      "B+", "B", "B-",
      "CCC",
    )
  }
}
