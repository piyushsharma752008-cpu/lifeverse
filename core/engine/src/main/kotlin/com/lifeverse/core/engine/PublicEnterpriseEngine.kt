package com.lifeverse.core.engine

import com.lifeverse.core.model.BudgetAllocation
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EnterpriseEmployeeSummary
import com.lifeverse.core.model.EnterpriseFinancialRecord
import com.lifeverse.core.model.EnterpriseOwnershipRecord
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentBudget
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SimDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin state-owned enterprise (SOE) lifecycle and fiscal operations engine:
 * seeds national/municipal public enterprises, enforces office authorization and legislative
 * budget allocations on formation and capex, enforces [MinimumWagePolicy] floors on hiring,
 * models director competence and public-service obligations, and simulates annual P&L,
 * treasury dividends, bounded bailouts, debt accumulation, and restructuring risk.
 */
class PublicEnterpriseEngine(
  private val catalog: PoliticalEconomyCatalog,
) {

  /**
   * Summary of one fiscal year of operations across all active [PublicEnterprise] entities
   * in the player's current country.
   */
  data class EnterpriseAnnualOutcome(
    val updatedSnapshot: GameSnapshot,
    val totalDividendsToTreasury: Long,
    val totalTreasuryBailouts: Long,
    val totalSoePayroll: Long,
    val events: List<LifeEventRecord>,
  )

  private data class SectorProfile(
    val revenueFactor: Double,
    val opCostFactor: Double,
    val tradeSensitivity: Double,
    val baseObligationScore: Int,
    val baseWageUsd: Long,
  )

  private val sectorProfiles: Map<PublicEnterpriseSector, SectorProfile> = mapOf(
    PublicEnterpriseSector.ENERGY to SectorProfile(1.06, 1.00, 0.22, 80, 50_000L),
    PublicEnterpriseSector.MINING to SectorProfile(1.04, 1.02, 0.36, 56, 46_000L),
    PublicEnterpriseSector.STEEL to SectorProfile(1.00, 1.00, 0.34, 64, 44_000L),
    PublicEnterpriseSector.TRANSPORTATION to SectorProfile(0.82, 1.08, 0.24, 88, 40_000L),
    PublicEnterpriseSector.TELECOMMUNICATIONS to SectorProfile(1.06, 0.98, 0.20, 78, 54_000L),
    PublicEnterpriseSector.BANKING to SectorProfile(1.08, 0.94, 0.28, 66, 56_000L),
    PublicEnterpriseSector.INSURANCE to SectorProfile(1.05, 0.95, 0.18, 68, 52_000L),
    PublicEnterpriseSector.HEALTHCARE to SectorProfile(0.90, 1.08, 0.08, 88, 48_000L),
    PublicEnterpriseSector.PHARMACEUTICALS to SectorProfile(1.05, 1.00, 0.30, 72, 54_000L),
    PublicEnterpriseSector.AGRICULTURE to SectorProfile(0.96, 1.00, 0.28, 74, 32_000L),
    PublicEnterpriseSector.FOOD_PROCESSING to SectorProfile(0.98, 0.98, 0.24, 66, 34_000L),
    PublicEnterpriseSector.MANUFACTURING to SectorProfile(1.02, 1.00, 0.36, 58, 42_000L),
    PublicEnterpriseSector.TECHNOLOGY to SectorProfile(1.08, 0.96, 0.38, 55, 60_000L),
    PublicEnterpriseSector.CONSTRUCTION to SectorProfile(0.98, 1.02, 0.12, 65, 40_000L),
    PublicEnterpriseSector.HOUSING to SectorProfile(0.88, 1.04, 0.06, 86, 38_000L),
    PublicEnterpriseSector.WATER to SectorProfile(0.96, 1.00, 0.05, 88, 44_000L),
    PublicEnterpriseSector.LOGISTICS to SectorProfile(0.88, 1.05, 0.32, 82, 42_000L),
  )

  /**
   * Seeds initial [PublicEnterprise], [EnterpriseOwnershipRecord], and [EnterpriseEmployeeSummary]
   * records for `snapshot.countryConfig.id` when absent. Idempotent if already populated.
   */
  fun ensureSeeded(snapshot: GameSnapshot): GameSnapshot {
    val country = snapshot.countryConfig
    val currentYear = snapshot.world.currentDate.year
    val existingForCountry = snapshot.publicEnterprises.filter { it.countryId == country.id }

    val addedEnterprises: List<PublicEnterprise>
    val targetEnterprises: List<PublicEnterprise>
    if (existingForCountry.isEmpty()) {
      val usedIds = snapshot.publicEnterprises.map { it.id }.toMutableSet()
      var nextEntId = (snapshot.publicEnterprises.maxOfOrNull { it.id } ?: 0L) + 1L
      addedEnterprises = catalog.seedPublicEnterprises(country, currentYear).map { raw ->
        val assignedId = if (raw.id > 0L && raw.id !in usedIds) {
          raw.id
        } else {
          while (nextEntId in usedIds) nextEntId++
          nextEntId++
        }
        usedIds.add(assignedId)
        if (assignedId == raw.id) raw else raw.copy(id = assignedId)
      }
      targetEnterprises = addedEnterprises
    } else {
      addedEnterprises = emptyList()
      targetEnterprises = existingForCountry
    }

    var nextOwnershipId = (snapshot.enterpriseOwnerships.maxOfOrNull { it.id } ?: 0L) + 1L
    var nextEmployeeSummaryId = (snapshot.enterpriseEmployees.maxOfOrNull { it.id } ?: 0L) + 1L

    val addedOwnerships = mutableListOf<EnterpriseOwnershipRecord>()
    val addedEmployees = mutableListOf<EnterpriseEmployeeSummary>()

    for (enterprise in targetEnterprises) {
      if (snapshot.enterpriseOwnerships.none { it.enterpriseId == enterprise.id }) {
        val records = buildInitialOwnershipRecords(
          enterprise = enterprise,
          country = country,
          effectiveYear = enterprise.foundedYear,
          nextId = { nextOwnershipId++ },
        )
        addedOwnerships.addAll(records)
      }
      if (snapshot.enterpriseEmployees.none { it.enterpriseId == enterprise.id } && enterprise.workforceCount > 0) {
        val breakdown = buildInitialEmployeeBreakdown(
          enterprise = enterprise,
          nextId = { nextEmployeeSummaryId++ },
        )
        addedEmployees.addAll(breakdown)
      }
    }

    if (addedEnterprises.isEmpty() && addedOwnerships.isEmpty() && addedEmployees.isEmpty()) {
      return snapshot
    }

    return snapshot.copy(
      publicEnterprises = snapshot.publicEnterprises + addedEnterprises,
      enterpriseOwnerships = snapshot.enterpriseOwnerships + addedOwnerships,
      enterpriseEmployees = snapshot.enterpriseEmployees + addedEmployees,
    )
  }

  /**
   * Establishes a new [PublicEnterprise], validating political office authorization and deducting
   * the public equity share from `SOE_SUPPORT` or `PUBLIC_INVESTMENTS` remaining budget.
   */
  fun establishEnterprise(
    snapshot: GameSnapshot,
    name: String,
    sector: PublicEnterpriseSector,
    ownershipStructure: PublicOwnershipStructure,
    initialCapital: Long,
    strategicMandate: String,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val cleanName = name.trim()
    if (cleanName.isBlank()) {
      return EngineActionResult(snapshot, null, "Enterprise name cannot be empty.", success = false)
    }
    if (initialCapital <= 0L) {
      return EngineActionResult(snapshot, null, "Initial capital must be positive.", success = false)
    }

    val country = snapshot.countryConfig
    val duplicate = snapshot.publicEnterprises.any {
      it.countryId == country.id &&
        it.status != STATUS_CLOSED &&
        it.status != STATUS_PRIVATIZED &&
        it.name.equals(cleanName, ignoreCase = true)
    }
    if (duplicate) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "An active enterprise named '$cleanName' already exists in ${country.name}.",
        success = false,
      )
    }

    val officeInfo = resolvePlayerOffice(snapshot)
      ?: return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Must hold a public office to establish a state or municipal enterprise.",
        success = false,
      )

    val requiredLevel = if (ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE) {
      PoliticalLevel.LOCAL
    } else {
      PoliticalLevel.REGIONAL
    }
    if (officeInfo.first.tierRank < requiredLevel.tierRank) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${officeInfo.second} (${officeInfo.first.label}) lacks authority for ${ownershipStructure.label}; requires ${requiredLevel.label} or higher.",
        success = false,
      )
    }

    val govPct = ownershipStructure.defaultGovPct.coerceIn(0.0, 100.0)
    val privatePct = (100.0 - govPct).coerceAtLeast(0.0)
    val govShare = (initialCapital * (govPct / 100.0)).roundToLong().coerceAtLeast(
      if (govPct > 0.0) 1L else 0L
    )

    val budgetDeduction = deductFromSoeOrInvestmentBudget(snapshot, govShare)
    if (!budgetDeduction.success) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetDeduction.errorMessage,
        success = false,
      )
    }

    val date = snapshot.world.currentDate
    val currentYear = date.year
    val profile = sectorProfiles.getValue(sector)
    val playerCity = country.findCity(player.cityId)
    val regionId = if (ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE) {
      playerCity.regionId
    } else {
      null
    }

    val scale = countryScale(country)
    val baselineSectorWage = ((profile.baseWageUsd * scale * 0.65) / 100.0).roundToLong() * 100L
    val minWageFloor = findApplicableMinWage(snapshot, country, regionId, sector, currentYear)?.second ?: 1_200L
    val initialAnnualWage = maxOf(baselineSectorWage, (minWageFloor * 1.15).roundToLong()).coerceAtLeast(1_200L)

    val initialWorkforce = (initialCapital.toDouble() / (initialAnnualWage.toDouble() * 2.5))
      .roundToInt()
      .coerceIn(2, 12_000)

    val baseObligation = (profile.baseObligationScore + when (ownershipStructure) {
      PublicOwnershipStructure.FULL_STATE,
      PublicOwnershipStructure.MUNICIPAL_ENTERPRISE,
      PublicOwnershipStructure.PUBLIC_CORPORATION -> 4
      PublicOwnershipStructure.MAJORITY_STATE -> 0
      PublicOwnershipStructure.JOINT_VENTURE,
      PublicOwnershipStructure.MINORITY_STATE -> -8
    }).coerceIn(20, 98)

    val initialMarketShare = when (ownershipStructure) {
      PublicOwnershipStructure.MUNICIPAL_ENTERPRISE -> 22.0
      PublicOwnershipStructure.FULL_STATE, PublicOwnershipStructure.PUBLIC_CORPORATION -> 20.0
      PublicOwnershipStructure.MAJORITY_STATE -> 16.0
      PublicOwnershipStructure.JOINT_VENTURE -> 14.0
      PublicOwnershipStructure.MINORITY_STATE -> 10.0
    }

    val cleanMandate = strategicMandate.trim().ifBlank {
      "Deliver reliable ${sector.label.lowercase()} capacity and public infrastructure."
    }

    val newId = (snapshot.publicEnterprises.maxOfOrNull { it.id } ?: 0L) + 1L
    val enterprise = PublicEnterprise(
      id = newId,
      countryId = country.id,
      regionId = regionId,
      name = cleanName,
      sector = sector,
      ownershipStructure = ownershipStructure,
      governmentOwnershipPct = govPct,
      privateOwnershipPct = privatePct,
      appointedDirectorName = "Interim Public Board",
      directorCompetence = 58,
      strategicMandate = cleanMandate,
      assets = initialCapital,
      liabilities = 0L,
      debt = 0L,
      cashReserve = (initialCapital * 0.25).roundToLong().coerceAtLeast(1L),
      annualRevenue = 0L,
      annualCosts = 0L,
      annualProfitOrLoss = 0L,
      workforceCount = initialWorkforce,
      wagePerEmployeeAnnual = initialAnnualWage,
      productivityIndex = 96.0,
      productionOutputIndex = 96.0,
      marketSharePct = initialMarketShare,
      publicServiceObligationScore = baseObligation,
      foundedYear = currentYear,
      status = STATUS_ACTIVE,
    )

    var nextOwnershipId = (snapshot.enterpriseOwnerships.maxOfOrNull { it.id } ?: 0L) + 1L
    val newOwnerships = buildInitialOwnershipRecords(
      enterprise = enterprise,
      country = country,
      effectiveYear = currentYear,
      nextId = { nextOwnershipId++ },
    )

    var nextEmpId = (snapshot.enterpriseEmployees.maxOfOrNull { it.id } ?: 0L) + 1L
    val newEmployeeRows = buildInitialEmployeeBreakdown(
      enterprise = enterprise,
      nextId = { nextEmpId++ },
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = buildEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Established $cleanName",
      description = "${officeInfo.second} ${player.fullName} chartered $cleanName (${sector.label}, ${ownershipStructure.label}) with ${country.currency.format(initialCapital)} capital (treasury share ${country.currency.format(govShare)}).",
      deltaSummary = "Treasury ${budgetDeduction.usedDepartmentLabel} -${country.currency.format(govShare)}",
      isMajor = true,
    )

    val policyEntry = buildPolicyEntry(
      snapshot = snapshot,
      title = "Chartered SOE: $cleanName",
      actorOfficeTitle = officeInfo.second,
      summary = "Established $cleanName (${sector.label}, $govPct% public equity) under mandate: $cleanMandate.",
      fiscalImpact = -govShare,
      approvalImpact = 2,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      publicEnterprises = snapshot.publicEnterprises + enterprise,
      enterpriseOwnerships = snapshot.enterpriseOwnerships + newOwnerships,
      enterpriseEmployees = snapshot.enterpriseEmployees + newEmployeeRows,
      budgetAllocations = budgetDeduction.updatedAllocations,
      governmentBudgets = budgetDeduction.updatedBudgets,
      economicPolicyHistory = snapshot.economicPolicyHistory + policyEntry,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Established $cleanName with ${country.currency.format(govShare)} public capital.",
      success = true,
    )
  }

  /**
   * Appoints a new managing director for [enterpriseId] with [competenceScore] (`0..100`),
   * immediately adjusting `productivityIndex` and impacting future revenue & profitability.
   */
  fun appointDirector(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    directorName: String,
    competenceScore: Int,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    val cleanDirector = directorName.trim()
    if (cleanDirector.isBlank()) {
      return EngineActionResult(snapshot, null, "Director name cannot be empty.", success = false)
    }

    val country = snapshot.countryConfig
    val enterprise = findOperationalEnterprise(snapshot, enterpriseId, country.id)
      ?: return EngineActionResult(snapshot, null, "Active public enterprise not found.", success = false)

    val clampedCompetence = competenceScore.coerceIn(0, 100)
    val competenceDelta = clampedCompetence - enterprise.directorCompetence
    val productivityShift = competenceDelta * 0.25
    val nextProductivity = roundOneDecimal((enterprise.productivityIndex + productivityShift).coerceIn(50.0, 185.0))
    val nextOutput = roundOneDecimal((enterprise.productionOutputIndex + competenceDelta * 0.15).coerceIn(45.0, 195.0))

    val updatedEnterprise = enterprise.copy(
      appointedDirectorName = cleanDirector,
      directorCompetence = clampedCompetence,
      productivityIndex = nextProductivity,
      productionOutputIndex = nextOutput,
    )

    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val officeTitle = resolvePlayerOffice(snapshot)?.second ?: "Public Administration"
    val event = buildEvent(
      sequenceNo = seqNo,
      date = date,
      title = "${enterprise.name}: Appointed $cleanDirector",
      description = "Appointed $cleanDirector (competence $clampedCompetence/100) to lead ${enterprise.name}; productivity index shifted to $nextProductivity.",
      deltaSummary = "Competence ${if (competenceDelta >= 0) "+$competenceDelta" else "$competenceDelta"}",
      isMajor = false,
    )

    val policyEntry = buildPolicyEntry(
      snapshot = snapshot,
      title = "Appointed Director for ${enterprise.name}",
      actorOfficeTitle = officeTitle,
      summary = "Appointed $cleanDirector (competence $clampedCompetence/100) as director of ${enterprise.name}.",
      fiscalImpact = 0L,
      approvalImpact = if (clampedCompetence >= 75) 1 else if (clampedCompetence < 45) -1 else 0,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      publicEnterprises = snapshot.publicEnterprises.map { if (it.id == enterpriseId) updatedEnterprise else it },
      economicPolicyHistory = snapshot.economicPolicyHistory + policyEntry,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Appointed $cleanDirector to ${enterprise.name} (competence $clampedCompetence/100).",
      success = true,
    )
  }

  /**
   * Recruits [additionalWorkers] at [annualWagePerEmployee] for [enterpriseId], enforcing the
   * binding [MinimumWagePolicy] floor and updating `workforceCount`, `wagePerEmployeeAnnual`,
   * and [EnterpriseEmployeeSummary] records.
   */
  fun recruitWorkforce(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    additionalWorkers: Int,
    annualWagePerEmployee: Long,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (additionalWorkers <= 0) {
      return EngineActionResult(snapshot, null, "Additional worker count must be positive.", success = false)
    }
    if (annualWagePerEmployee <= 0L) {
      return EngineActionResult(snapshot, null, "Annual wage per employee must be positive.", success = false)
    }

    val country = snapshot.countryConfig
    val date = snapshot.world.currentDate
    val enterprise = findOperationalEnterprise(snapshot, enterpriseId, country.id)
      ?: return EngineActionResult(snapshot, null, "Active public enterprise not found.", success = false)

    val minWageResult = findApplicableMinWage(snapshot, country, enterprise.regionId, enterprise.sector, date.year)
    if (minWageResult != null && annualWagePerEmployee < minWageResult.second) {
      val (policy, floor) = minWageResult
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Offered wage ${country.currency.formatExact(annualWagePerEmployee)} is below statutory minimum wage floor (${country.currency.formatExact(floor)} — ${policy.label}).",
        success = false,
      )
    }

    val newWorkforceCount = enterprise.workforceCount + additionalWorkers
    val newAvgWage = if (enterprise.workforceCount <= 0) {
      annualWagePerEmployee
    } else {
      val existingPayroll = enterprise.workforceCount.toDouble() * enterprise.wagePerEmployeeAnnual.toDouble()
      val addedPayroll = additionalWorkers.toDouble() * annualWagePerEmployee.toDouble()
      ((existingPayroll + addedPayroll) / newWorkforceCount.toDouble()).roundToLong()
    }

    val relativeExpansion = additionalWorkers.toDouble() / maxOf(1, enterprise.workforceCount).toDouble()
    val outputGain = (relativeExpansion * 6.0).coerceIn(0.2, 8.0)
    val nextOutput = roundOneDecimal((enterprise.productionOutputIndex + outputGain).coerceAtMost(195.0))

    val updatedEnterprise = enterprise.copy(
      workforceCount = newWorkforceCount,
      wagePerEmployeeAnnual = newAvgWage,
      productionOutputIndex = nextOutput,
    )

    val updatedEmployeeSummaries = updateEmployeeSummariesAfterRecruitment(
      existingAll = snapshot.enterpriseEmployees,
      enterprise = enterprise,
      additionalWorkers = additionalWorkers,
      newHireWage = annualWagePerEmployee,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val officeTitle = resolvePlayerOffice(snapshot)?.second ?: "Public Administration"
    val event = buildEvent(
      sequenceNo = seqNo,
      date = date,
      title = "${enterprise.name}: Recruited $additionalWorkers Staff",
      description = "Hired $additionalWorkers employees at ${country.currency.format(annualWagePerEmployee)}/yr for ${enterprise.name} (total workforce $newWorkforceCount).",
      deltaSummary = "Workforce +$additionalWorkers",
      isMajor = false,
    )

    val policyEntry = buildPolicyEntry(
      snapshot = snapshot,
      title = "Expanded Workforce at ${enterprise.name}",
      actorOfficeTitle = officeTitle,
      summary = "Recruited $additionalWorkers workers at ${country.currency.format(annualWagePerEmployee)}/yr (headcount now $newWorkforceCount).",
      fiscalImpact = 0L,
      approvalImpact = 1,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      publicEnterprises = snapshot.publicEnterprises.map { if (it.id == enterpriseId) updatedEnterprise else it },
      enterpriseEmployees = updatedEmployeeSummaries,
      economicPolicyHistory = snapshot.economicPolicyHistory + policyEntry,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "${enterprise.name} recruited $additionalWorkers workers (total $newWorkforceCount).",
      success = true,
    )
  }

  /**
   * Invests [amount] from `SOE_SUPPORT` or `PUBLIC_INVESTMENTS` budget allocations into
   * infrastructure and modernization for [enterpriseId], increasing `assets`,
   * `productivityIndex`, and `productionOutputIndex`.
   */
  fun investInEnterpriseInfrastructure(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    amount: Long,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (amount <= 0L) {
      return EngineActionResult(snapshot, null, "Investment amount must be positive.", success = false)
    }

    val country = snapshot.countryConfig
    val enterprise = findOperationalEnterprise(snapshot, enterpriseId, country.id)
      ?: return EngineActionResult(snapshot, null, "Active public enterprise not found.", success = false)

    val budgetDeduction = deductFromSoeOrInvestmentBudget(snapshot, amount)
    if (!budgetDeduction.success) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetDeduction.errorMessage,
        success = false,
      )
    }

    val capitalRatio = (amount.toDouble() / maxOf(1L, enterprise.assets).toDouble()).coerceIn(0.01, 1.0)
    val productivityGain = (capitalRatio * 24.0).coerceIn(0.8, 15.0)
    val outputGain = (capitalRatio * 30.0).coerceIn(1.0, 20.0)
    val marketShareGain = (capitalRatio * 4.0).coerceIn(0.2, 3.0)

    val nextAssets = enterprise.assets + amount
    val nextCashReserve = enterprise.cashReserve + (amount * 0.15).roundToLong()
    val nextProductivity = roundOneDecimal((enterprise.productivityIndex + productivityGain).coerceAtMost(185.0))
    val nextOutput = roundOneDecimal((enterprise.productionOutputIndex + outputGain).coerceAtMost(195.0))
    val nextMarketShare = roundOneDecimal((enterprise.marketSharePct + marketShareGain).coerceAtMost(95.0))
    val nextStatus = if (enterprise.status == STATUS_RESTRUCTURING && nextAssets > enterprise.debt) {
      STATUS_ACTIVE
    } else {
      enterprise.status
    }

    val updatedEnterprise = enterprise.copy(
      assets = nextAssets,
      cashReserve = nextCashReserve,
      productivityIndex = nextProductivity,
      productionOutputIndex = nextOutput,
      marketSharePct = nextMarketShare,
      status = nextStatus,
    )

    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val officeTitle = resolvePlayerOffice(snapshot)?.second ?: "Public Administration"
    val event = buildEvent(
      sequenceNo = seqNo,
      date = date,
      title = "${enterprise.name}: Infrastructure Investment",
      description = "Invested ${country.currency.format(amount)} in ${enterprise.name} modernization; productivity rose to $nextProductivity and output index to $nextOutput.",
      deltaSummary = "Assets +${country.currency.format(amount)}, Productivity +${formatOneDecimal(productivityGain)}",
      isMajor = true,
    )

    val policyEntry = buildPolicyEntry(
      snapshot = snapshot,
      title = "Infrastructure Capex: ${enterprise.name}",
      actorOfficeTitle = officeTitle,
      summary = "Committed ${country.currency.format(amount)} from ${budgetDeduction.usedDepartmentLabel} to modernize ${enterprise.name}.",
      fiscalImpact = -amount,
      approvalImpact = 1,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      publicEnterprises = snapshot.publicEnterprises.map { if (it.id == enterpriseId) updatedEnterprise else it },
      budgetAllocations = budgetDeduction.updatedAllocations,
      governmentBudgets = budgetDeduction.updatedBudgets,
      economicPolicyHistory = snapshot.economicPolicyHistory + policyEntry,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Invested ${country.currency.format(amount)} in ${enterprise.name} infrastructure.",
      success = true,
    )
  }

  /**
   * Simulates one fiscal year of independent operations across every active [PublicEnterprise]
   * in `snapshot.countryConfig.id`, recording [EnterpriseFinancialRecord]s, disbursing dividends
   * proportional to `governmentOwnershipPct` for profitable SOEs, and applying bounded bailouts,
   * debt accumulation, or `"RESTRUCTURING"` transitions for loss-making SOEs.
   */
  fun processAnnualEnterpriseOperations(
    snapshot: GameSnapshot,
    availableBailoutBudget: Long,
    rng: DeterministicRng,
  ): EnterpriseAnnualOutcome {
    val country = snapshot.countryConfig
    val countryState = snapshot.countryState
    val date = snapshot.world.currentDate
    val currentYear = date.year

    val hasActive = snapshot.publicEnterprises.any {
      it.countryId == country.id && it.status == STATUS_ACTIVE
    }
    if (!hasActive) {
      return EnterpriseAnnualOutcome(
        updatedSnapshot = snapshot,
        totalDividendsToTreasury = 0L,
        totalTreasuryBailouts = 0L,
        totalSoePayroll = 0L,
        events = emptyList(),
      )
    }

    val scale = countryScale(country)
    val relevantRelations = snapshot.diplomacyRelations.filter {
      it.countryAId == country.id || it.countryBId == country.id
    }
    val avgTradeOpenness = if (relevantRelations.isNotEmpty()) {
      relevantRelations.map { it.tradeOpennessScore }.average()
    } else {
      65.0
    }

    val macroFactor = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 1.10 + (countryState.gdpGrowthPct * 0.008).coerceIn(0.0, 0.06)
      MacroCycle.STEADY -> 1.00
      MacroCycle.SLOWDOWN -> 0.89
      MacroCycle.RECESSION -> 0.77
    }
    val inflationFactor = (1.0 + (countryState.inflationPct / 100.0) * 0.35).coerceIn(0.95, 1.30)
    val debtInterestRate = (0.06 + (countryState.inflationPct.coerceAtLeast(0.0) / 100.0) * 0.35).coerceIn(0.04, 0.16)

    var remainingBailoutBudget = availableBailoutBudget.coerceAtLeast(0L)
    var totalDividendsToTreasury = 0L
    var totalTreasuryBailouts = 0L
    var totalSoePayroll = 0L

    var nextFinancialId = (snapshot.enterpriseFinancials.maxOfOrNull { it.id } ?: 0L) + 1L
    var seqNo = snapshot.world.nextSequenceNo

    val newFinancialRecords = mutableListOf<EnterpriseFinancialRecord>()
    val generatedEvents = mutableListOf<LifeEventRecord>()

    val updatedEnterprises = snapshot.publicEnterprises.map { ent ->
      if (ent.countryId != country.id || ent.status != STATUS_ACTIVE) {
        ent
      } else {
        val profile = sectorProfiles.getValue(ent.sector)

        // Diminishing returns on labor beyond asset-supported optimal staffing: overstaffing hurts margin.
        val assetSupportedWorkforce = (ent.assets.toDouble() / (52_000.0 * scale)).coerceAtLeast(1.0)
        val workforceD = ent.workforceCount.coerceAtLeast(0).toDouble()
        val effectiveWorkforce = if (workforceD <= assetSupportedWorkforce) {
          workforceD
        } else {
          val excess = workforceD - assetSupportedWorkforce
          assetSupportedWorkforce + excess * 0.35 * (assetSupportedWorkforce / (assetSupportedWorkforce + excess))
        }

        val rawScale = (0.36 * ent.assets.toDouble() + 27_000.0 * scale * effectiveWorkforce) * profile.revenueFactor
        val prodFactor = (ent.productivityIndex / 100.0).coerceIn(0.40, 2.00)
        val competenceFactor = (0.56 + (ent.directorCompetence.coerceIn(0, 100) / 100.0) * 0.64).coerceIn(0.50, 1.30)
        val marketShareFactor = (0.94 + (ent.marketSharePct.coerceIn(0.0, 100.0) / 100.0) * 0.22).coerceIn(0.92, 1.18)
        val tradeBoost = (1.0 + ((avgTradeOpenness - 65.0) / 100.0) * profile.tradeSensitivity).coerceIn(0.80, 1.20)
        val obligationPriceCap = (1.06 - (ent.publicServiceObligationScore.coerceIn(0, 100) / 100.0) * 0.26).coerceIn(0.76, 1.06)
        val variance = 0.97 + rng.nextDouble() * 0.06

        val revenue = (
          rawScale *
            prodFactor *
            competenceFactor *
            marketShareFactor *
            macroFactor *
            tradeBoost *
            obligationPriceCap *
            variance
          ).roundToLong().coerceAtLeast(0L)

        val payrollCost = ent.workforceCount.toLong() * ent.wagePerEmployeeAnnual.coerceAtLeast(0L)
        val obligationCostRate = 0.045 + (ent.publicServiceObligationScore.coerceIn(0, 100) / 100.0) * 0.145
        val operatingCost = (ent.assets.toDouble() * obligationCostRate * profile.opCostFactor * inflationFactor)
          .roundToLong()
          .coerceAtLeast(0L)
        val debtServiceCost = if (ent.debt > 0L) {
          (ent.debt.toDouble() * debtInterestRate).roundToLong().coerceAtLeast(1L)
        } else {
          0L
        }

        val totalCosts = payrollCost + operatingCost + debtServiceCost
        val profitOrLoss = revenue - totalCosts
        totalSoePayroll += payrollCost

        var treasuryDividend = 0L
        var bailoutReceived = 0L
        var nextDebt = ent.debt
        var nextLiabilities = ent.liabilities
        var nextCashReserve = ent.cashReserve
        var nextProductivity = ent.productivityIndex
        var nextOutput = ent.productionOutputIndex
        var nextStatus = ent.status

        if (profitOrLoss >= 0L) {
          val totalDividendPool = if (profitOrLoss > 0L) {
            (profitOrLoss * 0.40).roundToLong()
          } else {
            0L
          }
          treasuryDividend = if (totalDividendPool > 0L && ent.governmentOwnershipPct > 0.0) {
            (totalDividendPool * (ent.governmentOwnershipPct.coerceIn(0.0, 100.0) / 100.0))
              .roundToLong()
              .coerceAtLeast(1L)
          } else {
            0L
          }
          totalDividendsToTreasury += treasuryDividend

          val remainingAfterDividends = (profitOrLoss - totalDividendPool).coerceAtLeast(0L)
          val debtPrincipalPaydown = if (ent.debt > 0L && remainingAfterDividends > 0L) {
            minOf(ent.debt, (remainingAfterDividends * 0.35).roundToLong())
          } else {
            0L
          }
          nextDebt = (ent.debt - debtPrincipalPaydown).coerceAtLeast(0L)
          nextLiabilities = (ent.liabilities - debtPrincipalPaydown).coerceAtLeast(nextDebt)
          nextCashReserve = ent.cashReserve + (remainingAfterDividends - debtPrincipalPaydown)

          if (ent.directorCompetence >= 70 && profitOrLoss > 0L) {
            nextProductivity = roundOneDecimal((ent.productivityIndex + 0.5).coerceAtMost(185.0))
            nextOutput = roundOneDecimal((ent.productionOutputIndex + 0.6).coerceAtMost(195.0))
          }
        } else {
          val loss = -profitOrLoss
          val absorbedByCash = minOf(ent.cashReserve.coerceAtLeast(0L), loss)
          nextCashReserve = (ent.cashReserve - absorbedByCash).coerceAtLeast(0L)
          val cashShortfall = loss - absorbedByCash

          if (cashShortfall > 0L) {
            if (remainingBailoutBudget > 0L) {
              bailoutReceived = minOf(cashShortfall, remainingBailoutBudget)
              remainingBailoutBudget -= bailoutReceived
              totalTreasuryBailouts += bailoutReceived
            }
            val uncoveredShortfall = cashShortfall - bailoutReceived
            if (uncoveredShortfall > 0L) {
              nextDebt += uncoveredShortfall
              nextLiabilities += uncoveredShortfall
              nextProductivity = roundOneDecimal((ent.productivityIndex - 1.5).coerceAtLeast(50.0))
              nextOutput = roundOneDecimal((ent.productionOutputIndex - 2.0).coerceAtLeast(45.0))

              val severeDistress = nextCashReserve == 0L &&
                (ent.debt > 0L || nextDebt >= (ent.assets * 0.40).roundToLong())
              if (severeDistress) {
                nextStatus = STATUS_RESTRUCTURING
                generatedEvents.add(
                  buildEvent(
                    sequenceNo = seqNo++,
                    date = date,
                    title = "${ent.name} Enters Restructuring",
                    description = "${ent.name} incurred an annual loss of ${country.currency.format(loss)} with insufficient bailout coverage; debt reached ${country.currency.format(nextDebt)} and restructuring began.",
                    deltaSummary = "SOE Debt +${country.currency.format(uncoveredShortfall)}",
                    isMajor = true,
                  )
                )
              } else {
                generatedEvents.add(
                  buildEvent(
                    sequenceNo = seqNo++,
                    date = date,
                    title = "${ent.name} Incurred Unfunded Loss",
                    description = "${ent.name} posted a ${country.currency.format(loss)} loss and took on ${country.currency.format(uncoveredShortfall)} in new debt.",
                    deltaSummary = "SOE Debt +${country.currency.format(uncoveredShortfall)}",
                    isMajor = false,
                  )
                )
              }
            } else if (bailoutReceived > 0L) {
              generatedEvents.add(
                buildEvent(
                  sequenceNo = seqNo++,
                  date = date,
                  title = "Treasury Bailout: ${ent.name}",
                  description = "Disbursed ${country.currency.format(bailoutReceived)} from SOE support funds to cover ${ent.name} operating deficits.",
                  deltaSummary = "SOE Bailout ${country.currency.format(bailoutReceived)}",
                  isMajor = true,
                )
              )
            }
          }
        }

        newFinancialRecords.add(
          EnterpriseFinancialRecord(
            id = nextFinancialId++,
            enterpriseId = ent.id,
            fiscalYear = currentYear,
            revenue = revenue,
            payrollCost = payrollCost,
            operatingCost = operatingCost,
            debtServiceCost = debtServiceCost,
            profitOrLoss = profitOrLoss,
            dividendPaidToTreasury = treasuryDividend,
            treasuryBailoutReceived = bailoutReceived,
            assets = ent.assets,
            liabilities = nextLiabilities,
          )
        )

        ent.copy(
          liabilities = nextLiabilities,
          debt = nextDebt,
          cashReserve = nextCashReserve,
          annualRevenue = revenue,
          annualCosts = totalCosts,
          annualProfitOrLoss = profitOrLoss,
          productivityIndex = nextProductivity,
          productionOutputIndex = nextOutput,
          status = nextStatus,
        )
      }
    }

    if (totalDividendsToTreasury > 0L && generatedEvents.none { it.isMajor }) {
      generatedEvents.add(
        buildEvent(
          sequenceNo = seqNo++,
          date = date,
          title = "Public Enterprise Dividends ($currentYear)",
          description = "State-owned enterprises remitted ${country.currency.format(totalDividendsToTreasury)} in dividends to the ${country.name} treasury.",
          deltaSummary = "SOE Dividends +${country.currency.format(totalDividendsToTreasury)}",
          isMajor = false,
        )
      )
    }

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(
        rngState = rng.snapshot(),
        nextSequenceNo = seqNo,
      ),
      publicEnterprises = updatedEnterprises,
      enterpriseFinancials = snapshot.enterpriseFinancials + newFinancialRecords,
      recentEvents = (snapshot.recentEvents + generatedEvents).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + generatedEvents.size,
    )

    return EnterpriseAnnualOutcome(
      updatedSnapshot = updatedSnapshot,
      totalDividendsToTreasury = totalDividendsToTreasury,
      totalTreasuryBailouts = totalTreasuryBailouts,
      totalSoePayroll = totalSoePayroll,
      events = generatedEvents,
    )
  }

  // ── Internal Helpers ───────────────────────────────────────────────────────

  private data class BudgetDeductionResult(
    val success: Boolean,
    val updatedAllocations: List<BudgetAllocation>,
    val updatedBudgets: List<GovernmentBudget>,
    val usedDepartmentLabel: String = "",
    val errorMessage: String = "",
  )

  private fun deductFromSoeOrInvestmentBudget(
    snapshot: GameSnapshot,
    amount: Long,
  ): BudgetDeductionResult {
    if (amount <= 0L) {
      return BudgetDeductionResult(
        success = true,
        updatedAllocations = snapshot.budgetAllocations,
        updatedBudgets = snapshot.governmentBudgets,
        usedDepartmentLabel = BudgetDepartment.SOE_SUPPORT.label,
      )
    }

    val country = snapshot.countryConfig
    val currentYear = snapshot.world.currentDate.year
    val eligibleIndices = snapshot.budgetAllocations.indices.filter { idx ->
      val alloc = snapshot.budgetAllocations[idx]
      alloc.countryId == country.id &&
        alloc.fiscalYear == currentYear &&
        (alloc.department == BudgetDepartment.SOE_SUPPORT || alloc.department == BudgetDepartment.PUBLIC_INVESTMENTS)
    }

    val soeRemaining = eligibleIndices
      .filter { snapshot.budgetAllocations[it].department == BudgetDepartment.SOE_SUPPORT }
      .sumOf { snapshot.budgetAllocations[it].remainingBudget }
    val invRemaining = eligibleIndices
      .filter { snapshot.budgetAllocations[it].department == BudgetDepartment.PUBLIC_INVESTMENTS }
      .sumOf { snapshot.budgetAllocations[it].remainingBudget }
    val totalRemaining = soeRemaining + invRemaining

    if (totalRemaining < amount) {
      return BudgetDeductionResult(
        success = false,
        updatedAllocations = snapshot.budgetAllocations,
        updatedBudgets = snapshot.governmentBudgets,
        errorMessage = "Insufficient ${BudgetDepartment.SOE_SUPPORT.label} / ${BudgetDepartment.PUBLIC_INVESTMENTS.label} budget for FY$currentYear (${country.currency.formatExact(amount)} needed, ${country.currency.formatExact(totalRemaining)} remaining).",
      )
    }

    // Prefer SOE_SUPPORT first, then PUBLIC_INVESTMENTS.
    val orderedIndices = eligibleIndices.sortedBy { idx ->
      if (snapshot.budgetAllocations[idx].department == BudgetDepartment.SOE_SUPPORT) 0 else 1
    }

    var remainingToDeduct = amount
    val mutableAllocations = snapshot.budgetAllocations.toMutableList()
    var usedSoe = false
    var usedInvestments = false

    for (idx in orderedIndices) {
      if (remainingToDeduct <= 0L) break
      val alloc = mutableAllocations[idx]
      val avail = alloc.remainingBudget
      if (avail > 0L) {
        val take = minOf(avail, remainingToDeduct)
        mutableAllocations[idx] = alloc.copy(spentAmount = alloc.spentAmount + take)
        remainingToDeduct -= take
        if (alloc.department == BudgetDepartment.SOE_SUPPORT) usedSoe = true else usedInvestments = true
      }
    }

    val updatedBudgets = snapshot.governmentBudgets.map { budget ->
      if (budget.countryId == country.id && budget.fiscalYear == currentYear) {
        budget.copy(
          actualExpenditure = budget.actualExpenditure + amount,
          surplusOrDeficit = budget.surplusOrDeficit - amount,
        )
      } else {
        budget
      }
    }

    val deptLabel = when {
      usedSoe && usedInvestments -> "${BudgetDepartment.SOE_SUPPORT.label} & ${BudgetDepartment.PUBLIC_INVESTMENTS.label}"
      usedInvestments -> BudgetDepartment.PUBLIC_INVESTMENTS.label
      else -> BudgetDepartment.SOE_SUPPORT.label
    }

    return BudgetDeductionResult(
      success = true,
      updatedAllocations = mutableAllocations,
      updatedBudgets = updatedBudgets,
      usedDepartmentLabel = deptLabel,
    )
  }

  private fun resolvePlayerOffice(snapshot: GameSnapshot): Pair<PoliticalLevel, String>? {
    val country = snapshot.countryConfig
    val profile = snapshot.politicalProfile
    val currentYear = snapshot.world.currentDate.year

    val officeId = profile.currentOfficeId
    if (!officeId.isNullOrBlank()) {
      val config = country.politicalOffices.firstOrNull { it.id == officeId }
      if (config != null) return config.level to config.title
      val inferred = inferLevelFromText(officeId, profile.currentOfficeTitle)
      if (inferred != null) {
        return inferred to (profile.currentOfficeTitle?.takeIf { it.isNotBlank() } ?: officeId)
      }
    }

    val officeTitle = profile.currentOfficeTitle
    if (!officeTitle.isNullOrBlank()) {
      val config = country.politicalOffices.firstOrNull {
        it.title.equals(officeTitle, ignoreCase = true)
      }
      if (config != null) return config.level to config.title
      val inferred = inferLevelFromText("", officeTitle)
      if (inferred != null) return inferred to officeTitle
    }

    val holder = snapshot.officeHolders.firstOrNull {
      it.holderCharId == snapshot.player.id &&
        it.countryId == country.id &&
        it.termEndYear >= currentYear
    }
    if (holder != null) {
      val config = country.politicalOffices.firstOrNull { it.id == holder.officeTypeId }
      if (config != null) return config.level to config.title
      val inferred = inferLevelFromText(holder.officeTypeId, holder.officeTitle)
      if (inferred != null) return inferred to holder.officeTitle
    }

    return null
  }

  private fun inferLevelFromText(officeId: String, officeTitle: String?): PoliticalLevel? {
    val text = "$officeId ${officeTitle.orEmpty()}".lowercase().trim()
    if (text.isBlank()) return null
    return when {
      "president" in text || "prime_minister" in text || "prime minister" in text ||
        "head_of_state" in text || "head of state" in text ->
        PoliticalLevel.HEAD_OF_STATE
      "cabinet" in text || ("minister" in text && "chief" !in text && "prime" !in text) ||
        "secretary" in text || "treasurer" in text ->
        PoliticalLevel.NATIONAL_EXECUTIVE
      "mp" in text || "senator" in text || "representative" in text || "congress" in text || "legislat" in text || "parliament" in text ->
        PoliticalLevel.NATIONAL_LEGISLATURE
      "governor" in text || "premier" in text || "chief_minister" in text || "chief minister" in text || "mla" in text || "regional" in text || "state" in text ->
        PoliticalLevel.REGIONAL
      "mayor" in text || "council" in text || "municipal" in text || "local" in text ->
        PoliticalLevel.LOCAL
      else -> null
    }
  }

  private fun findOperationalEnterprise(
    snapshot: GameSnapshot,
    enterpriseId: Long,
    countryId: String,
  ): PublicEnterprise? =
    snapshot.publicEnterprises.firstOrNull {
      it.id == enterpriseId &&
        it.countryId == countryId &&
        (it.status == STATUS_ACTIVE || it.status == STATUS_RESTRUCTURING)
    }

  private fun findApplicableMinWage(
    snapshot: GameSnapshot,
    country: CountryConfig,
    regionId: String?,
    sector: PublicEnterpriseSector,
    currentYear: Int,
  ): Pair<MinimumWagePolicy, Long>? {
    val countryPolicies = snapshot.minimumWagePolicies
      .filter { it.countryId == country.id }
      .ifEmpty { catalog.seedMinimumWagePolicies(country, currentYear) }

    val matching = countryPolicies.filter { policy ->
      (policy.regionId == null || policy.regionId == regionId) &&
        (policy.sector == null || policy.sector.equals(sector.name, ignoreCase = true))
    }

    return matching
      .map { policy -> policy to maxOf(policy.minimumAnnualWage, policy.minimumMonthlyWage * 12L) }
      .maxByOrNull { it.second }
  }

  private fun buildInitialOwnershipRecords(
    enterprise: PublicEnterprise,
    country: CountryConfig,
    effectiveYear: Int,
    nextId: () -> Long,
  ): List<EnterpriseOwnershipRecord> {
    val records = mutableListOf<EnterpriseOwnershipRecord>()
    val regionName = enterprise.regionId?.let { rid ->
      country.regions.firstOrNull { it.id == rid }?.name
    }

    if (enterprise.governmentOwnershipPct > 0.0) {
      val isMunicipal = enterprise.ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE
      records.add(
        EnterpriseOwnershipRecord(
          id = nextId(),
          enterpriseId = enterprise.id,
          ownerType = if (isMunicipal) "MUNICIPAL_GOVERNMENT" else "NATIONAL_GOVERNMENT",
          ownerName = if (isMunicipal) {
            "${regionName ?: country.name} Municipal Authority"
          } else {
            "Government of ${country.name}"
          },
          ownershipPct = enterprise.governmentOwnershipPct,
          effectiveYear = effectiveYear,
        )
      )
    }

    if (enterprise.privateOwnershipPct > 0.0) {
      val isJv = enterprise.ownershipStructure == PublicOwnershipStructure.JOINT_VENTURE
      records.add(
        EnterpriseOwnershipRecord(
          id = nextId(),
          enterpriseId = enterprise.id,
          ownerType = if (isJv) "PRIVATE_PARTNER" else "PUBLIC_INVESTOR_FLOAT",
          ownerName = if (isJv) "Private Consortium Partners" else "Institutional & Retail Shareholders",
          ownershipPct = enterprise.privateOwnershipPct,
          effectiveYear = effectiveYear,
        )
      )
    }

    return records
  }

  private fun buildInitialEmployeeBreakdown(
    enterprise: PublicEnterprise,
    nextId: () -> Long,
  ): List<EnterpriseEmployeeSummary> {
    val total = enterprise.workforceCount
    if (total <= 0) return emptyList()
    val avgWage = enterprise.wagePerEmployeeAnnual.coerceAtLeast(1L)

    val opsRole = when {
      enterprise.sector == PublicEnterpriseSector.HEALTHCARE ||
        enterprise.sector == PublicEnterpriseSector.PHARMACEUTICALS -> PublicServiceCategory.GOVERNMENT_DOCTORS
      enterprise.ownershipStructure == PublicOwnershipStructure.MUNICIPAL_ENTERPRISE -> PublicServiceCategory.MUNICIPAL_REGIONAL
      else -> PublicServiceCategory.INFRASTRUCTURE_STAFF
    }

    if (total < 10) {
      return listOf(
        EnterpriseEmployeeSummary(
          id = nextId(),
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

    return listOf(
      EnterpriseEmployeeSummary(
        id = nextId(),
        enterpriseId = enterprise.id,
        gradeCode = "SOE-OP",
        roleCategory = PublicServiceCategory.SOE_EMPLOYEES,
        headcount = lineCount,
        avgAnnualWage = (avgWage * 0.88).roundToLong().coerceAtLeast(1L),
      ),
      EnterpriseEmployeeSummary(
        id = nextId(),
        enterpriseId = enterprise.id,
        gradeCode = "SOE-TECH",
        roleCategory = opsRole,
        headcount = techCount,
        avgAnnualWage = (avgWage * 1.05).roundToLong().coerceAtLeast(1L),
      ),
      EnterpriseEmployeeSummary(
        id = nextId(),
        enterpriseId = enterprise.id,
        gradeCode = "SOE-ENG",
        roleCategory = PublicServiceCategory.GOVT_ENGINEERS,
        headcount = engCount,
        avgAnnualWage = (avgWage * 1.28).roundToLong().coerceAtLeast(1L),
      ),
      EnterpriseEmployeeSummary(
        id = nextId(),
        enterpriseId = enterprise.id,
        gradeCode = "SOE-EXEC",
        roleCategory = PublicServiceCategory.SENIOR_BUREAUCRATS,
        headcount = execCount,
        avgAnnualWage = (avgWage * 1.72).roundToLong().coerceAtLeast(1L),
      ),
    )
  }

  private fun updateEmployeeSummariesAfterRecruitment(
    existingAll: List<EnterpriseEmployeeSummary>,
    enterprise: PublicEnterprise,
    additionalWorkers: Int,
    newHireWage: Long,
  ): List<EnterpriseEmployeeSummary> {
    var nextId = (existingAll.maxOfOrNull { it.id } ?: 0L) + 1L
    val otherEnterprises = existingAll.filter { it.enterpriseId != enterprise.id }
    val currentRows = existingAll.filter { it.enterpriseId == enterprise.id }
      .ifEmpty { buildInitialEmployeeBreakdown(enterprise, nextId = { nextId++ }) }
      .toMutableList()

    if (currentRows.isEmpty()) {
      return otherEnterprises + EnterpriseEmployeeSummary(
        id = nextId,
        enterpriseId = enterprise.id,
        gradeCode = "SOE-OP",
        roleCategory = PublicServiceCategory.SOE_EMPLOYEES,
        headcount = additionalWorkers,
        avgAnnualWage = newHireWage,
      )
    }

    val lineIdx = currentRows.indexOfFirst { it.roleCategory == PublicServiceCategory.SOE_EMPLOYEES }
      .let { if (it >= 0) it else 0 }

    val engIdx = currentRows.indexOfFirst { it.roleCategory == PublicServiceCategory.GOVT_ENGINEERS }
    val techIdx = currentRows.indexOfFirst { it.gradeCode == "SOE-TECH" }

    val addEng = if (engIdx >= 0 && additionalWorkers >= 10) (additionalWorkers * 0.12).roundToInt() else 0
    val addTech = if (techIdx >= 0 && additionalWorkers >= 5) (additionalWorkers * 0.22).roundToInt() else 0
    val addLine = (additionalWorkers - addEng - addTech).coerceAtLeast(0)

    fun applyAdditions(index: Int, added: Int) {
      if (index < 0 || added <= 0) return
      val row = currentRows[index]
      val newCount = row.headcount + added
      val weightedWage = (
        (row.headcount.toDouble() * row.avgAnnualWage.toDouble() + added.toDouble() * newHireWage.toDouble()) /
          newCount.toDouble()
        ).roundToLong().coerceAtLeast(1L)
      currentRows[index] = row.copy(headcount = newCount, avgAnnualWage = weightedWage)
    }

    applyAdditions(lineIdx, addLine)
    applyAdditions(techIdx, addTech)
    applyAdditions(engIdx, addEng)

    return otherEnterprises + currentRows
  }

  private fun countryScale(country: CountryConfig): Double {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    return when (country.id) {
      CountryIds.INDIA -> 0.45 * fx
      CountryIds.UNITED_KINGDOM -> 0.85 * fx
      CountryIds.AUSTRALIA -> 0.80 * fx
      else -> 1.0 * fx
    }
  }

  private fun buildEvent(
    sequenceNo: Long,
    date: SimDate,
    title: String,
    description: String,
    deltaSummary: String,
    isMajor: Boolean,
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
      isNews = false,
    )

  private fun buildPolicyEntry(
    snapshot: GameSnapshot,
    title: String,
    actorOfficeTitle: String,
    summary: String,
    fiscalImpact: Long,
    approvalImpact: Int,
  ): EconomicPolicyHistoryEntry {
    val nextPolicyId = (snapshot.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    return EconomicPolicyHistoryEntry(
      id = nextPolicyId,
      countryId = snapshot.countryConfig.id,
      year = snapshot.world.currentDate.year,
      policyArea = POLICY_AREA_PUBLIC_ENTERPRISE,
      title = title,
      actorName = snapshot.player.fullName,
      actorOfficeTitle = actorOfficeTitle,
      summary = summary,
      fiscalImpact = fiscalImpact,
      approvalImpact = approvalImpact,
      outcomeStatus = "ENACTED",
    )
  }

  private fun roundOneDecimal(value: Double): Double =
    (value * 10.0).roundToLong() / 10.0

  private fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToLong()
    val whole = tenths / 10L
    val frac = abs(tenths % 10L)
    return "$whole.$frac"
  }

  companion object {
    const val STATUS_ACTIVE: String = "ACTIVE"
    const val STATUS_RESTRUCTURING: String = "RESTRUCTURING"
    const val STATUS_PRIVATIZED: String = "PRIVATIZED"
    const val STATUS_CLOSED: String = "CLOSED"
    const val POLICY_AREA_PUBLIC_ENTERPRISE: String = "PUBLIC_ENTERPRISE"
  }
}

typealias EnterpriseAnnualOutcome = PublicEnterpriseEngine.EnterpriseAnnualOutcome
