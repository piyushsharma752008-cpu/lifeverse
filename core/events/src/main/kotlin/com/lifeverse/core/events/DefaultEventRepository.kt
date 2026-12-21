package com.lifeverse.core.events

import com.lifeverse.core.model.Character
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EventDefinition
import com.lifeverse.core.model.EventEvalContext
import com.lifeverse.core.model.EventRepository

private val NON_EMPLOYED_TITLES = setOf(
  "none",
  "unemployed",
  "infant",
  "toddler",
  "child",
  "student",
  "school student",
  "university student",
  "retired",
  "homemaker",
  "jobless",
)

internal fun Character.hasActiveOccupation(): Boolean {
  if (!occupationId.isNullOrBlank()) return true
  val normalized = occupationTitle.trim().lowercase()
  if (normalized.isEmpty()) return false
  return normalized !in NON_EMPLOYED_TITLES
}

/**
 * Default implementation of [EventRepository] combining curated [EventBank] definitions
 * with contextual [ProceduralEventFactory] generation.
 */
class DefaultEventRepository internal constructor(
  private val events: List<EventDefinition>,
) : EventRepository {
  constructor() : this(EventBank.allEvents)

  private val eventsById: Map<String, EventDefinition> = events.associateBy { it.id }

  override fun getAllEvents(): List<EventDefinition> = events

  override fun findEvent(eventId: String): EventDefinition? = eventsById[eventId]

  override fun evaluateEligibleEvents(context: EventEvalContext): List<EventDefinition> {
    val age = context.player.ageAt(context.currentDate)
    return events.filter { event -> isEligible(event, context, age) }
  }

  override fun pickEventsForTick(
    context: EventEvalContext,
    rng: DeterministicRng,
    maxEvents: Int,
  ): List<EventDefinition> {
    if (maxEvents <= 0) return emptyList()
    val remaining = evaluateEligibleEvents(context).toMutableList()
    if (remaining.isEmpty()) return emptyList()

    val picked = mutableListOf<EventDefinition>()
    val recentCategoriesSet = context.recentCategories.toSet()

    while (picked.size < maxEvents && remaining.isNotEmpty()) {
      val urgent = remaining.filter { event ->
        event.priority >= HIGH_PRIORITY_THRESHOLD &&
          event.category != picked.lastOrNull()?.category
      }

      val candidatePool = if (urgent.isNotEmpty()) {
        urgent
      } else {
        val lastCategory = picked.lastOrNull()?.category ?: context.recentCategories.lastOrNull()
        if (lastCategory != null) {
          remaining.filter { it.category != lastCategory }.ifEmpty { remaining }
        } else {
          remaining
        }
      }

      val selected = rng.pickWeighted(candidatePool) { event ->
        val recencyPenalty = if (event.category in recentCategoriesSet) 0.35 else 1.0
        val priorityFactor = 1.0 + (event.priority.coerceAtLeast(0) / 10.0)
        event.probabilityWeight.coerceAtLeast(0.01) * priorityFactor * recencyPenalty
      } ?: break

      picked.add(selected)
      remaining.remove(selected)
    }

    return picked
  }

  override fun buildProceduralEvent(
    context: EventEvalContext,
    rng: DeterministicRng,
  ): EventDefinition? = ProceduralEventFactory.build(context, rng)

  private fun isEligible(
    event: EventDefinition,
    context: EventEvalContext,
    age: Int,
  ): Boolean {
    if (!event.isRepeatable && event.id in context.triggeredEventIds) return false

    val cond = event.condition
    val player = context.player
    val traits = player.traits

    if (age !in cond.minAge..cond.maxAge) return false
    if (cond.countryIds.isNotEmpty() && context.country.id !in cond.countryIds) return false
    if (cond.educationStages.isNotEmpty() && player.educationStage !in cond.educationStages) {
      return false
    }

    cond.requiresOccupation?.let { required ->
      if (required != player.hasActiveOccupation()) return false
    }

    if (cond.requiresPoliticalInvolvement && !context.politicalProfile.isActiveInPolitics) {
      return false
    }
    cond.minWealth?.let { if (player.netWorth() < it) return false }
    cond.minHealth?.let { if (player.health < it) return false }
    cond.maxHealth?.let { if (player.health > it) return false }
    cond.minAmbition?.let { if (traits.ambition < it) return false }
    cond.minIntelligence?.let { if (traits.intelligence < it) return false }
    cond.minCharisma?.let { if (traits.charisma < it) return false }
    cond.minRiskTolerance?.let { if (traits.riskTolerance < it) return false }
    cond.requiresPrison?.let { if (it != context.isIncarcerated) return false }
    cond.minFame?.let { if (context.fameLevel < it) return false }
    cond.minCriminalRank?.let { if (context.criminalRank < it) return false }
    cond.minGeneration?.let { if (context.generationNumber < it) return false }
    if (cond.requiredStoryFlags.isNotEmpty() && !context.storyFlags.containsAll(cond.requiredStoryFlags)) {
      return false
    }
    if (cond.excludedStoryFlags.isNotEmpty() && cond.excludedStoryFlags.any { it in context.storyFlags }) {
      return false
    }

    return true
  }

  private companion object {
    const val HIGH_PRIORITY_THRESHOLD = 80
  }
}
