package com.lifeverse.core.engine

import com.lifeverse.core.engine.WagePolicyEngine.WageMacroEffects
import com.lifeverse.core.model.BudgetAllocation
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EconomicIndicatorSnapshot
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.SubsidyCategory
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Aggregated annual inputs fed into [EconomicConsequenceEngine.propagateAnnualConsequences]
 * from payroll, pension, subsidy, industrial policy, SOE, privatization/nationalization,
 * and minimum-wage simulations.
 */
data class EconomicTickInputs(
  val yearPayrollSpent: Long,
  val yearPensionSpent: Long,
  val yearSubsidySpent: Long,
  val yearIndustrialSpent: Long,
  val yearSoeDividends: Long,
  val yearSoeSupportSpent: Long,
  val yearAssetSales: Long,
  val wageMacroEffects: WageMacroEffects,
  val industrialGdpBoostPct: Double,
  val industrialProductivityGainPct: Double,
  val industrialJobsCreated: Int,
  val regionalDevDelta: Double,
  val soeCompetitivenessImpact: Double = 0.0,
  val transitionCompetitionDelta: Int = 0,
  val subsidyHouseholdSupportBoostPct: Double = 0.0,
  val subsidyBusinessProfitBoostPct: Double = 0.0,
  val rng: DeterministicRng,
)

/**
 * Pure-Kotlin Stage 4 macroeconomic consequence propagation engine.
 *
 * Interconnects fiscal spending, public debt, SOE competitiveness, industrial policy lags,
 * subsidies, market competition, and minimum-wage transmission into [CountryRuntimeState],
 * incumbent [PoliticalParty] popularity, and annual [EconomicIndicatorSnapshot] records
 * without naive single-factor heuristics.
 */
class EconomicConsequenceEngine(
  private val budgetEngine: BudgetEngine = BudgetEngine(),
) {

  /**
   * Propagates one year of interconnected economic and political consequences for the active country,
   * updating [GameSnapshot.countryState], [GameSnapshot.allCountriesState], incumbent party
   * popularity in [GameSnapshot.parties], and appending a new [EconomicIndicatorSnapshot].
   */
  fun propagateAnnualConsequences(
    snapshot: GameSnapshot,
    inputs: EconomicTickInputs,
  ): GameSnapshot {
    val country = snapshot.countryConfig
    val countryId = country.id
    val state = snapshot.countryState
    val currentYear = snapshot.world.currentDate.year
    val macroGdp = budgetEngine.estimateMacroGdp(snapshot).coerceAtLeast(1L)

    // 1. Resolve fiscal position (revenue, expenditure, deficit ratio, debt ratio)
    val activeBudget = snapshot.governmentBudgets.firstOrNull {
      it.countryId == countryId && it.fiscalYear == currentYear
    } ?: snapshot.governmentBudgets
      .filter { it.countryId == countryId }
      .maxByOrNull { it.fiscalYear }

    val activeRevenue = snapshot.governmentRevenues.firstOrNull {
      it.countryId == countryId && it.fiscalYear == currentYear
    } ?: snapshot.governmentRevenues
      .filter { it.countryId == countryId }
      .maxByOrNull { it.fiscalYear }

    val directPolicySpend = (
      inputs.yearPayrollSpent.coerceAtLeast(0L) +
        inputs.yearPensionSpent.coerceAtLeast(0L) +
        inputs.yearSubsidySpent.coerceAtLeast(0L) +
        inputs.yearIndustrialSpent.coerceAtLeast(0L) +
        inputs.yearSoeSupportSpent.coerceAtLeast(0L)
      )

    val taxRevenue = activeRevenue?.totalRevenue
      ?: activeBudget?.actualRevenue?.takeIf { it > 0L }
      ?: activeBudget?.projectedRevenue?.takeIf { it > 0L }
      ?: (
        budgetEngine.estimateProjectedRevenue(snapshot, macroGdp, budgetEngine.resolveGovernanceRule(snapshot)) +
          inputs.yearSoeDividends.coerceAtLeast(0L) +
          inputs.yearAssetSales.coerceAtLeast(0L)
        )

    val govExpenditure = when {
      activeBudget != null && activeBudget.actualExpenditure > 0L ->
        maxOf(activeBudget.actualExpenditure, directPolicySpend)
      activeBudget != null && activeBudget.approvedExpenditureCap > 0L ->
        maxOf(activeBudget.approvedExpenditureCap, directPolicySpend)
      else -> directPolicySpend
    }

    val publicDebt = snapshot.governmentDebt
      ?.takeIf { it.countryId == countryId }
      ?.totalPublicDebt
      ?: budgetEngine.estimateInitialPublicDebt(countryId, macroGdp)

    val deficitRatioPct = (((govExpenditure - taxRevenue).toDouble() / macroGdp.toDouble()) * 100.0)
      .coerceIn(-15.0, 25.0)
    val debtToGdpPct = ((publicDebt.toDouble() / macroGdp.toDouble()) * 100.0)
      .coerceIn(0.0, 250.0)

    val prevIndicator = snapshot.economicIndicators
      .filter { it.countryId == countryId }
      .maxByOrNull { it.fiscalYear }

    val countrySectors = snapshot.industrialSectors.filter { it.countryId == countryId }
    val countryZones = snapshot.industrialZones.filter { it.countryId == countryId }
    val countrySoe = snapshot.publicEnterprises.filter { it.countryId == countryId && it.status == "ACTIVE" }
    val countryBusinesses = snapshot.businesses.filter {
      it.countryId == countryId && it.status == BusinessEngine.STATUS_ACTIVE
    }

    // 2. Non-naive inflation transmission: wage cost-push offset by wage & industrial productivity
    val netWageCostPush = (
      inputs.wageMacroEffects.businessCostPressurePct -
        inputs.wageMacroEffects.productivityGainPct -
        inputs.industrialProductivityGainPct * 0.65
      ).coerceAtLeast(0.0)

    val activeEnergyAndHouseholdSubsidies = snapshot.subsidyPrograms
      .filter {
        it.countryId == countryId &&
          it.isActive &&
          (it.category == SubsidyCategory.ENERGY || it.category == SubsidyCategory.HOUSEHOLD_SUPPORT)
      }
      .sumOf { maxOf(it.disbursedThisYear, it.annualBudget) }
    val subsidyGdpSharePct = (
      (maxOf(activeEnergyAndHouseholdSubsidies, inputs.yearSubsidySpent).toDouble() / macroGdp.toDouble()) * 100.0
      ).coerceIn(0.0, 6.0)
    val energyHouseholdReliefPct = (
      (inputs.subsidyHouseholdSupportBoostPct * 0.09) +
        (subsidyGdpSharePct * 0.22)
      ).coerceIn(0.0, 1.6)

    // Output gap / MacroCycle + fiscal deficit interaction
    val cycleDemandPull = when (state.macroCycle) {
      MacroCycle.EXPANSION -> 0.45 + (deficitRatioPct.coerceAtLeast(0.0) * 0.16)
      MacroCycle.STEADY -> (deficitRatioPct - 3.5).coerceAtLeast(0.0) * 0.08
      MacroCycle.SLOWDOWN -> -0.35 + (deficitRatioPct - 5.0).coerceAtLeast(0.0) * 0.03
      MacroCycle.RECESSION -> -0.95 + (deficitRatioPct - 6.0).coerceAtLeast(0.0) * 0.02
    }
    val consumptionOverSupply = if (state.macroCycle == MacroCycle.RECESSION) {
      0.0
    } else {
      (
        (
          inputs.wageMacroEffects.consumptionBoostPct -
            inputs.wageMacroEffects.productivityGainPct -
            inputs.industrialProductivityGainPct
          ) * 0.055
        ).coerceIn(0.0, 1.0)
    }

    val globalInflationTrend = (
      country.baseInflationPct * 0.65 +
        (snapshot.world.inflationIndex - 1.0) * 1.10 +
        (snapshot.world.globalGdpGrowthPct - 2.8) * 0.12
      ).coerceIn(1.0, 11.0)

    val supplySideDisinflation = (
      inputs.industrialProductivityGainPct * 0.14 +
        inputs.soeCompetitivenessImpact.coerceAtLeast(0.0) * 0.05
      ).coerceIn(0.0, 1.1)

    val inflationNoise = (inputs.rng.nextDouble() - 0.5) * 0.30
    val nextInflationPct = roundTwoDecimals(
      (
        state.inflationPct * 0.56 +
          globalInflationTrend * 0.44 +
          (netWageCostPush * 0.055) +
          cycleDemandPull +
          consumptionOverSupply -
          energyHouseholdReliefPct -
          supplySideDisinflation +
          inflationNoise
        ).coerceIn(0.4, 22.0)
    )

    // 3. Productivity index
    val baseProductivity = prevIndicator?.productivityIndex
      ?: countrySectors.takeIf { it.isNotEmpty() }?.map { it.productivityIndex }?.average()
      ?: 100.0
    val cycleProdShift = when (state.macroCycle) {
      MacroCycle.EXPANSION -> 0.45
      MacroCycle.STEADY -> 0.20
      MacroCycle.SLOWDOWN -> -0.15
      MacroCycle.RECESSION -> -0.55
    }
    val educationHumanCapitalBonus = ((state.educationIndex - 74) * 0.035).coerceIn(-0.6, 0.8)
    val nextProductivityIndex = roundTwoDecimals(
      (
        baseProductivity +
          (inputs.wageMacroEffects.productivityGainPct * 0.45) +
          (inputs.industrialProductivityGainPct * 0.85) +
          (inputs.soeCompetitivenessImpact * 0.30) +
          educationHumanCapitalBonus +
          cycleProdShift
        ).coerceIn(60.0, 220.0)
    )

    // 4. GDP growth rate
    val cycleTargetGdp = when (state.macroCycle) {
      MacroCycle.EXPANSION -> country.baseGdpGrowthPct + 1.15
      MacroCycle.STEADY -> country.baseGdpGrowthPct
      MacroCycle.SLOWDOWN -> (country.baseGdpGrowthPct - 1.50).coerceAtLeast(0.3)
      MacroCycle.RECESSION -> -1.25
    }
    val demandLift = (
      inputs.wageMacroEffects.consumptionBoostPct * 0.13 +
        inputs.subsidyHouseholdSupportBoostPct * 0.08
      ).coerceIn(-1.5, 2.2)
    val productivityLift = (
      (inputs.wageMacroEffects.productivityGainPct + inputs.industrialProductivityGainPct) * 0.16
      ).coerceIn(-0.8, 2.4)
    val industrialBoost = inputs.industrialGdpBoostPct.coerceIn(0.0, 3.2)
    val fiscalImpulse = if (state.macroCycle == MacroCycle.RECESSION || state.macroCycle == MacroCycle.SLOWDOWN) {
      deficitRatioPct.coerceIn(-2.5, 6.0) * 0.16
    } else {
      (deficitRatioPct.coerceIn(-2.5, 6.0) * 0.06) - ((debtToGdpPct - 95.0).coerceAtLeast(0.0) * 0.015)
    }
    val enterpriseAndCompetitionLift = (
      inputs.subsidyBusinessProfitBoostPct * 0.08 +
        inputs.soeCompetitivenessImpact * 0.10 +
        inputs.transitionCompetitionDelta * 0.05
      ).coerceIn(-1.0, 1.8)
    val globalGrowthPull = (snapshot.world.globalGdpGrowthPct - 3.0) * 0.22
    val inflationAndCostDrag = ((nextInflationPct - 6.0).coerceAtLeast(0.0) * 0.14) + (netWageCostPush * 0.045)
    val gdpNoise = (inputs.rng.nextDouble() - 0.5) * 0.35

    val nextGdpGrowthPct = roundTwoDecimals(
      (
        state.gdpGrowthPct * 0.35 +
          cycleTargetGdp * 0.65 +
          demandLift +
          productivityLift +
          industrialBoost +
          fiscalImpulse +
          enterpriseAndCompetitionLift +
          globalGrowthPull -
          inflationAndCostDrag +
          gdpNoise
        ).coerceIn(-5.5, 12.5)
    )

    // 5. Employment & unemployment
    val popMillions = state.populationMillions.takeIf { it > 0.0 }
      ?: country.regions.sumOf { it.populationMillions }.coerceAtLeast(25.0)
    val laborForceWorkers = (popMillions * 480_000.0).coerceAtLeast(1_000_000.0)
    val industrialJobsReductionPct = (
      (inputs.industrialJobsCreated.coerceAtLeast(0).toDouble() / laborForceWorkers) * 100.0 * 3.5
      ).coerceIn(0.0, 2.5)
    val okunShift = (country.baseGdpGrowthPct - nextGdpGrowthPct) * 0.28
    val wageEmploymentShift = -(inputs.wageMacroEffects.employmentElasticityDeltaPct * 0.22)
    val businessRetentionBuffer = (
      inputs.subsidyBusinessProfitBoostPct * 0.06 +
        inputs.soeCompetitivenessImpact.coerceAtLeast(0.0) * 0.03
      ).coerceIn(0.0, 0.6)
    val unempNoise = (inputs.rng.nextDouble() - 0.5) * 0.22

    val nextUnemploymentPct = roundTwoDecimals(
      (
        state.unemploymentPct * 0.60 +
          country.baseUnemploymentPct * 0.40 +
          okunShift +
          wageEmploymentShift -
          industrialJobsReductionPct -
          businessRetentionBuffer +
          unempNoise
        ).coerceIn(1.8, 24.0)
    )
    val employmentRatePct = roundTwoDecimals((100.0 - nextUnemploymentPct).coerceIn(72.0, 98.5))

    // 6. Average household income & consumption index
    val baseHouseholdIncome = prevIndicator?.avgHouseholdIncome?.takeIf { it > 0L }
      ?: computeInitialHouseholdIncome(country, inputs.wageMacroEffects.avgMinimumAnnualWage)
    val growthIncomePct = ((nextGdpGrowthPct - 1.5) * 0.35).coerceIn(-3.5, 4.5)
    val jobMarketIncomePct = ((state.unemploymentPct - nextUnemploymentPct) * 0.45).coerceIn(-2.5, 2.5)
    val inflationPassThroughPct = (nextInflationPct * 0.30).coerceIn(0.0, 5.0)
    val incomeChangeRate = (
      (
        inputs.wageMacroEffects.householdIncomeBoostPct * 0.45 +
          inputs.subsidyHouseholdSupportBoostPct * 0.35 +
          growthIncomePct +
          jobMarketIncomePct +
          inflationPassThroughPct
        ) / 100.0
      ).coerceIn(-0.12, 0.18)
    val nextAvgHouseholdIncome = (baseHouseholdIncome.toDouble() * (1.0 + incomeChangeRate))
      .roundToLong()
      .coerceAtLeast(1_000L)

    val baseConsumption = prevIndicator?.consumptionIndex ?: 100.0
    val targetConsumption = (
      100.0 +
        (nextGdpGrowthPct - country.baseGdpGrowthPct) * 1.35 +
        inputs.wageMacroEffects.consumptionBoostPct * 0.55 +
        inputs.subsidyHouseholdSupportBoostPct * 0.65 -
        (nextInflationPct - country.baseInflationPct).coerceAtLeast(0.0) * 0.80 -
        (nextUnemploymentPct - country.baseUnemploymentPct) * 1.05
      ).coerceIn(60.0, 170.0)
    val nextConsumptionIndex = roundTwoDecimals(
      (baseConsumption * 0.55 + targetConsumption * 0.45).coerceIn(60.0, 170.0)
    )

    // 7. Business profitability & market competition indices
    val baseProfitability = prevIndicator?.businessProfitabilityIndex ?: 100.0
    val privateMarginSignal = computePrivateBusinessProfitSignal(countryBusinesses)
    val targetProfitability = (
      100.0 +
        (nextGdpGrowthPct - country.baseGdpGrowthPct) * 1.30 +
        inputs.wageMacroEffects.consumptionBoostPct * 0.30 +
        inputs.industrialProductivityGainPct * 0.70 +
        inputs.wageMacroEffects.productivityGainPct * 0.50 +
        inputs.subsidyBusinessProfitBoostPct * 0.85 -
        (netWageCostPush * 0.55) -
        ((country.corporateTaxRatePct - 24.0) * 0.25) +
        privateMarginSignal
      ).coerceIn(50.0, 175.0)
    val nextBusinessProfitabilityIndex = roundTwoDecimals(
      (baseProfitability * 0.55 + targetProfitability * 0.45).coerceIn(50.0, 175.0)
    )

    val baseCompetition = prevIndicator?.competitionIndex ?: computeBaselineCompetitionIndex(countrySoe)
    val zoneEcosystemLift = (countryZones.sumOf { it.tenantCompaniesCount }.toDouble() / 45.0)
      .coerceIn(0.0, 3.5) * 0.35
    val soeConcentrationDrag = if (countrySoe.isNotEmpty()) {
      ((countrySoe.map { it.marketSharePct }.average() - 52.0).coerceAtLeast(0.0) * 0.12)
    } else {
      0.0
    }
    val nextCompetitionIndex = roundTwoDecimals(
      (
        baseCompetition +
          (inputs.transitionCompetitionDelta * 1.60) +
          (inputs.soeCompetitivenessImpact * 0.40) +
          zoneEcosystemLift -
          soeConcentrationDrag
        ).coerceIn(20.0, 98.0)
    )

    // 8. Regional disparity index (lower = more balanced regional development)
    val baseDisparity = prevIndicator?.regionalDisparityIndex ?: computeInitialRegionalDisparity(country)
    val regionalSubsidyRelief = snapshot.subsidyPrograms
      .filter { it.countryId == countryId && it.isActive && it.category == SubsidyCategory.REGIONAL_DEVELOPMENT }
      .sumOf { maxOf(it.disbursedThisYear, it.annualBudget) }
      .let { spend -> ((spend.toDouble() / macroGdp.toDouble()) * 100.0 * 0.45).coerceIn(0.0, 1.2) }
    val cycleDisparityDrift = when (state.macroCycle) {
      MacroCycle.EXPANSION -> -0.10
      MacroCycle.STEADY -> 0.0
      MacroCycle.SLOWDOWN -> 0.20
      MacroCycle.RECESSION -> 0.45
    }
    val nextRegionalDisparityIndex = roundTwoDecimals(
      (baseDisparity - (inputs.regionalDevDelta * 0.90) - regionalSubsidyRelief + cycleDisparityDrift)
        .coerceIn(8.0, 85.0)
    )

    // 9. Healthcare & education indices from departmental allocations
    val activeAllocs = resolveActiveAllocations(snapshot, countryId, currentYear)
    val totalAllocAmount = activeAllocs.sumOf { it.allocatedAmount }.coerceAtLeast(1L)
    val nextHealthcareIndex = computeUpdatedServiceIndex(
      currentIndex = state.healthcareIndex,
      alloc = activeAllocs.firstOrNull { it.department == BudgetDepartment.HEALTHCARE },
      totalBudget = totalAllocAmount,
      macroGdp = macroGdp,
      highSharePct = 17.0,
      highGdpPct = 4.3,
      lowSharePct = 6.5,
    )
    val nextEducationIndex = computeUpdatedServiceIndex(
      currentIndex = state.educationIndex,
      alloc = activeAllocs.firstOrNull { it.department == BudgetDepartment.EDUCATION },
      totalBudget = totalAllocAmount,
      macroGdp = macroGdp,
      highSharePct = 13.0,
      highGdpPct = 3.2,
      lowSharePct = 5.5,
    )

    // 10. Public approval & incumbent party popularity shift
    val realIncomeDeltaPct = (incomeChangeRate * 100.0) - (nextInflationPct * 0.40)
    val jobApprovalSignal = (state.unemploymentPct - nextUnemploymentPct) * 1.40
    val growthApprovalSignal = (nextGdpGrowthPct - country.baseGdpGrowthPct) * 0.55
    val inflationPain = -(nextInflationPct - 4.5).coerceAtLeast(0.0) * 0.65
    val householdReliefFeelgood = (inputs.subsidyHouseholdSupportBoostPct * 0.25).coerceIn(0.0, 2.0)
    val fiscalAnxiety = if (deficitRatioPct > 8.0) {
      -((deficitRatioPct - 8.0) * 0.35).coerceAtMost(2.5)
    } else {
      0.0
    }
    val publicServiceGain = (
      (nextHealthcareIndex - state.healthcareIndex) +
        (nextEducationIndex - state.educationIndex)
      ) * 0.75

    val publicApprovalDelta = (
      realIncomeDeltaPct * 0.45 +
        jobApprovalSignal +
        growthApprovalSignal +
        inflationPain +
        householdReliefFeelgood +
        fiscalAnxiety +
        publicServiceGain
      ).roundToInt().coerceIn(-8, 8)

    val nextApproval = (state.governmentApproval + publicApprovalDelta).coerceIn(10, 90)

    val updatedCountryState = state.copy(
      gdpGrowthPct = nextGdpGrowthPct,
      inflationPct = nextInflationPct,
      unemploymentPct = nextUnemploymentPct,
      governmentApproval = nextApproval,
      healthcareIndex = nextHealthcareIndex,
      educationIndex = nextEducationIndex,
    )
    val updatedAllCountries = budgetEngine.syncActiveCountryState(snapshot.allCountriesState, updatedCountryState)

    val updatedParties = shiftIncumbentPartyPopularity(
      parties = snapshot.parties,
      countryId = countryId,
      rulingPartyId = updatedCountryState.rulingPartyId,
      approvalDelta = publicApprovalDelta,
    )

    val nextIndicatorId = (snapshot.economicIndicators.maxOfOrNull { it.id } ?: 0L) + 1L
    val indicatorSnapshot = EconomicIndicatorSnapshot(
      id = nextIndicatorId,
      countryId = countryId,
      fiscalYear = currentYear,
      employmentRatePct = employmentRatePct,
      unemploymentRatePct = nextUnemploymentPct,
      avgHouseholdIncome = nextAvgHouseholdIncome,
      consumptionIndex = nextConsumptionIndex,
      productivityIndex = nextProductivityIndex,
      inflationPct = nextInflationPct,
      gdpGrowthPct = nextGdpGrowthPct,
      taxRevenue = taxRevenue,
      govExpenditure = govExpenditure,
      publicDebt = publicDebt,
      businessProfitabilityIndex = nextBusinessProfitabilityIndex,
      competitionIndex = nextCompetitionIndex,
      regionalDisparityIndex = nextRegionalDisparityIndex,
      publicApproval = nextApproval,
    )

    return snapshot.copy(
      countryState = updatedCountryState,
      allCountriesState = updatedAllCountries,
      parties = updatedParties,
      economicIndicators = snapshot.economicIndicators + indicatorSnapshot,
    )
  }

  // ── Internal Helpers ──────────────────────────────────────────────────────

  private fun computeInitialHouseholdIncome(
    country: CountryConfig,
    avgMinimumAnnualWage: Long,
  ): Long {
    if (avgMinimumAnnualWage > 0L) {
      val multiplier = when (country.id) {
        CountryIds.INDIA -> 2.15
        CountryIds.UNITED_KINGDOM -> 2.25
        CountryIds.AUSTRALIA -> 2.30
        else -> 2.40
      }
      return (avgMinimumAnnualWage.toDouble() * multiplier).roundToLong().coerceAtLeast(5_000L)
    }
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val usdIncome = when (country.id) {
      CountryIds.INDIA -> 6_500.0
      CountryIds.UNITED_KINGDOM -> 44_000.0
      CountryIds.AUSTRALIA -> 52_000.0
      else -> 54_000.0
    }
    return (usdIncome * fx).roundToLong().coerceAtLeast(5_000L)
  }

  private fun computePrivateBusinessProfitSignal(businesses: List<BusinessRecord>): Double {
    if (businesses.isEmpty()) return 0.0
    val profitableRatio = businesses.count { it.quarterlyProfit > 0L }.toDouble() / businesses.size.toDouble()
    return ((profitableRatio - 0.5) * 4.0).coerceIn(-2.0, 2.0)
  }

  private fun computeBaselineCompetitionIndex(soes: List<PublicEnterprise>): Double {
    if (soes.isEmpty()) return 68.0
    val avgMarketShare = soes.map { it.marketSharePct }.average()
    return (78.0 - (avgMarketShare * 0.25)).coerceIn(40.0, 82.0)
  }

  private fun computeInitialRegionalDisparity(country: CountryConfig): Double {
    if (country.regions.size <= 1) return 26.0
    val prosperities = country.regions.map { it.prosperityIndex }
    val spread = (prosperities.maxOrNull() ?: 1.0) - (prosperities.minOrNull() ?: 1.0)
    return (22.0 + spread * 42.0).coerceIn(16.0, 62.0)
  }

  private fun resolveActiveAllocations(
    snapshot: GameSnapshot,
    countryId: String,
    currentYear: Int,
  ): List<BudgetAllocation> {
    val currentYearAllocs = snapshot.budgetAllocations.filter {
      it.countryId == countryId && it.fiscalYear == currentYear
    }
    if (currentYearAllocs.isNotEmpty()) return currentYearAllocs
    val latestYear = snapshot.budgetAllocations
      .filter { it.countryId == countryId }
      .maxOfOrNull { it.fiscalYear } ?: return emptyList()
    return snapshot.budgetAllocations.filter {
      it.countryId == countryId && it.fiscalYear == latestYear
    }
  }

  private fun computeUpdatedServiceIndex(
    currentIndex: Int,
    alloc: BudgetAllocation?,
    totalBudget: Long,
    macroGdp: Long,
    highSharePct: Double,
    highGdpPct: Double,
    lowSharePct: Double,
  ): Int {
    if (alloc == null || alloc.allocatedAmount <= 0L || totalBudget <= 0L) {
      return currentIndex.coerceIn(35, 99)
    }
    val effectiveSpend = maxOf(alloc.spentAmount, (alloc.allocatedAmount * 0.90).roundToLong())
    val sharePct = (alloc.allocatedAmount.toDouble() / totalBudget.toDouble()) * 100.0
    val gdpSharePct = (effectiveSpend.toDouble() / macroGdp.toDouble()) * 100.0
    val delta = when {
      sharePct >= highSharePct || gdpSharePct >= highGdpPct -> 1
      sharePct < lowSharePct -> -1
      else -> 0
    }
    return (currentIndex + delta).coerceIn(35, 99)
  }

  private fun shiftIncumbentPartyPopularity(
    parties: List<PoliticalParty>,
    countryId: String,
    rulingPartyId: String?,
    approvalDelta: Int,
  ): List<PoliticalParty> {
    if (approvalDelta == 0) return parties
    val countryParties = parties.filter { it.countryId == countryId }
    if (countryParties.isEmpty()) return parties

    val incumbent = countryParties.firstOrNull { it.id == rulingPartyId }
      ?: countryParties.firstOrNull { it.isRuling }
      ?: return parties

    val shiftPct = (approvalDelta * 0.35).coerceIn(-2.5, 2.5)
    val raw = countryParties.map { party ->
      if (party.id == incumbent.id) {
        (party.popularityPct + shiftPct).coerceIn(5.0, 75.0)
      } else {
        party.popularityPct.coerceIn(2.0, 75.0)
      }
    }
    val total = raw.sum().coerceAtLeast(1.0)
    val normalizedById = countryParties.mapIndexed { idx, party ->
      party.id to roundTwoDecimals((raw[idx] / total) * 100.0)
    }.toMap()

    return parties.map { party ->
      normalizedById[party.id]?.let { newPop -> party.copy(popularityPct = newPop) } ?: party
    }
  }

  private fun roundTwoDecimals(value: Double): Double {
    if (!value.isFinite()) return 0.0
    return (value * 100.0).roundToLong() / 100.0
  }
}
