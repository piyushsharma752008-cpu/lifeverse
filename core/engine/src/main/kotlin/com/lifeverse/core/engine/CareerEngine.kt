package com.lifeverse.core.engine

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
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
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
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      careerHistory = updatedHistory + newCareer,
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

  companion object {
    private val MED_KEYS = setOf("med", "medicine", "medical", "clinical", "mbbs", "md", "surgery", "nursing", "health")
    private val TECH_KEYS = setOf("computer", "software", "engineering", "tech", "data", "ai", "cyber")
    private val FIN_KEYS = setOf("finance", "accounting", "business", "economics", "mba", "banking")
    private val LAW_KEYS = setOf("law", "legal", "llb", "jd", "jurisprudence")
  }
}
