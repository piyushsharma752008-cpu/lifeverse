package com.lifeverse.core.model

import kotlinx.serialization.Serializable

// ── Core Political Campaigns & Constitutional Rules ──────────────────────────

@Serializable
data class PoliticalCampaignState(
  val electionId: Long,
  val targetOfficeId: String,
  val targetOfficeTitle: String,
  val partyId: String?,
  val campaignBudget: Long,
  val pollSharePct: Double,
  val debateScore: Int,
  val mediaCoverage: Int,
  val volunteersCount: Int,
  val slogan: String,
  val platformEconomic: Int,
  val platformSocial: Int,
  val electionYear: Int,
)

@Serializable
data class GovernmentGovernanceRule(
  val countryId: String,
  val compensationCommissionIndependent: Boolean,
  val commissionName: String,
  val legislativeApprovalForBudget: Boolean,
  val nationalizationPermitted: Boolean,
  val nationalizationApprovalLabel: String,
  val nationalizationRequiresSupermajority: Boolean,
  val privatizationApprovalLabel: String,
  val selfPayRaiseBlocked: Boolean = true,
  val payReviewCycleYears: Int = 3,
  val baseConsumptionTaxRatePct: Double = 10.0,
  val baseCustomsDutyRatePct: Double = 6.0,
)

// ── 1. Compensation & Public-Sector Salaries ─────────────────────────────────

@Serializable
enum class PublicServiceCategory(val label: String) {
  CIVIL_SERVANTS("Civil Servants"),
  SENIOR_BUREAUCRATS("Senior Bureaucrats & Administrators"),
  GOVERNMENT_DOCTORS("Government Doctors & Healthcare"),
  PUBLIC_TEACHERS("Public Teachers & Professors"),
  POLICE_EMERGENCY("Police & Emergency Services"),
  JUDGES_COURTS("Judges & Court Staff"),
  GOVT_ENGINEERS("Government Engineers & Technicians"),
  INFRASTRUCTURE_STAFF("Public Infrastructure Staff"),
  SOE_EMPLOYEES("Public Enterprise Employees"),
  MUNICIPAL_REGIONAL("Municipal & Regional Employees"),
  MINISTERS_ELECTED("Ministers & Elected Representatives"),
  COUNTRY_SPECIALIST("Country-Specific Public Officers"),
}

@Serializable
data class SalaryStructure(
  val id: String,
  val countryId: String,
  val category: PublicServiceCategory,
  val gradeCode: String,
  val title: String,
  val minBandAnnual: Long,
  val maxBandAnnual: Long,
  val baseAnnualSalary: Long,
  val allowancePct: Double,
  val bonusMaxPct: Double,
  val pensionContributionPct: Double,
  val overtimeMultiplier: Double,
  val seniorityStepPct: Double,
  val regionalCostMultiplier: Double,
  val headcount: Int,
  val lastReviewedYear: Int,
  val requiresCommissionApproval: Boolean,
) {
  fun effectiveAnnualCompensationPerEmployee(): Long {
    val base = (baseAnnualSalary * regionalCostMultiplier).toLong()
    val allowance = (base * allowancePct / 100.0).toLong()
    val bonus = (base * (bonusMaxPct * 0.4) / 100.0).toLong()
    val pension = (base * pensionContributionPct / 100.0).toLong()
    return (base + allowance + bonus + pension).coerceAtLeast(0L)
  }

  fun totalAnnualPayrollCost(): Long = effectiveAnnualCompensationPerEmployee() * headcount.toLong()
}

@Serializable
data class PublicEmployeeCompensationRecord(
  val id: Long,
  val characterId: Long,
  val countryId: String,
  val regionId: String,
  val salaryStructureId: String,
  val gradeCode: String,
  val monthlySalary: Long,
  val annualSalary: Long,
  val allowancesAnnual: Long,
  val bonusesAnnual: Long,
  val overtimeAnnual: Long,
  val pensionAccruedAnnual: Long,
  val performanceRating: Int,
  val seniorityYears: Int,
  val effectiveYear: Int,
)

@Serializable
data class PublicPayCommissionProposal(
  val id: Long,
  val countryId: String,
  val proposedByCharId: Long,
  val proposerOfficeTitle: String,
  val targetCategory: PublicServiceCategory,
  val proposedAdjustmentPct: Double,
  val status: String,
  val commissionReviewNotes: String,
  val fiscalCostAnnual: Long,
  val proposedYear: Int,
  val resolvedYear: Int?,
)

@Serializable
data class PensionPolicy(
  val id: String,
  val countryId: String,
  val name: String,
  val eligibilityAge: Int,
  val replacementRatePct: Double,
  val employerContributionPct: Double,
  val employeeContributionPct: Double,
  val annualBudgetCost: Long,
  val lastUpdatedYear: Int,
)

// ── 2. National Wage & Labour Policy ─────────────────────────────────────────

@Serializable
data class MinimumWagePolicy(
  val id: String,
  val countryId: String,
  val regionId: String?,
  val sector: String?,
  val label: String,
  val minimumMonthlyWage: Long,
  val minimumAnnualWage: Long,
  val overtimeMultiplier: Double,
  val maxWeeklyHours: Int,
  val employerContributionPct: Double,
  val mandatoryPensionPct: Double,
  val paidLeaveDays: Int,
  val effectiveYear: Int,
  val nextReviewYear: Int,
)

// ── 3. Treasury & National Budget ────────────────────────────────────────────

@Serializable
enum class BudgetDepartment(val label: String) {
  PUBLIC_PAYROLL("Public Payroll"),
  PENSIONS("Public Pensions"),
  HEALTHCARE("Healthcare"),
  EDUCATION("Education"),
  INFRASTRUCTURE("Infrastructure"),
  SUBSIDIES("Subsidies"),
  GRANTS("Grants"),
  PUBLIC_INVESTMENTS("Public Investments"),
  SOE_SUPPORT("SOE Capital & Support"),
  DEBT_SERVICE("Public Debt Interest"),
  DEFENSE_ADMIN("Administration & Justice"),
}

@Serializable
data class GovernmentBudget(
  val id: Long,
  val countryId: String,
  val fiscalYear: Int,
  val status: String,
  val projectedRevenue: Long,
  val actualRevenue: Long,
  val approvedExpenditureCap: Long,
  val actualExpenditure: Long,
  val surplusOrDeficit: Long,
  val approvedByLegislature: Boolean,
  val multiYearProjectionNote: String,
)

@Serializable
data class BudgetAllocation(
  val id: Long,
  val budgetId: Long,
  val countryId: String,
  val fiscalYear: Int,
  val department: BudgetDepartment,
  val allocatedAmount: Long,
  val spentAmount: Long,
  val multiYearTargetPct: Double,
) {
  val remainingBudget: Long get() = (allocatedAmount - spentAmount).coerceAtLeast(0L)
}

@Serializable
data class GovernmentRevenueRecord(
  val id: Long,
  val countryId: String,
  val fiscalYear: Int,
  val incomeTax: Long,
  val corporateTax: Long,
  val consumptionTax: Long,
  val customsDuties: Long,
  val soeDividends: Long,
  val serviceFees: Long,
  val assetSales: Long,
  val totalRevenue: Long,
)

@Serializable
data class GovernmentDebtRecord(
  val id: Long,
  val countryId: String,
  val totalPublicDebt: Long,
  val annualInterestRatePct: Double,
  val annualDebtService: Long,
  val creditRating: String,
  val bondYieldPct: Double,
  val deficitThisYear: Long,
  val fiscalYear: Int,
)

// ── 4. State-Owned Enterprises (SOEs) ────────────────────────────────────────

@Serializable
enum class PublicEnterpriseSector(val label: String) {
  ENERGY("Energy & Power"),
  MINING("Mining & Minerals"),
  STEEL("Steel & Metals"),
  TRANSPORTATION("Public Transportation"),
  TELECOMMUNICATIONS("Telecommunications"),
  BANKING("Public Banking"),
  INSURANCE("National Insurance"),
  HEALTHCARE("Public Healthcare"),
  PHARMACEUTICALS("Pharmaceuticals"),
  AGRICULTURE("Agriculture & Grain"),
  FOOD_PROCESSING("Food Processing"),
  MANUFACTURING("Heavy Manufacturing"),
  TECHNOLOGY("Public Technology & AI"),
  CONSTRUCTION("Civil Construction"),
  HOUSING("Social Housing"),
  WATER("Water & Utilities"),
  LOGISTICS("Ports & Logistics"),
}

@Serializable
enum class PublicOwnershipStructure(val label: String, val defaultGovPct: Double) {
  FULL_STATE("Full State Ownership", 100.0),
  MAJORITY_STATE("Majority State Ownership", 65.0),
  MINORITY_STATE("Minority State Stake", 30.0),
  JOINT_VENTURE("Public-Private Joint Venture", 50.0),
  MUNICIPAL_ENTERPRISE("Municipal Enterprise", 100.0),
  PUBLIC_CORPORATION("Statutory Public Corporation", 100.0),
}

@Serializable
data class PublicEnterprise(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val name: String,
  val sector: PublicEnterpriseSector,
  val ownershipStructure: PublicOwnershipStructure,
  val governmentOwnershipPct: Double,
  val privateOwnershipPct: Double,
  val appointedDirectorName: String,
  val directorCompetence: Int,
  val strategicMandate: String,
  val assets: Long,
  val liabilities: Long,
  val debt: Long,
  val cashReserve: Long,
  val annualRevenue: Long,
  val annualCosts: Long,
  val annualProfitOrLoss: Long,
  val workforceCount: Int,
  val wagePerEmployeeAnnual: Long,
  val productivityIndex: Double,
  val productionOutputIndex: Double,
  val marketSharePct: Double,
  val publicServiceObligationScore: Int,
  val foundedYear: Int,
  val status: String,
)

@Serializable
data class EnterpriseOwnershipRecord(
  val id: Long,
  val enterpriseId: Long,
  val ownerType: String,
  val ownerName: String,
  val ownershipPct: Double,
  val effectiveYear: Int,
)

@Serializable
data class EnterpriseFinancialRecord(
  val id: Long,
  val enterpriseId: Long,
  val fiscalYear: Int,
  val revenue: Long,
  val payrollCost: Long,
  val operatingCost: Long,
  val debtServiceCost: Long,
  val profitOrLoss: Long,
  val dividendPaidToTreasury: Long,
  val treasuryBailoutReceived: Long,
  val assets: Long,
  val liabilities: Long,
)

@Serializable
data class EnterpriseEmployeeSummary(
  val id: Long,
  val enterpriseId: Long,
  val gradeCode: String,
  val roleCategory: PublicServiceCategory,
  val headcount: Int,
  val avgAnnualWage: Long,
)

// ── 5. Industrial Policy & Development Zones ─────────────────────────────────

@Serializable
enum class IndustrialProgramFocus(val label: String) {
  INDUSTRIAL_ZONE("Industrial Development Zone"),
  MANUFACTURING_FUND("Manufacturing Expansion Fund"),
  DOMESTIC_INDUSTRY("Domestic Industry Support"),
  RESEARCH_INNOVATION("R&D Innovation Mission"),
  INFRASTRUCTURE_CORRIDOR("Infrastructure Corridor"),
  WORKFORCE_TRAINING("Workforce Skilling Initiative"),
  TECH_DEVELOPMENT("Technology & Semiconductors"),
  EXPORT_CLUSTER("Export Competitiveness Cluster"),
  ENERGY_GRID("Clean Energy & Grid"),
  TRANSPORT_NETWORK("Freight & Rail Logistics"),
}

@Serializable
data class IndustrialProgram(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val name: String,
  val focus: IndustrialProgramFocus,
  val targetSector: String,
  val totalBudget: Long,
  val spentBudget: Long,
  val annualAllocation: Long,
  val startYear: Int,
  val durationYears: Int,
  val lagYears: Int,
  val eligibleRecipientsSummary: String,
  val objectiveSummary: String,
  val gdpImpactAccumulated: Double,
  val productivityGainPct: Double,
  val jobsCreated: Int,
  val exportBoostPct: Double,
  val status: String,
)

@Serializable
data class IndustrialZone(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val name: String,
  val primarySector: String,
  val infrastructureLevel: Int,
  val tenantCompaniesCount: Int,
  val employmentCount: Int,
  val taxIncentivePct: Double,
  val annualOutputValue: Long,
  val establishedYear: Int,
)

@Serializable
data class IndustrialSectorMetric(
  val id: Long,
  val countryId: String,
  val sectorName: String,
  val outputIndex: Double,
  val employmentSharePct: Double,
  val productivityIndex: Double,
  val exportCompetitiveness: Double,
  val fiscalYear: Int,
)

// ── 6. Subsidies, Grants & PPPs ──────────────────────────────────────────────

@Serializable
enum class SubsidyCategory(val label: String) {
  AGRICULTURAL("Agricultural Subsidies"),
  MANUFACTURING("Manufacturing Subsidies"),
  ENERGY("Energy Subsidies"),
  EXPORT_INCENTIVES("Export Incentives"),
  RESEARCH_GRANTS("Research Grants"),
  EMPLOYMENT_INCENTIVES("Employment Incentives"),
  SMALL_BUSINESS_GRANTS("Small-Business Grants"),
  REGIONAL_DEVELOPMENT("Regional Development Grants"),
  PUBLIC_SERVICE_FUNDING("Public-Service Funding"),
  HOUSEHOLD_SUPPORT("Household Support"),
}

@Serializable
data class SubsidyProgram(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val name: String,
  val category: SubsidyCategory,
  val eligibilityRule: String,
  val annualBudget: Long,
  val disbursedThisYear: Long,
  val totalDisbursed: Long,
  val durationYears: Int,
  val startYear: Int,
  val nextReviewYear: Int,
  val recipientCount: Int,
  val outcomeScore: Int,
  val isActive: Boolean,
)

@Serializable
data class SubsidyPaymentRecord(
  val id: Long,
  val programId: Long,
  val countryId: String,
  val recipientType: String,
  val recipientRefId: Long?,
  val recipientName: String,
  val amount: Long,
  val fiscalYear: Int,
  val outcomeNote: String,
)

@Serializable
data class PublicPrivatePartnership(
  val id: Long,
  val countryId: String,
  val regionId: String?,
  val name: String,
  val sector: PublicEnterpriseSector,
  val privatePartnerName: String,
  val publicContribution: Long,
  val privateContribution: Long,
  val revenueSharePublicPct: Double,
  val durationYears: Int,
  val startYear: Int,
  val serviceQualityIndex: Int,
  val annualPublicReturn: Long,
  val status: String,
)

// ── 7. Privatization & Nationalization ───────────────────────────────────────

@Serializable
enum class OwnershipTransitionType(val label: String) {
  PARTIAL_PRIVATIZATION("Partial Privatization"),
  MAJORITY_SALE("Majority Stake Sale"),
  FULL_PRIVATIZATION("Full Privatization"),
  SUBSIDIARY_SALE("Subsidiary Divestment"),
  GOVERNMENT_ACQUISITION("Government Acquisition"),
  NATIONALIZATION("Nationalization"),
  JOINT_VENTURE_CONVERSION("Joint Venture Conversion"),
  RESTRUCTURING("Corporate Restructuring"),
}

@Serializable
data class TransitionImpactAssessment(
  val targetName: String,
  val transitionType: OwnershipTransitionType,
  val enterpriseValuation: Long,
  val commercialViabilityScore: Int,
  val strategicImportanceScore: Int,
  val debtAssumed: Long,
  val publicServiceObligationNote: String,
  val projectedEmploymentDelta: Int,
  val treasuryNetExposure: Long,
  val marketCompetitionDelta: Int,
  val consumerPriceEffectPct: Double,
  val legalPermitted: Boolean,
  val approvalRequirementLabel: String,
  val blockingReasons: List<String>,
)

@Serializable
data class PrivatizationRecord(
  val id: Long,
  val countryId: String,
  val enterpriseId: Long,
  val enterpriseName: String,
  val transitionType: OwnershipTransitionType,
  val ownershipSoldPct: Double,
  val saleProceedsToTreasury: Long,
  val buyerName: String,
  val valuationAtSale: Long,
  val employmentImpact: Int,
  val approvalProcess: String,
  val year: Int,
)

@Serializable
data class NationalizationRecord(
  val id: Long,
  val countryId: String,
  val targetBusinessId: Long?,
  val targetName: String,
  val sector: String,
  val compensationPaid: Long,
  val assumedDebt: Long,
  val legalAuthority: String,
  val legislatureVoteMargin: String,
  val publicApprovalDelta: Int,
  val year: Int,
)

// ── 8. Economic Consequence & Indicator Snapshots ────────────────────────────

@Serializable
data class EconomicPolicyHistoryEntry(
  val id: Long,
  val countryId: String,
  val year: Int,
  val policyArea: String,
  val title: String,
  val actorName: String,
  val actorOfficeTitle: String,
  val summary: String,
  val fiscalImpact: Long,
  val approvalImpact: Int,
  val outcomeStatus: String,
)

@Serializable
data class EconomicIndicatorSnapshot(
  val id: Long,
  val countryId: String,
  val fiscalYear: Int,
  val employmentRatePct: Double,
  val unemploymentRatePct: Double,
  val avgHouseholdIncome: Long,
  val consumptionIndex: Double,
  val productivityIndex: Double,
  val inflationPct: Double,
  val gdpGrowthPct: Double,
  val taxRevenue: Long,
  val govExpenditure: Long,
  val publicDebt: Long,
  val businessProfitabilityIndex: Double,
  val competitionIndex: Double,
  val regionalDisparityIndex: Double,
  val publicApproval: Int,
)
