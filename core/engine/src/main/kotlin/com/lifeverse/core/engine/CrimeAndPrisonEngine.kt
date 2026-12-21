package com.lifeverse.core.engine

import com.lifeverse.core.model.CourtStage
import com.lifeverse.core.model.CrimeActionDefinition
import com.lifeverse.core.model.CrimeCategory
import com.lifeverse.core.model.CriminalProfile
import com.lifeverse.core.model.CriminalRecordEntry
import com.lifeverse.core.model.DefenseCounselTier
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.InmateRecord
import com.lifeverse.core.model.LegalCaseState
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PrisonJobType
import com.lifeverse.core.model.PrisonProgramType
import com.lifeverse.core.model.PrisonSecurityLevel
import com.lifeverse.core.model.PrisonState
import com.lifeverse.core.model.RelationshipType
import kotlin.math.roundToLong

/**
 * Fictional choice-based crime progression, police investigation, courtroom trial,
 * interactive prison simulation, rehabilitation, and criminal record system.
 */
class CrimeAndPrisonEngine {

  val crimeCatalog: List<CrimeActionDefinition> = listOf(
    CrimeActionDefinition(
      id = "crime_petty_pickpocket",
      category = CrimeCategory.PETTY_OFFENSE,
      title = "Neighborhood Hustle",
      subtitle = "Fictional street-level con and petty theft",
      minCriminalRank = 0,
      baseUsdPayout = 850L,
      heatDelta = 10,
      evidenceDelta = 8,
      notorietyGain = 4,
      karmaPenalty = -5,
      sentenceYearsMin = 1,
      sentenceYearsMax = 2,
    ),
    CrimeActionDefinition(
      id = "crime_theft_heist",
      category = CrimeCategory.THEFT_HEIST,
      title = "Luxury Boutique Heist",
      subtitle = "Plan a high-stakes fictional heist crew operation",
      minCriminalRank = 1,
      baseUsdPayout = 14_000L,
      heatDelta = 20,
      evidenceDelta = 16,
      notorietyGain = 10,
      karmaPenalty = -10,
      sentenceYearsMin = 2,
      sentenceYearsMax = 5,
    ),
    CrimeActionDefinition(
      id = "crime_fraud_shell",
      category = CrimeCategory.FINANCIAL_FRAUD,
      title = "Shell Ledger Scheme",
      subtitle = "Fictional white-collar invoice & offshore paper trail",
      minCriminalRank = 1,
      baseUsdPayout = 28_000L,
      heatDelta = 18,
      evidenceDelta = 20,
      notorietyGain = 9,
      karmaPenalty = -11,
      sentenceYearsMin = 3,
      sentenceYearsMax = 7,
    ),
    CrimeActionDefinition(
      id = "crime_cyber_breach",
      category = CrimeCategory.CYBERCRIME,
      title = "Syndicate Cyber Intrusion",
      subtitle = "High-level fictional corporate ransom storyline",
      minCriminalRank = 2,
      baseUsdPayout = 46_000L,
      heatDelta = 24,
      evidenceDelta = 22,
      notorietyGain = 12,
      karmaPenalty = -12,
      sentenceYearsMin = 4,
      sentenceYearsMax = 9,
    ),
    CrimeActionDefinition(
      id = "crime_corruption_kickback",
      category = CrimeCategory.CORRUPTION,
      title = "Municipal Contract Kickback",
      subtitle = "Brokering backroom zoning and procurement favors",
      minCriminalRank = 1,
      baseUsdPayout = 35_000L,
      heatDelta = 22,
      evidenceDelta = 19,
      notorietyGain = 11,
      karmaPenalty = -12,
      sentenceYearsMin = 3,
      sentenceYearsMax = 8,
    ),
    CrimeActionDefinition(
      id = "crime_organized_racket",
      category = CrimeCategory.ORGANIZED_CRIME,
      title = "Syndicate Turf Operation",
      subtitle = "Coordinate underground crew territory & protection rackets",
      minCriminalRank = 2,
      baseUsdPayout = 65_000L,
      heatDelta = 28,
      evidenceDelta = 24,
      notorietyGain = 15,
      karmaPenalty = -15,
      sentenceYearsMin = 5,
      sentenceYearsMax = 12,
    ),
    CrimeActionDefinition(
      id = "crime_smuggling_port",
      category = CrimeCategory.SMUGGLING,
      title = "Harbor Contraband Diversion",
      subtitle = "Cross-border fictional smuggling route logistics",
      minCriminalRank = 3,
      baseUsdPayout = 95_000L,
      heatDelta = 32,
      evidenceDelta = 28,
      notorietyGain = 18,
      karmaPenalty = -16,
      sentenceYearsMin = 6,
      sentenceYearsMax = 14,
    ),
  )

  fun availableCrimes(snapshot: GameSnapshot): List<CrimeActionDefinition> {
    val age = snapshot.player.ageAt(snapshot.world.currentDate)
    if (!snapshot.player.isAlive || age < 16 || snapshot.prisonState.isIncarcerated) return emptyList()
    return crimeCatalog
  }

  fun joinSyndicate(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Cannot join a syndicate right now.", success = false)
    }
    if (player.ageAt(snapshot.world.currentDate) < 18) {
      return EngineActionResult(snapshot, null, "Must be 18+ to join a criminal organization.", success = false)
    }
    val cp = snapshot.criminalProfile
    if (cp.syndicateName != null) {
      return EngineActionResult(snapshot, null, "Already affiliated with ${cp.syndicateName}.", success = false)
    }

    val syndicate = when (snapshot.countryConfig.id) {
      "IN" -> "D-Square Syndicate"
      "US" -> "Vanguard Cartel"
      "UK" -> "Thames Firm"
      else -> "Southern Cross Ring"
    }
    val date = snapshot.world.currentDate
    val nextRank = maxOf(cp.criminalRank, 2)
    val updatedCp = cp.copy(
      syndicateName = syndicate,
      syndicateLoyalty = 45,
      criminalRank = nextRank,
      notoriety = (cp.notoriety + 12).coerceIn(0, 100),
      investigationHeat = (cp.investigationHeat + 15).coerceIn(0, 100),
    )
    val updatedPlayer = player.copy(
      karma = (player.karma - 10).coerceIn(0, 100),
      reputation = (player.reputation - 5).coerceIn(0, 100),
    )
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CRIME,
      title = "Joined $syndicate",
      description = "Entered the underworld as a ${updatedCp.rankTitle} with $syndicate.",
      deltaSummary = "Notoriety +12, Rank: ${updatedCp.rankTitle}",
      isMajor = true,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        criminalProfile = updatedCp,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Inducted into $syndicate (${updatedCp.rankTitle}).",
      success = true,
    )
  }

  fun commitCrime(snapshot: GameSnapshot, crimeId: String): EngineActionResult {
    val player = snapshot.player
    val age = player.ageAt(snapshot.world.currentDate)
    if (!player.isAlive || snapshot.prisonState.isIncarcerated || age < 16) {
      return EngineActionResult(snapshot, null, "Cannot initiate operations right now.", success = false)
    }
    val cp = snapshot.criminalProfile
    if (cp.activeCase != null && cp.activeCase!!.stage in setOf(CourtStage.INDICTED, CourtStage.TRIAL)) {
      return EngineActionResult(snapshot, null, "Resolve your active criminal court case first.", success = false)
    }
    val def = crimeCatalog.firstOrNull { it.id == crimeId }
      ?: return EngineActionResult(snapshot, null, "Crime scenario not found.", success = false)
    if (cp.criminalRank < def.minCriminalRank) {
      return EngineActionResult(snapshot, null, "Requires Criminal Rank ${def.minCriminalRank}+ (currently ${cp.criminalRank}).", success = false)
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val city = country.findCity(player.cityId)
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)

    // Success scales with intelligence, riskTolerance, rank & city crime environment vs law enforcement heat
    val lawFactor = ((1.0 - city.crimeIndex).coerceIn(0.15, 0.90)) * 0.25
    val skillBonus = (player.traits.intelligence + player.traits.riskTolerance) / 360.0 + cp.criminalRank * 0.05
    val heatPenalty = cp.investigationHeat / 240.0
    val successChance = (0.62 + skillBonus - lawFactor - heatPenalty + (city.crimeIndex - 0.5) * 0.15).coerceIn(0.22, 0.88)

    val succeeded = rng.chance(successChance)
    val seqNo = snapshot.world.nextSequenceNo

    if (succeeded) {
      val syndicateMult = if (cp.syndicateName != null) 1.35 else 1.0
      val payout = (def.baseUsdPayout * exchange * syndicateMult * (0.85 + rng.nextInt(0, 35) / 100.0)).roundToLong()
      val nextTotal = cp.totalCrimesCommitted + 1
      val nextRank = when {
        cp.criminalRank < 1 && nextTotal >= 1 -> 1
        cp.criminalRank < 2 && nextTotal >= 3 -> 2
        cp.criminalRank < 3 && nextTotal >= 6 && cp.notoriety >= 35 -> 3
        cp.criminalRank < 4 && nextTotal >= 10 && cp.syndicateName != null -> 4
        cp.criminalRank < 5 && nextTotal >= 16 && cp.notoriety >= 75 -> 5
        else -> cp.criminalRank
      }
      val nextHeat = (cp.investigationHeat + def.heatDelta).coerceIn(0, 100)
      val nextEvidence = (cp.evidenceStrength + def.evidenceDelta).coerceIn(0, 100)
      val nextCp = cp.copy(
        criminalRank = nextRank,
        syndicateLoyalty = if (cp.syndicateName != null) (cp.syndicateLoyalty + 4).coerceIn(0, 100) else cp.syndicateLoyalty,
        notoriety = (cp.notoriety + def.notorietyGain).coerceIn(0, 100),
        investigationHeat = nextHeat,
        evidenceStrength = nextEvidence,
        totalCrimesCommitted = nextTotal,
        totalIllicitEarnings = cp.totalIllicitEarnings + payout,
      )
      val nextPlayer = player.copy(
        cash = player.cash + payout,
        karma = (player.karma + def.karmaPenalty).coerceIn(0, 100),
        stress = (player.stress + 6).coerceIn(0, 100),
      )
      val rankNote = if (nextRank > cp.criminalRank) " Promoted to ${nextCp.rankTitle}!" else ""
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.CRIME,
        title = "${def.title} Executed",
        description = "Pulled off '${def.title}' netting ${country.currency.format(payout)}. Heat is now $nextHeat%.$rankNote",
        deltaSummary = "Cash +${country.currency.format(payout)}, Heat $nextHeat%",
      )
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = nextPlayer,
          criminalProfile = nextCp,
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        loggedEvent = event,
        feedbackMessage = "${def.title} succeeded (+${country.currency.format(payout)})!$rankNote",
        success = true,
      )
    }

    // Busted! Police arrest & open LegalCaseState
    val evidence = (cp.evidenceStrength + def.evidenceDelta + rng.nextInt(18, 32)).coerceIn(30, 98)
    val bailLocal = (def.baseUsdPayout * 0.45 * exchange).roundToLong().coerceAtLeast((500.0 * exchange).roundToLong())
    val caseId = (cp.criminalRecords.maxOfOrNull { it.id } ?: 0L) + 1L
    val newCase = LegalCaseState(
      caseId = caseId,
      offenseTitle = def.title,
      category = def.category,
      stage = CourtStage.INDICTED,
      chargeYear = date.year,
      evidenceStrength = evidence,
      defenseTier = DefenseCounselTier.PUBLIC_DEFENDER,
      bailAmount = bailLocal,
      isOutOnBail = false,
      summary = "Arrested in ${city.name} for '${def.title}'. Police dossier holds $evidence% evidence.",
    )
    val nextCp = cp.copy(
      investigationHeat = 100,
      evidenceStrength = evidence,
      notoriety = (cp.notoriety + 8).coerceIn(0, 100),
      activeCase = newCase,
    )
    val nextPlayer = player.copy(
      karma = (player.karma + def.karmaPenalty).coerceIn(0, 100),
      reputation = (player.reputation - 10).coerceIn(0, 100),
      stress = (player.stress + 18).coerceIn(0, 100),
      happiness = (player.happiness - 10).coerceIn(0, 100),
    )
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CRIME,
      title = "Arrested: ${def.title}",
      description = "Law enforcement intercepted your operation in ${city.name}! Choose legal counsel and prepare for trial.",
      deltaSummary = "Arrested • Evidence $evidence%",
      isMajor = true,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = nextPlayer,
        criminalProfile = nextCp,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Arrested for ${def.title}! Open Crime & Prison to retain defense counsel and go to trial.",
      success = true,
    )
  }

  fun hireDefenseAndBail(
    snapshot: GameSnapshot,
    counselTier: DefenseCounselTier,
    postBail: Boolean,
  ): EngineActionResult {
    val activeCase = snapshot.criminalProfile.activeCase
      ?: return EngineActionResult(snapshot, null, "No active criminal case.", success = false)
    val country = snapshot.countryConfig
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val feeLocal = if (counselTier == activeCase.defenseTier) 0L else (counselTier.feeUsd * exchange).roundToLong()
    val bailNeed = if (postBail && !activeCase.isOutOnBail) activeCase.bailAmount else 0L
    val totalCost = feeLocal + bailNeed
    if (snapshot.player.cash < totalCost) {
      return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(totalCost)} for defense & bail.", success = false)
    }
    val nextCase = activeCase.copy(
      defenseTier = counselTier,
      isOutOnBail = activeCase.isOutOnBail || postBail,
      stage = CourtStage.TRIAL,
    )
    val updatedCp = snapshot.criminalProfile.copy(activeCase = nextCase)
    val updatedPlayer = snapshot.player.copy(cash = snapshot.player.cash - totalCost)
    return EngineActionResult(
      snapshot = snapshot.copy(player = updatedPlayer, criminalProfile = updatedCp),
      loggedEvent = null,
      feedbackMessage = "Retained ${counselTier.label}${if (postBail) " & posted bail" else ""}. Ready for trial verdict.",
      success = true,
    )
  }

  fun resolveTrial(snapshot: GameSnapshot, pleadGuilty: Boolean): EngineActionResult {
    val cp = snapshot.criminalProfile
    val activeCase = cp.activeCase
      ?: return EngineActionResult(snapshot, null, "No pending court trial.", success = false)

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val def = crimeCatalog.firstOrNull { it.category == activeCase.category }

    val defenseBonus = activeCase.defenseTier.winBonusPct
    val fameLeverage = (snapshot.fameProfile.fameScore * 0.15).toInt()
    val acquittalChance = if (pleadGuilty) {
      0.0
    } else {
      ((100 - activeCase.evidenceStrength + defenseBonus + fameLeverage) / 115.0).coerceIn(0.08, 0.85)
    }

    val seqNo = snapshot.world.nextSequenceNo
    val acquitted = !pleadGuilty && rng.chance(acquittalChance)

    if (acquitted) {
      val record = CriminalRecordEntry(
        id = activeCase.caseId,
        year = date.year,
        category = activeCase.category,
        offenseTitle = activeCase.offenseTitle,
        outcome = "Acquitted at Trial",
        sentenceYears = 0,
        fineAmount = 0L,
        isExpunged = true,
      )
      val nextCp = cp.copy(
        activeCase = null,
        investigationHeat = 20,
        evidenceStrength = 0,
        criminalRecords = cp.criminalRecords + record,
      )
      val nextPlayer = snapshot.player.copy(
        happiness = (snapshot.player.happiness + 12).coerceIn(0, 100),
        stress = (snapshot.player.stress - 15).coerceIn(0, 100),
      )
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.CRIME,
        title = "Acquitted: ${activeCase.offenseTitle}",
        description = "${activeCase.defenseTier.label} dismantled the prosecution's case. You walked free!",
        deltaSummary = "Charges Dropped",
        isMajor = true,
      )
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = nextPlayer,
          criminalProfile = nextCp,
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        loggedEvent = event,
        feedbackMessage = "Not guilty! Acquitted of ${activeCase.offenseTitle}.",
        success = true,
      )
    }

    // Guilty verdict (or plea bargain -> lighter probation or reduced sentence!)
    val minYears = def?.sentenceYearsMin ?: 2
    val maxYears = def?.sentenceYearsMax ?: 5
    val rawYears = rng.nextInt(minYears, maxYears + 1)
    val pleaDiscount = if (pleadGuilty) 0.55 else 1.0
    val defenseDiscount = if (activeCase.defenseTier == DefenseCounselTier.ELITE_LITIGATOR) 0.75 else 1.0
    val sentenceYears = (rawYears * pleaDiscount * defenseDiscount).toInt().coerceAtLeast(1)

    // First petty offense or strong plea on minor crimes -> Probation + Fine instead of Prison!
    val getsProbation = activeCase.category == CrimeCategory.PETTY_OFFENSE ||
      (pleadGuilty && activeCase.defenseTier != DefenseCounselTier.PUBLIC_DEFENDER && sentenceYears <= 1 && cp.criminalRecords.isEmpty())

    val fineLocal = ((def?.baseUsdPayout ?: 3_000L) * 0.40 * exchange).roundToLong().coerceAtLeast(250L)

    if (getsProbation) {
      val probationCase = activeCase.copy(
        stage = CourtStage.PROBATION,
        pendingFine = 0L,
        probationYearsRemaining = 2,
        summary = "Serving 2 years supervised probation with fine of ${country.currency.format(fineLocal)}.",
      )
      val record = CriminalRecordEntry(
        id = activeCase.caseId,
        year = date.year,
        category = activeCase.category,
        offenseTitle = activeCase.offenseTitle,
        outcome = "Probation (2 yrs) & Fine",
        sentenceYears = 0,
        fineAmount = fineLocal,
      )
      val nextCp = cp.copy(
        activeCase = probationCase,
        investigationHeat = 25,
        evidenceStrength = 0,
        criminalRecords = cp.criminalRecords + record,
      )
      val nextPlayer = snapshot.player.copy(
        cash = (snapshot.player.cash - fineLocal).coerceAtLeast(0L),
        reputation = (snapshot.player.reputation - 8).coerceIn(0, 100),
      )
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.CRIME,
        title = "Sentenced to Probation",
        description = "Court ordered 2 years probation and a ${country.currency.format(fineLocal)} fine for ${activeCase.offenseTitle}.",
        isMajor = true,
      )
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = nextPlayer,
          criminalProfile = nextCp,
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        loggedEvent = event,
        feedbackMessage = "Avoided prison: sentenced to 2 years probation.",
        success = true,
      )
    }

    // Sentenced to Prison!
    val security = when {
      sentenceYears >= 7 || activeCase.category in setOf(CrimeCategory.ORGANIZED_CRIME, CrimeCategory.SMUGGLING) -> PrisonSecurityLevel.MAXIMUM
      sentenceYears >= 3 -> PrisonSecurityLevel.MEDIUM
      else -> PrisonSecurityLevel.MINIMUM
    }
    val facility = when (country.id) {
      "IN" -> "${country.findCity(snapshot.player.cityId).name} Central Correctional Facility"
      "UK" -> "HMP ${country.findCity(snapshot.player.cityId).name}"
      "AU" -> "${country.findCity(snapshot.player.cityId).name} Correctional Centre"
      else -> "${country.findCity(snapshot.player.cityId).name} State Penitentiary"
    }
    val inmates = generateCellmates(rng, security)
    val prisonState = PrisonState(
      isIncarcerated = true,
      facilityName = facility,
      securityLevel = security,
      totalSentenceYears = sentenceYears,
      yearsServed = 0,
      yearsRemaining = sentenceYears,
      prisonReputation = (40 + cp.notoriety / 3).coerceIn(25, 85),
      guardStanding = 55,
      conductScore = 65,
      inmates = inmates,
      appealCooldownYears = 1,
      paroleEligibleYear = date.year + maxOf(1, sentenceYears / 2),
      lastIncidentSummary = "Admitted to $facility (${security.label}) for $sentenceYears years.",
    )
    val record = CriminalRecordEntry(
      id = activeCase.caseId,
      year = date.year,
      category = activeCase.category,
      offenseTitle = activeCase.offenseTitle,
      outcome = "Convicted • $sentenceYears yr Prison",
      sentenceYears = sentenceYears,
      fineAmount = fineLocal,
    )
    val nextCp = cp.copy(
      activeCase = null,
      investigationHeat = 10,
      evidenceStrength = 0,
      criminalRecords = cp.criminalRecords + record,
    )
    // Incarceration terminates active job & political office & hits reputation / fame
    val closedCareer = snapshot.careerHistory.map {
      if (it.isCurrent) it.copy(isCurrent = false, endYear = date.year) else it
    }
    val updatedPlayer = snapshot.player.copy(
      occupationId = null,
      occupationTitle = "Incarcerated",
      employerName = facility,
      monthlyIncome = 0L,
      cash = (snapshot.player.cash - fineLocal).coerceAtLeast(0L),
      reputation = (snapshot.player.reputation - 18).coerceIn(0, 100),
      happiness = (snapshot.player.happiness - 20).coerceIn(0, 100),
      stress = (snapshot.player.stress + 15).coerceIn(0, 100),
    )
    val updatedPolitics = if (snapshot.politicalProfile.currentOfficeId != null) {
      snapshot.politicalProfile.copy(
        currentOfficeId = null,
        currentOfficeTitle = null,
        publicTrust = (snapshot.politicalProfile.publicTrust - 25).coerceIn(0, 100),
      )
    } else {
      snapshot.politicalProfile
    }
    val updatedFame = snapshot.fameProfile.copy(
      controversyHeat = (snapshot.fameProfile.controversyHeat + 30).coerceIn(0, 100),
      publicApproval = (snapshot.fameProfile.publicApproval - 18).coerceIn(0, 100),
    )

    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.PRISON,
      title = "Sentenced to $sentenceYears Years in Prison",
      description = "Convicted of ${activeCase.offenseTitle} and transferred to $facility (${security.label}).",
      deltaSummary = "Sentence: $sentenceYears yrs",
      isMajor = true,
      isNews = snapshot.fameProfile.fameScore >= 25 || snapshot.politicalProfile.isActiveInPolitics,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        politicalProfile = updatedPolitics,
        fameProfile = updatedFame,
        criminalProfile = nextCp,
        prisonState = prisonState,
        careerHistory = closedCareer,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Sentenced to $sentenceYears years at $facility.",
      success = true,
    )
  }

  fun assignPrisonJob(snapshot: GameSnapshot, job: PrisonJobType): EngineActionResult {
    val ps = snapshot.prisonState
    if (!ps.isIncarcerated) return EngineActionResult(snapshot, null, "Not currently incarcerated.", success = false)
    val exchange = snapshot.countryConfig.currency.usdExchangeRate.coerceAtLeast(0.5)
    val pay = (job.annualUsdPay * exchange).roundToLong()
    val updatedPs = ps.copy(
      activeJob = job,
      conductScore = (ps.conductScore + 3).coerceIn(0, 100),
      guardStanding = (ps.guardStanding + 4).coerceIn(0, 100),
      lastIncidentSummary = "Assigned to ${job.label}.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        player = snapshot.player.copy(cash = snapshot.player.cash + (pay / 4L)),
        prisonState = updatedPs,
      ),
      loggedEvent = null,
      feedbackMessage = "Started prison job: ${job.label} (${snapshot.countryConfig.currency.format(pay)}/yr).",
      success = true,
    )
  }

  fun completePrisonProgram(snapshot: GameSnapshot, program: PrisonProgramType): EngineActionResult {
    val ps = snapshot.prisonState
    if (!ps.isIncarcerated) return EngineActionResult(snapshot, null, "Not currently incarcerated.", success = false)
    if (program in ps.completedPrograms) {
      return EngineActionResult(snapshot, null, "Already completed ${program.label}.", success = false)
    }

    val p = snapshot.player
    val updatedPlayer = when (program) {
      PrisonProgramType.COLLEGE_DEGREE -> p.copy(traits = p.traits.copy(intelligence = (p.traits.intelligence + 4).coerceIn(0, 100), discipline = (p.traits.discipline + 3).coerceIn(0, 100)))
      PrisonProgramType.VOCATIONAL_CERT -> p.copy(traits = p.traits.copy(discipline = (p.traits.discipline + 4).coerceIn(0, 100)))
      PrisonProgramType.ANGER_MANAGEMENT -> p.copy(stress = (p.stress - 10).coerceIn(0, 100), traits = p.traits.copy(patience = (p.traits.patience + 5).coerceIn(0, 100)))
      PrisonProgramType.CIVIC_REHAB -> p.copy(karma = (p.karma + 10).coerceIn(0, 100), traits = p.traits.copy(empathy = (p.traits.empathy + 4).coerceIn(0, 100)))
    }
    val updatedPs = ps.copy(
      completedPrograms = ps.completedPrograms + program,
      conductScore = (ps.conductScore + 8).coerceIn(0, 100),
      guardStanding = (ps.guardStanding + 6).coerceIn(0, 100),
      lastIncidentSummary = "Completed ${program.label}.",
    )
    val updatedCp = snapshot.criminalProfile.copy(
      rehabilitationScore = (snapshot.criminalProfile.rehabilitationScore + 18).coerceIn(0, 100),
    )
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.PRISON,
      title = "Rehab Completed: ${program.label}",
      description = "${program.description} Boosted conduct & parole standing.",
      deltaSummary = "Conduct +8%, Rehab +18%",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        criminalProfile = updatedCp,
        prisonState = updatedPs,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Completed ${program.label}!",
      success = true,
    )
  }

  fun interactWithInmate(snapshot: GameSnapshot, inmateId: Long, befriend: Boolean): EngineActionResult {
    val ps = snapshot.prisonState
    if (!ps.isIncarcerated) return EngineActionResult(snapshot, null, "Not incarcerated.", success = false)
    val idx = ps.inmates.indexOfFirst { it.id == inmateId }
    if (idx < 0) return EngineActionResult(snapshot, null, "Inmate not found.", success = false)

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val inmate = ps.inmates[idx]
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo

    val (updatedInmate, nextPs, nextPlayer, msg) = if (befriend) {
      val nextM = inmate.copy(
        closeness = (inmate.closeness + rng.nextInt(10, 18)).coerceIn(0, 100),
        respect = (inmate.respect + 8).coerceIn(0, 100),
        isAlly = true,
        isRival = false,
      )
      Quad4(
        nextM,
        ps.copy(
          prisonReputation = (ps.prisonReputation + 5).coerceIn(0, 100),
          lastIncidentSummary = "Built yard alliance with ${inmate.name}.",
        ),
        snapshot.player.copy(happiness = (snapshot.player.happiness + 4).coerceIn(0, 100), stress = (snapshot.player.stress - 3).coerceIn(0, 100)),
        "Befriended ${inmate.name} inside ${ps.facilityName}.",
      )
    } else {
      val won = rng.chance(0.45 + snapshot.player.health / 250.0 + ps.prisonReputation / 250.0)
      val nextM = inmate.copy(
        respect = (inmate.respect + if (won) 18 else -5).coerceIn(0, 100),
        isRival = true,
        isAlly = false,
      )
      Quad4(
        nextM,
        ps.copy(
          prisonReputation = (ps.prisonReputation + if (won) 10 else -6).coerceIn(0, 100),
          conductScore = (ps.conductScore - 10).coerceIn(0, 100),
          guardStanding = (ps.guardStanding - 8).coerceIn(0, 100),
          lastIncidentSummary = if (won) "Stood your ground against ${inmate.name}." else "Scuffle with ${inmate.name} drew guard reprimand.",
        ),
        snapshot.player.copy(
          health = (snapshot.player.health - if (won) 3 else 11).coerceIn(0, 100),
          stress = (snapshot.player.stress + 6).coerceIn(0, 100),
        ),
        if (won) "Gained yard respect standing up to ${inmate.name}, though conduct dipped (-10)." else "Injured in scuffle with ${inmate.name} (-11 Health, Conduct -10).",
      )
    }

    val updatedList = ps.inmates.toMutableList().apply { set(idx, updatedInmate) }
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.PRISON,
      title = if (befriend) "Prison Bond: ${inmate.name}" else "Yard Confrontation",
      description = msg,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = nextPlayer,
        prisonState = nextPs.copy(inmates = updatedList),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = msg,
      success = true,
    )
  }

  fun requestPrisonFamilyVisit(snapshot: GameSnapshot): EngineActionResult {
    val ps = snapshot.prisonState
    if (!ps.isIncarcerated) return EngineActionResult(snapshot, null, "Not incarcerated.", success = false)
    val family = snapshot.relationships.filter { it.targetAlive && it.relationType in setOf(RelationshipType.SPOUSE, RelationshipType.PARTNER, RelationshipType.PARENT, RelationshipType.CHILD, RelationshipType.SIBLING) }
    if (family.isEmpty()) return EngineActionResult(snapshot, null, "No living family available for visitation.", success = false)

    val updatedRels = snapshot.relationships.map { rel ->
      if (rel.targetAlive && rel.relationType in setOf(RelationshipType.SPOUSE, RelationshipType.PARTNER, RelationshipType.PARENT, RelationshipType.CHILD, RelationshipType.SIBLING)) {
        rel.copy(closeness = (rel.closeness + 8).coerceIn(0, 100), trust = (rel.trust + 4).coerceIn(0, 100))
      } else {
        rel
      }
    }
    val updatedPlayer = snapshot.player.copy(
      happiness = (snapshot.player.happiness + 8).coerceIn(0, 100),
      stress = (snapshot.player.stress - 6).coerceIn(0, 100),
    )
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.RELATIONSHIP,
      title = "Prison Family Visitation",
      description = "Reconnected with loved ones in the visiting hall, preserving vital family bonds.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        relationships = updatedRels,
        prisonState = ps.copy(lastIncidentSummary = "Had an emotional family visit."),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Family visit lifted spirits and preserved relationships (+8 closeness).",
      success = true,
    )
  }

  fun petitionParoleOrAppeal(snapshot: GameSnapshot): EngineActionResult {
    val ps = snapshot.prisonState
    if (!ps.isIncarcerated) return EngineActionResult(snapshot, null, "Not incarcerated.", success = false)
    if (ps.appealCooldownYears > 0) {
      return EngineActionResult(snapshot, null, "Wait ${ps.appealCooldownYears} more year(s) before filing another appeal/parole petition.", success = false)
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val chance = ((ps.conductScore * 0.45 + ps.guardStanding * 0.25 + ps.completedPrograms.size * 12 + ps.yearsServed * 6) / 115.0)
      .coerceIn(0.15, 0.85)
    val approved = rng.chance(chance)
    val seqNo = snapshot.world.nextSequenceNo

    if (approved) {
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.PRISON,
        title = "Parole Granted — Released!",
        description = "Board approved early release from ${ps.facilityName} after ${ps.yearsServed} years served.",
        isMajor = true,
      )
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = snapshot.player.copy(
            occupationTitle = "Unemployed",
            employerName = "Independent",
            happiness = (snapshot.player.happiness + 20).coerceIn(0, 100),
            stress = (snapshot.player.stress - 15).coerceIn(0, 100),
          ),
          prisonState = PrisonState(),
          criminalProfile = snapshot.criminalProfile.copy(
            rehabilitationScore = (snapshot.criminalProfile.rehabilitationScore + 15).coerceIn(0, 100),
          ),
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        loggedEvent = event,
        feedbackMessage = "Parole granted! Welcome back to freedom.",
        success = true,
      )
    }

    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.PRISON,
      title = "Parole / Appeal Denied",
      description = "Review board requested higher conduct/rehab completion. Next petition eligible in 1 year.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        prisonState = ps.copy(appealCooldownYears = 1, lastIncidentSummary = "Parole petition denied; keep building conduct."),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Appeal denied — complete rehab programs & prison work before trying next year.",
      success = true,
    )
  }

  fun expungeCriminalRecord(snapshot: GameSnapshot): EngineActionResult {
    val cp = snapshot.criminalProfile
    if (!cp.hasActiveConvictionRecord) {
      return EngineActionResult(snapshot, null, "No unexpunged convictions on record.", success = false)
    }
    if (snapshot.prisonState.isIncarcerated || cp.activeCase != null) {
      return EngineActionResult(snapshot, null, "Complete your sentence/probation first before record expungement.", success = false)
    }
    val country = snapshot.countryConfig
    val fee = (6_500.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    if (snapshot.player.cash < fee) {
      return EngineActionResult(snapshot, null, "Legal expungement & rehabilitation review costs ${country.currency.formatExact(fee)}.", success = false)
    }
    val updatedRecords = cp.criminalRecords.map { it.copy(isExpunged = true) }
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.CRIME,
      title = "Criminal Record Expunged",
      description = "Court sealed prior convictions after clean conduct. Restricted careers are unlocked again.",
      isMajor = true,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(cash = snapshot.player.cash - fee, reputation = (snapshot.player.reputation + 10).coerceIn(0, 100)),
        criminalProfile = cp.copy(
          criminalRecords = updatedRecords,
          criminalRank = 0,
          rehabilitationScore = 100,
          investigationHeat = 0,
        ),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Record sealed & expunged cleanly!",
      success = true,
    )
  }

  /** Annual tick advancing prison sentences, job commissary pay, probation timers, and cold-case risk. */
  fun processAnnualCrimeAndPrisonTick(
    snapshot: GameSnapshot,
    rng: DeterministicRng,
  ): Pair<GameSnapshot, List<LifeEventRecord>> {
    if (!snapshot.player.isAlive) return snapshot to emptyList()

    val date = snapshot.world.currentDate
    val events = mutableListOf<LifeEventRecord>()
    var nextSeq = snapshot.world.nextSequenceNo
    var player = snapshot.player
    var cp = snapshot.criminalProfile
    var ps = snapshot.prisonState

    if (ps.isIncarcerated) {
      val nextServed = ps.yearsServed + 1
      val nextRemaining = (ps.yearsRemaining - 1).coerceAtLeast(0)
      val exchange = snapshot.countryConfig.currency.usdExchangeRate.coerceAtLeast(0.5)
      val jobPay = ps.activeJob?.let { (it.annualUsdPay * exchange).roundToLong() } ?: 0L
      val jobConduct = ps.activeJob?.conductGain ?: 0

      if (nextRemaining == 0) {
        events.add(
          LifeEventRecord(
            id = nextSeq,
            sequenceNo = nextSeq++,
            year = date.year,
            month = date.month,
            day = date.day,
            category = EventCategory.PRISON,
            title = "Sentence Completed — Released",
            description = "Walked out of ${ps.facilityName} after serving $nextServed years.",
            isMajor = true,
          )
        )
        player = player.copy(
          cash = player.cash + jobPay,
          occupationTitle = "Unemployed",
          employerName = "Independent",
          happiness = (player.happiness + 18).coerceIn(0, 100),
          stress = (player.stress - 12).coerceIn(0, 100),
        )
        ps = PrisonState()
      } else {
        player = player.copy(cash = player.cash + jobPay)
        val incident = if (rng.chance(0.32)) {
          val good = rng.chance(0.55)
          if (good) "Helped defuse a minor canteen dispute (+4 Conduct)." else "Lockdown drill disrupted yard time (-3 Mood)."
        } else {
          ps.lastIncidentSummary
        }
        ps = ps.copy(
          yearsServed = nextServed,
          yearsRemaining = nextRemaining,
          conductScore = (ps.conductScore + jobConduct + if (incident.contains("+4")) 4 else 0).coerceIn(0, 100),
          appealCooldownYears = (ps.appealCooldownYears - 1).coerceAtLeast(0),
          lastIncidentSummary = incident,
        )
        if (incident.contains("-3")) {
          player = player.copy(happiness = (player.happiness - 3).coerceIn(0, 100))
        }
      }
    } else {
      // Cool down heat slightly each clean year & decrement probation
      val nextHeat = (cp.investigationHeat - 12).coerceIn(0, 100)
      val activeCase = cp.activeCase
      val updatedCase = if (activeCase != null && activeCase.stage == CourtStage.PROBATION) {
        val rem = (activeCase.probationYearsRemaining - 1).coerceAtLeast(0)
        if (rem == 0) {
          events.add(
            LifeEventRecord(
              id = nextSeq,
              sequenceNo = nextSeq++,
              year = date.year,
              month = date.month,
              day = date.day,
              category = EventCategory.CRIME,
              title = "Probation Completed",
              description = "Completed court-supervised probation cleanly.",
            )
          )
          null
        } else {
          activeCase.copy(probationYearsRemaining = rem)
        }
      } else {
        activeCase
      }
      cp = cp.copy(investigationHeat = nextHeat, activeCase = updatedCase)
    }

    val updated = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = nextSeq),
      player = player,
      criminalProfile = cp,
      prisonState = ps,
    )
    return updated to events
  }

  private fun generateCellmates(rng: DeterministicRng, security: PrisonSecurityLevel): List<InmateRecord> {
    val names = listOf("Marcus Vance", "Rohan Gill", "Derek Shaw", "Vikram Sethi", "Callum Reid", "Mateo Cruz")
    val crews = when (security) {
      PrisonSecurityLevel.MAXIMUM -> listOf("Iron Syndicate", "Yard Enforcers", "Independent")
      else -> listOf("Workshop Crew", "Library Circle", "Independent")
    }
    return (1..3).map { idx ->
      InmateRecord(
        id = idx.toLong(),
        name = rng.pick(names),
        age = rng.nextInt(23, 52),
        temperament = rng.pick(listOf("Calculating", "Loyal", "Volatile", "Calm")),
        closeness = rng.nextInt(30, 62),
        respect = rng.nextInt(30, 70),
        crewTag = rng.pick(crews),
      )
    }
  }

  private data class Quad4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
