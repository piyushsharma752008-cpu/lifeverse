package com.lifeverse.core.engine

import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CharacterCreationRequest
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.StartingScenario
import kotlin.math.abs

/**
 * Pure-Kotlin character initialization, annual biological aging, mortality checks, and consequence application.
 */
class CharacterEngine {

  /**
   * Initializes the player [Character] and immediate family [RelationshipRecord]s (2 parents + 0..2 siblings)
   * with localized names, scenario trait bonuses, and tier starting capital.
   */
  fun initializeCharacter(
    request: CharacterCreationRequest,
    country: CountryConfig,
    rng: DeterministicRng,
  ): Pair<Character, List<RelationshipRecord>> {
    val playerId = 1L
    val adjustedTraits = applyScenarioTraits(request.traits, request.scenario).clamped()
    val startingCash = country.currency.startingCashByTier[request.economicTier] ?: 1_000L
    val city = country.findCity(request.cityId)

    val tierHealthBonus = when (request.economicTier) {
      BackgroundTier.IMPOVERISHED -> 0
      BackgroundTier.WORKING_CLASS -> 1
      BackgroundTier.MIDDLE_CLASS -> 3
      BackgroundTier.AFFLUENT -> 4
      BackgroundTier.WEALTHY -> 5
    }
    val tierHappinessBonus = when (request.economicTier) {
      BackgroundTier.IMPOVERISHED -> 0
      BackgroundTier.WORKING_CLASS -> 1
      BackgroundTier.MIDDLE_CLASS -> 2
      BackgroundTier.AFFLUENT -> 3
      BackgroundTier.WEALTHY -> 4
    }

    val initialHealth = (87 + tierHealthBonus + rng.nextInt(0, 7)).coerceIn(0, 100)
    val initialHappiness = (76 + tierHappinessBonus + rng.nextInt(0, 10)).coerceIn(0, 100)
    val initialLooks = (55 + rng.nextInt(0, 35)).coerceIn(0, 100)
    val scenarioRepBonus = if (request.scenario == StartingScenario.POLITICAL_DYNASTY) 15 else 0
    val initialReputation = (10 + request.economicTier.prestigeBonus + scenarioRepBonus).coerceIn(0, 100)
    val initialKarma = if (request.scenario == StartingScenario.CIVIC_ACTIVIST) 58 else 50
    val initialStress = if (request.economicTier == BackgroundTier.IMPOVERISHED) 10 else 5

    val player = Character(
      id = playerId,
      isPlayer = true,
      fullName = request.fullName.trim().ifEmpty { "Alex Mercer" },
      gender = request.gender,
      birthDate = request.birthDate,
      deathYear = null,
      isAlive = true,
      countryId = country.id,
      cityId = city.id,
      backgroundTier = request.economicTier,
      familyBackgroundLabel = request.familyBackgroundLabel,
      traits = adjustedTraits,
      health = initialHealth,
      happiness = initialHappiness,
      looks = initialLooks,
      reputation = initialReputation,
      karma = initialKarma,
      stress = initialStress,
      cash = startingCash,
      savings = 0L,
      debt = 0L,
      retirementSavings = 0L,
      monthlyIncome = 0L,
      monthlyExpenses = 0L,
      maritalStatus = MaritalStatus.SINGLE,
      educationStage = EducationStage.NONE,
      educationDescription = "Early Childhood",
      occupationId = null,
      occupationTitle = "Infant",
      employerName = "Household",
      careerLevel = 0,
      jobPerformance = 50,
      workExperienceYears = 0,
    )

    val family = generateInitialFamily(player, request.scenario, country, rng)
    return player to family
  }

  /**
   * Processes one year of biological aging, stress/happiness drift, career experience increment,
   * and mortality evaluation for [newAge].
   */
  fun processAnnualAging(
    player: Character,
    newAge: Int,
    difficulty: Difficulty,
    rng: DeterministicRng,
  ): Character {
    if (!player.isAlive) return player

    val difficultyDecay = when {
      newAge <= 40 -> 0
      newAge <= 60 -> difficulty.healthDecayBonus / 2
      else -> difficulty.healthDecayBonus
    }
    val baseHealthDelta = when {
      newAge <= 25 -> rng.nextInt(0, 2)
      newAge <= 45 -> rng.nextInt(-1, 1) - difficultyDecay
      newAge <= 65 -> rng.nextInt(-2, 0) - difficultyDecay
      newAge <= 80 -> rng.nextInt(-4, -1) - difficultyDecay
      else -> rng.nextInt(-7, -3) - difficultyDecay
    }
    val stressHealthPenalty = when {
      player.stress >= 90 -> -4
      player.stress >= 75 -> -2
      else -> 0
    }
    val disciplineHealthBuffer =
      if (player.stress <= 25 && player.traits.discipline >= 65 && newAge in 18..74) 1 else 0

    val newHealth = (player.health + baseHealthDelta + stressHealthPenalty + disciplineHealthBuffer)
      .coerceIn(0, 100)

    val looksDelta = when {
      newAge in 13..28 -> rng.nextInt(-1, 2)
      newAge in 29..45 -> rng.nextInt(-1, 0)
      newAge in 46..70 -> rng.nextInt(-2, -1)
      newAge > 70 -> rng.nextInt(-3, -1)
      else -> rng.nextInt(0, 1)
    }
    val newLooks = (player.looks + looksDelta).coerceIn(0, 100)

    val isActivelyWorking =
      player.occupationId != null || (player.careerLevel > 0 && player.occupationTitle != "Retired")
    val workStress = if (isActivelyWorking) rng.nextInt(1, 4) else 0
    val naturalStressRelief = when {
      newAge < 12 -> -5
      !isActivelyWorking && newAge >= 60 -> -3
      else -> -1
    }
    val patienceRelief = if (player.traits.patience >= 65) -1 else 0
    val newStress = (player.stress + workStress + naturalStressRelief + patienceRelief + rng.nextInt(-2, 3))
      .coerceIn(0, 100)

    val healthMoodImpact = when {
      newHealth < 25 -> -5
      newHealth < 45 -> -2
      else -> 0
    }
    val stressMoodImpact = when {
      newStress >= 80 -> -4
      newStress <= 25 -> 1
      else -> 0
    }
    val baselinePull = ((58 + player.traits.empathy / 12) - player.happiness) / 10
    val newHappiness = (player.happiness + healthMoodImpact + stressMoodImpact + baselinePull + rng.nextInt(-2, 3))
      .coerceIn(0, 100)

    val newWorkExp = if (isActivelyWorking) player.workExperienceYears + 1 else player.workExperienceYears

    val diedThisYear = evaluateMortality(newAge, newHealth, difficulty, rng)
    return if (diedThisYear) {
      player.copy(
        isAlive = false,
        deathYear = player.birthDate.year + newAge,
        health = 0,
        stress = 0,
        monthlyIncome = 0L,
        occupationId = null,
        occupationTitle = "Deceased",
      )
    } else {
      player.copy(
        health = newHealth,
        looks = newLooks,
        stress = newStress,
        happiness = newHappiness,
        workExperienceYears = newWorkExp,
      )
    }
  }

  /**
   * Applies all trait, vital, financial, and political deltas from [consequence] with 0..100 clamping.
   */
  fun applyConsequence(
    player: Character,
    politicalProfile: PoliticalProfile,
    consequence: EventConsequence,
  ): Pair<Character, PoliticalProfile> {
    val updatedTraits = player.traits.copy(
      ambition = player.traits.ambition + consequence.ambitionDelta,
      intelligence = player.traits.intelligence + consequence.intelligenceDelta,
      creativity = player.traits.creativity + consequence.creativityDelta,
      discipline = player.traits.discipline + consequence.disciplineDelta,
      charisma = player.traits.charisma + consequence.charismaDelta,
      empathy = player.traits.empathy + consequence.empathyDelta,
      sociability = player.traits.sociability + consequence.sociabilityDelta,
      riskTolerance = player.traits.riskTolerance + consequence.riskToleranceDelta,
      patience = player.traits.patience + consequence.patienceDelta,
    ).clamped()

    val (newCash, newSavings, newDebt) = applyCashDelta(
      cash = player.cash,
      savings = player.savings,
      debt = player.debt,
      delta = consequence.cashDelta,
    )

    val updatedPlayer = player.copy(
      traits = updatedTraits,
      health = (player.health + consequence.healthDelta).coerceIn(0, 100),
      happiness = (player.happiness + consequence.happinessDelta).coerceIn(0, 100),
      looks = (player.looks + consequence.looksDelta).coerceIn(0, 100),
      reputation = (player.reputation + consequence.reputationDelta).coerceIn(0, 100),
      karma = (player.karma + consequence.karmaDelta).coerceIn(0, 100),
      stress = (player.stress + consequence.stressDelta).coerceIn(0, 100),
      cash = newCash,
      savings = newSavings,
      debt = newDebt,
    )

    val updatedPolitics = politicalProfile.copy(
      politicalInfluence = (politicalProfile.politicalInfluence + consequence.politicalInfluenceDelta).coerceIn(0, 100),
      publicTrust = (politicalProfile.publicTrust + consequence.publicTrustDelta).coerceIn(0, 100),
      politicalReputation = (politicalProfile.politicalReputation + consequence.politicalReputationDelta).coerceIn(0, 100),
      politicalConnections = (politicalProfile.politicalConnections + consequence.politicalConnectionsDelta).coerceIn(0, 100),
    )

    return updatedPlayer to updatedPolitics
  }

  /**
   * Builds a concise human-readable summary of all non-zero stat, trait, financial, and political deltas.
   */
  fun buildDeltaSummary(consequence: EventConsequence, currency: CurrencyConfig? = null): String {
    val parts = mutableListOf<String>()

    fun addInt(label: String, value: Int) {
      if (value != 0) parts.add("$label ${if (value > 0) "+$value" else "$value"}")
    }

    addInt("Health", consequence.healthDelta)
    addInt("Happiness", consequence.happinessDelta)
    addInt("Looks", consequence.looksDelta)
    addInt("Reputation", consequence.reputationDelta)
    addInt("Karma", consequence.karmaDelta)
    addInt("Stress", consequence.stressDelta)

    if (consequence.cashDelta != 0L) {
      val formatted = if (currency != null) {
        if (consequence.cashDelta > 0) "+${currency.format(consequence.cashDelta)}"
        else currency.format(consequence.cashDelta)
      } else {
        if (consequence.cashDelta > 0) "+${consequence.cashDelta}" else "${consequence.cashDelta}"
      }
      parts.add("Cash $formatted")
    }

    addInt("Ambition", consequence.ambitionDelta)
    addInt("Intelligence", consequence.intelligenceDelta)
    addInt("Creativity", consequence.creativityDelta)
    addInt("Discipline", consequence.disciplineDelta)
    addInt("Charisma", consequence.charismaDelta)
    addInt("Empathy", consequence.empathyDelta)
    addInt("Sociability", consequence.sociabilityDelta)
    addInt("Risk Tolerance", consequence.riskToleranceDelta)
    addInt("Patience", consequence.patienceDelta)
    addInt("Political Influence", consequence.politicalInfluenceDelta)
    addInt("Public Trust", consequence.publicTrustDelta)
    addInt("Political Rep", consequence.politicalReputationDelta)
    addInt("Connections", consequence.politicalConnectionsDelta)

    return if (parts.isEmpty()) "No immediate stat changes" else parts.joinToString(", ")
  }

  internal fun applyCashDelta(
    cash: Long,
    savings: Long,
    debt: Long,
    delta: Long,
  ): Triple<Long, Long, Long> {
    if (delta >= 0L) {
      return Triple(cash + delta, savings, debt)
    }
    var remainingCost = abs(delta)
    var nextCash = cash
    var nextSavings = savings
    var nextDebt = debt

    if (nextCash >= remainingCost) {
      nextCash -= remainingCost
      remainingCost = 0L
    } else {
      remainingCost -= nextCash
      nextCash = 0L
    }

    if (remainingCost > 0L) {
      if (nextSavings >= remainingCost) {
        nextSavings -= remainingCost
        remainingCost = 0L
      } else {
        remainingCost -= nextSavings
        nextSavings = 0L
      }
    }

    if (remainingCost > 0L) {
      nextDebt += remainingCost
    }

    return Triple(nextCash, nextSavings, nextDebt)
  }

  private fun applyScenarioTraits(traits: PersonalityTraits, scenario: StartingScenario): PersonalityTraits =
    when (scenario) {
      StartingScenario.CLASSIC -> traits
      StartingScenario.SCHOLAR -> traits.copy(
        intelligence = traits.intelligence + 12,
        discipline = traits.discipline + 10,
        patience = traits.patience + 4,
      )
      StartingScenario.GARAGE_FOUNDER -> traits.copy(
        creativity = traits.creativity + 12,
        riskTolerance = traits.riskTolerance + 12,
        ambition = traits.ambition + 8,
      )
      StartingScenario.CIVIC_ACTIVIST -> traits.copy(
        empathy = traits.empathy + 12,
        charisma = traits.charisma + 10,
        sociability = traits.sociability + 8,
      )
      StartingScenario.POLITICAL_DYNASTY -> traits.copy(
        charisma = traits.charisma + 8,
        ambition = traits.ambition + 8,
        discipline = traits.discipline + 5,
      )
      StartingScenario.LATE_BLOOMER -> traits.copy(
        patience = traits.patience + 14,
        discipline = traits.discipline + 8,
        ambition = traits.ambition + 6,
        riskTolerance = traits.riskTolerance - 4,
      )
    }

  private fun generateInitialFamily(
    player: Character,
    scenario: StartingScenario,
    country: CountryConfig,
    rng: DeterministicRng,
  ): List<RelationshipRecord> {
    val family = mutableListOf<RelationshipRecord>()
    val surname = extractSurname(player.fullName, country, rng)
    val startYear = player.birthDate.year

    val motherFirst = pickName(country.femaleFirstNames, "Elena", rng)
    val fatherFirst = pickName(country.maleFirstNames, "David", rng)
    val motherAge = rng.nextInt(23, 38)
    val fatherAge = (motherAge + rng.nextInt(-3, 5)).coerceIn(22, 45)

    val motherOccupation = pickParentOccupation(player.backgroundTier, scenario, rng, primaryPublicRole = false)
    val fatherOccupation = pickParentOccupation(player.backgroundTier, scenario, rng, primaryPublicRole = true)

    var nextId = 1L
    var nextTargetCharId = 2L

    family.add(
      RelationshipRecord(
        id = nextId++,
        sourceCharId = player.id,
        targetCharId = nextTargetCharId++,
        targetName = "$motherFirst $surname".trim(),
        targetAge = motherAge,
        targetOccupation = motherOccupation,
        relationType = RelationshipType.PARENT,
        closeness = rng.nextInt(72, 95),
        trust = rng.nextInt(75, 95),
        romance = 0,
        drama = rng.nextInt(2, 16),
        startedYear = startYear,
        isActive = true,
        targetAlive = true,
      )
    )

    family.add(
      RelationshipRecord(
        id = nextId++,
        sourceCharId = player.id,
        targetCharId = nextTargetCharId++,
        targetName = "$fatherFirst $surname".trim(),
        targetAge = fatherAge,
        targetOccupation = fatherOccupation,
        relationType = RelationshipType.PARENT,
        closeness = rng.nextInt(68, 94),
        trust = rng.nextInt(70, 94),
        romance = 0,
        drama = rng.nextInt(2, 18),
        startedYear = startYear,
        isActive = true,
        targetAlive = true,
      )
    )

    val siblingCount = rng.nextInt(0, 2)
    repeat(siblingCount) { idx ->
      val isFemale = rng.chance(0.5)
      val sibFirst = if (isFemale) {
        pickName(country.femaleFirstNames, "Maya", rng)
      } else {
        pickName(country.maleFirstNames, "Sam", rng)
      }
      val sibAge = rng.nextInt(2, 12) + idx
      val sibOccupation = when {
        sibAge < 6 -> "Toddler"
        sibAge < 12 -> "${country.primarySchoolLabel} Student"
        else -> "${country.secondarySchoolLabel} Student"
      }
      family.add(
        RelationshipRecord(
          id = nextId++,
          sourceCharId = player.id,
          targetCharId = nextTargetCharId++,
          targetName = "$sibFirst $surname".trim(),
          targetAge = sibAge,
          targetOccupation = sibOccupation,
          relationType = RelationshipType.SIBLING,
          closeness = rng.nextInt(58, 86),
          trust = rng.nextInt(55, 86),
          romance = 0,
          drama = rng.nextInt(6, 26),
          startedYear = startYear,
          isActive = true,
          targetAlive = true,
        )
      )
    }

    return family
  }

  private fun extractSurname(fullName: String, country: CountryConfig, rng: DeterministicRng): String {
    val tokens = fullName.trim().split(" ").filter { it.isNotBlank() }
    if (tokens.size >= 2) return tokens.last()
    return if (country.lastNames.isNotEmpty()) rng.pick(country.lastNames) else "Mercer"
  }

  private fun pickName(names: List<String>, fallback: String, rng: DeterministicRng): String =
    if (names.isNotEmpty()) rng.pick(names) else fallback

  private fun pickParentOccupation(
    tier: BackgroundTier,
    scenario: StartingScenario,
    rng: DeterministicRng,
    primaryPublicRole: Boolean,
  ): String {
    if (scenario == StartingScenario.POLITICAL_DYNASTY && primaryPublicRole) {
      return rng.pick(
        listOf("Municipal Councilor", "Senior Civil Servant", "State Legislator", "Policy Advisor")
      )
    }
    val pool = when (tier) {
      BackgroundTier.IMPOVERISHED -> listOf("Factory Worker", "Delivery Rider", "Farm Worker", "Street Vendor", "Cleaner")
      BackgroundTier.WORKING_CLASS -> listOf("Electrician", "Retail Supervisor", "Bus Driver", "Mechanic", "Care Aide")
      BackgroundTier.MIDDLE_CLASS -> listOf("School Teacher", "Accountant", "Software Engineer", "Registered Nurse", "Bank Officer")
      BackgroundTier.AFFLUENT -> listOf("Surgeon", "University Professor", "Corporate Counsel", "Principal Architect", "VP of Operations")
      BackgroundTier.WEALTHY -> listOf("Managing Partner", "Tech Executive", "Investment Director", "Industrialist", "Real Estate Developer")
    }
    return rng.pick(pool)
  }

  private fun evaluateMortality(
    newAge: Int,
    newHealth: Int,
    difficulty: Difficulty,
    rng: DeterministicRng,
  ): Boolean {
    if (newHealth <= 0) return true
    if (newAge < 70) return false

    val baseProb = when {
      newAge < 80 -> 0.008
      newAge < 90 -> 0.035
      newAge < 100 -> 0.14
      newAge < 110 -> 0.35
      else -> 0.75
    }
    val healthRiskFactor = ((100 - newHealth).coerceAtLeast(10) / 50.0).coerceIn(0.4, 2.2)
    val difficultyFactor = 1.0 + difficulty.healthDecayBonus * 0.15
    val probability = (baseProb * healthRiskFactor * difficultyFactor).coerceIn(0.0, 0.98)
    return rng.chance(probability)
  }
}
