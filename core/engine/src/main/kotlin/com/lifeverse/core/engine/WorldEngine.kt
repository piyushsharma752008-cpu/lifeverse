package com.lifeverse.core.engine

import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.DiplomacyRelation
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SocialPost
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-Kotlin macroeconomic, geopolitical, bilateral diplomacy, party-landscape,
 * newsroom, and reactive social-feed simulator across all supported countries (`IN`, `US`, `UK`, `AU`).
 */
class WorldEngine {

  data class NpcLifeNotice(
    val title: String,
    val description: String,
    val category: EventCategory,
    val isMajor: Boolean,
  )

  data class WorldTickResult(
    val updatedCountriesState: List<CountryRuntimeState>,
    val activeCountryState: CountryRuntimeState,
    val updatedParties: List<PoliticalParty>,
    val updatedRelationships: List<RelationshipRecord>,
    val globalGdpGrowthPct: Double,
    val newNews: List<NewsItem>,
    val npcNotices: List<NpcLifeNotice>,
    val updatedDiplomacyRelations: List<DiplomacyRelation> = emptyList(),
    val newSocialPosts: List<SocialPost> = emptyList(),
  )

  /**
   * Seeds initial [CountryRuntimeState] entries for all supported countries with
   * macro cycles, population totals, healthcare indices, and education indices.
   */
  fun seedCountriesState(
    countries: List<CountryConfig>,
    startYear: Int,
    rng: DeterministicRng,
  ): List<CountryRuntimeState> =
    countries.map { country ->
      val rulingParty = country.defaultParties.firstOrNull { it.isRuling }
        ?: country.defaultParties.firstOrNull()
      val cycle = country.electionCycleYears.coerceAtLeast(1)
      val initialPopulation = country.regions.sumOf { it.populationMillions }
        .let { if (it > 0.0) roundOneDecimal(it) else 50.0 }
      val initialHealthcare = when (country.id) {
        CountryIds.AUSTRALIA -> 89
        CountryIds.UNITED_KINGDOM -> 86
        CountryIds.UNITED_STATES -> 84
        CountryIds.INDIA -> 67
        else -> 75
      }
      val initialEducation = when (country.id) {
        CountryIds.AUSTRALIA -> 88
        CountryIds.UNITED_KINGDOM -> 87
        CountryIds.UNITED_STATES -> 85
        CountryIds.INDIA -> 73
        else -> 76
      }
      CountryRuntimeState(
        countryId = country.id,
        gdpGrowthPct = roundTwoDecimals(country.baseGdpGrowthPct),
        inflationPct = roundTwoDecimals(country.baseInflationPct),
        unemploymentPct = roundTwoDecimals(country.baseUnemploymentPct),
        rulingPartyId = rulingParty?.id,
        governmentApproval = rng.nextInt(45, 62),
        nextElectionYear = startYear + rng.nextInt(1, cycle),
        diplomacyScore = rng.nextInt(58, 84),
        macroCycle = if (country.baseGdpGrowthPct >= 5.0) MacroCycle.EXPANSION else MacroCycle.STEADY,
        populationMillions = initialPopulation,
        healthcareIndex = initialHealthcare,
        educationIndex = initialEducation,
      )
    }

  /**
   * Seeds all unique bilateral [DiplomacyRelation] pairs across [countries] (6 pairs for 4 countries).
   */
  fun seedDiplomacyRelations(
    countries: List<CountryConfig>,
    rng: DeterministicRng,
  ): List<DiplomacyRelation> {
    val sorted = countries.distinctBy { it.id }.sortedBy { it.id }
    val relations = mutableListOf<DiplomacyRelation>()
    for (i in sorted.indices) {
      for (j in (i + 1) until sorted.size) {
        val a = sorted[i]
        val b = sorted[j]
        val (baseTrade, baseVisa, baseStanding) = baselinePairScores(a.id, b.id)
        val trade = (baseTrade + rng.nextInt(-3, 4)).coerceIn(25, 96)
        val visa = (baseVisa + rng.nextInt(-3, 4)).coerceIn(25, 95)
        val standing = (baseStanding + rng.nextInt(-3, 4)).coerceIn(25, 96)
        relations.add(
          DiplomacyRelation(
            countryAId = a.id,
            countryBId = b.id,
            tradeOpennessScore = trade,
            visaEaseScore = visa,
            diplomaticStanding = standing,
            summary = formatDiplomacySummary(a.id, b.id, trade, visa),
          )
        )
      }
    }
    return relations
  }

  /**
   * Seeds active [PoliticalParty] records for [country] from its default party seeds.
   */
  fun seedPartiesForCountry(
    country: CountryConfig,
    rng: DeterministicRng,
  ): List<PoliticalParty> {
    val wealthAnchor = country.currency.startingCashByTier[BackgroundTier.WEALTHY] ?: 500_000L
    return country.defaultParties.mapIndexed { idx, seed ->
      val firstNamePool = if (idx % 2 == 0) country.maleFirstNames else country.femaleFirstNames
      val first = if (firstNamePool.isNotEmpty()) rng.pick(firstNamePool) else "Jordan"
      val last = if (country.lastNames.isNotEmpty()) rng.pick(country.lastNames) else "Vance"
      PoliticalParty(
        id = seed.id,
        countryId = country.id,
        name = seed.name,
        shortCode = seed.shortCode,
        foundedYear = seed.foundedYear,
        ideologyEconomic = seed.ideologyEconomic,
        ideologySocial = seed.ideologySocial,
        leaderCharId = null,
        leaderName = "$first $last",
        popularityPct = roundTwoDecimals(seed.initialPopularityPct),
        treasury = wealthAnchor * rng.nextInt(2, 6),
        seatsNational = seed.initialSeatsNational,
        seatsRegional = seed.initialSeatsRegional,
        isRuling = seed.isRuling,
        coalitionId = null,
        factionsSummary = seed.factionsSummary,
      )
    }
  }

  /**
   * Advances macro cycles, GDP/inflation/unemployment, bilateral diplomacy, population/health/education
   * indices, active country parties & elections, news, and reactive social posts.
   */
  fun processAnnualWorldTick(
    currentDate: SimDate,
    countries: List<CountryConfig>,
    allCountriesState: List<CountryRuntimeState>,
    activeCountry: CountryConfig,
    parties: List<PoliticalParty>,
    relationships: List<RelationshipRecord>,
    difficulty: Difficulty,
    nextNewsIdStart: Long,
    rng: DeterministicRng,
    diplomacyRelations: List<DiplomacyRelation> = emptyList(),
    ageRelationshipsInternally: Boolean = true,
  ): WorldTickResult {
    val countryById = countries.associateBy { it.id }
    val newNews = mutableListOf<NewsItem>()
    val newPosts = mutableListOf<SocialPost>()
    var nextNewsId = nextNewsIdStart

    var updatedParties = parties
    val activeCycleBefore = allCountriesState.firstOrNull { it.countryId == activeCountry.id }?.macroCycle

    val updatedStates = allCountriesState.map { state ->
      val config = countryById[state.countryId] ?: activeCountry
      val isActive = state.countryId == activeCountry.id

      val nextCycle = transitionMacroCycle(state.macroCycle, state.gdpGrowthPct, config, rng)
      val cycleTargetGdp = when (nextCycle) {
        MacroCycle.EXPANSION -> config.baseGdpGrowthPct + 1.5
        MacroCycle.STEADY -> config.baseGdpGrowthPct
        MacroCycle.SLOWDOWN -> (config.baseGdpGrowthPct - 1.6).coerceAtLeast(0.4)
        MacroCycle.RECESSION -> -1.4
      }
      val nextGdp = roundTwoDecimals(
        (state.gdpGrowthPct * 0.50 + cycleTargetGdp * 0.50 + (rng.nextDouble() - 0.5) * 1.1)
          .coerceIn(-4.5, 12.0)
      )
      val demandPressure = (nextGdp - config.baseGdpGrowthPct) * 0.16
      val nextInflation = roundTwoDecimals(
        (state.inflationPct * 0.62 + config.baseInflationPct * 0.38 + demandPressure + (rng.nextDouble() - 0.5) * 0.85)
          .coerceIn(0.2, 18.0)
      )
      val okunShift = (config.baseGdpGrowthPct - nextGdp) * 0.25
      val nextUnemployment = roundTwoDecimals(
        (state.unemploymentPct * 0.68 + config.baseUnemploymentPct * 0.32 + okunShift + (rng.nextDouble() - 0.5) * 0.45)
          .coerceIn(1.5, 22.0)
      )

      val approvalShift = ((nextGdp - nextInflation * 0.45) - (nextUnemployment - config.baseUnemploymentPct)).roundToInt()
      var nextApproval = (state.governmentApproval + approvalShift + rng.nextInt(-3, 4)).coerceIn(15, 85)
      val nextDiplomacy = (state.diplomacyScore + rng.nextInt(-2, 3)).coerceIn(20, 98)

      // Demographic & institutional index drift
      val popGrowthRate = if (config.id == CountryIds.INDIA) 0.008 else 0.005
      val basePop = if (state.populationMillions > 0.0) {
        state.populationMillions
      } else {
        config.regions.sumOf { it.populationMillions }.coerceAtLeast(10.0)
      }
      val nextPop = roundOneDecimal(basePop * (1.0 + popGrowthRate))
      val healthDrift = if (nextGdp > 1.5 && rng.chance(0.35)) 1 else if (nextCycle == MacroCycle.RECESSION && rng.chance(0.25)) -1 else 0
      val eduDrift = if (nextGdp > 1.0 && rng.chance(0.35)) 1 else 0
      val nextHealthcare = (state.healthcareIndex + healthDrift).coerceIn(35, 99)
      val nextEducation = (state.educationIndex + eduDrift).coerceIn(35, 99)

      var nextElectionYear = state.nextElectionYear
      var nextRulingPartyId = state.rulingPartyId

      if (isActive) {
        val activeCountryParties = updatedParties.filter { it.countryId == activeCountry.id }
        val otherCountryParties = updatedParties.filter { it.countryId != activeCountry.id }
        var shiftedActive = shiftPartyPopularity(activeCountryParties, nextApproval, rng)

        if (currentDate.year >= state.nextElectionYear) {
          val electionOutcome = simulateGeneralElection(
            country = activeCountry,
            parties = shiftedActive,
            year = currentDate.year,
            month = currentDate.month,
            newsId = nextNewsId++,
            rng = rng,
          )
          shiftedActive = electionOutcome.first
          nextRulingPartyId = electionOutcome.second ?: nextRulingPartyId
          nextApproval = rng.nextInt(48, 66)
          nextElectionYear = currentDate.year + activeCountry.electionCycleYears.coerceAtLeast(1)
          electionOutcome.third?.let { newNews.add(it) }
        } else if (state.nextElectionYear - currentDate.year == 1) {
          newNews.add(
            NewsItem(
              id = nextNewsId++,
              year = currentDate.year,
              month = currentDate.month,
              countryId = activeCountry.id,
              category = "Politics",
              headline = "${activeCountry.name} Enters Pre-Election Year",
              summary = "Parties are mobilizing across ${activeCountry.divisionLabel.lowercase()} ahead of next year's ${activeCountry.legislatureName} vote.",
              impactTag = "ELECTION_COUNTDOWN",
            )
          )
        }
        updatedParties = otherCountryParties + shiftedActive
      } else if (currentDate.year >= state.nextElectionYear) {
        nextElectionYear = currentDate.year + config.electionCycleYears.coerceAtLeast(1)
        nextApproval = rng.nextInt(45, 64)
      }

      state.copy(
        gdpGrowthPct = nextGdp,
        inflationPct = nextInflation,
        unemploymentPct = nextUnemployment,
        rulingPartyId = nextRulingPartyId,
        governmentApproval = nextApproval,
        nextElectionYear = nextElectionYear,
        diplomacyScore = nextDiplomacy,
        macroCycle = nextCycle,
        populationMillions = nextPop,
        healthcareIndex = nextHealthcare,
        educationIndex = nextEducation,
      )
    }

    val updatedActiveState = updatedStates.firstOrNull { it.countryId == activeCountry.id }
      ?: seedCountriesState(listOf(activeCountry), currentDate.year, rng).first()
    val previousActiveState = allCountriesState.firstOrNull { it.countryId == activeCountry.id }

    // Update bilateral diplomacy relations
    val baseRelations = if (diplomacyRelations.isNotEmpty()) {
      diplomacyRelations
    } else if (countries.size >= 2) {
      seedDiplomacyRelations(countries, rng)
    } else {
      emptyList()
    }

    val updatedDiplomacy = baseRelations.map { rel ->
      val tradeDelta = rng.nextInt(-2, 3)
      val visaDelta = rng.nextInt(-2, 3)
      val standingDelta = rng.nextInt(-2, 3)
      val nextTrade = (rel.tradeOpennessScore + tradeDelta).coerceIn(25, 97)
      val nextVisa = (rel.visaEaseScore + visaDelta).coerceIn(25, 96)
      val nextStanding = (rel.diplomaticStanding + standingDelta).coerceIn(25, 97)

      if ((rel.countryAId == activeCountry.id || rel.countryBId == activeCountry.id) &&
        (abs(nextVisa - rel.visaEaseScore) >= 2 || abs(nextTrade - rel.tradeOpennessScore) >= 2) &&
        rng.chance(0.35)
      ) {
        val partnerId = if (rel.countryAId == activeCountry.id) rel.countryBId else rel.countryAId
        val partnerName = countryById[partnerId]?.name ?: partnerId
        newNews.add(
          NewsItem(
            id = nextNewsId++,
            year = currentDate.year,
            month = currentDate.month,
            countryId = activeCountry.id,
            category = "Diplomacy",
            headline = "${activeCountry.name}–$partnerName Trade & Skilled Mobility Update",
            summary = "Bilateral trade openness stands at $nextTrade/100 with skilled visa ease at $nextVisa/100.",
            impactTag = "DIPLOMACY",
          )
        )
      }

      rel.copy(
        tradeOpennessScore = nextTrade,
        visaEaseScore = nextVisa,
        diplomaticStanding = nextStanding,
        summary = formatDiplomacySummary(rel.countryAId, rel.countryBId, nextTrade, nextVisa),
      )
    }

    // Macro cycle shift social commentary & news
    if (activeCycleBefore != null && activeCycleBefore != updatedActiveState.macroCycle) {
      newNews.add(
        NewsItem(
          id = nextNewsId++,
          year = currentDate.year,
          month = currentDate.month,
          countryId = activeCountry.id,
          category = "Economy",
          headline = "${activeCountry.name} Enters ${updatedActiveState.macroCycle.label} Phase",
          summary = "Annual growth shifted to ${formatOneDecimal(updatedActiveState.gdpGrowthPct)}% with inflation at ${formatOneDecimal(updatedActiveState.inflationPct)}%.",
          impactTag = "MACRO_CYCLE",
        )
      )
      newPosts.add(
        SocialPost(
          id = 1L,
          authorCharId = 0L,
          authorName = "${activeCountry.name} Markets Pulse",
          handle = "@${activeCountry.id.lowercase()}markets",
          year = currentDate.year,
          month = currentDate.month,
          content = "Macro shift in ${activeCountry.name}: entering ${updatedActiveState.macroCycle.label} (${formatOneDecimal(updatedActiveState.gdpGrowthPct)}% GDP growth).",
          likes = rng.nextInt(45, 280),
          reposts = rng.nextInt(12, 75),
          isPlayerPost = false,
        )
      )
    }

    // Holiday highlight news
    val matchingHoliday = activeCountry.holidays.firstOrNull { it.month == currentDate.month }
      ?: if (activeCountry.holidays.isNotEmpty() && rng.chance(0.45)) rng.pick(activeCountry.holidays) else null
    if (matchingHoliday != null) {
      newNews.add(
        NewsItem(
          id = nextNewsId++,
          year = currentDate.year,
          month = matchingHoliday.month,
          countryId = activeCountry.id,
          category = "Culture",
          headline = "${activeCountry.name} Marks ${matchingHoliday.name}",
          summary = matchingHoliday.description,
          impactTag = "HOLIDAY",
        )
      )
    }

    // Economic briefing news
    val gdpJump = previousActiveState != null && abs(updatedActiveState.gdpGrowthPct - previousActiveState.gdpGrowthPct) >= 0.65
    val inflationSurge = updatedActiveState.inflationPct >= activeCountry.baseInflationPct + 1.4
    if (gdpJump || inflationSurge || newNews.isEmpty()) {
      val headline = when {
        inflationSurge -> "${activeCountry.name} Inflation Edges Up to ${formatOneDecimal(updatedActiveState.inflationPct)}%"
        updatedActiveState.gdpGrowthPct >= activeCountry.baseGdpGrowthPct + 0.8 ->
          "${activeCountry.name} Economy Expands at ${formatOneDecimal(updatedActiveState.gdpGrowthPct)}% Pace"
        updatedActiveState.gdpGrowthPct <= 0.5 ->
          "${activeCountry.name} Markets Cool as Growth Slows to ${formatOneDecimal(updatedActiveState.gdpGrowthPct)}%"
        else -> "${activeCountry.name} Annual Economic & Civic Outlook (${currentDate.year})"
      }
      val summary =
        "Cycle: ${updatedActiveState.macroCycle.label}. GDP growth ${formatOneDecimal(updatedActiveState.gdpGrowthPct)}%, " +
          "inflation ${formatOneDecimal(updatedActiveState.inflationPct)}%, unemployment ${formatOneDecimal(updatedActiveState.unemploymentPct)}%."
      newNews.add(
        NewsItem(
          id = nextNewsId++,
          year = currentDate.year,
          month = currentDate.month,
          countryId = activeCountry.id,
          category = "Economy",
          headline = headline,
          summary = summary,
          impactTag = if (inflationSurge) "INFLATION" else "MACRO",
        )
      )
    }

    val (agedRelationships, npcNotices) = if (ageRelationshipsInternally) {
      ageRelationships(
        relationships = relationships,
        activeCountry = activeCountry,
        difficulty = difficulty,
        rng = rng,
      )
    } else {
      relationships to emptyList()
    }

    val globalGdp = if (updatedStates.isNotEmpty()) {
      roundTwoDecimals(updatedStates.map { it.gdpGrowthPct }.average())
    } else {
      updatedActiveState.gdpGrowthPct
    }

    return WorldTickResult(
      updatedCountriesState = updatedStates,
      activeCountryState = updatedActiveState,
      updatedParties = updatedParties,
      updatedRelationships = agedRelationships,
      globalGdpGrowthPct = globalGdp,
      newNews = newNews,
      npcNotices = npcNotices,
      updatedDiplomacyRelations = updatedDiplomacy,
      newSocialPosts = newPosts,
    )
  }

  private fun transitionMacroCycle(
    current: MacroCycle,
    gdpGrowthPct: Double,
    config: CountryConfig,
    rng: DeterministicRng,
  ): MacroCycle {
    val roll = rng.nextDouble()
    return when (current) {
      MacroCycle.EXPANSION -> when {
        gdpGrowthPct < config.baseGdpGrowthPct - 0.5 || roll < 0.22 -> MacroCycle.STEADY
        roll < 0.26 -> MacroCycle.SLOWDOWN
        else -> MacroCycle.EXPANSION
      }
      MacroCycle.STEADY -> when {
        roll < 0.18 -> MacroCycle.EXPANSION
        roll < 0.34 -> MacroCycle.SLOWDOWN
        else -> MacroCycle.STEADY
      }
      MacroCycle.SLOWDOWN -> when {
        roll < 0.20 -> MacroCycle.RECESSION
        roll < 0.52 -> MacroCycle.STEADY
        else -> MacroCycle.SLOWDOWN
      }
      MacroCycle.RECESSION -> when {
        roll < 0.45 -> MacroCycle.STEADY
        roll < 0.62 -> MacroCycle.SLOWDOWN
        else -> MacroCycle.RECESSION
      }
    }
  }

  private fun baselinePairScores(a: String, b: String): Triple<Int, Int, Int> {
    val pair = setOf(a, b)
    return when (pair) {
      setOf(CountryIds.AUSTRALIA, CountryIds.UNITED_KINGDOM) -> Triple(82, 79, 86)
      setOf(CountryIds.UNITED_KINGDOM, CountryIds.UNITED_STATES) -> Triple(84, 75, 88)
      setOf(CountryIds.AUSTRALIA, CountryIds.UNITED_STATES) -> Triple(81, 74, 85)
      setOf(CountryIds.AUSTRALIA, CountryIds.INDIA) -> Triple(74, 62, 76)
      setOf(CountryIds.INDIA, CountryIds.UNITED_KINGDOM) -> Triple(72, 58, 75)
      setOf(CountryIds.INDIA, CountryIds.UNITED_STATES) -> Triple(76, 56, 77)
      else -> Triple(68, 60, 72)
    }
  }

  private fun formatDiplomacySummary(a: String, b: String, trade: Int, visa: Int): String =
    when {
      trade >= 78 && visa >= 72 -> "$a–$b Comprehensive Mobility & Free Trade Partnership"
      trade >= 70 -> "$a–$b Active Trade Corridor & Skilled Talent Framework"
      else -> "$a–$b Standard Bilateral Trade & Visa Protocol"
    }

  private fun shiftPartyPopularity(
    parties: List<PoliticalParty>,
    governmentApproval: Int,
    rng: DeterministicRng,
  ): List<PoliticalParty> {
    if (parties.isEmpty()) return parties
    val rawShifts = parties.map { party ->
      val rulingMomentum = if (party.isRuling) (governmentApproval - 50) * 0.08 else (50 - governmentApproval) * 0.04
      val jitter = (rng.nextDouble() - 0.5) * 3.0
      (party.popularityPct + rulingMomentum + jitter).coerceIn(2.0, 75.0)
    }
    val sum = rawShifts.sum().coerceAtLeast(1.0)
    return parties.mapIndexed { idx, party ->
      party.copy(popularityPct = roundTwoDecimals((rawShifts[idx] / sum) * 100.0))
    }
  }

  private fun simulateGeneralElection(
    country: CountryConfig,
    parties: List<PoliticalParty>,
    year: Int,
    month: Int,
    newsId: Long,
    rng: DeterministicRng,
  ): Triple<List<PoliticalParty>, String?, NewsItem?> {
    if (parties.isEmpty()) return Triple(parties, null, null)

    val totalNationalSeats = parties.sumOf { it.seatsNational }.coerceAtLeast(100)
    val totalRegionalSeats = parties.sumOf { it.seatsRegional }.coerceAtLeast(50)

    val electionScores = parties.map { party ->
      (party.popularityPct + (rng.nextDouble() - 0.5) * 6.0).coerceAtLeast(2.0)
    }
    val scoreSum = electionScores.sum().coerceAtLeast(1.0)
    val normalizedShares = electionScores.map { (it / scoreSum) * 100.0 }
    val winnerIdx = normalizedShares.indices.maxByOrNull { normalizedShares[it] } ?: 0

    val updated = parties.mapIndexed { idx, party ->
      val share = roundTwoDecimals(normalizedShares[idx])
      val natSeats = ((share / 100.0) * totalNationalSeats).roundToInt().coerceAtLeast(1)
      val regSeats = ((share / 100.0) * totalRegionalSeats).roundToInt().coerceAtLeast(1)
      party.copy(
        popularityPct = share,
        seatsNational = natSeats,
        seatsRegional = regSeats,
        isRuling = idx == winnerIdx,
      )
    }

    val winner = updated[winnerIdx]
    val news = NewsItem(
      id = newsId,
      year = year,
      month = month,
      countryId = country.id,
      category = "Politics",
      headline = "${winner.name} (${winner.shortCode}) Wins ${country.name} Elections",
      summary = "${winner.leaderName}'s ${winner.name} captured ${formatOneDecimal(winner.popularityPct)}% vote share and ${winner.seatsNational} seats in ${country.legislatureName}.",
      impactTag = "ELECTION_RESULT",
    )

    return Triple(updated, winner.id, news)
  }

  private fun ageRelationships(
    relationships: List<RelationshipRecord>,
    activeCountry: CountryConfig,
    difficulty: Difficulty,
    rng: DeterministicRng,
  ): Pair<List<RelationshipRecord>, List<NpcLifeNotice>> {
    val notices = mutableListOf<NpcLifeNotice>()
    val updated = relationships.map { rel ->
      if (!rel.targetAlive) {
        rel
      } else {
        val nextAge = rel.targetAge + 1
        val nextOccupation = updateNpcOccupationForAge(rel, nextAge, activeCountry)
        val mortalityChance = when {
          nextAge < 70 -> 0.0
          nextAge < 80 -> 0.012
          nextAge < 90 -> 0.045
          nextAge < 100 -> 0.16
          else -> 0.45
        } * (1.0 + difficulty.healthDecayBonus * 0.1)

        if (rng.chance(mortalityChance.coerceAtMost(0.95))) {
          notices.add(
            NpcLifeNotice(
              title = "Loss in the Family: ${rel.targetName}",
              description = "Your ${rel.relationType.label.lowercase()} ${rel.targetName} passed away peacefully at age $nextAge.",
              category = EventCategory.RELATIONSHIP,
              isMajor = rel.relationType == RelationshipType.PARENT || rel.relationType == RelationshipType.SPOUSE,
            )
          )
          rel.copy(
            targetAge = nextAge,
            targetOccupation = "Deceased",
            targetAlive = false,
            isActive = false,
          )
        } else {
          val closenessDrift = rng.nextInt(-1, 2)
          rel.copy(
            targetAge = nextAge,
            targetOccupation = nextOccupation,
            closeness = (rel.closeness + closenessDrift).coerceIn(0, 100),
          )
        }
      }
    }
    return updated to notices
  }

  private fun updateNpcOccupationForAge(
    rel: RelationshipRecord,
    nextAge: Int,
    country: CountryConfig,
  ): String {
    if (rel.relationType != RelationshipType.SIBLING && rel.relationType != RelationshipType.CHILD) {
      return if (nextAge >= country.retirementAge && rel.targetOccupation != "Retired") {
        "Retired (${rel.targetOccupation})"
      } else {
        rel.targetOccupation
      }
    }
    return when {
      nextAge < 6 -> "Child"
      nextAge < 12 -> "${country.primarySchoolLabel} Student"
      nextAge < 18 -> "${country.secondarySchoolLabel} Student"
      nextAge == 18 -> "Graduate"
      nextAge >= country.retirementAge -> "Retired"
      else -> if (rel.targetOccupation.contains("Student") || rel.targetOccupation == "Graduate") {
        "Early-Career Professional"
      } else {
        rel.targetOccupation
      }
    }
  }

  private fun roundOneDecimal(value: Double): Double =
    (value * 10.0).roundToLong() / 10.0

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  private fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToLong()
    val whole = tenths / 10L
    val frac = abs(tenths % 10L)
    return "$whole.$frac"
  }
}
