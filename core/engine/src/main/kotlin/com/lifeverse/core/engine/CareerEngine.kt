package com.lifeverse.core.engine

import com.lifeverse.core.model.CareerWorkplaceState
import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.ExamCatalog
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.InterviewQuestion
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.PendingInterviewSession
import com.lifeverse.core.model.PensionPolicy
import com.lifeverse.core.model.ProfessionCatalog
import com.lifeverse.core.model.ProfessionDefinition
import com.lifeverse.core.model.ProfessionSector
import com.lifeverse.core.model.SimDate
import kotlin.math.roundToLong

/**
 * Pure-Kotlin career eligibility evaluator, job onboarding, promotions, freelance practice,
 * retirement pension calculations, and annual salary progression engine.
 */
class CareerEngine(
  private val professionCatalog: ProfessionCatalog,
  private val examCatalog: ExamCatalog? = null,
) {

  /**
   * Evaluates all catalog professions against the player's education, country-specific license exams,
   * traits, and age, returning localized annual salaries.
   */
  fun getProfessionEligibilities(snapshot: GameSnapshot): List<ProfessionEligibility> {
    val player = snapshot.player
    val age = player.ageAt(snapshot.world.currentDate)
    val country = snapshot.countryConfig
    val city = country.findCity(player.cityId)
    val passedExamIds = snapshot.examRecords.filter { it.passed }.map { it.examId }.toSet()

    return professionCatalog.getAllProfessions().map { profession ->
      val missing = mutableListOf<String>()
      val minAge = if (profession.minEducation.rank <= EducationStage.SECONDARY.rank) 16 else 18
      if (!player.isAlive) {
        missing.add("Character is no longer alive.")
      }
      if (snapshot.prisonState.isIncarcerated) {
        missing.add("Unavailable while incarcerated.")
      }
      if (snapshot.criminalProfile.hasActiveConvictionRecord &&
        profession.sector in RESTRICTED_RECORD_SECTORS
      ) {
        missing.add("Restricted: unexpunged criminal conviction on record.")
      }
      if (age < minAge) {
        missing.add("Requires age $minAge+.")
      }
      if (!hasCompletedStage(snapshot, profession.minEducation)) {
        missing.add("Requires ${profession.minEducation.label}.")
      }
      if (profession.preferredFields.isNotEmpty() &&
        profession.minEducation.rank >= EducationStage.VOCATIONAL.rank &&
        !matchesPreferredFields(snapshot, profession.preferredFields)
      ) {
        missing.add("Requires degree in ${profession.preferredFields.joinToString(" / ")}.")
      }

      val requiredExams = profession.requiredExamIdsByCountry[country.id].orEmpty()
      for (examId in requiredExams) {
        if (examId !in passedExamIds) {
          val label = examCatalog?.findExam(examId)?.shortCode ?: examId
          missing.add("Requires passing $label.")
        }
      }

      if (player.traits.intelligence < profession.minIntelligence) {
        missing.add("Requires Intelligence >= ${profession.minIntelligence}.")
      }
      if (player.traits.charisma < profession.minCharisma) {
        missing.add("Requires Charisma >= ${profession.minCharisma}.")
      }
      if (player.traits.discipline < profession.minDiscipline) {
        missing.add("Requires Discipline >= ${profession.minDiscipline}.")
      }

      val localizedSalary = computeLocalizedBaseSalary(profession, country, city.jobMarketIndex, snapshot.world.difficulty.financialMultiplier)

      ProfessionEligibility(
        profession = profession,
        isEligible = missing.isEmpty(),
        missingRequirements = missing,
        localizedAnnualSalary = localizedSalary,
      )
    }
  }

  /**
   * Applies for and starts [professionId], replacing any existing active employment record.
   */
  fun applyForProfession(snapshot: GameSnapshot, professionId: String): EngineActionResult {
    val eligibility = getProfessionEligibilities(snapshot).firstOrNull { it.profession.id == professionId }
      ?: return EngineActionResult(snapshot, null, "Profession '$professionId' not found.", success = false)

    if (!eligibility.isEligible) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = eligibility.missingRequirements.joinToString(" "),
        success = false,
      )
    }

    val profession = eligibility.profession
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val city = country.findCity(player.cityId)

    val maxLevels = profession.levels.size.coerceAtLeast(1)
    val startLevel = when {
      player.workExperienceYears >= 6 || player.educationStage.rank >= EducationStage.DOCTORATE.rank -> minOf(2, maxLevels)
      player.educationStage.rank >= EducationStage.POSTGRADUATE.rank -> minOf(2, maxLevels)
      else -> 1
    }
    val roleTitle = profession.levels.getOrElse(startLevel - 1) { profession.title }
    val annualSalary = (eligibility.localizedAnnualSalary * (1.0 + (startLevel - 1) * 0.16)).roundToLong()
    val employerName = "${city.name} ${employerSuffix(profession.sector, country.id)}"

    val updatedHistory = snapshot.careerHistory.map { career ->
      if (career.isCurrent) career.copy(isCurrent = false, endYear = date.year) else career
    }
    val nextCareerId = (updatedHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val newCareer = CareerRecord(
      id = nextCareerId,
      characterId = player.id,
      professionId = profession.id,
      title = roleTitle,
      employerName = employerName,
      sector = profession.sector.label,
      startYear = date.year,
      endYear = null,
      annualSalary = annualSalary,
      isFreelance = false,
      isCurrent = true,
    )

    val updatedPlayer = player.copy(
      occupationId = profession.id,
      occupationTitle = roleTitle,
      employerName = employerName,
      careerLevel = startLevel,
      jobPerformance = 60,
      monthlyIncome = (annualSalary / 12L).coerceAtLeast(1L),
      happiness = (player.happiness + 5).coerceIn(0, 100),
      reputation = (player.reputation + profession.reputationGain.coerceAtMost(4)).coerceIn(0, 100),
    )

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val bossNames = listOf("Morgan Brooks", "Priya Nair", "Eleanor Vance", "David Mercer", "Sanjay Rao", "Hannah Abbott")
    val rivalNames = listOf("Blake Sterling", "Nadia Kapoor", "Trevor Hayes", "Claire Bennett")
    val workplace = CareerWorkplaceState(
      bossName = rng.pick(bossNames),
      bossRapport = 55 + (player.traits.charisma / 10),
      colleagueHarmony = 60 + (player.traits.sociability / 12),
      workplaceRivalName = rng.pick(rivalNames),
      annualReviewRating = 3,
      specialProjectsCompleted = 0,
      warningCount = 0,
      lastReviewSummary = "Onboarded cleanly into $employerName.",
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = "Started Career: $roleTitle",
      description = "Joined $employerName as $roleTitle (${profession.sector.label}) earning ${country.currency.format(annualSalary)}/year.",
      deltaSummary = "Income ${country.currency.format(annualSalary)}/yr",
      isMajor = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      careerHistory = updatedHistory + newCareer,
      workplaceState = workplace,
      pendingInterview = null,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Hired as $roleTitle at $employerName (${country.currency.format(annualSalary)}/yr).",
      success = true,
    )
  }

  /**
   * Puts in extra effort at the current job, boosting job performance and occasionally earning a spot bonus.
   */
  fun workHarder(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || player.occupationId == null) {
      return EngineActionResult(snapshot, null, "You need an active job to work harder.", success = false)
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig

    val perfGain = rng.nextInt(6, 11) + player.traits.discipline / 25
    val nextPerf = (player.jobPerformance + perfGain).coerceIn(0, 100)
    val stressGain = rng.nextInt(4, 8)
    val spotBonus = if (nextPerf >= 82 && rng.chance(0.45)) {
      (player.monthlyIncome * 0.12).roundToLong().coerceAtLeast(0L)
    } else {
      0L
    }

    val updatedPlayer = player.copy(
      jobPerformance = nextPerf,
      stress = (player.stress + stressGain).coerceIn(0, 100),
      reputation = (player.reputation + 1).coerceIn(0, 100),
      cash = player.cash + spotBonus,
      traits = player.traits.copy(discipline = player.traits.discipline + 1).clamped(),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val bonusNote = if (spotBonus > 0L) " Earned a ${country.currency.format(spotBonus)} spot bonus!" else ""
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = "Worked Extra Hours",
      description = "Delivered standout work as ${player.occupationTitle} (performance $nextPerf%).$bonusNote",
      deltaSummary = if (spotBonus > 0L) "Performance $nextPerf%, Cash +${country.currency.format(spotBonus)}" else "Performance $nextPerf%",
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Job performance rose to $nextPerf%.$bonusNote",
      success = true,
    )
  }

  /**
   * Requests a promotion along the profession's [ProfessionDefinition.levels] ladder or a merit raise
   * if already at the highest rank.
   */
  fun requestRaiseOrPromotion(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    val occId = player.occupationId
    if (!player.isAlive || occId == null) {
      return EngineActionResult(snapshot, null, "You need an active job to request a promotion or raise.", success = false)
    }
    val profession = professionCatalog.findProfession(occId)
      ?: return EngineActionResult(snapshot, null, "Profession definition not found.", success = false)

    val qualifies = player.jobPerformance >= 65 || (player.jobPerformance >= 58 && player.traits.charisma >= 65)
    if (!qualifies) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Promotion/raise denied — boost job performance above 65% first (currently ${player.jobPerformance}%).",
        success = false,
      )
    }

    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val currentAnnual = (player.monthlyIncome * 12L).coerceAtLeast(1_000L)
    val canPromote = player.careerLevel < profession.levels.size

    val nextLevel = if (canPromote) player.careerLevel + 1 else player.careerLevel
    val nextTitle = profession.levels.getOrElse(nextLevel - 1) { player.occupationTitle }
    val raisePct = if (canPromote) (0.14 + profession.annualGrowthPct / 100.0) else 0.08
    val nextAnnual = (currentAnnual * (1.0 + raisePct)).roundToLong().coerceAtLeast(currentAnnual + 100L)
    val nextPerf = (player.jobPerformance - 12).coerceAtLeast(58)

    val updatedHistory = snapshot.careerHistory.map { career ->
      if (career.isCurrent) career.copy(title = nextTitle, annualSalary = nextAnnual) else career
    }

    val updatedPlayer = player.copy(
      careerLevel = nextLevel,
      occupationTitle = nextTitle,
      monthlyIncome = (nextAnnual / 12L).coerceAtLeast(1L),
      jobPerformance = nextPerf,
      happiness = (player.happiness + 6).coerceIn(0, 100),
      reputation = (player.reputation + if (canPromote) 3 else 1).coerceIn(0, 100),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val headline = if (canPromote) "Promoted to $nextTitle" else "Merit Raise Approved"
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = headline,
      description = "$headline at ${player.employerName} with new annual salary of ${country.currency.format(nextAnnual)}.",
      deltaSummary = "Salary ${country.currency.format(nextAnnual)}/yr",
      isMajor = canPromote,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      careerHistory = updatedHistory,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "$headline! Salary is now ${country.currency.format(nextAnnual)}/yr.",
      success = true,
    )
  }

  /**
   * Transitions the player to freelance / independent practice in [professionId] (or current occupation).
   */
  fun switchToFreelance(snapshot: GameSnapshot, professionId: String? = null): EngineActionResult {
    val player = snapshot.player
    val targetId = professionId ?: player.occupationId
      ?: return EngineActionResult(snapshot, null, "Select an eligible profession to freelance in.", success = false)

    val eligibility = getProfessionEligibilities(snapshot).firstOrNull { it.profession.id == targetId }
      ?: return EngineActionResult(snapshot, null, "Profession '$targetId' not found.", success = false)

    if (!eligibility.profession.supportsFreelance) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${eligibility.profession.title} does not support independent freelance practice.",
        success = false,
      )
    }
    if (!eligibility.isEligible) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = eligibility.missingRequirements.joinToString(" "),
        success = false,
      )
    }

    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val profession = eligibility.profession
    val freelanceScale = 0.90 + (player.traits.charisma + player.traits.riskTolerance + player.traits.discipline) / 500.0
    val annualSalary = (eligibility.localizedAnnualSalary * (1.0 + (player.careerLevel - 1).coerceAtLeast(0) * 0.12) * freelanceScale)
      .roundToLong()
      .coerceAtLeast(1_000L)
    val title = "Independent ${profession.title}"

    val updatedHistory = snapshot.careerHistory.map { career ->
      if (career.isCurrent) career.copy(isCurrent = false, endYear = date.year) else career
    }
    val nextCareerId = (updatedHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val newCareer = CareerRecord(
      id = nextCareerId,
      characterId = player.id,
      professionId = profession.id,
      title = title,
      employerName = "Self-Employed / Freelance",
      sector = profession.sector.label,
      startYear = date.year,
      endYear = null,
      annualSalary = annualSalary,
      isFreelance = true,
      isCurrent = true,
    )

    val updatedPlayer = player.copy(
      occupationId = profession.id,
      occupationTitle = title,
      employerName = "Self-Employed / Freelance",
      careerLevel = player.careerLevel.coerceAtLeast(1),
      monthlyIncome = (annualSalary / 12L).coerceAtLeast(1L),
      stress = (player.stress - 4).coerceIn(0, 100),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = "Went Freelance: $title",
      description = "Launched independent practice in ${profession.sector.label} earning approx. ${country.currency.format(annualSalary)}/yr.",
      deltaSummary = "Freelance ${country.currency.format(annualSalary)}/yr",
      isMajor = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      careerHistory = updatedHistory + newCareer,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Now practicing independently as $title.",
      success = true,
    )
  }

  /**
   * Resigns from the player's current job, ending active employment cleanly.
   */
  fun resignFromJob(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || player.occupationId == null) {
      return EngineActionResult(snapshot, null, "You don't currently hold an active job.", success = false)
    }

    val date = snapshot.world.currentDate
    val previousTitle = player.occupationTitle
    val updatedHistory = snapshot.careerHistory.map { career ->
      if (career.isCurrent) career.copy(isCurrent = false, endYear = date.year) else career
    }
    val updatedPlayer = player.copy(
      occupationId = null,
      occupationTitle = "Unemployed",
      employerName = "Independent",
      monthlyIncome = 0L,
      stress = (player.stress - 8).coerceIn(0, 100),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = "Resigned from $previousTitle",
      description = "Stepped down from $previousTitle at ${player.employerName}.",
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      careerHistory = updatedHistory,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Resigned from $previousTitle.",
      success = true,
    )
  }

  /**
   * Retires from active career, closing current employment and calculating monthly pension income.
   */
  fun retireFromCareer(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (player.occupationTitle == "Retired") {
      return EngineActionResult(snapshot, null, "Already retired.", success = false)
    }

    val date = snapshot.world.currentDate
    val age = player.ageAt(date)
    val country = snapshot.countryConfig
    val activePension = snapshot.pensionPolicies.firstOrNull { it.countryId == country.id }
    val minRetireAge = ((activePension?.eligibilityAge ?: country.retirementAge) - 5).coerceAtLeast(50)
    if (age < minRetireAge && player.workExperienceYears < 25) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Early retirement requires age $minRetireAge+ or 25+ years of work experience.",
        success = false,
      )
    }

    val updatedHistory = snapshot.careerHistory.map { career ->
      if (career.isCurrent) career.copy(isCurrent = false, endYear = date.year) else career
    }
    val monthlyPension = computeMonthlyPension(player, country, activePension)
    val updatedPlayer = player.copy(
      occupationId = null,
      occupationTitle = "Retired",
      employerName = "Pension & Retirement",
      monthlyIncome = monthlyPension,
      stress = (player.stress - 15).coerceIn(0, 100),
      happiness = (player.happiness + 8).coerceIn(0, 100),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.LIFE_MILESTONE,
      title = "Retired from Career",
      description = "Entered retirement after ${player.workExperienceYears} years of work with monthly pension of ${country.currency.format(monthlyPension)}.",
      deltaSummary = "Pension ${country.currency.format(monthlyPension)}/mo",
      isMajor = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      careerHistory = updatedHistory,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Retired with ${country.currency.format(monthlyPension)}/month pension.",
      success = true,
    )
  }

  /**
   * Processes annual career growth, retirement savings contributions, and performance drift during `ageUp`.
   */
  fun processAnnualCareerTick(
    player: Character,
    countryState: CountryRuntimeState,
    careerHistory: List<CareerRecord>,
    rng: DeterministicRng,
  ): Pair<Character, List<CareerRecord>> {
    val occId = player.occupationId
    if (!player.isAlive || occId == null) return player to careerHistory

    val profession = professionCatalog.findProfession(occId)
    val baseGrowth = (profession?.annualGrowthPct ?: 3.0) / 100.0
    val macroBoost = when (countryState.macroCycle) {
      MacroCycle.EXPANSION -> 0.015
      MacroCycle.STEADY -> 0.005
      MacroCycle.SLOWDOWN -> -0.005
      MacroCycle.RECESSION -> -0.015
    }
    val perfFactor = (player.jobPerformance - 55) * 0.0005
    val growthRate = (baseGrowth + macroBoost + perfFactor).coerceIn(0.0, 0.14)

    val currentAnnual = (player.monthlyIncome * 12L).coerceAtLeast(0L)
    val nextAnnual = (currentAnnual * (1.0 + growthRate)).roundToLong()
    val retirementContribution = (nextAnnual * 0.05).roundToLong().coerceAtLeast(0L)

    val repBump = if (player.reputation < 85 && (profession?.reputationGain ?: 0) > 0 && rng.chance(0.5)) 1 else 0
    val perfDrift = rng.nextInt(-2, 4)

    val updatedPlayer = player.copy(
      monthlyIncome = (nextAnnual / 12L).coerceAtLeast(player.monthlyIncome),
      retirementSavings = player.retirementSavings + retirementContribution,
      reputation = (player.reputation + repBump).coerceIn(0, 100),
      jobPerformance = (player.jobPerformance + perfDrift).coerceIn(20, 100),
    )

    val updatedHistory = careerHistory.map { career ->
      if (career.isCurrent) career.copy(annualSalary = nextAnnual) else career
    }

    return updatedPlayer to updatedHistory
  }

  private fun computeMonthlyPension(
    player: Character,
    country: CountryConfig,
    pensionPolicy: PensionPolicy? = null,
  ): Long {
    val savingsDrawdown = player.retirementSavings / 240L
    val statePension = (500.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val expBonus = (player.workExperienceYears * 35.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val levelBonus = (player.careerLevel * 120.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val policyReplacementBonus = if (pensionPolicy != null && player.monthlyIncome > 0L) {
      val seniorityRatio = (player.workExperienceYears / 30.0).coerceIn(0.15, 1.0)
      (player.monthlyIncome * (pensionPolicy.replacementRatePct / 100.0) * seniorityRatio * 0.45).roundToLong()
    } else {
      0L
    }
    return (savingsDrawdown + statePension + expBonus + levelBonus + policyReplacementBonus).coerceAtLeast(0L)
  }

  private fun computeLocalizedBaseSalary(
    profession: ProfessionDefinition,
    country: CountryConfig,
    jobMarketIndex: Double,
    difficultyMultiplier: Double,
  ): Long {
    val raw = profession.baseAnnualSalaryUsd *
      country.currency.usdExchangeRate.coerceAtLeast(0.5) *
      jobMarketIndex.coerceIn(0.6, 1.8) *
      difficultyMultiplier.coerceAtLeast(0.6)
    return ((raw / 100.0).roundToLong() * 100L).coerceAtLeast(1_000L)
  }

  private fun hasCompletedStage(snapshot: GameSnapshot, stage: EducationStage): Boolean {
    if (stage == EducationStage.NONE) return true
    if (stage == EducationStage.PRIMARY) return snapshot.player.educationStage.rank >= EducationStage.PRIMARY.rank
    if (stage == EducationStage.SECONDARY) {
      val age = snapshot.player.ageAt(snapshot.world.currentDate)
      return snapshot.educationHistory.any { it.stage.rank >= EducationStage.SECONDARY.rank && it.completed } ||
        snapshot.player.educationStage.rank >= EducationStage.VOCATIONAL.rank ||
        (snapshot.player.educationStage.rank >= EducationStage.SECONDARY.rank && age >= 17)
    }
    return snapshot.player.educationStage.rank >= stage.rank ||
      snapshot.educationHistory.any { it.completed && it.stage.rank >= stage.rank }
  }

  private fun matchesPreferredFields(snapshot: GameSnapshot, preferredFields: List<String>): Boolean {
    val completedFields = snapshot.educationHistory
      .filter { it.completed && it.stage.rank >= EducationStage.VOCATIONAL.rank }
      .map { it.fieldOfStudy.lowercase() }
    val candidates = (completedFields + listOf(snapshot.player.educationDescription.lowercase()))
      .filter { it.isNotBlank() }

    return candidates.any { studied ->
      preferredFields.any { pref ->
        val p = pref.lowercase()
        val tokens = p.split(" ", "/", "&", ",", "-").filter { it.length >= 3 }
        studied.contains(p) ||
          tokens.any { tok -> studied.contains(tok) } ||
          (tokens.any { it in MED_KEYS } && MED_KEYS.any { studied.contains(it) }) ||
          (tokens.any { it in TECH_KEYS } && TECH_KEYS.any { studied.contains(it) }) ||
          (tokens.any { it in FIN_KEYS } && FIN_KEYS.any { studied.contains(it) }) ||
          (tokens.any { it in LAW_KEYS } && LAW_KEYS.any { studied.contains(it) })
      }
    }
  }

  private fun employerSuffix(sector: ProfessionSector, countryId: String): String =
    when (sector) {
      ProfessionSector.MEDICINE -> when (countryId) {
        CountryIds.UNITED_KINGDOM -> "NHS Trust Hospital"
        else -> "Medical Center"
      }
      ProfessionSector.LAW -> "Law Associates"
      ProfessionSector.TECHNOLOGY -> "Tech Systems"
      ProfessionSector.SCIENCE -> "Research Institute"
      ProfessionSector.EDUCATION -> "Academy & University"
      ProfessionSector.FINANCE -> "Capital Group"
      ProfessionSector.PUBLIC_SERVICE -> "Civic Administration"
      ProfessionSector.MEDIA_ARTS -> "Media Network"
      ProfessionSector.BUSINESS_CORP -> "Global Partners"
      ProfessionSector.TRADES_LOGISTICS -> "Operations & Logistics"
      ProfessionSector.SPORTS -> "Athletic Club"
    }

  /**
   * Starts an interactive 3-question job interview before onboarding into [professionId].
   */
  fun startJobInterview(snapshot: GameSnapshot, professionId: String): EngineActionResult {
    val eligibility = getProfessionEligibilities(snapshot).firstOrNull { it.profession.id == professionId }
      ?: return EngineActionResult(snapshot, null, "Profession '$professionId' not found.", success = false)
    if (!eligibility.isEligible) {
      return EngineActionResult(snapshot, null, eligibility.missingRequirements.joinToString(" "), success = false)
    }
    val profession = eligibility.profession
    val city = snapshot.countryConfig.findCity(snapshot.player.cityId)
    val employerName = "${city.name} ${employerSuffix(profession.sector, snapshot.countryConfig.id)}"
    val questions = buildInterviewQuestions(profession)
    val session = PendingInterviewSession(
      professionId = profession.id,
      professionTitle = profession.title,
      employerName = employerName,
      localizedAnnualSalary = eligibility.localizedAnnualSalary,
      questions = questions,
      currentIndex = 0,
      correctCount = 0,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(pendingInterview = session),
      loggedEvent = null,
      feedbackMessage = "Interview started with $employerName for ${profession.title}.",
      success = true,
    )
  }

  /**
   * Answers the current question in [GameSnapshot.pendingInterview] and hires on final pass.
   */
  fun answerJobInterviewQuestion(snapshot: GameSnapshot, optionIndex: Int): EngineActionResult {
    val session = snapshot.pendingInterview
      ?: return EngineActionResult(snapshot, null, "No active interview in progress.", success = false)
    val q = session.questions.getOrNull(session.currentIndex)
      ?: return EngineActionResult(snapshot.copy(pendingInterview = null), null, "Interview already concluded.", success = false)

    val isCorrect = optionIndex == q.bestOptionIndex
    val nextCorrect = session.correctCount + if (isCorrect) 1 else 0
    val nextIndex = session.currentIndex + 1

    if (nextIndex < session.questions.size) {
      val updatedSession = session.copy(currentIndex = nextIndex, correctCount = nextCorrect)
      return EngineActionResult(
        snapshot = snapshot.copy(pendingInterview = updatedSession),
        loggedEvent = null,
        feedbackMessage = if (isCorrect) "Strong answer! Moving to next interview question." else "Noted — advancing to next question.",
        success = true,
      )
    }

    // Final evaluation: pass if >=2/3 answers strong OR charisma/fame softens 1/3
    val fameBonus = snapshot.fameProfile.fameScore >= 35
    val charmPass = snapshot.player.traits.charisma >= 75
    val passed = nextCorrect >= 2 || (nextCorrect == 1 && (fameBonus || charmPass))

    val cleared = snapshot.copy(pendingInterview = null)
    if (!passed) {
      val date = snapshot.world.currentDate
      val seqNo = snapshot.world.nextSequenceNo
      val failEvent = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.CAREER,
        title = "Interview Declined: ${session.professionTitle}",
        description = "Completed interview at ${session.employerName} ($nextCorrect/${session.questions.size}), but another candidate was chosen.",
      )
      return EngineActionResult(
        snapshot = cleared.copy(
          world = cleared.world.copy(nextSequenceNo = seqNo + 1L),
          player = cleared.player.copy(stress = (cleared.player.stress + 3).coerceIn(0, 100)),
          recentEvents = (cleared.recentEvents + failEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = cleared.totalEventCount + 1,
        ),
        loggedEvent = failEvent,
        feedbackMessage = "Interview unsuccessful ($nextCorrect/${session.questions.size}). Try polishing skills or another role.",
        success = false,
      )
    }

    val hired = applyForProfession(cleared, session.professionId)
    if (!hired.success) return hired
    // Perfect 3/3 earns a +6% signing bonus / starting performance bump!
    if (nextCorrect == session.questions.size) {
      val signingBonus = (hired.snapshot.player.monthlyIncome * 0.5).roundToLong().coerceAtLeast(100L)
      val boostedPlayer = hired.snapshot.player.copy(
        cash = hired.snapshot.player.cash + signingBonus,
        jobPerformance = (hired.snapshot.player.jobPerformance + 8).coerceIn(0, 100),
      )
      val currency = snapshot.countryConfig.currency
      return hired.copy(
        snapshot = hired.snapshot.copy(player = boostedPlayer),
        feedbackMessage = "${hired.feedbackMessage} Nailed 3/3 interview questions (+${currency.format(signingBonus)} signing bonus)!",
      )
    }
    return hired
  }

  /**
   * Executes a profession-specific specialty action based on the player's current sector.
   */
  fun performSpecialtyWorkAction(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    val occId = player.occupationId
    if (!player.isAlive || occId == null || snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Requires an active job outside prison.", success = false)
    }
    val profession = professionCatalog.findProfession(occId)
      ?: return EngineActionResult(snapshot, null, "Profession not found.", success = false)

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val wp = snapshot.workplaceState

    val actionTitle = when (profession.sector) {
      ProfessionSector.MEDICINE -> "Lead Clinical Case Conference"
      ProfessionSector.LAW -> "Deliver Key Courtroom Argument"
      ProfessionSector.TECHNOLOGY -> "Ship Critical Architecture Release"
      ProfessionSector.SCIENCE -> "Publish Peer-Reviewed Breakthrough"
      ProfessionSector.EDUCATION -> "Lead Honors Research Seminar"
      ProfessionSector.FINANCE -> "Close Institutional Advisory Mandate"
      ProfessionSector.PUBLIC_SERVICE -> "Draft Civic Implementation Brief"
      ProfessionSector.MEDIA_ARTS -> "Headline Live Broadcast / Performance"
      ProfessionSector.BUSINESS_CORP -> "Execute Cross-Division Turnaround"
      ProfessionSector.TRADES_LOGISTICS -> "Lead Safety & Fleet Overhaul"
      ProfessionSector.SPORTS -> "Clutch Championship Training & Match"
    }

    val perfGain = rng.nextInt(5, 10)
    val fameGain = when (profession.sector) {
      ProfessionSector.MEDIA_ARTS, ProfessionSector.SPORTS -> rng.nextInt(3, 7)
      ProfessionSector.SCIENCE, ProfessionSector.PUBLIC_SERVICE, ProfessionSector.LAW -> rng.nextInt(1, 3)
      else -> 0
    }
    val bonusPay = if (rng.chance(0.55)) {
      (player.monthlyIncome * rng.nextInt(10, 25) / 100.0).roundToLong()
    } else {
      0L
    }

    val updatedWorkplace = wp.copy(
      bossRapport = (wp.bossRapport + rng.nextInt(3, 7)).coerceIn(0, 100),
      colleagueHarmony = (wp.colleagueHarmony + rng.nextInt(2, 5)).coerceIn(0, 100),
      specialProjectsCompleted = wp.specialProjectsCompleted + 1,
    )
    val updatedPlayer = player.copy(
      jobPerformance = (player.jobPerformance + perfGain).coerceIn(0, 100),
      reputation = (player.reputation + 2).coerceIn(0, 100),
      cash = player.cash + bonusPay,
      stress = (player.stress + 3).coerceIn(0, 100),
    )
    val updatedFame = snapshot.fameProfile.copy(
      fameScore = (snapshot.fameProfile.fameScore + fameGain).coerceIn(0, 100),
      followersCount = snapshot.fameProfile.followersCount + fameGain * 180L,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val bonusText = if (bonusPay > 0L) " Earned ${snapshot.countryConfig.currency.format(bonusPay)} performance award." else ""
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = actionTitle,
      description = "Completed '$actionTitle' as ${player.occupationTitle} at ${player.employerName}.$bonusText",
      deltaSummary = "Performance +$perfGain%" + if (fameGain > 0) ", Fame +$fameGain" else "",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        workplaceState = updatedWorkplace,
        fameProfile = updatedFame,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "$actionTitle completed!$bonusText",
      success = true,
    )
  }

  /**
   * Builds workplace rapport with manager/colleagues or confronts a workplace rival.
   */
  fun interactWorkplace(snapshot: GameSnapshot, confrontRival: Boolean): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || player.occupationId == null) {
      return EngineActionResult(snapshot, null, "Need an active job for workplace interactions.", success = false)
    }
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val wp = snapshot.workplaceState
    val rival = wp.workplaceRivalName ?: "Alex Cole"
    val boss = wp.bossName.ifBlank { "Department Lead" }

    val (nextWp, nextPlayer, title, desc) = if (confrontRival) {
      val win = rng.chance(0.45 + player.traits.charisma / 220.0 + player.jobPerformance / 250.0)
      if (win) {
        Quad(
          wp.copy(bossRapport = (wp.bossRapport + 4).coerceIn(0, 100), colleagueHarmony = (wp.colleagueHarmony + 3).coerceIn(0, 100)),
          player.copy(reputation = (player.reputation + 2).coerceIn(0, 100), stress = (player.stress - 2).coerceIn(0, 100)),
          "Outmaneuvered Workplace Rival",
          "Presented solid data when $rival challenged your project, earning respect from $boss.",
        )
      } else {
        Quad(
          wp.copy(colleagueHarmony = (wp.colleagueHarmony - 6).coerceIn(0, 100), warningCount = wp.warningCount + 1),
          player.copy(stress = (player.stress + 5).coerceIn(0, 100), happiness = (player.happiness - 3).coerceIn(0, 100)),
          "Tense Clashes at Office",
          "Friction with $rival escalated in front of $boss, adding workplace tension.",
        )
      }
    } else {
      Quad(
        wp.copy(bossRapport = (wp.bossRapport + rng.nextInt(5, 10)).coerceIn(0, 100), colleagueHarmony = (wp.colleagueHarmony + rng.nextInt(5, 9)).coerceIn(0, 100)),
        player.copy(happiness = (player.happiness + 3).coerceIn(0, 100), stress = (player.stress - 3).coerceIn(0, 100)),
        "Team Lunch & Alignment",
        "Synced cleanly with $boss and teammates, lifting office morale.",
      )
    }

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = title,
      description = desc,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = nextPlayer,
        workplaceState = nextWp,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = desc,
      success = true,
    )
  }

  /**
   * Conducts an annual workplace performance review: boosts pay/rating or issues warnings / dismissal if severe.
   */
  fun runPerformanceReview(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    val occId = player.occupationId
    if (!player.isAlive || occId == null) {
      return EngineActionResult(snapshot, null, "Need an active job for a performance review.", success = false)
    }
    val date = snapshot.world.currentDate
    val wp = snapshot.workplaceState
    val composite = (player.jobPerformance * 0.65 + wp.bossRapport * 0.25 + wp.colleagueHarmony * 0.10)
    val rating = when {
      composite >= 84 -> 5
      composite >= 70 -> 4
      composite >= 52 -> 3
      composite >= 35 -> 2
      else -> 1
    }

    val seqNo = snapshot.world.nextSequenceNo
    if (rating == 1 && wp.warningCount >= 1) {
      // Dismissal!
      val oldTitle = player.occupationTitle
      val updatedHistory = snapshot.careerHistory.map { if (it.isCurrent) it.copy(isCurrent = false, endYear = date.year) else it }
      val dismissedPlayer = player.copy(
        occupationId = null,
        occupationTitle = "Unemployed",
        employerName = "Independent",
        monthlyIncome = 0L,
        happiness = (player.happiness - 12).coerceIn(0, 100),
        stress = (player.stress + 12).coerceIn(0, 100),
        reputation = (player.reputation - 4).coerceIn(0, 100),
      )
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.CAREER,
        title = "Dismissed from $oldTitle",
        description = "Following consecutive poor reviews, ${player.employerName} terminated your position.",
        isMajor = true,
      )
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
          player = dismissedPlayer,
          careerHistory = updatedHistory,
          workplaceState = wp.copy(warningCount = wp.warningCount + 1, annualReviewRating = 1, lastReviewSummary = "Dismissed"),
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        loggedEvent = event,
        feedbackMessage = "Dismissed from $oldTitle due to poor review performance.",
        success = true,
      )
    }

    val nextWarnings = if (rating <= 2) wp.warningCount + 1 else (wp.warningCount - 1).coerceAtLeast(0)
    val bonus = when (rating) {
      5 -> (player.monthlyIncome * 0.75).roundToLong()
      4 -> (player.monthlyIncome * 0.30).roundToLong()
      else -> 0L
    }
    val summary = when (rating) {
      5 -> "5/5 Exceeds Expectations (+${snapshot.countryConfig.currency.format(bonus)} bonus)"
      4 -> "4/5 Strong Contributor (+${snapshot.countryConfig.currency.format(bonus)} bonus)"
      3 -> "3/5 Meets Expectations"
      2 -> "2/5 Needs Improvement (Warning issued)"
      else -> "1/5 Critical Warning — Risk of Dismissal"
    }
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CAREER,
      title = "Annual Review: $rating/5 Stars",
      description = "$summary at ${player.employerName}.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = player.copy(cash = player.cash + bonus),
        workplaceState = wp.copy(annualReviewRating = rating, warningCount = nextWarnings, lastReviewSummary = summary),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = summary,
      success = true,
    )
  }

  private fun buildInterviewQuestions(profession: ProfessionDefinition): List<InterviewQuestion> =
    listOf(
      InterviewQuestion(
        prompt = "Why do you want to join as ${profession.title}?",
        options = listOf(
          "I just want high pay quickly.",
          "I bring strong fundamentals in ${profession.sector.label} and long-term drive.",
          "I had no other options available.",
        ),
        bestOptionIndex = 1,
        statHint = "Demonstrates alignment & ambition",
      ),
      InterviewQuestion(
        prompt = "How do you handle a high-stakes setback under tight deadlines?",
        options = listOf(
          "Break down the root cause, align stakeholders cleanly, and execute step-by-step.",
          "Blame the previous team and wait for direction.",
          "Rush an untested fix without reviewing risks.",
        ),
        bestOptionIndex = 0,
        statHint = "Tests discipline & analytical poise",
      ),
      InterviewQuestion(
        prompt = "Where do you aim to contribute in your first year in ${profession.sector.label}?",
        options = listOf(
          "Keep my head down and avoid new responsibilities.",
          "Deliver reliable outcomes while elevating team execution.",
          "Promise impossible targets to sound impressive.",
        ),
        bestOptionIndex = 1,
        statHint = "Tests judgment & leadership",
      ),
    )

  private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

  companion object {
    private val RESTRICTED_RECORD_SECTORS = setOf(
      ProfessionSector.PUBLIC_SERVICE,
      ProfessionSector.LAW,
      ProfessionSector.MEDICINE,
      ProfessionSector.FINANCE,
    )
    private val MED_KEYS = setOf("med", "medicine", "medical", "clinical", "mbbs", "md", "surgery", "nursing", "health")
    private val TECH_KEYS = setOf("computer", "software", "engineering", "tech", "data", "ai", "cyber")
    private val FIN_KEYS = setOf("finance", "accounting", "business", "economics", "mba", "banking")
    private val LAW_KEYS = setOf("law", "legal", "llb", "jd", "jurisprudence")
  }
}
