package com.lifeverse.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class Gender(val label: String) {
  MALE("Male"),
  FEMALE("Female"),
  NON_BINARY("Non-Binary"),
}

@Serializable
enum class Difficulty(
  val label: String,
  val description: String,
  val financialMultiplier: Double,
  val healthDecayBonus: Int,
) {
  STORY("Story", "Forgiving economy and gentler setbacks.", 1.15, 0),
  REALISTIC("Realistic", "Balanced simulation of real-world trade-offs.", 1.0, 1),
  HARDCORE("Hardcore", "Tighter margins, tougher elections, higher stakes.", 0.85, 2),
}

@Serializable
enum class BackgroundTier(
  val label: String,
  val description: String,
  val prestigeBonus: Int,
) {
  IMPOVERISHED("Struggling Household", "Every coin counts; strong grit and resilience.", 0),
  WORKING_CLASS("Working Class", "Modest upbringing with practical values.", 5),
  MIDDLE_CLASS("Middle Class", "Stable household with decent education access.", 12),
  AFFLUENT("Affluent Family", "Strong educational runway and social safety net.", 22),
  WEALTHY("Elite Dynasty", "Privileged network, private schooling, early capital.", 35),
}

@Serializable
enum class StartingScenario(
  val label: String,
  val description: String,
) {
  CLASSIC("Blank Slate", "Start naturally with balanced circumstances."),
  SCHOLAR("Prodigy Track", "Higher starting intelligence and discipline."),
  GARAGE_FOUNDER("Future Builder", "Strong creativity and risk appetite for business."),
  CIVIC_ACTIVIST("Grassroots Organizer", "Early empathy, charisma, and civic instinct."),
  POLITICAL_DYNASTY("Civic Legacy", "Family roots in public service and early connections."),
  LATE_BLOOMER("Unconventional Path", "Low starting edge, higher patience and grit."),
}

@Serializable
enum class MaritalStatus(val label: String) {
  SINGLE("Single"),
  DATING("Dating"),
  ENGAGED("Engaged"),
  MARRIED("Married"),
  DIVORCED("Divorced"),
  WIDOWED("Widowed"),
}

@Serializable
enum class EducationStage(val label: String, val rank: Int) {
  NONE("None", 0),
  PRIMARY("Primary School", 1),
  SECONDARY("Secondary / High School", 2),
  VOCATIONAL("Vocational Diploma", 3),
  UNIVERSITY("University Degree", 4),
  POSTGRADUATE("Master's / Professional", 5),
  DOCTORATE("Doctorate", 6),
}

@Serializable
data class PersonalityTraits(
  val ambition: Int = 50,
  val intelligence: Int = 50,
  val creativity: Int = 50,
  val discipline: Int = 50,
  val charisma: Int = 50,
  val empathy: Int = 50,
  val sociability: Int = 50,
  val riskTolerance: Int = 50,
  val patience: Int = 50,
) {
  fun clamped(): PersonalityTraits = copy(
    ambition = ambition.coerceIn(0, 100),
    intelligence = intelligence.coerceIn(0, 100),
    creativity = creativity.coerceIn(0, 100),
    discipline = discipline.coerceIn(0, 100),
    charisma = charisma.coerceIn(0, 100),
    empathy = empathy.coerceIn(0, 100),
    sociability = sociability.coerceIn(0, 100),
    riskTolerance = riskTolerance.coerceIn(0, 100),
    patience = patience.coerceIn(0, 100),
  )

  fun totalPoints(): Int =
    ambition + intelligence + creativity + discipline + charisma + empathy + sociability + riskTolerance + patience
}

@Serializable
data class CharacterCreationRequest(
  val slotName: String,
  val fullName: String,
  val gender: Gender,
  val countryId: String,
  val cityId: String,
  val birthDate: SimDate,
  val familyBackgroundLabel: String,
  val economicTier: BackgroundTier,
  val traits: PersonalityTraits,
  val scenario: StartingScenario,
  val difficulty: Difficulty,
  val seed: Long,
)

@Serializable
data class Character(
  val id: Long,
  val isPlayer: Boolean,
  val fullName: String,
  val gender: Gender,
  val birthDate: SimDate,
  val deathYear: Int? = null,
  val isAlive: Boolean = true,
  val countryId: String,
  val cityId: String,
  val backgroundTier: BackgroundTier,
  val familyBackgroundLabel: String = "Nuclear Family",
  val traits: PersonalityTraits,
  val health: Int,
  val happiness: Int,
  val looks: Int,
  val reputation: Int,
  val karma: Int,
  val stress: Int,
  val cash: Long,
  val savings: Long,
  val debt: Long,
  val retirementSavings: Long,
  val monthlyIncome: Long,
  val monthlyExpenses: Long,
  val maritalStatus: MaritalStatus,
  val educationStage: EducationStage,
  val educationDescription: String,
  val occupationId: String? = null,
  val occupationTitle: String,
  val employerName: String,
  val careerLevel: Int,
  val jobPerformance: Int,
  val workExperienceYears: Int,
) {
  fun ageAt(date: SimDate): Int = birthDate.ageAt(date)
  fun netWorth(): Long = cash + savings + retirementSavings - debt
}
