package com.lifeverse.core.events

import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventCondition
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventDefinition
import com.lifeverse.core.model.EventEvalContext
import com.lifeverse.core.model.EventSourceType
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.HolidayConfig
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.RegionConfig
import com.lifeverse.core.model.SimDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventRepositoryTest {
  private val repository = DefaultEventRepository()

  @Test
  fun eventBankMeetsMinimumCountCoverageAndChoiceSafetyInvariants() {
    val allEvents = repository.getAllEvents()
    assertTrue("Expected at least 95 events, found ${allEvents.size}", allEvents.size >= 95)
    assertEquals(allEvents.size, allEvents.map { it.id }.toSet().size)

    for (event in allEvents) {
      assertNotNull(repository.findEvent(event.id))
      assertTrue("${event.id} title must not be blank", event.title.isNotBlank())
      assertTrue("${event.id} description must not be blank", event.description.isNotBlank())
      assertTrue("${event.id} must have >= 2 choices", event.choices.size >= 2)
      assertEquals(event.choices.size, event.choices.map { it.id }.toSet().size)
      for (choice in event.choices) {
        assertTrue("${event.id}/${choice.id} label must not be blank", choice.label.isNotBlank())
        assertTrue(
          "${event.id}/${choice.id} outcomeLog must not be blank",
          choice.consequence.outcomeLog.isNotBlank(),
        )
        assertTrue("${event.id}/${choice.id} minIntelligence must be >= 0", choice.minIntelligence >= 0)
        assertTrue("${event.id}/${choice.id} minCharisma must be >= 0", choice.minCharisma >= 0)
        assertTrue("${event.id}/${choice.id} minCash must be >= 0", choice.minCash >= 0L)
      }
      assertTrue(
        "${event.id} must have at least one zero-requirement fallback choice",
        event.choices.any { it.minIntelligence == 0 && it.minCharisma == 0 && it.minCash == 0L },
      )
    }

    // Verify all major life stages have events
    val lifeStages = listOf(0..5, 6..12, 13..17, 18..25, 26..59, 60..90)
    for (stage in lifeStages) {
      assertTrue(
        "Missing events overlapping age range $stage",
        allEvents.any { it.condition.minAge <= stage.last && it.condition.maxAge >= stage.first },
      )
    }

    // Verify country-specific events exist for IN, US, UK, and AU
    for (countryId in listOf(
      CountryIds.INDIA,
      CountryIds.UNITED_STATES,
      CountryIds.UNITED_KINGDOM,
      CountryIds.AUSTRALIA,
    )) {
      assertTrue(
        "Missing country-specific event for $countryId",
        allEvents.any { countryId in it.condition.countryIds },
      )
    }

    // Verify all Stage 3 & Stage 5 milestone, licensing, career, business, relationship, and macro events exist
    val requiredStage3And5Ids = listOf(
      // Entrance exams & scholarships
      "evt_exam_in_neet_crunch",
      "evt_exam_in_jee_marathon",
      "evt_exam_us_sat_scholarship",
      "evt_exam_us_mcat_crucible",
      "evt_exam_uk_ucat_interview",
      "evt_exam_au_atar_sprint",
      "evt_exam_global_fellowship_panel",
      // Foreign licensing & relocation
      "evt_lic_usmle_clinical_rotation",
      "evt_lic_plab_nhs_shadow",
      "evt_lic_amc_rural_australia",
      "evt_lic_ielts_study_group",
      "evt_lic_relocation_culture_shock",
      "evt_lic_credential_equivalence_audit",
      "evt_au_skilled_migration_points",
      // Career depth
      "evt_career_prod_outage",
      "evt_career_surgical_ethics",
      "evt_career_courtroom_settlement",
      "evt_career_whistleblowing",
      "evt_career_venture_vs_balance",
      "evt_career_freelance_retainer",
      "evt_early_digital_nomad_dilemma",
      // Business & entrepreneurship
      "evt_biz_angel_term_sheet",
      "evt_biz_competitor_price_war",
      "evt_biz_supply_chain_crunch",
      "evt_biz_viral_media_interview",
      "evt_biz_regulatory_tax_audit",
      "evt_biz_engineer_poaching",
      // Relationships & family
      "evt_rel_partner_abroad",
      "evt_rel_wedding_budget_split",
      "evt_rel_parenting_milestone",
      "evt_rel_sibling_loan",
      "evt_rel_rival_reconciliation",
      "evt_rel_parents_golden_anniversary",
      // Stage 5 world, macro & Australia
      "evt_world_ai_automation_shift",
      "evt_world_sovereign_trade_pact",
      "evt_world_inflation_squeeze",
      "evt_world_healthcare_breakthrough",
      "evt_world_bilateral_skilled_visa",
      "evt_world_climate_grid_transition",
      "evt_world_cybersecurity_breach",
      "evt_world_sovereign_debt_debate",
      "evt_au_housing_affordability_summit",
      "evt_au_bushfire_community_resilience",
      "evt_au_resources_vs_tech_boom",
      "evt_primary_au_nippers_carnival",
      "evt_senior_au_superannuation_review",
      "evt_senior_global_philanthropy_trust",
      "evt_teen_global_climate_science_olympiad",
    )
    for (eventId in requiredStage3And5Ids) {
      assertNotNull("Expected curated Stage 3/5 event '$eventId' in EventBank", repository.findEvent(eventId))
    }

    assertNull(repository.findEvent("evt_does_not_exist"))
  }

  @Test
  fun evaluateEligibleEventsFiltersByAgeCountryTraitsOccupationPoliticsAndTriggeredIds() {
    val india = testCountry(CountryIds.INDIA, "INR", "₹", 84.5, "in_ka_bengaluru", "Bengaluru")
    val us = testCountry(CountryIds.UNITED_STATES, "USD", "$", 1.0, "us_ny_nyc", "New York City")

    // Age 28 employed, politically active, wealthy, high intelligence/charisma/riskTolerance in India
    val activeIndiaContext = EventEvalContext(
      player = testPlayer(
        ageYears = 28,
        currentYear = 2026,
        countryId = CountryIds.INDIA,
        cityId = "in_ka_bengaluru",
        educationStage = EducationStage.UNIVERSITY,
        occupationId = "eng_lead",
        occupationTitle = "Staff Engineer",
        employerName = "Deccan Systems",
        cash = 25_000L,
        health = 82,
        traits = PersonalityTraits(
          ambition = 75,
          intelligence = 75,
          charisma = 70,
          riskTolerance = 70,
        ),
      ),
      politicalProfile = PoliticalProfile(
        characterId = 1L,
        partyId = "in_party_nra",
        politicalExperience = 4,
      ),
      currentDate = SimDate(2026, 5, 10),
      country = india,
      triggeredEventIds = emptySet(),
      recentCategories = emptyList(),
    )

    val indiaEligibleIds = repository.evaluateEligibleEvents(activeIndiaContext).map { it.id }.toSet()
    assertTrue("evt_prime_in_monsoon_infra" in indiaEligibleIds)
    assertTrue("evt_prime_party_whip" in indiaEligibleIds)
    assertTrue("evt_prime_angel_investment" in indiaEligibleIds)
    assertTrue("evt_prime_promotion_politics" in indiaEligibleIds)
    assertFalse("evt_prime_us_healthcare_bill" in indiaEligibleIds)
    assertFalse("evt_child_first_words" in indiaEligibleIds)
    // Health is 82, above maxHealth=65 for health wake-up call
    assertFalse("evt_prime_health_wake_up" in indiaEligibleIds)

    // Non-repeatable triggered events must be excluded, repeatable events remain eligible
    val retriggeredContext = activeIndiaContext.copy(
      triggeredEventIds = setOf("evt_prime_party_whip", "evt_prime_recession_wave"),
    )
    val afterTriggerIds = repository.evaluateEligibleEvents(retriggeredContext).map { it.id }.toSet()
    assertFalse("evt_prime_party_whip" in afterTriggerIds)
    assertTrue("evt_prime_recession_wave" in afterTriggerIds)

    // Low stats, non-political, unemployed US college student aged 20
    val usStudentContext = EventEvalContext(
      player = testPlayer(
        ageYears = 20,
        currentYear = 2026,
        countryId = CountryIds.UNITED_STATES,
        cityId = "us_ny_nyc",
        educationStage = EducationStage.UNIVERSITY,
        occupationId = null,
        occupationTitle = "Student",
        employerName = "",
        cash = 500L,
        health = 50,
        traits = PersonalityTraits(
          ambition = 40,
          intelligence = 45,
          charisma = 40,
          riskTolerance = 30,
        ),
      ),
      politicalProfile = PoliticalProfile(characterId = 1L),
      currentDate = SimDate(2026, 5, 10),
      country = us,
      triggeredEventIds = emptySet(),
      recentCategories = emptyList(),
    )

    val usStudentIds = repository.evaluateEligibleEvents(usStudentContext).map { it.id }.toSet()
    assertTrue("evt_early_us_student_loans" in usStudentIds)
    assertTrue("evt_uni_campus_protest" in usStudentIds)
    assertFalse("evt_uni_scholarship_offer" in usStudentIds) // requires minIntelligence=60
    assertFalse("evt_early_first_salary" in usStudentIds) // requiresOccupation=true
    assertFalse("evt_early_startup_pitch" in usStudentIds) // requires ambition/riskTolerance
    assertFalse("evt_prime_party_whip" in usStudentIds) // requiresPoliticalInvolvement
    assertFalse("evt_early_in_civil_service" in usStudentIds) // India-only
  }

  @Test
  fun pickEventsForTickIsDeterministicPrioritizesMilestonesAndAvoidsBackToBackCategories() {
    val uk = testCountry(CountryIds.UNITED_KINGDOM, "GBP", "£", 0.79, "uk_lon_london", "London")
    val milestoneContext = EventEvalContext(
      player = testPlayer(
        ageYears = 18,
        currentYear = 2026,
        countryId = CountryIds.UNITED_KINGDOM,
        cityId = "uk_lon_london",
        educationStage = EducationStage.SECONDARY,
        occupationId = null,
        occupationTitle = "Student",
        employerName = "",
        cash = 1_200L,
        health = 85,
      ),
      politicalProfile = PoliticalProfile(characterId = 1L),
      currentDate = SimDate(2026, 6, 15),
      country = uk,
      triggeredEventIds = emptySet(),
      recentCategories = listOf(EventCategory.EDUCATION),
    )

    val pickA = repository.pickEventsForTick(milestoneContext, DeterministicRng(12345L), maxEvents = 2)
    val pickB = repository.pickEventsForTick(milestoneContext, DeterministicRng(12345L), maxEvents = 2)

    assertEquals(pickA, pickB)
    assertEquals(2, pickA.size)
    // Priority 96 coming-of-age milestone must appear first
    assertEquals("evt_adult_coming_of_age", pickA.first().id)
    // Second pick must not repeat the first pick's category
    assertFalse(pickA[0].category == pickA[1].category)
    assertTrue(repository.pickEventsForTick(milestoneContext, DeterministicRng(1L), maxEvents = 0).isEmpty())

    // Verify back-to-back avoidance against recentCategories on a synthetic pool
    val customRepo = DefaultEventRepository(
      listOf(
        sampleEvent("e1", EventCategory.CAREER, priority = 20, weight = 10.0),
        sampleEvent("e2", EventCategory.FINANCE, priority = 20, weight = 1.0),
        sampleEvent("e3", EventCategory.HEALTH, priority = 20, weight = 1.0),
      ),
    )
    val avoidCareerContext = milestoneContext.copy(recentCategories = listOf(EventCategory.CAREER))
    val pickedAvoid = customRepo.pickEventsForTick(avoidCareerContext, DeterministicRng(77L), maxEvents = 1)
    assertEquals(1, pickedAvoid.size)
    assertFalse(pickedAvoid.first().category == EventCategory.CAREER)
  }

  @Test
  fun buildProceduralEventLocalizesCityCurrencyOccupationPoliticsAndHolidays() {
    val india = testCountry(
      countryId = CountryIds.INDIA,
      currencyCode = "INR",
      symbol = "₹",
      usdRate = 84.5,
      cityId = "in_mh_mumbai",
      cityName = "Mumbai",
      holidays = listOf(HolidayConfig(month = 8, day = 15, name = "Independence Day", description = "National holiday.")),
    )

    val context = EventEvalContext(
      player = testPlayer(
        ageYears = 30,
        currentYear = 2026,
        countryId = CountryIds.INDIA,
        cityId = "in_mh_mumbai",
        educationStage = EducationStage.POSTGRADUATE,
        occupationId = "policy_analyst",
        occupationTitle = "Policy Analyst",
        employerName = "Bombay Civic Institute",
        cash = 200_000L,
        health = 80,
      ),
      politicalProfile = PoliticalProfile(
        characterId = 1L,
        partyId = "in_party_nra",
        currentOfficeId = "in_municipal_councillor",
        currentOfficeTitle = "Municipal Councillor",
        politicalExperience = 5,
      ),
      currentDate = SimDate(2026, 8, 15),
      country = india,
      triggeredEventIds = emptySet(),
      recentCategories = listOf(EventCategory.HEALTH),
    )

    val eventA = repository.buildProceduralEvent(context, DeterministicRng(555L))
    val eventB = repository.buildProceduralEvent(context, DeterministicRng(555L))

    assertNotNull(eventA)
    assertEquals(eventA, eventB)
    assertEquals(EventSourceType.PROCEDURAL, eventA!!.sourceType)
    assertTrue("Expected city name Mumbai in '${eventA.title}' / '${eventA.description}'",
      eventA.title.contains("Mumbai") || eventA.description.contains("Mumbai"),
    )
    assertTrue(eventA.choices.size >= 2)
    assertFalse(eventA.category == EventCategory.HEALTH)

    // Verify childhood procedural event works at age 3 too
    val toddlerContext = context.copy(
      player = context.player.copy(
        birthDate = SimDate(2023, 1, 1),
        educationStage = EducationStage.NONE,
        occupationId = null,
        occupationTitle = "Toddler",
      ),
      politicalProfile = PoliticalProfile(characterId = 1L),
      currentDate = SimDate(2026, 3, 10),
      recentCategories = emptyList(),
    )
    val toddlerEvent = repository.buildProceduralEvent(toddlerContext, DeterministicRng(99L))
    assertNotNull(toddlerEvent)
    assertEquals(EventCategory.CHILDHOOD, toddlerEvent!!.category)
    assertTrue(toddlerEvent.description.contains("₹"))
  }

  @Test
  fun evaluateEligibleEventsMatchesAustraliaConditionsAndStage3And5Events() {
    val australia = testCountry(
      countryId = CountryIds.AUSTRALIA,
      currencyCode = "AUD",
      symbol = "A$",
      usdRate = 1.54,
      cityId = "au_nsw_sydney",
      cityName = "Sydney",
      holidays = listOf(
        HolidayConfig(month = 1, day = 26, name = "Australia Day", description = "National summer holiday."),
        HolidayConfig(month = 4, day = 25, name = "Anzac Day", description = "National day of remembrance."),
      ),
    )

    // 1. Australian Year 12 secondary student aged 18
    val auYear12Context = EventEvalContext(
      player = testPlayer(
        ageYears = 18,
        currentYear = 2026,
        countryId = CountryIds.AUSTRALIA,
        cityId = "au_nsw_sydney",
        educationStage = EducationStage.SECONDARY,
        occupationId = null,
        occupationTitle = "Student",
        employerName = "",
        cash = 1_500L,
        health = 88,
      ),
      politicalProfile = PoliticalProfile(characterId = 1L),
      currentDate = SimDate(2026, 10, 15),
      country = australia,
      triggeredEventIds = emptySet(),
      recentCategories = emptyList(),
    )

    val auYear12Ids = repository.evaluateEligibleEvents(auYear12Context).map { it.id }.toSet()
    assertTrue("evt_exam_au_atar_sprint" in auYear12Ids)
    assertTrue("evt_au_bushfire_community_resilience" in auYear12Ids)
    assertFalse("evt_exam_in_neet_crunch" in auYear12Ids)
    assertFalse("evt_exam_us_sat_scholarship" in auYear12Ids)
    assertFalse("evt_exam_uk_ucat_interview" in auYear12Ids)
    assertFalse("evt_lic_amc_rural_australia" in auYear12Ids) // requires University+ and age >= 23
    assertFalse("evt_primary_au_nippers_carnival" in auYear12Ids) // maxAge = 13

    // 2. Australian postgraduate clinician & founder aged 29, politically active
    val auAdultContext = EventEvalContext(
      player = testPlayer(
        ageYears = 29,
        currentYear = 2026,
        countryId = CountryIds.AUSTRALIA,
        cityId = "au_nsw_sydney",
        educationStage = EducationStage.POSTGRADUATE,
        occupationId = "med_resident",
        occupationTitle = "Surgical Registrar",
        employerName = "Sydney Harbour Hospital",
        cash = 20_000L,
        health = 82,
        traits = PersonalityTraits(
          ambition = 75,
          intelligence = 72,
          charisma = 68,
          riskTolerance = 65,
        ),
      ),
      politicalProfile = PoliticalProfile(
        characterId = 1L,
        partyId = "au_party_alp",
        politicalExperience = 3,
      ),
      currentDate = SimDate(2026, 4, 25),
      country = australia,
      triggeredEventIds = emptySet(),
      recentCategories = emptyList(),
    )

    val auAdultIds = repository.evaluateEligibleEvents(auAdultContext).map { it.id }.toSet()
    assertTrue("evt_lic_amc_rural_australia" in auAdultIds)
    assertTrue("evt_lic_credential_equivalence_audit" in auAdultIds)
    assertTrue("evt_au_skilled_migration_points" in auAdultIds)
    assertTrue("evt_au_housing_affordability_summit" in auAdultIds)
    assertTrue("evt_au_resources_vs_tech_boom" in auAdultIds)
    assertTrue("evt_world_bilateral_skilled_visa" in auAdultIds)
    assertTrue("evt_career_surgical_ethics" in auAdultIds)
    assertTrue("evt_career_prod_outage" in auAdultIds)
    assertTrue("evt_biz_angel_term_sheet" in auAdultIds)
    assertTrue("evt_world_ai_automation_shift" in auAdultIds)
    assertTrue("evt_world_sovereign_trade_pact" in auAdultIds)
    assertTrue("evt_world_sovereign_debt_debate" in auAdultIds)
    assertFalse("evt_prime_in_monsoon_infra" in auAdultIds)
    assertFalse("evt_prime_us_healthcare_bill" in auAdultIds)
    assertFalse("evt_prime_uk_nhs_council" in auAdultIds)
    assertFalse("evt_senior_au_superannuation_review" in auAdultIds)

    // 3. Australian senior aged 66 with wealth for philanthropy
    val auSeniorContext = auAdultContext.copy(
      player = testPlayer(
        ageYears = 66,
        currentYear = 2026,
        countryId = CountryIds.AUSTRALIA,
        cityId = "au_nsw_sydney",
        educationStage = EducationStage.UNIVERSITY,
        occupationId = null,
        occupationTitle = "Retired",
        employerName = "Pension & Retirement",
        cash = 25_000L,
        health = 74,
      ),
    )

    val auSeniorIds = repository.evaluateEligibleEvents(auSeniorContext).map { it.id }.toSet()
    assertTrue("evt_senior_au_superannuation_review" in auSeniorIds)
    assertTrue("evt_senior_global_philanthropy_trust" in auSeniorIds)
    assertTrue("evt_world_healthcare_breakthrough" in auSeniorIds)
    assertFalse("evt_au_skilled_migration_points" in auSeniorIds) // maxAge = 40
    assertFalse("evt_exam_au_atar_sprint" in auSeniorIds)

    // 4. Verify India & UK entrance exams match their specific countries and stages
    val indiaTeenContext = auYear12Context.copy(
      player = auYear12Context.player.copy(
        countryId = CountryIds.INDIA,
        cityId = "in_ka_bengaluru",
      ),
      country = testCountry(CountryIds.INDIA, "INR", "₹", 84.5, "in_ka_bengaluru", "Bengaluru"),
    )
    val indiaTeenIds = repository.evaluateEligibleEvents(indiaTeenContext).map { it.id }.toSet()
    assertTrue("evt_exam_in_neet_crunch" in indiaTeenIds)
    assertTrue("evt_exam_in_jee_marathon" in indiaTeenIds)
    assertFalse("evt_exam_au_atar_sprint" in indiaTeenIds)
  }

  @Test
  fun buildProceduralEventReactsToAustraliaBusinessExamsAndRelationshipDrama() {
    val australia = testCountry(
      countryId = CountryIds.AUSTRALIA,
      currencyCode = "AUD",
      symbol = "A$",
      usdRate = 1.54,
      cityId = "au_vic_melbourne",
      cityName = "Melbourne",
      holidays = listOf(
        HolidayConfig(month = 4, day = 25, name = "Anzac Day", description = "Dawn remembrance across Australia."),
      ),
    )

    fun assertProceduralIntegrity(event: EventDefinition) {
      assertEquals(EventSourceType.PROCEDURAL, event.sourceType)
      assertTrue("${event.id} must localize Melbourne", event.title.contains("Melbourne") || event.description.contains("Melbourne"))
      assertTrue("${event.id} must have >= 2 choices", event.choices.size >= 2)
      assertEquals(event.choices.size, event.choices.map { it.id }.toSet().size)
      assertTrue(
        "${event.id} must have zero-requirement fallback choice",
        event.choices.any { it.minIntelligence == 0 && it.minCharisma == 0 && it.minCash == 0L },
      )
    }

    // 1. Australia holiday + city procedural generation
    val auHolidayContext = EventEvalContext(
      player = testPlayer(
        ageYears = 28,
        currentYear = 2026,
        countryId = CountryIds.AUSTRALIA,
        cityId = "au_vic_melbourne",
        educationStage = EducationStage.UNIVERSITY,
        occupationId = "civil_eng",
        occupationTitle = "Civil Engineer",
        employerName = "Yarra Infrastructure",
        cash = 10_000L,
        health = 85,
      ),
      politicalProfile = PoliticalProfile(characterId = 1L),
      currentDate = SimDate(2026, 4, 25),
      country = australia,
      triggeredEventIds = emptySet(),
      recentCategories = emptyList(),
    )

    val holidayEvents = (1L..60L)
      .mapNotNull { seed -> repository.buildProceduralEvent(auHolidayContext, DeterministicRng(seed)) }
    holidayEvents.forEach(::assertProceduralIntegrity)
    assertTrue(
      "Expected Anzac Day procedural holiday in Melbourne",
      holidayEvents.any { it.category == EventCategory.COUNTRY && it.title.contains("Anzac Day") && it.description.contains("Melbourne") },
    )

    // 2. Fallback AU holiday when CountryConfig.holidays is empty
    val bareAustralia = australia.copy(holidays = emptyList())
    val bareAuEvents = (1L..60L)
      .mapNotNull { seed -> repository.buildProceduralEvent(auHolidayContext.copy(country = bareAustralia), DeterministicRng(seed)) }
    assertTrue(
      "Expected fallback Anzac Day procedural event even when holidays list is empty",
      bareAuEvents.any { it.category == EventCategory.COUNTRY && it.title.contains("Anzac Day") },
    )

    // 3. Active business ownership procedural event reaction
    val businessOwnerContext = auHolidayContext.copy(
      player = auHolidayContext.player.copy(
        occupationId = "biz_founder",
        occupationTitle = "Startup Founder",
        employerName = "Southern Cross Labs",
      ),
      currentDate = SimDate(2026, 7, 10),
    )
    val businessEvents = (1L..80L)
      .mapNotNull { seed -> repository.buildProceduralEvent(businessOwnerContext, DeterministicRng(seed)) }
    businessEvents.forEach(::assertProceduralIntegrity)
    assertTrue(
      "Expected FINANCE procedural event reacting to active business ownership",
      businessEvents.any {
        it.category == EventCategory.FINANCE &&
          it.title.contains("Southern Cross Labs") &&
          it.description.contains("A$")
      },
    )

    // 4. Exam milestone procedural reaction (Australia AMC / ATAR)
    val examContext = auHolidayContext.copy(
      player = auHolidayContext.player.copy(
        birthDate = SimDate(2001, 1, 1),
        educationStage = EducationStage.POSTGRADUATE,
        occupationId = null,
        occupationTitle = "Student",
        employerName = "",
      ),
      currentDate = SimDate(2026, 7, 10),
      triggeredEventIds = setOf("evt_lic_amc_rural_australia"),
    )
    val examEvents = (1L..80L)
      .mapNotNull { seed -> repository.buildProceduralEvent(examContext, DeterministicRng(seed)) }
    examEvents.forEach(::assertProceduralIntegrity)
    assertTrue(
      "Expected EDUCATION procedural event reacting to AMC exam milestone",
      examEvents.any {
        it.category == EventCategory.EDUCATION &&
          it.title.contains("AMC") &&
          it.description.contains("Melbourne")
      },
    )

    // 5. Relationship drama procedural reaction
    val dramaContext = auHolidayContext.copy(
      player = auHolidayContext.player.copy(
        maritalStatus = MaritalStatus.MARRIED,
        stress = 74,
      ),
      currentDate = SimDate(2026, 7, 10),
    )
    val dramaEvents = (1L..80L)
      .mapNotNull { seed -> repository.buildProceduralEvent(dramaContext, DeterministicRng(seed)) }
    dramaEvents.forEach(::assertProceduralIntegrity)
    assertTrue(
      "Expected RELATIONSHIP procedural event reacting to marriage & high stress",
      dramaEvents.any {
        it.category == EventCategory.RELATIONSHIP &&
          it.description.contains("Melbourne")
      },
    )
  }

  private fun sampleEvent(
    id: String,
    category: EventCategory,
    priority: Int,
    weight: Double,
  ): EventDefinition = EventDefinition(
    id = id,
    title = id,
    description = id,
    category = category,
    sourceType = EventSourceType.HANDWRITTEN,
    condition = EventCondition(minAge = 0, maxAge = 100),
    probabilityWeight = weight,
    priority = priority,
    choices = listOf(
      EventChoice("c1", "Option 1", consequence = EventConsequence(outcomeLog = "Done 1")),
      EventChoice("c2", "Option 2", consequence = EventConsequence(outcomeLog = "Done 2")),
    ),
  )

  private fun testPlayer(
    ageYears: Int,
    currentYear: Int,
    countryId: String,
    cityId: String,
    educationStage: EducationStage,
    occupationId: String?,
    occupationTitle: String,
    employerName: String,
    cash: Long,
    health: Int,
    traits: PersonalityTraits = PersonalityTraits(),
    maritalStatus: MaritalStatus = MaritalStatus.SINGLE,
    stress: Int = 20,
    happiness: Int = 70,
  ): Character = Character(
    id = 1L,
    isPlayer = true,
    fullName = "Test Citizen",
    gender = Gender.NON_BINARY,
    birthDate = SimDate(currentYear - ageYears, 1, 1),
    countryId = countryId,
    cityId = cityId,
    backgroundTier = BackgroundTier.MIDDLE_CLASS,
    traits = traits,
    health = health,
    happiness = happiness,
    looks = 60,
    reputation = 55,
    karma = 50,
    stress = stress,
    cash = cash,
    savings = 0L,
    debt = 0L,
    retirementSavings = 0L,
    monthlyIncome = 3_000L,
    monthlyExpenses = 1_500L,
    maritalStatus = maritalStatus,
    educationStage = educationStage,
    educationDescription = educationStage.label,
    occupationId = occupationId,
    occupationTitle = occupationTitle,
    employerName = employerName,
    careerLevel = if (occupationId != null) 2 else 0,
    jobPerformance = 70,
    workExperienceYears = if (occupationId != null) 3 else 0,
  )

  private fun testCountry(
    countryId: String,
    currencyCode: String,
    symbol: String,
    usdRate: Double,
    cityId: String,
    cityName: String,
    holidays: List<HolidayConfig> = emptyList(),
  ): CountryConfig = CountryConfig(
    id = countryId,
    name = countryId,
    flagEmoji = "",
    systemName = "Republic",
    legislatureName = "Parliament",
    configVersion = 1,
    currency = CurrencyConfig(
      code = currencyCode,
      symbol = symbol,
      usdExchangeRate = usdRate,
      startingCashByTier = BackgroundTier.entries.associateWith { 1_000L },
    ),
    divisionLabel = "Region",
    regions = listOf(
      RegionConfig(
        id = "${countryId}_r1",
        name = "Region 1",
        divisionType = "State",
        populationMillions = 10.0,
        prosperityIndex = 1.0,
        cities = listOf(
          CityConfig(
            id = cityId,
            regionId = "${countryId}_r1",
            name = cityName,
            costOfLivingIndex = 1.0,
            jobMarketIndex = 1.0,
            crimeIndex = 0.3,
          ),
        ),
      ),
    ),
    primarySchoolLabel = "Primary School",
    secondarySchoolLabel = "Secondary School",
    universityLabel = "University",
    taxBrackets = emptyList(),
    corporateTaxRatePct = 25.0,
    baseInflationPct = 3.0,
    baseGdpGrowthPct = 3.0,
    baseUnemploymentPct = 5.0,
    votingAge = 18,
    retirementAge = 65,
    electionCycleYears = 4,
    politicalOffices = emptyList(),
    holidays = holidays,
    defaultParties = emptyList(),
    maleFirstNames = listOf("Alex"),
    femaleFirstNames = listOf("Maya"),
    neutralFirstNames = listOf("Jordan"),
    lastNames = listOf("Patel"),
    familyBackgroundOptions = listOf("Nuclear Family"),
  )
}
