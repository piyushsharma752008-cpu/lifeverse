package com.lifeverse.core.engine

import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EducationRecord
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.SimDate
import kotlin.math.roundToLong

/**
 * Pure-Kotlin calendar progression, country-specific school stage transitions, and life milestone detector.
 */
class TimeEngine {

  data class MilestoneNotice(
    val category: EventCategory,
    val title: String,
    val description: String,
    val isMajor: Boolean = true,
    val isPolitical: Boolean = false,
  )

  data class TimeProgressionOutcome(
    val updatedPlayer: Character,
    val updatedEducationHistory: List<EducationRecord>,
    val updatedCareerHistory: List<CareerRecord>,
    val milestones: List<MilestoneNotice>,
  )

  fun advanceByYears(date: SimDate, years: Int): SimDate {
    require(years >= 0) { "Years to advance must be non-negative, got $years" }
    return if (years == 0) date else date.advanceYears(years)
  }

  fun advanceByMonths(date: SimDate, months: Int): SimDate {
    require(months >= 0) { "Months to advance must be non-negative, got $months" }
    return if (months == 0) date else date.advanceMonths(months)
  }

  /**
   * Returns the age at which secondary schooling begins for [country].
   */
  fun secondaryEntryAge(country: CountryConfig): Int =
    when (country.id) {
      CountryIds.UNITED_STATES -> 14
      CountryIds.INDIA -> 14
      CountryIds.UNITED_KINGDOM -> 12
      else -> 12
    }

  /**
   * Evaluates school transitions, voting eligibility, retirement transition, and landmark birthday milestones
   * when aging from [previousAge] to [newAge] on [currentDate].
   */
  fun processAnnualProgression(
    player: Character,
    previousAge: Int,
    newAge: Int,
    currentDate: SimDate,
    country: CountryConfig,
    educationHistory: List<EducationRecord>,
    careerHistory: List<CareerRecord>,
    rng: DeterministicRng,
  ): TimeProgressionOutcome {
    if (!player.isAlive) {
      return TimeProgressionOutcome(player, educationHistory, careerHistory, emptyList())
    }

    var updatedPlayer = player
    var updatedEdu = educationHistory.toMutableList()
    var updatedCareer = careerHistory.toMutableList()
    val milestones = mutableListOf<MilestoneNotice>()
    val cityName = country.findCity(player.cityId).name
    val secondaryAge = secondaryEntryAge(country)

    // Toddler label refinement prior to school
    if (newAge in 1..5 && updatedPlayer.occupationId == null && updatedPlayer.occupationTitle == "Infant") {
      updatedPlayer = updatedPlayer.copy(occupationTitle = "Child")
    }

    // Age 6 -> Primary school enrollment
    if (previousAge < 6 && newAge >= 6 && updatedPlayer.educationStage == EducationStage.NONE) {
      val nextEduId = (updatedEdu.maxOfOrNull { it.id } ?: 0L) + 1L
      val institution = "$cityName ${country.primarySchoolLabel}"
      updatedEdu.add(
        EducationRecord(
          id = nextEduId,
          characterId = updatedPlayer.id,
          stage = EducationStage.PRIMARY,
          institutionName = institution,
          fieldOfStudy = "Foundational Studies",
          startYear = currentDate.year,
          endYear = null,
          gpa = 3.0,
          scholarshipPct = 0,
          completed = false,
        )
      )
      updatedPlayer = updatedPlayer.copy(
        educationStage = EducationStage.PRIMARY,
        educationDescription = country.primarySchoolLabel,
        occupationTitle = if (updatedPlayer.occupationId == null) "${country.primarySchoolLabel} Student" else updatedPlayer.occupationTitle,
        employerName = if (updatedPlayer.occupationId == null) institution else updatedPlayer.employerName,
      )
      milestones.add(
        MilestoneNotice(
          category = EventCategory.EDUCATION,
          title = "Started ${country.primarySchoolLabel}",
          description = "${updatedPlayer.fullName} enrolled at $institution.",
        )
      )
    }

    // Age 12/14 -> Secondary school progression
    if (previousAge < secondaryAge && newAge >= secondaryAge && updatedPlayer.educationStage == EducationStage.PRIMARY) {
      val primaryGpa = computeGpa(updatedPlayer, rng)
      updatedEdu = updatedEdu.map { record ->
        if (record.stage == EducationStage.PRIMARY && !record.completed) {
          record.copy(endYear = currentDate.year, gpa = primaryGpa, completed = true)
        } else {
          record
        }
      }.toMutableList()

      val nextEduId = (updatedEdu.maxOfOrNull { it.id } ?: 0L) + 1L
      val institution = "$cityName ${country.secondarySchoolLabel}"
      updatedEdu.add(
        EducationRecord(
          id = nextEduId,
          characterId = updatedPlayer.id,
          stage = EducationStage.SECONDARY,
          institutionName = institution,
          fieldOfStudy = "General Secondary Track",
          startYear = currentDate.year,
          endYear = null,
          gpa = 3.0,
          scholarshipPct = 0,
          completed = false,
        )
      )
      updatedPlayer = updatedPlayer.copy(
        educationStage = EducationStage.SECONDARY,
        educationDescription = country.secondarySchoolLabel,
        occupationTitle = if (updatedPlayer.occupationId == null) "${country.secondarySchoolLabel} Student" else updatedPlayer.occupationTitle,
        employerName = if (updatedPlayer.occupationId == null) institution else updatedPlayer.employerName,
      )
      milestones.add(
        MilestoneNotice(
          category = EventCategory.EDUCATION,
          title = "Entered ${country.secondarySchoolLabel}",
          description = "${updatedPlayer.fullName} progressed to $institution.",
        )
      )
    }

    // Age 18 -> Secondary graduation (eligible for University or Work)
    if (previousAge < 18 && newAge >= 18) {
      val secondaryInProgress = updatedEdu.any { it.stage == EducationStage.SECONDARY && !it.completed }
      if (updatedPlayer.educationStage == EducationStage.SECONDARY || secondaryInProgress) {
        val finalGpa = computeGpa(updatedPlayer, rng)
        val scholarshipPct = if (finalGpa >= 3.7) 50 else if (finalGpa >= 3.3) 25 else 0
        updatedEdu = updatedEdu.map { record ->
          if (record.stage == EducationStage.SECONDARY && !record.completed) {
            record.copy(
              endYear = currentDate.year,
              gpa = finalGpa,
              scholarshipPct = scholarshipPct,
              completed = true,
            )
          } else {
            record
          }
        }.toMutableList()

        updatedPlayer = updatedPlayer.copy(
          educationStage = EducationStage.SECONDARY,
          educationDescription = "Graduated ${country.secondarySchoolLabel}",
          occupationTitle = if (updatedPlayer.occupationId == null) "Graduate (University / Work Eligible)" else updatedPlayer.occupationTitle,
          employerName = if (updatedPlayer.occupationId == null) "Independent" else updatedPlayer.employerName,
        )
        val gpaLabel = formatTwoDecimals(finalGpa)
        val scholarshipNote = if (scholarshipPct > 0) " Earned a $scholarshipPct% merit scholarship offer for ${country.universityLabel}." else ""
        milestones.add(
          MilestoneNotice(
            category = EventCategory.EDUCATION,
            title = "Graduated ${country.secondarySchoolLabel}",
            description = "Completed secondary studies with GPA $gpaLabel — now eligible for ${country.universityLabel} or full-time work.$scholarshipNote",
          )
        )
      }
    }

    // Country-specific voting age milestone
    if (previousAge < country.votingAge && newAge >= country.votingAge) {
      milestones.add(
        MilestoneNotice(
          category = EventCategory.POLITICAL,
          title = "Reached Voting Age (${country.votingAge})",
          description = "${updatedPlayer.fullName} is now eligible to vote in ${country.name} elections and participate directly in civic campaigns.",
          isPolitical = true,
        )
      )
    }

    // Country-specific retirement age milestone
    if (previousAge < country.retirementAge && newAge >= country.retirementAge) {
      val wasWorking = updatedPlayer.occupationId != null || updatedPlayer.careerLevel > 0
      if (wasWorking) {
        updatedCareer = updatedCareer.map { career ->
          if (career.isCurrent) career.copy(isCurrent = false, endYear = currentDate.year) else career
        }.toMutableList()

        val pensionMonthly = computeMonthlyPension(updatedPlayer, country)
        updatedPlayer = updatedPlayer.copy(
          occupationId = null,
          occupationTitle = "Retired",
          employerName = "Pension & Retirement",
          monthlyIncome = pensionMonthly,
        )
      }
      milestones.add(
        MilestoneNotice(
          category = EventCategory.LIFE_MILESTONE,
          title = "Reached Retirement Age (${country.retirementAge})",
          description = if (wasWorking) {
            "Stepped back from full-time work after ${updatedPlayer.workExperienceYears} years of experience."
          } else {
            "Reached ${country.name}'s official retirement age of ${country.retirementAge}."
          },
        )
      )
    }

    // Landmark age milestones (excluding any age already covered by retirementAge)
    val landmarkTitle = when (newAge) {
      1 -> "First Birthday"
      25 -> "Quarter Century"
      40 -> "Turning Forty"
      50 -> "Golden Half-Century"
      75 -> "Diamond Milestone"
      90 -> "Ninety Years Strong"
      100 -> "Centenarian Milestone"
      else -> null
    }
    if (landmarkTitle != null && newAge != country.retirementAge) {
      milestones.add(
        MilestoneNotice(
          category = EventCategory.LIFE_MILESTONE,
          title = landmarkTitle,
          description = "${updatedPlayer.fullName} celebrated turning $newAge in $cityName, ${country.name}.",
          isMajor = newAge >= 50 || newAge == 1,
        )
      )
    }

    return TimeProgressionOutcome(
      updatedPlayer = updatedPlayer,
      updatedEducationHistory = updatedEdu,
      updatedCareerHistory = updatedCareer,
      milestones = milestones,
    )
  }

  private fun computeGpa(player: Character, rng: DeterministicRng): Double {
    val merit = (player.traits.intelligence * 0.6 + player.traits.discipline * 0.4) / 100.0
    val raw = 1.9 + merit * 1.8 + rng.nextDouble() * 0.35
    val clamped = raw.coerceIn(1.5, 4.0)
    return (clamped * 100.0).roundToLong() / 100.0
  }

  private fun computeMonthlyPension(player: Character, country: CountryConfig): Long {
    val savingsDrawdown = player.retirementSavings / 240L
    val statePensionBase = (450.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val experienceBonus = (player.workExperienceYears * 25.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    return (savingsDrawdown + statePensionBase + experienceBonus).coerceAtLeast(0L)
  }

  private fun formatTwoDecimals(value: Double): String {
    val hundredths = (value * 100.0).roundToLong()
    val whole = hundredths / 100L
    val frac = (hundredths % 100L).toString().padStart(2, '0')
    return "$whole.$frac"
  }
}
