package com.lifeverse.core.engine

import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.DiplomacyRelation
import com.lifeverse.core.model.EducationRecord
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.ExamCatalog
import com.lifeverse.core.model.ExamCategory
import com.lifeverse.core.model.ExamDefinition
import com.lifeverse.core.model.ExamRecord
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SocialPost
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin higher-education enrollment, scholarship awards, annual degree progression & graduation,
 * domestic & foreign licensing exam prep/attempts, and international skilled migration engine.
 */
class EducationAndExamEngine(
  private val examCatalog: ExamCatalog,
  private val characterEngine: CharacterEngine = CharacterEngine(),
  private val worldEngine: WorldEngine = WorldEngine(),
) {

  private data class ProgramBlueprint(
    val id: String,
    val stage: EducationStage,
    val title: String,
    val fieldOfStudy: String,
    val durationYears: Int,
    val baseAnnualTuitionUsd: Long,
    val minRequiredStage: EducationStage,
    val requiredFieldKeywords: List<String> = emptyList(),
    val entranceExamByCountry: Map<String, List<String>> = emptyMap(),
    val minIntelligence: Int = 30,
    val minGpa: Double = 0.0,
  )

  private val programBlueprints: List<ProgramBlueprint> = listOf(
    ProgramBlueprint(
      id = "edu_voc_tech",
      stage = EducationStage.VOCATIONAL,
      title = "Vocational Technical & Trades Diploma",
      fieldOfStudy = "Applied Trades & Operations",
      durationYears = 2,
      baseAnnualTuitionUsd = 3_800L,
      minRequiredStage = EducationStage.SECONDARY,
      minIntelligence = 25,
    ),
    ProgramBlueprint(
      id = "edu_voc_nursing",
      stage = EducationStage.VOCATIONAL,
      title = "Nursing & Allied Health Diploma",
      fieldOfStudy = "Nursing & Allied Health",
      durationYears = 2,
      baseAnnualTuitionUsd = 4_600L,
      minRequiredStage = EducationStage.SECONDARY,
      minIntelligence = 40,
    ),
    ProgramBlueprint(
      id = "edu_uni_cs",
      stage = EducationStage.UNIVERSITY,
      title = "Computer Science & Engineering",
      fieldOfStudy = "Computer Science & Engineering",
      durationYears = 4,
      baseAnnualTuitionUsd = 11_500L,
      minRequiredStage = EducationStage.SECONDARY,
      entranceExamByCountry = mapOf(
        CountryIds.INDIA to listOf("JEE_MAIN"),
        CountryIds.UNITED_STATES to listOf("SAT_ACT"),
      ),
      minIntelligence = 48,
    ),
    ProgramBlueprint(
      id = "edu_uni_medicine",
      stage = EducationStage.UNIVERSITY,
      title = "Medicine (MBBS / MD)",
      fieldOfStudy = "Medicine & Clinical Sciences",
      durationYears = 4,
      baseAnnualTuitionUsd = 17_500L,
      minRequiredStage = EducationStage.SECONDARY,
      entranceExamByCountry = mapOf(
        CountryIds.INDIA to listOf("NEET_UG"),
        CountryIds.UNITED_KINGDOM to listOf("UCAT"),
        CountryIds.AUSTRALIA to listOf("ATAR_MED"),
        CountryIds.UNITED_STATES to listOf("MCAT", "SAT_ACT"),
      ),
      minIntelligence = 58,
    ),
    ProgramBlueprint(
      id = "edu_uni_law",
      stage = EducationStage.UNIVERSITY,
      title = "Law (LLB / JD Track)",
      fieldOfStudy = "Law & Jurisprudence",
      durationYears = 4,
      baseAnnualTuitionUsd = 13_500L,
      minRequiredStage = EducationStage.SECONDARY,
      entranceExamByCountry = mapOf(
        CountryIds.INDIA to listOf("CLAT"),
        CountryIds.UNITED_STATES to listOf("LSAT", "SAT_ACT"),
      ),
      minIntelligence = 52,
    ),
    ProgramBlueprint(
      id = "edu_uni_business",
      stage = EducationStage.UNIVERSITY,
      title = "Business & Economics",
      fieldOfStudy = "Business, Finance & Economics",
      durationYears = 4,
      baseAnnualTuitionUsd = 10_500L,
      minRequiredStage = EducationStage.SECONDARY,
      entranceExamByCountry = mapOf(
        CountryIds.UNITED_STATES to listOf("SAT_ACT"),
      ),
      minIntelligence = 42,
    ),
    ProgramBlueprint(
      id = "edu_uni_biology",
      stage = EducationStage.UNIVERSITY,
      title = "Biological Sciences",
      fieldOfStudy = "Biological & Health Sciences",
      durationYears = 4,
      baseAnnualTuitionUsd = 10_000L,
      minRequiredStage = EducationStage.SECONDARY,
      entranceExamByCountry = mapOf(
        CountryIds.UNITED_STATES to listOf("SAT_ACT"),
      ),
      minIntelligence = 46,
    ),
    ProgramBlueprint(
      id = "edu_uni_journalism",
      stage = EducationStage.UNIVERSITY,
      title = "Journalism & Arts",
      fieldOfStudy = "Journalism, Media & Arts",
      durationYears = 4,
      baseAnnualTuitionUsd = 9_000L,
      minRequiredStage = EducationStage.SECONDARY,
      minIntelligence = 38,
    ),
    ProgramBlueprint(
      id = "edu_pg_mba",
      stage = EducationStage.POSTGRADUATE,
      title = "Master of Business Administration (MBA)",
      fieldOfStudy = "Business Administration & Finance",
      durationYears = 2,
      baseAnnualTuitionUsd = 21_000L,
      minRequiredStage = EducationStage.UNIVERSITY,
      minIntelligence = 50,
      minGpa = 2.6,
    ),
    ProgramBlueprint(
      id = "edu_pg_msc",
      stage = EducationStage.POSTGRADUATE,
      title = "MSc in Science & Engineering",
      fieldOfStudy = "Science, Computer Science & Engineering",
      durationYears = 2,
      baseAnnualTuitionUsd = 15_500L,
      minRequiredStage = EducationStage.UNIVERSITY,
      requiredFieldKeywords = listOf("computer", "engineering", "science", "bio", "math", "tech"),
      minIntelligence = 55,
      minGpa = 2.8,
    ),
    ProgramBlueprint(
      id = "edu_pg_residency",
      stage = EducationStage.POSTGRADUATE,
      title = "Specialist Medical Residency",
      fieldOfStudy = "Medicine & Specialist Residency",
      durationYears = 2,
      baseAnnualTuitionUsd = 14_500L,
      minRequiredStage = EducationStage.UNIVERSITY,
      requiredFieldKeywords = listOf("med", "clinical", "bio", "health"),
      entranceExamByCountry = mapOf(
        CountryIds.UNITED_STATES to listOf("MCAT"),
        CountryIds.INDIA to listOf("NEET_PG"),
      ),
      minIntelligence = 60,
      minGpa = 2.8,
    ),
    ProgramBlueprint(
      id = "edu_phd",
      stage = EducationStage.DOCTORATE,
      title = "Doctorate (PhD)",
      fieldOfStudy = "Doctoral Research & Academia",
      durationYears = 3,
      baseAnnualTuitionUsd = 8_500L,
      minRequiredStage = EducationStage.UNIVERSITY,
      minIntelligence = 65,
      minGpa = 3.1,
    ),
  )

  /**
   * Lists higher-education and vocational programs localized to the player's current country,
   * evaluating entrance exams, prior degree requirements, and intelligence thresholds.
   */
  fun getAvailableEducationPrograms(snapshot: GameSnapshot): List<EducationProgramOption> {
    val player = snapshot.player
    val age = player.ageAt(snapshot.world.currentDate)
    val country = snapshot.countryConfig
    val hasActiveEnrollment = snapshot.educationHistory.any {
      !it.completed && it.stage.rank >= EducationStage.VOCATIONAL.rank
    }
    val bestGpa = snapshot.educationHistory.filter { it.completed }.maxOfOrNull { it.gpa } ?: 0.0

    return programBlueprints.map { blueprint ->
      val requiredExamId = resolveEntranceExamId(blueprint, country.id)
      val annualTuition = localizeAnnualTuition(blueprint, country)
      val missingReason = when {
        !player.isAlive -> "Character is no longer alive."
        hasActiveEnrollment -> "Finish your current degree before enrolling in another."
        age < 17 -> "Must be at least 17 years old."
        !hasCompletedStage(snapshot, blueprint.minRequiredStage) ->
          "Requires completing ${blueprint.minRequiredStage.label}."
        blueprint.requiredFieldKeywords.isNotEmpty() &&
          !matchesAnyFieldKeyword(snapshot, blueprint.requiredFieldKeywords) ->
          "Requires prior background in ${blueprint.requiredFieldKeywords.take(3).joinToString(" / ")}."
        player.traits.intelligence < blueprint.minIntelligence ->
          "Requires Intelligence >= ${blueprint.minIntelligence}."
        blueprint.minGpa > 0.0 && bestGpa > 0.0 && bestGpa < blueprint.minGpa ->
          "Requires prior GPA >= ${formatTwoDecimals(blueprint.minGpa)}."
        requiredExamId != null && snapshot.examRecords.none { it.examId == requiredExamId && it.passed } -> {
          val examCode = examCatalog.findExam(requiredExamId)?.shortCode ?: requiredExamId
          "Requires passing $examCode entrance exam."
        }
        snapshot.educationHistory.any {
          it.completed && it.stage == blueprint.stage && it.fieldOfStudy == blueprint.fieldOfStudy
        } -> "Already completed ${blueprint.title}."
        else -> null
      }

      EducationProgramOption(
        id = blueprint.id,
        stage = blueprint.stage,
        title = blueprint.title,
        fieldOfStudy = blueprint.fieldOfStudy,
        durationYears = blueprint.durationYears,
        annualTuitionLocal = annualTuition,
        requiredExamId = requiredExamId,
        isEligible = missingReason == null,
        missingReason = missingReason,
      )
    }
  }

  /**
   * Enrolls the player in [programId], awarding merit/need scholarships and optionally creating
   * a student loan when cash is tight.
   */
  fun enrollInEducation(
    snapshot: GameSnapshot,
    programId: String,
    useStudentLoan: Boolean = false,
  ): EngineActionResult {
    val option = getAvailableEducationPrograms(snapshot).firstOrNull { it.id == programId }
      ?: return EngineActionResult(snapshot, null, "Unknown education program '$programId'.", success = false)

    if (!option.isEligible) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = option.missingReason ?: "Not eligible for ${option.title}.",
        success = false,
      )
    }

    val blueprint = programBlueprints.first { it.id == programId }
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val city = country.findCity(player.cityId)

    val scholarshipPct = calculateScholarshipPct(player, snapshot.educationHistory, blueprint.stage)
    val netAnnualTuition = (option.annualTuitionLocal * (100 - scholarshipPct) / 100.0)
      .roundToLong()
      .coerceAtLeast(0L)

    var updatedPlayer = player
    val updatedLoans = snapshot.loans.toMutableList()
    var loanTaken = 0L

    if (netAnnualTuition > 0L) {
      if (player.cash >= netAnnualTuition) {
        updatedPlayer = updatedPlayer.copy(cash = player.cash - netAnnualTuition)
      } else if (useStudentLoan) {
        val totalProgramCost = netAnnualTuition * blueprint.durationYears
        val shortfall = (totalProgramCost - player.cash).coerceAtLeast(netAnnualTuition)
        loanTaken = shortfall
        val nextLoanId = (updatedLoans.maxOfOrNull { it.id } ?: 0L) + 1L
        val rate = 5.5
        val termMonths = 120
        val monthlyPayment = computeMonthlyLoanPayment(shortfall, rate, termMonths)
        updatedLoans.add(
          LoanRecord(
            id = nextLoanId,
            characterId = player.id,
            loanType = "STUDENT",
            principal = shortfall,
            remainingBalance = shortfall,
            annualInterestRatePct = rate,
            monthlyPayment = monthlyPayment,
            remainingMonths = termMonths,
            originatedYear = date.year,
          )
        )
        val cashAfterTuition = (player.cash + shortfall - netAnnualTuition).coerceAtLeast(0L)
        updatedPlayer = updatedPlayer.copy(
          cash = cashAfterTuition,
          monthlyExpenses = updatedPlayer.monthlyExpenses + monthlyPayment,
        )
      } else {
        val needed = country.currency.formatExact(netAnnualTuition)
        return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "Insufficient cash for ${option.title} first-year tuition ($needed needed after $scholarshipPct% scholarship).",
          success = false,
        )
      }
    }

    val institution = "${city.name} ${country.universityLabel}"
    val nextEduId = (snapshot.educationHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val newRecord = EducationRecord(
      id = nextEduId,
      characterId = player.id,
      stage = blueprint.stage,
      institutionName = institution,
      fieldOfStudy = blueprint.fieldOfStudy,
      startYear = date.year,
      endYear = null,
      gpa = 3.2,
      scholarshipPct = scholarshipPct,
      completed = false,
    )

    updatedPlayer = updatedPlayer.copy(
      educationDescription = "Enrolled: ${blueprint.title} (${blueprint.durationYears} yrs)",
      occupationTitle = if (updatedPlayer.occupationId == null) "${blueprint.stage.label} Student" else updatedPlayer.occupationTitle,
      employerName = if (updatedPlayer.occupationId == null) institution else updatedPlayer.employerName,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val scholarshipText = if (scholarshipPct > 0) " Earned a $scholarshipPct% merit/need scholarship!" else ""
    val loanText = if (loanTaken > 0L) " Originated a student loan of ${country.currency.format(loanTaken)}." else ""
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.EDUCATION,
      title = "Enrolled in ${blueprint.title}",
      description = "Started ${blueprint.durationYears}-year ${blueprint.stage.label.lowercase()} studies in ${blueprint.fieldOfStudy} at $institution.$scholarshipText$loanText",
      deltaSummary = if (netAnnualTuition > 0L && loanTaken == 0L) "Cash -${country.currency.format(netAnnualTuition)}" else "",
      isMajor = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      educationHistory = snapshot.educationHistory + newRecord,
      loans = updatedLoans,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Enrolled in ${blueprint.title} ($scholarshipPct% scholarship).",
      success = true,
    )
  }

  /**
   * Advances any in-progress higher-education enrollment by one academic year during `ageUp`,
   * deducting annual tuition and automatically graduating when [durationYears] are completed.
   */
  fun processAnnualEducationTick(
    player: Character,
    currentDate: SimDate,
    country: CountryConfig,
    educationHistory: List<EducationRecord>,
    loans: List<LoanRecord>,
    rng: DeterministicRng,
  ): AnnualEducationOutcome {
    if (!player.isAlive) {
      return AnnualEducationOutcome(player, educationHistory, loans, emptyList())
    }

    val activeIndex = educationHistory.indexOfFirst {
      !it.completed && it.stage.rank >= EducationStage.VOCATIONAL.rank
    }
    if (activeIndex < 0) {
      return AnnualEducationOutcome(player, educationHistory, loans, emptyList())
    }

    val record = educationHistory[activeIndex]
    val blueprint = programBlueprints.firstOrNull {
      it.stage == record.stage && it.fieldOfStudy == record.fieldOfStudy
    }
    val durationYears = blueprint?.durationYears ?: defaultDurationForStage(record.stage)
    val yearsElapsed = (currentDate.year - record.startYear).coerceAtLeast(0)

    var updatedPlayer = player
    val updatedHistory = educationHistory.toMutableList()
    val updatedLoans = loans.toMutableList()
    val events = mutableListOf<TimeEngine.MilestoneNotice>()

    if (yearsElapsed < durationYears) {
      // Charge ongoing annual tuition for years 2..N
      val annualGross = blueprint?.let { localizeAnnualTuition(it, country) }
        ?: (8_000.0 * country.currency.usdExchangeRate).roundToLong()
      val netTuition = (annualGross * (100 - record.scholarshipPct) / 100.0).roundToLong().coerceAtLeast(0L)
      if (netTuition > 0L) {
        if (updatedPlayer.cash >= netTuition) {
          updatedPlayer = updatedPlayer.copy(cash = updatedPlayer.cash - netTuition)
        } else {
          // Top up existing student loan or issue one cleanly
          val (nextCash, nextSavings, nextDebt) = characterEngine.applyCashDelta(
            cash = updatedPlayer.cash,
            savings = updatedPlayer.savings,
            debt = updatedPlayer.debt,
            delta = -netTuition,
          )
          updatedPlayer = updatedPlayer.copy(cash = nextCash, savings = nextSavings, debt = nextDebt)
        }
      }
      val runningGpa = computeHigherEdGpa(updatedPlayer, rng)
      updatedHistory[activeIndex] = record.copy(gpa = runningGpa)
    } else {
      // Automatic Graduation!
      val finalGpa = computeHigherEdGpa(updatedPlayer, rng)
      updatedHistory[activeIndex] = record.copy(
        endYear = currentDate.year,
        gpa = finalGpa,
        completed = true,
      )
      val nextStage = if (record.stage.rank > updatedPlayer.educationStage.rank) {
        record.stage
      } else {
        updatedPlayer.educationStage
      }
      val intelligenceBoost = rng.nextInt(3, 5)
      val disciplineBoost = rng.nextInt(1, 3)
      updatedPlayer = updatedPlayer.copy(
        educationStage = nextStage,
        educationDescription = "${record.fieldOfStudy} (${record.stage.label})",
        occupationTitle = if (updatedPlayer.occupationId == null) "${record.fieldOfStudy} Graduate" else updatedPlayer.occupationTitle,
        employerName = if (updatedPlayer.occupationId == null) "Independent" else updatedPlayer.employerName,
        reputation = (updatedPlayer.reputation + 4).coerceIn(0, 100),
        happiness = (updatedPlayer.happiness + 8).coerceIn(0, 100),
        traits = updatedPlayer.traits.copy(
          intelligence = updatedPlayer.traits.intelligence + intelligenceBoost,
          discipline = updatedPlayer.traits.discipline + disciplineBoost,
        ).clamped(),
      )
      events.add(
        TimeEngine.MilestoneNotice(
          category = EventCategory.EDUCATION,
          title = "Graduated: ${blueprint?.title ?: record.fieldOfStudy}",
          description = "Earned ${record.stage.label} in ${record.fieldOfStudy} from ${record.institutionName} with GPA ${formatTwoDecimals(finalGpa)}.",
          isMajor = true,
        )
      )
    }

    return AnnualEducationOutcome(updatedPlayer, updatedHistory, updatedLoans, events)
  }

  data class AnnualEducationOutcome(
    val updatedPlayer: Character,
    val updatedEducationHistory: List<EducationRecord>,
    val updatedLoans: List<LoanRecord>,
    val milestones: List<TimeEngine.MilestoneNotice>,
  )

  /**
   * Returns all catalog exams paired with the player's current [ExamRecord] (if any).
   */
  fun getExamStatuses(snapshot: GameSnapshot): List<Pair<ExamDefinition, ExamRecord?>> {
    val byId = snapshot.examRecords.associateBy { it.examId }
    return examCatalog.getAllExams().map { it to byId[it.id] }
  }

  /**
   * Studies for [examId], increasing `prepLevel` (0..100) scaled by intelligence, discipline,
   * patience, and optional paid coaching.
   */
  fun studyForExam(
    snapshot: GameSnapshot,
    examId: String,
    withCoaching: Boolean = false,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    val exam = examCatalog.findExam(examId)
      ?: return EngineActionResult(snapshot, null, "Exam '$examId' not found.", success = false)

    val date = snapshot.world.currentDate
    val age = player.ageAt(date)
    if (age < (exam.minAge - 1).coerceAtLeast(14)) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Too young to prepare for ${exam.shortCode} (minimum age ${exam.minAge}).",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    val city = country.findCity(player.cityId)
    val coachingFee = if (withCoaching) {
      (maxOf(25L, exam.feeUsd / 2L) * country.currency.usdExchangeRate * city.costOfLivingIndex.coerceIn(0.6, 1.5))
        .roundToLong()
        .coerceAtLeast(15L)
    } else {
      0L
    }

    if (coachingFee > player.cash) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Not enough cash for ${exam.shortCode} coaching (${country.currency.formatExact(coachingFee)} needed).",
        success = false,
      )
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val existing = snapshot.examRecords.firstOrNull { it.examId == exam.id }
    val currentPrep = existing?.prepLevel ?: 0

    val stressDrag = if (player.stress >= 80) 4 else 0
    val prepGain = (
      rng.nextInt(10, 16) +
        player.traits.intelligence / 12 +
        player.traits.discipline / 14 +
        player.traits.patience / 22 +
        (if (withCoaching) 15 else 0) -
        stressDrag
      ).coerceAtLeast(6)
    val nextPrep = (currentPrep + prepGain).coerceIn(0, 100)

    val updatedRecord = existing?.copy(prepLevel = nextPrep) ?: ExamRecord(
      id = (snapshot.examRecords.maxOfOrNull { it.id } ?: 0L) + 1L,
      characterId = player.id,
      examId = exam.id,
      examCode = exam.shortCode,
      examName = exam.name,
      targetCountryId = exam.targetCountryId,
      prepLevel = nextPrep,
      attempts = 0,
      bestScore = 0,
      passed = false,
      passedYear = null,
    )

    val updatedRecords = if (existing != null) {
      snapshot.examRecords.map { if (it.examId == exam.id) updatedRecord else it }
    } else {
      snapshot.examRecords + updatedRecord
    }

    val updatedPlayer = player.copy(
      cash = player.cash - coachingFee,
      stress = (player.stress + if (withCoaching) 1 else 2).coerceIn(0, 100),
      traits = player.traits.copy(
        intelligence = player.traits.intelligence + if (withCoaching) 2 else 1,
        discipline = player.traits.discipline + 1,
      ).clamped(),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val methodText = if (withCoaching) "with specialist coaching" else "via focused self-study"
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.EDUCATION,
      title = "Exam Prep: ${exam.shortCode}",
      description = "Studied $methodText for ${exam.name} (readiness $currentPrep% → $nextPrep%).",
      deltaSummary = if (coachingFee > 0L) "Prep $nextPrep%, Cash -${country.currency.format(coachingFee)}" else "Prep $nextPrep%",
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      examRecords = updatedRecords,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "${exam.shortCode} readiness reached $nextPrep%.",
      success = true,
    )
  }

  /**
   * Takes [examId], verifying prerequisites & exam fee, computing deterministic score from
   * `prepLevel`, traits, stress penalty, RNG variance, and up to +18% interactive quiz bonus.
   */
  fun takeExam(
    snapshot: GameSnapshot,
    examId: String,
    quizCorrectCount: Int = 0,
    quizTotalCount: Int = 0,
  ): ExamAttemptResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val exam = examCatalog.findExam(examId)
      ?: throw IllegalArgumentException("Unknown exam '$examId'.")

    val existing = snapshot.examRecords.firstOrNull { it.examId == exam.id } ?: ExamRecord(
      id = (snapshot.examRecords.maxOfOrNull { it.id } ?: 0L) + 1L,
      characterId = player.id,
      examId = exam.id,
      examCode = exam.shortCode,
      examName = exam.name,
      targetCountryId = exam.targetCountryId,
      prepLevel = 0,
      attempts = 0,
      bestScore = 0,
      passed = false,
      passedYear = null,
    )

    val missingReason = validateExamEligibility(snapshot, exam)
    val feeLocal = (exam.feeUsd * country.currency.usdExchangeRate).roundToLong().coerceAtLeast(0L)
    val failureReason = missingReason ?: if (player.cash < feeLocal) {
      "Insufficient cash for ${exam.shortCode} fee (${country.currency.formatExact(feeLocal)} needed)."
    } else null

    if (failureReason != null) {
      val seqNo = snapshot.world.nextSequenceNo
      val blockedEvent = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.EDUCATION,
        title = "Exam Ineligible: ${exam.shortCode}",
        description = failureReason,
      )
      return ExamAttemptResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
          recentEvents = (snapshot.recentEvents + blockedEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        examRecord = existing,
        scoreAchieved = 0,
        passed = false,
        loggedEvent = blockedEvent,
        feedbackMessage = failureReason,
      )
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val prepFactor = existing.prepLevel / 100.0
    val traitFactor = (player.traits.intelligence * 0.55 + player.traits.discipline * 0.30 + player.traits.patience * 0.15) / 100.0
    val stressPenalty = if (player.stress > 60) (player.stress - 60) * 0.004 else 0.0
    val difficultyPenalty = (exam.difficultyRating - 50) * 0.0022
    val quizBonus = if (quizTotalCount > 0) {
      (quizCorrectCount.coerceIn(0, quizTotalCount).toDouble() / quizTotalCount.toDouble()) * 0.18
    } else {
      0.0
    }
    val variance = (rng.nextDouble() - 0.5) * 0.07

    val performance = (0.18 + 0.50 * prepFactor + 0.24 * traitFactor - stressPenalty - difficultyPenalty + quizBonus + variance)
      .coerceIn(0.05, 1.05)
    val passCut = 0.62
    val passedNow = performance >= passCut

    val scoreAchieved = if (passedNow) {
      (exam.passingScore + ((performance - passCut) / 0.38) * (exam.maxScore - exam.passingScore))
        .roundToInt()
        .coerceIn(exam.passingScore, exam.maxScore)
    } else {
      ((performance / passCut) * (exam.passingScore - 1).coerceAtLeast(0))
        .roundToInt()
        .coerceIn(0, (exam.passingScore - 1).coerceAtLeast(0))
    }

    val updatedRecord = existing.copy(
      attempts = existing.attempts + 1,
      bestScore = maxOf(existing.bestScore, scoreAchieved),
      passed = existing.passed || passedNow,
      passedYear = existing.passedYear ?: (if (passedNow) date.year else null),
    )

    val updatedRecords = if (snapshot.examRecords.any { it.examId == exam.id }) {
      snapshot.examRecords.map { if (it.examId == exam.id) updatedRecord else it }
    } else {
      snapshot.examRecords + updatedRecord
    }

    val updatedPlayer = player.copy(
      cash = player.cash - feeLocal,
      happiness = (player.happiness + if (passedNow) 7 else -4).coerceIn(0, 100),
      reputation = (player.reputation + if (passedNow) 4 else 0).coerceIn(0, 100),
      stress = (player.stress + if (passedNow) -2 else 4).coerceIn(0, 100),
      traits = player.traits.copy(
        intelligence = player.traits.intelligence + if (passedNow) 2 else 0,
      ).clamped(),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val outcomeWord = if (passedNow) "PASSED" else "Did Not Pass"
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.EDUCATION,
      title = "${exam.shortCode}: $outcomeWord ($scoreAchieved/${exam.maxScore})",
      description = if (passedNow) {
        "Cleared ${exam.name} with $scoreAchieved ${exam.scoreUnit} (pass mark ${exam.passingScore}). Unlocks: ${exam.unlocksDescription}"
      } else {
        "Scored $scoreAchieved ${exam.scoreUnit} on ${exam.name} (needed ${exam.passingScore}). More prep will raise your odds."
      },
      deltaSummary = if (feeLocal > 0L) "Cash -${country.currency.format(feeLocal)}" else "",
      isMajor = passedNow && exam.category != ExamCategory.UNIVERSITY_ENTRANCE,
    )

    val newNews = mutableListOf<NewsItem>()
    val newPosts = mutableListOf<SocialPost>()
    if (passedNow && (exam.category == ExamCategory.FOREIGN_WORKING_PERMIT || exam.category == ExamCategory.PROFESSIONAL_LICENSE)) {
      val nextNewsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
      val nextPostId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L
      newPosts.add(
        SocialPost(
          id = nextPostId,
          authorCharId = player.id,
          authorName = player.fullName,
          handle = "@${player.fullName.lowercase().replace(" ", "")}",
          year = date.year,
          month = date.month,
          content = "Thrilled to share that I passed ${exam.shortCode} ($scoreAchieved/${exam.maxScore})! Excited for the next chapter.",
          likes = rng.nextInt(35, 180),
          reposts = rng.nextInt(4, 30),
          isPlayerPost = true,
        )
      )
      if (exam.category == ExamCategory.FOREIGN_WORKING_PERMIT) {
        newNews.add(
          NewsItem(
            id = nextNewsId,
            year = date.year,
            month = date.month,
            countryId = country.id,
            category = "Global Mobility",
            headline = "Cross-Border Talent Milestone: ${exam.shortCode} Cohort Qualifies for ${exam.targetCountryId}",
            summary = "${player.fullName} joined successful candidates clearing ${exam.name} for international licensing.",
            impactTag = "MOBILITY",
          )
        )
      }
    }

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      examRecords = updatedRecords,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + newNews).takeLast(SimulationEngine.MAX_RECENT_NEWS),
      socialPosts = (snapshot.socialPosts + newPosts).takeLast(50),
    )

    val feedback = if (passedNow) {
      "Passed ${exam.shortCode} with $scoreAchieved/${exam.maxScore}!"
    } else {
      "Scored $scoreAchieved/${exam.maxScore} on ${exam.shortCode} (needed ${exam.passingScore})."
    }

    return ExamAttemptResult(
      snapshot = updatedSnapshot,
      examRecord = updatedRecord,
      scoreAchieved = scoreAchieved,
      passed = passedNow,
      loggedEvent = event,
      feedbackMessage = feedback,
    )
  }

  /**
   * Evaluates relocation eligibility across all supported destination countries (`IN`, `US`, `UK`, `AU`).
   */
  fun getRelocationEligibilities(
    snapshot: GameSnapshot,
    countryRepository: CountryRepository,
  ): List<RelocationEligibility> =
    countryRepository.getAllCountries()
      .filter { it.id != snapshot.player.countryId }
      .map { target -> canRelocateToCountry(snapshot, target.id) }

  /**
   * Evaluates visa pathways, bilateral diplomacy effects, and local relocation costs for [targetCountryId].
   */
  fun canRelocateToCountry(snapshot: GameSnapshot, targetCountryId: String): RelocationEligibility {
    val player = snapshot.player
    val currentCountry = snapshot.countryConfig
    val age = player.ageAt(snapshot.world.currentDate)
    val passedIds = snapshot.examRecords.filter { it.passed }.map { it.examId }.toSet()

    val diplomacy = snapshot.diplomacyRelations.firstOrNull {
      (it.countryAId == player.countryId && it.countryBId == targetCountryId) ||
        (it.countryBId == player.countryId && it.countryAId == targetCountryId)
    }
    val visaEase = diplomacy?.visaEaseScore ?: 58

    val relocationCostUsd = (3_500.0 * (1.35 - visaEase / 180.0)).coerceIn(1_800.0, 5_500.0)
    val relocationCostLocal = (relocationCostUsd * currentCountry.currency.usdExchangeRate)
      .roundToLong()
      .coerceAtLeast(1_000L)

    val netWorthUsd = player.netWorth().toDouble() / currentCountry.currency.usdExchangeRate.coerceAtLeast(0.5)
    val investorThresholdUsd = if (visaEase >= 70) 250_000.0 else 500_000.0
    val hasUniversity = hasCompletedStage(snapshot, EducationStage.UNIVERSITY)
    val hasStemOrFinanceDegree = hasUniversity && matchesAnyFieldKeyword(
      snapshot,
      listOf("computer", "engineering", "science", "bio", "business", "finance", "economics"),
    )

    val pathway = when {
      targetCountryId == CountryIds.UNITED_STATES && "USMLE_STEP_2" in passedIds ->
        "US Medical Residency / Physician Visa (USMLE)"
      targetCountryId == CountryIds.UNITED_KINGDOM && "PLAB_2" in passedIds ->
        "UK NHS Skilled Worker Medical Visa (PLAB)"
      targetCountryId == CountryIds.AUSTRALIA && "AMC_CLINICAL" in passedIds ->
        "Australia AHPRA Medical Practitioner Visa (AMC)"
      targetCountryId == CountryIds.INDIA && ("NEET_PG" in passedIds || "NEET_UG" in passedIds || "FMGE" in passedIds) ->
        "India Medical Registration Visa"
      "NCLEX_RN" in passedIds && targetCountryId != CountryIds.INDIA ->
        "Skilled Healthcare / RN Visa (NCLEX-RN)"
      targetCountryId == CountryIds.UNITED_STATES && "NY_BAR_FOREIGN" in passedIds ->
        "US Foreign Legal Practice Visa"
      targetCountryId == CountryIds.UNITED_KINGDOM && "SQE_FOREIGN" in passedIds ->
        "UK Solicitor Qualification Visa (SQE)"
      ("CFA_L1" in passedIds || "IELTS_PRO" in passedIds) && hasUniversity ->
        "Skilled Professional Visa (${if ("CFA_L1" in passedIds) "CFA" else "IELTS Pro"})"
      hasStemOrFinanceDegree && visaEase >= 45 ->
        "Skilled Graduate Work Visa (Diplomacy Visa Ease $visaEase)"
      netWorthUsd >= investorThresholdUsd ->
        "High-Net-Worth Investor Visa"
      else -> null
    }

    val reasons = mutableListOf<String>()
    if (!player.isAlive) reasons.add("Character is no longer alive.")
    if (player.countryId == targetCountryId) reasons.add("Already residing in $targetCountryId.")
    if (age < 18) reasons.add("Must be at least 18 years old to relocate internationally.")
    if (pathway == null) {
      reasons.add(
        "Requires a qualifying foreign license (e.g., USMLE/PLAB/AMC/NCLEX/NY Bar/SQE/CFA/IELTS Pro), " +
          "eligible degree (with Visa Ease >= 45), or investor net worth (\$${investorThresholdUsd.toLong() / 1000}K+ USD)."
      )
    }
    if (player.cash < relocationCostLocal) {
      reasons.add("Need ${currentCountry.currency.formatExact(relocationCostLocal)} cash for relocation & visa fees.")
    }

    return RelocationEligibility(
      targetCountryId = targetCountryId,
      isEligible = reasons.isEmpty(),
      visaPathwayLabel = pathway ?: "No Qualifying Visa Pathway",
      reasons = reasons,
      relocationCostLocal = relocationCostLocal,
    )
  }

  /**
   * Relocates the player to [targetCountryId] (and optionally [targetCityId]), converting liquid and debt
   * balances at the FX rate, updating world active country, seeding destination political parties if absent,
   * and logging the migration milestone.
   */
  fun relocateToCountry(
    snapshot: GameSnapshot,
    targetCountryId: String,
    countryRepository: CountryRepository,
    targetCityId: String? = null,
  ): EngineActionResult {
    val eligibility = canRelocateToCountry(snapshot, targetCountryId)
    if (!eligibility.isEligible) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = eligibility.reasons.firstOrNull() ?: "Relocation ineligible.",
        success = false,
      )
    }

    val originCountry = snapshot.countryConfig
    val targetCountry = countryRepository.findCountry(targetCountryId)
    if (targetCountry.id != targetCountryId) {
      return EngineActionResult(snapshot, null, "Target country '$targetCountryId' is not configured.", success = false)
    }
    val targetCity = targetCityId?.let { id ->
      targetCountry.allCities().firstOrNull { it.id == id }
    } ?: targetCountry.regions.first().cities.first()

    val date = snapshot.world.currentDate
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val fxFactor = targetCountry.currency.usdExchangeRate / originCountry.currency.usdExchangeRate.coerceAtLeast(0.01)

    val playerAfterFee = snapshot.player.copy(
      cash = (snapshot.player.cash - eligibility.relocationCostLocal).coerceAtLeast(0L),
    )

    val isCurrentFreelance = snapshot.careerHistory.firstOrNull { it.isCurrent }?.isFreelance == true
    val convertedMonthlyIncome = if (isCurrentFreelance) {
      (playerAfterFee.monthlyIncome * fxFactor).roundToLong().coerceAtLeast(0L)
    } else {
      0L
    }

    val updatedCareerHistory = snapshot.careerHistory.map { career ->
      when {
        !career.isCurrent -> career
        career.isFreelance -> career.copy(annualSalary = (career.annualSalary * fxFactor).roundToLong())
        else -> career.copy(isCurrent = false, endYear = date.year)
      }
    }

    val convertedPlayer = playerAfterFee.copy(
      countryId = targetCountry.id,
      cityId = targetCity.id,
      cash = (playerAfterFee.cash * fxFactor).roundToLong(),
      savings = (playerAfterFee.savings * fxFactor).roundToLong(),
      debt = (playerAfterFee.debt * fxFactor).roundToLong(),
      retirementSavings = (playerAfterFee.retirementSavings * fxFactor).roundToLong(),
      monthlyIncome = convertedMonthlyIncome,
      monthlyExpenses = (playerAfterFee.monthlyExpenses * fxFactor).roundToLong(),
      occupationId = if (isCurrentFreelance) playerAfterFee.occupationId else null,
      occupationTitle = if (isCurrentFreelance) playerAfterFee.occupationTitle else "New Resident",
      employerName = if (isCurrentFreelance) playerAfterFee.employerName else "${targetCity.name} Settlement",
      happiness = (playerAfterFee.happiness + 6).coerceIn(0, 100),
      stress = (playerAfterFee.stress + 5).coerceIn(0, 100),
    )

    val convertedAccounts = snapshot.accounts.map { acc ->
      acc.copy(
        balance = (acc.balance * fxFactor).roundToLong(),
        monthlyContribution = (acc.monthlyContribution * fxFactor).roundToLong(),
      )
    }
    val convertedLoans = snapshot.loans.map { loan ->
      loan.copy(
        principal = (loan.principal * fxFactor).roundToLong(),
        remainingBalance = (loan.remainingBalance * fxFactor).roundToLong(),
        monthlyPayment = (loan.monthlyPayment * fxFactor).roundToLong(),
      )
    }

    var updatedAllCountries = snapshot.allCountriesState
    val existingTargetState = updatedAllCountries.firstOrNull { it.countryId == targetCountry.id }
    val resolvedTargetState = existingTargetState ?: worldEngine.seedCountriesState(
      listOf(targetCountry),
      date.year,
      rng,
    ).first().also { seeded ->
      updatedAllCountries = updatedAllCountries + seeded
    }

    val updatedParties: List<PoliticalParty> = if (snapshot.parties.any { it.countryId == targetCountry.id }) {
      snapshot.parties
    } else {
      snapshot.parties + worldEngine.seedPartiesForCountry(targetCountry, rng)
    }

    val seqNo = snapshot.world.nextSequenceNo
    val nextNewsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val nextPostId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L

    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.LIFE_MILESTONE,
      title = "Immigrated to ${targetCountry.name} (${targetCity.name})",
      description = "Relocated from ${originCountry.name} via ${eligibility.visaPathwayLabel}. Funds converted to ${targetCountry.currency.code}.",
      deltaSummary = "Balance ${targetCountry.currency.format(convertedPlayer.cash)}",
      isMajor = true,
    )

    val post = SocialPost(
      id = nextPostId,
      authorCharId = convertedPlayer.id,
      authorName = convertedPlayer.fullName,
      handle = "@${convertedPlayer.fullName.lowercase().replace(" ", "")}",
      year = date.year,
      month = date.month,
      content = "New home, new chapter! Just touched down in ${targetCity.name}, ${targetCountry.name} via ${eligibility.visaPathwayLabel}.",
      likes = rng.nextInt(45, 220),
      reposts = rng.nextInt(5, 25),
      isPlayerPost = true,
    )

    val news = NewsItem(
      id = nextNewsId,
      year = date.year,
      month = date.month,
      countryId = targetCountry.id,
      category = "Global Mobility",
      headline = "${targetCountry.name} Welcomes Skilled Professionals to ${targetCity.name}",
      summary = "${convertedPlayer.fullName} relocated under ${eligibility.visaPathwayLabel} amid evolving bilateral mobility.",
      impactTag = "IMMIGRATION",
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(
        activeCountryId = targetCountry.id,
        rngState = rng.snapshot(),
        nextSequenceNo = seqNo + 1L,
      ),
      player = convertedPlayer,
      countryConfig = targetCountry,
      countryState = resolvedTargetState,
      allCountriesState = updatedAllCountries,
      parties = updatedParties,
      careerHistory = updatedCareerHistory,
      accounts = convertedAccounts,
      loans = convertedLoans,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + news).takeLast(SimulationEngine.MAX_RECENT_NEWS),
      socialPosts = (snapshot.socialPosts + post).takeLast(50),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Relocated to ${targetCity.name}, ${targetCountry.name} via ${eligibility.visaPathwayLabel}.",
      success = true,
    )
  }

  private fun validateExamEligibility(snapshot: GameSnapshot, exam: ExamDefinition): String? {
    val player = snapshot.player
    val age = player.ageAt(snapshot.world.currentDate)
    if (!player.isAlive) return "${player.fullName} is no longer alive."
    if (age < exam.minAge) return "${exam.shortCode} requires minimum age ${exam.minAge}."
    if (exam.originCountryId != null && exam.originCountryId != player.countryId) {
      return "${exam.shortCode} is administered domestically in ${exam.originCountryId}."
    }
    if (!hasCompletedStage(snapshot, exam.minEducation)) {
      return "${exam.shortCode} requires ${exam.minEducation.label}."
    }
    if (exam.requiredFieldKeywords.isNotEmpty() && !matchesAnyFieldKeyword(snapshot, exam.requiredFieldKeywords)) {
      return "${exam.shortCode} requires prior study in ${exam.requiredFieldKeywords.take(3).joinToString(" / ")}."
    }
    val passedIds = snapshot.examRecords.filter { it.passed }.map { it.examId }.toSet()
    val missingPrereqs = exam.prerequisiteExamIds.filterNot { it in passedIds }
    if (missingPrereqs.isNotEmpty()) {
      return "${exam.shortCode} requires passing ${missingPrereqs.joinToString(", ")} first."
    }
    return null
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

  private fun matchesAnyFieldKeyword(snapshot: GameSnapshot, keywords: List<String>): Boolean {
    val completedFields = snapshot.educationHistory
      .filter { it.completed && it.stage.rank >= EducationStage.VOCATIONAL.rank }
      .map { it.fieldOfStudy.lowercase() }
    val candidateStrings = (completedFields + listOf(snapshot.player.educationDescription.lowercase()))
      .filter { it.isNotBlank() }

    return candidateStrings.any { field ->
      keywords.any { kw ->
        val token = kw.lowercase()
        field.contains(token) ||
          (token in MEDICAL_SYNONYMS && MEDICAL_SYNONYMS.any { field.contains(it) }) ||
          (token in LAW_SYNONYMS && LAW_SYNONYMS.any { field.contains(it) }) ||
          (token in HEALTH_SYNONYMS && HEALTH_SYNONYMS.any { field.contains(it) })
      }
    }
  }

  private fun resolveEntranceExamId(blueprint: ProgramBlueprint, countryId: String): String? {
    val candidates = blueprint.entranceExamByCountry[countryId].orEmpty()
    for (examId in candidates) {
      val def = examCatalog.findExam(examId)
      if (def != null && def.minEducation.rank < blueprint.stage.rank) {
        return def.id
      }
    }
    return null
  }

  private fun localizeAnnualTuition(blueprint: ProgramBlueprint, country: CountryConfig): Long {
    val countryAffordabilityFactor = when (country.id) {
      CountryIds.INDIA -> 0.35
      CountryIds.UNITED_KINGDOM -> 0.65
      CountryIds.AUSTRALIA -> 0.72
      else -> 0.95
    }
    val raw = blueprint.baseAnnualTuitionUsd * country.currency.usdExchangeRate * countryAffordabilityFactor
    return ((raw / 100.0).roundToLong() * 100L).coerceAtLeast(500L)
  }

  private fun calculateScholarshipPct(
    player: Character,
    history: List<EducationRecord>,
    targetStage: EducationStage,
  ): Int {
    val bestGpa = history.filter { it.completed }.maxOfOrNull { it.gpa } ?: 3.0
    val gpaBonus = when {
      bestGpa >= 3.85 -> 35
      bestGpa >= 3.55 -> 22
      bestGpa >= 3.25 -> 12
      else -> 0
    }
    val intelBonus = when {
      player.traits.intelligence >= 85 -> 25
      player.traits.intelligence >= 70 -> 15
      player.traits.intelligence >= 58 -> 8
      else -> 0
    }
    val needBonus = when (player.backgroundTier) {
      BackgroundTier.IMPOVERISHED -> 35
      BackgroundTier.WORKING_CLASS -> 20
      BackgroundTier.MIDDLE_CLASS -> 5
      else -> 0
    }
    val researchBonus = if (targetStage == EducationStage.DOCTORATE) 30 else 0
    val total = gpaBonus + intelBonus + needBonus + researchBonus
    return if (bestGpa >= 3.9 && player.traits.intelligence >= 88 && player.backgroundTier == BackgroundTier.IMPOVERISHED) {
      100
    } else {
      total.coerceIn(0, 95)
    }
  }

  private fun computeHigherEdGpa(player: Character, rng: DeterministicRng): Double {
    val merit = (player.traits.intelligence * 0.58 + player.traits.discipline * 0.42) / 100.0
    val stressDrag = if (player.stress >= 75) 0.18 else 0.0
    val raw = (2.0 + merit * 1.75 - stressDrag + rng.nextDouble() * 0.30).coerceIn(1.8, 4.0)
    return (raw * 100.0).roundToLong() / 100.0
  }

  private fun defaultDurationForStage(stage: EducationStage): Int =
    when (stage) {
      EducationStage.VOCATIONAL -> 2
      EducationStage.UNIVERSITY -> 4
      EducationStage.POSTGRADUATE -> 2
      EducationStage.DOCTORATE -> 3
      else -> 1
    }

  private fun computeMonthlyLoanPayment(principal: Long, annualRatePct: Double, termMonths: Int): Long {
    val r = annualRatePct / 100.0 / 12.0
    if (r <= 0.0) return (principal / termMonths.coerceAtLeast(1)).coerceAtLeast(1L)
    val denom = 1.0 - (1.0 + r).pow(-termMonths.toDouble())
    return ((principal * r) / denom).roundToLong().coerceAtLeast(1L)
  }

  private fun formatTwoDecimals(value: Double): String {
    val hundredths = (value * 100.0).roundToLong()
    val whole = hundredths / 100L
    val frac = (hundredths % 100L).toString().padStart(2, '0')
    return "$whole.$frac"
  }

  companion object {
    private val MEDICAL_SYNONYMS = setOf("med", "medicine", "medical", "clinical", "mbbs", "md", "surgery", "doctor", "physician")
    private val LAW_SYNONYMS = setOf("law", "legal", "llb", "jd", "jurisprudence")
    private val HEALTH_SYNONYMS = setOf("nursing", "nurse", "health", "bio", "biological", "med", "medicine")
  }
}
