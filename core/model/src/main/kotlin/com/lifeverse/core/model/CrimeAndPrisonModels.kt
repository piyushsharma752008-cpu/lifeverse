package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CrimeCategory(val label: String) {
  PETTY_OFFENSE("Petty Offence"),
  THEFT_HEIST("Theft & Heists"),
  FINANCIAL_FRAUD("Financial Fraud"),
  CYBERCRIME("Cybercrime"),
  CORRUPTION("Corruption & Kickbacks"),
  ORGANIZED_CRIME("Organized Crime"),
  SMUGGLING("Smuggling"),
}

@Serializable
data class CrimeActionDefinition(
  val id: String,
  val category: CrimeCategory,
  val title: String,
  val subtitle: String,
  val minCriminalRank: Int = 0,
  val baseUsdPayout: Long,
  val heatDelta: Int,
  val evidenceDelta: Int,
  val notorietyGain: Int,
  val karmaPenalty: Int,
  val sentenceYearsMin: Int,
  val sentenceYearsMax: Int,
)

@Serializable
data class CriminalRecordEntry(
  val id: Long,
  val year: Int,
  val category: CrimeCategory,
  val offenseTitle: String,
  val outcome: String,
  val sentenceYears: Int = 0,
  val fineAmount: Long = 0L,
  val isExpunged: Boolean = false,
)

@Serializable
enum class CourtStage(val label: String) {
  NONE("Clear"),
  INVESTIGATION("Under Police Investigation"),
  INDICTED("Arrested & Charged"),
  TRIAL("Awaiting Trial Verdict"),
  SENTENCED("Convicted"),
  PROBATION("On Probation"),
}

@Serializable
enum class DefenseCounselTier(val label: String, val feeUsd: Long, val winBonusPct: Int) {
  PUBLIC_DEFENDER("Court-Appointed Counsel", 0L, 0),
  PRIVATE_ATTORNEY("Private Defense Lawyer", 4_500L, 18),
  ELITE_LITIGATOR("Top Trial Firm", 22_000L, 35),
}

@Serializable
data class LegalCaseState(
  val caseId: Long,
  val offenseTitle: String,
  val category: CrimeCategory,
  val stage: CourtStage,
  val chargeYear: Int,
  val evidenceStrength: Int,
  val defenseTier: DefenseCounselTier = DefenseCounselTier.PUBLIC_DEFENDER,
  val bailAmount: Long = 0L,
  val isOutOnBail: Boolean = false,
  val pendingFine: Long = 0L,
  val probationYearsRemaining: Int = 0,
  val summary: String = "",
)

@Serializable
data class CriminalProfile(
  val criminalRank: Int = 0,
  val syndicateName: String? = null,
  val syndicateLoyalty: Int = 0,
  val notoriety: Int = 0,
  val investigationHeat: Int = 0,
  val evidenceStrength: Int = 0,
  val totalCrimesCommitted: Int = 0,
  val totalIllicitEarnings: Long = 0L,
  val activeCase: LegalCaseState? = null,
  val criminalRecords: List<CriminalRecordEntry> = emptyList(),
  val rehabilitationScore: Int = 0,
) {
  val rankTitle: String
    get() = when {
      criminalRank >= 5 -> "Syndicate Kingpin"
      criminalRank == 4 -> "Underboss"
      criminalRank == 3 -> "Syndicate Enforcer"
      criminalRank == 2 -> "Crew Specialist"
      criminalRank == 1 -> "Street Hustler"
      else -> if (criminalRecords.any { !it.isExpunged }) "Ex-Offender" else "Clean Record"
    }

  val hasActiveConvictionRecord: Boolean
    get() = criminalRecords.any { !it.isExpunged && it.sentenceYears > 0 }
}

@Serializable
enum class PrisonSecurityLevel(val label: String) {
  MINIMUM("Minimum Security"),
  MEDIUM("Medium Security"),
  MAXIMUM("Maximum Security"),
}

@Serializable
enum class PrisonJobType(val label: String, val annualUsdPay: Long, val conductGain: Int) {
  LIBRARY("Prison Library Clerk", 900L, 6),
  KITCHEN("Commissary & Kitchen", 1_100L, 5),
  WORKSHOP("Metal & Wood Workshop", 1_500L, 5),
  LAUNDRY("Laundry Crew", 800L, 4),
  MAINTENANCE("Facility Maintenance", 1_300L, 6),
}

@Serializable
enum class PrisonProgramType(val label: String, val description: String) {
  VOCATIONAL_CERT("Vocational Trade Cert", "Teaches electrical/logistics trades for post-release work."),
  COLLEGE_DEGREE("Prison University Credits", "Builds intelligence and earns university coursework credits."),
  ANGER_MANAGEMENT("Anger & Impulse Rehab", "Lowers recidivism risk and improves parole board review."),
  CIVIC_REHAB("Restorative Justice Workshop", "Restores karma and helps repair strained family trust."),
}

@Serializable
data class InmateRecord(
  val id: Long,
  val name: String,
  val age: Int,
  val temperament: String,
  val closeness: Int,
  val respect: Int,
  val isAlly: Boolean = false,
  val isRival: Boolean = false,
  val crewTag: String = "Independent",
)

@Serializable
data class PrisonState(
  val isIncarcerated: Boolean = false,
  val facilityName: String = "",
  val securityLevel: PrisonSecurityLevel = PrisonSecurityLevel.MINIMUM,
  val totalSentenceYears: Int = 0,
  val yearsServed: Int = 0,
  val yearsRemaining: Int = 0,
  val prisonReputation: Int = 45,
  val guardStanding: Int = 55,
  val conductScore: Int = 65,
  val activeJob: PrisonJobType? = null,
  val completedPrograms: Set<PrisonProgramType> = emptySet(),
  val inmates: List<InmateRecord> = emptyList(),
  val appealCooldownYears: Int = 0,
  val paroleEligibleYear: Int? = null,
  val lastIncidentSummary: String = "",
)
