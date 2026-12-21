package com.lifeverse.ui.preview

import com.lifeverse.core.model.AchievementRecord
import com.lifeverse.core.model.ActivityCategory
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.EducationRecord
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventSourceType
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.HolidayConfig
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.PartySeedConfig
import com.lifeverse.core.model.PendingEventPrompt
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.RegionConfig
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.RngState
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.TaxBracket
import com.lifeverse.core.model.WorldState
import com.lifeverse.ui.LifeverseScreen

/** Sample data strictly for Compose `@Preview` rendering in Android Studio. */
object PreviewData {
  val indiaConfig = CountryConfig(
    id = "IN",
    name = "India",
    flagEmoji = "\uD83C\uDDEE\uD83C\uDDF3",
    systemName = "Federal Parliamentary Republic",
    legislatureName = "Parliament of India",
    configVersion = 1,
    currency = CurrencyConfig(
      code = "INR",
      symbol = "\u20B9",
      usdExchangeRate = 83.5,
      startingCashByTier = mapOf(
        BackgroundTier.IMPOVERISHED to 1_500L,
        BackgroundTier.WORKING_CLASS to 12_000L,
        BackgroundTier.MIDDLE_CLASS to 75_000L,
        BackgroundTier.AFFLUENT to 450_000L,
        BackgroundTier.WEALTHY to 2_500_000L,
      ),
    ),
    divisionLabel = "State",
    regions = listOf(
      RegionConfig(
        id = "IN_KA",
        name = "Karnataka",
        divisionType = "State",
        populationMillions = 68.0,
        prosperityIndex = 1.15,
        cities = listOf(
          CityConfig("IN_BLR", "IN_KA", "Bengaluru", 1.12, 1.25, 0.28),
          CityConfig("IN_MYS", "IN_KA", "Mysuru", 0.85, 0.92, 0.18),
        ),
      )
    ),
    primarySchoolLabel = "Primary School",
    secondarySchoolLabel = "Higher Secondary",
    universityLabel = "University",
    taxBrackets = listOf(
      TaxBracket(0L, 300_000L, 0.0),
      TaxBracket(300_000L, 1_000_000L, 10.0),
      TaxBracket(1_000_000L, null, 25.0),
    ),
    corporateTaxRatePct = 22.0,
    baseInflationPct = 4.9,
    baseGdpGrowthPct = 6.8,
    baseUnemploymentPct = 6.2,
    votingAge = 18,
    retirementAge = 60,
    electionCycleYears = 5,
    politicalOffices = listOf(
      PoliticalOfficeConfig(
        id = "IN_CORP",
        title = "Municipal Corporator",
        level = PoliticalLevel.LOCAL,
        minAge = 21,
        termYears = 5,
        annualSalary = 600_000L,
        requiresElection = true,
        requiresLegislatureSeat = false,
        description = "Elected ward representative overseeing local civic infrastructure.",
      ),
      PoliticalOfficeConfig(
        id = "IN_MP",
        title = "Member of Parliament (Lok Sabha)",
        level = PoliticalLevel.NATIONAL_LEGISLATURE,
        minAge = 25,
        termYears = 5,
        annualSalary = 1_800_000L,
        requiresElection = true,
        requiresLegislatureSeat = true,
        description = "National legislator debating federal budgets and bills.",
      ),
    ),
    holidays = listOf(HolidayConfig(8, 15, "Independence Day", "National celebration")),
    defaultParties = listOf(
      PartySeedConfig("IN_P1", "Janata Progress Front", "JPF", 1984, 52, 48, 39.5, 240, 1100, true, "Urban Reformers, Agrarian Wing"),
    ),
    maleFirstNames = listOf("Aarav", "Rohan", "Vikram"),
    femaleFirstNames = listOf("Ananya", "Diya", "Meera"),
    neutralFirstNames = listOf("Kiran", "Arya"),
    lastNames = listOf("Sharma", "Nair", "Patel"),
    familyBackgroundOptions = listOf("Nuclear Family", "Joint Family", "Educator Household"),
  )

  val samplePlayer = Character(
    id = 1L,
    isPlayer = true,
    fullName = "Aarav Sharma",
    gender = Gender.MALE,
    birthDate = SimDate(2000, 6, 15),
    deathYear = null,
    isAlive = true,
    countryId = "IN",
    cityId = "IN_BLR",
    backgroundTier = BackgroundTier.MIDDLE_CLASS,
    familyBackgroundLabel = "Educator Household",
    traits = PersonalityTraits(
      ambition = 74,
      intelligence = 81,
      creativity = 66,
      discipline = 72,
      charisma = 68,
      empathy = 61,
      sociability = 59,
      riskTolerance = 54,
      patience = 65,
    ),
    health = 88,
    happiness = 79,
    looks = 70,
    reputation = 67,
    karma = 74,
    stress = 28,
    cash = 345_000L,
    savings = 620_000L,
    debt = 0L,
    retirementSavings = 180_000L,
    monthlyIncome = 115_000L,
    monthlyExpenses = 48_000L,
    maritalStatus = MaritalStatus.SINGLE,
    educationStage = EducationStage.UNIVERSITY,
    educationDescription = "B.Tech Computer Science",
    occupationId = "ENG_SWE",
    occupationTitle = "Software Engineer",
    employerName = "Deccan Systems Ltd.",
    careerLevel = 3,
    jobPerformance = 82,
    workExperienceYears = 4,
  )

  val sampleEvents = listOf(
    LifeEventRecord(
      id = 103L,
      sequenceNo = 103L,
      year = 2026,
      month = 6,
      day = 15,
      category = EventCategory.CAREER,
      title = "Annual Performance Review",
      description = "You led a critical backend migration on schedule and earned praise from leadership.",
      choiceMade = "Request Promotion Track",
      deltaSummary = "+8 Reputation, +12% Salary",
      isMajor = true,
    ),
    LifeEventRecord(
      id = 102L,
      sequenceNo = 102L,
      year = 2026,
      month = 3,
      day = 10,
      category = EventCategory.POLITICAL,
      title = "Neighborhood Civic Forum",
      description = "Residents gathered in Bengaluru to debate urban transit expansion.",
      choiceMade = "Speak at Town Hall",
      deltaSummary = "+4 Political Influence, +3 Public Trust",
      isPolitical = true,
    ),
    LifeEventRecord(
      id = 101L,
      sequenceNo = 101L,
      year = 2025,
      month = 9,
      day = 2,
      category = EventCategory.HEALTH,
      title = "Half Marathon Finisher",
      description = "Months of early morning runs paid off with a strong finish.",
      deltaSummary = "+6 Health, +5 Happiness, -6 Stress",
    ),
  )

  val sampleSnapshot = GameSnapshot(
    world = WorldState(
      saveSlotId = "preview_slot",
      saveVersion = 1,
      seed = 4829104L,
      rngState = RngState(11L, 22L),
      currentDate = SimDate(2026, 6, 15),
      difficulty = Difficulty.REALISTIC,
      scenario = StartingScenario.SCHOLAR,
      playerCharacterId = 1L,
      activeCountryId = "IN",
      inflationIndex = 1.04,
      globalGdpGrowthPct = 3.2,
      nextSequenceNo = 104L,
    ),
    player = samplePlayer,
    politicalProfile = PoliticalProfile(
      characterId = 1L,
      politicalInfluence = 18,
      publicTrust = 62,
      politicalReputation = 58,
      partyLoyalty = 10,
      publicApproval = 55,
      politicalConnections = 16,
      politicalExperience = 12,
      campaignExperience = 4,
    ),
    countryState = CountryRuntimeState(
      countryId = "IN",
      gdpGrowthPct = 6.9,
      inflationPct = 4.7,
      unemploymentPct = 5.9,
      rulingPartyId = "IN_P1",
      governmentApproval = 54,
      nextElectionYear = 2029,
      diplomacyScore = 72,
    ),
    countryConfig = indiaConfig,
    allCountriesState = listOf(
      CountryRuntimeState("IN", 6.9, 4.7, 5.9, "IN_P1", 54, 2029, 72),
    ),
    relationships = listOf(
      RelationshipRecord(1L, 1L, 2L, "Rajesh Sharma", 54, "College Professor", RelationshipType.PARENT, 86, 90, 0, 5, 2000, true, true),
      RelationshipRecord(2L, 1L, 3L, "Kavita Sharma", 51, "School Principal", RelationshipType.PARENT, 91, 94, 0, 4, 2000, true, true),
      RelationshipRecord(3L, 1L, 4L, "Riya Sharma", 22, "Medical Student", RelationshipType.SIBLING, 78, 82, 0, 12, 2004, true, true),
    ),
    educationHistory = listOf(
      EducationRecord(1L, 1L, EducationStage.UNIVERSITY, "Bengaluru Institute of Tech", "Computer Science", 2018, 2022, 3.8, 25, true),
    ),
    careerHistory = listOf(
      CareerRecord(1L, 1L, "ENG_SWE", "Software Engineer", "Deccan Systems Ltd.", "Technology", 2022, null, 1_380_000L, false, true),
    ),
    parties = listOf(
      PoliticalParty("IN_P1", "IN", "Janata Progress Front", "JPF", 1984, 52, 48, null, "R. Deshmukh", 39.5, 450_000_000L, 240, 1100, true, null, "Urban Reformers"),
    ),
    achievements = listOf(
      AchievementRecord("GRAD_UNI", "University Graduate", "Completed a university degree.", "Education", 2022, true),
      AchievementRecord("MILLIONAIRE", "First Crore", "Reach a net worth of ₹1Cr.", "Wealth", null, false),
    ),
    recentEvents = sampleEvents,
    totalEventCount = 3,
    recentNews = listOf(
      NewsItem(1L, 2026, 6, "IN", "Economy", "Bengaluru Tech Exports Hit Record High", "Strong software demand lifts domestic growth above 6.8%.", "Growth"),
    ),
    lastAgeUpDurationMs = 14L,
  )

  val sampleActivities = listOf(
    ActivityDefinition("ACT_GYM", "Hit the Gym", "Cardio & strength session for longevity.", ActivityCategory.HEALTH, 14, 90, 2_000L),
    ActivityDefinition("ACT_READ", "Read Strategy & Policy", "Sharpen analytical thinking.", ActivityCategory.MIND, 10, 100, 0L),
    ActivityDefinition("ACT_VOLUNTEER", "Civic Volunteering", "Build community trust and visibility.", ActivityCategory.CIVIC, 16, 95, 0L),
    ActivityDefinition("ACT_FAMILY", "Call Family", "Stay close with parents and siblings.", ActivityCategory.SOCIAL, 6, 110, 0L),
  )

  val samplePendingEvent = PendingEventPrompt(
    eventId = "EVT_CIVIC_PANEL",
    title = "Invited to Policy Innovation Panel",
    description = "City planners in Bengaluru want an engineer's perspective on public transit digitization.",
    category = EventCategory.POLITICAL,
    sourceType = EventSourceType.HANDWRITTEN,
    choices = listOf(
      EventChoice(
        id = "c1",
        label = "Present a detailed open-data blueprint",
        hint = "High analytical preparation required.",
        minIntelligence = 70,
        consequence = EventConsequence(reputationDelta = 8, politicalInfluenceDelta = 5, outcomeLog = "Your proposal impressed the panel."),
      ),
      EventChoice(
        id = "c2",
        label = "Deliver an inspiring public keynote",
        hint = "Requires strong crowd presence.",
        minCharisma = 85,
        consequence = EventConsequence(publicTrustDelta = 8, outcomeLog = "Crowd loved it."),
      ),
      EventChoice(
        id = "c3",
        label = "Politely decline and focus on work",
        hint = "Keep stress low.",
        consequence = EventConsequence(stressDelta = -4, outcomeLog = "You kept your week calm."),
      ),
    ),
  )

  val sampleSaveSlot = SaveSlotSummary(
    slotId = "preview_slot",
    slotName = "Aarav's Journey",
    playerName = "Aarav Sharma",
    age = 26,
    countryId = "IN",
    countryName = "India",
    occupationTitle = "Software Engineer",
    wealth = 1_145_000L,
    currencySymbol = "\u20B9",
    currentYear = 2026,
    isAlive = true,
    updatedAtEpochMs = 1_765_000_000_000L,
    schemaVersion = 1,
    hasBackup = true,
    isHealthy = true,
  )

  val sampleCreatorState = LifeverseScreen.CharacterCreator(
    countries = listOf(indiaConfig),
    slotName = "Aarav Sharma",
    fullName = "Aarav Sharma",
    gender = Gender.MALE,
    countryId = "IN",
    cityId = "IN_BLR",
    birthYear = 2004,
    birthMonth = 6,
    birthDay = 15,
    familyBackgroundLabel = "Educator Household",
    economicTier = BackgroundTier.MIDDLE_CLASS,
    traits = PersonalityTraits(ambition = 65, intelligence = 72, discipline = 68),
    scenario = StartingScenario.CLASSIC,
    difficulty = Difficulty.REALISTIC,
    seedText = "4829104",
  )
}
