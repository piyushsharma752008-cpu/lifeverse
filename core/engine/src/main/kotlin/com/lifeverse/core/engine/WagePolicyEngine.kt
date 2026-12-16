package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin statutory minimum wage regulation, private-sector compliance enforcement,
 * employer compensation discretion, and labor-market macroeconomic impact engine.
 *
 * Distinct from public-sector pay bands (`SalaryStructure`), governments regulate private
 * labor markets via statutory floors, overtime multipliers, maximum hours, paid leave, and
 * mandatory employer/pension contributions rather than dictating exact private salaries.
 */
class WagePolicyEngine(
  private val catalog: PoliticalEconomyCatalog = DefaultPoliticalEconomyCatalog(),
) {

  /**
   * Aggregate macroeconomic transmission metrics derived from active minimum-wage policies,
   * employer statutory burdens, private business compensation, macro cycle, and inflation.
   */
  data class WageMacroEffects(
    val avgMinimumAnnualWage: Long,
    val avgEmployerBurdenPct: Double,
    val householdIncomeBoostPct: Double,
    val businessCostPressurePct: Double,
    val employmentElasticityDeltaPct: Double,
    val productivityGainPct: Double,
    val consumptionBoostPct: Double,
  )

  /**
   * Seeds country-localized [MinimumWagePolicy] baselines for the active country if none
   * currently exist in [GameSnapshot.minimumWagePolicies].
   */
  fun ensureSeeded(snapshot: GameSnapshot): GameSnapshot {
    val activeCountryId = snapshot.countryConfig.id
    if (snapshot.minimumWagePolicies.any { it.countryId == activeCountryId }) {
      return snapshot
    }
    val seeded = catalog.seedMinimumWagePolicies(snapshot.countryConfig, snapshot.world.currentDate.year)
    val existingIds = snapshot.minimumWagePolicies.mapTo(mutableSetOf()) { it.id }
    val additions = seeded.filter { it.id !in existingIds }
    if (additions.isEmpty()) return snapshot
    return snapshot.copy(minimumWagePolicies = snapshot.minimumWagePolicies + additions)
  }

  /**
   * Resolves the statutory [MinimumWagePolicy] governing [business] in precedence order:
   * 1. Sector-specific policy (preferring matching region first, then nationwide sector floor),
   * 2. Regional policy matching the business's city/region,
   * 3. National baseline policy (`regionId == null && sector == null`).
   */
  fun applicableMinimumWageForBusiness(
    snapshot: GameSnapshot,
    business: BusinessRecord,
  ): MinimumWagePolicy? {
    val countryPolicies = snapshot.minimumWagePolicies.filter { it.countryId == business.countryId }
    if (countryPolicies.isEmpty()) return null

    val businessRegionId = resolveBusinessRegionId(snapshot.countryConfig, business)

    val matchingPolicies = buildList {
      if (businessRegionId != null) {
        addAll(countryPolicies.filter { matchesSector(it.sector, business.sector) && it.regionId == businessRegionId })
      }
      addAll(countryPolicies.filter { matchesSector(it.sector, business.sector) && it.regionId == null })
      if (businessRegionId != null) {
        addAll(countryPolicies.filter { it.sector.isNullOrBlank() && it.regionId == businessRegionId })
      }
      addAll(countryPolicies.filter { it.sector.isNullOrBlank() && it.regionId == null })
    }

    // More protective statutory floor prevails across national, regional, and sector mandates.
    return matchingPolicies.maxWithOrNull(
      compareBy<MinimumWagePolicy> { it.minimumAnnualWage }
        .thenBy { it.effectiveYear }
        .thenBy { specificityScore(it) }
    )
  }

  /**
   * Enacts a new [MinimumWagePolicy] or updates an existing statutory wage floor and labor standard.
   *
   * Requires an active government office (`LOCAL`/`REGIONAL` for regional policies; `NATIONAL_*` or
   * `HEAD_OF_STATE` for national or sector-wide policies) and validates statutory bounds.
   * Enforces compliance upward ONLY for private businesses currently below the new statutory floor.
   */
  fun enactOrUpdateMinimumWage(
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
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val workingSnapshot = ensureSeeded(snapshot)
    val country = workingSnapshot.countryConfig
    val date = workingSnapshot.world.currentDate

    val cleanPolicyId = policyId?.trim()?.takeIf { it.isNotEmpty() }
    val requestedRegionId = regionId?.trim()?.takeIf { it.isNotEmpty() }
    val requestedSector = normalizeSectorCode(sector)

    val existingPolicy = if (cleanPolicyId != null) {
      workingSnapshot.minimumWagePolicies.firstOrNull {
        it.id == cleanPolicyId && it.countryId == country.id
      }
    } else {
      workingSnapshot.minimumWagePolicies.firstOrNull { existing ->
        existing.countryId == country.id &&
          existing.regionId == requestedRegionId &&
          sectorsEqual(existing.sector, requestedSector)
      }
    }

    val effectiveRegionId = requestedRegionId ?: existingPolicy?.regionId
    val effectiveSector = requestedSector ?: existingPolicy?.sector?.let { normalizeSectorCode(it) }

    if (effectiveRegionId != null && country.regions.none { it.id == effectiveRegionId }) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Region '$effectiveRegionId' does not exist in ${country.name}.",
        success = false,
      )
    }

    // Validate political office authorization
    val office = resolveActiveOffice(workingSnapshot)
      ?: return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "You must hold an active government office to enact or update statutory wage regulations. " +
          "Private-sector wages are otherwise set by employers at or above the statutory floor.",
        success = false,
      )

    val isRegionalOnlyPolicy = effectiveRegionId != null && effectiveSector == null
    val requiredRank = if (isRegionalOnlyPolicy) {
      PoliticalLevel.LOCAL.tierRank
    } else {
      PoliticalLevel.NATIONAL_LEGISLATURE.tierRank
    }
    if (office.level.tierRank < requiredRank) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${office.title} (${office.level.label}) only holds regional wage-regulation authority; " +
          "national or sector-wide minimum wage policies require a national office.",
        success = false,
      )
    }

    // Validate statutory bounds
    val limitError = validateStatutoryLimits(
      newMonthlyWage = newMonthlyWage,
      overtimeMultiplier = overtimeMultiplier,
      maxWeeklyHours = maxWeeklyHours,
      employerContributionPct = employerContributionPct,
      mandatoryPensionPct = mandatoryPensionPct,
      paidLeaveDays = paidLeaveDays,
    )
    if (limitError != null) {
      return EngineActionResult(snapshot, null, limitError, success = false)
    }

    val newAnnualWage = newMonthlyWage * 12L
    val governanceRule = catalog.getGovernanceRule(country.id)
    val reviewInterval = governanceRule.payReviewCycleYears.coerceIn(1, 5)
    val resolvedId = existingPolicy?.id ?: cleanPolicyId ?: buildPolicyId(country.id, effectiveRegionId, effectiveSector)
    val resolvedLabel = existingPolicy?.label ?: buildPolicyLabel(country, effectiveRegionId, effectiveSector)

    val updatedPolicy = MinimumWagePolicy(
      id = resolvedId,
      countryId = country.id,
      regionId = effectiveRegionId,
      sector = effectiveSector,
      label = resolvedLabel,
      minimumMonthlyWage = newMonthlyWage,
      minimumAnnualWage = newAnnualWage,
      overtimeMultiplier = roundTwoDecimals(overtimeMultiplier),
      maxWeeklyHours = maxWeeklyHours,
      employerContributionPct = roundTwoDecimals(employerContributionPct),
      mandatoryPensionPct = roundTwoDecimals(mandatoryPensionPct),
      paidLeaveDays = paidLeaveDays,
      effectiveYear = date.year,
      nextReviewYear = date.year + reviewInterval,
    )

    val updatedPolicies = if (existingPolicy != null) {
      workingSnapshot.minimumWagePolicies.map { if (it.id == existingPolicy.id) updatedPolicy else it }
    } else {
      workingSnapshot.minimumWagePolicies + updatedPolicy
    }

    val policySnapshot = workingSnapshot.copy(minimumWagePolicies = updatedPolicies)

    // Private-sector compliance enforcement: adjust upward ONLY for private active firms below floor
    var adjustedBusinessesCount = 0
    var complianceAnnualPayrollLift = 0L
    val updatedBusinesses = policySnapshot.businesses.map { biz ->
      if (!isPrivateRegulatedBusiness(biz) || biz.countryId != country.id) {
        biz
      } else {
        val governingPolicy = applicableMinimumWageForBusiness(policySnapshot, biz)
        if (governingPolicy != null && biz.wagePerEmployeeAnnual < governingPolicy.minimumAnnualWage) {
          val previousWage = biz.wagePerEmployeeAnnual.coerceAtLeast(0L)
          val liftPerEmployee = (governingPolicy.minimumAnnualWage - previousWage).coerceAtLeast(0L)
          complianceAnnualPayrollLift += liftPerEmployee * biz.employeesCount.coerceAtLeast(1)
          adjustedBusinessesCount++
          biz.copy(wagePerEmployeeAnnual = governingPolicy.minimumAnnualWage)
        } else {
          biz
        }
      }
    }

    val beforeEffects = evaluateWageMacroEffects(workingSnapshot)
    val afterBusinessesSnapshot = policySnapshot.copy(businesses = updatedBusinesses)
    val afterEffects = evaluateWageMacroEffects(afterBusinessesSnapshot)

    val previousFloor = existingPolicy?.minimumAnnualWage
      ?: catalog.seedMinimumWagePolicies(country, date.year)
        .firstOrNull { it.regionId == effectiveRegionId && sectorsEqual(it.sector, effectiveSector) }
        ?.minimumAnnualWage
      ?: newAnnualWage
    val wageChangePct = if (previousFloor > 0L) {
      ((newAnnualWage - previousFloor).toDouble() / previousFloor.toDouble()) * 100.0
    } else {
      0.0
    }

    val approvalDelta = computePolicyApprovalImpact(
      wageChangePct = wageChangePct,
      macroCycle = workingSnapshot.countryState.macroCycle,
    )
    val taxBaseDeltaPct = estimateTaxBaseDeltaPct(afterEffects) - estimateTaxBaseDeltaPct(beforeEffects)
    val directComplianceTaxGain = (complianceAnnualPayrollLift * ((employerContributionPct + 12.0) / 100.0)).roundToLong()
    val macroTaxShift = (taxBaseDeltaPct * 500_000.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val fiscalImpact = directComplianceTaxGain + macroTaxShift

    val seqNo = workingSnapshot.world.nextSequenceNo
    val actionVerb = if (existingPolicy != null) "Updated" else "Enacted"
    val complianceNote = if (adjustedBusinessesCount > 0) {
      " Enforced upward compliance across $adjustedBusinessesCount private firm(s) paying below the new floor."
    } else {
      " Existing private businesses already meet or exceed the statutory floor."
    }

    val eventDescription = "$actionVerb statutory '$resolvedLabel' at ${country.currency.formatExact(newMonthlyWage)}/mo " +
      "(${country.currency.formatExact(newAnnualWage)}/yr), ${roundTwoDecimals(overtimeMultiplier)}x overtime, " +
      "$maxWeeklyHours hrs/wk max, $paidLeaveDays paid leave days, and " +
      "${roundTwoDecimals(employerContributionPct + mandatoryPensionPct)}% combined employer/pension contributions. " +
      "Private firms remain free to pay above the floor; public-sector pay stays governed by civil-service schedules." +
      complianceNote

    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = "$actionVerb Wage Regulation: $resolvedLabel",
      description = eventDescription,
      deltaSummary = "Floor ${country.currency.format(newAnnualWage)}/yr • " +
        "${adjustedBusinessesCount} private firm(s) adjusted",
      isMajor = true,
      isPolitical = true,
    )

    val nextHistoryId = (workingSnapshot.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val historyEntry = EconomicPolicyHistoryEntry(
      id = nextHistoryId,
      countryId = country.id,
      year = date.year,
      policyArea = "Wage & Labour Policy",
      title = "$actionVerb $resolvedLabel",
      actorName = player.fullName,
      actorOfficeTitle = office.title,
      summary = eventDescription,
      fiscalImpact = fiscalImpact,
      approvalImpact = approvalDelta,
      outcomeStatus = "ENACTED",
    )

    val updatedCountryState = workingSnapshot.countryState.copy(
      governmentApproval = (workingSnapshot.countryState.governmentApproval + approvalDelta).coerceIn(0, 100),
    )
    val updatedAllCountries = workingSnapshot.allCountriesState.map { state ->
      if (state.countryId == updatedCountryState.countryId) updatedCountryState else state
    }

    val finalSnapshot = afterBusinessesSnapshot.copy(
      world = workingSnapshot.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = updatedAllCountries,
      politicalProfile = workingSnapshot.politicalProfile.copy(
        publicTrust = (workingSnapshot.politicalProfile.publicTrust + approvalDelta).coerceIn(0, 100),
      ),
      recentEvents = (workingSnapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = workingSnapshot.totalEventCount + 1,
      economicPolicyHistory = workingSnapshot.economicPolicyHistory + historyEntry,
    )

    return EngineActionResult(
      snapshot = finalSnapshot,
      loggedEvent = event,
      feedbackMessage = "$actionVerb $resolvedLabel (${country.currency.formatExact(newAnnualWage)}/yr).$complianceNote",
      success = true,
    )
  }

  /**
   * Allows a player-owned private [BusinessRecord] to set its own annual employee compensation
   * (`wagePerEmployeeAnnual`), rejecting wages below the applicable [MinimumWagePolicy.minimumAnnualWage].
   *
   * Paying meaningfully above the statutory floor boosts [BusinessRecord.reputation] and workforce
   * productivity, whereas trimming compensation down toward the floor saves payroll at slight
   * reputation cost.
   */
  fun setPrivateBusinessWage(
    snapshot: GameSnapshot,
    businessId: Long,
    newAnnualWagePerEmployee: Long,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (newAnnualWagePerEmployee <= 0L) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Annual wage per employee must be positive.",
        success = false,
      )
    }

    val workingSnapshot = ensureSeeded(snapshot)
    val business = workingSnapshot.businesses.firstOrNull { it.id == businessId }
      ?: return EngineActionResult(snapshot, null, "Business #$businessId not found.", success = false)

    if (business.ownerCharId != player.id || business.ownershipPct <= 0.0) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Only an active owner of ${business.name} can set its employee compensation.",
        success = false,
      )
    }
    if (business.status != BusinessEngine.STATUS_ACTIVE) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${business.name} is not currently active (status: ${business.status}).",
        success = false,
      )
    }
    if (business.isPubliclyOwned || business.publicOwnershipPct >= 50.0) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${business.name} is publicly controlled; employee pay follows public-enterprise schedules rather than private employer discretion.",
        success = false,
      )
    }

    val country = workingSnapshot.countryConfig
    val applicablePolicy = applicableMinimumWageForBusiness(workingSnapshot, business)
    if (applicablePolicy != null && newAnnualWagePerEmployee < applicablePolicy.minimumAnnualWage) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Cannot set ${business.name} annual wage to ${country.currency.formatExact(newAnnualWagePerEmployee)}: " +
          "statutory floor under '${applicablePolicy.label}' is ${country.currency.formatExact(applicablePolicy.minimumAnnualWage)}/yr " +
          "(${country.currency.formatExact(applicablePolicy.minimumMonthlyWage)}/mo).",
        success = false,
      )
    }

    val floorWage = applicablePolicy?.minimumAnnualWage ?: newAnnualWagePerEmployee
    val prevWage = business.wagePerEmployeeAnnual
    val repDelta = computeEmployerReputationDelta(
      prevWage = prevWage,
      newWage = newAnnualWagePerEmployee,
      floorWage = floorWage,
    )
    val nextRep = (business.reputation + repDelta).coerceIn(10, 100)
    val updatedBusiness = business.copy(
      wagePerEmployeeAnnual = newAnnualWagePerEmployee,
      reputation = nextRep,
    )

    val premiumPct = if (floorWage > 0L) {
      roundTwoDecimals(((newAnnualWagePerEmployee - floorWage).toDouble() / floorWage.toDouble()) * 100.0)
    } else {
      0.0
    }
    val payrollDeltaAnnual = if (prevWage > 0L) {
      (newAnnualWagePerEmployee - prevWage) * business.employeesCount.coerceAtLeast(1)
    } else {
      0L
    }

    val moraleNote = when {
      repDelta > 0 -> "Paying ${premiumPct}% above the statutory floor improved employer reputation (+$repDelta) and workforce morale/productivity."
      repDelta < 0 -> "Trimming compensation toward the statutory floor saved ${country.currency.format(-payrollDeltaAnnual)}/yr in payroll at slight reputation cost ($repDelta)."
      premiumPct > 0.0 -> "Compensation stands ${premiumPct}% above the statutory floor."
      else -> "Compensation aligns with the statutory minimum floor."
    }

    val date = workingSnapshot.world.currentDate
    val seqNo = workingSnapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "${business.name}: Employee Wage Updated",
      description = "Set annual wage per employee at ${business.name} to ${country.currency.formatExact(newAnnualWagePerEmployee)}/yr. $moraleNote",
      deltaSummary = buildString {
        append("Wage ${country.currency.format(newAnnualWagePerEmployee)}/yr")
        if (repDelta != 0) {
          append(if (repDelta > 0) " • Biz Rep +$repDelta" else " • Biz Rep $repDelta")
        }
      },
      isMajor = kotlin.math.abs(repDelta) >= 3,
    )

    val updatedSnapshot = workingSnapshot.copy(
      world = workingSnapshot.world.copy(nextSequenceNo = seqNo + 1L),
      businesses = workingSnapshot.businesses.map { if (it.id == businessId) updatedBusiness else it },
      recentEvents = (workingSnapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = workingSnapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Updated ${business.name} annual pay to ${country.currency.formatExact(newAnnualWagePerEmployee)}/yr. $moraleNote",
      success = true,
    )
  }

  /**
   * Evaluates macroeconomic transmission from active national/regional/sector minimum wage
   * policies, mandatory employer/pension burdens, private [BusinessRecord] pay levels, and
   * the active country's [MacroCycle] and inflation rate.
   */
  fun evaluateWageMacroEffects(snapshot: GameSnapshot): WageMacroEffects {
    val workingSnapshot = ensureSeeded(snapshot)
    val country = workingSnapshot.countryConfig
    val countryState = workingSnapshot.countryState
    val policies = workingSnapshot.minimumWagePolicies.filter { it.countryId == country.id }
    val baselinePolicies = catalog.seedMinimumWagePolicies(country, workingSnapshot.world.currentDate.year)

    if (policies.isEmpty()) {
      return WageMacroEffects(
        avgMinimumAnnualWage = 0L,
        avgEmployerBurdenPct = 0.0,
        householdIncomeBoostPct = 0.0,
        businessCostPressurePct = 0.0,
        employmentElasticityDeltaPct = 0.0,
        productivityGainPct = 0.0,
        consumptionBoostPct = 0.0,
      )
    }

    val avgMinAnnualWage = policies.map { it.minimumAnnualWage.toDouble() }.average().roundToLong()
    val avgBurdenPct = policies.map { policyBurdenPct(it) }.average()
    val avgMaxWeeklyHours = policies.map { it.maxWeeklyHours.toDouble() }.average()
    val avgPaidLeaveDays = policies.map { it.paidLeaveDays.toDouble() }.average()

    val (wageDeltaPct, burdenDeltaPct) = computeMatchedPolicyDeltas(
      policies = policies,
      baselinePolicies = baselinePolicies,
      fallbackWage = avgMinAnnualWage.toDouble(),
      fallbackBurden = avgBurdenPct,
    )

    // Employee-weighted private business wage premium relative to statutory floor
    val privateWagePremiumPct = computeWeightedPrivateWagePremiumPct(workingSnapshot, policies, avgMinAnnualWage)

    // Employment elasticity: modest hikes boost demand/efficiency; excessive hikes in RECESSION slow hiring
    val effectiveHikePct = wageDeltaPct + (burdenDeltaPct * 0.8)
    val efficiencyDemandGain = when {
      effectiveHikePct <= 0.0 -> effectiveHikePct * 0.05
      effectiveHikePct <= 20.0 -> (effectiveHikePct / 20.0) * 1.6
      effectiveHikePct <= 35.0 -> ((35.0 - effectiveHikePct) / 15.0) * 1.6
      else -> 0.0
    }
    val excessCostPct = (effectiveHikePct - 18.0).coerceAtLeast(0.0)
    val costDisplacementSlope = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 0.06
      MacroCycle.STEADY -> 0.11
      MacroCycle.SLOWDOWN -> 0.20
      MacroCycle.RECESSION -> 0.32
    }
    val recessionHikePenalty = if (countryState.macroCycle == MacroCycle.RECESSION && effectiveHikePct > 5.0) {
      (effectiveHikePct - 5.0) * 0.12
    } else {
      0.0
    }
    val inflationSqueezePenalty = if (countryState.inflationPct > 6.5 && effectiveHikePct > 15.0) {
      (countryState.inflationPct - 6.5) * 0.15
    } else {
      0.0
    }
    val macroHiringTailwind = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 0.5
      MacroCycle.STEADY -> 0.1
      MacroCycle.SLOWDOWN -> -0.4
      MacroCycle.RECESSION -> -0.9
    }
    val employmentElasticityDeltaPct = (
      macroHiringTailwind +
        efficiencyDemandGain +
        (privateWagePremiumPct * 0.03) -
        (excessCostPct * costDisplacementSlope) -
        recessionHikePenalty -
        inflationSqueezePenalty
      ).coerceIn(-15.0, 5.0)

    // Household real income boost
    val nominalIncomeLift = (wageDeltaPct * 0.42) + (privateWagePremiumPct * 0.30)
    val inflationErosion = (countryState.inflationPct - country.baseInflationPct).coerceAtLeast(0.0) * 0.35
    val cycleIncomeMultiplier = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 1.15
      MacroCycle.STEADY -> 1.0
      MacroCycle.SLOWDOWN -> 0.85
      MacroCycle.RECESSION -> 0.70
    }
    val jobLossIncomeDrag = employmentElasticityDeltaPct.coerceAtMost(0.0) * 0.35
    val householdIncomeBoostPct = (
      (nominalIncomeLift * cycleIncomeMultiplier) - inflationErosion + jobLossIncomeDrag
      ).coerceIn(-12.0, 25.0)

    // Business labor cost pressure
    val cycleCostMultiplier = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 0.85
      MacroCycle.STEADY -> 1.0
      MacroCycle.SLOWDOWN -> 1.20
      MacroCycle.RECESSION -> 1.40
    }
    val businessCostPressurePct = (
      (
        (avgBurdenPct * 0.22) +
          (wageDeltaPct * 0.55) +
          (burdenDeltaPct * 0.65) +
          (privateWagePremiumPct * 0.20) +
          (countryState.inflationPct * 0.20)
        ) * cycleCostMultiplier
      ).coerceIn(-15.0, 60.0)

    // Productivity gain (morale, lower turnover, healthy hours/leave, diminishing returns past +25%)
    val wageMoraleGain = when {
      wageDeltaPct <= 0.0 -> wageDeltaPct * 0.10
      wageDeltaPct <= 25.0 -> wageDeltaPct * 0.18
      else -> (25.0 * 0.18) + ((wageDeltaPct - 25.0) * 0.04)
    }
    val hoursBalanceBonus = ((44.0 - avgMaxWeeklyHours) * 0.15).coerceIn(-1.5, 2.0)
    val leaveRetentionBonus = ((avgPaidLeaveDays - 15.0) * 0.08).coerceIn(-0.8, 1.8)
    val productivityGainPct = (
      wageMoraleGain +
        (privateWagePremiumPct * 0.14) +
        hoursBalanceBonus +
        leaveRetentionBonus +
        (employmentElasticityDeltaPct.coerceAtMost(0.0) * 0.15)
      ).coerceIn(-5.0, 14.0)

    // Aggregate consumption boost from higher worker MPC + employment feedback
    val consumptionBoostPct = (
      (householdIncomeBoostPct * 0.72) +
        (employmentElasticityDeltaPct * 0.35)
      ).coerceIn(-10.0, 20.0)

    return WageMacroEffects(
      avgMinimumAnnualWage = avgMinAnnualWage,
      avgEmployerBurdenPct = roundTwoDecimals(avgBurdenPct),
      householdIncomeBoostPct = roundTwoDecimals(householdIncomeBoostPct),
      businessCostPressurePct = roundTwoDecimals(businessCostPressurePct),
      employmentElasticityDeltaPct = roundTwoDecimals(employmentElasticityDeltaPct),
      productivityGainPct = roundTwoDecimals(productivityGainPct),
      consumptionBoostPct = roundTwoDecimals(consumptionBoostPct),
    )
  }

  /**
   * Estimates net annual tax-base percentage shift (income tax, payroll contributions, and
   * consumption VAT/sales tax) implied by [effects].
   */
  fun estimateTaxBaseDeltaPct(effects: WageMacroEffects): Double =
    roundTwoDecimals(
      (
        (effects.householdIncomeBoostPct * 0.45) +
          (effects.consumptionBoostPct * 0.35) +
          (effects.avgEmployerBurdenPct * 0.15) +
          (effects.employmentElasticityDeltaPct * 0.40)
        ).coerceIn(-12.0, 18.0)
    )

  // ── Internal Helpers ──────────────────────────────────────────────────────

  private fun validateStatutoryLimits(
    newMonthlyWage: Long,
    overtimeMultiplier: Double,
    maxWeeklyHours: Int,
    employerContributionPct: Double,
    mandatoryPensionPct: Double,
    paidLeaveDays: Int,
  ): String? = when {
    newMonthlyWage <= 0L ->
      "Statutory minimum monthly wage must be greater than zero."
    newMonthlyWage > Long.MAX_VALUE / 12L ->
      "Statutory minimum monthly wage exceeds supported range."
    !overtimeMultiplier.isFinite() || overtimeMultiplier !in OVERTIME_MULTIPLIER_RANGE ->
      "Overtime multiplier must be between ${OVERTIME_MULTIPLIER_RANGE.start}x and ${OVERTIME_MULTIPLIER_RANGE.endInclusive}x."
    maxWeeklyHours !in WEEKLY_HOURS_RANGE ->
      "Maximum weekly hours must be between ${WEEKLY_HOURS_RANGE.first} and ${WEEKLY_HOURS_RANGE.last} hours."
    !employerContributionPct.isFinite() || employerContributionPct !in EMPLOYER_CONTRIBUTION_RANGE ->
      "Employer statutory contribution must be between ${EMPLOYER_CONTRIBUTION_RANGE.start}% and ${EMPLOYER_CONTRIBUTION_RANGE.endInclusive}%."
    !mandatoryPensionPct.isFinite() || mandatoryPensionPct !in MANDATORY_PENSION_RANGE ->
      "Mandatory pension contribution must be between ${MANDATORY_PENSION_RANGE.start}% and ${MANDATORY_PENSION_RANGE.endInclusive}%."
    paidLeaveDays !in PAID_LEAVE_DAYS_RANGE ->
      "Statutory paid leave days must be between ${PAID_LEAVE_DAYS_RANGE.first} and ${PAID_LEAVE_DAYS_RANGE.last} days."
    else -> null
  }

  private fun resolveActiveOffice(snapshot: GameSnapshot): PoliticalOfficeConfig? {
    val country = snapshot.countryConfig
    val profile = snapshot.politicalProfile
    val officeId = profile.currentOfficeId
    if (officeId != null) {
      country.politicalOffices.firstOrNull { it.id == officeId }?.let { return it }
    }
    val holder = snapshot.officeHolders.firstOrNull {
      it.countryId == country.id && it.holderCharId == snapshot.player.id
    }
    if (holder != null) {
      country.politicalOffices.firstOrNull { it.id == holder.officeTypeId }?.let { return it }
    }
    val fallbackTitle = profile.currentOfficeTitle ?: holder?.officeTitle
    val fallbackId = officeId ?: holder?.officeTypeId
    val inferredLevel = inferOfficeLevel(fallbackId, fallbackTitle) ?: return null
    return PoliticalOfficeConfig(
      id = fallbackId ?: "custom_office",
      title = fallbackTitle ?: inferredLevel.label,
      level = inferredLevel,
      minAge = 18,
      termYears = country.electionCycleYears,
      annualSalary = 0L,
      requiresElection = true,
      requiresLegislatureSeat = false,
      description = inferredLevel.label,
    )
  }

  private fun inferOfficeLevel(officeId: String?, officeTitle: String?): PoliticalLevel? {
    val raw = listOfNotNull(officeId, officeTitle).joinToString(" ").uppercase()
    if (raw.isBlank()) return null
    val tokens = raw.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }.toSet()
    return when {
      "PRESIDENT" in tokens || ("PRIME" in tokens && "MINISTER" in tokens) ->
        PoliticalLevel.HEAD_OF_STATE
      "GOVERNOR" in tokens || ("CHIEF" in tokens && "MINISTER" in tokens) ||
        "PREMIER" in tokens || "MLA" in tokens || "STATE" in tokens || "REGIONAL" in tokens ->
        PoliticalLevel.REGIONAL
      "CABINET" in tokens || "MINISTER" in tokens || "SECRETARY" in tokens || "CHANCELLOR" in tokens ->
        PoliticalLevel.NATIONAL_EXECUTIVE
      "MP" in tokens || "SENATOR" in tokens || "CONGRESS" in tokens || "CONGRESSMAN" in tokens ||
        "CONGRESSWOMAN" in tokens || "PARLIAMENT" in tokens || "NATIONAL" in tokens ->
        PoliticalLevel.NATIONAL_LEGISLATURE
      "MAYOR" in tokens || "COUNCILLOR" in tokens || "COUNCILOR" in tokens ||
        "MUNICIPAL" in tokens || "LOCAL" in tokens ->
        PoliticalLevel.LOCAL
      else -> null
    }
  }

  private fun resolveBusinessRegionId(country: CountryConfig, business: BusinessRecord): String? {
    if (business.countryId != country.id) return null
    return country.allCities().firstOrNull { it.id == business.cityId }?.regionId
      ?: country.regions.firstOrNull { it.id == business.cityId }?.id
  }

  private fun isPrivateRegulatedBusiness(business: BusinessRecord): Boolean =
    business.status == BusinessEngine.STATUS_ACTIVE &&
      !business.isPubliclyOwned &&
      business.publicOwnershipPct < 50.0

  private fun normalizeSectorCode(sector: String?): String? {
    val cleaned = sector?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val matched = BusinessSector.entries.firstOrNull {
      it.name.equals(cleaned, ignoreCase = true) || it.label.equals(cleaned, ignoreCase = true)
    }
    return matched?.name ?: cleaned.uppercase()
  }

  private fun matchesSector(policySector: String?, businessSector: BusinessSector): Boolean {
    val cleaned = policySector?.trim()?.takeIf { it.isNotEmpty() } ?: return false
    return cleaned.equals(businessSector.name, ignoreCase = true) ||
      cleaned.equals(businessSector.label, ignoreCase = true)
  }

  private fun sectorsEqual(a: String?, b: String?): Boolean {
    val normA = normalizeSectorCode(a)
    val normB = normalizeSectorCode(b)
    return normA == normB
  }

  private fun buildPolicyId(countryId: String, regionId: String?, sector: String?): String = when {
    regionId != null && sector != null -> "${countryId}_WAGE_${regionId}_${sector}"
    sector != null -> "${countryId}_WAGE_${sector}"
    regionId != null -> "${countryId}_WAGE_${regionId}"
    else -> "${countryId}_WAGE_NATIONAL"
  }

  private fun buildPolicyLabel(country: CountryConfig, regionId: String?, sector: String?): String {
    val regionName = regionId?.let { id -> country.regions.firstOrNull { it.id == id }?.name ?: id }
    val sectorLabel = sector?.let { code ->
      BusinessSector.entries.firstOrNull { it.name.equals(code, ignoreCase = true) }?.label ?: code
    }
    return when {
      regionName != null && sectorLabel != null -> "$regionName $sectorLabel Wage Floor"
      sectorLabel != null -> "$sectorLabel Sector Wage Floor"
      regionName != null -> "$regionName Regional Living Wage"
      else -> "National Baseline Minimum Wage"
    }
  }

  private fun computeEmployerReputationDelta(
    prevWage: Long,
    newWage: Long,
    floorWage: Long,
  ): Int {
    if (prevWage > 0L && newWage < prevWage) {
      val cutPct = ((prevWage - newWage).toDouble() / prevWage.toDouble()) * 100.0
      return -((cutPct / 8.0).roundToInt().coerceIn(1, 5))
    }
    val referenceWage = maxOf(prevWage, floorWage).coerceAtLeast(1L)
    if (newWage < (referenceWage * 1.05).roundToLong()) {
      return 0
    }
    val premiumOverFloorPct = if (floorWage > 0L) {
      ((newWage - floorWage).toDouble() / floorWage.toDouble()) * 100.0
    } else {
      0.0
    }
    return when {
      premiumOverFloorPct >= 60.0 -> 4
      premiumOverFloorPct >= 30.0 -> 3
      premiumOverFloorPct >= 15.0 -> 2
      premiumOverFloorPct >= 5.0 -> 1
      else -> 0
    }
  }

  private fun computePolicyApprovalImpact(
    wageChangePct: Double,
    macroCycle: MacroCycle,
  ): Int = when {
    wageChangePct in 3.0..25.0 && macroCycle != MacroCycle.RECESSION -> 2
    wageChangePct > 0.0 && wageChangePct <= 35.0 -> 1
    wageChangePct > 45.0 && macroCycle == MacroCycle.RECESSION -> -2
    wageChangePct < -5.0 -> -2
    else -> 0
  }

  private fun computeMatchedPolicyDeltas(
    policies: List<MinimumWagePolicy>,
    baselinePolicies: List<MinimumWagePolicy>,
    fallbackWage: Double,
    fallbackBurden: Double,
  ): Pair<Double, Double> {
    if (policies.isEmpty() || baselinePolicies.isEmpty()) return 0.0 to 0.0
    val baselineAvgWage = baselinePolicies.map { it.minimumAnnualWage.toDouble() }.average().coerceAtLeast(1.0)
    val baselineAvgBurden = baselinePolicies.map { policyBurdenPct(it) }.average()
    val nationalBaseline = baselinePolicies.firstOrNull { it.regionId == null && it.sector.isNullOrBlank() }

    var weightedWageDelta = 0.0
    var weightedBurdenDelta = 0.0
    var totalWeight = 0.0
    for (policy in policies) {
      val matchedBaseline = baselinePolicies.firstOrNull { base ->
        base.id == policy.id ||
          (base.regionId == policy.regionId && sectorsEqual(base.sector, policy.sector))
      } ?: if (policy.regionId == null && policy.sector.isNullOrBlank()) {
        nationalBaseline
      } else {
        null
      }
      val refWage = (
        matchedBaseline?.minimumAnnualWage?.toDouble()
          ?: nationalBaseline?.minimumAnnualWage?.toDouble()
          ?: baselineAvgWage
        ).coerceAtLeast(1.0)
      val refBurden = matchedBaseline?.let { policyBurdenPct(it) } ?: baselineAvgBurden
      val weight = if (policy.regionId == null && policy.sector.isNullOrBlank()) 2.0 else 1.0

      weightedWageDelta += (((policy.minimumAnnualWage.toDouble() - refWage) / refWage) * 100.0) * weight
      weightedBurdenDelta += (policyBurdenPct(policy) - refBurden) * weight
      totalWeight += weight
    }
    return if (totalWeight > 0.0) {
      (weightedWageDelta / totalWeight) to (weightedBurdenDelta / totalWeight)
    } else {
      (((fallbackWage - baselineAvgWage) / baselineAvgWage) * 100.0) to (fallbackBurden - baselineAvgBurden)
    }
  }

  private fun policyBurdenPct(policy: MinimumWagePolicy): Double {
    val extraLeavePct = ((policy.paidLeaveDays - 15).coerceAtLeast(0) / 260.0) * 100.0 * 0.5
    val overtimeAdder = (policy.overtimeMultiplier - 1.5).coerceAtLeast(0.0) * 2.5
    val hoursCompressionAdder = (40 - policy.maxWeeklyHours).coerceAtLeast(0) * 0.35
    return policy.employerContributionPct +
      policy.mandatoryPensionPct +
      extraLeavePct +
      overtimeAdder +
      hoursCompressionAdder
  }

  private fun computeWeightedPrivateWagePremiumPct(
    snapshot: GameSnapshot,
    policies: List<MinimumWagePolicy>,
    fallbackFloor: Long,
  ): Double {
    val activePrivate = snapshot.businesses.filter {
      isPrivateRegulatedBusiness(it) &&
        it.countryId == snapshot.countryConfig.id &&
        it.wagePerEmployeeAnnual > 0L
    }
    if (activePrivate.isEmpty() || policies.isEmpty()) return 0.0

    var weightedSum = 0.0
    var totalHeadcount = 0L
    for (biz in activePrivate) {
      val floor = (applicableMinimumWageForBusiness(snapshot, biz)?.minimumAnnualWage ?: fallbackFloor)
        .coerceAtLeast(1L)
      val headcount = biz.employeesCount.coerceAtLeast(1).toLong()
      val premiumPct = (((biz.wagePerEmployeeAnnual - floor).toDouble() / floor.toDouble()) * 100.0)
        .coerceIn(-20.0, 100.0)
      weightedSum += premiumPct * headcount
      totalHeadcount += headcount
    }
    return if (totalHeadcount > 0L) weightedSum / totalHeadcount.toDouble() else 0.0
  }

  private fun specificityScore(policy: MinimumWagePolicy): Int =
    (if (!policy.sector.isNullOrBlank()) 2 else 0) +
      (if (!policy.regionId.isNullOrBlank()) 1 else 0)

  private fun roundTwoDecimals(value: Double): Double {
    if (!value.isFinite()) return 0.0
    return (value * 100.0).roundToLong() / 100.0
  }

  companion object {
    val OVERTIME_MULTIPLIER_RANGE: ClosedFloatingPointRange<Double> = 1.25..3.0
    val WEEKLY_HOURS_RANGE: IntRange = 30..60
    val EMPLOYER_CONTRIBUTION_RANGE: ClosedFloatingPointRange<Double> = 0.0..30.0
    val MANDATORY_PENSION_RANGE: ClosedFloatingPointRange<Double> = 0.0..25.0
    val PAID_LEAVE_DAYS_RANGE: IntRange = 5..45

    private val POLICY_PRIORITY_COMPARATOR: Comparator<MinimumWagePolicy> =
      compareBy<MinimumWagePolicy> { it.effectiveYear }.thenBy { it.minimumAnnualWage }
  }
}
