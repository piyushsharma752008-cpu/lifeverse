package com.lifeverse.core.engine

import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.NpcDetail
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SocialPost
import kotlin.math.roundToLong

/**
 * Pure-Kotlin social, family, and independent NPC life simulation engine:
 * maintains rich [NpcDetail] profiles, ages NPC careers/wealth/marriages/births/mortality,
 * processes estate inheritance payouts, and executes interactive player social actions.
 */
class RelationshipAndNpcEngine {

  data class AnnualNpcTickOutcome(
    val updatedPlayer: Character,
    val updatedRelationships: List<RelationshipRecord>,
    val updatedNpcDetails: List<NpcDetail>,
    val newEvents: List<LifeEventRecord>,
    val newSocialPosts: List<SocialPost>,
    val nextSequenceNo: Long,
  )

  /**
   * Ensures every [RelationshipRecord] has a corresponding [NpcDetail] profile.
   */
  fun ensureNpcDetails(
    relationships: List<RelationshipRecord>,
    existingDetails: List<NpcDetail>,
    player: Character,
    country: CountryConfig,
    currentYear: Int,
    rng: DeterministicRng,
  ): List<NpcDetail> {
    val existingById = existingDetails.associateBy { it.characterId }.toMutableMap()
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)

    for (rel in relationships) {
      if (rel.targetCharId !in existingById) {
        val gender = inferGenderFromName(rel.targetName, country, rng)
        val baseIncomeUsd = estimateIncomeUsdForOccupation(rel.targetOccupation, rel.targetAge, player.backgroundTier)
        val annualIncome = (baseIncomeUsd * exchange).roundToLong()
        val workingYears = (rel.targetAge - 22).coerceIn(0, 42)
        val tierMultiplier = when (player.backgroundTier) {
          BackgroundTier.IMPOVERISHED -> 0.25
          BackgroundTier.WORKING_CLASS -> 0.65
          BackgroundTier.MIDDLE_CLASS -> 1.15
          BackgroundTier.AFFLUENT -> 2.8
          BackgroundTier.WEALTHY -> 8.5
        }
        val netWorth = if (rel.targetAge < 18) {
          0L
        } else {
          ((annualIncome * workingYears * 0.14 * tierMultiplier) + (4_000.0 * exchange * tierMultiplier)).roundToLong()
        }
        val marital = when {
          rel.relationType == RelationshipType.PARENT || rel.relationType == RelationshipType.SPOUSE -> MaritalStatus.MARRIED
          rel.relationType == RelationshipType.PARTNER -> MaritalStatus.DATING
          rel.targetAge < 22 -> MaritalStatus.SINGLE
          else -> MaritalStatus.SINGLE
        }
        existingById[rel.targetCharId] = NpcDetail(
          characterId = rel.targetCharId,
          fullName = rel.targetName,
          gender = gender,
          birthYear = currentYear - rel.targetAge,
          age = rel.targetAge,
          isAlive = rel.targetAlive,
          countryId = country.id,
          cityId = player.cityId,
          occupationTitle = rel.targetOccupation,
          annualIncome = annualIncome,
          netWorth = netWorth,
          maritalStatus = marital,
          lifeGoal = rng.pick(LIFE_GOALS),
          personalitySummary = rng.pick(PERSONALITY_SUMMARIES),
          lastLifeUpdate = if (rel.targetAlive) "Settled in ${country.findCity(player.cityId).name}" else "Passed away",
        )
      }
    }
    return existingById.values.toList()
  }

  /**
   * Advances all living NPCs by 1 year: evolves careers, salaries, net worth, marriages,
   * births, retirements, mortality, and estate inheritance payouts to the player.
   */
  fun processAnnualNpcLives(
    snapshot: GameSnapshot,
    countryRepository: CountryRepository,
    rng: DeterministicRng,
  ): AnnualNpcTickOutcome {
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val difficulty = snapshot.world.difficulty
    val macroCycle = snapshot.countryState.macroCycle

    val syncedDetails = ensureNpcDetails(
      relationships = snapshot.relationships,
      existingDetails = snapshot.npcDetails,
      player = snapshot.player,
      country = country,
      currentYear = date.year,
      rng = rng,
    ).associateBy { it.characterId }.toMutableMap()

    var updatedPlayer = snapshot.player
    val events = mutableListOf<LifeEventRecord>()
    val posts = mutableListOf<SocialPost>()
    var seq = snapshot.world.nextSequenceNo
    var nextPostId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L

    val livingParentCount = snapshot.relationships.count { it.targetAlive && it.relationType == RelationshipType.PARENT }
    val livingSiblingCount = snapshot.relationships.count { it.targetAlive && it.relationType == RelationshipType.SIBLING }

    val updatedRelationships = snapshot.relationships.map { rel ->
      if (!rel.targetAlive) {
        rel
      } else {
        val nextAge = rel.targetAge + 1
        val detail = syncedDetails.getValue(rel.targetCharId)
        val npcCountry = if (detail.countryId == country.id) country else countryRepository.findCountry(detail.countryId)

        val mortalityChance = when {
          nextAge < 68 -> 0.0
          nextAge < 78 -> 0.012
          nextAge < 88 -> 0.045
          nextAge < 98 -> 0.15
          else -> 0.42
        } * (1.0 + difficulty.healthDecayBonus * 0.1)

        if (rng.chance(mortalityChance.coerceAtMost(0.95))) {
          val inheritance = computeInheritanceLocal(
            rel = rel,
            detail = detail,
            npcCountry = npcCountry,
            playerCountry = country,
            livingParentCount = livingParentCount,
            livingSiblingCount = livingSiblingCount,
          )
          if (inheritance > 0L && updatedPlayer.isAlive) {
            updatedPlayer = updatedPlayer.copy(cash = updatedPlayer.cash + inheritance)
          }
          if (rel.relationType == RelationshipType.SPOUSE && updatedPlayer.isAlive) {
            updatedPlayer = updatedPlayer.copy(maritalStatus = MaritalStatus.WIDOWED)
          }
          if (rel.relationType in setOf(RelationshipType.PARENT, RelationshipType.SPOUSE, RelationshipType.CHILD, RelationshipType.SIBLING) &&
            updatedPlayer.isAlive
          ) {
            updatedPlayer = updatedPlayer.copy(
              happiness = (updatedPlayer.happiness - 7).coerceIn(0, 100),
              stress = (updatedPlayer.stress + 5).coerceIn(0, 100),
            )
          }

          val inheritanceNote = if (inheritance > 0L) {
            " Inherited ${country.currency.format(inheritance)} from their estate."
          } else {
            ""
          }
          events.add(
            LifeEventRecord(
              id = seq,
              sequenceNo = seq++,
              year = date.year,
              month = date.month,
              day = date.day,
              category = EventCategory.RELATIONSHIP,
              title = "Loss in the Family: ${rel.targetName}",
              description = "Your ${rel.relationType.label.lowercase()} ${rel.targetName} passed away at age $nextAge.$inheritanceNote",
              deltaSummary = if (inheritance > 0L) "Cash +${country.currency.format(inheritance)}" else "",
              isMajor = rel.relationType == RelationshipType.PARENT || rel.relationType == RelationshipType.SPOUSE || rel.relationType == RelationshipType.CHILD,
            )
          )

          syncedDetails[rel.targetCharId] = detail.copy(
            age = nextAge,
            isAlive = false,
            occupationTitle = "Deceased",
            annualIncome = 0L,
            lastLifeUpdate = "Passed away at age $nextAge",
          )
          rel.copy(
            targetAge = nextAge,
            targetOccupation = "Deceased",
            targetAlive = false,
            isActive = false,
          )
        } else {
          // Evolve living NPC life independently
          var nextOccupation = evolveNpcOccupation(rel, detail, nextAge, npcCountry, rng)
          var nextIncome = detail.annualIncome
          var nextMarital = detail.maritalStatus
          var lifeUpdate = detail.lastLifeUpdate

          val exchange = npcCountry.currency.usdExchangeRate.coerceAtLeast(0.5)
          if (nextAge in 22 until npcCountry.retirementAge && nextIncome == 0L) {
            nextIncome = (estimateIncomeUsdForOccupation(nextOccupation, nextAge, updatedPlayer.backgroundTier) * exchange).roundToLong()
          } else if (nextAge == npcCountry.retirementAge) {
            nextOccupation = "Retired"
            nextIncome = (nextIncome * 0.45).roundToLong()
            lifeUpdate = "Retired after a full career"
          } else if (nextIncome > 0L && nextAge < npcCountry.retirementAge) {
            val growth = when (macroCycle) {
              MacroCycle.EXPANSION -> 0.055
              MacroCycle.STEADY -> 0.035
              MacroCycle.SLOWDOWN -> 0.015
              MacroCycle.RECESSION -> 0.0
            }
            nextIncome = (nextIncome * (1.0 + growth)).roundToLong()
            if (rng.chance(0.08) && rel.relationType != RelationshipType.PARENT) {
              nextIncome = (nextIncome * 1.15).roundToLong()
              lifeUpdate = "Earned a career promotion ($nextOccupation)"
            }
          }

          // Independent marriage / birth updates for siblings, friends, colleagues
          if (rel.relationType in setOf(RelationshipType.SIBLING, RelationshipType.FRIEND, RelationshipType.COLLEAGUE)) {
            if (nextMarital == MaritalStatus.SINGLE && nextAge in 24..38 && rng.chance(0.09)) {
              nextMarital = MaritalStatus.MARRIED
              lifeUpdate = "Got married this year"
              posts.add(
                SocialPost(
                  id = nextPostId++,
                  authorCharId = rel.targetCharId,
                  authorName = rel.targetName,
                  handle = "@${rel.targetName.lowercase().replace(" ", "")}",
                  year = date.year,
                  month = date.month,
                  content = "So excited to celebrate our wedding! Feeling grateful for family and friends.",
                  likes = rng.nextInt(30, 140),
                  reposts = rng.nextInt(1, 10),
                  isPlayerPost = false,
                )
              )
            } else if (nextMarital == MaritalStatus.MARRIED && nextAge in 25..42 && rng.chance(0.08)) {
              lifeUpdate = "Welcomed a new baby into the family"
              posts.add(
                SocialPost(
                  id = nextPostId++,
                  authorCharId = rel.targetCharId,
                  authorName = rel.targetName,
                  handle = "@${rel.targetName.lowercase().replace(" ", "")}",
                  year = date.year,
                  month = date.month,
                  content = "Welcomed a healthy little one to the family this year!",
                  likes = rng.nextInt(45, 190),
                  reposts = rng.nextInt(2, 12),
                  isPlayerPost = false,
                )
              )
            }
          }

          val savingsRate = if (nextAge >= npcCountry.retirementAge) -0.02 else 0.14
          val netWorthDelta = (nextIncome * savingsRate).roundToLong()
          val nextNetWorth = (detail.netWorth + netWorthDelta).coerceAtLeast(0L)

          syncedDetails[rel.targetCharId] = detail.copy(
            age = nextAge,
            occupationTitle = nextOccupation,
            annualIncome = nextIncome,
            netWorth = nextNetWorth,
            maritalStatus = nextMarital,
            lastLifeUpdate = lifeUpdate,
          )

          val isIncarcerated = snapshot.prisonState.isIncarcerated
          val prisonClosenessPenalty = if (isIncarcerated && rel.relationType in setOf(RelationshipType.SPOUSE, RelationshipType.PARTNER, RelationshipType.CHILD, RelationshipType.FRIEND)) {
            -rng.nextInt(3, 7)
          } else {
            0
          }
          val prisonDramaBump = if (isIncarcerated && rel.relationType in setOf(RelationshipType.SPOUSE, RelationshipType.PARTNER)) 5 else 0
          val closenessDrift = rng.nextInt(-1, 2) + prisonClosenessPenalty
          val updatedCloseness = (rel.closeness + closenessDrift).coerceIn(0, 100)
          val updatedRomance = if (isIncarcerated && rel.romance > 0) (rel.romance - 6).coerceIn(0, 100) else rel.romance

          rel.copy(
            targetAge = nextAge,
            targetOccupation = nextOccupation,
            closeness = updatedCloseness,
            romance = updatedRomance,
            drama = (rel.drama + prisonDramaBump).coerceIn(0, 100),
          )
        }
      }
    }

    return AnnualNpcTickOutcome(
      updatedPlayer = updatedPlayer,
      updatedRelationships = updatedRelationships,
      updatedNpcDetails = syncedDetails.values.toList(),
      newEvents = events,
      newSocialPosts = posts,
      nextSequenceNo = seq,
    )
  }

  /**
   * Executes an interactive social action ([interaction]) with the NPC identified by [targetCharId].
   */
  fun interactWithNpc(
    snapshot: GameSnapshot,
    targetCharId: Long,
    interaction: NpcInteractionType,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val date = snapshot.world.currentDate
    val age = player.ageAt(date)
    val country = snapshot.countryConfig
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)

    val syncedDetails = ensureNpcDetails(
      relationships = snapshot.relationships,
      existingDetails = snapshot.npcDetails,
      player = player,
      country = country,
      currentYear = date.year,
      rng = rng,
    ).toMutableList()

    // Adopt Child can work even when targeting the player's own family or an existing partner/spouse
    if (interaction == NpcInteractionType.ADOPT_CHILD) {
      if (age < 21) {
        return EngineActionResult(snapshot, null, "Must be at least 21 years old to adopt a child.", success = false)
      }
      val adoptionFee = (1_500.0 * exchange).roundToLong().coerceAtLeast(500L)
      if (player.cash < adoptionFee) {
        return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "Adoption legal & agency fees require ${country.currency.formatExact(adoptionFee)}.",
          success = false,
        )
      }
      val childAge = rng.nextInt(1, 6)
      val childGender = if (rng.chance(0.5)) Gender.FEMALE else Gender.MALE
      val childName = generateChildFullName(player.fullName, childGender, country, rng)
      val newCharId = nextAvailableCharId(player.id, snapshot.relationships, syncedDetails)
      val newRelId = (snapshot.relationships.maxOfOrNull { it.id } ?: 0L) + 1L
      val childRel = RelationshipRecord(
        id = newRelId,
        sourceCharId = player.id,
        targetCharId = newCharId,
        targetName = childName,
        targetAge = childAge,
        targetOccupation = if (childAge < 6) "Child" else "${country.primarySchoolLabel} Student",
        relationType = RelationshipType.CHILD,
        closeness = rng.nextInt(78, 94),
        trust = rng.nextInt(75, 92),
        romance = 0,
        drama = 4,
        startedYear = date.year,
        isActive = true,
        targetAlive = true,
      )
      val childDetail = NpcDetail(
        characterId = newCharId,
        fullName = childName,
        gender = childGender,
        birthYear = date.year - childAge,
        age = childAge,
        isAlive = true,
        countryId = country.id,
        cityId = player.cityId,
        occupationTitle = childRel.targetOccupation,
        annualIncome = 0L,
        netWorth = 0L,
        maritalStatus = MaritalStatus.SINGLE,
        lifeGoal = rng.pick(LIFE_GOALS),
        personalitySummary = "Curious, resilient, and energetic",
        lastLifeUpdate = "Joined ${player.fullName}'s family",
      )
      val updatedPlayer = player.copy(
        cash = player.cash - adoptionFee,
        happiness = (player.happiness + 10).coerceIn(0, 100),
        karma = (player.karma + 6).coerceIn(0, 100),
      )
      val seqNo = snapshot.world.nextSequenceNo
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.RELATIONSHIP,
        title = "Adopted $childName",
        description = "${player.fullName} adopted $childName (age $childAge)!",
        deltaSummary = "Happiness +10, Cash -${country.currency.format(adoptionFee)}",
        isMajor = true,
      )
      val post = buildPlayerSocialPost(snapshot, player, "Welcomed our wonderful adopted child $childName home!", date, rng)
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = updatedPlayer,
          relationships = snapshot.relationships + childRel,
          npcDetails = syncedDetails + childDetail,
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
          socialPosts = (snapshot.socialPosts + post).takeLast(50),
        ),
        loggedEvent = event,
        feedbackMessage = "Welcomed $childName into your family!",
        success = true,
      )
    }

    val relIndex = snapshot.relationships.indexOfFirst {
      it.targetCharId == targetCharId || it.id == targetCharId
    }
    if (relIndex < 0) {
      return EngineActionResult(snapshot, null, "Relationship record not found.", success = false)
    }
    val rel = snapshot.relationships[relIndex]
    if (!rel.targetAlive) {
      return EngineActionResult(snapshot, null, "${rel.targetName} has passed away.", success = false)
    }

    val detailIndex = syncedDetails.indexOfFirst { it.characterId == targetCharId }
    val detail = syncedDetails[detailIndex]

    var updatedPlayer = player
    var updatedRel = rel
    var updatedDetail = detail
    val extraRelationships = mutableListOf<RelationshipRecord>()
    val extraDetails = mutableListOf<NpcDetail>()
    val newPosts = mutableListOf<SocialPost>()
    var cost = 0L
    var isMajor = false
    val title: String
    val description: String

    when (interaction) {
      NpcInteractionType.CHAT -> {
        val gain = rng.nextInt(3, 6)
        updatedRel = rel.copy(closeness = (rel.closeness + gain).coerceIn(0, 100), isActive = true)
        updatedPlayer = player.copy(happiness = (player.happiness + 2).coerceIn(0, 100))
        title = "Caught Up with ${rel.targetName}"
        description = "Had a warm conversation with ${rel.targetName}."
      }
      NpcInteractionType.DEEP_TALK -> {
        if (age < 10) return EngineActionResult(snapshot, null, "Too young for a deep heart-to-heart.", success = false)
        updatedRel = rel.copy(
          closeness = (rel.closeness + rng.nextInt(5, 9)).coerceIn(0, 100),
          trust = (rel.trust + rng.nextInt(4, 8)).coerceIn(0, 100),
          drama = (rel.drama - 3).coerceIn(0, 100),
          isActive = true,
        )
        updatedPlayer = player.copy(
          happiness = (player.happiness + 3).coerceIn(0, 100),
          stress = (player.stress - 2).coerceIn(0, 100),
          traits = player.traits.copy(empathy = player.traits.empathy + 1).clamped(),
        )
        title = "Heart-to-Heart with ${rel.targetName}"
        description = "Shared honest life reflections with ${rel.targetName}, strengthening mutual trust."
      }
      NpcInteractionType.GIFT -> {
        cost = (45.0 * exchange).roundToLong().coerceAtLeast(10L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} for a thoughtful gift.", success = false)
        }
        val romanceBoost = if (rel.relationType == RelationshipType.PARTNER || rel.relationType == RelationshipType.SPOUSE) 5 else 0
        updatedRel = rel.copy(
          closeness = (rel.closeness + rng.nextInt(7, 12)).coerceIn(0, 100),
          trust = (rel.trust + rng.nextInt(3, 6)).coerceIn(0, 100),
          romance = (rel.romance + romanceBoost).coerceIn(0, 100),
        )
        updatedPlayer = player.copy(cash = player.cash - cost, happiness = (player.happiness + 3).coerceIn(0, 100))
        title = "Sent Gift to ${rel.targetName}"
        description = "Surprised ${rel.targetName} with a thoughtful gift."
      }
      NpcInteractionType.DATE -> {
        if (age < 16) return EngineActionResult(snapshot, null, "Must be 16+ to go on a date.", success = false)
        if (rel.relationType !in setOf(RelationshipType.FRIEND, RelationshipType.PARTNER, RelationshipType.SPOUSE)) {
          return EngineActionResult(snapshot, null, "Cannot go on a romantic date with ${rel.relationType.label}.", success = false)
        }
        cost = (65.0 * exchange).roundToLong().coerceAtLeast(15L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} for a date.", success = false)
        }
        val nextType = if (rel.relationType == RelationshipType.FRIEND && rel.closeness >= 45) {
          RelationshipType.PARTNER
        } else {
          rel.relationType
        }
        val nextPlayerMarital = if (nextType == RelationshipType.PARTNER && player.maritalStatus == MaritalStatus.SINGLE) {
          MaritalStatus.DATING
        } else {
          player.maritalStatus
        }
        updatedRel = rel.copy(
          relationType = nextType,
          closeness = (rel.closeness + rng.nextInt(6, 10)).coerceIn(0, 100),
          romance = (rel.romance + rng.nextInt(10, 16)).coerceIn(0, 100),
          trust = (rel.trust + 3).coerceIn(0, 100),
          isActive = true,
        )
        updatedDetail = detail.copy(
          maritalStatus = if (nextType == RelationshipType.PARTNER && detail.maritalStatus == MaritalStatus.SINGLE) MaritalStatus.DATING else detail.maritalStatus,
        )
        updatedPlayer = player.copy(
          cash = player.cash - cost,
          happiness = (player.happiness + 5).coerceIn(0, 100),
          stress = (player.stress - 3).coerceIn(0, 100),
          maritalStatus = nextPlayerMarital,
        )
        title = "Date with ${rel.targetName}"
        description = if (nextType == RelationshipType.PARTNER && rel.relationType == RelationshipType.FRIEND) {
          "Went out with ${rel.targetName} — sparks flew and you became official partners!"
        } else {
          "Spent a memorable evening out with ${rel.targetName}."
        }
      }
      NpcInteractionType.PROPOSE_MARRIAGE -> {
        if (age < 18) return EngineActionResult(snapshot, null, "Must be 18+ to propose marriage.", success = false)
        if (player.maritalStatus == MaritalStatus.MARRIED) {
          return EngineActionResult(snapshot, null, "Already married.", success = false)
        }
        if (rel.relationType != RelationshipType.PARTNER &&
          !(rel.relationType == RelationshipType.FRIEND && rel.closeness >= 75 && rel.romance >= 60)
        ) {
          return EngineActionResult(snapshot, null, "Build a romantic partnership before proposing marriage.", success = false)
        }
        if (rel.closeness < 60 || rel.romance < 55) {
          return EngineActionResult(snapshot, null, "${rel.targetName} wants deeper closeness (60+) and romance (55+) before marriage.", success = false)
        }
        cost = (450.0 * exchange).roundToLong().coerceAtLeast(100L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} for ring & ceremony.", success = false)
        }
        updatedRel = rel.copy(
          relationType = RelationshipType.SPOUSE,
          closeness = (rel.closeness + 10).coerceIn(0, 100),
          romance = (rel.romance + 10).coerceIn(0, 100),
          trust = (rel.trust + 8).coerceIn(0, 100),
          isActive = true,
        )
        updatedDetail = detail.copy(
          maritalStatus = MaritalStatus.MARRIED,
          lastLifeUpdate = "Married ${player.fullName}",
        )
        updatedPlayer = player.copy(
          cash = player.cash - cost,
          maritalStatus = MaritalStatus.MARRIED,
          happiness = (player.happiness + 14).coerceIn(0, 100),
        )
        isMajor = true
        title = "Married ${rel.targetName}!"
        description = "${player.fullName} and ${rel.targetName} got married in ${country.findCity(player.cityId).name}!"
        newPosts.add(buildPlayerSocialPost(snapshot, player, "Just got married to ${rel.targetName}! Over the moon.", date, rng))
      }
      NpcInteractionType.HAVE_CHILD -> {
        if (age < 18) return EngineActionResult(snapshot, null, "Must be 18+ to have a child.", success = false)
        val validPartner = rel.relationType == RelationshipType.SPOUSE ||
          (rel.relationType == RelationshipType.PARTNER && rel.closeness >= 70)
        if (!validPartner) {
          return EngineActionResult(snapshot, null, "Can only have a child with a spouse or committed partner (closeness 70+).", success = false)
        }
        val childGender = if (rng.chance(0.5)) Gender.FEMALE else Gender.MALE
        val childName = generateChildFullName(player.fullName, childGender, country, rng)
        val newCharId = nextAvailableCharId(player.id, snapshot.relationships, syncedDetails)
        val newRelId = (snapshot.relationships.maxOfOrNull { it.id } ?: 0L) + 1L
        val babyRel = RelationshipRecord(
          id = newRelId,
          sourceCharId = player.id,
          targetCharId = newCharId,
          targetName = childName,
          targetAge = 0,
          targetOccupation = "Infant",
          relationType = RelationshipType.CHILD,
          closeness = rng.nextInt(88, 98),
          trust = 90,
          romance = 0,
          drama = 2,
          startedYear = date.year,
          isActive = true,
          targetAlive = true,
        )
        val babyDetail = NpcDetail(
          characterId = newCharId,
          fullName = childName,
          gender = childGender,
          birthYear = date.year,
          age = 0,
          isAlive = true,
          countryId = country.id,
          cityId = player.cityId,
          occupationTitle = "Infant",
          annualIncome = 0L,
          netWorth = 0L,
          maritalStatus = MaritalStatus.SINGLE,
          lifeGoal = rng.pick(LIFE_GOALS),
          personalitySummary = "Bright-eyed newborn",
          lastLifeUpdate = "Born in ${date.year}",
        )
        extraRelationships.add(babyRel)
        extraDetails.add(babyDetail)
        updatedRel = rel.copy(closeness = (rel.closeness + 6).coerceIn(0, 100))
        updatedDetail = detail.copy(lastLifeUpdate = "Welcomed baby $childName")
        updatedPlayer = player.copy(
          happiness = (player.happiness + 12).coerceIn(0, 100),
          stress = (player.stress + 6).coerceIn(0, 100),
        )
        isMajor = true
        title = "Welcomed Baby $childName!"
        description = "${player.fullName} and ${rel.targetName} welcomed a newborn child, $childName!"
        newPosts.add(buildPlayerSocialPost(snapshot, player, "Overjoyed to welcome baby $childName into the world!", date, rng))
      }
      NpcInteractionType.ADOPT_CHILD -> error("Handled above")
      NpcInteractionType.MEND_FENCES -> {
        val nextDrama = (rel.drama - 18).coerceIn(0, 100)
        val nextType = if (rel.relationType == RelationshipType.RIVAL && nextDrama <= 25) {
          RelationshipType.FRIEND
        } else {
          rel.relationType
        }
        updatedRel = rel.copy(
          relationType = nextType,
          drama = nextDrama,
          trust = (rel.trust + 7).coerceIn(0, 100),
          closeness = (rel.closeness + 6).coerceIn(0, 100),
          isActive = true,
        )
        updatedPlayer = player.copy(
          happiness = (player.happiness + 4).coerceIn(0, 100),
          stress = (player.stress - 4).coerceIn(0, 100),
          karma = (player.karma + 2).coerceIn(0, 100),
        )
        title = "Mended Fences with ${rel.targetName}"
        description = if (nextType == RelationshipType.FRIEND && rel.relationType == RelationshipType.RIVAL) {
          "Cleared the air with ${rel.targetName} — turned rivalry into friendship."
        } else {
          "Had an open conversation that eased tensions with ${rel.targetName}."
        }
      }
      NpcInteractionType.FIRST_DATE -> {
        if (age < 16) return EngineActionResult(snapshot, null, "Must be 16+ to go on a first date.", success = false)
        if (rel.relationType != RelationshipType.FRIEND && rel.relationType != RelationshipType.COLLEAGUE) {
          return EngineActionResult(snapshot, null, "First Date applies to friends or colleagues you want to court.", success = false)
        }
        cost = (55.0 * exchange).roundToLong().coerceAtLeast(15L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} for a memorable first date.", success = false)
        }
        val sparkChance = (0.45 + player.traits.charisma / 220.0 + snapshot.fameProfile.fameScore / 260.0).coerceIn(0.40, 0.94)
        val clicked = rng.chance(sparkChance)
        val nextType = if (clicked) RelationshipType.PARTNER else rel.relationType
        updatedRel = rel.copy(
          relationType = nextType,
          closeness = (rel.closeness + if (clicked) 12 else 5).coerceIn(0, 100),
          romance = (rel.romance + if (clicked) 22 else 8).coerceIn(0, 100),
          trust = (rel.trust + 4).coerceIn(0, 100),
          isActive = true,
        )
        updatedDetail = detail.copy(
          maritalStatus = if (clicked && detail.maritalStatus == MaritalStatus.SINGLE) MaritalStatus.DATING else detail.maritalStatus,
          memoriesSummary = "${date.year}: First date (${if (clicked) "instant chemistry" else "friendly evening"})",
        )
        updatedPlayer = player.copy(
          cash = player.cash - cost,
          happiness = (player.happiness + if (clicked) 8 else 3).coerceIn(0, 100),
          maritalStatus = if (clicked && player.maritalStatus == MaritalStatus.SINGLE) MaritalStatus.DATING else player.maritalStatus,
        )
        isMajor = clicked
        title = if (clicked) "Romantic Spark on First Date!" else "First Date with ${rel.targetName}"
        description = if (clicked) {
          "Went on a magical first date with ${rel.targetName} — you are officially dating!"
        } else {
          "Had a pleasant coffee date with ${rel.targetName}; chemistry is still warming up."
        }
      }
      NpcInteractionType.ANNIVERSARY_CELEBRATION -> {
        if (rel.relationType != RelationshipType.PARTNER && rel.relationType != RelationshipType.SPOUSE) {
          return EngineActionResult(snapshot, null, "Celebrate anniversaries with a partner or spouse.", success = false)
        }
        cost = (120.0 * exchange).roundToLong().coerceAtLeast(30L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} for an anniversary celebration.", success = false)
        }
        updatedRel = rel.copy(
          closeness = (rel.closeness + 10).coerceIn(0, 100),
          romance = (rel.romance + 12).coerceIn(0, 100),
          trust = (rel.trust + 8).coerceIn(0, 100),
          drama = (rel.drama - 6).coerceIn(0, 100),
        )
        updatedDetail = detail.copy(memoriesSummary = "${date.year}: Celebrated unforgettable anniversary")
        updatedPlayer = player.copy(
          cash = player.cash - cost,
          happiness = (player.happiness + 8).coerceIn(0, 100),
          stress = (player.stress - 5).coerceIn(0, 100),
        )
        isMajor = true
        title = "Anniversary with ${rel.targetName}"
        description = "Celebrated your relationship milestones with ${rel.targetName}, deepening romance and trust."
      }
      NpcInteractionType.COUPLES_THERAPY -> {
        if (rel.relationType != RelationshipType.PARTNER && rel.relationType != RelationshipType.SPOUSE) {
          return EngineActionResult(snapshot, null, "Couples therapy applies to partners or spouses.", success = false)
        }
        cost = (180.0 * exchange).roundToLong().coerceAtLeast(45L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} for counseling sessions.", success = false)
        }
        updatedRel = rel.copy(
          drama = (rel.drama - 24).coerceIn(0, 100),
          trust = (rel.trust + 10).coerceIn(0, 100),
          closeness = (rel.closeness + 8).coerceIn(0, 100),
          romance = (rel.romance + 5).coerceIn(0, 100),
        )
        updatedDetail = detail.copy(memoriesSummary = "${date.year}: Worked through challenges in couples therapy")
        updatedPlayer = player.copy(
          cash = player.cash - cost,
          happiness = (player.happiness + 6).coerceIn(0, 100),
          stress = (player.stress - 6).coerceIn(0, 100),
        )
        title = "Couples Counseling with ${rel.targetName}"
        description = "Opened honest communication channels with ${rel.targetName} and repaired trust."
      }
      NpcInteractionType.FAMILY_CELEBRATION -> {
        cost = (150.0 * exchange).roundToLong().coerceAtLeast(35L)
        if (player.cash < cost) {
          return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)} to host a family celebration.", success = false)
        }
        updatedRel = rel.copy(closeness = (rel.closeness + 8).coerceIn(0, 100), drama = (rel.drama - 6).coerceIn(0, 100))
        updatedDetail = detail.copy(memoriesSummary = "${date.year}: Joined family milestone celebration")
        updatedPlayer = player.copy(
          cash = player.cash - cost,
          happiness = (player.happiness + 7).coerceIn(0, 100),
          karma = (player.karma + 3).coerceIn(0, 100),
        )
        isMajor = true
        title = "Family Birthday & Milestone Celebration"
        description = "Hosted a joyful family gathering centered around ${rel.targetName}, lifting spirits across the household."
      }
      NpcInteractionType.RESOLVE_DISPUTE -> {
        updatedRel = rel.copy(
          drama = (rel.drama - 22).coerceIn(0, 100),
          trust = (rel.trust + 8).coerceIn(0, 100),
          closeness = (rel.closeness + 5).coerceIn(0, 100),
          isActive = true,
        )
        updatedDetail = detail.copy(memoriesSummary = "${date.year}: Settled family/personal dispute")
        updatedPlayer = player.copy(
          happiness = (player.happiness + 4).coerceIn(0, 100),
          stress = (player.stress - 6).coerceIn(0, 100),
          karma = (player.karma + 3).coerceIn(0, 100),
        )
        title = "Dispute Resolved with ${rel.targetName}"
        description = "Mediated long-standing friction with ${rel.targetName}, clearing future resentment."
      }
      NpcInteractionType.BREAK_UP -> {
        if (rel.relationType != RelationshipType.PARTNER && rel.relationType != RelationshipType.SPOUSE) {
          return EngineActionResult(snapshot, null, "Can only break up or divorce from a Partner or Spouse.", success = false)
        }
        val wasSpouse = rel.relationType == RelationshipType.SPOUSE
        val divorceSettlement = if (wasSpouse) {
          val assetBase = (player.cash + player.savings).coerceAtLeast(0L)
          (assetBase * 0.25).roundToLong().coerceAtLeast(0L)
        } else {
          0L
        }
        val cashDeduct = minOf(player.cash, divorceSettlement)
        val remainingSettlement = divorceSettlement - cashDeduct
        val savingsDeduct = minOf(player.savings, remainingSettlement)
        updatedRel = rel.copy(
          isActive = false,
          romance = 0,
          drama = (rel.drama + 20).coerceIn(0, 100),
        )
        updatedDetail = detail.copy(
          maritalStatus = if (wasSpouse) MaritalStatus.DIVORCED else MaritalStatus.SINGLE,
          lastLifeUpdate = if (wasSpouse) "Divorced in ${date.year}" else "Separated in ${date.year}",
          memoriesSummary = if (wasSpouse) "${date.year}: Finalized divorce (${country.currency.format(divorceSettlement)} settlement)" else "${date.year}: Ended dating relationship",
        )
        updatedPlayer = player.copy(
          cash = player.cash - cashDeduct,
          savings = player.savings - savingsDeduct,
          maritalStatus = if (wasSpouse) MaritalStatus.DIVORCED else MaritalStatus.SINGLE,
          happiness = (player.happiness - 10).coerceIn(0, 100),
          stress = (player.stress + 10).coerceIn(0, 100),
        )
        isMajor = wasSpouse
        title = if (wasSpouse) "Divorced ${rel.targetName}" else "Broke Up with ${rel.targetName}"
        description = if (wasSpouse) {
          val settleNote = if (divorceSettlement > 0L) " Marital asset split transferred ${country.currency.format(divorceSettlement)}." else ""
          "Finalized divorce proceedings with ${rel.targetName}.$settleNote"
        } else {
          "Parted ways amicably with ${rel.targetName}."
        }
      }
    }

    val finalRelationships = snapshot.relationships.toMutableList().apply {
      set(relIndex, updatedRel)
      addAll(extraRelationships)
    }
    syncedDetails[detailIndex] = updatedDetail
    val finalDetails = syncedDetails + extraDetails

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.RELATIONSHIP,
      title = title,
      description = description,
      deltaSummary = if (cost > 0L) "Cash -${country.currency.format(cost)}" else "",
      isMajor = isMajor,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      relationships = finalRelationships,
      npcDetails = finalDetails,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      socialPosts = (snapshot.socialPosts + newPosts).takeLast(50),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = description,
      success = true,
    )
  }

  /**
   * Introduces a brand-new localized NPC of type [relationType] (`FRIEND`, `PARTNER`, `COLLEAGUE`, or `RIVAL`).
   */
  fun meetNewPerson(
    snapshot: GameSnapshot,
    relationType: RelationshipType = RelationshipType.FRIEND,
  ): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val effectiveType = when (relationType) {
      RelationshipType.FRIEND,
      RelationshipType.PARTNER,
      RelationshipType.COLLEAGUE,
      RelationshipType.RIVAL,
      -> relationType
      else -> RelationshipType.FRIEND
    }

    val date = snapshot.world.currentDate
    val playerAge = player.ageAt(date)
    if (effectiveType == RelationshipType.PARTNER && playerAge < 16) {
      return EngineActionResult(snapshot, null, "Must be at least 16 years old to start dating.", success = false)
    }

    val country = snapshot.countryConfig
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val gender = rng.pick(Gender.entries)
    val fullName = generateFullName(gender, country, rng)
    val npcAge = (playerAge + rng.nextInt(-4, 5)).coerceAtLeast(if (playerAge < 12) 4 else 18)
    val occupation = when {
      npcAge < 18 -> "${country.secondarySchoolLabel} Student"
      effectiveType == RelationshipType.COLLEAGUE && player.occupationId != null -> player.occupationTitle
      else -> rng.pick(ADULT_OCCUPATIONS)
    }

    val newCharId = nextAvailableCharId(player.id, snapshot.relationships, snapshot.npcDetails)
    val newRelId = (snapshot.relationships.maxOfOrNull { it.id } ?: 0L) + 1L
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val annualIncome = (estimateIncomeUsdForOccupation(occupation, npcAge, BackgroundTier.MIDDLE_CLASS) * exchange).roundToLong()

    val newRel = RelationshipRecord(
      id = newRelId,
      sourceCharId = player.id,
      targetCharId = newCharId,
      targetName = fullName,
      targetAge = npcAge,
      targetOccupation = occupation,
      relationType = effectiveType,
      closeness = when (effectiveType) {
        RelationshipType.RIVAL -> rng.nextInt(15, 30)
        RelationshipType.PARTNER -> rng.nextInt(55, 75)
        else -> rng.nextInt(45, 68)
      },
      trust = if (effectiveType == RelationshipType.RIVAL) rng.nextInt(10, 28) else rng.nextInt(50, 75),
      romance = if (effectiveType == RelationshipType.PARTNER) rng.nextInt(52, 74) else 0,
      drama = if (effectiveType == RelationshipType.RIVAL) rng.nextInt(50, 80) else rng.nextInt(5, 22),
      startedYear = date.year,
      isActive = true,
      targetAlive = true,
    )

    val newDetail = NpcDetail(
      characterId = newCharId,
      fullName = fullName,
      gender = gender,
      birthYear = date.year - npcAge,
      age = npcAge,
      isAlive = true,
      countryId = country.id,
      cityId = player.cityId,
      occupationTitle = occupation,
      annualIncome = annualIncome,
      netWorth = (annualIncome * rng.nextInt(1, 5) * 0.4).roundToLong(),
      maritalStatus = if (effectiveType == RelationshipType.PARTNER) MaritalStatus.DATING else MaritalStatus.SINGLE,
      lifeGoal = rng.pick(LIFE_GOALS),
      personalitySummary = rng.pick(PERSONALITY_SUMMARIES),
      lastLifeUpdate = "Met ${player.fullName} in ${country.findCity(player.cityId).name}",
    )

    val syncedExisting = ensureNpcDetails(
      relationships = snapshot.relationships,
      existingDetails = snapshot.npcDetails,
      player = player,
      country = country,
      currentYear = date.year,
      rng = rng,
    )

    val updatedPlayer = if (effectiveType == RelationshipType.PARTNER && player.maritalStatus == MaritalStatus.SINGLE) {
      player.copy(maritalStatus = MaritalStatus.DATING, happiness = (player.happiness + 4).coerceIn(0, 100))
    } else {
      player.copy(
        happiness = (player.happiness + if (effectiveType == RelationshipType.RIVAL) -2 else 2).coerceIn(0, 100),
      )
    }

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.RELATIONSHIP,
      title = "Met New ${effectiveType.label}: $fullName",
      description = "Connected with $fullName ($occupation, age $npcAge) in ${country.findCity(player.cityId).name}.",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        relationships = snapshot.relationships + newRel,
        npcDetails = syncedExisting + newDetail,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Met $fullName ($occupation, ${effectiveType.label}).",
      success = true,
    )
  }

  private fun computeInheritanceLocal(
    rel: RelationshipRecord,
    detail: NpcDetail,
    npcCountry: CountryConfig,
    playerCountry: CountryConfig,
    livingParentCount: Int,
    livingSiblingCount: Int,
  ): Long {
    if (rel.relationType != RelationshipType.PARENT && rel.relationType != RelationshipType.SPOUSE) return 0L
    val estate = detail.netWorth.coerceAtLeast(0L)
    if (estate <= 0L) return 0L

    val rawShare = when (rel.relationType) {
      RelationshipType.SPOUSE -> estate
      RelationshipType.PARENT -> {
        val otherSurvivingParent = (livingParentCount - 1).coerceAtLeast(0)
        val divisor = if (otherSurvivingParent > 0) 2 + livingSiblingCount else 1 + livingSiblingCount
        estate / divisor.coerceAtLeast(1)
      }
      else -> 0L
    }

    val fx = playerCountry.currency.usdExchangeRate / npcCountry.currency.usdExchangeRate.coerceAtLeast(0.01)
    return (rawShare * fx).roundToLong().coerceAtLeast(0L)
  }

  private fun evolveNpcOccupation(
    rel: RelationshipRecord,
    detail: NpcDetail,
    nextAge: Int,
    country: CountryConfig,
    rng: DeterministicRng,
  ): String {
    if (nextAge >= country.retirementAge) return "Retired"
    if (rel.relationType == RelationshipType.SIBLING || rel.relationType == RelationshipType.CHILD) {
      return when {
        nextAge < 6 -> "Child"
        nextAge < 12 -> "${country.primarySchoolLabel} Student"
        nextAge < 18 -> "${country.secondarySchoolLabel} Student"
        nextAge == 18 -> "Graduate"
        nextAge in 19..21 && detail.occupationTitle.contains("Student") -> "University Student"
        detail.occupationTitle.contains("Student") || detail.occupationTitle == "Graduate" -> rng.pick(ADULT_OCCUPATIONS)
        else -> detail.occupationTitle
      }
    }
    return detail.occupationTitle
  }

  private fun estimateIncomeUsdForOccupation(
    occupation: String,
    age: Int,
    tier: BackgroundTier,
  ): Long {
    if (age < 18 || occupation.contains("Student") || occupation == "Infant" || occupation == "Child" || occupation == "Deceased") {
      return 0L
    }
    val lower = occupation.lowercase()
    val base = when {
      lower.contains("surgeon") || lower.contains("managing") || lower.contains("executive") || lower.contains("director") -> 145_000L
      lower.contains("counsel") || lower.contains("architect") || lower.contains("professor") || lower.contains("software") -> 98_000L
      lower.contains("nurse") || lower.contains("accountant") || lower.contains("teacher") || lower.contains("engineer") -> 66_000L
      lower.contains("retired") -> 28_000L
      else -> 44_000L
    }
    val tierScale = when (tier) {
      BackgroundTier.IMPOVERISHED -> 0.55
      BackgroundTier.WORKING_CLASS -> 0.80
      BackgroundTier.MIDDLE_CLASS -> 1.0
      BackgroundTier.AFFLUENT -> 1.35
      BackgroundTier.WEALTHY -> 1.85
    }
    return (base * tierScale).roundToLong()
  }

  private fun inferGenderFromName(name: String, country: CountryConfig, rng: DeterministicRng): Gender {
    val first = name.trim().substringBefore(" ")
    return when {
      country.femaleFirstNames.any { it.equals(first, ignoreCase = true) } -> Gender.FEMALE
      country.maleFirstNames.any { it.equals(first, ignoreCase = true) } -> Gender.MALE
      else -> rng.pick(Gender.entries)
    }
  }

  private fun generateFullName(gender: Gender, country: CountryConfig, rng: DeterministicRng): String {
    val pool = when (gender) {
      Gender.MALE -> country.maleFirstNames.ifEmpty { country.neutralFirstNames }
      Gender.FEMALE -> country.femaleFirstNames.ifEmpty { country.neutralFirstNames }
      Gender.NON_BINARY -> country.neutralFirstNames.ifEmpty { country.maleFirstNames + country.femaleFirstNames }
    }
    val first = if (pool.isNotEmpty()) rng.pick(pool) else "Jordan"
    val last = if (country.lastNames.isNotEmpty()) rng.pick(country.lastNames) else "Brooks"
    return "$first $last"
  }

  private fun generateChildFullName(
    playerFullName: String,
    gender: Gender,
    country: CountryConfig,
    rng: DeterministicRng,
  ): String {
    val tokens = playerFullName.trim().split(" ").filter { it.isNotBlank() }
    val surname = if (tokens.size >= 2) tokens.last() else if (country.lastNames.isNotEmpty()) rng.pick(country.lastNames) else "Mercer"
    val pool = if (gender == Gender.FEMALE) country.femaleFirstNames else country.maleFirstNames
    val first = if (pool.isNotEmpty()) rng.pick(pool) else "Sam"
    return "$first $surname"
  }

  private fun nextAvailableCharId(
    playerId: Long,
    relationships: List<RelationshipRecord>,
    details: List<NpcDetail>,
  ): Long =
    maxOf(
      playerId,
      relationships.maxOfOrNull { it.targetCharId } ?: 1L,
      details.maxOfOrNull { it.characterId } ?: 1L,
    ) + 1L

  private fun buildPlayerSocialPost(
    snapshot: GameSnapshot,
    player: Character,
    content: String,
    date: com.lifeverse.core.model.SimDate,
    rng: DeterministicRng,
  ): SocialPost {
    val nextId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L
    return SocialPost(
      id = nextId,
      authorCharId = player.id,
      authorName = player.fullName,
      handle = "@${player.fullName.lowercase().replace(" ", "")}",
      year = date.year,
      month = date.month,
      content = content,
      likes = rng.nextInt(40, 210),
      reposts = rng.nextInt(2, 24),
      isPlayerPost = true,
    )
  }

  companion object {
    private val LIFE_GOALS = listOf(
      "Build financial security and own a home",
      "Advance into senior leadership",
      "Support close family and community",
      "Travel internationally and explore new cultures",
      "Launch an independent creative studio",
      "Achieve work-life balance and longevity",
    )

    private val PERSONALITY_SUMMARIES = listOf(
      "Warm, dependable, and quietly ambitious",
      "Analytical, disciplined, and detail-focused",
      "Outgoing, witty, and natural networker",
      "Thoughtful, empathetic, and steady under pressure",
      "Bold, entrepreneurial, and restless",
    )

    private val ADULT_OCCUPATIONS = listOf(
      "Software Engineer",
      "Financial Analyst",
      "Registered Nurse",
      "Product Designer",
      "Operations Manager",
      "High School Teacher",
      "Civil Engineer",
      "Marketing Strategist",
      "Research Scientist",
      "Legal Associate",
    )
  }
}
