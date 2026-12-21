package com.lifeverse.core.engine

import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.CareerWorkplaceState
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.ChildhoodProfile
import com.lifeverse.core.model.CriminalProfile
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.DynastyState
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.FameProfile
import com.lifeverse.core.model.FamilySecretRecord
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.GenerationRecord
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LifePathType
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.PrisonState
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SuccessorCandidate
import com.lifeverse.core.model.WillStrategy
import kotlin.math.roundToLong

/**
 * Coordinates generational succession (continuing as a son/daughter), estate inheritance & tax,
 * business succession, contested wills, family secrets, multi-generation lineage, and life paths.
 */
class GenerationalEngine {

  fun getEligibleSuccessors(snapshot: GameSnapshot): List<SuccessorCandidate> {
    val children = snapshot.relationships.filter {
      it.relationType == RelationshipType.CHILD && it.targetAlive
    }
    if (children.isEmpty()) return emptyList()

    val detailsById = snapshot.npcDetails.associateBy { it.characterId }
    val strategy = snapshot.dynastyState.willStrategy
    val designatedId = snapshot.dynastyState.designatedHeirCharId
    val survivingSpouse = snapshot.relationships.any {
      it.relationType == RelationshipType.SPOUSE && it.targetAlive
    }
    val liquidEstate = (snapshot.player.cash + snapshot.player.savings + snapshot.player.retirementSavings - snapshot.player.debt)
      .coerceAtLeast(0L)
    val estateAfterCharity = if (strategy == WillStrategy.CHARITY_TRUST) (liquidEstate * 0.60).roundToLong() else liquidEstate
    val spouseSlice = if (survivingSpouse && children.isNotEmpty()) (estateAfterCharity * 0.25).roundToLong() else 0L
    val distributable = (estateAfterCharity - spouseSlice).coerceAtLeast(0L)

    val activeBusinesses = snapshot.businesses.count { it.status == BusinessEngine.STATUS_ACTIVE }
    val propertiesCount = snapshot.properties.size
    val vehiclesCount = snapshot.vehicles.size
    val luxuryCount = snapshot.luxuryAssets.size

    return children.map { child ->
      val detail = detailsById[child.targetCharId]
      val share = when {
        children.size == 1 -> distributable
        strategy == WillStrategy.DESIGNATED_HEIR && child.targetCharId == designatedId -> (distributable * 0.75).roundToLong()
        strategy == WillStrategy.DESIGNATED_HEIR && designatedId != null -> {
          ((distributable * 0.25) / (children.size - 1).coerceAtLeast(1)).roundToLong()
        }
        else -> distributable / children.size.coerceAtLeast(1)
      }
      val hasDispute = children.size > 1 && (
        (strategy == WillStrategy.DESIGNATED_HEIR && designatedId != null) ||
          children.any { it.drama >= 50 || it.closeness < 40 }
        )
      val disputeNote = when {
        strategy == WillStrategy.DESIGNATED_HEIR && children.size > 1 -> "Siblings may contest the 75% unequal will allocation."
        children.any { it.drama >= 50 } -> "Estranged family tensions could trigger probate dispute."
        else -> ""
      }

      SuccessorCandidate(
        characterId = child.targetCharId,
        fullName = child.targetName,
        age = detail?.age ?: child.targetAge,
        gender = detail?.gender ?: Gender.FEMALE,
        occupationTitle = detail?.occupationTitle ?: child.targetOccupation,
        educationLabel = if ((detail?.age ?: child.targetAge) >= 21) "Adult Graduate / Independent" else child.targetOccupation,
        netWorth = detail?.netWorth ?: 0L,
        closeness = child.closeness,
        maritalStatus = detail?.maritalStatus ?: MaritalStatus.SINGLE,
        estimatedInheritanceCash = share,
        willInheritBusinessesCount = if (strategy != WillStrategy.DESIGNATED_HEIR || child.targetCharId == designatedId || designatedId == null) activeBusinesses else 0,
        willInheritPropertiesCount = propertiesCount,
        willInheritVehiclesCount = vehiclesCount,
        willInheritLuxuryCount = luxuryCount,
        hasDisputeRisk = hasDispute,
        disputeNote = disputeNote,
        requiresGuardianship = (detail?.age ?: child.targetAge) < 18,
      )
    }.sortedByDescending { it.age }
  }

  fun setWillStrategy(
    snapshot: GameSnapshot,
    strategy: WillStrategy,
    designatedHeirCharId: Long? = null,
  ): EngineActionResult {
    if (!snapshot.player.isAlive) {
      return EngineActionResult(snapshot, null, "Cannot modify will posthumously.", success = false)
    }
    val validDesignated = if (strategy == WillStrategy.DESIGNATED_HEIR) {
      designatedHeirCharId ?: snapshot.relationships.firstOrNull { it.relationType == RelationshipType.CHILD && it.targetAlive }?.targetCharId
    } else {
      null
    }
    val updatedDynasty = snapshot.dynastyState.copy(
      willStrategy = strategy,
      designatedHeirCharId = validDesignated,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(dynastyState = updatedDynasty),
      loggedEvent = null,
      feedbackMessage = "Estate will updated to ${strategy.label}.",
      success = true,
    )
  }

  /**
   * Transitions control from deceased [GameSnapshot.player] to chosen child [successorCharId],
   * transferring assets/businesses/reputation cleanly while keeping the evolving world intact.
   */
  fun continueAsSuccessor(snapshot: GameSnapshot, successorCharId: Long): EngineActionResult {
    val deceased = snapshot.player
    if (deceased.isAlive) {
      return EngineActionResult(snapshot, null, "Successor selection is available after passing away.", success = false)
    }

    val candidates = getEligibleSuccessors(snapshot)
    val chosen = candidates.firstOrNull { it.characterId == successorCharId }
      ?: return EngineActionResult(snapshot, null, "Selected child is not an eligible living successor.", success = false)

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val city = country.findCity(deceased.cityId)
    val prevDynasty = snapshot.dynastyState
    val detailsById = snapshot.npcDetails.associateBy { it.characterId }
    val childDetail = detailsById[chosen.characterId]

    // 1. Archive deceased parent into Dynasty ancestors history
    val deathYear = deceased.deathYear ?: date.year
    val lifespan = (deathYear - deceased.birthDate.year).coerceAtLeast(0)
    val prevCareerTitle = snapshot.careerHistory.lastOrNull()?.title ?: deceased.occupationTitle
    val parentGenRecord = GenerationRecord(
      generationNumber = prevDynasty.generationNumber,
      characterId = deceased.id,
      fullName = deceased.fullName,
      birthYear = deceased.birthDate.year,
      deathYear = deathYear,
      lifespan = lifespan,
      countryId = deceased.countryId,
      cityName = city.name,
      peakOccupation = prevCareerTitle,
      highestPoliticalOffice = snapshot.politicalProfile.currentOfficeTitle,
      peakNetWorth = snapshot.totalComprehensiveWealth(),
      fameLevel = snapshot.fameProfile.fameScore,
      wasIncarcerated = snapshot.criminalProfile.criminalRecords.any { it.sentenceYears > 0 },
      achievementsUnlocked = snapshot.achievements.count { it.isUnlocked },
      legacyHighlight = buildLegacyHighlight(deceased, snapshot),
    )

    // 2. Estate tax + dispute settlement + inheritance payout
    val rawCashShare = chosen.estimatedInheritanceCash
    val taxThreshold = (200_000.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val estateTax = if (rawCashShare > taxThreshold) ((rawCashShare - taxThreshold) * 0.10).roundToLong() else 0L
    val disputeLoss = if (chosen.hasDisputeRisk && rng.chance(0.45)) (rawCashShare * 0.12).roundToLong() else 0L
    val netInheritedCash = (rawCashShare - estateTax - disputeLoss).coerceAtLeast(0L)

    val heirBirthYear = childDetail?.birthYear ?: (date.year - chosen.age)
    val heirBirthDate = SimDate(heirBirthYear, date.month, date.day.coerceIn(1, 28))
    val heirEduStage = when {
      chosen.age >= 22 -> EducationStage.UNIVERSITY
      chosen.age >= 18 -> EducationStage.SECONDARY
      chosen.age >= 12 -> EducationStage.SECONDARY
      chosen.age >= 6 -> EducationStage.PRIMARY
      else -> EducationStage.NONE
    }
    val isAdultWorking = chosen.age >= 22 && !chosen.occupationTitle.contains("Student", ignoreCase = true)
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val heirIncomeAnnual = if (isAdultWorking) (childDetail?.annualIncome ?: (38_000.0 * exchange).roundToLong()) else 0L

    // Inherit blended traits from parent + individuality
    val heirTraits = PersonalityTraits(
      ambition = ((deceased.traits.ambition * 0.35 + rng.nextInt(35, 85) * 0.65)).toInt(),
      intelligence = ((deceased.traits.intelligence * 0.35 + rng.nextInt(38, 88) * 0.65)).toInt(),
      creativity = ((deceased.traits.creativity * 0.30 + rng.nextInt(35, 85) * 0.70)).toInt(),
      discipline = ((deceased.traits.discipline * 0.35 + rng.nextInt(35, 85) * 0.65)).toInt(),
      charisma = ((deceased.traits.charisma * 0.35 + rng.nextInt(35, 85) * 0.65)).toInt(),
      empathy = ((deceased.traits.empathy * 0.35 + rng.nextInt(40, 88) * 0.65)).toInt(),
      sociability = ((deceased.traits.sociability * 0.30 + rng.nextInt(35, 85) * 0.70)).toInt(),
      riskTolerance = ((deceased.traits.riskTolerance * 0.35 + rng.nextInt(30, 85) * 0.65)).toInt(),
      patience = ((deceased.traits.patience * 0.35 + rng.nextInt(35, 85) * 0.65)).toInt(),
    ).clamped()

    val charityBonus = if (prevDynasty.willStrategy == WillStrategy.CHARITY_TRUST) 12 else 0
    val dynastyRep = ((prevDynasty.familyReputation * 0.6) + (deceased.reputation * 0.4) + charityBonus / 2)
      .toInt()
      .coerceIn(10, 100)
    val startingRep = ((dynastyRep * 0.55) + 15 + charityBonus).toInt().coerceIn(5, 95)

    val heirPlayer = Character(
      id = chosen.characterId,
      isPlayer = true,
      fullName = chosen.fullName,
      gender = chosen.gender,
      birthDate = heirBirthDate,
      deathYear = null,
      isAlive = true,
      countryId = childDetail?.countryId ?: deceased.countryId,
      cityId = childDetail?.cityId ?: deceased.cityId,
      backgroundTier = deceased.backgroundTier,
      familyBackgroundLabel = prevDynasty.dynastyName.ifBlank { "${deceased.fullName.substringAfterLast(" ")} Dynasty (Gen ${prevDynasty.generationNumber + 1})" },
      traits = heirTraits,
      health = rng.nextInt(78, 96),
      happiness = (chosen.closeness * 0.4 + 35).toInt().coerceIn(30, 90),
      looks = rng.nextInt(55, 92),
      reputation = startingRep,
      karma = 55 + charityBonus / 2,
      stress = if (chosen.hasDisputeRisk) 24 else 12,
      cash = netInheritedCash + (childDetail?.netWorth ?: 0L).coerceAtLeast(0L),
      savings = 0L,
      debt = 0L,
      retirementSavings = 0L,
      monthlyIncome = (heirIncomeAnnual / 12L).coerceAtLeast(0L),
      monthlyExpenses = 0L,
      maritalStatus = chosen.maritalStatus,
      educationStage = heirEduStage,
      educationDescription = heirEduStage.label,
      occupationId = if (isAdultWorking) "prof_analyst" else null,
      occupationTitle = chosen.occupationTitle,
      employerName = if (isAdultWorking) "${city.name} Partners" else "Family Estate",
      careerLevel = if (isAdultWorking) 2 else 0,
      jobPerformance = 65,
      workExperienceYears = (chosen.age - 22).coerceAtLeast(0),
    )

    // 3. Transfer ownership of businesses, properties, vehicles & luxury collectibles
    val transferredBusinesses = snapshot.businesses.map { biz ->
      if (biz.status == BusinessEngine.STATUS_ACTIVE && chosen.willInheritBusinessesCount > 0) {
        biz.copy(ownerCharId = heirPlayer.id)
      } else {
        biz
      }
    }
    val inheritedBizIds = prevDynasty.inheritedBusinessIds +
      transferredBusinesses.filter { it.ownerCharId == heirPlayer.id && it.status == BusinessEngine.STATUS_ACTIVE }.map { it.id }

    val transferredProperties = snapshot.properties.map { it.copy(ownerCharId = heirPlayer.id) }
    val transferredVehicles = snapshot.vehicles.map { it.copy(ownerCharId = heirPlayer.id) }
    val transferredLuxury = snapshot.luxuryAssets.map { it.copy(ownerCharId = heirPlayer.id) }

    // 4. Rebuild relationships cleanly from heir's perspective
    var nextRelId = (snapshot.relationships.maxOfOrNull { it.id } ?: 0L) + 10L
    val newRelationships = mutableListOf<RelationshipRecord>()
    // Memorialize deceased parent
    newRelationships.add(
      RelationshipRecord(
        id = nextRelId++,
        sourceCharId = heirPlayer.id,
        targetCharId = deceased.id,
        targetName = deceased.fullName,
        targetAge = lifespan,
        targetOccupation = "Deceased (${prevDynasty.generationNumber} Gen)",
        relationType = RelationshipType.PARENT,
        closeness = chosen.closeness,
        trust = 85,
        romance = 0,
        drama = 0,
        startedYear = heirBirthYear,
        isActive = false,
        targetAlive = false,
      )
    )
    snapshot.relationships.forEach { rel ->
      if (rel.targetCharId == heirPlayer.id) return@forEach
      val mappedType = when (rel.relationType) {
        RelationshipType.SPOUSE -> RelationshipType.PARENT
        RelationshipType.CHILD -> RelationshipType.SIBLING
        RelationshipType.SIBLING -> RelationshipType.EXTENDED
        RelationshipType.PARENT -> RelationshipType.EXTENDED
        RelationshipType.EXTENDED -> RelationshipType.EXTENDED
        else -> return@forEach
      }
      val extraDrama = if (mappedType == RelationshipType.SIBLING && disputeLoss > 0L) 25 else 0
      newRelationships.add(
        rel.copy(
          id = nextRelId++,
          sourceCharId = heirPlayer.id,
          relationType = mappedType,
          drama = (rel.drama + extraDrama).coerceIn(0, 100),
        )
      )
    }

    // 5. Generate family secret if rare or dispute occurred
    val newSecrets = prevDynasty.familySecrets.toMutableList()
    if (rng.chance(0.55) || prevDynasty.generationNumber == 1) {
      val secretId = "sec_gen_${prevDynasty.generationNumber + 1}_${rng.nextInt(100, 999)}"
      val (title, desc) = if (snapshot.criminalProfile.criminalRecords.any { !it.isExpunged }) {
        "Hidden Underworld Ledger" to "Uncovered archived financial ledgers tied to ${deceased.fullName}'s earlier controversies."
      } else if (disputeLoss > 0L) {
        "Contested Codicil Letter" to "A rival relative claims ${deceased.fullName} signed a late private amendment to the estate will."
      } else {
        "Sealed Family Trust Letter" to "Found a locked vault letter revealing an unwritten promise made by ${deceased.fullName}."
      }
      newSecrets.add(
        FamilySecretRecord(
          id = secretId,
          title = title,
          description = desc,
          severity = rng.nextInt(2, 5),
          revealedYear = date.year,
          isDiscovered = true,
          isResolved = false,
          reputationRisk = rng.nextInt(8, 18),
        )
      )
    }

    // 6. Inherit partial political connections & celebrity shadow fame
    val newPolitics = PoliticalProfile(
      characterId = heirPlayer.id,
      politicalConnections = (snapshot.politicalProfile.politicalConnections / 2).coerceIn(0, 60),
      politicalInfluence = (snapshot.politicalProfile.politicalInfluence / 3).coerceIn(0, 45),
      publicTrust = 50,
    )
    val newFame = FameProfile(
      fameScore = (snapshot.fameProfile.fameScore / 4).coerceIn(0, 40),
      followersCount = snapshot.fameProfile.followersCount / 8L,
      publicApproval = 55,
    )

    val heirCareers = if (isAdultWorking) {
      listOf(
        CareerRecord(
          id = 1L,
          characterId = heirPlayer.id,
          professionId = "prof_analyst",
          title = heirPlayer.occupationTitle,
          employerName = heirPlayer.employerName,
          sector = "Business & Operations",
          startYear = (date.year - heirPlayer.workExperienceYears.coerceAtLeast(1)).coerceAtLeast(heirBirthYear + 21),
          endYear = null,
          annualSalary = heirIncomeAnnual,
          isFreelance = false,
          isCurrent = true,
        )
      )
    } else {
      emptyList()
    }

    val updatedDynasty = DynastyState(
      generationNumber = prevDynasty.generationNumber + 1,
      dynastyName = prevDynasty.dynastyName.ifBlank { "${deceased.fullName.substringAfterLast(" ")} Lineage" },
      familyReputation = dynastyRep,
      familyPrestige = (prevDynasty.familyPrestige + 12 + charityBonus + if (transferredBusinesses.any { it.ownerCharId == heirPlayer.id }) 8 else 0).coerceIn(0, 100),
      totalLegacyWealthTransferred = prevDynasty.totalLegacyWealthTransferred + netInheritedCash,
      willStrategy = WillStrategy.EQUAL_SPLIT,
      designatedHeirCharId = null,
      ancestors = prevDynasty.ancestors + parentGenRecord,
      familySecrets = newSecrets,
      inheritedBusinessIds = inheritedBizIds,
      inheritedResponsibilities = buildList {
        if (transferredBusinesses.any { it.ownerCharId == heirPlayer.id && it.status == BusinessEngine.STATUS_ACTIVE }) {
          add("Steward ${transferredBusinesses.count { it.status == BusinessEngine.STATUS_ACTIVE }} inherited business(es)")
        }
        if (chosen.requiresGuardianship) add("Estate held in family trust until age 18")
        if (disputeLoss > 0L) add("Mend contested inheritance tensions with siblings")
      },
    )

    val seqNo = snapshot.world.nextSequenceNo
    val disputeMsg = if (disputeLoss > 0L) " Sibling legal challenge settled for ${country.currency.format(disputeLoss)}." else ""
    val successionEvent = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.DYNASTY,
      title = "Generation ${updatedDynasty.generationNumber}: ${heirPlayer.fullName}",
      description = "Continued the ${updatedDynasty.dynastyName} as ${heirPlayer.fullName} (age ${chosen.age}), inheriting ${country.currency.format(netInheritedCash)}, ${transferredProperties.size} property(s), and ${transferredBusinesses.count { it.ownerCharId == heirPlayer.id }} business(es).$disputeMsg",
      deltaSummary = "Inherited ${country.currency.format(netInheritedCash)}",
      isMajor = true,
    )

    val updatedWorld = snapshot.world.copy(
      playerCharacterId = heirPlayer.id,
      rngState = rng.snapshot(),
      nextSequenceNo = seqNo + 1L,
    )

    val updatedSnapshot = snapshot.copy(
      world = updatedWorld,
      player = heirPlayer,
      politicalProfile = newPolitics,
      relationships = newRelationships,
      educationHistory = emptyList(),
      careerHistory = heirCareers,
      businesses = transferredBusinesses,
      properties = transferredProperties,
      vehicles = transferredVehicles,
      luxuryAssets = transferredLuxury,
      accounts = emptyList(),
      loans = emptyList(),
      examRecords = emptyList(),
      criminalProfile = CriminalProfile(),
      prisonState = PrisonState(),
      fameProfile = newFame,
      childhoodProfile = ChildhoodProfile(),
      workplaceState = CareerWorkplaceState(),
      pendingInterview = null,
      pendingEvent = null,
      dynastyState = updatedDynasty,
      recentEvents = (snapshot.recentEvents + successionEvent).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = successionEvent,
      feedbackMessage = "Welcome, ${heirPlayer.fullName} (Generation ${updatedDynasty.generationNumber})!",
      success = true,
    )
  }

  fun resolveFamilySecret(
    snapshot: GameSnapshot,
    secretId: String,
    embraceTransparency: Boolean,
  ): EngineActionResult {
    val secrets = snapshot.dynastyState.familySecrets
    val idx = secrets.indexOfFirst { it.id == secretId }
    if (idx < 0) return EngineActionResult(snapshot, null, "Family secret not found.", success = false)
    val secret = secrets[idx]
    if (secret.isResolved) return EngineActionResult(snapshot, null, "This family matter is already settled.", success = false)

    val country = snapshot.countryConfig
    val sealCost = (3_500.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    if (!embraceTransparency && snapshot.player.cash < sealCost) {
      return EngineActionResult(snapshot, null, "Legal settlement requires ${country.currency.formatExact(sealCost)}.", success = false)
    }

    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val updatedSecret = secret.copy(isResolved = true)
    val updatedSecrets = secrets.toMutableList().apply { set(idx, updatedSecret) }

    val (updatedPlayer, updatedDynasty, msg) = if (embraceTransparency) {
      Triple(
        snapshot.player.copy(
          karma = (snapshot.player.karma + 6).coerceIn(0, 100),
          reputation = (snapshot.player.reputation - secret.reputationRisk / 2).coerceIn(0, 100),
          stress = (snapshot.player.stress - 8).coerceIn(0, 100),
        ),
        snapshot.dynastyState.copy(
          familyReputation = (snapshot.dynastyState.familyReputation + 4).coerceIn(0, 100),
          familySecrets = updatedSecrets,
        ),
        "Shared the truth behind '${secret.title}' openly; long-term integrity rose.",
      )
    } else {
      Triple(
        snapshot.player.copy(
          cash = snapshot.player.cash - sealCost,
          reputation = (snapshot.player.reputation + 4).coerceIn(0, 100),
          stress = (snapshot.player.stress - 5).coerceIn(0, 100),
        ),
        snapshot.dynastyState.copy(
          familyPrestige = (snapshot.dynastyState.familyPrestige + 5).coerceIn(0, 100),
          familySecrets = updatedSecrets,
        ),
        "Quietly settled '${secret.title}' through family attorneys (${country.currency.format(sealCost)}).",
      )
    }

    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.DYNASTY,
      title = "Resolved: ${secret.title}",
      description = msg,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        dynastyState = updatedDynasty,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = msg,
      success = true,
    )
  }

  /** Evaluates active primary Life Paths based on real simulated state across systems. */
  fun evaluateActiveLifePaths(snapshot: GameSnapshot): List<LifePathType> {
    val paths = mutableListOf<LifePathType>()
    if (snapshot.dynastyState.generationNumber >= 2) paths.add(LifePathType.DYNASTY)
    if (snapshot.businesses.any { it.status == BusinessEngine.STATUS_ACTIVE }) paths.add(LifePathType.ENTREPRENEUR)
    if (snapshot.politicalProfile.isActiveInPolitics) paths.add(LifePathType.POLITICIAN)
    if (snapshot.criminalProfile.criminalRank > 0 || snapshot.criminalProfile.totalCrimesCommitted > 0) paths.add(LifePathType.CRIMINAL)
    if (snapshot.fameProfile.fameScore >= 20) paths.add(LifePathType.CELEBRITY)
    if (snapshot.player.educationStage.rank >= EducationStage.POSTGRADUATE.rank || snapshot.childhoodProfile.academicHonors.isNotEmpty()) paths.add(LifePathType.ACADEMIC)
    if (snapshot.player.occupationId?.contains("athlete") == true) paths.add(LifePathType.ATHLETE)
    if (snapshot.player.occupationId?.let { it.contains("actor") || it.contains("musician") } == true) paths.add(LifePathType.ARTIST)
    if (snapshot.businesses.size >= 2 && (snapshot.properties.size + snapshot.vehicles.size + snapshot.luxuryAssets.size) >= 3) {
      paths.add(LifePathType.GLOBAL_TYCOON)
    }
    if (paths.isEmpty()) paths.add(LifePathType.ORDINARY)
    return paths
  }

  private fun buildLegacyHighlight(deceased: Character, snapshot: GameSnapshot): String {
    snapshot.politicalProfile.currentOfficeTitle?.let { return "Served as $it" }
    val activeBiz = snapshot.businesses.firstOrNull { it.status == BusinessEngine.STATUS_ACTIVE }
    if (activeBiz != null) return "Founded ${activeBiz.name}"
    if (snapshot.fameProfile.fameScore >= 40) return "${snapshot.fameProfile.celebrityTier.label} (${snapshot.fameProfile.fameScore}% fame)"
    return deceased.occupationTitle
  }
}
