package com.lifeverse.core.engine

import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.ElectionCandidate
import com.lifeverse.core.model.ElectionRecord
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentOfficeHolder
import com.lifeverse.core.model.LegislatureBill
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PoliticalCampaignState
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SocialPost
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Civic engagement actions available to any citizen alongside a primary occupation.
 */
enum class CivicPoliticalAction(val label: String) {
  VOLUNTEER("Civic Volunteering"),
  DONATE("Campaign Donation"),
  ORGANIZE_RALLY("Organize Grassroots Rally"),
  NETWORK_LEADERS("Political Networking"),
  RUN_FOR_PARTY_LEADER("Challenge for Party Leadership"),
}

/**
 * Active campaign actions executed while running in a formal election campaign.
 */
enum class CampaignActionType(val label: String, val costUsd: Long) {
  TOWN_HALL_TOUR("Town Hall Tour", 1_200L),
  TV_DEBATE("Televised Debate Prep & Clash", 2_500L),
  GRASSROOTS_CANVASS("Door-to-Door Canvassing", 600L),
  POLICY_WHITEPAPER("Publish Economic Whitepaper", 900L),
}

/**
 * Pure-Kotlin Stage 4 political simulation engine supporting party membership, grassroots civic
 * actions, multi-factor election campaigns, parliamentary/legislative bill votes, and executive
 * office holding alongside any primary career.
 */
class PoliticsGovernanceEngine {

  /**
   * Returns true if the player is alive and currently holds a political office in
   * [GameSnapshot.countryConfig] at or above [minimumLevel].
   */
  fun isAuthorizedForPolicy(snapshot: GameSnapshot, minimumLevel: PoliticalLevel): Boolean {
    if (!snapshot.player.isAlive) return false
    val office = getHeldOfficeConfig(snapshot) ?: return false
    return office.level.tierRank >= minimumLevel.tierRank
  }

  /**
   * Resolves the [PoliticalOfficeConfig] currently held by the player, or null if out of office.
   */
  fun getHeldOfficeConfig(snapshot: GameSnapshot): PoliticalOfficeConfig? {
    val officeId = snapshot.politicalProfile.currentOfficeId ?: return null
    return snapshot.countryConfig.politicalOffices.firstOrNull { it.id == officeId }
  }

  /**
   * Computes localized currency cost for a [CampaignActionType] in [country].
   */
  fun getLocalizedCampaignActionCost(action: CampaignActionType, country: CountryConfig): Long =
    localizeUsd(action.costUsd, country)

  /**
   * Computes minimum localized campaign budget required to file candidacy for [level] in [country].
   */
  fun getMinCampaignBudgetLocal(level: PoliticalLevel, country: CountryConfig): Long {
    val usdMin = when (level) {
      PoliticalLevel.LOCAL -> 200L
      PoliticalLevel.REGIONAL -> 1_200L
      PoliticalLevel.NATIONAL_LEGISLATURE -> 4_000L
      PoliticalLevel.NATIONAL_EXECUTIVE -> 8_000L
      PoliticalLevel.HEAD_OF_STATE -> 12_000L
    }
    return localizeUsd(usdMin, country)
  }

  /**
   * Joins [partyId] without interrupting the player's primary career or business operations.
   * Switching from an existing party automatically relinquishes leadership of the previous party.
   */
  fun joinParty(snapshot: GameSnapshot, partyId: String): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    val age = player.ageAt(date)
    if (age < country.votingAge) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Must be at least ${country.votingAge} years old to join a political party in ${country.name}.",
        success = false,
      )
    }

    val targetParty = snapshot.parties.firstOrNull { it.id == partyId && it.countryId == country.id }
      ?: snapshot.parties.firstOrNull { it.id == partyId }
      ?: return EngineActionResult(snapshot, null, "Political party '$partyId' not found.", success = false)

    val currentPartyId = snapshot.politicalProfile.partyId
    if (currentPartyId == targetParty.id) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Already a member of ${targetParty.name}.",
        success = false,
      )
    }

    val switched = currentPartyId != null
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val updatedParties = snapshot.parties.map { party ->
      if (party.id == currentPartyId && party.leaderCharId == player.id) {
        party.copy(
          leaderCharId = null,
          leaderName = pickInterimLeaderName(country, rng),
        )
      } else {
        party
      }
    }

    val updatedPolitics = snapshot.politicalProfile.copy(
      partyId = targetParty.id,
      partyLoyalty = if (switched) 35 else 45,
      isPartyLeader = false,
      politicalExperience = snapshot.politicalProfile.politicalExperience + 2,
      politicalInfluence = (snapshot.politicalProfile.politicalInfluence + 3).coerceIn(0, 100),
      politicalConnections = (snapshot.politicalProfile.politicalConnections + 3).coerceIn(0, 100),
    )

    val updatedHolders = snapshot.officeHolders.map { holder ->
      if (holder.holderCharId == player.id &&
        holder.officeTypeId == updatedPolitics.currentOfficeId &&
        holder.termEndYear > date.year
      ) {
        holder.copy(partyId = targetParty.id)
      } else {
        holder
      }
    }

    val seqNo = snapshot.world.nextSequenceNo
    val verb = if (switched) "Switched to" else "Joined"
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "$verb ${targetParty.name} (${targetParty.shortCode})",
      description = "${player.fullName} registered as an active member of ${targetParty.name}.",
      deltaSummary = "Experience +2, Influence +3, Connections +3",
      isMajor = false,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(
        rngState = rng.snapshot(),
        nextSequenceNo = seqNo + 1L,
      ),
      politicalProfile = updatedPolitics,
      parties = updatedParties,
      officeHolders = updatedHolders,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "$verb ${targetParty.name} (${targetParty.shortCode}).",
      success = true,
    )
  }

  /**
   * Leaves the player's current political party and returns to Independent status.
   */
  fun leaveParty(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    val currentPartyId = snapshot.politicalProfile.partyId
      ?: return EngineActionResult(snapshot, null, "You are not currently affiliated with any political party.", success = false)

    val oldParty = snapshot.parties.firstOrNull { it.id == currentPartyId }
    val wasLeader = snapshot.politicalProfile.isPartyLeader || oldParty?.leaderCharId == player.id
    val rng = DeterministicRng.fromState(snapshot.world.rngState)

    val updatedParties = snapshot.parties.map { party ->
      if (party.id == currentPartyId && party.leaderCharId == player.id) {
        party.copy(
          leaderCharId = null,
          leaderName = pickInterimLeaderName(country, rng),
        )
      } else {
        party
      }
    }

    val updatedPolitics = snapshot.politicalProfile.copy(
      partyId = null,
      partyLoyalty = 0,
      isPartyLeader = false,
      politicalConnections = (snapshot.politicalProfile.politicalConnections - 3).coerceIn(0, 100),
      politicalReputation = (snapshot.politicalProfile.politicalReputation - 2).coerceIn(0, 100),
    )

    val updatedHolders = snapshot.officeHolders.map { holder ->
      if (holder.holderCharId == player.id &&
        holder.officeTypeId == updatedPolitics.currentOfficeId &&
        holder.termEndYear > date.year
      ) {
        holder.copy(partyId = null)
      } else {
        holder
      }
    }

    val updatedCampaign = snapshot.activeCampaign?.let { campaign ->
      if (campaign.partyId == currentPartyId) campaign.copy(partyId = null) else campaign
    }

    val partyLabel = oldParty?.name ?: currentPartyId
    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Left $partyLabel",
      description = if (wasLeader) {
        "${player.fullName} stepped down as leader of $partyLabel and became an Independent."
      } else {
        "${player.fullName} resigned membership from $partyLabel to sit as an Independent."
      },
      deltaSummary = "Connections -3, Political Rep -2",
      isMajor = wasLeader || updatedPolitics.currentOfficeId != null,
    )

    val addedNews = if (wasLeader || updatedPolitics.currentOfficeId != null) {
      val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
      listOf(
        NewsItem(
          id = newsId,
          year = date.year,
          month = date.month,
          countryId = country.id,
          category = "Politics",
          headline = "${player.fullName} Exits $partyLabel to Go Independent",
          summary = "Political realignment unfolds in ${country.name} after ${player.fullName} severed ties with $partyLabel.",
          impactTag = "PARTY_EXIT",
        )
      )
    } else {
      emptyList()
    }

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(
        rngState = rng.snapshot(),
        nextSequenceNo = seqNo + 1L,
      ),
      politicalProfile = updatedPolitics,
      parties = updatedParties,
      officeHolders = updatedHolders,
      activeCampaign = updatedCampaign,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + addedNews).takeLast(SimulationEngine.MAX_RECENT_NEWS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Resigned from $partyLabel and returned to Independent status.",
      success = true,
    )
  }

  /**
   * Executes a civic or grassroots political action ([CivicPoliticalAction]) alongside any primary job.
   */
  fun performCivicAction(
    snapshot: GameSnapshot,
    action: CivicPoliticalAction,
    donationAmount: Long = 0L,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val age = player.ageAt(date)
    val requiredAge = if (action == CivicPoliticalAction.VOLUNTEER) 16 else country.votingAge
    if (age < requiredAge) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${action.label} requires age $requiredAge+.",
        success = false,
      )
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val politics = snapshot.politicalProfile
    val currentParty = politics.partyId?.let { id -> snapshot.parties.firstOrNull { it.id == id } }

    return when (action) {
      CivicPoliticalAction.VOLUNTEER -> {
        val trustGain = rng.nextInt(2, 4)
        val updatedPolitics = politics.copy(
          publicTrust = (politics.publicTrust + trustGain).coerceIn(0, 100),
          politicalInfluence = (politics.politicalInfluence + 2).coerceIn(0, 100),
          politicalReputation = (politics.politicalReputation + 2).coerceIn(0, 100),
          politicalExperience = politics.politicalExperience + 3,
          partyLoyalty = if (currentParty != null) (politics.partyLoyalty + 3).coerceIn(0, 100) else politics.partyLoyalty,
        )
        val updatedPlayer = player.copy(
          karma = (player.karma + 2).coerceIn(0, 100),
          stress = (player.stress + 1).coerceIn(0, 100),
          traits = player.traits.copy(empathy = player.traits.empathy + 1).clamped(),
        )
        val updatedParties = if (currentParty != null) {
          nudgePartyPopularity(snapshot.parties, country.id, currentParty.id, deltaPct = 0.15)
        } else {
          snapshot.parties
        }
        val seqNo = snapshot.world.nextSequenceNo
        val event = buildPoliticalEvent(
          sequenceNo = seqNo,
          date = date,
          title = action.label,
          description = "Organized voter registration and civic outreach in ${country.findCity(player.cityId).name}.",
          deltaSummary = "Trust +$trustGain, Influence +2, Experience +3",
        )
        EngineActionResult(
          snapshot = snapshot.copy(
            world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
            player = updatedPlayer,
            politicalProfile = updatedPolitics,
            parties = updatedParties,
            recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
            totalEventCount = snapshot.totalEventCount + 1,
          ),
          loggedEvent = event,
          feedbackMessage = "Volunteered locally (+$trustGain Public Trust, +3 Political Experience).",
          success = true,
        )
      }

      CivicPoliticalAction.DONATE -> {
        if (donationAmount <= 0L) {
          return EngineActionResult(snapshot, null, "Campaign donation must be greater than zero.", success = false)
        }
        if (player.cash < donationAmount) {
          return EngineActionResult(
            snapshot = snapshot,
            loggedEvent = null,
            feedbackMessage = "Insufficient cash to donate ${country.currency.formatExact(donationAmount)}.",
            success = false,
          )
        }
        val usdEquiv = donationAmount.toDouble() / country.currency.usdExchangeRate.coerceAtLeast(0.5)
        val connGain = when {
          usdEquiv >= 5_000.0 -> 6
          usdEquiv >= 1_000.0 -> 4
          usdEquiv >= 250.0 -> 2
          else -> 1
        }
        val infGain = (connGain - 1).coerceAtLeast(1)
        val loyaltyGain = if (currentParty != null) (connGain + 1).coerceAtMost(8) else 0
        val popBoost = (usdEquiv / 18_000.0).coerceIn(0.05, 0.75)

        val updatedParties = if (currentParty != null) {
          nudgePartyPopularity(
            parties = snapshot.parties.map { party ->
              if (party.id == currentParty.id) party.copy(treasury = party.treasury + donationAmount) else party
            },
            countryId = country.id,
            targetPartyId = currentParty.id,
            deltaPct = popBoost,
          )
        } else {
          snapshot.parties
        }

        val updatedPlayer = player.copy(cash = player.cash - donationAmount)
        val updatedPolitics = politics.copy(
          politicalConnections = (politics.politicalConnections + connGain).coerceIn(0, 100),
          politicalInfluence = (politics.politicalInfluence + infGain).coerceIn(0, 100),
          partyLoyalty = if (currentParty != null) (politics.partyLoyalty + loyaltyGain).coerceIn(0, 100) else politics.partyLoyalty,
          politicalExperience = politics.politicalExperience + 1,
        )
        val recipientLabel = currentParty?.name ?: "Local Civic Action Committee"
        val seqNo = snapshot.world.nextSequenceNo
        val event = buildPoliticalEvent(
          sequenceNo = seqNo,
          date = date,
          title = "Donated to $recipientLabel",
          description = "Contributed ${country.currency.format(donationAmount)} to support $recipientLabel outreach.",
          deltaSummary = "Cash -${country.currency.format(donationAmount)}, Connections +$connGain, Influence +$infGain",
        )
        EngineActionResult(
          snapshot = snapshot.copy(
            world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
            player = updatedPlayer,
            politicalProfile = updatedPolitics,
            parties = updatedParties,
            recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
            totalEventCount = snapshot.totalEventCount + 1,
          ),
          loggedEvent = event,
          feedbackMessage = "Donated ${country.currency.format(donationAmount)} to $recipientLabel (+$connGain Connections).",
          success = true,
        )
      }

      CivicPoliticalAction.ORGANIZE_RALLY -> {
        val rallyCost = localizeUsd(350L, country)
        if (player.cash < rallyCost) {
          return EngineActionResult(
            snapshot = snapshot,
            loggedEvent = null,
            feedbackMessage = "Need ${country.currency.formatExact(rallyCost)} cash to fund permits and staging for a rally.",
            success = false,
          )
        }
        val charismaBonus = if (player.traits.charisma >= 65) 1 else 0
        val infGain = 4 + charismaBonus
        val approvalGain = 3 + charismaBonus
        val updatedPlayer = player.copy(
          cash = player.cash - rallyCost,
          stress = (player.stress + 3).coerceIn(0, 100),
          reputation = (player.reputation + 2).coerceIn(0, 100),
          traits = player.traits.copy(charisma = player.traits.charisma + 1).clamped(),
        )
        val updatedPolitics = politics.copy(
          politicalExperience = politics.politicalExperience + 4,
          politicalInfluence = (politics.politicalInfluence + infGain).coerceIn(0, 100),
          publicTrust = (politics.publicTrust + 2).coerceIn(0, 100),
          publicApproval = (politics.publicApproval + approvalGain).coerceIn(0, 100),
          politicalReputation = (politics.politicalReputation + 2).coerceIn(0, 100),
          partyLoyalty = if (currentParty != null) (politics.partyLoyalty + 4).coerceIn(0, 100) else politics.partyLoyalty,
        )
        val updatedParties = if (currentParty != null) {
          nudgePartyPopularity(snapshot.parties, country.id, currentParty.id, deltaPct = 0.35)
        } else {
          snapshot.parties
        }
        val cityName = country.findCity(player.cityId).name
        val seqNo = snapshot.world.nextSequenceNo
        val event = buildPoliticalEvent(
          sequenceNo = seqNo,
          date = date,
          title = "Organized Grassroots Rally in $cityName",
          description = "Delivered a well-attended civic address in $cityName on community reform and accountability.",
          deltaSummary = "Cash -${country.currency.format(rallyCost)}, Influence +$infGain, Approval +$approvalGain, Experience +4",
        )
        val addedPosts = listOf(
          buildSocialPost(
            nextId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L,
            authorCharId = player.id,
            authorName = player.fullName,
            handle = buildHandle(player.fullName),
            date = date,
            content = "Energized crowd at today's $cityName grassroots rally! Ready to champion practical reform.",
            likes = rng.nextInt(40, 220) + updatedPolitics.politicalInfluence * 3,
            reposts = rng.nextInt(10, 65) + updatedPolitics.politicalInfluence,
            isPlayerPost = true,
          )
        )
        EngineActionResult(
          snapshot = snapshot.copy(
            world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
            player = updatedPlayer,
            politicalProfile = updatedPolitics,
            parties = updatedParties,
            recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
            totalEventCount = snapshot.totalEventCount + 1,
            socialPosts = (snapshot.socialPosts + addedPosts).takeLast(SimulationEngine.MAX_SOCIAL_POSTS),
          ),
          loggedEvent = event,
          feedbackMessage = "Grassroots rally in $cityName drew strong turnout (+$infGain Influence, +4 Experience).",
          success = true,
        )
      }

      CivicPoliticalAction.NETWORK_LEADERS -> {
        val networkCost = localizeUsd(200L, country)
        if (player.cash < networkCost) {
          return EngineActionResult(
            snapshot = snapshot,
            loggedEvent = null,
            feedbackMessage = "Need ${country.currency.formatExact(networkCost)} cash for policy summit and networking expenses.",
            success = false,
          )
        }
        val connGain = rng.nextInt(5, 7)
        val updatedPlayer = player.copy(
          cash = player.cash - networkCost,
          stress = (player.stress + 2).coerceIn(0, 100),
          reputation = (player.reputation + 2).coerceIn(0, 100),
          traits = player.traits.copy(sociability = player.traits.sociability + 1).clamped(),
        )
        val updatedPolitics = politics.copy(
          politicalConnections = (politics.politicalConnections + connGain).coerceIn(0, 100),
          politicalInfluence = (politics.politicalInfluence + 3).coerceIn(0, 100),
          politicalExperience = politics.politicalExperience + 2,
          partyLoyalty = if (currentParty != null) (politics.partyLoyalty + 2).coerceIn(0, 100) else politics.partyLoyalty,
        )
        val seqNo = snapshot.world.nextSequenceNo
        val event = buildPoliticalEvent(
          sequenceNo = seqNo,
          date = date,
          title = action.label,
          description = "Met municipal organizers, legislators, and civic donors at a policy forum.",
          deltaSummary = "Cash -${country.currency.format(networkCost)}, Connections +$connGain, Influence +3",
        )
        EngineActionResult(
          snapshot = snapshot.copy(
            world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
            player = updatedPlayer,
            politicalProfile = updatedPolitics,
            recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
            totalEventCount = snapshot.totalEventCount + 1,
          ),
          loggedEvent = event,
          feedbackMessage = "Expanded political network (+$connGain Connections, +3 Influence).",
          success = true,
        )
      }

      CivicPoliticalAction.RUN_FOR_PARTY_LEADER -> {
        if (currentParty == null) {
          return EngineActionResult(
            snapshot = snapshot,
            loggedEvent = null,
            feedbackMessage = "Join a political party before challenging for party leadership.",
            success = false,
          )
        }
        if (politics.isPartyLeader || currentParty.leaderCharId == player.id) {
          return EngineActionResult(
            snapshot = snapshot,
            loggedEvent = null,
            feedbackMessage = "You already serve as leader of ${currentParty.name}.",
            success = false,
          )
        }
        val hasStanding = politics.partyLoyalty >= 35 &&
          (politics.politicalExperience >= 4 ||
            politics.politicalInfluence >= 15 ||
            politics.politicalConnections >= 18 ||
            politics.currentOfficeId != null)
        if (!hasStanding) {
          return EngineActionResult(
            snapshot = snapshot,
            loggedEvent = null,
            feedbackMessage = "Need Loyalty >= 35 and stronger party standing (Experience >= 4, Influence >= 15, or Connections >= 18) to challenge for ${currentParty.shortCode} leadership.",
            success = false,
          )
        }

        val officeBonus = if (politics.currentOfficeId != null) 12.0 else 0.0
        val leadershipScore = politics.politicalInfluence * 0.30 +
          politics.politicalConnections * 0.28 +
          politics.politicalReputation * 0.20 +
          politics.partyLoyalty * 0.22 +
          player.traits.charisma * 0.16 +
          officeBonus +
          rng.nextInt(-5, 8)
        val hurdle = 56.0
        val won = leadershipScore >= hurdle

        val seqNo = snapshot.world.nextSequenceNo
        return if (won) {
          val updatedPolitics = politics.copy(
            isPartyLeader = true,
            politicalInfluence = (politics.politicalInfluence + 10).coerceIn(0, 100),
            politicalReputation = (politics.politicalReputation + 6).coerceIn(0, 100),
            politicalExperience = politics.politicalExperience + 4,
            partyLoyalty = (politics.partyLoyalty + 10).coerceIn(0, 100),
          )
          val updatedParties = snapshot.parties.map { party ->
            if (party.id == currentParty.id) {
              party.copy(
                leaderCharId = player.id,
                leaderName = player.fullName,
                popularityPct = roundTwoDecimals((party.popularityPct + 1.2).coerceAtMost(75.0)),
              )
            } else {
              party
            }
          }
          val event = buildPoliticalEvent(
            sequenceNo = seqNo,
            date = date,
            title = "Elected Leader of ${currentParty.name}",
            description = "${player.fullName} won the ${currentParty.name} leadership ballot and assumed command of party strategy.",
            deltaSummary = "Party Leader, Influence +10, Political Rep +6",
            isMajor = true,
          )
          val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
          val newsItem = NewsItem(
            id = newsId,
            year = date.year,
            month = date.month,
            countryId = country.id,
            category = "Politics",
            headline = "${player.fullName} Wins ${currentParty.name} (${currentParty.shortCode}) Leadership",
            summary = "Party delegates backed ${player.fullName} to lead ${currentParty.name} heading into upcoming contests.",
            impactTag = "PARTY_LEADER",
          )
          val post = buildSocialPost(
            nextId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L,
            authorCharId = player.id,
            authorName = player.fullName,
            handle = buildHandle(player.fullName),
            date = date,
            content = "Honored to be elected leader of ${currentParty.name}. Together we will champion accountable governance!",
            likes = rng.nextInt(150, 650),
            reposts = rng.nextInt(40, 210),
            isPlayerPost = true,
          )
          EngineActionResult(
            snapshot = snapshot.copy(
              world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
              politicalProfile = updatedPolitics,
              parties = updatedParties,
              recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
              totalEventCount = snapshot.totalEventCount + 1,
              recentNews = (snapshot.recentNews + newsItem).takeLast(SimulationEngine.MAX_RECENT_NEWS),
              socialPosts = (snapshot.socialPosts + post).takeLast(SimulationEngine.MAX_SOCIAL_POSTS),
            ),
            loggedEvent = event,
            feedbackMessage = "Won the ${currentParty.shortCode} leadership vote and became Party Leader!",
            success = true,
          )
        } else {
          val updatedPolitics = politics.copy(
            politicalExperience = politics.politicalExperience + 3,
            politicalConnections = (politics.politicalConnections + 2).coerceIn(0, 100),
            partyLoyalty = (politics.partyLoyalty - 4).coerceIn(0, 100),
          )
          val event = buildPoliticalEvent(
            sequenceNo = seqNo,
            date = date,
            title = "Party Leadership Bid Fell Short",
            description = "${player.fullName} challenged incumbent leadership in ${currentParty.name} but fell short in delegate voting.",
            deltaSummary = "Experience +3, Connections +2, Loyalty -4",
          )
          EngineActionResult(
            snapshot = snapshot.copy(
              world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
              player = player.copy(stress = (player.stress + 4).coerceIn(0, 100)),
              politicalProfile = updatedPolitics,
              recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
              totalEventCount = snapshot.totalEventCount + 1,
            ),
            loggedEvent = event,
            feedbackMessage = "Leadership challenge fell short of the delegate majority; build more Influence & Connections and try again.",
            success = true,
          )
        }
      }
    }
  }

  /**
   * Starts a formal election campaign for [officeId], validating constitutional age rules,
   * [PoliticalOfficeConfig.requiresElection], political backing, and localized campaign budget.
   */
  fun startElectionCampaign(
    snapshot: GameSnapshot,
    officeId: String,
    slogan: String,
    campaignBudget: Long,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    snapshot.activeCampaign?.let { existing ->
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Already campaigning for ${existing.targetOfficeTitle}. Resolve that election first.",
        success = false,
      )
    }

    val office = country.politicalOffices.firstOrNull { it.id == officeId }
      ?: return EngineActionResult(snapshot, null, "Office '$officeId' not found in ${country.name}.", success = false)

    val age = player.ageAt(date)
    val requiredAge = maxOf(country.votingAge, office.minAge)
    if (age < requiredAge) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${office.title} requires age $requiredAge+ (voting age ${country.votingAge}, office minimum ${office.minAge}).",
        success = false,
      )
    }

    if (!office.requiresElection) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${office.title} is an appointed or parliamentary-confidence office and does not use a direct election campaign.",
        success = false,
      )
    }

    val heldOffice = getHeldOfficeConfig(snapshot)
    if (office.requiresLegislatureSeat &&
      heldOffice?.level != PoliticalLevel.NATIONAL_LEGISLATURE &&
      heldOffice?.level != PoliticalLevel.REGIONAL
    ) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${office.title} requires first holding an elected legislature seat.",
        success = false,
      )
    }

    val politics = snapshot.politicalProfile
    val missingQualification = validateOfficeQualification(office, politics, heldOffice)
    if (missingQualification != null) {
      return EngineActionResult(snapshot, null, missingQualification, success = false)
    }

    val cleanSlogan = slogan.trim()
    if (cleanSlogan.isBlank()) {
      return EngineActionResult(snapshot, null, "Campaign slogan cannot be empty.", success = false)
    }

    val minBudget = getMinCampaignBudgetLocal(office.level, country)
    if (campaignBudget < minBudget) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Minimum campaign budget for ${office.title} is ${country.currency.formatExact(minBudget)}.",
        success = false,
      )
    }
    if (player.cash < campaignBudget) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient cash: need ${country.currency.formatExact(campaignBudget)} to launch campaign.",
        success = false,
      )
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val city = country.findCity(player.cityId)
    val regionId = if (office.level.tierRank <= PoliticalLevel.REGIONAL.tierRank) city.regionId else null
    val nextElectionId = (snapshot.elections.maxOfOrNull { it.id } ?: 0L) + 1L

    val party = politics.partyId?.let { pid -> snapshot.parties.firstOrNull { it.id == pid } }
    val budgetRatio = (campaignBudget.toDouble() / minBudget.toDouble()).coerceIn(1.0, 6.0)
    val rawPlayerScore = 18.0 +
      (party?.popularityPct ?: 12.0) * 0.45 +
      (politics.publicTrust - 50) * 0.15 +
      (politics.politicalInfluence * 0.18) +
      (budgetRatio - 1.0) * 3.0

    val rivalParties = snapshot.parties
      .filter { it.countryId == country.id && it.id != politics.partyId }
      .sortedByDescending { it.popularityPct }
      .take(3)
    val rivalCount = rivalParties.size.coerceAtLeast(2)

    val rawRivalScores = List(rivalCount) { idx ->
      val rivalParty = rivalParties.getOrNull(idx)
      val basePop = rivalParty?.popularityPct ?: (28.0 - idx * 6.0)
      (16.0 + basePop * 0.55 + rng.nextInt(-3, 5)).coerceAtLeast(10.0)
    }
    val totalRaw = (rawPlayerScore + rawRivalScores.sum()).coerceAtLeast(1.0)
    val playerPoll = roundTwoDecimals((rawPlayerScore / totalRaw) * 100.0)
    val rivalPolls = rawRivalScores.map { roundTwoDecimals((it / totalRaw) * 100.0) }

    val initialDebate = (45 + (player.traits.charisma - 50) / 3 + (player.traits.intelligence - 50) / 4).coerceIn(25, 85)
    val initialMedia = (22 + politics.politicalInfluence / 2 + (if (politics.isPartyLeader) 12 else 0)).coerceIn(12, 85)
    val initialVolunteers = (6 + politics.politicalConnections + (if (party != null) 14 else 0) + (budgetRatio * 4).roundToInt()).coerceAtLeast(5)

    var nextCandidateId = (snapshot.electionCandidates.maxOfOrNull { it.id } ?: 0L) + 1L
    var syntheticCharId = ((snapshot.electionCandidates.maxOfOrNull { it.characterId } ?: 10_000L).coerceAtLeast(10_000L)) + 1L

    val playerCandidate = ElectionCandidate(
      id = nextCandidateId++,
      electionId = nextElectionId,
      characterId = player.id,
      candidateName = player.fullName,
      partyId = politics.partyId,
      campaignBudget = campaignBudget,
      pollSharePct = playerPoll,
      debateScore = initialDebate,
      mediaCoverage = initialMedia,
      votesReceived = 0L,
      isWinner = false,
    )

    val rivalCandidates = List(rivalCount) { idx ->
      val rivalParty = rivalParties.getOrNull(idx)
      val rivalName = pickInterimLeaderName(country, rng)
      ElectionCandidate(
        id = nextCandidateId++,
        electionId = nextElectionId,
        characterId = syntheticCharId++,
        candidateName = rivalName,
        partyId = rivalParty?.id,
        campaignBudget = (minBudget * rng.nextInt(1, 3)).coerceAtLeast(minBudget),
        pollSharePct = rivalPolls[idx],
        debateScore = rng.nextInt(44, 68),
        mediaCoverage = rng.nextInt(28, 62),
        votesReceived = 0L,
        isWinner = false,
      )
    }

    val electionRecord = ElectionRecord(
      id = nextElectionId,
      countryId = country.id,
      regionId = regionId,
      officeTypeId = office.id,
      electionYear = date.year,
      status = STATUS_CAMPAIGNING,
      turnoutPct = 0.0,
      winnerCharId = null,
      winningPartyId = null,
      coalitionFormed = null,
    )

    val campaignState = PoliticalCampaignState(
      electionId = nextElectionId,
      targetOfficeId = office.id,
      targetOfficeTitle = office.title,
      partyId = politics.partyId,
      campaignBudget = campaignBudget,
      pollSharePct = playerPoll,
      debateScore = initialDebate,
      mediaCoverage = initialMedia,
      volunteersCount = initialVolunteers,
      slogan = cleanSlogan,
      platformEconomic = politics.ideologyEconomic,
      platformSocial = politics.ideologySocial,
      electionYear = date.year,
    )

    val updatedPlayer = player.copy(
      cash = player.cash - campaignBudget,
      stress = (player.stress + 4).coerceIn(0, 100),
    )
    val updatedPolitics = politics.copy(
      campaignExperience = politics.campaignExperience + 2,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Launched Campaign for ${office.title}",
      description = "Entered the race for ${office.title} (${office.level.label}) with slogan \"$cleanSlogan\" and ${country.currency.format(campaignBudget)} budget.",
      deltaSummary = "Cash -${country.currency.format(campaignBudget)}, Initial Poll $playerPoll%",
      isMajor = true,
    )
    val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val news = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Politics",
      headline = "${player.fullName} Announces Run for ${office.title}",
      summary = "Campaigning under \"$cleanSlogan\", ${player.fullName} opens at ${formatOneDecimal(playerPoll)}% in early polling.",
      impactTag = "CAMPAIGN_LAUNCH",
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      politicalProfile = updatedPolitics,
      elections = snapshot.elections + electionRecord,
      electionCandidates = snapshot.electionCandidates + playerCandidate + rivalCandidates,
      activeCampaign = campaignState,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + news).takeLast(SimulationEngine.MAX_RECENT_NEWS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Campaign launched for ${office.title}! Early poll share: ${formatOneDecimal(playerPoll)}%.",
      success = true,
    )
  }

  /**
   * Executes a [CampaignActionType] activity during an active election campaign, drawing from the
   * campaign war chest first (or personal cash if war chest is depleted) and updating poll metrics.
   */
  fun runCampaignActivity(snapshot: GameSnapshot, action: CampaignActionType): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val campaign = snapshot.activeCampaign
      ?: return EngineActionResult(snapshot, null, "No active election campaign. Start a campaign first.", success = false)

    val localCost = getLocalizedCampaignActionCost(action, country)
    val payFromWarChest = campaign.campaignBudget >= localCost
    if (!payFromWarChest && player.cash < localCost) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Need ${country.currency.formatExact(localCost)} in campaign funds or personal cash for ${action.label}.",
        success = false,
      )
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val politics = snapshot.politicalProfile
    val charismaEdge = (player.traits.charisma - 50) / 25.0
    val intellectEdge = (player.traits.intelligence - 50) / 25.0

    var pollBoost = 0.0
    var debateGain = 0
    var mediaGain = 0
    var volunteerGain = 0
    var trustGain = 0
    var repGain = 0
    var approvalGain = 0
    var expGain = 2
    var stressDelta = 2
    var empathyGain = 0
    var intelGain = 0

    when (action) {
      CampaignActionType.TOWN_HALL_TOUR -> {
        pollBoost = (2.8 + charismaEdge * 1.1 + rng.nextDouble() * 1.4).coerceIn(1.5, 6.0)
        mediaGain = rng.nextInt(4, 7)
        volunteerGain = rng.nextInt(4, 8)
        trustGain = 2
        approvalGain = 2
      }
      CampaignActionType.TV_DEBATE -> {
        debateGain = (rng.nextInt(6, 10) + ((charismaEdge + intellectEdge) * 1.5).roundToInt()).coerceIn(4, 14)
        mediaGain = rng.nextInt(7, 12)
        pollBoost = (3.4 + (charismaEdge + intellectEdge) * 1.2 + rng.nextDouble() * 1.6).coerceIn(2.0, 7.0)
        repGain = 3
        expGain = 3
        stressDelta = 3
      }
      CampaignActionType.GRASSROOTS_CANVASS -> {
        volunteerGain = rng.nextInt(7, 13)
        pollBoost = (2.2 + rng.nextDouble() * 1.6).coerceIn(1.5, 5.0)
        trustGain = 2
        approvalGain = 3
        empathyGain = 1
      }
      CampaignActionType.POLICY_WHITEPAPER -> {
        debateGain = (rng.nextInt(4, 7) + (intellectEdge * 1.5).roundToInt()).coerceIn(3, 10)
        mediaGain = rng.nextInt(3, 6)
        pollBoost = (2.0 + intellectEdge * 1.1 + rng.nextDouble() * 1.3).coerceIn(1.2, 5.0)
        repGain = 3
        trustGain = 2
        intelGain = 1
      }
    }

    val updatedCampaign = campaign.copy(
      campaignBudget = if (payFromWarChest) campaign.campaignBudget - localCost else campaign.campaignBudget,
      pollSharePct = roundTwoDecimals((campaign.pollSharePct + pollBoost).coerceIn(2.0, 82.0)),
      debateScore = (campaign.debateScore + debateGain).coerceIn(0, 100),
      mediaCoverage = (campaign.mediaCoverage + mediaGain).coerceIn(0, 100),
      volunteersCount = campaign.volunteersCount + volunteerGain,
    )

    val updatedCandidates = rebalanceCandidatePolls(
      candidates = snapshot.electionCandidates,
      electionId = campaign.electionId,
      playerId = player.id,
      newPlayerPoll = updatedCampaign.pollSharePct,
      newDebateScore = updatedCampaign.debateScore,
      newMediaCoverage = updatedCampaign.mediaCoverage,
      updatedBudget = updatedCampaign.campaignBudget,
    )

    val syncedPlayerPoll = updatedCandidates
      .firstOrNull { it.electionId == campaign.electionId && it.characterId == player.id }
      ?.pollSharePct ?: updatedCampaign.pollSharePct
    val finalCampaign = updatedCampaign.copy(pollSharePct = syncedPlayerPoll)

    val updatedPlayer = player.copy(
      cash = if (payFromWarChest) player.cash else player.cash - localCost,
      stress = (player.stress + stressDelta).coerceIn(0, 100),
      traits = player.traits.copy(
        empathy = player.traits.empathy + empathyGain,
        intelligence = player.traits.intelligence + intelGain,
      ).clamped(),
    )

    val updatedPolitics = politics.copy(
      campaignExperience = politics.campaignExperience + expGain,
      publicTrust = (politics.publicTrust + trustGain).coerceIn(0, 100),
      politicalReputation = (politics.politicalReputation + repGain).coerceIn(0, 100),
      publicApproval = (politics.publicApproval + approvalGain).coerceIn(0, 100),
      politicalInfluence = (politics.politicalInfluence + 1).coerceIn(0, 100),
    )

    val fundingSource = if (payFromWarChest) "campaign funds" else "personal cash"
    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "${action.label} (${campaign.targetOfficeTitle})",
      description = "Ran ${action.label} using ${country.currency.format(localCost)} from $fundingSource, lifting polling to ${formatOneDecimal(finalCampaign.pollSharePct)}%.",
      deltaSummary = "Poll ${formatOneDecimal(finalCampaign.pollSharePct)}%, Debate ${finalCampaign.debateScore}, Media ${finalCampaign.mediaCoverage}",
    )

    val addedPosts = if (action == CampaignActionType.TV_DEBATE || action == CampaignActionType.POLICY_WHITEPAPER) {
      val content = if (action == CampaignActionType.TV_DEBATE) {
        "Strong debate clash tonight on the ${campaign.targetOfficeTitle} stage! \"${campaign.slogan}\""
      } else {
        "Just released our economic whitepaper for the ${campaign.targetOfficeTitle} race. Clear numbers, real accountability."
      }
      listOf(
        buildSocialPost(
          nextId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L,
          authorCharId = player.id,
          authorName = player.fullName,
          handle = buildHandle(player.fullName),
          date = date,
          content = content,
          likes = rng.nextInt(80, 420) + finalCampaign.mediaCoverage * 4,
          reposts = rng.nextInt(15, 110) + finalCampaign.debateScore,
          isPlayerPost = true,
        )
      )
    } else {
      emptyList()
    }

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      politicalProfile = updatedPolitics,
      electionCandidates = updatedCandidates,
      activeCampaign = finalCampaign,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      socialPosts = (snapshot.socialPosts + addedPosts).takeLast(SimulationEngine.MAX_SOCIAL_POSTS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "${action.label} completed! Poll share is now ${formatOneDecimal(finalCampaign.pollSharePct)}%.",
      success = true,
    )
  }

  /**
   * Resolves the active player election using a multi-factor composite model combining `publicTrust`,
   * `politicalReputation`, `politicalConnections`, `campaignExperience`, `debateScore`, `mediaCoverage`,
   * party popularity, `countryState.macroCycle`, `countryState.governmentApproval`, and difficulty.
   */
  fun resolvePlayerElection(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val campaign = snapshot.activeCampaign
      ?: return EngineActionResult(snapshot, null, "No active election campaign to resolve.", success = false)
    val office = country.politicalOffices.firstOrNull { it.id == campaign.targetOfficeId }
      ?: return EngineActionResult(snapshot, null, "Target office '${campaign.targetOfficeId}' no longer exists.", success = false)

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val politics = snapshot.politicalProfile
    val countryState = snapshot.countryState
    val countryParties = snapshot.parties.filter { it.countryId == country.id }.ifEmpty { snapshot.parties }
    val playerParty = campaign.partyId?.let { pid -> countryParties.firstOrNull { it.id == pid } }

    // Multi-factor player electoral score
    val isPlayerRulingParty = playerParty != null &&
      (playerParty.id == countryState.rulingPartyId || playerParty.isRuling)
    val macroEffectPlayer = macroAlignmentScore(countryState.macroCycle, countryState.governmentApproval, isPlayerRulingParty)
    val difficultyShift = when (snapshot.world.difficulty) {
      Difficulty.STORY -> 6.0
      Difficulty.REALISTIC -> 0.0
      Difficulty.HARDCORE -> -6.0
    }
    val partyPopFactor = (playerParty?.popularityPct ?: 14.0).coerceIn(4.0, 62.0) * 0.34
    val volunteerFactor = (campaign.volunteersCount.coerceAtMost(80) / 80.0) * 5.0
    val campaignExpNormalized = (politics.campaignExperience * 2.5).coerceAtMost(100.0)

    val playerScore = (
      politics.publicTrust * 0.18 +
        politics.politicalReputation * 0.14 +
        politics.politicalConnections * 0.10 +
        campaignExpNormalized * 0.10 +
        campaign.debateScore * 0.14 +
        campaign.mediaCoverage * 0.12 +
        partyPopFactor +
        campaign.pollSharePct * 0.24 +
        volunteerFactor +
        macroEffectPlayer +
        difficultyShift +
        (rng.nextDouble() - 0.5) * 8.0
      ).coerceAtLeast(8.0)

    val existingElectionCandidates = snapshot.electionCandidates.filter { it.electionId == campaign.electionId }
    val electionCandidates = if (existingElectionCandidates.isNotEmpty()) {
      existingElectionCandidates
    } else {
      listOf(
        ElectionCandidate(
          id = (snapshot.electionCandidates.maxOfOrNull { it.id } ?: 0L) + 1L,
          electionId = campaign.electionId,
          characterId = player.id,
          candidateName = player.fullName,
          partyId = campaign.partyId,
          campaignBudget = campaign.campaignBudget,
          pollSharePct = campaign.pollSharePct,
          debateScore = campaign.debateScore,
          mediaCoverage = campaign.mediaCoverage,
          votesReceived = 0L,
          isWinner = false,
        )
      )
    }

    val scoredCandidates = electionCandidates.map { candidate ->
      if (candidate.characterId == player.id) {
        candidate to playerScore
      } else {
        val rivalParty = candidate.partyId?.let { pid -> countryParties.firstOrNull { it.id == pid } }
        val isRivalRuling = rivalParty != null &&
          (rivalParty.id == countryState.rulingPartyId || rivalParty.isRuling)
        val rivalMacro = macroAlignmentScore(countryState.macroCycle, countryState.governmentApproval, isRivalRuling)
        val rivalPartyPop = (rivalParty?.popularityPct ?: 20.0).coerceIn(5.0, 58.0) * 0.36
        val rivalScore = (
          24.0 +
            candidate.debateScore * 0.15 +
            candidate.mediaCoverage * 0.12 +
            rivalPartyPop +
            candidate.pollSharePct * 0.22 +
            rivalMacro +
            (rng.nextDouble() - 0.5) * 9.0
          ).coerceAtLeast(6.0)
        candidate to rivalScore
      }
    }

    val totalScore = scoredCandidates.sumOf { it.second }.coerceAtLeast(1.0)
    val baseElectorate = when (office.level) {
      PoliticalLevel.LOCAL -> 120_000L
      PoliticalLevel.REGIONAL -> 850_000L
      PoliticalLevel.NATIONAL_LEGISLATURE -> 460_000L
      PoliticalLevel.NATIONAL_EXECUTIVE -> 12_000_000L
      PoliticalLevel.HEAD_OF_STATE -> 45_000_000L
    }
    val turnoutPct = roundTwoDecimals(
      (52.0 + (campaign.mediaCoverage * 0.16) + (campaign.debateScore * 0.10) + rng.nextDouble() * 6.0)
        .coerceIn(42.0, 86.0)
    )
    val totalBallots = (baseElectorate * (turnoutPct / 100.0)).roundToLong().coerceAtLeast(1_000L)

    val winnerCharId = scoredCandidates.maxByOrNull { it.second }?.first?.characterId ?: player.id
    val finalizedForElection = scoredCandidates.map { (cand, score) ->
      val share = roundTwoDecimals((score / totalScore) * 100.0)
      val votes = ((score / totalScore) * totalBallots).roundToLong().coerceAtLeast(1L)
      cand.copy(
        pollSharePct = share,
        votesReceived = votes,
        isWinner = cand.characterId == winnerCharId,
      )
    }

    val winnerCand = finalizedForElection.first { it.isWinner }
    val playerCand = finalizedForElection.firstOrNull { it.characterId == player.id }
    val playerWon = winnerCand.characterId == player.id

    val coalitionNote = buildCoalitionNote(
      winnerPartyId = winnerCand.partyId,
      winnerSharePct = winnerCand.pollSharePct,
      parties = countryParties,
    )

    val updatedElectionCandidates = snapshot.electionCandidates.map { existing ->
      finalizedForElection.firstOrNull { it.id == existing.id } ?: existing
    } + finalizedForElection.filter { fin -> snapshot.electionCandidates.none { it.id == fin.id } }

    val existingElection = snapshot.elections.firstOrNull { it.id == campaign.electionId }
    val updatedElection = (existingElection ?: ElectionRecord(
      id = campaign.electionId,
      countryId = country.id,
      regionId = if (office.level.tierRank <= PoliticalLevel.REGIONAL.tierRank) country.findCity(player.cityId).regionId else null,
      officeTypeId = office.id,
      electionYear = date.year,
      status = STATUS_COMPLETED,
      turnoutPct = turnoutPct,
      winnerCharId = winnerCand.characterId,
      winningPartyId = winnerCand.partyId,
      coalitionFormed = coalitionNote,
    )).copy(
      status = STATUS_COMPLETED,
      turnoutPct = turnoutPct,
      winnerCharId = winnerCand.characterId,
      winningPartyId = winnerCand.partyId,
      coalitionFormed = coalitionNote,
    )
    val updatedElections = if (existingElection != null) {
      snapshot.elections.map { if (it.id == updatedElection.id) updatedElection else it }
    } else {
      snapshot.elections + updatedElection
    }

    val regionId = updatedElection.regionId
    val nextOfficeHolderId = (snapshot.officeHolders.maxOfOrNull { it.id } ?: 0L) + 1L
    val newOfficeHolder = GovernmentOfficeHolder(
      id = nextOfficeHolderId,
      countryId = country.id,
      regionId = regionId,
      officeTypeId = office.id,
      officeTitle = office.title,
      holderCharId = winnerCand.characterId,
      holderName = winnerCand.candidateName,
      partyId = winnerCand.partyId,
      termStartYear = date.year,
      termEndYear = date.year + office.termYears,
      approvalRating = if (playerWon) {
        (54 + (campaign.debateScore - 50) / 5).coerceIn(38, 86)
      } else {
        rng.nextInt(46, 62)
      },
      isAppointed = false,
    )

    // Close out any previous active holder for the same office slot & same player previous slot
    val cleanedHolders = snapshot.officeHolders.map { holder ->
      when {
        holder.countryId == country.id && holder.officeTypeId == office.id && holder.termEndYear > date.year ->
          holder.copy(termEndYear = date.year)
        playerWon && holder.holderCharId == player.id && holder.termEndYear > date.year ->
          holder.copy(termEndYear = date.year)
        else -> holder
      }
    } + newOfficeHolder

    var updatedParties = snapshot.parties
    var updatedCountryState = countryState
    var updatedAllCountries = snapshot.allCountriesState

    if (playerWon && (office.level == PoliticalLevel.HEAD_OF_STATE || office.id.contains("prime_minister")) && playerParty != null) {
      updatedParties = snapshot.parties.map { p ->
        if (p.countryId == country.id) p.copy(isRuling = p.id == playerParty.id) else p
      }
      updatedCountryState = countryState.copy(rulingPartyId = playerParty.id)
      updatedAllCountries = snapshot.allCountriesState.map { st ->
        if (st.countryId == country.id) updatedCountryState else st
      }
    }

    val updatedPolitics: PoliticalProfile
    val updatedPlayer: com.lifeverse.core.model.Character
    val eventTitle: String
    val eventDescription: String
    val deltaSummary: String
    val newsHeadline: String
    val newsSummary: String
    val socialContent: String

    if (playerWon) {
      val newApproval = (54 + (campaign.debateScore - 50) / 5).coerceIn(38, 86)
      updatedPolitics = politics.copy(
        currentOfficeId = office.id,
        currentOfficeTitle = office.title,
        officeStartYear = date.year,
        officeTermEndYear = date.year + office.termYears,
        politicalInfluence = (politics.politicalInfluence + 14).coerceIn(0, 100),
        politicalReputation = (politics.politicalReputation + 8).coerceIn(0, 100),
        publicTrust = (politics.publicTrust + 5).coerceIn(0, 100),
        publicApproval = newApproval,
        politicalExperience = politics.politicalExperience + 6,
        campaignExperience = politics.campaignExperience + 5,
      )
      updatedPlayer = player.copy(
        happiness = (player.happiness + 10).coerceIn(0, 100),
        reputation = (player.reputation + 8).coerceIn(0, 100),
        stress = (player.stress + 3).coerceIn(0, 100),
      )
      eventTitle = "Elected ${office.title}!"
      eventDescription = "Won the ${office.title} election with ${formatOneDecimal(winnerCand.pollSharePct)}% vote share (${winnerCand.votesReceived} votes, turnout ${formatOneDecimal(turnoutPct)}%). $coalitionNote."
      deltaSummary = "Office: ${office.title} (${date.year}–${date.year + office.termYears}), Influence +14"
      newsHeadline = "${player.fullName} Elected ${office.title} in ${country.name}"
      newsSummary = "Taking ${formatOneDecimal(winnerCand.pollSharePct)}% on ${formatOneDecimal(turnoutPct)}% turnout, ${player.fullName} secured a ${office.termYears}-year mandate. $coalitionNote."
      socialContent = "Grateful to voters across ${country.name}! Honored to serve as ${office.title}. $coalitionNote"
    } else {
      val playerShare = playerCand?.pollSharePct ?: campaign.pollSharePct
      updatedPolitics = politics.copy(
        campaignExperience = politics.campaignExperience + 4,
        politicalExperience = politics.politicalExperience + 3,
        politicalConnections = (politics.politicalConnections + 3).coerceIn(0, 100),
        politicalReputation = (politics.politicalReputation - 2).coerceIn(0, 100),
      )
      updatedPlayer = player.copy(
        happiness = (player.happiness - 4).coerceIn(0, 100),
        stress = (player.stress + 4).coerceIn(0, 100),
      )
      eventTitle = "Election Result: ${office.title} Defeat"
      eventDescription = "Finished with ${formatOneDecimal(playerShare)}% behind ${winnerCand.candidateName} (${formatOneDecimal(winnerCand.pollSharePct)}%) in the ${office.title} race."
      deltaSummary = "Campaign Exp +4, Political Exp +3, Connections +3"
      newsHeadline = "${winnerCand.candidateName} Wins ${office.title} Contest Over ${player.fullName}"
      newsSummary = "${winnerCand.candidateName} prevailed with ${formatOneDecimal(winnerCand.pollSharePct)}% vote share; ${player.fullName} vowed to continue civic work."
      socialContent = "Congratulations to ${winnerCand.candidateName}. Thank you to every volunteer who stood with our ${formatOneDecimal(playerShare)}% campaign!"
    }

    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = eventTitle,
      description = eventDescription,
      deltaSummary = deltaSummary,
      isMajor = true,
      isNews = true,
    )
    val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val newsItem = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Politics",
      headline = newsHeadline,
      summary = newsSummary,
      impactTag = "ELECTION_RESULT",
    )
    val post = buildSocialPost(
      nextId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L,
      authorCharId = player.id,
      authorName = player.fullName,
      handle = buildHandle(player.fullName),
      date = date,
      content = socialContent,
      likes = if (playerWon) rng.nextInt(320, 1_400) else rng.nextInt(90, 380),
      reposts = if (playerWon) rng.nextInt(80, 460) else rng.nextInt(15, 95),
      isPlayerPost = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      politicalProfile = updatedPolitics,
      countryState = updatedCountryState,
      allCountriesState = updatedAllCountries,
      parties = updatedParties,
      elections = updatedElections,
      electionCandidates = updatedElectionCandidates,
      officeHolders = cleanedHolders,
      activeCampaign = null,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + newsItem).takeLast(SimulationEngine.MAX_RECENT_NEWS),
      socialPosts = (snapshot.socialPosts + post).takeLast(SimulationEngine.MAX_SOCIAL_POSTS),
    )

    val feedback = if (playerWon) {
      "Victory! Elected ${office.title} with ${formatOneDecimal(winnerCand.pollSharePct)}% vote share."
    } else {
      "Election finished: ${winnerCand.candidateName} won ${office.title} (${formatOneDecimal(winnerCand.pollSharePct)}%)."
    }

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = feedback,
      success = true,
    )
  }

  /**
   * Sponsors and simulates a legislative floor vote across [GameSnapshot.parties] seat counts and
   * ideological alignment, recording both [LegislatureBill] and [EconomicPolicyHistoryEntry].
   */
  fun proposeAndVoteBill(
    snapshot: GameSnapshot,
    title: String,
    category: String,
    fiscalImpact: Long,
    approvalImpact: Int,
    summary: String,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val heldOffice = getHeldOfficeConfig(snapshot)
      ?: return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Hold public office before sponsoring bills in ${country.legislatureName}.",
        success = false,
      )

    val cleanTitle = title.trim()
    val cleanCategory = category.trim()
    val cleanSummary = summary.trim()
    if (cleanTitle.isBlank() || cleanCategory.isBlank() || cleanSummary.isBlank()) {
      return EngineActionResult(snapshot, null, "Bill title, category, and summary cannot be empty.", success = false)
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val politics = snapshot.politicalProfile
    val countryParties = snapshot.parties.filter { it.countryId == country.id }.ifEmpty { snapshot.parties }
    val (targetEcon, targetSocial) = inferBillIdeology(cleanCategory, fiscalImpact, politics)
    val sponsorStrength = ((politics.politicalInfluence + politics.politicalConnections) / 400.0).coerceIn(0.0, 0.25)
    val macroPenalty = if (snapshot.countryState.macroCycle == MacroCycle.RECESSION && fiscalImpact < 0L) -0.08 else 0.0
    val useRegionalSeats = heldOffice.level.tierRank <= PoliticalLevel.REGIONAL.tierRank

    var votesFor = 0
    var votesAgainst = 0

    if (countryParties.isEmpty()) {
      votesFor = (54 + (politics.politicalInfluence / 4)).coerceIn(30, 85)
      votesAgainst = 100 - votesFor
    } else {
      for (party in countryParties) {
        val seats = if (useRegionalSeats && party.seatsRegional > 0) {
          party.seatsRegional
        } else {
          party.seatsNational.coerceAtLeast(1)
        }
        val econDist = abs(party.ideologyEconomic - targetEcon) / 100.0
        val socialDist = abs(party.ideologySocial - targetSocial) / 100.0
        val ideologicalFit = 1.0 - (econDist * 0.62 + socialDist * 0.38)
        val partyWhipBonus = when {
          party.id == politics.partyId && politics.isPartyLeader -> 0.42
          party.id == politics.partyId -> 0.30
          party.isRuling && politics.partyId != null &&
            countryParties.firstOrNull { it.id == politics.partyId }?.isRuling == true -> 0.14
          else -> 0.0
        }
        val popularPressure = (approvalImpact.coerceIn(-10, 10) * 0.012)
        val supportRatio = (
          ideologicalFit * 0.72 +
            partyWhipBonus +
            sponsorStrength +
            popularPressure +
            macroPenalty +
            (rng.nextDouble() - 0.5) * 0.08
          ).coerceIn(0.04, 0.96)

        val partyFor = (seats * supportRatio).roundToInt().coerceIn(0, seats)
        val partyAgainst = seats - partyFor
        votesFor += partyFor
        votesAgainst += partyAgainst
      }
    }

    val passed = votesFor > votesAgainst
    val status = if (passed) "PASSED" else "REJECTED"
    val nextBillId = (snapshot.bills.maxOfOrNull { it.id } ?: 0L) + 1L

    val bill = LegislatureBill(
      id = nextBillId,
      countryId = country.id,
      title = cleanTitle,
      category = cleanCategory,
      sponsorCharId = player.id,
      sponsoringPartyId = politics.partyId,
      proposedYear = date.year,
      status = status,
      votesFor = votesFor,
      votesAgainst = votesAgainst,
      fiscalImpact = fiscalImpact,
      approvalImpact = approvalImpact,
      summary = cleanSummary,
    )

    val nextHistoryId = (snapshot.economicPolicyHistory.maxOfOrNull { it.id } ?: 0L) + 1L
    val historyEntry = EconomicPolicyHistoryEntry(
      id = nextHistoryId,
      countryId = country.id,
      year = date.year,
      policyArea = cleanCategory,
      title = cleanTitle,
      actorName = player.fullName,
      actorOfficeTitle = heldOffice.title,
      summary = "$cleanSummary ($votesFor–$votesAgainst)",
      fiscalImpact = if (passed) fiscalImpact else 0L,
      approvalImpact = if (passed) approvalImpact else -1,
      outcomeStatus = status,
    )

    val effectiveApprovalDelta = if (passed) approvalImpact else -1
    val updatedCountryState = snapshot.countryState.copy(
      governmentApproval = (snapshot.countryState.governmentApproval + effectiveApprovalDelta).coerceIn(10, 95),
    )
    val updatedAllCountries = snapshot.allCountriesState.map { st ->
      if (st.countryId == country.id) updatedCountryState else st
    }
    val updatedPolitics = politics.copy(
      politicalExperience = politics.politicalExperience + 3,
      politicalInfluence = (politics.politicalInfluence + if (passed) 3 else 1).coerceIn(0, 100),
      politicalReputation = (politics.politicalReputation + if (passed) 2 else -1).coerceIn(0, 100),
      publicApproval = (politics.publicApproval + effectiveApprovalDelta).coerceIn(0, 100),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Bill $status: $cleanTitle",
      description = "Sponsored \"$cleanTitle\" ($cleanCategory) as ${heldOffice.title}; legislative vote finished $votesFor–$votesAgainst ($status).",
      deltaSummary = "Votes $votesFor–$votesAgainst, Experience +3",
      isMajor = passed,
      isNews = true,
    )
    val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val newsItem = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Politics",
      headline = "${country.legislatureName}: \"$cleanTitle\" $status ($votesFor–$votesAgainst)",
      summary = cleanSummary,
      impactTag = if (passed) "BILL_PASSED" else "BILL_REJECTED",
    )
    val post = buildSocialPost(
      nextId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L,
      authorCharId = player.id,
      authorName = player.fullName,
      handle = buildHandle(player.fullName),
      date = date,
      content = if (passed) {
        "Passed \"$cleanTitle\" ($votesFor–$votesAgainst)! Delivering on our policy mandate."
      } else {
        "\"$cleanTitle\" fell short ($votesFor–$votesAgainst), but the debate continues."
      },
      likes = rng.nextInt(60, 380),
      reposts = rng.nextInt(15, 120),
      isPlayerPost = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
      politicalProfile = updatedPolitics,
      countryState = updatedCountryState,
      allCountriesState = updatedAllCountries,
      bills = snapshot.bills + bill,
      economicPolicyHistory = snapshot.economicPolicyHistory + historyEntry,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + newsItem).takeLast(SimulationEngine.MAX_RECENT_NEWS),
      socialPosts = (snapshot.socialPosts + post).takeLast(SimulationEngine.MAX_SOCIAL_POSTS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Bill \"$cleanTitle\" $status by $votesFor–$votesAgainst.",
      success = true,
    )
  }

  /**
   * Steps down from the player's currently held political office while keeping any primary career
   * or party membership intact.
   */
  fun stepDownFromOffice(snapshot: GameSnapshot): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val heldOffice = getHeldOfficeConfig(snapshot)
      ?: return EngineActionResult(snapshot, null, "You do not currently hold public office.", success = false)

    val updatedPolitics = snapshot.politicalProfile.copy(
      currentOfficeId = null,
      currentOfficeTitle = null,
      officeStartYear = null,
      officeTermEndYear = null,
    )

    val updatedHolders = snapshot.officeHolders.map { holder ->
      if (holder.holderCharId == player.id &&
        holder.officeTypeId == heldOffice.id &&
        holder.termEndYear > date.year
      ) {
        holder.copy(termEndYear = date.year)
      } else {
        holder
      }
    }

    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Stepped Down as ${heldOffice.title}",
      description = "${player.fullName} resigned from the office of ${heldOffice.title} in ${country.name}.",
      deltaSummary = "Left ${heldOffice.title}",
      isMajor = true,
      isNews = true,
    )
    val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val newsItem = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Politics",
      headline = "${player.fullName} Steps Down as ${heldOffice.title}",
      summary = "${player.fullName} tendered resignation from ${heldOffice.title} to focus on other pursuits.",
      impactTag = "OFFICE_RESIGNATION",
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      politicalProfile = updatedPolitics,
      officeHolders = updatedHolders,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
      recentNews = (snapshot.recentNews + newsItem).takeLast(SimulationEngine.MAX_RECENT_NEWS),
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Stepped down from ${heldOffice.title}.",
      success = true,
    )
  }

  /**
   * Pursues appointment or parliamentary selection for constitutional offices with
   * `requiresElection == false` (such as Cabinet Minister, Chief Minister, Premier, or Prime Minister).
   */
  fun seekExecutiveAppointment(snapshot: GameSnapshot, officeId: String): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }

    val office = country.politicalOffices.firstOrNull { it.id == officeId }
      ?: return EngineActionResult(snapshot, null, "Office '$officeId' not found in ${country.name}.", success = false)

    if (office.requiresElection) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${office.title} requires winning a direct election campaign.",
        success = false,
      )
    }

    val age = player.ageAt(date)
    val requiredAge = maxOf(country.votingAge, office.minAge)
    if (age < requiredAge) {
      return EngineActionResult(snapshot, null, "${office.title} requires age $requiredAge+.", success = false)
    }

    val politics = snapshot.politicalProfile
    val heldOffice = getHeldOfficeConfig(snapshot)
    if (office.requiresLegislatureSeat) {
      val holdsValidSeat = when (office.level) {
        PoliticalLevel.REGIONAL ->
          heldOffice?.level == PoliticalLevel.REGIONAL || heldOffice?.level == PoliticalLevel.NATIONAL_LEGISLATURE
        else ->
          heldOffice != null && heldOffice.level.tierRank >= PoliticalLevel.NATIONAL_LEGISLATURE.tierRank
      }
      if (!holdsValidSeat) {
        return EngineActionResult(
          snapshot = snapshot,
          loggedEvent = null,
          feedbackMessage = "${office.title} requires currently holding an elected legislative seat.",
          success = false,
        )
      }
    }

    val isTopGovernmentHead = office.level == PoliticalLevel.HEAD_OF_STATE ||
      office.id.contains("prime_minister") ||
      office.id.contains("chief_minister") ||
      office.id.contains("premier")

    if (isTopGovernmentHead && (politics.partyId == null || !politics.isPartyLeader)) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Leading government as ${office.title} requires being leader of a political party.",
        success = false,
      )
    }

    if (politics.politicalInfluence < 30 || politics.politicalConnections < 25) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Executive appointment to ${office.title} requires Political Influence >= 30 and Connections >= 25.",
        success = false,
      )
    }

    val regionId = if (office.level.tierRank <= PoliticalLevel.REGIONAL.tierRank) country.findCity(player.cityId).regionId else null
    val nextHolderId = (snapshot.officeHolders.maxOfOrNull { it.id } ?: 0L) + 1L
    val newHolder = GovernmentOfficeHolder(
      id = nextHolderId,
      countryId = country.id,
      regionId = regionId,
      officeTypeId = office.id,
      officeTitle = office.title,
      holderCharId = player.id,
      holderName = player.fullName,
      partyId = politics.partyId,
      termStartYear = date.year,
      termEndYear = date.year + office.termYears,
      approvalRating = politics.publicApproval,
      isAppointed = true,
    )

    val updatedHolders = snapshot.officeHolders.map { holder ->
      when {
        holder.countryId == country.id && holder.officeTypeId == office.id && holder.termEndYear > date.year ->
          holder.copy(termEndYear = date.year)
        holder.holderCharId == player.id && holder.termEndYear > date.year ->
          holder.copy(termEndYear = date.year)
        else -> holder
      }
    } + newHolder

    val updatedPolitics = politics.copy(
      currentOfficeId = office.id,
      currentOfficeTitle = office.title,
      officeStartYear = date.year,
      officeTermEndYear = date.year + office.termYears,
      politicalInfluence = (politics.politicalInfluence + 12).coerceIn(0, 100),
      politicalReputation = (politics.politicalReputation + 6).coerceIn(0, 100),
      politicalExperience = politics.politicalExperience + 5,
    )

    var updatedParties = snapshot.parties
    var updatedCountryState = snapshot.countryState
    var updatedAllCountries = snapshot.allCountriesState
    if (isTopGovernmentHead && office.level.tierRank >= PoliticalLevel.NATIONAL_EXECUTIVE.tierRank && politics.partyId != null) {
      updatedParties = snapshot.parties.map { p ->
        if (p.countryId == country.id) p.copy(isRuling = p.id == politics.partyId) else p
      }
      updatedCountryState = snapshot.countryState.copy(rulingPartyId = politics.partyId)
      updatedAllCountries = snapshot.allCountriesState.map { st ->
        if (st.countryId == country.id) updatedCountryState else st
      }
    }

    val seqNo = snapshot.world.nextSequenceNo
    val event = buildPoliticalEvent(
      sequenceNo = seqNo,
      date = date,
      title = "Appointed ${office.title}",
      description = "${player.fullName} assumed office as ${office.title} in ${country.name}.",
      deltaSummary = "Office: ${office.title}, Influence +12",
      isMajor = true,
      isNews = true,
    )
    val newsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val news = NewsItem(
      id = newsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Politics",
      headline = "${player.fullName} Sworn In as ${office.title}",
      summary = "Following parliamentary and executive consultations, ${player.fullName} takes charge as ${office.title}.",
      impactTag = "EXECUTIVE_APPOINTMENT",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        politicalProfile = updatedPolitics,
        countryState = updatedCountryState,
        allCountriesState = updatedAllCountries,
        parties = updatedParties,
        officeHolders = updatedHolders,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
        recentNews = (snapshot.recentNews + news).takeLast(SimulationEngine.MAX_RECENT_NEWS),
      ),
      loggedEvent = event,
      feedbackMessage = "Sworn in as ${office.title}!",
      success = true,
    )
  }

  private fun validateOfficeQualification(
    office: PoliticalOfficeConfig,
    politics: PoliticalProfile,
    heldOffice: PoliticalOfficeConfig?,
  ): String? {
    val hasParty = politics.partyId != null
    val heldRank = heldOffice?.level?.tierRank ?: 0
    return when (office.level) {
      PoliticalLevel.LOCAL ->
        if (hasParty || politics.politicalExperience >= 2 || politics.politicalInfluence >= 10 || heldRank >= 1) {
          null
        } else {
          "Gain civic experience (2+) or join a political party before campaigning for ${office.title}."
        }
      PoliticalLevel.REGIONAL ->
        if ((hasParty && politics.politicalExperience >= 4) ||
          (politics.politicalExperience >= 8 && politics.politicalInfluence >= 18) ||
          heldRank >= PoliticalLevel.LOCAL.tierRank
        ) {
          null
        } else {
          "Regional office (${office.title}) requires party backing with Experience >= 4, prior local office, or strong independent stature (Exp >= 8, Influence >= 18)."
        }
      PoliticalLevel.NATIONAL_LEGISLATURE ->
        if ((hasParty && politics.politicalExperience >= 8) ||
          (politics.politicalExperience >= 14 && politics.politicalInfluence >= 28) ||
          heldRank >= PoliticalLevel.LOCAL.tierRank
        ) {
          null
        } else {
          "National Legislature (${office.title}) requires prior public office, party backing with Experience >= 8, or independent Influence >= 28 & Exp >= 14."
        }
      PoliticalLevel.NATIONAL_EXECUTIVE, PoliticalLevel.HEAD_OF_STATE ->
        if ((hasParty && (politics.isPartyLeader || politics.politicalExperience >= 14)) ||
          (politics.politicalExperience >= 18 && politics.politicalInfluence >= 35) ||
          heldRank >= PoliticalLevel.REGIONAL.tierRank
        ) {
          null
        } else {
          "${office.title} requires Regional/National office experience, party leadership, or Influence >= 35 with Experience >= 18."
        }
    }
  }

  private fun macroAlignmentScore(
    cycle: MacroCycle,
    govApproval: Int,
    isRulingPartyCandidate: Boolean,
  ): Double {
    val cycleShift = when (cycle) {
      MacroCycle.EXPANSION -> if (isRulingPartyCandidate) 5.0 else -2.0
      MacroCycle.STEADY -> if (isRulingPartyCandidate) 1.5 else 0.5
      MacroCycle.SLOWDOWN -> if (isRulingPartyCandidate) -4.5 else 4.0
      MacroCycle.RECESSION -> if (isRulingPartyCandidate) -9.0 else 7.5
    }
    val approvalShift = if (isRulingPartyCandidate) {
      (govApproval - 50) * 0.22
    } else {
      (50 - govApproval) * 0.16
    }
    return cycleShift + approvalShift
  }

  private fun rebalanceCandidatePolls(
    candidates: List<ElectionCandidate>,
    electionId: Long,
    playerId: Long,
    newPlayerPoll: Double,
    newDebateScore: Int,
    newMediaCoverage: Int,
    updatedBudget: Long,
  ): List<ElectionCandidate> {
    val active = candidates.filter { it.electionId == electionId }
    if (active.isEmpty()) return candidates
    val rivals = active.filter { it.characterId != playerId }
    val clampedPlayerPoll = newPlayerPoll.coerceIn(2.0, 82.0)
    val remainingPool = (100.0 - clampedPlayerPoll).coerceAtLeast(1.0)
    val rivalSum = rivals.sumOf { it.pollSharePct }.coerceAtLeast(1.0)

    return candidates.map { cand ->
      when {
        cand.electionId != electionId -> cand
        cand.characterId == playerId -> cand.copy(
          pollSharePct = roundTwoDecimals(clampedPlayerPoll),
          debateScore = newDebateScore,
          mediaCoverage = newMediaCoverage,
          campaignBudget = updatedBudget,
        )
        else -> cand.copy(
          pollSharePct = roundTwoDecimals((cand.pollSharePct / rivalSum) * remainingPool),
        )
      }
    }
  }

  private fun buildCoalitionNote(
    winnerPartyId: String?,
    winnerSharePct: Double,
    parties: List<PoliticalParty>,
  ): String {
    val winnerParty = winnerPartyId?.let { id -> parties.firstOrNull { it.id == id } }
      ?: return "Independent Civic Coalition"
    if (winnerSharePct >= 50.0) {
      return "Majority Mandate (${winnerParty.shortCode})"
    }
    val ally = parties
      .filter { it.id != winnerParty.id }
      .minByOrNull {
        abs(it.ideologyEconomic - winnerParty.ideologyEconomic) +
          abs(it.ideologySocial - winnerParty.ideologySocial)
      }
    return if (ally != null) {
      "Coalition & Confidence Accord (${winnerParty.shortCode} + ${ally.shortCode})"
    } else {
      "Minority Mandate (${winnerParty.shortCode})"
    }
  }

  private fun inferBillIdeology(
    category: String,
    fiscalImpact: Long,
    politics: PoliticalProfile,
  ): Pair<Int, Int> {
    val lower = category.lowercase()
    return when {
      lower.contains("health") || lower.contains("welfare") || lower.contains("education") || lower.contains("social") || lower.contains("pension") ->
        32 to 68
      lower.contains("tax") || lower.contains("business") || lower.contains("dereg") || lower.contains("privat") || lower.contains("trade") ->
        74 to 48
      lower.contains("climate") || lower.contains("green") || lower.contains("labor") || lower.contains("wage") ->
        30 to 76
      lower.contains("defense") || lower.contains("security") || lower.contains("justice") ->
        58 to 38
      else -> {
        val fiscalEcon = if (fiscalImpact > 0L) 38 else if (fiscalImpact < 0L) 68 else 50
        ((fiscalEcon + politics.ideologyEconomic) / 2) to politics.ideologySocial
      }
    }
  }

  private fun nudgePartyPopularity(
    parties: List<PoliticalParty>,
    countryId: String,
    targetPartyId: String,
    deltaPct: Double,
  ): List<PoliticalParty> {
    val countryParties = parties.filter { it.countryId == countryId }
    if (countryParties.isEmpty()) return parties
    val raw = countryParties.map { p ->
      if (p.id == targetPartyId) (p.popularityPct + deltaPct).coerceIn(2.0, 75.0)
      else p.popularityPct.coerceIn(2.0, 75.0)
    }
    val total = raw.sum().coerceAtLeast(1.0)
    val normalizedById = countryParties.mapIndexed { idx, p ->
      p.id to roundTwoDecimals((raw[idx] / total) * 100.0)
    }.toMap()
    return parties.map { p ->
      normalizedById[p.id]?.let { newPop -> p.copy(popularityPct = newPop) } ?: p
    }
  }

  private fun pickInterimLeaderName(country: CountryConfig, rng: DeterministicRng): String {
    val pool = if (rng.chance(0.5)) country.maleFirstNames else country.femaleFirstNames
    val first = if (pool.isNotEmpty()) rng.pick(pool) else "Jordan"
    val last = if (country.lastNames.isNotEmpty()) rng.pick(country.lastNames) else "Vance"
    return "$first $last"
  }

  private fun localizeUsd(usdAmount: Long, country: CountryConfig): Long {
    val raw = usdAmount * country.currency.usdExchangeRate.coerceAtLeast(0.5)
    return ((raw / 50.0).roundToLong() * 50L).coerceAtLeast(50L)
  }

  private fun buildPoliticalEvent(
    sequenceNo: Long,
    date: SimDate,
    title: String,
    description: String,
    deltaSummary: String,
    isMajor: Boolean = false,
    isNews: Boolean = false,
  ): LifeEventRecord =
    LifeEventRecord(
      id = sequenceNo,
      sequenceNo = sequenceNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.POLITICAL,
      title = title,
      description = description,
      choiceMade = null,
      deltaSummary = deltaSummary,
      isMajor = isMajor,
      isPolitical = true,
      isNews = isNews,
    )

  private fun buildSocialPost(
    nextId: Long,
    authorCharId: Long,
    authorName: String,
    handle: String,
    date: SimDate,
    content: String,
    likes: Int,
    reposts: Int,
    isPlayerPost: Boolean,
  ): SocialPost =
    SocialPost(
      id = nextId,
      authorCharId = authorCharId,
      authorName = authorName,
      handle = handle,
      year = date.year,
      month = date.month,
      content = content,
      likes = likes.coerceAtLeast(0),
      reposts = reposts.coerceAtLeast(0),
      isPlayerPost = isPlayerPost,
    )

  private fun buildHandle(fullName: String): String {
    val cleaned = fullName.lowercase().filter { it.isLetterOrDigit() }
    return "@${cleaned.ifBlank { "citizen" }}"
  }

  private fun roundTwoDecimals(value: Double): Double =
    (value * 100.0).roundToLong() / 100.0

  private fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToLong()
    val whole = tenths / 10L
    val frac = abs(tenths % 10L)
    return "$whole.$frac"
  }

  companion object {
    const val STATUS_CAMPAIGNING: String = "CAMPAIGNING"
    const val STATUS_COMPLETED: String = "COMPLETED"
  }
}
