package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.IndustrialProgram
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.IndustrialSectorMetric
import com.lifeverse.core.model.IndustrialZone
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PublicEnterpriseSector
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Result of executing one annual industrial policy, zone development, and sector metric tick.
 */
data class IndustrialAnnualOutcome(
  val updatedSnapshot: GameSnapshot,
  val totalSpent: Long,
  val activeGdpBoostPct: Double,
  val activeProductivityGainPct: Double,
  val activeExportBoostPct: Double,
  val activeJobsCreated: Int,
  val regionalDevelopmentDelta: Double,
  val events: List<LifeEventRecord>,
)

/**
 * Pure-Kotlin Stage 4 industrial policy, development zone, and sector performance engine.
 *
 * Models multi-year capital programs with realistic gestation lags ([IndustrialProgram.lagYears])
 * before productivity, GDP, export, and employment gains materialize; enforces office authorization
 * via [PoliticsGovernanceEngine] and strict department spending caps via [BudgetEngine].
 */
class IndustrialPolicyEngine(
  private val catalog: PoliticalEconomyCatalog = DefaultPoliticalEconomyCatalog(),
  private val budgetEngine: BudgetEngine = BudgetEngine(),
) {

  private data class FocusImpactProfile(
    val lagYears: Int,
    val gdpWeight: Double,
    val productivityWeight: Double,
    val exportWeight: Double,
    val usdPerJob: Double,
    val isRegionalFocused: Boolean,
  )

  private val focusProfiles: Map<IndustrialProgramFocus, FocusImpactProfile> = mapOf(
    IndustrialProgramFocus.RESEARCH_INNOVATION to FocusImpactProfile(3, 0.38, 0.56, 0.45, 220_000.0, false),
    IndustrialProgramFocus.TECH_DEVELOPMENT to FocusImpactProfile(3, 0.42, 0.52, 0.55, 200_000.0, false),
    IndustrialProgramFocus.INFRASTRUCTURE_CORRIDOR to FocusImpactProfile(2, 0.44, 0.34, 0.32, 160_000.0, true),
    IndustrialProgramFocus.TRANSPORT_NETWORK to FocusImpactProfile(2, 0.36, 0.38, 0.40, 150_000.0, true),
    IndustrialProgramFocus.ENERGY_GRID to FocusImpactProfile(2, 0.34, 0.36, 0.25, 175_000.0, true),
    IndustrialProgramFocus.INDUSTRIAL_ZONE to FocusImpactProfile(2, 0.38, 0.30, 0.42, 110_000.0, true),
    IndustrialProgramFocus.MANUFACTURING_FUND to FocusImpactProfile(2, 0.40, 0.35, 0.48, 120_000.0, false),
    IndustrialProgramFocus.EXPORT_CLUSTER to FocusImpactProfile(1, 0.35, 0.28, 0.65, 130_000.0, false),
    IndustrialProgramFocus.DOMESTIC_INDUSTRY to FocusImpactProfile(1, 0.34, 0.26, 0.24, 105_000.0, false),
    IndustrialProgramFocus.WORKFORCE_TRAINING to FocusImpactProfile(1, 0.30, 0.45, 0.22, 75_000.0, true),
  )

  /**
   * Seeds country-specific [IndustrialZone]s (via [catalog]) and [IndustrialSectorMetric]s
   * across `MANUFACTURING`, `TECHNOLOGY`, `ENERGY`, `LOGISTICS`, `HEALTHCARE`, and `FINANCE`
   * for the active country if absent, remapping IDs to prevent cross-country collisions.
   */
  fun ensureSeeded(snapshot: GameSnapshot): GameSnapshot {
    val country = snapshot.countryConfig
    val currentYear = snapshot.world.currentDate.year

    val hasZones = snapshot.industrialZones.any { it.countryId == country.id }
    val hasSectors = snapshot.industrialSectors.any { it.countryId == country.id }
    if (hasZones && hasSectors) return snapshot

    val updatedZones = if (hasZones) {
      snapshot.industrialZones
    } else {
      val usedZoneIds = snapshot.industrialZones.map { it.id }.toMutableSet()
      var nextZoneId = (snapshot.industrialZones.maxOfOrNull { it.id } ?: 0L) + 1L
      val additions = catalog.seedIndustrialZones(country, currentYear).map { raw ->
        val assignedId = if (raw.id > 0L && raw.id !in usedZoneIds) {
          raw.id
        } else {
          while (nextZoneId in usedZoneIds) nextZoneId++
          nextZoneId++
        }
        usedZoneIds.add(assignedId)
        if (assignedId == raw.id) raw else raw.copy(id = assignedId)
      }
      snapshot.industrialZones + additions
    }

    val updatedSectors = if (hasSectors) {
      snapshot.industrialSectors
    } else {
      val usedSectorIds = snapshot.industrialSectors.map { it.id }.toMutableSet()
      var nextSectorId = (snapshot.industrialSectors.maxOfOrNull { it.id } ?: 0L) + 1L
      val additions = buildSeededSectorMetrics(country, snapshot.countryState, currentYear).map { raw ->
        while (nextSectorId in usedSectorIds) nextSectorId++
        val assignedId = nextSectorId++
        usedSectorIds.add(assignedId)
        raw.copy(id = assignedId)
      }
      snapshot.industrialSectors + additions
    }

    return snapshot.copy(
      industrialZones = updatedZones,
      industrialSectors = updatedSectors,
    )
  }

  /**
   * Launches a multi-year [IndustrialProgram] with focus-specific gestation lag ([IndustrialProgram.lagYears]).
   *
   * Requires [PoliticalLevel.REGIONAL]+ for regional programs (`regionId != null`) or
   * [PoliticalLevel.NATIONAL_LEGISLATURE]+ for national programs (`regionId == null`), and deducts
   * Year-1 allocation strictly within [BudgetDepartment.INFRASTRUCTURE] or
   * [BudgetDepartment.PUBLIC_INVESTMENTS] budget headroom.
   */
  fun launchIndustrialProgram(
    snapshot: GameSnapshot,
    name: String,
    focus: IndustrialProgramFocus,
    targetSector: String,
    regionId: String?,
    totalBudget: Long,
    durationYears: Int,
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
    val governanceEngine = PoliticsGovernanceEngine()
    if (!governanceEngine.isAuthorizedForPolicy(snapshot, requiredLevel)) {
      val heldOffice = governanceEngine.getHeldOfficeConfig(snapshot)
      val scopeLabel = if (cleanRegionId != null) "regional" else "national"
      val reason = if (heldOffice == null) {
        "Must hold an active ${requiredLevel.label} or higher office to launch a $scopeLabel industrial program."
      } else {
        "${heldOffice.title} (${heldOffice.level.label}) lacks ${requiredLevel.label}+ authority for a $scopeLabel industrial program."
      }
      return EngineActionResult(snapshot, null, reason, success = false)
    }

    val cleanName = name.trim()
    if (cleanName.isBlank()) {
      return EngineActionResult(snapshot, null, "Industrial program name cannot be blank.", success = false)
    }
    val normalizedSector = normalizeSectorName(targetSector)
      ?: return EngineActionResult(snapshot, null, "Target sector cannot be blank.", success = false)
    if (totalBudget <= 0L) {
      return EngineActionResult(snapshot, null, "Total program budget must be greater than zero.", success = false)
    }
    if (durationYears !in DURATION_YEARS_RANGE) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Program duration must be between ${DURATION_YEARS_RANGE.first} and ${DURATION_YEARS_RANGE.last} years.",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    if (cleanRegionId != null && country.regions.none { it.id == cleanRegionId }) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Region '$cleanRegionId' does not exist in ${country.name}.",
        success = false,
      )
    }

    var working = ensureSeeded(snapshot)
    working = budgetEngine.ensureAnnualBudget(working)

    val department = if (focus in INFRASTRUCTURE_FOCUSES) {
      BudgetDepartment.INFRASTRUCTURE
    } else {
      BudgetDepartment.PUBLIC_INVESTMENTS
    }
    val annualAllocation = (totalBudget / durationYears.toLong()).coerceAtLeast(1L)
    val (canSpend, budgetError) = budgetEngine.canSpendWithinBudget(working, department, annualAllocation)
    if (!canSpend) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetError ?: "Insufficient ${department.label} budget for Year 1 allocation.",
        success = false,
      )
    }

    working = budgetEngine.recordDepartmentSpend(working, department, annualAllocation)

    val date = working.world.currentDate
    val profile = focusProfiles.getValue(focus)
    val lagYears = profile.lagYears
    val regionName = cleanRegionId?.let { id -> country.regions.firstOrNull { it.id == id }?.name ?: id }
    val nextProgramId = (working.industrialPrograms.maxOfOrNull { it.id } ?: 0L) + 1L

    val program = IndustrialProgram(
      id = nextProgramId,
      countryId = country.id,
      regionId = cleanRegionId,
      name = cleanName,
      focus = focus,
      targetSector = normalizedSector,
      totalBudget = totalBudget,
      spentBudget = annualAllocation,
      annualAllocation = annualAllocation,
      startYear = date.year,
      durationYears = durationYears,
      lagYears = lagYears,
      eligibleRecipientsSummary = buildEligibleRecipientsSummary(focus, normalizedSector, regionName),
      objectiveSummary = buildObjectiveSummary(focus, normalizedSector, regionName, durationYears, lagYears),
      gdpImpactAccumulated = 0.0,
      productivityGainPct = 0.0,
      jobsCreated = 0,
      exportBoostPct = 0.0,
      status = STATUS_ACTIVE,
    )

    val officeTitle = governanceEngine.getHeldOfficeConfig(working)?.title
      ?: working.politicalProfile.currentOfficeTitle
      ?: "Public Official"
    val nextHistoryId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val historyEntry = EconomicPolicyHistoryEntry(
      id = nextHistoryId,
      countryId = country.id,
      year = date.year,
      policyArea = "INDUSTRIAL_POLICY",
      title = "Launched $cleanName",
      actorName = player.fullName,
      actorOfficeTitle = officeTitle,
      summary = "Committed ${country.currency.format(totalBudget)} over $durationYears yrs (${country.currency.format(annualAllocation)}/yr from ${department.label}) targeting $normalizedSector with ${lagYears}-yr gestation lag.",
      fiscalImpact = -annualAllocation,
      approvalImpact = 1,
      outcomeStatus = "ENACTED",
    )

    val seqNo = working.world.nextSequenceNo
    val lifeEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = "Launched Industrial Program: $cleanName",
      description = "${player.fullName} ($officeTitle) initiated ${focus.label} '$cleanName' for $normalizedSector (${regionName ?: "National"}) with ${country.currency.format(totalBudget)} total funding; Year 1 ${country.currency.format(annualAllocation)} drawn from ${department.label}. Expected maturation after $lagYears year(s).",
      deltaSummary = "${department.label} -${country.currency.format(annualAllocation)}, Lag ${lagYears}y",
      isMajor = true,
      isPolitical = true,
    )

    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + 1).coerceIn(10, 90),
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      industrialPrograms = working.industrialPrograms + program,
      economicPolicyHistory = working.economicPolicyHistory + historyEntry,
      recentEvents = (working.recentEvents + lifeEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = lifeEvent,
      feedbackMessage = "Launched '$cleanName' (${focus.label}, ${lagYears}-yr maturation lag; Year 1 ${country.currency.format(annualAllocation)} funded).",
      success = true,
    )
  }

  /**
   * Establishes a new [IndustrialZone] in [regionId] (or nationally) focused on [primarySector]
   * with statutory [taxIncentivePct] in `0.0..40.0`, requiring [PoliticalLevel.REGIONAL]+ authority
   * and sufficient [BudgetDepartment.INFRASTRUCTURE] headroom for setup capex.
   */
  fun establishIndustrialZone(
    snapshot: GameSnapshot,
    name: String,
    regionId: String?,
    primarySector: String,
    taxIncentivePct: Double,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val governanceEngine = PoliticsGovernanceEngine()
    if (!governanceEngine.isAuthorizedForPolicy(snapshot, PoliticalLevel.REGIONAL)) {
      val heldOffice = governanceEngine.getHeldOfficeConfig(snapshot)
      val reason = if (heldOffice == null) {
        "Must hold an active ${PoliticalLevel.REGIONAL.label} or higher office to establish an industrial zone."
      } else {
        "${heldOffice.title} (${heldOffice.level.label}) lacks ${PoliticalLevel.REGIONAL.label}+ authority to establish an industrial zone."
      }
      return EngineActionResult(snapshot, null, reason, success = false)
    }

    val cleanName = name.trim()
    if (cleanName.isBlank()) {
      return EngineActionResult(snapshot, null, "Industrial zone name cannot be blank.", success = false)
    }
    val normalizedSector = normalizeSectorName(primarySector)
      ?: return EngineActionResult(snapshot, null, "Primary sector cannot be blank.", success = false)
    if (!taxIncentivePct.isFinite() || taxIncentivePct !in TAX_INCENTIVE_RANGE) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Tax incentive must be between ${TAX_INCENTIVE_RANGE.start}% and ${TAX_INCENTIVE_RANGE.endInclusive}%.",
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
          feedbackMessage = "Region '$cleanRegionId' does not exist in ${country.name}.",
          success = false,
        )
    } else {
      null
    }

    var working = ensureSeeded(snapshot)
    working = budgetEngine.ensureAnnualBudget(working)

    val setupCapex = estimateZoneSetupCapex(country, normalizedSector, taxIncentivePct)
    val (canSpend, budgetError) = budgetEngine.canSpendWithinBudget(
      snapshot = working,
      department = BudgetDepartment.INFRASTRUCTURE,
      amount = setupCapex,
    )
    if (!canSpend) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = budgetError ?: "Insufficient ${BudgetDepartment.INFRASTRUCTURE.label} budget for zone setup capex.",
        success = false,
      )
    }

    working = budgetEngine.recordDepartmentSpend(working, BudgetDepartment.INFRASTRUCTURE, setupCapex)

    val date = working.world.currentDate
    val roundedIncentive = roundTwoDecimals(taxIncentivePct)
    val regionProsperity = targetRegion?.prosperityIndex
      ?: working.countryConfig.regions.map { it.prosperityIndex }.average().takeIf { it.isFinite() }
      ?: 1.0
    val infraLevel = (56.0 + regionProsperity * 10.0).roundToInt().coerceIn(55, 84)
    val initialTenants = (8 + (roundedIncentive * 0.35).roundToInt()).coerceIn(6, 26)
    val initialEmployment = initialTenants * 175
    val initialOutput = (setupCapex * 1.35).roundToLong().coerceAtLeast(1_000_000L)
    val nextZoneId = (working.industrialZones.maxOfOrNull { it.id } ?: 0L) + 1L

    val newZone = IndustrialZone(
      id = nextZoneId,
      countryId = country.id,
      regionId = cleanRegionId,
      name = cleanName,
      primarySector = normalizedSector,
      infrastructureLevel = infraLevel,
      tenantCompaniesCount = initialTenants,
      employmentCount = initialEmployment,
      taxIncentivePct = roundedIncentive,
      annualOutputValue = initialOutput,
      establishedYear = date.year,
    )

    val officeTitle = governanceEngine.getHeldOfficeConfig(working)?.title
      ?: working.politicalProfile.currentOfficeTitle
      ?: "Public Official"
    val regionLabel = targetRegion?.name ?: "National Corridor"
    val nextHistoryId = (working.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val historyEntry = EconomicPolicyHistoryEntry(
      id = nextHistoryId,
      countryId = country.id,
      year = date.year,
      policyArea = "INDUSTRIAL_ZONE",
      title = "Established $cleanName",
      actorName = player.fullName,
      actorOfficeTitle = officeTitle,
      summary = "Invested ${country.currency.format(setupCapex)} from ${BudgetDepartment.INFRASTRUCTURE.label} to open $cleanName in $regionLabel ($normalizedSector, ${roundedIncentive}% tax incentive).",
      fiscalImpact = -setupCapex,
      approvalImpact = 1,
      outcomeStatus = "ESTABLISHED",
    )

    val seqNo = working.world.nextSequenceNo
    val lifeEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.ECONOMIC,
      title = "Established Industrial Zone: $cleanName",
      description = "Opened $cleanName in $regionLabel ($normalizedSector) with ${roundedIncentive}% corporate tax incentive, $initialTenants anchor firms, and $initialEmployment initial jobs (capex ${country.currency.format(setupCapex)}).",
      deltaSummary = "Infrastructure -${country.currency.format(setupCapex)}, Jobs +$initialEmployment",
      isMajor = true,
      isPolitical = true,
    )

    val updatedCountryState = working.countryState.copy(
      governmentApproval = (working.countryState.governmentApproval + 1).coerceIn(10, 90),
    )

    val updatedSnapshot = working.copy(
      world = working.world.copy(nextSequenceNo = seqNo + 1L),
      countryState = updatedCountryState,
      allCountriesState = budgetEngine.syncActiveCountryState(working.allCountriesState, updatedCountryState),
      industrialZones = working.industrialZones + newZone,
      economicPolicyHistory = working.economicPolicyHistory + historyEntry,
      recentEvents = (working.recentEvents + lifeEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = lifeEvent,
      feedbackMessage = "Established $cleanName in $regionLabel (${country.currency.format(setupCapex)} capex, ${roundedIncentive}% tax incentive).",
      success = true,
    )
  }

  /**
   * Executes one fiscal year across active [IndustrialProgram]s, [IndustrialZone]s, and
   * [IndustrialSectorMetric]s for the active country.
   *
   * Enforces [availablePublicInvestmentBudget] and [availableInfraBudget] caps strictly, holds
   * GDP/productivity/export gains at minimal/zero levels while `elapsedYears < program.lagYears`,
   * compounds mature gains once `elapsedYears >= program.lagYears`, emits `"Maturation Phase Reached"`
   * milestone events when `elapsedYears == program.lagYears`, and marks programs `"COMPLETED"` when
   * `elapsedYears >= durationYears`.
   */
  fun processAnnualIndustrialTick(
    snapshot: GameSnapshot,
    availablePublicInvestmentBudget: Long,
    availableInfraBudget: Long,
    rng: DeterministicRng,
  ): IndustrialAnnualOutcome {
    val working = ensureSeeded(snapshot)
    val country = working.countryConfig
    val countryState = working.countryState
    val date = working.world.currentDate
    val currentYear = date.year
    val macroGdp = budgetEngine.estimateMacroGdp(working).coerceAtLeast(1L)
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val costScale = countryCostScale(country.id)

    var remainingPublicInv = availablePublicInvestmentBudget.coerceAtLeast(0L)
    var remainingInfra = availableInfraBudget.coerceAtLeast(0L)
    var totalSpent = 0L
    var activeGdpBoostPct = 0.0
    var activeProductivityGainPct = 0.0
    var activeExportBoostPct = 0.0
    var activeJobsCreated = 0
    var regionalDevelopmentDelta = 0.0

    var seqNo = working.world.nextSequenceNo
    val generatedEvents = mutableListOf<LifeEventRecord>()

    val sectorBoostAccum = mutableMapOf<String, SectorTickBoost>()
    val regionBoostAccum = mutableMapOf<String, Double>()

    val updatedPrograms = working.industrialPrograms.map { program ->
      if (program.countryId != country.id || program.status != STATUS_ACTIVE) {
        program
      } else {
        val elapsedYears = (currentYear - program.startYear).coerceAtLeast(0)
        val isInfraProgram = program.focus in INFRASTRUCTURE_FOCUSES
        val unspentTotal = (program.totalBudget - program.spentBudget).coerceAtLeast(0L)
        val requestedSpend = when {
          unspentTotal == 0L -> 0L
          elapsedYears == 0 && program.spentBudget >= program.annualAllocation -> 0L
          else -> minOf(unspentTotal, program.annualAllocation.coerceAtLeast(1L))
        }

        val actualSpend = if (isInfraProgram) {
          minOf(requestedSpend, remainingInfra).also { remainingInfra -= it }
        } else {
          minOf(requestedSpend, remainingPublicInv).also { remainingPublicInv -= it }
        }
        totalSpent += actualSpend

        val newSpentBudget = program.spentBudget + actualSpend
        val spendRatio = if (program.totalBudget > 0L) {
          (newSpentBudget.toDouble() / program.totalBudget.toDouble()).coerceIn(0.0, 1.0)
        } else {
          0.0
        }
        val fundingAdequacy = if (requestedSpend > 0L) {
          (actualSpend.toDouble() / requestedSpend.toDouble()).coerceIn(0.0, 1.0)
        } else {
          1.0
        }

        if (requestedSpend > 0L && actualSpend == 0L) {
          generatedEvents.add(
            buildIndustrialEvent(
              sequenceNo = seqNo++,
              date = date,
              title = "${program.name}: Budget Funding Paused",
              description = "Annual tranche (${country.currency.format(requestedSpend)}) for ${program.name} could not be disbursed due to exhausted budget headroom.",
              deltaSummary = "Spent 0 (${country.currency.format(newSpentBudget)}/${country.currency.format(program.totalBudget)})",
              isMajor = false,
              isPolitical = working.politicalProfile.isActiveInPolitics,
            )
          )
        }

        val profile = focusProfiles.getValue(program.focus)
        val zoneSynergy = computeZoneSynergy(working.industrialZones, country.id, program)
        val sectorSynergy = computeSectorSynergy(working.industrialSectors, country.id, program.targetSector)
        val soeSynergy = computeSoeSynergy(working, program.targetSector)
        val synergyMultiplier = (1.0 + zoneSynergy + sectorSynergy + soeSynergy).coerceIn(0.85, 1.65)

        val annualGdpDelta: Double
        val annualProdDelta: Double
        val annualExportDelta: Double
        val annualJobsDelta: Int

        if (elapsedYears < program.lagYears) {
          // Delayed effects: during construction/gestation lag, macro GDP/productivity/export impact stays 0.0
          annualGdpDelta = 0.0
          annualProdDelta = 0.0
          annualExportDelta = 0.0
          annualJobsDelta = if (actualSpend > 0L) {
            val localCostPerTempJob = profile.usdPerJob * fx * costScale * 14.0
            ((actualSpend.toDouble() / localCostPerTempJob.coerceAtLeast(10_000.0)) * 0.12)
              .roundToInt()
              .coerceIn(0, 2_500)
          } else {
            0
          }
        } else {
          val budgetScale = sqrt((program.totalBudget.toDouble() / macroGdp.toDouble()) * 300.0)
            .coerceIn(0.20, 2.20)
          val effectiveSpendMultiplier = if (newSpentBudget <= 0L) {
            0.0
          } else {
            spendRatio * (0.55 + 0.45 * fundingAdequacy)
          }
          val yearsSinceMaturation = elapsedYears - program.lagYears
          val maturityRamp = when (yearsSinceMaturation) {
            0 -> 0.75
            1 -> 1.00
            2 -> 1.15
            else -> 1.25
          }
          val variance = 0.94 + rng.nextDouble() * 0.12

          annualGdpDelta = roundTwoDecimals(
            (profile.gdpWeight * budgetScale * effectiveSpendMultiplier * synergyMultiplier * maturityRamp * variance)
              .coerceIn(0.0, 1.60)
          )
          annualProdDelta = roundTwoDecimals(
            (profile.productivityWeight * budgetScale * effectiveSpendMultiplier * synergyMultiplier * maturityRamp * variance)
              .coerceIn(0.0, 2.20)
          )
          annualExportDelta = roundTwoDecimals(
            (profile.exportWeight * budgetScale * effectiveSpendMultiplier * synergyMultiplier * maturityRamp * variance)
              .coerceIn(0.0, 2.80)
          )

          val matureYears = (program.durationYears - program.lagYears).coerceAtLeast(1)
          val localCostPerJob = profile.usdPerJob * fx * costScale
          val targetTotalJobs = if (newSpentBudget > 0L) {
            (newSpentBudget.toDouble() / localCostPerJob.coerceAtLeast(1_000.0)).coerceIn(25.0, 450_000.0)
          } else {
            0.0
          }
          annualJobsDelta = if (newSpentBudget > 0L) {
            ((targetTotalJobs / matureYears.toDouble()) * synergyMultiplier * (0.65 + 0.35 * fundingAdequacy) * maturityRamp)
              .roundToInt()
              .coerceAtLeast(10)
          } else {
            0
          }

          val regionCatchUpWeight = program.regionId?.let { regId ->
            val prosperity = country.regions.firstOrNull { it.id == regId }?.prosperityIndex ?: 1.0
            (1.30 - prosperity * 0.20).coerceIn(0.85, 1.40)
          } ?: if (profile.isRegionalFocused) 0.65 else 0.20

          regionalDevelopmentDelta += roundTwoDecimals(annualGdpDelta * regionCatchUpWeight)

          val existingSectorBoost = sectorBoostAccum[program.targetSector] ?: SectorTickBoost()
          sectorBoostAccum[program.targetSector] = SectorTickBoost(
            gdpBoost = existingSectorBoost.gdpBoost + annualGdpDelta,
            prodBoost = existingSectorBoost.prodBoost + annualProdDelta,
            exportBoost = existingSectorBoost.exportBoost + annualExportDelta,
            jobsBoost = existingSectorBoost.jobsBoost + annualJobsDelta,
          )
          program.regionId?.let { progRegion ->
            regionBoostAccum[progRegion] = (regionBoostAccum[progRegion] ?: 0.0) + annualGdpDelta
          }
        }

        activeGdpBoostPct += annualGdpDelta
        activeProductivityGainPct += annualProdDelta
        activeExportBoostPct += annualExportDelta
        activeJobsCreated += annualJobsDelta

        val nextGdpAccum = roundTwoDecimals(program.gdpImpactAccumulated + annualGdpDelta)
        val nextProdAccum = roundTwoDecimals(program.productivityGainPct + annualProdDelta)
        val nextExportAccum = roundTwoDecimals(program.exportBoostPct + annualExportDelta)
        val nextJobsCreated = program.jobsCreated + annualJobsDelta
        val isCompleted = elapsedYears >= program.durationYears
        val nextStatus = if (isCompleted) STATUS_COMPLETED else STATUS_ACTIVE

        if (elapsedYears == program.lagYears) {
          generatedEvents.add(
            buildIndustrialEvent(
              sequenceNo = seqNo++,
              date = date,
              title = "${program.name}: Maturation Phase Reached",
              description = "After a ${program.lagYears}-year buildout lag, ${program.name} entered productive maturity in ${program.targetSector}, generating +${annualGdpDelta}% GDP lift, +${annualProdDelta}% productivity, and $annualJobsDelta jobs.",
              deltaSummary = "GDP +${annualGdpDelta}%, Prod +${annualProdDelta}%, Jobs +$annualJobsDelta",
              isMajor = true,
              isPolitical = working.politicalProfile.isActiveInPolitics,
            )
          )
        }

        if (isCompleted) {
          generatedEvents.add(
            buildIndustrialEvent(
              sequenceNo = seqNo++,
              date = date,
              title = "${program.name}: Program Completed",
              description = "Completed ${program.durationYears}-year industrial program '${program.name}' (${country.currency.format(newSpentBudget)} disbursed; cumulative GDP impact +${nextGdpAccum}%, $nextJobsCreated jobs created).",
              deltaSummary = "Completed • Cumulative Jobs +$nextJobsCreated",
              isMajor = true,
              isPolitical = working.politicalProfile.isActiveInPolitics,
            )
          )
        }

        program.copy(
          spentBudget = newSpentBudget,
          gdpImpactAccumulated = nextGdpAccum,
          productivityGainPct = nextProdAccum,
          jobsCreated = nextJobsCreated,
          exportBoostPct = nextExportAccum,
          status = nextStatus,
        )
      }
    }

    // Grow IndustrialZones for the active country
    val zoneOutputBySector = mutableMapOf<String, Double>()
    val updatedZones = working.industrialZones.map { zone ->
      if (zone.countryId != country.id) {
        zone
      } else {
        val sectorBoost = sectorBoostAccum[zone.primarySector]?.gdpBoost ?: 0.0
        val regionBoost = zone.regionId?.let { regionBoostAccum[it] ?: 0.0 } ?: 0.0
        val totalSynergy = (sectorBoost + regionBoost).coerceIn(0.0, 2.5)

        val cycleGrowth = when (countryState.macroCycle) {
          MacroCycle.EXPANSION -> 1.065
          MacroCycle.STEADY -> 1.035
          MacroCycle.SLOWDOWN -> 0.995
          MacroCycle.RECESSION -> 0.972
        }
        val incentiveAttraction = (zone.taxIncentivePct.coerceIn(0.0, 40.0) / 100.0) * 0.14
        val infraDelta = when {
          regionBoost > 0.20 || sectorBoost > 0.25 -> 2
          countryState.macroCycle == MacroCycle.EXPANSION -> 1
          else -> 0
        }
        val nextInfraLevel = (zone.infrastructureLevel + infraDelta).coerceIn(25, 100)

        val rawTenantDelta = when (countryState.macroCycle) {
          MacroCycle.EXPANSION -> 3
          MacroCycle.STEADY -> 2
          MacroCycle.SLOWDOWN -> 0
          MacroCycle.RECESSION -> if (totalSynergy > 0.15) 1 else -1
        } + (totalSynergy * 3.0).roundToInt() + (zone.taxIncentivePct / 15.0).roundToInt()
        val nextTenants = (zone.tenantCompaniesCount + rawTenantDelta).coerceAtLeast(1)

        val tenantRatio = nextTenants.toDouble() / zone.tenantCompaniesCount.coerceAtLeast(1).toDouble()
        val jobsFromSynergy = (totalSynergy * 650.0).roundToInt()
        val nextEmployment = (
          (zone.employmentCount * (0.45 + 0.55 * tenantRatio) * (0.98 + rng.nextDouble() * 0.04)) + jobsFromSynergy
          ).roundToInt().coerceAtLeast(100)

        val outputGrowthFactor = cycleGrowth *
          (1.0 + incentiveAttraction + totalSynergy * 0.045) *
          (0.98 + rng.nextDouble() * 0.04)
        val nextOutputValue = (zone.annualOutputValue.toDouble() * outputGrowthFactor)
          .roundToLong()
          .coerceAtLeast(500_000L)

        val zoneGrowthPct = if (zone.annualOutputValue > 0L) {
          ((nextOutputValue - zone.annualOutputValue).toDouble() / zone.annualOutputValue.toDouble()) * 100.0
        } else {
          0.0
        }
        zoneOutputBySector[zone.primarySector] = (zoneOutputBySector[zone.primarySector] ?: 0.0) + zoneGrowthPct
        if (zone.regionId != null && zoneGrowthPct > 0.0) {
          regionalDevelopmentDelta += roundTwoDecimals((zoneGrowthPct * 0.025).coerceIn(0.0, 0.25))
        }

        zone.copy(
          infrastructureLevel = nextInfraLevel,
          tenantCompaniesCount = nextTenants,
          employmentCount = nextEmployment,
          annualOutputValue = nextOutputValue,
        )
      }
    }

    // Update IndustrialSectorMetrics for the active country
    val updatedSectors = working.industrialSectors.map { metric ->
      if (metric.countryId != country.id) {
        metric
      } else {
        val boost = sectorBoostAccum[metric.sectorName] ?: SectorTickBoost()
        val zoneGrowth = (zoneOutputBySector[metric.sectorName] ?: 0.0).coerceIn(-4.0, 12.0)
        val soeSectorProdShift = computeSoeSectorProductivitySignal(working, metric.sectorName)
        val privateSectorSignal = computePrivateBusinessSectorSignal(working, metric.sectorName)

        val cycleOutputShift = when (countryState.macroCycle) {
          MacroCycle.EXPANSION -> 2.1
          MacroCycle.STEADY -> 1.1
          MacroCycle.SLOWDOWN -> -0.6
          MacroCycle.RECESSION -> -2.0
        }
        val nextOutputIndex = roundTwoDecimals(
          (
            metric.outputIndex +
              cycleOutputShift +
              (boost.gdpBoost * 2.4) +
              (zoneGrowth * 0.25) +
              privateSectorSignal +
              (rng.nextDouble() - 0.5) * 0.6
            ).coerceIn(50.0, 260.0)
        )

        val baseProdDrift = when (countryState.macroCycle) {
          MacroCycle.EXPANSION -> 0.8
          MacroCycle.STEADY -> 0.5
          MacroCycle.SLOWDOWN -> 0.0
          MacroCycle.RECESSION -> -0.5
        }
        val nextProductivityIndex = roundTwoDecimals(
          (
            metric.productivityIndex +
              baseProdDrift +
              (boost.prodBoost * 1.45) +
              soeSectorProdShift +
              (rng.nextDouble() - 0.5) * 0.4
            ).coerceIn(50.0, 240.0)
        )

        val tradeOpennessAvg = working.diplomacyRelations
          .filter { it.countryAId == country.id || it.countryBId == country.id }
          .map { it.tradeOpennessScore }
          .takeIf { it.isNotEmpty() }
          ?.average()
          ?: countryState.diplomacyScore.toDouble()
        val tradeBias = ((tradeOpennessAvg - 65.0) * 0.04).coerceIn(-1.0, 1.2)
        val nextExportComp = roundTwoDecimals(
          (
            metric.exportCompetitiveness +
              tradeBias +
              (boost.exportBoost * 1.8) +
              (boost.prodBoost * 0.35) +
              (rng.nextDouble() - 0.5) * 0.4
            ).coerceIn(15.0, 100.0)
        )

        val empShift = (
          (boost.jobsBoost.toDouble() / 60_000.0).coerceIn(0.0, 0.35) +
            (zoneGrowth * 0.02).coerceIn(-0.08, 0.15)
          ).coerceIn(-0.20, 0.45)
        val nextEmploymentShare = roundTwoDecimals(
          (metric.employmentSharePct + empShift).coerceIn(1.5, 45.0)
        )

        metric.copy(
          outputIndex = nextOutputIndex,
          employmentSharePct = nextEmploymentShare,
          productivityIndex = nextProductivityIndex,
          exportCompetitiveness = nextExportComp,
          fiscalYear = currentYear,
        )
      }
    }

    val updatedSnapshot = working.copy(
      world = working.world.copy(
        rngState = rng.snapshot(),
        nextSequenceNo = seqNo,
      ),
      industrialPrograms = updatedPrograms,
      industrialZones = updatedZones,
      industrialSectors = updatedSectors,
      recentEvents = (working.recentEvents + generatedEvents).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = working.totalEventCount + generatedEvents.size,
    )

    return IndustrialAnnualOutcome(
      updatedSnapshot = updatedSnapshot,
      totalSpent = totalSpent,
      activeGdpBoostPct = roundTwoDecimals(activeGdpBoostPct),
      activeProductivityGainPct = roundTwoDecimals(activeProductivityGainPct),
      activeExportBoostPct = roundTwoDecimals(activeExportBoostPct),
      activeJobsCreated = activeJobsCreated,
      regionalDevelopmentDelta = roundTwoDecimals(regionalDevelopmentDelta),
      events = generatedEvents,
    )
  }

  // ── Internal Helpers ──────────────────────────────────────────────────────

  private data class SectorTickBoost(
    val gdpBoost: Double = 0.0,
    val prodBoost: Double = 0.0,
    val exportBoost: Double = 0.0,
    val jobsBoost: Int = 0,
  )

  private fun buildSeededSectorMetrics(
    country: CountryConfig,
    countryState: CountryRuntimeState,
    currentYear: Int,
  ): List<IndustrialSectorMetric> {
    val cycleOutputOffset = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 3.0
      MacroCycle.STEADY -> 0.5
      MacroCycle.SLOWDOWN -> -2.0
      MacroCycle.RECESSION -> -5.0
    }
    val baseShares = when (country.id) {
      CountryIds.INDIA -> mapOf(
        "MANUFACTURING" to 17.5,
        "TECHNOLOGY" to 9.5,
        "ENERGY" to 6.0,
        "LOGISTICS" to 10.5,
        "HEALTHCARE" to 5.8,
        "FINANCE" to 6.7,
      )
      CountryIds.UNITED_KINGDOM -> mapOf(
        "MANUFACTURING" to 10.0,
        "TECHNOLOGY" to 11.2,
        "ENERGY" to 5.5,
        "LOGISTICS" to 8.2,
        "HEALTHCARE" to 13.8,
        "FINANCE" to 13.5,
      )
      CountryIds.AUSTRALIA -> mapOf(
        "MANUFACTURING" to 8.5,
        "TECHNOLOGY" to 9.8,
        "ENERGY" to 8.5,
        "LOGISTICS" to 9.5,
        "HEALTHCARE" to 13.4,
        "FINANCE" to 11.0,
      )
      else -> mapOf(
        "MANUFACTURING" to 11.5,
        "TECHNOLOGY" to 12.2,
        "ENERGY" to 5.8,
        "LOGISTICS" to 8.5,
        "HEALTHCARE" to 14.2,
        "FINANCE" to 11.2,
      )
    }
    val baseProductivity = when (country.id) {
      CountryIds.INDIA -> mapOf(
        "MANUFACTURING" to 96.0,
        "TECHNOLOGY" to 110.0,
        "ENERGY" to 98.0,
        "LOGISTICS" to 93.0,
        "HEALTHCARE" to 95.0,
        "FINANCE" to 106.0,
      )
      CountryIds.UNITED_KINGDOM -> mapOf(
        "MANUFACTURING" to 103.0,
        "TECHNOLOGY" to 112.0,
        "ENERGY" to 105.0,
        "LOGISTICS" to 102.0,
        "HEALTHCARE" to 104.0,
        "FINANCE" to 116.0,
      )
      CountryIds.AUSTRALIA -> mapOf(
        "MANUFACTURING" to 102.0,
        "TECHNOLOGY" to 109.0,
        "ENERGY" to 108.0,
        "LOGISTICS" to 104.0,
        "HEALTHCARE" to 107.0,
        "FINANCE" to 112.0,
      )
      else -> mapOf(
        "MANUFACTURING" to 108.0,
        "TECHNOLOGY" to 120.0,
        "ENERGY" to 110.0,
        "LOGISTICS" to 106.0,
        "HEALTHCARE" to 107.0,
        "FINANCE" to 118.0,
      )
    }
    val baseExportComp = when (country.id) {
      CountryIds.INDIA -> mapOf(
        "MANUFACTURING" to 64.0,
        "TECHNOLOGY" to 78.0,
        "ENERGY" to 52.0,
        "LOGISTICS" to 58.0,
        "HEALTHCARE" to 68.0,
        "FINANCE" to 60.0,
      )
      CountryIds.UNITED_KINGDOM -> mapOf(
        "MANUFACTURING" to 66.0,
        "TECHNOLOGY" to 76.0,
        "ENERGY" to 63.0,
        "LOGISTICS" to 70.0,
        "HEALTHCARE" to 71.0,
        "FINANCE" to 86.0,
      )
      CountryIds.AUSTRALIA -> mapOf(
        "MANUFACTURING" to 58.0,
        "TECHNOLOGY" to 68.0,
        "ENERGY" to 79.0,
        "LOGISTICS" to 72.0,
        "HEALTHCARE" to 70.0,
        "FINANCE" to 75.0,
      )
      else -> mapOf(
        "MANUFACTURING" to 71.0,
        "TECHNOLOGY" to 88.0,
        "ENERGY" to 74.0,
        "LOGISTICS" to 73.0,
        "HEALTHCARE" to 76.0,
        "FINANCE" to 85.0,
      )
    }

    return SEEDED_SECTORS.mapIndexed { idx, sectorName ->
      IndustrialSectorMetric(
        id = (idx + 1).toLong(),
        countryId = country.id,
        sectorName = sectorName,
        outputIndex = roundTwoDecimals((baseProductivity.getValue(sectorName) + cycleOutputOffset).coerceIn(70.0, 140.0)),
        employmentSharePct = baseShares.getValue(sectorName),
        productivityIndex = baseProductivity.getValue(sectorName),
        exportCompetitiveness = baseExportComp.getValue(sectorName),
        fiscalYear = currentYear,
      )
    }
  }

  private fun estimateZoneSetupCapex(
    country: CountryConfig,
    primarySector: String,
    taxIncentivePct: Double,
  ): Long {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val sectorMultiplier = when (primarySector) {
      "TECHNOLOGY", "ENERGY", "HEALTHCARE" -> 1.20
      "MANUFACTURING", "LOGISTICS" -> 1.08
      else -> 1.00
    }
    val incentiveInfraPremium = 1.0 + (taxIncentivePct / 200.0)
    val usdBase = 32_000_000.0 * countryCostScale(country.id) * sectorMultiplier * incentiveInfraPremium
    return ((usdBase * fx / 10_000.0).roundToLong() * 10_000L).coerceAtLeast(100_000L)
  }

  private fun computeZoneSynergy(
    zones: List<IndustrialZone>,
    countryId: String,
    program: IndustrialProgram,
  ): Double {
    val countryZones = zones.filter { it.countryId == countryId }
    if (countryZones.isEmpty()) return 0.0
    var bonus = 0.0
    for (zone in countryZones) {
      val sectorMatch = zone.primarySector.equals(program.targetSector, ignoreCase = true)
      val regionMatch = program.regionId != null && zone.regionId == program.regionId
      bonus += when {
        sectorMatch && regionMatch -> 0.16
        sectorMatch -> 0.10
        regionMatch -> 0.08
        else -> 0.0
      }
    }
    return bonus.coerceAtMost(0.35)
  }

  private fun computeSectorSynergy(
    sectors: List<IndustrialSectorMetric>,
    countryId: String,
    targetSector: String,
  ): Double {
    val metric = sectors.firstOrNull {
      it.countryId == countryId && it.sectorName.equals(targetSector, ignoreCase = true)
    } ?: return 0.0
    return ((metric.productivityIndex - 100.0) / 250.0).coerceIn(-0.06, 0.14)
  }

  private fun computeSoeSynergy(
    snapshot: GameSnapshot,
    targetSector: String,
  ): Double {
    val matchingSoe = snapshot.publicEnterprises.filter {
      it.countryId == snapshot.countryConfig.id &&
        it.status == "ACTIVE" &&
        matchesSoeSector(it.sector, targetSector)
    }
    if (matchingSoe.isEmpty()) return 0.0
    val avgProd = matchingSoe.map { it.productivityIndex }.average()
    return if (avgProd >= 100.0) 0.08 else 0.03
  }

  private fun computeSoeSectorProductivitySignal(
    snapshot: GameSnapshot,
    sectorName: String,
  ): Double {
    val matching = snapshot.publicEnterprises.filter {
      it.countryId == snapshot.countryConfig.id &&
        it.status == "ACTIVE" &&
        matchesSoeSector(it.sector, sectorName)
    }
    if (matching.isEmpty()) return 0.0
    val avgProd = matching.map { it.productivityIndex }.average()
    return ((avgProd - 100.0) / 40.0).coerceIn(-0.6, 0.8)
  }

  private fun computePrivateBusinessSectorSignal(
    snapshot: GameSnapshot,
    sectorName: String,
  ): Double {
    val matching = snapshot.businesses.filter {
      it.countryId == snapshot.countryConfig.id &&
        it.status == BusinessEngine.STATUS_ACTIVE &&
        matchesBusinessSector(it.sector, sectorName)
    }
    if (matching.isEmpty()) return 0.0
    val profitableShare = matching.count { it.quarterlyProfit > 0L }.toDouble() / matching.size.toDouble()
    return ((profitableShare - 0.5) * 1.4).coerceIn(-0.6, 0.8)
  }

  private fun matchesSoeSector(soeSector: PublicEnterpriseSector, targetSector: String): Boolean =
    when (targetSector) {
      "ENERGY" -> soeSector == PublicEnterpriseSector.ENERGY || soeSector == PublicEnterpriseSector.WATER
      "MANUFACTURING" -> soeSector == PublicEnterpriseSector.MANUFACTURING || soeSector == PublicEnterpriseSector.STEEL
      "LOGISTICS" -> soeSector == PublicEnterpriseSector.LOGISTICS || soeSector == PublicEnterpriseSector.TRANSPORTATION
      "TECHNOLOGY" -> soeSector == PublicEnterpriseSector.TECHNOLOGY || soeSector == PublicEnterpriseSector.TELECOMMUNICATIONS
      "HEALTHCARE" -> soeSector == PublicEnterpriseSector.HEALTHCARE || soeSector == PublicEnterpriseSector.PHARMACEUTICALS
      "FINANCE" -> soeSector == PublicEnterpriseSector.BANKING || soeSector == PublicEnterpriseSector.INSURANCE
      else -> soeSector.name.equals(targetSector, ignoreCase = true)
    }

  private fun matchesBusinessSector(bizSector: BusinessSector, targetSector: String): Boolean =
    when (targetSector) {
      "LOGISTICS" -> bizSector == BusinessSector.TRANSPORTATION || bizSector == BusinessSector.RETAIL
      else -> bizSector.name.equals(targetSector, ignoreCase = true)
    }

  private fun normalizeSectorName(raw: String): String? {
    val cleaned = raw.trim().takeIf { it.isNotEmpty() } ?: return null
    val upper = cleaned.uppercase()
    SEEDED_SECTORS.firstOrNull { it == upper }?.let { return it }
    BusinessSector.entries.firstOrNull {
      it.name.equals(cleaned, ignoreCase = true) || it.label.equals(cleaned, ignoreCase = true)
    }?.let { return it.name }
    PublicEnterpriseSector.entries.firstOrNull {
      it.name.equals(cleaned, ignoreCase = true) || it.label.equals(cleaned, ignoreCase = true)
    }?.let { return it.name }
    return upper
  }

  private fun buildEligibleRecipientsSummary(
    focus: IndustrialProgramFocus,
    sector: String,
    regionName: String?,
  ): String {
    val scope = regionName ?: "Nationwide"
    return "$scope $sector enterprises, industrial zone tenants, and accredited suppliers (${focus.label})."
  }

  private fun buildObjectiveSummary(
    focus: IndustrialProgramFocus,
    sector: String,
    regionName: String?,
    durationYears: Int,
    lagYears: Int,
  ): String {
    val scope = regionName ?: "national economy"
    return "Scale $sector capacity and productivity across $scope via ${focus.label} over $durationYears years (${lagYears}-year buildout lag)."
  }

  private fun countryCostScale(countryId: String): Double = when (countryId) {
    CountryIds.INDIA -> 0.25
    CountryIds.UNITED_KINGDOM -> 0.85
    CountryIds.AUSTRALIA -> 0.82
    else -> 1.0
  }

  private fun buildIndustrialEvent(
    sequenceNo: Long,
    date: com.lifeverse.core.model.SimDate,
    title: String,
    description: String,
    deltaSummary: String,
    isMajor: Boolean,
    isPolitical: Boolean,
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
      deltaSummary = deltaSummary,
      isMajor = isMajor,
      isPolitical = isPolitical,
    )

  private fun roundTwoDecimals(value: Double): Double {
    if (!value.isFinite()) return 0.0
    return (value * 100.0).roundToLong() / 100.0
  }

  companion object {
    const val STATUS_ACTIVE = "ACTIVE"
    const val STATUS_COMPLETED = "COMPLETED"

    val SEEDED_SECTORS: List<String> = listOf(
      "MANUFACTURING",
      "TECHNOLOGY",
      "ENERGY",
      "LOGISTICS",
      "HEALTHCARE",
      "FINANCE",
    )

    val DURATION_YEARS_RANGE: IntRange = 1..15
    val TAX_INCENTIVE_RANGE: ClosedFloatingPointRange<Double> = 0.0..40.0

    private val INFRASTRUCTURE_FOCUSES = setOf(
      IndustrialProgramFocus.INFRASTRUCTURE_CORRIDOR,
      IndustrialProgramFocus.TRANSPORT_NETWORK,
      IndustrialProgramFocus.ENERGY_GRID,
    )
  }
}
