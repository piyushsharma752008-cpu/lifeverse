package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ExamCategory(val label: String) {
  UNIVERSITY_ENTRANCE("University Entrance"),
  PROFESSIONAL_LICENSE("Professional Licensing"),
  FOREIGN_WORKING_PERMIT("Foreign Work License"),
  LANGUAGE_PROFICIENCY("Language & Visa"),
}

@Serializable
data class ExamQuestion(
  val prompt: String,
  val options: List<String>,
  val correctIndex: Int,
  val explanation: String,
)

@Serializable
data class ExamDefinition(
  val id: String,
  val name: String,
  val shortCode: String,
  val category: ExamCategory,
  val originCountryId: String? = null,
  val targetCountryId: String,
  val minAge: Int,
  val minEducation: EducationStage,
  val requiredFieldKeywords: List<String> = emptyList(),
  val prerequisiteExamIds: List<String> = emptyList(),
  val feeUsd: Long,
  val passingScore: Int,
  val maxScore: Int,
  val scoreUnit: String,
  val difficultyRating: Int,
  val unlocksDescription: String,
  val sampleQuestions: List<ExamQuestion> = emptyList(),
)

@Serializable
data class ExamRecord(
  val id: Long,
  val characterId: Long,
  val examId: String,
  val examCode: String,
  val examName: String,
  val targetCountryId: String,
  val prepLevel: Int,
  val attempts: Int,
  val bestScore: Int,
  val passed: Boolean,
  val passedYear: Int? = null,
)

@Serializable
enum class ProfessionSector(val label: String) {
  MEDICINE("Medicine & Healthcare"),
  LAW("Law & Judiciary"),
  TECHNOLOGY("Technology & Engineering"),
  SCIENCE("Science & Research"),
  EDUCATION("Education & Academia"),
  FINANCE("Finance & Accounting"),
  PUBLIC_SERVICE("Public Service"),
  MEDIA_ARTS("Media & Arts"),
  BUSINESS_CORP("Corporate & Management"),
  TRADES_LOGISTICS("Aviation & Operations"),
  SPORTS("Sports & Athletics"),
}

@Serializable
data class ProfessionDefinition(
  val id: String,
  val title: String,
  val sector: ProfessionSector,
  val minEducation: EducationStage,
  val preferredFields: List<String>,
  val requiredExamIdsByCountry: Map<String, List<String>> = emptyMap(),
  val minIntelligence: Int = 35,
  val minCharisma: Int = 25,
  val minDiscipline: Int = 35,
  val baseAnnualSalaryUsd: Long,
  val levels: List<String>,
  val annualGrowthPct: Double,
  val stressImpact: Int,
  val reputationGain: Int,
  val supportsFreelance: Boolean = false,
  val description: String,
)

@Serializable
data class PropertyListing(
  val templateId: String,
  val title: String,
  val propertyType: String,
  val basePriceUsd: Long,
  val baseMonthlyRentUsd: Long,
  val minDownPaymentPct: Double,
  val appreciationPct: Double,
)

@Serializable
data class InvestmentOption(
  val id: String,
  val name: String,
  val accountType: String,
  val institutionName: String,
  val expectedReturnPct: Double,
  val volatilityPct: Double,
  val minDepositUsd: Long,
  val description: String,
)
