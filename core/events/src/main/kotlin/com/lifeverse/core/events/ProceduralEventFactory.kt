package com.lifeverse.core.events

import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventCondition
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventDefinition
import com.lifeverse.core.model.EventEvalContext
import com.lifeverse.core.model.EventSourceType
import com.lifeverse.core.model.HolidayConfig
import com.lifeverse.core.model.MaritalStatus

/**
 * Generates contextual procedural events localized to the player's city, country currency,
 * holidays (IN, US, UK, AU), occupation, active business ownership, exam milestones,
 * relationship dynamics, and civic/political context.
 */
internal object ProceduralEventFactory {
  private val BUSINESS_KEYWORDS = listOf(
    "biz",
    "business",
    "founder",
    "co-founder",
    "owner",
    "entrepreneur",
    "startup",
    "proprietor",
    "restaurateur",
    "self_employed",
    "self-employed",
  )

  private val EMPLOYER_VENTURE_MARKERS = listOf(
    "own venture",
    "self-employed",
    "pty ltd",
    "pvt ltd",
    "ventures",
    "holdings",
    "& co",
  )

  private val EXAM_TRIGGER_MARKERS = listOf(
    "exam",
    "usmle",
    "plab",
    "amc",
    "ielts",
    "neet",
    "jee",
    "sat",
    "mcat",
    "ucat",
    "atar",
    "gamsat",
  )

  private val RELATIONSHIP_TRIGGER_MARKERS = listOf(
    "evt_rel_",
    "conflict",
    "drama",
    "wedding",
    "crush",
    "crisis",
    "reconciliation",
  )

  fun build(context: EventEvalContext, rng: DeterministicRng): EventDefinition? {
    val age = context.player.ageAt(context.currentDate)
    val city = context.country.findCity(context.player.cityId)
    val builders = mutableListOf<Pair<EventCategory, () -> EventDefinition>>()

    if (age <= 5) {
      builders += EventCategory.CHILDHOOD to { buildEarlyChildhoodEvent(context, city, rng) }
    } else {
      builders += EventCategory.RANDOM to { buildCommunityPulseEvent(context, city, rng) }
      builders += EventCategory.HEALTH to { buildLocalWellnessEvent(context, city, rng) }
    }

    val hasExamMilestone = hasExamMilestoneSignal(context, age)
    if (hasExamMilestone || (age in 6..24 && context.player.educationStage != EducationStage.NONE)) {
      builders += EventCategory.EDUCATION to {
        if (hasExamMilestone && (age > 24 || (age >= 15 && (hasTriggeredExamSignal(context) || rng.chance(0.65))))) {
          buildExamMilestoneEvent(context, city, age, rng)
        } else {
          buildEducationCampusEvent(context, city, rng)
        }
      }
    }

    if (age >= 18 && context.player.hasActiveOccupation()) {
      builders += EventCategory.CAREER to { buildWorkplaceEvent(context, city, rng) }
    }

    if (age >= 18 && hasActiveBusinessOwnership(context)) {
      builders += EventCategory.FINANCE to { buildBusinessOwnershipEvent(context, city, rng) }
    }

    if (hasRelationshipDramaSignal(context, age)) {
      builders += EventCategory.RELATIONSHIP to { buildRelationshipDramaEvent(context, city, rng) }
    }

    if (age >= context.country.votingAge && context.politicalProfile.isActiveInPolitics) {
      builders += EventCategory.POLITICAL to { buildCivicPoliticalEvent(context, city, rng) }
    }

    if (age >= 16) {
      builders += EventCategory.ECONOMIC to { buildCityMarketEvent(context, city, rng) }
    }

    val seasonalHoliday =
      context.country.holidays.firstOrNull { it.month == context.currentDate.month }
        ?: if (age >= 6 && context.country.holidays.isEmpty()) {
          canonicalHolidayForMonth(context.country.id, context.currentDate.month)
        } else {
          null
        }
    if (seasonalHoliday != null) {
      builders += EventCategory.COUNTRY to { buildHolidayEvent(context, city, seasonalHoliday, rng) }
    }

    if (builders.isEmpty()) return null

    val lastCategory = context.recentCategories.lastOrNull()
    val preferred = if (lastCategory != null) {
      builders.filter { it.first != lastCategory }.ifEmpty { builders }
    } else {
      builders
    }
    return rng.pick(preferred).second.invoke()
  }

  private fun hasActiveBusinessOwnership(context: EventEvalContext): Boolean {
    val player = context.player
    val occId = player.occupationId?.lowercase().orEmpty()
    val occTitle = player.occupationTitle.lowercase()
    val employer = player.employerName.lowercase()

    if (BUSINESS_KEYWORDS.any { it in occId || it in occTitle }) return true
    if (EMPLOYER_VENTURE_MARKERS.any { it in employer }) return true
    return context.triggeredEventIds.any { id ->
      val lower = id.lowercase()
      lower.startsWith("evt_biz_") ||
        lower == "evt_early_startup_pitch" ||
        "business_owner" in lower ||
        "active_business" in lower
    }
  }

  private fun hasTriggeredExamSignal(context: EventEvalContext): Boolean =
    context.triggeredEventIds.any { id ->
      val lower = id.lowercase()
      lower.startsWith("evt_exam_") ||
        lower.startsWith("evt_lic_") ||
        EXAM_TRIGGER_MARKERS.any { marker -> marker in lower }
    }

  private fun hasExamMilestoneSignal(context: EventEvalContext, age: Int): Boolean {
    if (age < 15) return false
    if (hasTriggeredExamSignal(context)) return true

    val stage = context.player.educationStage
    if (age in 16..19 && stage == EducationStage.SECONDARY) return true
    if (age in 20..30 && stage in setOf(EducationStage.UNIVERSITY, EducationStage.POSTGRADUATE, EducationStage.DOCTORATE)) {
      return true
    }

    val eduDesc = context.player.educationDescription.lowercase()
    return "exam" in eduDesc || "prep" in eduDesc || "medical" in eduDesc || "fellow" in eduDesc
  }

  private fun hasRelationshipDramaSignal(context: EventEvalContext, age: Int): Boolean {
    if (age < 16) return false
    val player = context.player
    if (player.maritalStatus != MaritalStatus.SINGLE) return true
    if (player.stress >= 55 || player.happiness <= 55) return true
    return context.triggeredEventIds.any { id ->
      val lower = id.lowercase()
      RELATIONSHIP_TRIGGER_MARKERS.any { marker -> marker in lower }
    }
  }

  private fun buildEarlyChildhoodEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val gift = scaledLocalCurrency(context.country, usdBase = 40.0, multiplier = 1.0)
    val formattedGift = context.country.currency.format(gift)
    return EventDefinition(
      id = proceduralId("child_park", context, rng),
      title = "Weekend Fair in ${city.name}",
      description = "Family takes you to a lively neighborhood park fair in ${city.name}, where relatives slip $formattedGift into a savings jar for you.",
      category = EventCategory.CHILDHOOD,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 0, maxAge = 5),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "save_gift",
          label = "Drop the $formattedGift into your piggy bank",
          hint = "Early saving habit.",
          consequence = EventConsequence(
            cashDelta = gift,
            patienceDelta = 2,
            disciplineDelta = 2,
            outcomeLog = "You proudly rattled your $formattedGift savings jar on the ride home through ${city.name}.",
          ),
        ),
        EventChoice(
          id = "carousel_ride",
          label = "Spend part of it on carousel rides and storybooks",
          hint = "Boosts joy and curiosity.",
          consequence = EventConsequence(
            cashDelta = gift / 2L,
            happinessDelta = 5,
            creativityDelta = 2,
            outcomeLog = "You waved happily from the painted carousel horses in ${city.name}.",
          ),
        ),
      ),
    )
  }

  private fun buildEducationCampusEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val stageLabel = when (context.player.educationStage) {
      EducationStage.PRIMARY -> context.country.primarySchoolLabel
      EducationStage.SECONDARY, EducationStage.VOCATIONAL -> context.country.secondarySchoolLabel
      else -> context.country.universityLabel
    }
    val stipend = scaledLocalCurrency(context.country, usdBase = 250.0, multiplier = city.costOfLivingIndex)
    val formattedStipend = context.country.currency.format(stipend)
    return EventDefinition(
      id = proceduralId("campus_symposium", context, rng),
      title = "$stageLabel Showcase in ${city.name}",
      description = "Your $stageLabel in ${city.name} hosts an open project exhibition offering a $formattedStipend merit prize.",
      category = EventCategory.EDUCATION,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 6, maxAge = 24),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "present_research",
          label = "Present an analytical project to faculty reviewers",
          hint = "Requires Intelligence 50+; wins the $formattedStipend prize.",
          minIntelligence = 50,
          consequence = EventConsequence(
            cashDelta = stipend,
            intelligenceDelta = 3,
            reputationDelta = 4,
            outcomeLog = "Reviewers in ${city.name} awarded your project the $formattedStipend prize.",
          ),
        ),
        EventChoice(
          id = "co_host_booth",
          label = "Coordinate visitor welcomes with classmates",
          hint = "Builds social ease and teamwork.",
          consequence = EventConsequence(
            sociabilityDelta = 3,
            charismaDelta = 2,
            happinessDelta = 3,
            outcomeLog = "You kept the ${city.name} showcase lively and welcoming all afternoon.",
          ),
        ),
      ),
    )
  }

  private fun buildExamMilestoneEvent(
    context: EventEvalContext,
    city: CityConfig,
    age: Int,
    rng: DeterministicRng,
  ): EventDefinition {
    val examFocus = resolveExamFocusLabel(context, age)
    val prepFee = scaledLocalCurrency(context.country, usdBase = 180.0, multiplier = city.costOfLivingIndex)
    val formattedFee = context.country.currency.format(prepFee)
    return EventDefinition(
      id = proceduralId("exam_milestone", context, rng),
      title = "$examFocus Sprint in ${city.name}",
      description = "Mock timetables and study rooms fill up across ${city.name} as your $examFocus milestone enters its decisive stretch.",
      category = EventCategory.EDUCATION,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 15, maxAge = 45),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "intensive_mock_clinic",
          label = "Enroll in a timed diagnostic & mock review clinic ($formattedFee)",
          hint = "Requires Cash $formattedFee; sharpest readiness boost.",
          minCash = prepFee,
          consequence = EventConsequence(
            cashDelta = -prepFee,
            intelligenceDelta = 4,
            disciplineDelta = 4,
            reputationDelta = 3,
            stressDelta = 3,
            outcomeLog = "Targeted feedback in ${city.name} lifted your $examFocus practice percentiles noticeably.",
          ),
        ),
        EventChoice(
          id = "library_study_collective",
          label = "Organize a peer problem-solving circle at a ${city.name} library",
          hint = "Strong preparation at zero cost.",
          consequence = EventConsequence(
            intelligenceDelta = 3,
            sociabilityDelta = 3,
            karmaDelta = 2,
            outcomeLog = "Explaining tricky sections aloud with peers in ${city.name} built real exam poise.",
          ),
        ),
        EventChoice(
          id = "steady_flashcard_pace",
          label = "Stick to spaced flashcards and protect evening sleep",
          hint = "Balanced focus with lower stress.",
          consequence = EventConsequence(
            intelligenceDelta = 2,
            patienceDelta = 3,
            stressDelta = -3,
            outcomeLog = "Calm pacing kept your concentration steady through ${city.name} exam prep.",
          ),
        ),
      ),
    )
  }

  private fun resolveExamFocusLabel(context: EventEvalContext, age: Int): String {
    val triggered = context.triggeredEventIds.joinToString(" ").lowercase()
    return when {
      "usmle" in triggered -> "USMLE Clinical Licensing"
      "plab" in triggered -> "PLAB NHS Assessment"
      "amc" in triggered -> "AMC Medical Licensing"
      "ielts" in triggered -> "IELTS Language Certification"
      "atar" in triggered -> "Year 12 ATAR"
      "neet" in triggered -> "NEET Medical Entrance"
      "jee" in triggered -> "JEE Engineering Entrance"
      "mcat" in triggered -> "MCAT Medical Entrance"
      "ucat" in triggered -> "UCAT Clinical Admissions"
      "sat" in triggered -> "SAT University Entrance"
      context.country.id == CountryIds.AUSTRALIA ->
        if (age <= 19) "Year 12 ATAR & Uni Preference" else "AMC & GAMSAT Licensing"
      context.country.id == CountryIds.INDIA ->
        if (age <= 19) "JEE & NEET Entrance" else "Civil Services & Global Exam"
      context.country.id == CountryIds.UNITED_STATES ->
        if (age <= 19) "SAT & Merit Scholarship" else "MCAT & USMLE Licensing"
      context.country.id == CountryIds.UNITED_KINGDOM ->
        if (age <= 19) "A-Level & UCAT" else "PLAB & Professional Chartership"
      else -> "University & Licensing Exam"
    }
  }

  private fun buildWorkplaceEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val role = context.player.occupationTitle
    val employer = context.player.employerName.ifBlank { "${city.name} Enterprise Group" }
    val bonus = scaledLocalCurrency(context.country, usdBase = 650.0, multiplier = city.jobMarketIndex)
    val formattedBonus = context.country.currency.format(bonus)
    return EventDefinition(
      id = proceduralId("work_sprint", context, rng),
      title = "$role Opportunity at $employer",
      description = "Rapid demand in ${city.name} opens a high-visibility client deliverable at $employer with a $formattedBonus performance bonus.",
      category = EventCategory.CAREER,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 18, maxAge = 90, requiresOccupation = true),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "deliver_ahead",
          label = "Lead the deliverable and collect the $formattedBonus bonus",
          hint = "Boosts earnings and professional standing.",
          consequence = EventConsequence(
            cashDelta = bonus,
            reputationDelta = 4,
            ambitionDelta = 2,
            stressDelta = 4,
            outcomeLog = "Clients praised your execution at $employer, earning a $formattedBonus payout.",
          ),
        ),
        EventChoice(
          id = "mentor_junior",
          label = "Share the spotlight while mentoring a junior teammate",
          hint = "Builds workplace goodwill and karma.",
          consequence = EventConsequence(
            cashDelta = bonus / 2L,
            karmaDelta = 4,
            empathyDelta = 3,
            reputationDelta = 3,
            outcomeLog = "Your team delivered smoothly in ${city.name} without burning out.",
          ),
        ),
      ),
    )
  }

  private fun buildBusinessOwnershipEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val rawEmployer = context.player.employerName.trim()
    val ventureName = if (
      rawEmployer.isNotBlank() &&
      rawEmployer != "Household" &&
      rawEmployer != "Independent" &&
      rawEmployer != "Pension & Retirement"
    ) {
      rawEmployer
    } else {
      "${city.name} Venture"
    }
    val expansionCost = scaledLocalCurrency(context.country, usdBase = 900.0, multiplier = city.costOfLivingIndex)
    val grossReturn = scaledLocalCurrency(context.country, usdBase = 1_650.0, multiplier = city.jobMarketIndex)
    val netGain = (grossReturn - expansionCost).coerceAtLeast(expansionCost / 2L)
    val formattedCost = context.country.currency.format(expansionCost)
    val formattedNet = context.country.currency.format(netGain)

    return EventDefinition(
      id = proceduralId("biz_ops", context, rng),
      title = "Growth Decision for $ventureName in ${city.name}",
      description = "Strong seasonal customer demand across ${city.name} invites $ventureName to deploy $formattedCost into capacity upgrades or tighten operating margins.",
      category = EventCategory.FINANCE,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 18, maxAge = 95),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "reinvest_capacity",
          label = "Invest $formattedCost in staff & local marketing for $formattedNet net upside",
          hint = "Requires Cash $formattedCost; accelerates venture reputation and profits.",
          minCash = expansionCost,
          consequence = EventConsequence(
            cashDelta = netGain,
            ambitionDelta = 3,
            reputationDelta = 4,
            stressDelta = 3,
            outcomeLog = "Expanded capacity at $ventureName captured new ${city.name} contracts cleanly.",
          ),
        ),
        EventChoice(
          id = "optimize_vendor_terms",
          label = "Renegotiate supplier terms and reward loyal frontline staff",
          hint = "Zero cash outlay; boosts cashflow and team karma.",
          consequence = EventConsequence(
            cashDelta = expansionCost / 3L,
            disciplineDelta = 3,
            karmaDelta = 3,
            empathyDelta = 2,
            outcomeLog = "Tighter unit economics kept $ventureName profitable without overextending.",
          ),
        ),
        EventChoice(
          id = "host_customer_roundtable",
          label = "Host a casual client appreciation coffee morning in ${city.name}",
          hint = "Builds word-of-mouth referrals.",
          consequence = EventConsequence(
            sociabilityDelta = 3,
            reputationDelta = 3,
            happinessDelta = 3,
            outcomeLog = "Warm client conversations generated steady repeat referrals across ${city.name}.",
          ),
        ),
      ),
    )
  }

  private fun buildRelationshipDramaEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val dinnerCost = scaledLocalCurrency(context.country, usdBase = 110.0, multiplier = city.costOfLivingIndex)
    val formattedDinner = context.country.currency.format(dinnerCost)
    val (title, description) = when (context.player.maritalStatus) {
      MaritalStatus.DATING ->
        "Mixed Signals & Schedule Clash in ${city.name}" to
          "Missed calls after late workdays spark a tense evening exchange with your partner about priorities in ${city.name}."
      MaritalStatus.ENGAGED ->
        "Wedding & Family Expectations Clash in ${city.name}" to
          "Relatives weigh in sharply on ceremony logistics and living arrangements in ${city.name}, straining engagement calm."
      MaritalStatus.MARRIED ->
        "Household Stress & Budget Friction in ${city.name}" to
          "Unspoken fatigue over shared chores, bills, and visiting in-laws boils over at the kitchen table in ${city.name}."
      MaritalStatus.DIVORCED ->
        "Post-Split Logistics & Boundary Tension in ${city.name}" to
          "A terse message over shared commitments and holiday scheduling tests your composure in ${city.name}."
      MaritalStatus.WIDOWED ->
        "Family Pressure & Quiet Grief in ${city.name}" to
          "Well-meaning relatives push conflicting advice about big life changes before you feel ready in ${city.name}."
      MaritalStatus.SINGLE ->
        "Close-Circle Misunderstanding in ${city.name}" to
          "A sharp rumor and canceled weekend plans create awkward tension among close friends in ${city.name}."
    }

    return EventDefinition(
      id = proceduralId("rel_drama", context, rng),
      title = title,
      description = description,
      category = EventCategory.RELATIONSHIP,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 16, maxAge = 110),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "clear_air_over_dinner",
          label = "Book a quiet table in ${city.name} ($formattedDinner) to talk things through",
          hint = "Requires Cash $formattedDinner; restores warmth and lowers stress.",
          minCash = dinnerCost,
          consequence = EventConsequence(
            cashDelta = -dinnerCost,
            happinessDelta = 6,
            empathyDelta = 4,
            karmaDelta = 3,
            stressDelta = -6,
            outcomeLog = "Setting aside phones over a calm meal in ${city.name} cleared weeks of tension.",
          ),
        ),
        EventChoice(
          id = "honest_heart_to_heart",
          label = "Have an unhurried, honest conversation at home",
          hint = "Zero cost; builds empathy and emotional patience.",
          consequence = EventConsequence(
            empathyDelta = 4,
            patienceDelta = 4,
            happinessDelta = 4,
            stressDelta = -4,
            outcomeLog = "Listening first without getting defensive repaired trust cleanly.",
          ),
        ),
        EventChoice(
          id = "take_cooling_off_walk",
          label = "Take a brisk walk around ${city.name} to cool off before replying",
          hint = "Prevents escalation.",
          consequence = EventConsequence(
            patienceDelta = 3,
            disciplineDelta = 2,
            stressDelta = -2,
            outcomeLog = "Stepping outside for fresh air spared everyone words they might regret.",
          ),
        ),
      ),
    )
  }

  private fun buildCivicPoliticalEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val officeTitle = context.politicalProfile.currentOfficeTitle ?: "Civic Organizer"
    val eventFund = scaledLocalCurrency(context.country, usdBase = 400.0, multiplier = city.costOfLivingIndex)
    val formattedFund = context.country.currency.format(eventFund)
    return EventDefinition(
      id = proceduralId("civic_forum", context, rng),
      title = "${city.name} Town Hall Briefing",
      description = "As a $officeTitle, voters in ${city.name} invite you to address municipal priorities ahead of debates in ${context.country.legislatureName}.",
      category = EventCategory.POLITICAL,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = context.country.votingAge, maxAge = 100, requiresPoliticalInvolvement = true),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "host_open_mic",
          label = "Fund an open civic Q&A ($formattedFund) and publish commitments",
          hint = "Requires Cash $formattedFund; lifts public trust and influence.",
          minCash = eventFund,
          consequence = EventConsequence(
            cashDelta = -eventFund,
            politicalInfluenceDelta = 5,
            publicTrustDelta = 5,
            politicalReputationDelta = 4,
            outcomeLog = "Residents in ${city.name} applauded your transparent answers at the town hall.",
            newsHeadline = "${context.player.fullName} hosts packed civic Q&A in ${city.name} on ${context.country.legislatureName} agenda.",
          ),
        ),
        EventChoice(
          id = "meet_ward_leaders",
          label = "Hold focused roundtables with neighborhood associations",
          hint = "Builds political connections without campaign spending.",
          consequence = EventConsequence(
            politicalConnectionsDelta = 4,
            politicalInfluenceDelta = 3,
            publicTrustDelta = 2,
            outcomeLog = "Local ward captains in ${city.name} pledged closer policy coordination.",
          ),
        ),
      ),
    )
  }

  private fun buildCityMarketEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val fee = scaledLocalCurrency(context.country, usdBase = 320.0, multiplier = city.costOfLivingIndex)
    val formattedFee = context.country.currency.format(fee)
    val rebate = (fee * 3L) / 2L
    val formattedRebate = context.country.currency.format(rebate)
    val costDriver = when (context.country.id) {
      CountryIds.AUSTRALIA -> "council rates, energy tariffs, and commuter fares"
      CountryIds.INDIA -> "metro passes, power bills, and household staples"
      CountryIds.UNITED_KINGDOM -> "council tax, rail season tickets, and energy bills"
      CountryIds.UNITED_STATES -> "utility rates, transit fuel, and groceries"
      else -> "utility and transit prices"
    }
    return EventDefinition(
      id = proceduralId("city_market", context, rng),
      title = "Cost-of-Living Shift in ${city.name}",
      description = "Rising $costDriver in ${city.name} add $formattedFee to seasonal expenses unless you adapt quickly.",
      category = EventCategory.ECONOMIC,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 16, maxAge = 110),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "bulk_co_op",
          label = "Join a neighborhood bulk-buying & commuter pass co-op",
          hint = "Turns a pinch into $formattedRebate net savings.",
          consequence = EventConsequence(
            cashDelta = rebate - fee,
            disciplineDelta = 3,
            sociabilityDelta = 2,
            outcomeLog = "Smart budgeting in ${city.name} left you $formattedRebate ahead of seasonal bills.",
          ),
        ),
        EventChoice(
          id = "absorb_cost",
          label = "Absorb the $formattedFee jump to preserve convenience",
          hint = "Avoids extra errands.",
          consequence = EventConsequence(
            cashDelta = -fee,
            stressDelta = 2,
            outcomeLog = "You paid the extra $formattedFee around ${city.name} and moved on.",
          ),
        ),
      ),
    )
  }

  private fun buildHolidayEvent(
    context: EventEvalContext,
    city: CityConfig,
    holiday: HolidayConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val gift = scaledLocalCurrency(context.country, usdBase = 180.0, multiplier = 1.0)
    val formattedGift = context.country.currency.format(gift)
    val localCelebration = when (context.country.id) {
      CountryIds.AUSTRALIA ->
        "Across ${city.name}, neighbors fire up backyard barbecues, gather at local ovals, and share coastal sunshine for ${holiday.name}."
      CountryIds.INDIA ->
        "Homes and streets across ${city.name} glow with festive lamps, sweets, and lively family visits for ${holiday.name}."
      CountryIds.UNITED_STATES ->
        "Block parties, civic parades, and neighborhood cookouts light up ${city.name} for ${holiday.name}."
      CountryIds.UNITED_KINGDOM ->
        "High streets, community halls, and local parks across ${city.name} fill with festive spirit for ${holiday.name}."
      else ->
        "Across ${city.name}, communities gather to celebrate ${holiday.name}."
    }
    return EventDefinition(
      id = proceduralId("holiday_${holiday.month}_${holiday.day}", context, rng),
      title = "${holiday.name} in ${city.name}",
      description = "${holiday.description} $localCelebration",
      category = EventCategory.COUNTRY,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 0, maxAge = 120),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "sponsor_community_feast",
          label = "Contribute $formattedGift toward the ${city.name} celebration",
          hint = "Requires Cash $formattedGift; boosts karma and reputation.",
          minCash = gift,
          consequence = EventConsequence(
            cashDelta = -gift,
            karmaDelta = 5,
            happinessDelta = 6,
            reputationDelta = 3,
            outcomeLog = "Neighbors in ${city.name} thanked you warmly during ${holiday.name} festivities.",
          ),
        ),
        EventChoice(
          id = "celebrate_with_family",
          label = "Spend a joyful ${holiday.name} with family and close friends",
          hint = "Restores happiness and lowers stress.",
          consequence = EventConsequence(
            happinessDelta = 6,
            stressDelta = -4,
            empathyDelta = 2,
            outcomeLog = "${holiday.name} brought cheerful rest and warm conversations in ${city.name}.",
          ),
        ),
      ),
    )
  }

  private fun canonicalHolidayForMonth(countryId: String, month: Int): HolidayConfig? =
    when (countryId) {
      CountryIds.AUSTRALIA -> when (month) {
        1 -> HolidayConfig(1, 26, "Australia Day", "Summer harbour events, community awards, and coastal gatherings.")
        4 -> HolidayConfig(4, 25, "Anzac Day", "Dawn remembrance services honoring courage and national service.")
        6 -> HolidayConfig(6, 9, "King's Birthday Holiday", "Winter long-weekend markets and community sports.")
        11 -> HolidayConfig(11, 5, "Spring Carnival Day", "Spring racing sweeps and festive neighborhood lunches.")
        12 -> HolidayConfig(12, 26, "Boxing Day", "Test cricket mornings, coastal barbecues, and family rest.")
        else -> null
      }
      CountryIds.INDIA -> when (month) {
        1 -> HolidayConfig(1, 26, "Republic Day", "Commemorates the Constitution of India with civic parades.")
        8 -> HolidayConfig(8, 15, "Independence Day", "Celebrates India's independence with flag-hoisting ceremonies.")
        10 -> HolidayConfig(10, 2, "Gandhi Jayanti", "Honors Mahatma Gandhi's legacy of civic service.")
        11 -> HolidayConfig(11, 1, "Diwali", "Festival of Lights celebrated with lanterns, sweets, and family.")
        else -> null
      }
      CountryIds.UNITED_STATES -> when (month) {
        1 -> HolidayConfig(1, 1, "New Year's Day", "Marks the start of the new calendar year.")
        7 -> HolidayConfig(7, 4, "Independence Day", "Celebrates the Fourth of July with parades and fireworks.")
        11 -> HolidayConfig(11, 27, "Thanksgiving Day", "Traditional harvest feast shared with family and neighbors.")
        else -> null
      }
      CountryIds.UNITED_KINGDOM -> when (month) {
        1 -> HolidayConfig(1, 1, "New Year's Day", "National holiday welcoming the new year.")
        5 -> HolidayConfig(5, 26, "Spring Bank Holiday", "Late-spring civic fairs and outdoor gatherings.")
        8 -> HolidayConfig(8, 25, "Summer Bank Holiday", "End-of-summer street festivals and cultural parades.")
        11 -> HolidayConfig(11, 11, "Remembrance Day", "National observance honoring civic sacrifice.")
        else -> null
      }
      else -> null
    }

  private fun buildCommunityPulseEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val isHighCrimeCity = city.crimeIndex >= 0.44
    val localCost = scaledLocalCurrency(context.country, usdBase = 150.0, multiplier = city.costOfLivingIndex)
    val formattedCost = context.country.currency.format(localCost)
    return if (isHighCrimeCity) {
      EventDefinition(
        id = proceduralId("neighborhood_watch", context, rng),
        title = "Neighborhood Safety Drive in ${city.name}",
        description = "Residents on your block in ${city.name} organize street lighting upgrades and evening watch shifts.",
        category = EventCategory.RANDOM,
        sourceType = EventSourceType.PROCEDURAL,
        condition = EventCondition(minAge = 12, maxAge = 100),
        isRepeatable = true,
        choices = listOf(
          EventChoice(
            id = "fund_lights",
            label = "Pitch in $formattedCost for solar lane lights",
            hint = "Requires Cash $formattedCost; boosts safety and reputation.",
            minCash = localCost,
            consequence = EventConsequence(
              cashDelta = -localCost,
              karmaDelta = 5,
              reputationDelta = 4,
              politicalConnectionsDelta = 2,
              outcomeLog = "Brighter street corners made evening walks in ${city.name} noticeably calmer.",
            ),
          ),
          EventChoice(
            id = "walk_shift",
            label = "Volunteer for a weekend community clean-up and watch walk",
            hint = "Free civic contribution.",
            consequence = EventConsequence(
              karmaDelta = 4,
              sociabilityDelta = 3,
              healthDelta = 2,
              outcomeLog = "Meeting neighbors along the block built genuine mutual trust.",
            ),
          ),
        ),
      )
    } else {
      val marketTitle = if (context.country.id == CountryIds.AUSTRALIA) {
        "Coastal Makers & Growers Market in ${city.name}"
      } else {
        "Street Arts & Book Pop-Up in ${city.name}"
      }
      EventDefinition(
        id = proceduralId("cultural_pop_up", context, rng),
        title = marketTitle,
        description = "Local makers and storytellers set up an open-air cultural market near central ${city.name} for the weekend.",
        category = EventCategory.RANDOM,
        sourceType = EventSourceType.PROCEDURAL,
        condition = EventCondition(minAge = 6, maxAge = 100),
        isRepeatable = true,
        choices = listOf(
          EventChoice(
            id = "buy_local",
            label = "Pick up books and artisan crafts ($formattedCost)",
            hint = "Requires Cash $formattedCost; lifts creativity and joy.",
            minCash = localCost,
            consequence = EventConsequence(
              cashDelta = -localCost,
              creativityDelta = 3,
              happinessDelta = 5,
              outcomeLog = "Supporting independent creators in ${city.name} left you inspired.",
            ),
          ),
          EventChoice(
            id = "browse_and_chat",
            label = "Stroll the stalls and chat with local artists",
            hint = "Relaxing social afternoon.",
            consequence = EventConsequence(
              sociabilityDelta = 3,
              stressDelta = -3,
              happinessDelta = 3,
              outcomeLog = "Live acoustic music in ${city.name} made the afternoon fly by.",
            ),
          ),
        ),
      )
    }
  }

  private fun buildLocalWellnessEvent(
    context: EventEvalContext,
    city: CityConfig,
    rng: DeterministicRng,
  ): EventDefinition {
    val membership = scaledLocalCurrency(context.country, usdBase = 120.0, multiplier = city.costOfLivingIndex)
    val formattedMembership = context.country.currency.format(membership)
    val wellnessFlavor = when (context.country.id) {
      CountryIds.AUSTRALIA -> "coastal fitness, ocean-swim, and Saturday parkrun"
      CountryIds.INDIA -> "sunrise yoga, badminton, and outdoor mindfulness"
      CountryIds.UNITED_KINGDOM -> "leisure-centre conditioning and Saturday parkrun"
      CountryIds.UNITED_STATES -> "greenway 5K running and outdoor strength"
      else -> "outdoor fitness and mindfulness"
    }
    return EventDefinition(
      id = proceduralId("wellness_park", context, rng),
      title = "Seasonal Wellness Camp in ${city.name}",
      description = "Community trainers in ${city.name} launch a 6-week $wellnessFlavor program.",
      category = EventCategory.HEALTH,
      sourceType = EventSourceType.PROCEDURAL,
      condition = EventCondition(minAge = 6, maxAge = 110),
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "full_coaching",
          label = "Enroll in guided sessions ($formattedMembership)",
          hint = "Requires Cash $formattedMembership; strong health boost.",
          minCash = membership,
          consequence = EventConsequence(
            cashDelta = -membership,
            healthDelta = 6,
            stressDelta = -5,
            happinessDelta = 4,
            outcomeLog = "Structured morning sessions in ${city.name} boosted your stamina.",
          ),
        ),
        EventChoice(
          id = "free_park_runs",
          label = "Join the free Saturday community park jogs",
          hint = "Steady fitness at zero cost.",
          consequence = EventConsequence(
            healthDelta = 4,
            disciplineDelta = 2,
            sociabilityDelta = 2,
            outcomeLog = "Running beside friendly ${city.name} neighbors lifted your mood.",
          ),
        ),
      ),
    )
  }

  private fun proceduralId(prefix: String, context: EventEvalContext, rng: DeterministicRng): String =
    "proc_${prefix}_${context.currentDate.year}_${context.currentDate.month}_${rng.nextInt(100_000)}"

  private fun scaledLocalCurrency(
    country: CountryConfig,
    usdBase: Double,
    multiplier: Double,
  ): Long {
    val raw = (usdBase * multiplier * country.currency.usdExchangeRate).toLong().coerceAtLeast(10L)
    return when {
      raw >= 10_000L -> (raw / 500L) * 500L
      raw >= 1_000L -> (raw / 100L) * 100L
      raw >= 100L -> (raw / 10L) * 10L
      else -> raw
    }
  }
}
