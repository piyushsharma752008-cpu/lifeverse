package com.lifeverse.core.events

import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventCondition
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventDefinition
import com.lifeverse.core.model.EventSourceType

/**
 * Stage 6 expansion bank covering childhood clubs, school friendships/rivalries, interactive
 * career moments, multi-stage delayed events returning years later, crime & court drama,
 * interactive prison events, fame/scandals, luxury lifestyle, and multi-generation dynasty secrets.
 */
internal object ExpansionEventsBank {
  val allEvents: List<EventDefinition> by lazy {
    childhoodAndSchoolEvents() +
      multiStageReturningEvents() +
      crimeAndCourtEvents() +
      prisonEvents() +
      fameAndLifestyleEvents() +
      careerAndRelationshipDepthEvents() +
      dynastyEvents()
  }

  private fun childhoodAndSchoolEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_child_garage_mentorship",
      title = "Neighborhood Tinker & Mentor",
      description = "A retired engineer down your street notices you sketching gear ratios on notebook margins and offers to mentor your weekend builds.",
      category = EventCategory.CHILDHOOD,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 10, maxAge = 14),
      probabilityWeight = 1.4,
      priority = 45,
      choices = listOf(
        EventChoice(
          id = "apprentice_weekends",
          label = "Spend Saturdays building prototypes with the mentor",
          hint = "Schedules an unexpected career return 12 years later.",
          consequence = EventConsequence(
            intelligenceDelta = 4,
            creativityDelta = 4,
            patienceDelta = 3,
            setStoryFlag = "CHILDHOOD_MENTOR_BOND",
            scheduleDeferredEventId = "evt_return_mentor_venture",
            deferredDelayYears = 12,
            outcomeLog = "You built solar sensors and model bridges together — a bond you will cross paths with again.",
          ),
        ),
        EventChoice(
          id = "focus_playground",
          label = "Thank them politely and run off with school friends",
          hint = "Favors immediate sociability.",
          consequence = EventConsequence(
            sociabilityDelta = 4,
            happinessDelta = 4,
            outcomeLog = "You spent carefree afternoons racing bikes around the block.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_teen_club_championship",
      title = "Inter-School Championship Finals",
      description = "Regional finals for extracurricular clubs arrive, and your team needs someone to step up under bright auditorium lights.",
      category = EventCategory.EDUCATION,
      sourceType = EventSourceType.SCHEDULED,
      condition = EventCondition(minAge = 13, maxAge = 18),
      probabilityWeight = 1.3,
      priority = 40,
      choices = listOf(
        EventChoice(
          id = "take_lead_stage",
          label = "Take the lead anchor role in front of the judges",
          hint = "Builds charisma, fame seed, and honors.",
          minCharisma = 45,
          consequence = EventConsequence(
            charismaDelta = 5,
            reputationDelta = 4,
            fameDelta = 3,
            outcomeLog = "Judges applauded your composure under pressure, putting your school on the podium.",
          ),
        ),
        EventChoice(
          id = "backstage_prep",
          label = "Coordinate strategy notes and coach younger teammates",
          hint = "Builds discipline and empathy.",
          consequence = EventConsequence(
            disciplineDelta = 4,
            empathyDelta = 3,
            happinessDelta = 3,
            outcomeLog = "Your calm prep notes carried the squad cleanly through every round.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_uni_campus_fellowship",
      title = "Campus Innovation Showcase",
      description = "University societies are pitching capstone projects to visiting alumni founders and civic leaders.",
      category = EventCategory.EDUCATION,
      sourceType = EventSourceType.HANDWRITTEN,
      condition = EventCondition(minAge = 18, maxAge = 24, educationStages = setOf(EducationStage.UNIVERSITY, EducationStage.POSTGRADUATE)),
      probabilityWeight = 1.4,
      priority = 38,
      choices = listOf(
        EventChoice(
          id = "pitch_bold_prototype",
          label = "Present an ambitious cross-disciplinary prototype",
          hint = "Requires Intelligence 55+; sets up future investor callback.",
          minIntelligence = 55,
          consequence = EventConsequence(
            ambitionDelta = 4,
            creativityDelta = 4,
            reputationDelta = 4,
            setStoryFlag = "CAMPUS_SHOWCASE_WINNER",
            scheduleDeferredEventId = "evt_return_alumni_investor",
            deferredDelayYears = 5,
            outcomeLog = "Two alumni executives pocketed your card after your sharp Q&A defense.",
          ),
        ),
        EventChoice(
          id = "network_faculty",
          label = "Use the mixer to deepen faculty mentorship ties",
          hint = "Boosts academic rigor and connections.",
          consequence = EventConsequence(
            intelligenceDelta = 3,
            disciplineDelta = 3,
            politicalConnectionsDelta = 2,
            outcomeLog = "Visiting scholars invited you into their research reading group.",
          ),
        ),
      ),
    ),
  )

  private fun multiStageReturningEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_return_mentor_venture",
      title = "Return of the Retired Mentor",
      description = "Twelve years after building Saturday prototypes, your retired engineering mentor writes with a patent royalty trust share — remembering your early grit.",
      category = EventCategory.FINANCE,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 22, maxAge = 45, requiredStoryFlags = setOf("CHILDHOOD_MENTOR_BOND")),
      probabilityWeight = 2.0,
      priority = 88,
      choices = listOf(
        EventChoice(
          id = "accept_patent_trust",
          label = "Accept the co-inventor grant and honor their workshop legacy",
          hint = "Major cash windfall and karma.",
          consequence = EventConsequence(
            cashDelta = 18_000L,
            happinessDelta = 10,
            reputationDelta = 5,
            karmaDelta = 5,
            outcomeLog = "Your mentor's industrial patent licensed cleanly, yielding a generous milestone payout.",
          ),
        ),
        EventChoice(
          id = "donate_stem_lab",
          label = "Endow a neighborhood youth STEM bench with half the proceeds",
          hint = "Huge reputation and civic influence boost.",
          consequence = EventConsequence(
            cashDelta = 9_000L,
            reputationDelta = 10,
            karmaDelta = 10,
            politicalInfluenceDelta = 4,
            newsHeadline = "Local Neighborhood Workshop Endows Youth STEM Grants",
            outcomeLog = "Passing your mentor's gift forward inspired a whole new cohort of students.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_return_alumni_investor",
      title = "Alumni Executive Remembers Your Campus Pitch",
      description = "The alumni executive who saw your university prototype years ago reaches out with a seed partnership or executive fast-track offer.",
      category = EventCategory.CAREER,
      sourceType = EventSourceType.HANDWRITTEN,
      condition = EventCondition(minAge = 23, maxAge = 40, requiredStoryFlags = setOf("CAMPUS_SHOWCASE_WINNER")),
      probabilityWeight = 2.0,
      priority = 85,
      choices = listOf(
        EventChoice(
          id = "claim_seed_check",
          label = "Accept advisory retainer & seed capital",
          hint = "Substantial capital injection + ambition boost.",
          consequence = EventConsequence(
            cashDelta = 24_000L,
            ambitionDelta = 5,
            reputationDelta = 6,
            outcomeLog = "Backed by your university showcase track record, you secured private growth capital.",
          ),
        ),
        EventChoice(
          id = "decline_stay_independent",
          label = "Keep 100% independence and ask for industry introductions instead",
          hint = "Boosts connections & discipline.",
          consequence = EventConsequence(
            politicalConnectionsDelta = 6,
            disciplineDelta = 4,
            reputationDelta = 4,
            outcomeLog = "You kept full equity ownership while gaining powerful boardroom introductions.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_career_whistleblower_setup",
      title = "Dubious Expense Ledger Discovery",
      description = "While reviewing quarterly accounts, you spot irregularities masked by senior leadership.",
      category = EventCategory.CAREER,
      sourceType = EventSourceType.HANDWRITTEN,
      condition = EventCondition(minAge = 24, maxAge = 65, requiresOccupation = true),
      probabilityWeight = 1.0,
      priority = 42,
      choices = listOf(
        EventChoice(
          id = "report_auditors",
          label = "File an anonymous compliance report to external auditors",
          hint = "Righteous move; triggers federal inquiry years later.",
          consequence = EventConsequence(
            karmaDelta = 8,
            stressDelta = 8,
            setStoryFlag = "WHISTLEBLOWER_REPORTED",
            scheduleDeferredEventId = "evt_return_whistleblower_award",
            deferredDelayYears = 4,
            outcomeLog = "You archived verified discrepancies and submitted a sealed compliance notice.",
          ),
        ),
        EventChoice(
          id = "keep_quiet_bonus",
          label = "Sign off quietly and collect your year-end bonus",
          hint = "Cash payout, but carries hidden criminal/scandal risk later.",
          consequence = EventConsequence(
            cashDelta = 6_500L,
            karmaDelta = -8,
            notorietyDelta = 4,
            heatDelta = 8,
            outcomeLog = "Your bonus cleared promptly, though lingering audit footnotes make you uneasy.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_return_whistleblower_award",
      title = "Regulator Integrity Commendation",
      description = "Four years after your sealed compliance report, federal auditors conclude the probe and recognize your testimony.",
      category = EventCategory.POLITICAL,
      sourceType = EventSourceType.HANDWRITTEN,
      condition = EventCondition(minAge = 27, maxAge = 75, requiredStoryFlags = setOf("WHISTLEBLOWER_REPORTED")),
      probabilityWeight = 2.0,
      priority = 86,
      choices = listOf(
        EventChoice(
          id = "accept_public_honor",
          label = "Appear publicly to champion corporate transparency",
          hint = "Major public trust, fame & whistleblower reward.",
          consequence = EventConsequence(
            cashDelta = 15_000L,
            publicTrustDelta = 12,
            reputationDelta = 10,
            fameDelta = 6,
            newsHeadline = "Key Compliance Whistleblower Honored After Multi-Year Probe",
            outcomeLog = "National news praised your courage; several civic boards requested your counsel.",
          ),
        ),
        EventChoice(
          id = "accept_quiet_grant",
          label = "Accept the statutory whistleblower award privately without press fanfare",
          hint = "Full award payout while maintaining low profile.",
          consequence = EventConsequence(
            cashDelta = 15_000L,
            karmaDelta = 6,
            patienceDelta = 4,
            outcomeLog = "You quietly banked the federal award and returned focus to your everyday craft.",
          ),
        ),
      ),
    ),
  )

  private fun crimeAndCourtEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_crime_blackmarket_broker",
      title = "Encrypted Syndicate Approach",
      description = "An anonymous courier slips a matte-black card under your door inviting you into a lucrative underground logistics ring.",
      category = EventCategory.CRIME,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 18, maxAge = 65, requiresPrison = false, minRiskTolerance = 55),
      probabilityWeight = 1.1,
      priority = 36,
      choices = listOf(
        EventChoice(
          id = "run_drop_contract",
          label = "Accept a low-profile logistics drop contract",
          hint = "Fast cash payout, raises investigation heat.",
          consequence = EventConsequence(
            cashDelta = 8_000L,
            karmaDelta = -7,
            notorietyDelta = 8,
            heatDelta = 14,
            outcomeLog = "You completed the midnight handoff cleanly, pocketing thick unmarked envelopes.",
          ),
        ),
        EventChoice(
          id = "burn_card_alert",
          label = "Shred the card and walk away cleanly",
          hint = "Protects karma and clean record.",
          consequence = EventConsequence(
            karmaDelta = 5,
            disciplineDelta = 3,
            outcomeLog = "You refused to compromise your future for quick underground money.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_crime_rival_snitch_rumor",
      title = "Whispers of an Informant",
      description = "Word circulates in back-alley circles that law enforcement has obtained wiretaps linking local crews to past operations.",
      category = EventCategory.CRIME,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 18, maxAge = 75, minCriminalRank = 1, requiresPrison = false),
      probabilityWeight = 1.3,
      priority = 44,
      choices = listOf(
        EventChoice(
          id = "lay_low_clean_books",
          label = "Lay low for months and scrub digital footprints",
          hint = "Costs cash, cools heat sharply.",
          minCash = 2_000L,
          consequence = EventConsequence(
            cashDelta = -2_000L,
            heatDelta = -18,
            patienceDelta = 3,
            outcomeLog = "Quiet discipline cooled police surveillance before warrants could land.",
          ),
        ),
        EventChoice(
          id = "double_down_heist",
          label = "Press ahead boldly before patrols tighten",
          hint = "High reward + high heat.",
          consequence = EventConsequence(
            cashDelta = 12_000L,
            notorietyDelta = 10,
            heatDelta = 22,
            outcomeLog = "You struck fast and moved assets before investigators locked the perimeter.",
          ),
        ),
      ),
    ),
  )

  private fun prisonEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_prison_library_mentor",
      title = "Voices in the Prison Library",
      description = "While shelving legal volumes in the facility library, an older inmate offers tutoring on constitutional appeals and business bookkeeping.",
      category = EventCategory.PRISON,
      sourceType = EventSourceType.HANDWRITTEN,
      condition = EventCondition(minAge = 18, maxAge = 90, requiresPrison = true),
      probabilityWeight = 1.6,
      priority = 55,
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "study_appeals_law",
          label = "Study legal briefs and rebuild your mindset",
          hint = "Boosts intelligence, patience & reputation.",
          consequence = EventConsequence(
            intelligenceDelta = 4,
            patienceDelta = 4,
            karmaDelta = 4,
            stressDelta = -5,
            outcomeLog = "Hours spent studying case law restored focus behind bars.",
          ),
        ),
        EventChoice(
          id = "keep_yard_contacts",
          label = "Trade yard favors for syndicate street intelligence",
          hint = "Builds notoriety & risk appetite.",
          consequence = EventConsequence(
            notorietyDelta = 6,
            riskToleranceDelta = 3,
            outcomeLog = "You memorized underground contacts across three districts before lights out.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_prison_workshop_craft",
      title = "Correctional Craft & Commissary Drive",
      description = "Guards allow trusted inmates to restore donated bicycles and furniture for local community shelters.",
      category = EventCategory.PRISON,
      sourceType = EventSourceType.HANDWRITTEN,
      condition = EventCondition(minAge = 18, maxAge = 90, requiresPrison = true),
      probabilityWeight = 1.4,
      priority = 48,
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "volunteer_restoration",
          label = "Lead the restoration bench with care",
          hint = "Builds karma, discipline & happiness.",
          consequence = EventConsequence(
            karmaDelta = 6,
            disciplineDelta = 4,
            happinessDelta = 5,
            outcomeLog = "Seeing restored bikes shipped to neighborhood kids gave rare purpose.",
          ),
        ),
        EventChoice(
          id = "mentor_apprentices",
          label = "Teach younger inmates woodshop & repair fundamentals",
          hint = "Boosts empathy, sociability & prison standing.",
          consequence = EventConsequence(
            empathyDelta = 5,
            sociabilityDelta = 3,
            reputationDelta = 2,
            outcomeLog = "Two crewmates mastered brake calibration under your patient guidance.",
          ),
        ),
      ),
    ),
  )

  private fun fameAndLifestyleEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_fame_late_night_invitation",
      title = "Prime-Time Late-Night Broadcast",
      description = "Producers invite you onto a flagship national talk show watched by millions.",
      category = EventCategory.FAME,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 16, maxAge = 85, minFame = 20, requiresPrison = false),
      probabilityWeight = 1.5,
      priority = 52,
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "charm_live_audience",
          label = "Tell sharp, candid stories and tease upcoming projects",
          hint = "Requires Charisma 55+; huge fame boost.",
          minCharisma = 55,
          consequence = EventConsequence(
            fameDelta = 10,
            reputationDelta = 6,
            happinessDelta = 6,
            newsHeadline = "Talk Show Appearance Draws Viral Praise Across Social Feeds",
            outcomeLog = "Clips from your late-night segment trended for three straight days!",
          ),
        ),
        EventChoice(
          id = "controversial_hot_take",
          label = "Drop a fearless controversial headline to dominate the news cycle",
          hint = "Big fame jump, risks public backlash.",
          consequence = EventConsequence(
            fameDelta = 12,
            reputationDelta = -5,
            stressDelta = 5,
            outcomeLog = "Every commentator spent the week debating your live remarks!",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_lifestyle_concours_rally",
      title = "Private Supercar & Collector Gala",
      description = "Collectors invite wealthy patrons and enthusiasts to an invitation-only coastal exhibition.",
      category = EventCategory.LIFESTYLE,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 21, maxAge = 85, minWealth = 120_000L, requiresPrison = false),
      probabilityWeight = 1.2,
      priority = 38,
      choices = listOf(
        EventChoice(
          id = "host_vip_table",
          label = "Sponsor a VIP salon table and connect with collectors",
          hint = "Requires Cash 5,000; boosts reputation, fame & connections.",
          minCash = 5_000L,
          consequence = EventConsequence(
            cashDelta = -5_000L,
            reputationDelta = 6,
            fameDelta = 4,
            politicalConnectionsDelta = 5,
            outcomeLog = "Fine-art curators and luxury executives added you to their private circle.",
          ),
        ),
        EventChoice(
          id = "enjoy_quiet_tour",
          label = "Browse classic coaches and network informally",
          hint = "Free enjoyment.",
          consequence = EventConsequence(
            happinessDelta = 4,
            creativityDelta = 2,
            outcomeLog = "Inspired by timeless design lines, you left energized.",
          ),
        ),
      ),
    ),
  )

  private fun careerAndRelationshipDepthEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_career_crossroads_headhunt",
      title = "Confidential Executive Headhunter Call",
      description = "A rival firm's recruiter invites you to dinner, offering insider leverage against your current employer.",
      category = EventCategory.CAREER,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 24, maxAge = 64, requiresOccupation = true, requiresPrison = false),
      probabilityWeight = 1.2,
      priority = 40,
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "negotiate_retention_package",
          label = "Leverage the interest transparently for a retention bonus",
          hint = "Requires Charisma 52+; pays bonus cleanly.",
          minCharisma = 52,
          consequence = EventConsequence(
            cashDelta = 5_000L,
            reputationDelta = 3,
            ambitionDelta = 2,
            outcomeLog = "Management matched external interest with an immediate retention bonus.",
          ),
        ),
        EventChoice(
          id = "stay_loyal_focused",
          label = "Decline politely and focus on delivering this quarter's goals",
          hint = "Builds discipline & trust.",
          consequence = EventConsequence(
            disciplineDelta = 3,
            karmaDelta = 2,
            outcomeLog = "Your steady loyalty strengthened leadership trust across your team.",
          ),
        ),
      ),
    ),
    EventDefinition(
      id = "evt_rel_surprise_anniversary",
      title = "Unplanned Weekend Getaway",
      description = "Busy schedules have piled up, and someone close suggests dropping everything for a spontaneous coastal road trip.",
      category = EventCategory.RELATIONSHIP,
      sourceType = EventSourceType.RELATIONSHIP,
      condition = EventCondition(minAge = 18, maxAge = 80, requiresPrison = false),
      probabilityWeight = 1.3,
      priority = 32,
      isRepeatable = true,
      choices = listOf(
        EventChoice(
          id = "pack_bags_go",
          label = "Book a boutique cabin and unplug together",
          hint = "Costs 800; huge happiness & stress recovery.",
          minCash = 800L,
          consequence = EventConsequence(
            cashDelta = -800L,
            happinessDelta = 10,
            stressDelta = -10,
            empathyDelta = 3,
            outcomeLog = "Watching the sunrise far from notifications reset both your spirits.",
          ),
        ),
        EventChoice(
          id = "cook_home_dinner",
          label = "Stay in and cook an unhurried homemade feast",
          hint = "Low cost, warm comfort.",
          consequence = EventConsequence(
            happinessDelta = 6,
            stressDelta = -5,
            outcomeLog = "Laughter around a candlelit kitchen table beat any crowded resort.",
          ),
        ),
      ),
    ),
  )

  private fun dynastyEvents(): List<EventDefinition> = listOf(
    EventDefinition(
      id = "evt_dynasty_attic_chronicle",
      title = "Grandparent's Brass-Bound Chronicle",
      description = "Sorting through old family trunks, you uncover handwritten journals, deeds, and letters spanning earlier generations of your bloodline.",
      category = EventCategory.DYNASTY,
      sourceType = EventSourceType.CHARACTER_SPECIFIC,
      condition = EventCondition(minAge = 18, maxAge = 90, minGeneration = 2),
      probabilityWeight = 1.8,
      priority = 70,
      choices = listOf(
        EventChoice(
          id = "preserve_archive_exhibit",
          label = "Bind the family chronicles and establish a family scholarship memory",
          hint = "Boosts reputation, empathy & political influence.",
          consequence = EventConsequence(
            reputationDelta = 7,
            empathyDelta = 4,
            happinessDelta = 7,
            politicalInfluenceDelta = 3,
            outcomeLog = "Honoring your ancestors' resilience deepened family pride across every household.",
          ),
        ),
        EventChoice(
          id = "auction_collectible_stamps",
          label = "Appraise vintage bonds and rare stamps tucked inside the trunk",
          hint = "Unlocks hidden ancestor savings.",
          consequence = EventConsequence(
            cashDelta = 14_000L,
            happinessDelta = 5,
            outcomeLog = "An appraiser discovered rare vintage certificates worth a neat family windfall!",
          ),
        ),
      ),
    ),
  )
}
