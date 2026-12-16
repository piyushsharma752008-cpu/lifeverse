package com.lifeverse.core.countries

import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.IndustrialZone
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.core.model.PensionPolicy
import com.lifeverse.core.model.PoliticalEconomyCatalog
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SalaryStructure
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.core.model.SubsidyProgram
import kotlin.math.roundToLong

/**
 * Country-specific constitutional rules, independent pay commissions, public-sector salary bands,
 * wage baselines, statutory pension rules, and initial state-owned enterprise seeds for
 * India (`IN`), United States (`US`), United Kingdom (`UK`), and Australia (`AU`).
 */
class DefaultPoliticalEconomyCatalog : PoliticalEconomyCatalog {

  private val rulesByCountry: Map<String, GovernmentGovernanceRule> = mapOf(
    CountryIds.INDIA to GovernmentGovernanceRule(
      countryId = CountryIds.INDIA,
      compensationCommissionIndependent = true,
      commissionName = "Central Pay Commission",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = true,
      nationalizationApprovalLabel = "Parliamentary Act & Fair Compensation (Article 300A)",
      nationalizationRequiresSupermajority = false,
      privatizationApprovalLabel = "Cabinet Committee on Economic Affairs & Parliament",
      selfPayRaiseBlocked = true,
      payReviewCycleYears = 5,
      baseConsumptionTaxRatePct = 14.0,
      baseCustomsDutyRatePct = 8.5,
    ),
    CountryIds.UNITED_STATES to GovernmentGovernanceRule(
      countryId = CountryIds.UNITED_STATES,
      compensationCommissionIndependent = true,
      commissionName = "Federal Salary & Ethics Review Board",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = false,
      nationalizationApprovalLabel = "Constitutional Takings Restriction (Private Nationalization Barred)",
      nationalizationRequiresSupermajority = true,
      privatizationApprovalLabel = "Congressional Authorization & Executive Signature",
      selfPayRaiseBlocked = true,
      payReviewCycleYears = 2,
      baseConsumptionTaxRatePct = 7.5,
      baseCustomsDutyRatePct = 4.8,
    ),
    CountryIds.UNITED_KINGDOM to GovernmentGovernanceRule(
      countryId = CountryIds.UNITED_KINGDOM,
      compensationCommissionIndependent = true,
      commissionName = "UK Pay Review Bodies & IPSA",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = true,
      nationalizationApprovalLabel = "Act of Parliament & Market-Value Compensation",
      nationalizationRequiresSupermajority = false,
      privatizationApprovalLabel = "HM Treasury Review & Parliamentary Consent",
      selfPayRaiseBlocked = true,
      payReviewCycleYears = 2,
      baseConsumptionTaxRatePct = 17.5,
      baseCustomsDutyRatePct = 5.2,
    ),
    CountryIds.AUSTRALIA to GovernmentGovernanceRule(
      countryId = CountryIds.AUSTRALIA,
      compensationCommissionIndependent = true,
      commissionName = "Remuneration Tribunal & Fair Work Commission",
      legislativeApprovalForBudget = true,
      nationalizationPermitted = true,
      nationalizationApprovalLabel = "Parliamentary Statute on Just Terms (Section 51(xxxi))",
      nationalizationRequiresSupermajority = true,
      privatizationApprovalLabel = "Federal Treasury & Senate Approval",
      selfPayRaiseBlocked = true,
      payReviewCycleYears = 2,
      baseConsumptionTaxRatePct = 10.0,
      baseCustomsDutyRatePct = 4.5,
    ),
  )

  override fun getGovernanceRule(countryId: String): GovernmentGovernanceRule =
    rulesByCountry[countryId.uppercase()] ?: rulesByCountry.getValue(CountryIds.UNITED_STATES)

  override fun getAllGovernanceRules(): List<GovernmentGovernanceRule> =
    rulesByCountry.values.toList()

  override fun seedSalaryStructures(country: CountryConfig, currentYear: Int): List<SalaryStructure> {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val scale = when (country.id) {
      CountryIds.INDIA -> 0.24 * fx
      CountryIds.UNITED_KINGDOM -> 0.85 * fx
      CountryIds.AUSTRALIA -> 0.92 * fx
      else -> 1.0 * fx
    }
    fun amt(usdEquivalent: Long): Long = ((usdEquivalent * scale / 100.0).roundToLong() * 100L).coerceAtLeast(1_000L)

    val specs = listOf(
      Triple(PublicServiceCategory.CIVIL_SERVANTS, "GS-10", "Administrative Civil Servant") to listOf(38_000L, 65_000L, 48_000L, 12.0, 8.0, 10.0, 1.5, 2.5, 22_000),
      Triple(PublicServiceCategory.SENIOR_BUREAUCRATS, "SES-2", "Senior Policy Administrator") to listOf(88_000L, 155_000L, 118_000L, 18.0, 12.0, 12.0, 1.0, 3.0, 2_200),
      Triple(PublicServiceCategory.GOVERNMENT_DOCTORS, "MED-4", "Public Hospital Physician") to listOf(95_000L, 210_000L, 140_000L, 22.0, 15.0, 12.0, 1.75, 3.5, 11_000),
      Triple(PublicServiceCategory.PUBLIC_TEACHERS, "EDU-7", "Public School Teacher & Lecturer") to listOf(34_000L, 78_000L, 50_000L, 10.0, 6.0, 11.0, 1.5, 2.5, 36_000),
      Triple(PublicServiceCategory.POLICE_EMERGENCY, "SEC-6", "Police & Emergency Responder") to listOf(42_000L, 88_000L, 58_000L, 16.0, 10.0, 13.0, 1.75, 2.8, 18_000),
      Triple(PublicServiceCategory.JUDGES_COURTS, "JUD-3", "Public Judge & Court Counsel") to listOf(92_000L, 195_000L, 135_000L, 15.0, 5.0, 14.0, 1.0, 2.2, 2_800),
      Triple(PublicServiceCategory.GOVT_ENGINEERS, "ENG-9", "Government Civil & Systems Engineer") to listOf(58_000L, 120_000L, 82_000L, 14.0, 10.0, 11.0, 1.5, 3.0, 7_500),
      Triple(PublicServiceCategory.INFRASTRUCTURE_STAFF, "INF-5", "Public Works & Grid Technician") to listOf(34_000L, 68_000L, 46_000L, 12.0, 8.0, 10.0, 1.6, 2.4, 15_000),
      Triple(PublicServiceCategory.SOE_EMPLOYEES, "SOE-6", "State Enterprise Specialist") to listOf(40_000L, 95_000L, 62_000L, 12.0, 14.0, 10.0, 1.5, 2.6, 20_000),
      Triple(PublicServiceCategory.MUNICIPAL_REGIONAL, "MUN-5", "Municipal & Regional Officer") to listOf(32_000L, 72_000L, 45_000L, 11.0, 7.0, 10.0, 1.5, 2.2, 24_000),
      Triple(PublicServiceCategory.MINISTERS_ELECTED, "ELC-1", "Minister & Elected Representative") to listOf(78_000L, 175_000L, 125_000L, 20.0, 0.0, 12.0, 1.0, 0.0, 650),
      Triple(
        PublicServiceCategory.COUNTRY_SPECIALIST,
        "CAD-1",
        when (country.id) {
          CountryIds.INDIA -> "All-India Administrative Cadre"
          CountryIds.UNITED_KINGDOM -> "Crown Civil Fast Stream"
          CountryIds.AUSTRALIA -> "Commonwealth SES Cadre"
          else -> "Federal Senior Executive Corps"
        },
      ) to listOf(72_000L, 145_000L, 102_000L, 18.0, 10.0, 12.0, 1.25, 3.0, 3_400),
    )

    return specs.map { (meta, nums) ->
      val (category, grade, title) = meta
      SalaryStructure(
        id = "${country.id}_${category.name}",
        countryId = country.id,
        category = category,
        gradeCode = grade,
        title = title,
        minBandAnnual = amt((nums[0] as Long)),
        maxBandAnnual = amt((nums[1] as Long)),
        baseAnnualSalary = amt((nums[2] as Long)),
        allowancePct = nums[3] as Double,
        bonusMaxPct = nums[4] as Double,
        pensionContributionPct = nums[5] as Double,
        overtimeMultiplier = nums[6] as Double,
        seniorityStepPct = nums[7] as Double,
        regionalCostMultiplier = 1.0,
        headcount = nums[8] as Int,
        lastReviewedYear = currentYear,
        requiresCommissionApproval = category == PublicServiceCategory.MINISTERS_ELECTED ||
          category == PublicServiceCategory.JUDGES_COURTS ||
          getGovernanceRule(country.id).compensationCommissionIndependent,
      )
    }
  }

  override fun seedPensionPolicy(country: CountryConfig, currentYear: Int): PensionPolicy {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val baseBudget = ((18_000_000_000.0 * fx) * when (country.id) {
      CountryIds.INDIA -> 0.16
      CountryIds.UNITED_KINGDOM -> 0.52
      CountryIds.AUSTRALIA -> 0.45
      else -> 1.0
    }).roundToLong()

    return PensionPolicy(
      id = "${country.id}_PENSION_BASE",
      countryId = country.id,
      name = when (country.id) {
        CountryIds.INDIA -> "National Civil Pension Scheme"
        CountryIds.UNITED_KINGDOM -> "UK State & Public Service Pension"
        CountryIds.AUSTRALIA -> "Commonwealth Superannuation Guarantee"
        else -> "Federal Public Retirement & Social Security"
      },
      eligibilityAge = country.retirementAge,
      replacementRatePct = when (country.id) {
        CountryIds.INDIA -> 48.0
        CountryIds.UNITED_KINGDOM -> 52.0
        CountryIds.AUSTRALIA -> 54.0
        else -> 50.0
      },
      employerContributionPct = 10.0,
      employeeContributionPct = 6.0,
      annualBudgetCost = baseBudget,
      lastUpdatedYear = currentYear,
    )
  }

  override fun seedMinimumWagePolicies(country: CountryConfig, currentYear: Int): List<MinimumWagePolicy> {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val scale = when (country.id) {
      CountryIds.INDIA -> 0.15 * fx
      CountryIds.UNITED_KINGDOM -> 0.95 * fx
      CountryIds.AUSTRALIA -> 1.05 * fx
      else -> 1.0 * fx
    }
    fun annual(usd: Long): Long = ((usd * scale / 100.0).roundToLong() * 100L).coerceAtLeast(1_200L)

    val natAnnual = annual(22_000L)
    val mfgAnnual = annual(25_000L)
    val techAnnual = annual(32_000L)
    val firstRegion = country.regions.firstOrNull()
    val metroAnnual = (natAnnual * 1.15).roundToLong()

    return buildList {
      add(
        MinimumWagePolicy(
          id = "${country.id}_WAGE_NATIONAL",
          countryId = country.id,
          regionId = null,
          sector = null,
          label = "National Baseline Minimum Wage",
          minimumMonthlyWage = natAnnual / 12L,
          minimumAnnualWage = natAnnual,
          overtimeMultiplier = 1.5,
          maxWeeklyHours = 44,
          employerContributionPct = 8.5,
          mandatoryPensionPct = 5.0,
          paidLeaveDays = 18,
          effectiveYear = currentYear,
          nextReviewYear = currentYear + 2,
        )
      )
      if (firstRegion != null) {
        add(
          MinimumWagePolicy(
            id = "${country.id}_WAGE_${firstRegion.id}",
            countryId = country.id,
            regionId = firstRegion.id,
            sector = null,
            label = "${firstRegion.name} Metro Living Wage",
            minimumMonthlyWage = metroAnnual / 12L,
            minimumAnnualWage = metroAnnual,
            overtimeMultiplier = 1.5,
            maxWeeklyHours = 42,
            employerContributionPct = 9.0,
            mandatoryPensionPct = 5.5,
            paidLeaveDays = 20,
            effectiveYear = currentYear,
            nextReviewYear = currentYear + 2,
          )
        )
      }
      add(
        MinimumWagePolicy(
          id = "${country.id}_WAGE_MFG",
          countryId = country.id,
          regionId = null,
          sector = "MANUFACTURING",
          label = "Manufacturing & Industrial Floor",
          minimumMonthlyWage = mfgAnnual / 12L,
          minimumAnnualWage = mfgAnnual,
          overtimeMultiplier = 1.75,
          maxWeeklyHours = 44,
          employerContributionPct = 9.5,
          mandatoryPensionPct = 6.0,
          paidLeaveDays = 20,
          effectiveYear = currentYear,
          nextReviewYear = currentYear + 2,
        )
      )
      add(
        MinimumWagePolicy(
          id = "${country.id}_WAGE_TECH",
          countryId = country.id,
          regionId = null,
          sector = "TECHNOLOGY",
          label = "Technology & Skilled Lab Floor",
          minimumMonthlyWage = techAnnual / 12L,
          minimumAnnualWage = techAnnual,
          overtimeMultiplier = 1.5,
          maxWeeklyHours = 40,
          employerContributionPct = 8.5,
          mandatoryPensionPct = 6.0,
          paidLeaveDays = 22,
          effectiveYear = currentYear,
          nextReviewYear = currentYear + 2,
        )
      )
    }
  }

  override fun seedPublicEnterprises(country: CountryConfig, currentYear: Int): List<PublicEnterprise> {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val scale = when (country.id) {
      CountryIds.INDIA -> 0.45 * fx
      CountryIds.UNITED_KINGDOM -> 0.85 * fx
      CountryIds.AUSTRALIA -> 0.80 * fx
      else -> 1.0 * fx
    }
    fun m(usdMillions: Long): Long = ((usdMillions * 1_000_000.0 * scale).roundToLong()).coerceAtLeast(5_000_000L)
    fun wage(usd: Long): Long = ((usd * scale * 0.65 / 100.0).roundToLong() * 100L).coerceAtLeast(1_500L)
    val primaryRegion = country.regions.firstOrNull()?.id

    return when (country.id) {
      CountryIds.INDIA -> listOf(
        PublicEnterprise(1L, country.id, primaryRegion, "Bharat Grid & Energy Corp", PublicEnterpriseSector.ENERGY, PublicOwnershipStructure.MAJORITY_STATE, 68.0, 32.0, "R. Krishnan", 74, "National power generation and renewable grid expansion", m(420), m(165), m(95), m(55), m(145), m(122), m(23), 8_500, wage(36_000), 104.0, 108.0, 38.0, 86, 1975, "ACTIVE"),
        PublicEnterprise(2L, country.id, primaryRegion, "Hindustan Rail & Freight", PublicEnterpriseSector.TRANSPORTATION, PublicOwnershipStructure.FULL_STATE, 100.0, 0.0, "M. Deshpande", 62, "Affordable national passenger & cargo transit", m(680), m(320), m(210), m(28), m(160), m(174), -m(14), 14_000, wage(30_000), 91.0, 102.0, 62.0, 94, 1951, "ACTIVE"),
        PublicEnterprise(3L, country.id, primaryRegion, "National Steel & Infra Works", PublicEnterpriseSector.STEEL, PublicOwnershipStructure.PUBLIC_CORPORATION, 75.0, 25.0, "V. Kulkarni", 69, "Domestic steel capacity for national infrastructure", m(310), m(140), m(88), m(34), m(118), m(110), m(8), 6_200, wage(33_000), 99.0, 103.0, 29.0, 72, 1964, "ACTIVE"),
      )
      CountryIds.UNITED_KINGDOM -> listOf(
        PublicEnterprise(1L, country.id, primaryRegion, "Great British Rail & Transit", PublicEnterpriseSector.TRANSPORTATION, PublicOwnershipStructure.PUBLIC_CORPORATION, 100.0, 0.0, "E. Hargreaves", 66, "Integrated regional rail & commuter reliability", m(520), m(240), m(150), m(30), m(138), m(146), -m(8), 9_400, wage(48_000), 95.0, 100.0, 54.0, 90, 1994, "ACTIVE"),
        PublicEnterprise(2L, country.id, primaryRegion, "Albion Clean Energy Ltd", PublicEnterpriseSector.ENERGY, PublicOwnershipStructure.JOINT_VENTURE, 51.0, 49.0, "D. Carmichael", 78, "Offshore wind & clean energy generation", m(390), m(130), m(72), m(62), m(132), m(112), m(20), 4_200, wage(56_000), 112.0, 110.0, 26.0, 82, 2018, "ACTIVE"),
      )
      CountryIds.AUSTRALIA -> listOf(
        PublicEnterprise(1L, country.id, primaryRegion, "Southern Cross Fibre & Telecom", PublicEnterpriseSector.TELECOMMUNICATIONS, PublicOwnershipStructure.FULL_STATE, 100.0, 0.0, "L. Callahan", 75, "National high-speed broadband & regional coverage", m(440), m(190), m(110), m(40), m(125), m(116), m(9), 4_800, wage(62_000), 107.0, 106.0, 48.0, 88, 2009, "ACTIVE"),
        PublicEnterprise(2L, country.id, primaryRegion, "Pacific Water & Hydro", PublicEnterpriseSector.WATER, PublicOwnershipStructure.MUNICIPAL_ENTERPRISE, 100.0, 0.0, "K. Gallagher", 71, "Metropolitan water security & hydro storage", m(310), m(115), m(68), m(29), m(88), m(84), m(4), 3_400, wage(58_000), 101.0, 102.0, 65.0, 93, 1988, "ACTIVE"),
      )
      else -> listOf(
        PublicEnterprise(1L, country.id, primaryRegion, "National Postal & Freight Service", PublicEnterpriseSector.LOGISTICS, PublicOwnershipStructure.PUBLIC_CORPORATION, 100.0, 0.0, "H. Caldwell", 63, "Universal national delivery and rural logistics", m(480), m(260), m(165), m(22), m(148), m(160), -m(12), 12_500, wage(52_000), 94.0, 99.0, 41.0, 92, 1971, "ACTIVE"),
        PublicEnterprise(2L, country.id, primaryRegion, "Tennessee Hydro & Grid Authority", PublicEnterpriseSector.ENERGY, PublicOwnershipStructure.FULL_STATE, 100.0, 0.0, "R. Mercer", 79, "Public hydroelectric & regional power resilience", m(360), m(125), m(70), m(58), m(126), m(104), m(22), 5_100, wage(64_000), 110.0, 109.0, 22.0, 85, 1933, "ACTIVE"),
      )
    }
  }

  override fun seedIndustrialZones(country: CountryConfig, currentYear: Int): List<IndustrialZone> {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val region = country.regions.firstOrNull()
    val secondRegion = country.regions.getOrNull(1) ?: region
    val baseOutput = (420_000_000.0 * fx).roundToLong()

    return listOfNotNull(
      region?.let {
        IndustrialZone(
          id = 1L,
          countryId = country.id,
          regionId = it.id,
          name = "${it.name} Advanced Tech & Manufacturing Corridor",
          primarySector = "TECHNOLOGY",
          infrastructureLevel = 72,
          tenantCompaniesCount = 48,
          employmentCount = 18_500,
          taxIncentivePct = 15.0,
          annualOutputValue = baseOutput,
          establishedYear = (currentYear - 6).coerceAtLeast(1990),
        )
      },
      secondRegion?.let {
        IndustrialZone(
          id = 2L,
          countryId = country.id,
          regionId = it.id,
          name = "${it.name} Export & Clean Logistics Hub",
          primarySector = "MANUFACTURING",
          infrastructureLevel = 66,
          tenantCompaniesCount = 34,
          employmentCount = 12_400,
          taxIncentivePct = 12.0,
          annualOutputValue = (baseOutput * 0.72).roundToLong(),
          establishedYear = (currentYear - 4).coerceAtLeast(1990),
        )
      },
    )
  }

  override fun seedSubsidyPrograms(country: CountryConfig, currentYear: Int): List<SubsidyProgram> {
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val scale = when (country.id) {
      CountryIds.INDIA -> 0.25 * fx
      CountryIds.UNITED_KINGDOM -> 0.55 * fx
      CountryIds.AUSTRALIA -> 0.50 * fx
      else -> 1.0 * fx
    }
    fun b(usdMillions: Long): Long = (usdMillions * 1_000_000.0 * scale).roundToLong().coerceAtLeast(500_000L)

    return listOf(
      SubsidyProgram(
        id = 1L,
        countryId = country.id,
        regionId = null,
        name = "${country.name} Small-Business Growth Grant",
        category = SubsidyCategory.SMALL_BUSINESS_GRANTS,
        eligibilityRule = "Private domestic businesses under 40 employees in active operation.",
        annualBudget = b(450),
        disbursedThisYear = 0L,
        totalDisbursed = 0L,
        durationYears = 5,
        startYear = currentYear,
        nextReviewYear = currentYear + 2,
        recipientCount = 1_250,
        outcomeScore = 64,
        isActive = true,
      ),
      SubsidyProgram(
        id = 2L,
        countryId = country.id,
        regionId = null,
        name = "${country.name} Clean Energy & Grid Subsidy",
        category = SubsidyCategory.ENERGY,
        eligibilityRule = "Energy & manufacturing firms reducing grid emissions and utility costs.",
        annualBudget = b(620),
        disbursedThisYear = 0L,
        totalDisbursed = 0L,
        durationYears = 6,
        startYear = currentYear,
        nextReviewYear = currentYear + 3,
        recipientCount = 320,
        outcomeScore = 68,
        isActive = true,
      ),
      SubsidyProgram(
        id = 3L,
        countryId = country.id,
        regionId = null,
        name = "${country.name} Working Household Cost Support",
        category = SubsidyCategory.HOUSEHOLD_SUPPORT,
        eligibilityRule = "Lower and working-class households during elevated living-cost periods.",
        annualBudget = b(750),
        disbursedThisYear = 0L,
        totalDisbursed = 0L,
        durationYears = 4,
        startYear = currentYear,
        nextReviewYear = currentYear + 2,
        recipientCount = 24_000,
        outcomeScore = 71,
        isActive = true,
      ),
    )
  }
}
