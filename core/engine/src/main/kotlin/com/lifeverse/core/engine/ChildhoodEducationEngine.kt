package com.lifeverse.core.engine

import com.lifeverse.core.model.ClubMembership
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.NpcDetail
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SchoolClubType

/**
 * Simulates primary/secondary school and university campus life: clubs, extracurriculars,
 * competitions, academic honors, teacher/professor relationships, and school friendships/rivalries.
 */
class ChildhoodEducationEngine {

  fun joinClub(snapshot: GameSnapshot, clubType: SchoolClubType): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Cannot join school clubs while incarcerated.", success = false)
    }
    val age = player.ageAt(snapshot.world.currentDate)
    val inSchoolOrUni = age in 7..24 && (
      player.educationStage in setOf(EducationStage.PRIMARY, EducationStage.SECONDARY, EducationStage.UNIVERSITY, EducationStage.POSTGRADUATE) ||
        snapshot.educationHistory.any { !it.completed }
      )
    if (!inSchoolOrUni) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "School clubs and university societies are available while studying (ages 7–24).",
        success = false,
      )
    }

    val existing = snapshot.childhoodProfile.clubs
    if (existing.any { it.clubType == clubType && it.isActive }) {
      return EngineActionResult(snapshot, null, "Already an active member of ${clubType.label}.", success = false)
    }
    if (existing.count { it.isActive } >= 3) {
      return EngineActionResult(snapshot, null, "You can manage at most 3 active clubs at once.", success = false)
    }

    val date = snapshot.world.currentDate
    val membership = ClubMembership(
      clubType = clubType,
      stage = player.educationStage,
      role = "Member",
      joinedYear = date.year,
      competitionsWon = 0,
      isActive = true,
    )
    val updatedChildhood = snapshot.childhoodProfile.copy(
      clubs = existing + membership,
    )
    val updatedPlayer = player.copy(
      happiness = (player.happiness + 4).coerceIn(0, 100),
      traits = player.traits.copy(
        sociability = (player.traits.sociability + 2).coerceIn(0, 100),
      ),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val stageName = if (age >= 18) "Campus Society" else "School Club"
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = if (age < 13) EventCategory.CHILDHOOD else EventCategory.EDUCATION,
      title = "Joined $stageName: ${clubType.label}",
      description = "Became an active member of ${clubType.label} (${clubType.primaryTrait}).",
      deltaSummary = "Happiness +4, Sociability +2",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        childhoodProfile = updatedChildhood,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Joined ${clubType.label}!",
      success = true,
    )
  }

  fun competeInClubEvent(snapshot: GameSnapshot, clubType: SchoolClubType): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Unavailable while incarcerated.", success = false)
    }
    val clubIdx = snapshot.childhoodProfile.clubs.indexOfFirst { it.clubType == clubType && it.isActive }
    if (clubIdx < 0) {
      return EngineActionResult(snapshot, null, "Join ${clubType.label} first before competing.", success = false)
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val club = snapshot.childhoodProfile.clubs[clubIdx]

    val relevantStat = when (clubType) {
      SchoolClubType.DEBATE, SchoolClubType.STUDENT_GOVT -> (player.traits.charisma + player.traits.intelligence) / 2
      SchoolClubType.ROBOTICS, SchoolClubType.JOURNALISM -> (player.traits.intelligence + player.traits.creativity) / 2
      SchoolClubType.DRAMA, SchoolClubType.MUSIC -> (player.traits.creativity + player.traits.charisma) / 2
      SchoolClubType.ATHLETICS -> (player.health + player.traits.discipline) / 2
      SchoolClubType.VOLUNTEER_CORPS -> (player.traits.empathy + player.karma) / 2
    }
    val winChance = (0.34 + relevantStat / 170.0 + club.competitionsWon * 0.05).coerceIn(0.25, 0.90)
    val won = rng.chance(winChance)

    val updatedClub = if (won) {
      val nextWins = club.competitionsWon + 1
      val nextRole = when {
        nextWins >= 3 -> "Captain / President"
        nextWins >= 1 -> "Lead Officer"
        else -> club.role
      }
      club.copy(competitionsWon = nextWins, role = nextRole)
    } else {
      club
    }

    val updatedClubs = snapshot.childhoodProfile.clubs.toMutableList().apply { set(clubIdx, updatedClub) }
    val newHonor = if (won) "${date.year}: ${clubType.label} Champion" else null
    val updatedHonors = if (newHonor != null && newHonor !in snapshot.childhoodProfile.academicHonors) {
      (snapshot.childhoodProfile.academicHonors + newHonor).takeLast(12)
    } else {
      snapshot.childhoodProfile.academicHonors
    }

    val t = player.traits
    val updatedTraits = when (clubType) {
      SchoolClubType.DEBATE -> t.copy(charisma = t.charisma + if (won) 3 else 1, intelligence = t.intelligence + 2)
      SchoolClubType.ROBOTICS -> t.copy(intelligence = t.intelligence + if (won) 3 else 2, creativity = t.creativity + 1)
      SchoolClubType.DRAMA -> t.copy(creativity = t.creativity + 2, charisma = t.charisma + if (won) 3 else 1)
      SchoolClubType.ATHLETICS -> t.copy(discipline = t.discipline + if (won) 3 else 2, ambition = t.ambition + 1)
      SchoolClubType.MUSIC -> t.copy(creativity = t.creativity + if (won) 3 else 2, patience = t.patience + 2)
      SchoolClubType.STUDENT_GOVT -> t.copy(ambition = t.ambition + 2, charisma = t.charisma + 2)
      SchoolClubType.JOURNALISM -> t.copy(intelligence = t.intelligence + 2, sociability = t.sociability + 2)
      SchoolClubType.VOLUNTEER_CORPS -> t.copy(empathy = t.empathy + 3, discipline = t.discipline + 1)
    }.clamped()

    val polBoost = if (clubType in setOf(SchoolClubType.DEBATE, SchoolClubType.STUDENT_GOVT) && won) 4 else 0
    val fameBump = if (won && clubType in setOf(SchoolClubType.ATHLETICS, SchoolClubType.DRAMA, SchoolClubType.MUSIC)) 4 else 1

    val updatedPlayer = player.copy(
      traits = updatedTraits,
      happiness = (player.happiness + if (won) 7 else 2).coerceIn(0, 100),
      reputation = (player.reputation + if (won) 4 else 1).coerceIn(0, 100),
      karma = (player.karma + if (clubType == SchoolClubType.VOLUNTEER_CORPS) 4 else 0).coerceIn(0, 100),
      health = (player.health + if (clubType == SchoolClubType.ATHLETICS) 3 else 0).coerceIn(0, 100),
      stress = (player.stress + 2).coerceIn(0, 100),
    )
    val updatedPolitics = snapshot.politicalProfile.copy(
      politicalInfluence = (snapshot.politicalProfile.politicalInfluence + polBoost).coerceIn(0, 100),
    )
    val updatedFame = snapshot.fameProfile.copy(
      fameScore = (snapshot.fameProfile.fameScore + fameBump).coerceIn(0, 100),
      followersCount = snapshot.fameProfile.followersCount + if (won) rng.nextInt(40, 220) else rng.nextInt(5, 30),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val title = if (won) "Won ${clubType.label} Competition!" else "${clubType.label} Tournament"
    val desc = if (won) {
      "Took 1st place representing ${clubType.label}! Role updated to ${updatedClub.role}."
    } else {
      "Competed sharply in ${clubType.label} and gained valuable tournament experience."
    }
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.EDUCATION,
      title = title,
      description = desc,
      deltaSummary = if (won) "Reputation +4, Role: ${updatedClub.role}" else "Skills +2",
      isMajor = won,
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        politicalProfile = updatedPolitics,
        fameProfile = updatedFame,
        childhoodProfile = snapshot.childhoodProfile.copy(
          clubs = updatedClubs,
          academicHonors = updatedHonors,
        ),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = desc,
      success = true,
    )
  }

  fun meetSchoolPeerOrTeacher(snapshot: GameSnapshot, asRival: Boolean = false): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Unavailable right now.", success = false)
    }
    val age = player.ageAt(snapshot.world.currentDate)
    if (age !in 6..24) {
      return EngineActionResult(snapshot, null, "School peers and campus mentors apply during ages 6–24.", success = false)
    }
    val date = snapshot.world.currentDate
    val country = snapshot.countryConfig
    val rng = DeterministicRng.fromState(snapshot.world.rngState)

    if (!asRival && rng.chance(0.40)) {
      // Mentor / Teacher connection boosts teacher rapport
      val gain = rng.nextInt(5, 11)
      val nextRapport = (snapshot.childhoodProfile.teacherRapport + gain).coerceIn(0, 100)
      val updatedPlayer = player.copy(
        traits = player.traits.copy(discipline = (player.traits.discipline + 1).coerceIn(0, 100)),
        happiness = (player.happiness + 2).coerceIn(0, 100),
      )
      val seqNo = snapshot.world.nextSequenceNo
      val label = if (age >= 18) "Faculty Mentor" else "Homeroom Teacher"
      val event = LifeEventRecord(
        id = seqNo,
        sequenceNo = seqNo,
        year = date.year,
        month = date.month,
        day = date.day,
        category = EventCategory.EDUCATION,
        title = "Connected with $label",
        description = "Built stronger academic standing during office hours (mentor rapport $nextRapport%).",
        deltaSummary = "Teacher Rapport +$gain%",
      )
      return EngineActionResult(
        snapshot = snapshot.copy(
          world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
          player = updatedPlayer,
          childhoodProfile = snapshot.childhoodProfile.copy(teacherRapport = nextRapport),
          recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
          totalEventCount = snapshot.totalEventCount + 1,
        ),
        loggedEvent = event,
        feedbackMessage = "Mentor rapport rose to $nextRapport%.",
        success = true,
      )
    }

    // Add persistent classmate/rival NPC into relationships!
    val gender = rng.pick(Gender.entries)
    val firstPool = when (gender) {
      Gender.MALE -> country.maleFirstNames
      Gender.FEMALE -> country.femaleFirstNames
      Gender.NON_BINARY -> country.neutralFirstNames.ifEmpty { country.maleFirstNames + country.femaleFirstNames }
    }.ifEmpty { listOf("Sam") }
    val lastPool = country.lastNames.ifEmpty { listOf("Patel") }
    val peerName = "${rng.pick(firstPool)} ${rng.pick(lastPool)}"
    val peerAge = (age + rng.nextInt(-1, 2)).coerceAtLeast(6)
    val peerOccupation = if (peerAge < 18) "${country.secondarySchoolLabel} Classmate" else "University Peer"
    val nextCharId = maxOf(
      player.id,
      snapshot.relationships.maxOfOrNull { it.targetCharId } ?: 1L,
      snapshot.npcDetails.maxOfOrNull { it.characterId } ?: 1L,
    ) + 1L
    val nextRelId = (snapshot.relationships.maxOfOrNull { it.id } ?: 0L) + 1L

    val relType = if (asRival) RelationshipType.RIVAL else RelationshipType.FRIEND
    val newRel = RelationshipRecord(
      id = nextRelId,
      sourceCharId = player.id,
      targetCharId = nextCharId,
      targetName = peerName,
      targetAge = peerAge,
      targetOccupation = peerOccupation,
      relationType = relType,
      closeness = if (asRival) 20 else rng.nextInt(58, 76),
      trust = if (asRival) 18 else rng.nextInt(60, 78),
      romance = 0,
      drama = if (asRival) rng.nextInt(55, 82) else 8,
      startedYear = date.year,
      isActive = true,
      targetAlive = true,
    )
    val newDetail = NpcDetail(
      characterId = nextCharId,
      fullName = peerName,
      gender = gender,
      birthYear = date.year - peerAge,
      age = peerAge,
      isAlive = true,
      countryId = country.id,
      cityId = player.cityId,
      occupationTitle = peerOccupation,
      annualIncome = 0L,
      netWorth = 0L,
      maritalStatus = MaritalStatus.SINGLE,
      lifeGoal = if (asRival) "Outperform classmates in every arena" else "Stay lifelong friends and build a great career",
      personalitySummary = if (asRival) "Competitive, sharp-tongued, ambitious" else "Loyal classmate from ${country.findCity(player.cityId).name}",
      lastLifeUpdate = if (asRival) "Academic rivalry started in ${date.year}" else "Became school friends in ${date.year}",
      temperament = if (asRival) "Competitive" else "Loyal",
      ambitionScore = if (asRival) 82 else 64,
      memoriesSummary = "Met during school in ${date.year}",
      schoolOrigin = true,
    )

    val updatedChildhood = snapshot.childhoodProfile.copy(
      schoolRivalName = if (asRival) peerName else snapshot.childhoodProfile.schoolRivalName,
      childhoodBestFriendCharId = if (!asRival && snapshot.childhoodProfile.childhoodBestFriendCharId == null) nextCharId else snapshot.childhoodProfile.childhoodBestFriendCharId,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = if (age < 13) EventCategory.CHILDHOOD else EventCategory.RELATIONSHIP,
      title = if (asRival) "School Rivalry: $peerName" else "New School Friend: $peerName",
      description = if (asRival) {
        "Clashed with ambitious classmate $peerName over rankings and recognition."
      } else {
        "Became close friends with classmate $peerName!"
      },
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        childhoodProfile = updatedChildhood,
        relationships = snapshot.relationships + newRel,
        npcDetails = snapshot.npcDetails + newDetail,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = event.description,
      success = true,
    )
  }

  /** Annual school/campus evolution: awards honor roll when eligible, ages clubs cleanly. */
  fun processAnnualChildhoodTick(
    snapshot: GameSnapshot,
    age: Int,
    rng: DeterministicRng,
  ): GameSnapshot {
    if (age !in 7..25 || snapshot.prisonState.isIncarcerated) return snapshot
    var updatedChildhood = snapshot.childhoodProfile
    var updatedPlayer = snapshot.player

    // Retire active school clubs past age 24
    if (age >= 24 && updatedChildhood.clubs.any { it.isActive }) {
      updatedChildhood = updatedChildhood.copy(
        clubs = updatedChildhood.clubs.map { it.copy(isActive = false) },
      )
    }

    // Small passive bonus from active club involvement
    val activeClubs = updatedChildhood.clubs.filter { it.isActive }
    if (activeClubs.isNotEmpty() && rng.chance(0.45)) {
      updatedPlayer = updatedPlayer.copy(
        happiness = (updatedPlayer.happiness + 1).coerceIn(0, 100),
        traits = updatedPlayer.traits.copy(
          discipline = (updatedPlayer.traits.discipline + 1).coerceIn(0, 100),
        ),
      )
    }

    // Honor roll milestone at graduation ages if high intelligence + teacher rapport
    if ((age == 17 || age == 21) && updatedPlayer.traits.intelligence >= 68 && updatedChildhood.teacherRapport >= 65) {
      val honor = if (age == 17) "${snapshot.world.currentDate.year}: Dean's High School Distinction" else "${snapshot.world.currentDate.year}: University Cum Laude"
      if (honor !in updatedChildhood.academicHonors) {
        updatedChildhood = updatedChildhood.copy(
          academicHonors = (updatedChildhood.academicHonors + honor).takeLast(12),
        )
        updatedPlayer = updatedPlayer.copy(reputation = (updatedPlayer.reputation + 4).coerceIn(0, 100))
      }
    }

    return snapshot.copy(
      player = updatedPlayer,
      childhoodProfile = updatedChildhood,
    )
  }
}
