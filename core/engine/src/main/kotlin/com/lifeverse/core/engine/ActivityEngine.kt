package com.lifeverse.core.engine

import com.lifeverse.core.model.ActivityCategory
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.SimDate
import kotlin.math.roundToLong

/**
 * Pure-Kotlin catalog and deterministic execution engine for Stage 2 player activities.
 */
class ActivityEngine(
  private val characterEngine: CharacterEngine = CharacterEngine(),
) {

  private data class ActivityBlueprint(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: ActivityCategory,
    val minAge: Int,
    val maxAge: Int,
    val baseUsdCost: Long,
    val freeForMinors: Boolean = false,
  )

  private val catalog: List<ActivityBlueprint> = listOf(
    // HEALTH
    ActivityBlueprint(
      id = "act_morning_jog",
      title = "Morning Jog",
      subtitle = "Cardio run around the neighborhood",
      category = ActivityCategory.HEALTH,
      minAge = 8,
      maxAge = 85,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_gym_workout",
      title = "Gym Workout",
      subtitle = "Strength and conditioning training session",
      category = ActivityCategory.HEALTH,
      minAge = 15,
      maxAge = 78,
      baseUsdCost = 15L,
    ),
    ActivityBlueprint(
      id = "act_doctor_checkup",
      title = "Doctor Checkup",
      subtitle = "Preventive medical screening & health review",
      category = ActivityCategory.HEALTH,
      minAge = 0,
      maxAge = 120,
      baseUsdCost = 45L,
      freeForMinors = true,
    ),
    // MIND
    ActivityBlueprint(
      id = "act_study_read",
      title = "Study & Read",
      subtitle = "Deep reading across history, science, and civics",
      category = ActivityCategory.MIND,
      minAge = 6,
      maxAge = 120,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_online_course",
      title = "Online Course",
      subtitle = "Structured certification workshop in practical skills",
      category = ActivityCategory.MIND,
      minAge = 15,
      maxAge = 85,
      baseUsdCost = 35L,
    ),
    ActivityBlueprint(
      id = "act_creative_journal",
      title = "Creative Writing & Art",
      subtitle = "Sketch ideas, write essays, or practice design",
      category = ActivityCategory.MIND,
      minAge = 7,
      maxAge = 120,
      baseUsdCost = 5L,
      freeForMinors = true,
    ),
    // SOCIAL
    ActivityBlueprint(
      id = "act_family_dinner",
      title = "Family Dinner",
      subtitle = "Share a warm meal and reconnect at home",
      category = ActivityCategory.SOCIAL,
      minAge = 4,
      maxAge = 120,
      baseUsdCost = 20L,
      freeForMinors = true,
    ),
    ActivityBlueprint(
      id = "act_community_hangout",
      title = "Friends Hangout",
      subtitle = "Spend time catching up with friends in town",
      category = ActivityCategory.SOCIAL,
      minAge = 8,
      maxAge = 110,
      baseUsdCost = 14L,
      freeForMinors = true,
    ),
    ActivityBlueprint(
      id = "act_volunteer_locally",
      title = "Volunteer Locally",
      subtitle = "Support neighborhood outreach and food drives",
      category = ActivityCategory.SOCIAL,
      minAge = 13,
      maxAge = 95,
      baseUsdCost = 0L,
    ),
    // CAREER
    ActivityBlueprint(
      id = "act_side_gig",
      title = "Side Gig Hustle",
      subtitle = "Pick up local tutoring, deliveries, or freelance tasks",
      category = ActivityCategory.CAREER,
      minAge = 16,
      maxAge = 75,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_networking_coffee",
      title = "Networking Coffee",
      subtitle = "Meet mentors, founders, and peers over coffee",
      category = ActivityCategory.CAREER,
      minAge = 18,
      maxAge = 80,
      baseUsdCost = 12L,
    ),
    ActivityBlueprint(
      id = "act_portfolio_sprint",
      title = "Career Skill Sprint",
      subtitle = "Build portfolio work or polish workplace excellence",
      category = ActivityCategory.CAREER,
      minAge = 18,
      maxAge = 74,
      baseUsdCost = 0L,
    ),
    // CIVIC
    ActivityBlueprint(
      id = "act_political_briefings",
      title = "Follow Political Briefings",
      subtitle = "Study budgets, bills, and national policy debates",
      category = ActivityCategory.CIVIC,
      minAge = 14,
      maxAge = 120,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_town_hall",
      title = "Town Hall Meetup",
      subtitle = "Speak at a local council forum and meet organizers",
      category = ActivityCategory.CIVIC,
      minAge = 16,
      maxAge = 100,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_civic_petition",
      title = "Neighborhood Petition",
      subtitle = "Rally residents for better local transit and parks",
      category = ActivityCategory.CIVIC,
      minAge = 16,
      maxAge = 95,
      baseUsdCost = 10L,
    ),
    // LEISURE
    ActivityBlueprint(
      id = "act_meditation",
      title = "Meditation",
      subtitle = "Quiet mindfulness to reset stress and focus",
      category = ActivityCategory.LEISURE,
      minAge = 10,
      maxAge = 120,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_park_stroll",
      title = "Park Walk & Nature",
      subtitle = "Unplug outdoors under fresh air and trees",
      category = ActivityCategory.LEISURE,
      minAge = 3,
      maxAge = 120,
      baseUsdCost = 0L,
    ),
    ActivityBlueprint(
      id = "act_cultural_outing",
      title = "Museum & Cinema",
      subtitle = "Take in local film, theater, or cultural exhibits",
      category = ActivityCategory.LEISURE,
      minAge = 6,
      maxAge = 120,
      baseUsdCost = 22L,
      freeForMinors = true,
    ),
  )

  /**
   * Returns age-eligible [ActivityDefinition] items localized to [country] and the player's city.
   */
  fun getAvailableActivities(
    playerAlive: Boolean,
    age: Int,
    country: CountryConfig,
    cityId: String,
  ): List<ActivityDefinition> {
    if (!playerAlive) return emptyList()
    val city = country.findCity(cityId)
    return catalog
      .filter { age in it.minAge..it.maxAge }
      .map { blueprint ->
        ActivityDefinition(
          id = blueprint.id,
          title = blueprint.title,
          subtitle = blueprint.subtitle,
          category = blueprint.category,
          minAge = blueprint.minAge,
          maxAge = blueprint.maxAge,
          cost = localizeCost(blueprint, age, country, city),
        )
      }
  }

  /**
   * Executes [activity] deterministically against [snapshot], returning updated snapshot data,
   * the logged [LifeEventRecord], and a concise player-facing feedback message.
   */
  fun executeActivity(
    snapshot: GameSnapshot,
    activity: ActivityDefinition,
    sequenceNo: Long,
    rng: DeterministicRng,
  ): ActivityExecutionOutcome {
    val date = snapshot.world.currentDate
    val age = snapshot.player.ageAt(date)
    val currency = snapshot.countryConfig.currency

    if (!snapshot.player.isAlive) {
      val log = buildEventRecord(
        sequenceNo = sequenceNo,
        date = date,
        category = EventCategory.RANDOM,
        title = activity.title,
        description = "Cannot perform activity because ${snapshot.player.fullName} is no longer alive.",
        deltaSummary = "No changes",
      )
      return ActivityExecutionOutcome(
        updatedPlayer = snapshot.player,
        updatedPolitics = snapshot.politicalProfile,
        updatedRelationships = snapshot.relationships,
        loggedEvent = log,
        feedbackMessage = "${snapshot.player.fullName} has passed away.",
      )
    }

    if (age !in activity.minAge..activity.maxAge) {
      val log = buildEventRecord(
        sequenceNo = sequenceNo,
        date = date,
        category = mapCategory(activity.category),
        title = activity.title,
        description = "${activity.title} requires age ${activity.minAge}–${activity.maxAge}.",
        deltaSummary = "No changes",
      )
      return ActivityExecutionOutcome(
        updatedPlayer = snapshot.player,
        updatedPolitics = snapshot.politicalProfile,
        updatedRelationships = snapshot.relationships,
        loggedEvent = log,
        feedbackMessage = "${activity.title} isn't available at age $age.",
      )
    }

    if (activity.cost > snapshot.player.cash) {
      val needed = currency.formatExact(activity.cost)
      val log = buildEventRecord(
        sequenceNo = sequenceNo,
        date = date,
        category = mapCategory(activity.category),
        title = activity.title,
        description = "Tried ${activity.title}, but lacked the $needed fee.",
        deltaSummary = "No changes",
      )
      return ActivityExecutionOutcome(
        updatedPlayer = snapshot.player,
        updatedPolitics = snapshot.politicalProfile,
        updatedRelationships = snapshot.relationships,
        loggedEvent = log,
        feedbackMessage = "Not enough cash for ${activity.title} ($needed needed).",
      )
    }

    val city = snapshot.countryConfig.findCity(snapshot.player.cityId)
    val consequence = buildConsequence(activity, snapshot, city, rng)
    val (conseqPlayer, conseqPolitics) = characterEngine.applyConsequence(
      player = snapshot.player,
      politicalProfile = snapshot.politicalProfile,
      consequence = consequence,
    )

    var updatedPlayer = conseqPlayer
    var updatedPolitics = conseqPolitics
    var updatedRelationships = snapshot.relationships

    when (activity.id) {
      "act_online_course", "act_portfolio_sprint" -> {
        if (updatedPlayer.occupationId != null) {
          updatedPlayer = updatedPlayer.copy(
            jobPerformance = (updatedPlayer.jobPerformance + rng.nextInt(2, 5)).coerceIn(0, 100)
          )
        }
      }
      "act_family_dinner" -> {
        updatedRelationships = updatedRelationships.map { rel ->
          val isImmediateFamily = rel.targetAlive && (
            rel.relationType == RelationshipType.PARENT ||
              rel.relationType == RelationshipType.SIBLING ||
              rel.relationType == RelationshipType.SPOUSE ||
              rel.relationType == RelationshipType.CHILD
            )
          if (isImmediateFamily) {
            rel.copy(closeness = (rel.closeness + rng.nextInt(2, 5)).coerceIn(0, 100))
          } else {
            rel
          }
        }
      }
      "act_political_briefings", "act_town_hall", "act_civic_petition" -> {
        val expGain = if (activity.id == "act_political_briefings") 1 else 2
        updatedPolitics = updatedPolitics.copy(
          politicalExperience = updatedPolitics.politicalExperience + expGain
        )
      }
    }

    val deltaSummary = characterEngine.buildDeltaSummary(consequence, currency)
    val log = buildEventRecord(
      sequenceNo = sequenceNo,
      date = date,
      category = mapCategory(activity.category),
      title = activity.title,
      description = consequence.outcomeLog,
      deltaSummary = deltaSummary,
      isPolitical = activity.category == ActivityCategory.CIVIC,
    )

    val feedback = "${consequence.outcomeLog} ($deltaSummary)"
    return ActivityExecutionOutcome(
      updatedPlayer = updatedPlayer,
      updatedPolitics = updatedPolitics,
      updatedRelationships = updatedRelationships,
      loggedEvent = log,
      feedbackMessage = feedback,
    )
  }

  data class ActivityExecutionOutcome(
    val updatedPlayer: com.lifeverse.core.model.Character,
    val updatedPolitics: com.lifeverse.core.model.PoliticalProfile,
    val updatedRelationships: List<com.lifeverse.core.model.RelationshipRecord>,
    val loggedEvent: LifeEventRecord,
    val feedbackMessage: String,
  )

  private fun buildConsequence(
    activity: ActivityDefinition,
    snapshot: GameSnapshot,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventConsequence {
    val spend = -activity.cost
    val exchange = snapshot.countryConfig.currency.usdExchangeRate.coerceAtLeast(0.5)
    val col = city.costOfLivingIndex.coerceIn(0.4, 1.6)

    return when (activity.id) {
      "act_morning_jog" -> EventConsequence(
        healthDelta = rng.nextInt(2, 4),
        looksDelta = rng.nextInt(0, 1),
        stressDelta = -rng.nextInt(2, 4),
        happinessDelta = rng.nextInt(1, 2),
        cashDelta = spend,
        outcomeLog = "Completed an energizing morning jog through ${city.name}.",
      )
      "act_gym_workout" -> EventConsequence(
        healthDelta = rng.nextInt(3, 5),
        looksDelta = rng.nextInt(1, 3),
        disciplineDelta = 1,
        stressDelta = -rng.nextInt(2, 5),
        cashDelta = spend,
        outcomeLog = "Hit a focused strength & conditioning session at the gym.",
      )
      "act_doctor_checkup" -> EventConsequence(
        healthDelta = rng.nextInt(4, 7),
        stressDelta = -2,
        cashDelta = spend,
        outcomeLog = "Visited a clinic for a thorough checkup and preventive care advice.",
      )
      "act_study_read" -> EventConsequence(
        intelligenceDelta = rng.nextInt(1, 3),
        disciplineDelta = 1,
        patienceDelta = 1,
        happinessDelta = 1,
        cashDelta = spend,
        outcomeLog = "Spent quiet hours reading and taking structured notes.",
      )
      "act_online_course" -> EventConsequence(
        intelligenceDelta = rng.nextInt(2, 4),
        disciplineDelta = rng.nextInt(1, 2),
        ambitionDelta = 1,
        stressDelta = 1,
        cashDelta = spend,
        outcomeLog = "Completed an accredited online skill module.",
      )
      "act_creative_journal" -> EventConsequence(
        creativityDelta = rng.nextInt(2, 4),
        happinessDelta = 2,
        stressDelta = -3,
        cashDelta = spend,
        outcomeLog = "Poured energy into creative writing and visual sketching.",
      )
      "act_family_dinner" -> EventConsequence(
        happinessDelta = rng.nextInt(3, 5),
        empathyDelta = 1,
        stressDelta = -4,
        cashDelta = spend,
        outcomeLog = "Shared a warm dinner and meaningful conversation with family.",
      )
      "act_community_hangout" -> EventConsequence(
        sociabilityDelta = rng.nextInt(2, 3),
        happinessDelta = rng.nextInt(2, 4),
        stressDelta = -3,
        cashDelta = spend,
        outcomeLog = "Caught up with friends around town and shared plenty of laughs.",
      )
      "act_volunteer_locally" -> EventConsequence(
        karmaDelta = rng.nextInt(3, 5),
        empathyDelta = 2,
        reputationDelta = 2,
        happinessDelta = rng.nextInt(2, 3),
        cashDelta = spend,
        outcomeLog = "Volunteered at a local community shelter in ${city.name}.",
      )
      "act_side_gig" -> {
        val skillBoost = (snapshot.player.traits.intelligence + snapshot.player.traits.discipline) / 200.0
        val grossUsd = rng.nextInt(55, 130) * (1.0 + skillBoost)
        val earned = (grossUsd * exchange * col * snapshot.world.difficulty.financialMultiplier)
          .roundToLong()
          .coerceAtLeast(10L)
        EventConsequence(
          cashDelta = earned + spend,
          ambitionDelta = 1,
          stressDelta = rng.nextInt(2, 5),
          outcomeLog = "Worked a productive side hustle and brought in extra income.",
        )
      }
      "act_networking_coffee" -> EventConsequence(
        charismaDelta = rng.nextInt(1, 2),
        sociabilityDelta = rng.nextInt(1, 2),
        reputationDelta = rng.nextInt(1, 2),
        politicalConnectionsDelta = 1,
        cashDelta = spend,
        outcomeLog = "Had coffee with local professionals and expanded your circle.",
      )
      "act_portfolio_sprint" -> {
        val bonusUsd = if (snapshot.player.occupationId != null) rng.nextInt(40, 95) else 0
        val bonusLocal = (bonusUsd * exchange * col).roundToLong()
        EventConsequence(
          disciplineDelta = rng.nextInt(1, 2),
          reputationDelta = 1,
          stressDelta = 3,
          cashDelta = bonusLocal + spend,
          outcomeLog = "Delivered extra project polish and sharpened your career portfolio.",
        )
      }
      "act_political_briefings" -> EventConsequence(
        intelligenceDelta = 1,
        politicalInfluenceDelta = rng.nextInt(1, 2),
        publicTrustDelta = 1,
        cashDelta = spend,
        outcomeLog = "Followed ${snapshot.countryConfig.legislatureName} policy briefings closely.",
      )
      "act_town_hall" -> EventConsequence(
        charismaDelta = rng.nextInt(1, 2),
        reputationDelta = rng.nextInt(1, 2),
        politicalConnectionsDelta = rng.nextInt(2, 3),
        politicalInfluenceDelta = 2,
        cashDelta = spend,
        outcomeLog = "Spoke constructively at a ${city.name} town hall forum.",
      )
      "act_civic_petition" -> EventConsequence(
        empathyDelta = 1,
        charismaDelta = 1,
        karmaDelta = 2,
        politicalReputationDelta = 2,
        politicalInfluenceDelta = 2,
        cashDelta = spend,
        outcomeLog = "Circulated a neighborhood civic petition for better public spaces.",
      )
      "act_meditation" -> EventConsequence(
        stressDelta = -rng.nextInt(5, 8),
        patienceDelta = 2,
        happinessDelta = rng.nextInt(2, 3),
        cashDelta = spend,
        outcomeLog = "Practiced quiet breathwork and mindfulness meditation.",
      )
      "act_park_stroll" -> EventConsequence(
        stressDelta = -4,
        healthDelta = 1,
        happinessDelta = rng.nextInt(2, 4),
        cashDelta = spend,
        outcomeLog = "Took a restorative walk through a leafy ${city.name} park.",
      )
      "act_cultural_outing" -> EventConsequence(
        creativityDelta = rng.nextInt(1, 2),
        happinessDelta = rng.nextInt(3, 5),
        stressDelta = -3,
        cashDelta = spend,
        outcomeLog = "Enjoyed an inspiring cultural outing at a local museum and cinema.",
      )
      else -> EventConsequence(
        happinessDelta = rng.nextInt(1, 3),
        stressDelta = -2,
        cashDelta = spend,
        outcomeLog = "Completed ${activity.title}.",
      )
    }
  }

  private fun localizeCost(
    blueprint: ActivityBlueprint,
    age: Int,
    country: CountryConfig,
    city: CityConfig,
  ): Long {
    if (blueprint.baseUsdCost <= 0L || (blueprint.freeForMinors && age < 18)) return 0L
    val raw = blueprint.baseUsdCost *
      country.currency.usdExchangeRate.coerceAtLeast(0.5) *
      city.costOfLivingIndex.coerceIn(0.4, 1.6)
    val rounded = when {
      raw >= 1000.0 -> ((raw / 50.0).roundToLong() * 50L)
      raw >= 100.0 -> ((raw / 10.0).roundToLong() * 10L)
      else -> raw.roundToLong()
    }
    return rounded.coerceAtLeast(1L)
  }

  private fun mapCategory(category: ActivityCategory): EventCategory =
    when (category) {
      ActivityCategory.HEALTH -> EventCategory.HEALTH
      ActivityCategory.MIND -> EventCategory.EDUCATION
      ActivityCategory.SOCIAL -> EventCategory.RELATIONSHIP
      ActivityCategory.CAREER -> EventCategory.CAREER
      ActivityCategory.CIVIC -> EventCategory.POLITICAL
      ActivityCategory.LEISURE -> EventCategory.RANDOM
    }

  private fun buildEventRecord(
    sequenceNo: Long,
    date: SimDate,
    category: EventCategory,
    title: String,
    description: String,
    deltaSummary: String,
    isPolitical: Boolean = false,
  ): LifeEventRecord =
    LifeEventRecord(
      id = sequenceNo,
      sequenceNo = sequenceNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = category,
      title = title,
      description = description,
      choiceMade = null,
      deltaSummary = deltaSummary,
      isMajor = false,
      isPolitical = isPolitical,
      isNews = false,
    )
}
