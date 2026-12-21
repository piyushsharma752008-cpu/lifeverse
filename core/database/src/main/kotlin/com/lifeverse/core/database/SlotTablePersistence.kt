package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL
import com.lifeverse.core.model.AchievementRecord
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.BuyoutOffer
import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.DiplomacyRelation
import com.lifeverse.core.model.EducationRecord
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.ElectionCandidate
import com.lifeverse.core.model.ElectionRecord
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventPage
import com.lifeverse.core.model.ExamRecord
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.GovernmentOfficeHolder
import com.lifeverse.core.model.LegislatureBill
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.NpcDetail
import com.lifeverse.core.model.PendingEventPrompt
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalCampaignState
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.PropertyInteriorStyle
import com.lifeverse.core.model.PropertyRecord
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.RngState
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SocialPost
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.WorldState
import kotlinx.serialization.json.Json

/**
 * Relational persistence mapper across all 26 normalized slot tables plus `triggered_events`
 * and `meta_info`.
 */
internal object SlotTablePersistence {
  private const val RECENT_NEWS_LIMIT = 30

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  fun writeFullSnapshot(
    conn: SQLiteConnection,
    snapshot: GameSnapshot,
    slotName: String?,
    updatedAtEpochMs: Long,
  ) {
    upsertWorldState(conn, snapshot.world)
    upsertCountriesAndGeography(conn, snapshot, forceGeography = true)
    upsertCharacter(conn, snapshot.player)
    upsertNpcCharacters(conn, snapshot)
    upsertPoliticalProfile(conn, snapshot.politicalProfile, snapshot.player.id)

    syncMutableDomainTables(conn, snapshot)
    replaceTableRows(conn, "social_posts", UPSERT_SOCIAL_POST_SQL, snapshot.socialPosts) { s ->
      bindSocialPost(this, s)
    }
    replaceTableRows(conn, "achievements", UPSERT_ACHIEVEMENT_SQL, snapshot.achievements) { a ->
      bindAchievement(this, a)
    }

    // Preserve older paginated life_events and news_items already stored in SQLite;
    // upsert any recent/updated entries from the in-memory snapshot.
    conn.executeBatch(UPSERT_LIFE_EVENT_SQL, snapshot.recentEvents) { ev ->
      bindLifeEvent(this, ev)
    }
    conn.executeBatch(UPSERT_NEWS_ITEM_SQL, snapshot.recentNews) { news ->
      bindNewsItem(this, news)
    }

    conn.execSQL("DELETE FROM triggered_events")
    conn.executeBatch(
      "INSERT OR IGNORE INTO triggered_events (event_id) VALUES (?)",
      snapshot.triggeredEventIds,
    ) { eventId ->
      bindText(1, eventId)
    }

    writeMetaInfo(conn, snapshot, slotName, updatedAtEpochMs)
  }

  /**
   * Incrementally persists tick results inside a single transaction without deleting or rewriting
   * historical `life_events`, `news_items`, `social_posts`, `triggered_events`, or static geography rows.
   */
  fun writeTickDelta(
    conn: SQLiteConnection,
    snapshot: GameSnapshot,
    newEvents: List<LifeEventRecord>,
    newNews: List<NewsItem>,
    updatedAtEpochMs: Long,
  ) {
    val previousCountryId = readMetaValue(conn, LifeverseSchema.META_KEY_ACTIVE_COUNTRY_ID)
    val needsGeography = previousCountryId != snapshot.countryConfig.id || !hasRegionsForCountry(conn, snapshot.countryConfig.id)

    upsertWorldState(conn, snapshot.world)
    upsertCountriesAndGeography(conn, snapshot, forceGeography = needsGeography)
    upsertCharacter(conn, snapshot.player)
    upsertNpcCharacters(conn, snapshot)
    upsertPoliticalProfile(conn, snapshot.politicalProfile, snapshot.player.id)

    // Incremental append-only writes for history and social feed tables.
    conn.executeBatch(UPSERT_LIFE_EVENT_SQL, newEvents) { ev ->
      bindLifeEvent(this, ev)
    }
    conn.executeBatch(UPSERT_NEWS_ITEM_SQL, newNews) { news ->
      bindNewsItem(this, news)
    }
    conn.executeBatch(
      "INSERT OR IGNORE INTO triggered_events (event_id) VALUES (?)",
      snapshot.triggeredEventIds,
    ) { eventId ->
      bindText(1, eventId)
    }
    conn.executeBatch(UPSERT_ACHIEVEMENT_SQL, snapshot.achievements) { a ->
      bindAchievement(this, a)
    }
    conn.executeBatch(UPSERT_SOCIAL_POST_SQL, snapshot.socialPosts) { s ->
      bindSocialPost(this, s)
    }

    // Sync active mutable domain collections.
    syncMutableDomainTables(conn, snapshot)

    writeMetaInfo(conn, snapshot, slotName = null, updatedAtEpochMs = updatedAtEpochMs)
  }

  private fun syncMutableDomainTables(conn: SQLiteConnection, snapshot: GameSnapshot) {
    replaceTableRows(conn, "relationships", UPSERT_RELATIONSHIP_SQL, snapshot.relationships) { r ->
      bindRelationship(this, r)
    }
    replaceTableRows(conn, "npc_details", UPSERT_NPC_DETAIL_SQL, snapshot.npcDetails) { n ->
      bindNpcDetail(this, n)
    }
    replaceTableRows(conn, "education_records", UPSERT_EDUCATION_SQL, snapshot.educationHistory) { e ->
      bindEducation(this, e)
    }
    replaceTableRows(conn, "career_history", UPSERT_CAREER_SQL, snapshot.careerHistory) { c ->
      bindCareer(this, c)
    }
    replaceTableRows(conn, "exam_records", UPSERT_EXAM_RECORD_SQL, snapshot.examRecords) { e ->
      bindExamRecord(this, e)
    }
    replaceTableRows(conn, "political_parties", UPSERT_PARTY_SQL, snapshot.parties) { p ->
      bindParty(this, p)
    }
    replaceTableRows(conn, "elections", UPSERT_ELECTION_SQL, snapshot.elections) { e ->
      bindElection(this, e)
    }
    replaceTableRows(conn, "election_candidates", UPSERT_CANDIDATE_SQL, snapshot.electionCandidates) { c ->
      bindCandidate(this, c)
    }
    replaceTableRows(conn, "government_offices", UPSERT_OFFICE_SQL, snapshot.officeHolders) { o ->
      bindOffice(this, o)
    }
    replaceTableRows(conn, "legislature_bills", UPSERT_BILL_SQL, snapshot.bills) { b ->
      bindBill(this, b)
    }
    replaceTableRows(conn, "businesses", UPSERT_BUSINESS_SQL, snapshot.businesses) { b ->
      bindBusiness(this, b)
    }
    replaceTableRows(conn, "properties", UPSERT_PROPERTY_SQL, snapshot.properties) { p ->
      bindProperty(this, p)
    }
    replaceTableRows(conn, "financial_accounts", UPSERT_ACCOUNT_SQL, snapshot.accounts) { a ->
      bindAccount(this, a)
    }
    replaceTableRows(conn, "loans", UPSERT_LOAN_SQL, snapshot.loans) { l ->
      bindLoan(this, l)
    }
    replaceTableRows(conn, "diplomacy_relations", UPSERT_DIPLOMACY_SQL, snapshot.diplomacyRelations) { d ->
      bindDiplomacy(this, d)
    }
    replaceTableRows(conn, "buyout_offers", UPSERT_BUYOUT_OFFER_SQL, snapshot.pendingBuyoutOffers) { o ->
      bindBuyoutOffer(this, o)
    }
    Stage4PoliticalEconomyPersistence.syncStage4Tables(conn, snapshot)
    Stage6ExpansionPersistence.syncStage6Tables(conn, snapshot)
  }

  fun readFullSnapshot(
    conn: SQLiteConnection,
    countryRepository: CountryRepository,
    eventPageSize: Int,
  ): GameSnapshot {
    val world = conn.queryFirstOrNull(SELECT_WORLD_STATE_SQL) { stmt ->
      WorldState(
        saveSlotId = stmt.getText(0),
        saveVersion = stmt.getInt(1),
        seed = stmt.getLong(2),
        rngState = RngState(state0 = stmt.getLong(3), state1 = stmt.getLong(4)),
        currentDate = SimDate(year = stmt.getInt(5), month = stmt.getInt(6), day = stmt.getInt(7)),
        difficulty = stmt.getEnum(8, Difficulty.REALISTIC),
        scenario = stmt.getEnum(9, StartingScenario.CLASSIC),
        playerCharacterId = stmt.getLong(10),
        activeCountryId = stmt.getText(11),
        inflationIndex = stmt.getDouble(12),
        globalGdpGrowthPct = stmt.getDouble(13),
        nextSequenceNo = stmt.getLong(14),
      )
    } ?: error("Missing world_state row in save slot")

    val countryConfig = countryRepository.findCountry(world.activeCountryId)
    val allCountriesState = conn.queryList(SELECT_COUNTRIES_SQL) { stmt ->
      CountryRuntimeState(
        countryId = stmt.getText(0),
        gdpGrowthPct = stmt.getDouble(1),
        inflationPct = stmt.getDouble(2),
        unemploymentPct = stmt.getDouble(3),
        rulingPartyId = stmt.getNullableText(4),
        governmentApproval = stmt.getInt(5),
        nextElectionYear = stmt.getInt(6),
        diplomacyScore = stmt.getInt(7),
        macroCycle = stmt.getEnum(8, MacroCycle.STEADY),
        populationMillions = stmt.getDouble(9),
        healthcareIndex = stmt.getInt(10),
        educationIndex = stmt.getInt(11),
      )
    }
    val countryState = allCountriesState.firstOrNull { it.countryId == world.activeCountryId }
      ?: defaultCountryRuntimeState(countryConfig, world.currentDate.year)

    val player = conn.queryFirstOrNull(
      sql = SELECT_CHARACTER_BY_ID_SQL,
      bind = { bindLong(1, world.playerCharacterId) },
      mapRow = ::readCharacter,
    ) ?: conn.queryFirstOrNull(
      sql = SELECT_PLAYER_CHARACTER_SQL,
      mapRow = ::readCharacter,
    ) ?: error("Missing player character row in save slot")

    val politicalProfile = conn.queryFirstOrNull(
      sql = SELECT_POLITICAL_PROFILE_SQL,
      bind = { bindLong(1, player.id) },
      mapRow = ::readPoliticalProfile,
    ) ?: conn.queryFirstOrNull(
      sql = SELECT_ANY_POLITICAL_PROFILE_SQL,
      mapRow = ::readPoliticalProfile,
    ) ?: PoliticalProfile(characterId = player.id)

    val relationships = conn.queryList(SELECT_RELATIONSHIPS_SQL, mapRow = ::readRelationship)
    val educationHistory = conn.queryList(SELECT_EDUCATION_SQL, mapRow = ::readEducation)
    val careerHistory = conn.queryList(SELECT_CAREER_SQL, mapRow = ::readCareer)
    val parties = conn.queryList(SELECT_PARTIES_SQL, mapRow = ::readParty)
    val elections = conn.queryList(SELECT_ELECTIONS_SQL, mapRow = ::readElection)
    val electionCandidates = conn.queryList(SELECT_CANDIDATES_SQL, mapRow = ::readCandidate)
    val officeHolders = conn.queryList(SELECT_OFFICES_SQL, mapRow = ::readOffice)
    val bills = conn.queryList(SELECT_BILLS_SQL, mapRow = ::readBill)
    val businesses = conn.queryList(SELECT_BUSINESSES_SQL, mapRow = ::readBusiness)
    val properties = conn.queryList(SELECT_PROPERTIES_SQL, mapRow = ::readProperty)
    val accounts = conn.queryList(SELECT_ACCOUNTS_SQL, mapRow = ::readAccount)
    val loans = conn.queryList(SELECT_LOANS_SQL, mapRow = ::readLoan)
    val achievements = conn.queryList(SELECT_ACHIEVEMENTS_SQL, mapRow = ::readAchievement)
    val examRecords = conn.queryList(SELECT_EXAM_RECORDS_SQL, mapRow = ::readExamRecord)
    val npcDetails = conn.queryList(SELECT_NPC_DETAILS_SQL, mapRow = ::readNpcDetail)
    val diplomacyRelations = conn.queryList(SELECT_DIPLOMACY_SQL, mapRow = ::readDiplomacy)
    val pendingBuyoutOffers = conn.queryList(SELECT_BUYOUT_OFFERS_SQL, mapRow = ::readBuyoutOffer)

    val totalEventCount = conn.queryInt("SELECT COUNT(*) FROM life_events")
    val cappedEventLimit = eventPageSize.coerceAtLeast(0)
    val recentEvents = conn.queryList(
      sql = "$SELECT_LIFE_EVENTS_BASE_SQL ORDER BY sequence_no DESC LIMIT ?",
      bind = { bindInt(1, cappedEventLimit) },
      mapRow = ::readLifeEvent,
    )
    val recentNews = conn.queryList(
      sql = "$SELECT_NEWS_BASE_SQL ORDER BY year DESC, id DESC LIMIT ?",
      bind = { bindInt(1, RECENT_NEWS_LIMIT) },
      mapRow = ::readNewsItem,
    )
    val socialPosts = conn.queryList(SELECT_SOCIAL_POSTS_SQL, mapRow = ::readSocialPost)
    val triggeredEventIds = conn.queryList("SELECT event_id FROM triggered_events") { stmt ->
      stmt.getText(0)
    }.toSet()

    val pendingEventRaw = readMetaValue(conn, LifeverseSchema.META_KEY_PENDING_EVENT)
    val pendingEvent = pendingEventRaw?.let { raw ->
      json.decodeFromString(PendingEventPrompt.serializer(), raw)
    }
    val activeCampaignRaw = readMetaValue(conn, LifeverseSchema.META_KEY_ACTIVE_CAMPAIGN)
    val activeCampaign = activeCampaignRaw?.let { raw ->
      json.decodeFromString(PoliticalCampaignState.serializer(), raw)
    }
    val lastAgeUpDurationMs = readMetaValue(conn, LifeverseSchema.META_KEY_LAST_AGE_UP_MS)
      ?.toLongOrNull() ?: 0L
    val stage4 = Stage4PoliticalEconomyPersistence.readStage4Data(conn)
    val stage6 = Stage6ExpansionPersistence.readStage6Data(conn)

    return GameSnapshot(
      world = world,
      player = player,
      politicalProfile = politicalProfile,
      countryState = countryState,
      countryConfig = countryConfig,
      allCountriesState = allCountriesState,
      relationships = relationships,
      educationHistory = educationHistory,
      careerHistory = careerHistory,
      parties = parties,
      elections = elections,
      electionCandidates = electionCandidates,
      officeHolders = officeHolders,
      bills = bills,
      businesses = businesses,
      properties = properties,
      accounts = accounts,
      loans = loans,
      achievements = achievements,
      recentEvents = recentEvents,
      totalEventCount = totalEventCount,
      recentNews = recentNews,
      socialPosts = socialPosts,
      pendingEvent = pendingEvent,
      triggeredEventIds = triggeredEventIds,
      lastAgeUpDurationMs = lastAgeUpDurationMs,
      examRecords = examRecords,
      npcDetails = npcDetails,
      diplomacyRelations = diplomacyRelations,
      pendingBuyoutOffers = pendingBuyoutOffers,
      activeCampaign = activeCampaign,
      governanceRules = stage4.governanceRules,
      salaryStructures = stage4.salaryStructures,
      publicCompensationRecords = stage4.publicCompensationRecords,
      payCommissionProposals = stage4.payCommissionProposals,
      pensionPolicies = stage4.pensionPolicies,
      minimumWagePolicies = stage4.minimumWagePolicies,
      governmentBudgets = stage4.governmentBudgets,
      budgetAllocations = stage4.budgetAllocations,
      governmentRevenues = stage4.governmentRevenues,
      governmentDebt = stage4.governmentDebt,
      publicEnterprises = stage4.publicEnterprises,
      enterpriseOwnerships = stage4.enterpriseOwnerships,
      enterpriseFinancials = stage4.enterpriseFinancials,
      enterpriseEmployees = stage4.enterpriseEmployees,
      industrialPrograms = stage4.industrialPrograms,
      industrialZones = stage4.industrialZones,
      industrialSectors = stage4.industrialSectors,
      subsidyPrograms = stage4.subsidyPrograms,
      subsidyPayments = stage4.subsidyPayments,
      ppps = stage4.ppps,
      privatizationRecords = stage4.privatizationRecords,
      nationalizationRecords = stage4.nationalizationRecords,
      economicPolicyHistory = stage4.economicPolicyHistory,
      economicIndicators = stage4.economicIndicators,
      dynastyState = stage6.dynastyState,
      criminalProfile = stage6.criminalProfile,
      prisonState = stage6.prisonState,
      fameProfile = stage6.fameProfile,
      vehicles = stage6.vehicles,
      luxuryAssets = stage6.luxuryAssets,
      childhoodProfile = stage6.childhoodProfile,
      workplaceState = stage6.workplaceState,
      deferredEvents = stage6.deferredEvents,
      storyFlags = stage6.storyFlags,
    )
  }

  fun readEventsPage(conn: SQLiteConnection, page: Int, pageSize: Int): EventPage {
    val totalCount = conn.queryInt("SELECT COUNT(*) FROM life_events")
    val offset = page.toLong() * pageSize.toLong()
    val items = conn.queryList(
      sql = "$SELECT_LIFE_EVENTS_BASE_SQL ORDER BY sequence_no DESC LIMIT ? OFFSET ?",
      bind = {
        bindInt(1, pageSize)
        bindLong(2, offset)
      },
      mapRow = ::readLifeEvent,
    )
    val hasMore = (offset + items.size) < totalCount.toLong()
    return EventPage(
      items = items,
      page = page,
      pageSize = pageSize,
      totalCount = totalCount,
      hasMore = hasMore,
    )
  }

  fun readNewsPage(conn: SQLiteConnection, page: Int, pageSize: Int): List<NewsItem> {
    val offset = page.toLong() * pageSize.toLong()
    return conn.queryList(
      sql = "$SELECT_NEWS_BASE_SQL ORDER BY year DESC, id DESC LIMIT ? OFFSET ?",
      bind = {
        bindInt(1, pageSize)
        bindLong(2, offset)
      },
      mapRow = ::readNewsItem,
    )
  }

  fun readTotalEventCount(conn: SQLiteConnection): Int =
    conn.queryInt("SELECT COUNT(*) FROM life_events")

  fun readMetaValue(conn: SQLiteConnection, key: String): String? =
    conn.queryFirstOrNull(
      sql = "SELECT value FROM meta_info WHERE key = ? LIMIT 1",
      bind = { bindText(1, key) },
    ) { stmt -> stmt.getText(0) }

  private fun hasRegionsForCountry(conn: SQLiteConnection, countryId: String): Boolean =
    conn.prepare("SELECT 1 FROM regions WHERE country_id = ? LIMIT 1").use { stmt ->
      stmt.bindText(1, countryId)
      stmt.step()
    }

  private fun upsertWorldState(conn: SQLiteConnection, world: WorldState) {
    conn.executeSingle(UPSERT_WORLD_STATE_SQL) {
      bindInt(1, 1)
      bindText(2, world.saveSlotId)
      bindInt(3, world.saveVersion)
      bindLong(4, world.seed)
      bindLong(5, world.rngState.state0)
      bindLong(6, world.rngState.state1)
      bindInt(7, world.currentDate.year)
      bindInt(8, world.currentDate.month)
      bindInt(9, world.currentDate.day)
      bindText(10, world.difficulty.name)
      bindText(11, world.scenario.name)
      bindLong(12, world.playerCharacterId)
      bindText(13, world.activeCountryId)
      bindDouble(14, world.inflationIndex)
      bindDouble(15, world.globalGdpGrowthPct)
      bindLong(16, world.nextSequenceNo)
    }
  }

  private fun upsertCountriesAndGeography(
    conn: SQLiteConnection,
    snapshot: GameSnapshot,
    forceGeography: Boolean,
  ) {
    val mergedCountries = linkedMapOf<String, CountryRuntimeState>()
    snapshot.allCountriesState.forEach { state ->
      mergedCountries[state.countryId] = state
    }
    mergedCountries[snapshot.countryState.countryId] = snapshot.countryState

    val cfg = snapshot.countryConfig
    val activeId = snapshot.world.activeCountryId

    conn.executeBatch(UPSERT_COUNTRY_SQL, mergedCountries.values) { state ->
      val isCfgCountry = state.countryId == cfg.id
      bindText(1, state.countryId)
      bindText(2, if (isCfgCountry) cfg.name else "")
      bindText(3, if (isCfgCountry) cfg.flagEmoji else "")
      bindText(4, if (isCfgCountry) cfg.systemName else "")
      bindText(5, if (isCfgCountry) cfg.legislatureName else "")
      bindText(6, if (isCfgCountry) cfg.currency.code else "")
      bindText(7, if (isCfgCountry) cfg.currency.symbol else "")
      bindInt(8, if (isCfgCountry) cfg.configVersion else 1)
      bindDouble(9, state.gdpGrowthPct)
      bindDouble(10, state.inflationPct)
      bindDouble(11, state.unemploymentPct)
      bindNullableText(12, state.rulingPartyId)
      bindInt(13, state.governmentApproval)
      bindInt(14, state.nextElectionYear)
      bindInt(15, state.diplomacyScore)
      bindBooleanInt(16, state.countryId == activeId)
      bindText(17, state.macroCycle.name)
      bindDouble(18, state.populationMillions)
      bindInt(19, state.healthcareIndex)
      bindInt(20, state.educationIndex)
    }

    if (forceGeography) {
      if (!mergedCountries.containsKey(cfg.id)) {
        val defaultState = defaultCountryRuntimeState(cfg, snapshot.world.currentDate.year)
        conn.executeSingle(UPSERT_COUNTRY_SQL) {
          bindText(1, cfg.id)
          bindText(2, cfg.name)
          bindText(3, cfg.flagEmoji)
          bindText(4, cfg.systemName)
          bindText(5, cfg.legislatureName)
          bindText(6, cfg.currency.code)
          bindText(7, cfg.currency.symbol)
          bindInt(8, cfg.configVersion)
          bindDouble(9, defaultState.gdpGrowthPct)
          bindDouble(10, defaultState.inflationPct)
          bindDouble(11, defaultState.unemploymentPct)
          bindNullableText(12, defaultState.rulingPartyId)
          bindInt(13, defaultState.governmentApproval)
          bindInt(14, defaultState.nextElectionYear)
          bindInt(15, defaultState.diplomacyScore)
          bindBooleanInt(16, cfg.id == activeId)
          bindText(17, defaultState.macroCycle.name)
          bindDouble(18, defaultState.populationMillions)
          bindInt(19, defaultState.healthcareIndex)
          bindInt(20, defaultState.educationIndex)
        }
      }
      conn.executeBatch(UPSERT_REGION_SQL, cfg.regions) { region ->
        bindText(1, region.id)
        bindText(2, cfg.id)
        bindText(3, region.name)
        bindText(4, region.divisionType)
        bindDouble(5, region.populationMillions)
        bindDouble(6, region.prosperityIndex)
      }
      val allCities = cfg.regions.flatMap { region -> region.cities }
      conn.executeBatch(UPSERT_CITY_SQL, allCities) { city ->
        bindText(1, city.id)
        bindText(2, city.regionId)
        bindText(3, cfg.id)
        bindText(4, city.name)
        bindDouble(5, city.costOfLivingIndex)
        bindDouble(6, city.jobMarketIndex)
        bindDouble(7, city.crimeIndex)
      }
    }
  }

  private fun upsertCharacter(conn: SQLiteConnection, c: Character) {
    conn.executeSingle(UPSERT_CHARACTER_SQL) {
      bindLong(1, c.id)
      bindBooleanInt(2, c.isPlayer)
      bindText(3, c.fullName)
      bindText(4, c.gender.name)
      bindInt(5, c.birthDate.year)
      bindInt(6, c.birthDate.month)
      bindInt(7, c.birthDate.day)
      bindNullableInt(8, c.deathYear)
      bindBooleanInt(9, c.isAlive)
      bindText(10, c.countryId)
      bindText(11, c.cityId)
      bindText(12, c.backgroundTier.name)
      bindText(13, c.familyBackgroundLabel)
      bindInt(14, c.traits.ambition)
      bindInt(15, c.traits.intelligence)
      bindInt(16, c.traits.creativity)
      bindInt(17, c.traits.discipline)
      bindInt(18, c.traits.charisma)
      bindInt(19, c.traits.empathy)
      bindInt(20, c.traits.sociability)
      bindInt(21, c.traits.riskTolerance)
      bindInt(22, c.traits.patience)
      bindInt(23, c.health)
      bindInt(24, c.happiness)
      bindInt(25, c.looks)
      bindInt(26, c.reputation)
      bindInt(27, c.karma)
      bindInt(28, c.stress)
      bindLong(29, c.cash)
      bindLong(30, c.savings)
      bindLong(31, c.debt)
      bindLong(32, c.retirementSavings)
      bindLong(33, c.monthlyIncome)
      bindLong(34, c.monthlyExpenses)
      bindText(35, c.maritalStatus.name)
      bindText(36, c.educationStage.name)
      bindText(37, c.educationDescription)
      bindNullableText(38, c.occupationId)
      bindText(39, c.occupationTitle)
      bindText(40, c.employerName)
      bindInt(41, c.careerLevel)
      bindInt(42, c.jobPerformance)
      bindInt(43, c.workExperienceYears)
    }
  }

  private fun upsertNpcCharacters(conn: SQLiteConnection, snapshot: GameSnapshot) {
    val npcs = snapshot.npcDetails.filter { it.characterId != snapshot.player.id }
    if (npcs.isEmpty()) return
    conn.executeBatch(UPSERT_NPC_CHARACTER_SQL, npcs) { npc ->
      bindLong(1, npc.characterId)
      bindText(2, npc.fullName)
      bindText(3, npc.gender.name)
      bindInt(4, npc.birthYear)
      bindNullableInt(5, null)
      bindBooleanInt(6, npc.isAlive)
      bindText(7, npc.countryId)
      bindText(8, npc.cityId)
      bindLong(9, npc.netWorth)
      bindLong(10, npc.annualIncome / 12L)
      bindText(11, npc.maritalStatus.name)
      bindText(12, npc.occupationTitle)
    }
  }

  private fun upsertPoliticalProfile(
    conn: SQLiteConnection,
    p: PoliticalProfile,
    fallbackPlayerId: Long,
  ) {
    val effectiveCharId = if (p.characterId > 0L) p.characterId else fallbackPlayerId
    conn.executeSingle(UPSERT_POLITICAL_PROFILE_SQL) {
      bindLong(1, effectiveCharId)
      bindInt(2, p.politicalInfluence)
      bindInt(3, p.publicTrust)
      bindInt(4, p.politicalReputation)
      bindNullableText(5, p.partyId)
      bindInt(6, p.partyLoyalty)
      bindInt(7, p.publicApproval)
      bindInt(8, p.politicalConnections)
      bindInt(9, p.politicalExperience)
      bindInt(10, p.campaignExperience)
      bindNullableText(11, p.currentOfficeId)
      bindNullableText(12, p.currentOfficeTitle)
      bindNullableInt(13, p.officeStartYear)
      bindNullableInt(14, p.officeTermEndYear)
      bindBooleanInt(15, p.isPartyLeader)
      bindInt(16, p.ideologyEconomic)
      bindInt(17, p.ideologySocial)
    }
  }

  private fun writeMetaInfo(
    conn: SQLiteConnection,
    snapshot: GameSnapshot,
    slotName: String?,
    updatedAtEpochMs: Long,
  ) {
    val entries = linkedMapOf(
      LifeverseSchema.META_KEY_SCHEMA_VERSION to SLOT_SCHEMA_VERSION.toString(),
      LifeverseSchema.META_KEY_SLOT_ID to snapshot.world.saveSlotId,
      LifeverseSchema.META_KEY_ACTIVE_COUNTRY_ID to snapshot.world.activeCountryId,
      LifeverseSchema.META_KEY_LAST_AGE_UP_MS to snapshot.lastAgeUpDurationMs.toString(),
      LifeverseSchema.META_KEY_UPDATED_AT_MS to updatedAtEpochMs.toString(),
    )
    if (!slotName.isNullOrBlank()) {
      entries[LifeverseSchema.META_KEY_SLOT_NAME] = slotName
    }
    conn.executeBatch(UPSERT_META_SQL, entries.entries) { entry ->
      bindText(1, entry.key)
      bindText(2, entry.value)
    }
    val pending = snapshot.pendingEvent
    if (pending == null) {
      conn.executeSingle("DELETE FROM meta_info WHERE key = ?") {
        bindText(1, LifeverseSchema.META_KEY_PENDING_EVENT)
      }
    } else {
      val serialized = json.encodeToString(PendingEventPrompt.serializer(), pending)
      conn.executeSingle(UPSERT_META_SQL) {
        bindText(1, LifeverseSchema.META_KEY_PENDING_EVENT)
        bindText(2, serialized)
      }
    }
    val activeCampaign = snapshot.activeCampaign
    if (activeCampaign == null) {
      conn.executeSingle("DELETE FROM meta_info WHERE key = ?") {
        bindText(1, LifeverseSchema.META_KEY_ACTIVE_CAMPAIGN)
      }
    } else {
      val serializedCampaign = json.encodeToString(PoliticalCampaignState.serializer(), activeCampaign)
      conn.executeSingle(UPSERT_META_SQL) {
        bindText(1, LifeverseSchema.META_KEY_ACTIVE_CAMPAIGN)
        bindText(2, serializedCampaign)
      }
    }
  }

  private inline fun <T> replaceTableRows(
    conn: SQLiteConnection,
    tableName: String,
    upsertSql: String,
    items: List<T>,
    crossinline bindItem: SQLiteStatement.(T) -> Unit,
  ) {
    conn.execSQL("DELETE FROM $tableName")
    conn.executeBatch(upsertSql, items) { item ->
      bindItem(item)
    }
  }

  private fun defaultCountryRuntimeState(config: CountryConfig, currentYear: Int): CountryRuntimeState =
    CountryRuntimeState(
      countryId = config.id,
      gdpGrowthPct = config.baseGdpGrowthPct,
      inflationPct = config.baseInflationPct,
      unemploymentPct = config.baseUnemploymentPct,
      rulingPartyId = config.defaultParties.firstOrNull { it.isRuling }?.id,
      governmentApproval = 50,
      nextElectionYear = currentYear + config.electionCycleYears,
      diplomacyScore = 50,
    )

  private fun bindRelationship(stmt: SQLiteStatement, r: RelationshipRecord) {
    stmt.bindLong(1, r.id)
    stmt.bindLong(2, r.sourceCharId)
    stmt.bindLong(3, r.targetCharId)
    stmt.bindText(4, r.targetName)
    stmt.bindInt(5, r.targetAge)
    stmt.bindText(6, r.targetOccupation)
    stmt.bindText(7, r.relationType.name)
    stmt.bindInt(8, r.closeness)
    stmt.bindInt(9, r.trust)
    stmt.bindInt(10, r.romance)
    stmt.bindInt(11, r.drama)
    stmt.bindInt(12, r.startedYear)
    stmt.bindBooleanInt(13, r.isActive)
    stmt.bindBooleanInt(14, r.targetAlive)
  }

  private fun bindEducation(stmt: SQLiteStatement, e: EducationRecord) {
    stmt.bindLong(1, e.id)
    stmt.bindLong(2, e.characterId)
    stmt.bindText(3, e.stage.name)
    stmt.bindText(4, e.institutionName)
    stmt.bindText(5, e.fieldOfStudy)
    stmt.bindInt(6, e.startYear)
    stmt.bindNullableInt(7, e.endYear)
    stmt.bindDouble(8, e.gpa)
    stmt.bindInt(9, e.scholarshipPct)
    stmt.bindBooleanInt(10, e.completed)
  }

  private fun bindCareer(stmt: SQLiteStatement, c: CareerRecord) {
    stmt.bindLong(1, c.id)
    stmt.bindLong(2, c.characterId)
    stmt.bindText(3, c.professionId)
    stmt.bindText(4, c.title)
    stmt.bindText(5, c.employerName)
    stmt.bindText(6, c.sector)
    stmt.bindInt(7, c.startYear)
    stmt.bindNullableInt(8, c.endYear)
    stmt.bindLong(9, c.annualSalary)
    stmt.bindBooleanInt(10, c.isFreelance)
    stmt.bindBooleanInt(11, c.isCurrent)
  }

  private fun bindParty(stmt: SQLiteStatement, p: PoliticalParty) {
    stmt.bindText(1, p.id)
    stmt.bindText(2, p.countryId)
    stmt.bindText(3, p.name)
    stmt.bindText(4, p.shortCode)
    stmt.bindInt(5, p.foundedYear)
    stmt.bindInt(6, p.ideologyEconomic)
    stmt.bindInt(7, p.ideologySocial)
    stmt.bindNullableLong(8, p.leaderCharId)
    stmt.bindText(9, p.leaderName)
    stmt.bindDouble(10, p.popularityPct)
    stmt.bindLong(11, p.treasury)
    stmt.bindInt(12, p.seatsNational)
    stmt.bindInt(13, p.seatsRegional)
    stmt.bindBooleanInt(14, p.isRuling)
    stmt.bindNullableText(15, p.coalitionId)
    stmt.bindText(16, p.factionsSummary)
  }

  private fun bindElection(stmt: SQLiteStatement, e: ElectionRecord) {
    stmt.bindLong(1, e.id)
    stmt.bindText(2, e.countryId)
    stmt.bindNullableText(3, e.regionId)
    stmt.bindText(4, e.officeTypeId)
    stmt.bindInt(5, e.electionYear)
    stmt.bindText(6, e.status)
    stmt.bindDouble(7, e.turnoutPct)
    stmt.bindNullableLong(8, e.winnerCharId)
    stmt.bindNullableText(9, e.winningPartyId)
    stmt.bindNullableText(10, e.coalitionFormed)
  }

  private fun bindCandidate(stmt: SQLiteStatement, c: ElectionCandidate) {
    stmt.bindLong(1, c.id)
    stmt.bindLong(2, c.electionId)
    stmt.bindLong(3, c.characterId)
    stmt.bindText(4, c.candidateName)
    stmt.bindNullableText(5, c.partyId)
    stmt.bindLong(6, c.campaignBudget)
    stmt.bindDouble(7, c.pollSharePct)
    stmt.bindInt(8, c.debateScore)
    stmt.bindInt(9, c.mediaCoverage)
    stmt.bindLong(10, c.votesReceived)
    stmt.bindBooleanInt(11, c.isWinner)
  }

  private fun bindOffice(stmt: SQLiteStatement, o: GovernmentOfficeHolder) {
    stmt.bindLong(1, o.id)
    stmt.bindText(2, o.countryId)
    stmt.bindNullableText(3, o.regionId)
    stmt.bindText(4, o.officeTypeId)
    stmt.bindText(5, o.officeTitle)
    stmt.bindLong(6, o.holderCharId)
    stmt.bindText(7, o.holderName)
    stmt.bindNullableText(8, o.partyId)
    stmt.bindInt(9, o.termStartYear)
    stmt.bindInt(10, o.termEndYear)
    stmt.bindInt(11, o.approvalRating)
    stmt.bindBooleanInt(12, o.isAppointed)
  }

  private fun bindBill(stmt: SQLiteStatement, b: LegislatureBill) {
    stmt.bindLong(1, b.id)
    stmt.bindText(2, b.countryId)
    stmt.bindText(3, b.title)
    stmt.bindText(4, b.category)
    stmt.bindLong(5, b.sponsorCharId)
    stmt.bindNullableText(6, b.sponsoringPartyId)
    stmt.bindInt(7, b.proposedYear)
    stmt.bindText(8, b.status)
    stmt.bindInt(9, b.votesFor)
    stmt.bindInt(10, b.votesAgainst)
    stmt.bindLong(11, b.fiscalImpact)
    stmt.bindInt(12, b.approvalImpact)
    stmt.bindText(13, b.summary)
  }

  private fun bindBusiness(stmt: SQLiteStatement, b: BusinessRecord) {
    stmt.bindLong(1, b.id)
    stmt.bindLong(2, b.ownerCharId)
    stmt.bindText(3, b.name)
    stmt.bindText(4, b.sector.name)
    stmt.bindText(5, b.countryId)
    stmt.bindText(6, b.cityId)
    stmt.bindInt(7, b.foundedYear)
    stmt.bindDouble(8, b.ownershipPct)
    stmt.bindLong(9, b.totalShares)
    stmt.bindLong(10, b.valuation)
    stmt.bindLong(11, b.cashReserve)
    stmt.bindLong(12, b.quarterlyRevenue)
    stmt.bindLong(13, b.quarterlyExpenses)
    stmt.bindLong(14, b.quarterlyProfit)
    stmt.bindLong(15, b.debt)
    stmt.bindInt(16, b.employeesCount)
    stmt.bindInt(17, b.branchesCount)
    stmt.bindInt(18, b.reputation)
    stmt.bindText(19, b.status)
    stmt.bindLong(20, b.wagePerEmployeeAnnual)
    stmt.bindBooleanInt(21, b.isPubliclyOwned)
    stmt.bindDouble(22, b.publicOwnershipPct)
    stmt.bindLong(23, b.subsidyReceivedTotal)
  }

  private fun bindProperty(stmt: SQLiteStatement, p: PropertyRecord) {
    stmt.bindLong(1, p.id)
    stmt.bindLong(2, p.ownerCharId)
    stmt.bindText(3, p.countryId)
    stmt.bindText(4, p.cityId)
    stmt.bindText(5, p.propertyType)
    stmt.bindText(6, p.title)
    stmt.bindLong(7, p.purchasePrice)
    stmt.bindLong(8, p.currentValue)
    stmt.bindLong(9, p.mortgageRemaining)
    stmt.bindLong(10, p.monthlyPayment)
    stmt.bindLong(11, p.monthlyRentIncome)
    stmt.bindInt(12, p.conditionPct)
    stmt.bindInt(13, p.purchasedYear)
    stmt.bindText(14, p.interiorStyle.name)
    stmt.bindBooleanInt(15, p.isPrimaryResidence)
    stmt.bindInt(16, p.lifestylePrestige)
  }

  private fun bindAccount(stmt: SQLiteStatement, a: FinancialAccount) {
    stmt.bindLong(1, a.id)
    stmt.bindLong(2, a.characterId)
    stmt.bindText(3, a.accountType)
    stmt.bindText(4, a.institutionName)
    stmt.bindLong(5, a.balance)
    stmt.bindDouble(6, a.interestRatePct)
    stmt.bindLong(7, a.monthlyContribution)
    stmt.bindInt(8, a.openedYear)
  }

  private fun bindLoan(stmt: SQLiteStatement, l: LoanRecord) {
    stmt.bindLong(1, l.id)
    stmt.bindLong(2, l.characterId)
    stmt.bindText(3, l.loanType)
    stmt.bindLong(4, l.principal)
    stmt.bindLong(5, l.remainingBalance)
    stmt.bindDouble(6, l.annualInterestRatePct)
    stmt.bindLong(7, l.monthlyPayment)
    stmt.bindInt(8, l.remainingMonths)
    stmt.bindInt(9, l.originatedYear)
  }

  private fun bindLifeEvent(stmt: SQLiteStatement, ev: LifeEventRecord) {
    stmt.bindLong(1, ev.id)
    stmt.bindLong(2, ev.sequenceNo)
    stmt.bindInt(3, ev.year)
    stmt.bindInt(4, ev.month)
    stmt.bindInt(5, ev.day)
    stmt.bindText(6, ev.category.name)
    stmt.bindText(7, ev.title)
    stmt.bindText(8, ev.description)
    stmt.bindNullableText(9, ev.choiceMade)
    stmt.bindText(10, ev.deltaSummary)
    stmt.bindBooleanInt(11, ev.isMajor)
    stmt.bindBooleanInt(12, ev.isPolitical)
    stmt.bindBooleanInt(13, ev.isNews)
  }

  private fun bindNewsItem(stmt: SQLiteStatement, n: NewsItem) {
    stmt.bindLong(1, n.id)
    stmt.bindInt(2, n.year)
    stmt.bindInt(3, n.month)
    stmt.bindText(4, n.countryId)
    stmt.bindText(5, n.category)
    stmt.bindText(6, n.headline)
    stmt.bindText(7, n.summary)
    stmt.bindText(8, n.impactTag)
  }

  private fun bindSocialPost(stmt: SQLiteStatement, s: SocialPost) {
    stmt.bindLong(1, s.id)
    stmt.bindLong(2, s.authorCharId)
    stmt.bindText(3, s.authorName)
    stmt.bindText(4, s.handle)
    stmt.bindInt(5, s.year)
    stmt.bindInt(6, s.month)
    stmt.bindText(7, s.content)
    stmt.bindInt(8, s.likes)
    stmt.bindInt(9, s.reposts)
    stmt.bindBooleanInt(10, s.isPlayerPost)
  }

  private fun bindAchievement(stmt: SQLiteStatement, a: AchievementRecord) {
    stmt.bindText(1, a.code)
    stmt.bindText(2, a.title)
    stmt.bindText(3, a.description)
    stmt.bindText(4, a.category)
    stmt.bindNullableInt(5, a.unlockedYear)
    stmt.bindBooleanInt(6, a.isUnlocked)
  }

  private fun bindExamRecord(stmt: SQLiteStatement, e: ExamRecord) {
    stmt.bindLong(1, e.id)
    stmt.bindLong(2, e.characterId)
    stmt.bindText(3, e.examId)
    stmt.bindText(4, e.examCode)
    stmt.bindText(5, e.examName)
    stmt.bindText(6, e.targetCountryId)
    stmt.bindInt(7, e.prepLevel)
    stmt.bindInt(8, e.attempts)
    stmt.bindInt(9, e.bestScore)
    stmt.bindBooleanInt(10, e.passed)
    stmt.bindNullableInt(11, e.passedYear)
  }

  private fun bindNpcDetail(stmt: SQLiteStatement, n: NpcDetail) {
    stmt.bindLong(1, n.characterId)
    stmt.bindText(2, n.fullName)
    stmt.bindText(3, n.gender.name)
    stmt.bindInt(4, n.birthYear)
    stmt.bindInt(5, n.age)
    stmt.bindBooleanInt(6, n.isAlive)
    stmt.bindText(7, n.countryId)
    stmt.bindText(8, n.cityId)
    stmt.bindText(9, n.occupationTitle)
    stmt.bindLong(10, n.annualIncome)
    stmt.bindLong(11, n.netWorth)
    stmt.bindText(12, n.maritalStatus.name)
    stmt.bindText(13, n.lifeGoal)
    stmt.bindText(14, n.personalitySummary)
    stmt.bindText(15, n.lastLifeUpdate)
    stmt.bindText(16, n.temperament)
    stmt.bindInt(17, n.ambitionScore)
    stmt.bindText(18, n.memoriesSummary)
    stmt.bindBooleanInt(19, n.schoolOrigin)
  }

  private fun bindDiplomacy(stmt: SQLiteStatement, d: DiplomacyRelation) {
    stmt.bindText(1, d.countryAId)
    stmt.bindText(2, d.countryBId)
    stmt.bindInt(3, d.tradeOpennessScore)
    stmt.bindInt(4, d.visaEaseScore)
    stmt.bindInt(5, d.diplomaticStanding)
    stmt.bindText(6, d.summary)
  }

  private fun bindBuyoutOffer(stmt: SQLiteStatement, o: BuyoutOffer) {
    stmt.bindLong(1, o.businessId)
    stmt.bindText(2, o.businessName)
    stmt.bindText(3, o.buyerName)
    stmt.bindLong(4, o.offerAmount)
    stmt.bindInt(5, o.expiresYear)
  }

  private fun readCharacter(stmt: SQLiteStatement): Character = Character(
    id = stmt.getLong(0),
    isPlayer = stmt.getBooleanInt(1),
    fullName = stmt.getText(2),
    gender = stmt.getEnum(3, Gender.NON_BINARY),
    birthDate = SimDate(year = stmt.getInt(4), month = stmt.getInt(5), day = stmt.getInt(6)),
    deathYear = stmt.getNullableInt(7),
    isAlive = stmt.getBooleanInt(8),
    countryId = stmt.getText(9),
    cityId = stmt.getText(10),
    backgroundTier = stmt.getEnum(11, BackgroundTier.MIDDLE_CLASS),
    familyBackgroundLabel = stmt.getText(12),
    traits = PersonalityTraits(
      ambition = stmt.getInt(13),
      intelligence = stmt.getInt(14),
      creativity = stmt.getInt(15),
      discipline = stmt.getInt(16),
      charisma = stmt.getInt(17),
      empathy = stmt.getInt(18),
      sociability = stmt.getInt(19),
      riskTolerance = stmt.getInt(20),
      patience = stmt.getInt(21),
    ),
    health = stmt.getInt(22),
    happiness = stmt.getInt(23),
    looks = stmt.getInt(24),
    reputation = stmt.getInt(25),
    karma = stmt.getInt(26),
    stress = stmt.getInt(27),
    cash = stmt.getLong(28),
    savings = stmt.getLong(29),
    debt = stmt.getLong(30),
    retirementSavings = stmt.getLong(31),
    monthlyIncome = stmt.getLong(32),
    monthlyExpenses = stmt.getLong(33),
    maritalStatus = stmt.getEnum(34, MaritalStatus.SINGLE),
    educationStage = stmt.getEnum(35, EducationStage.NONE),
    educationDescription = stmt.getText(36),
    occupationId = stmt.getNullableText(37),
    occupationTitle = stmt.getText(38),
    employerName = stmt.getText(39),
    careerLevel = stmt.getInt(40),
    jobPerformance = stmt.getInt(41),
    workExperienceYears = stmt.getInt(42),
  )

  private fun readPoliticalProfile(stmt: SQLiteStatement): PoliticalProfile = PoliticalProfile(
    characterId = stmt.getLong(0),
    politicalInfluence = stmt.getInt(1),
    publicTrust = stmt.getInt(2),
    politicalReputation = stmt.getInt(3),
    partyId = stmt.getNullableText(4),
    partyLoyalty = stmt.getInt(5),
    publicApproval = stmt.getInt(6),
    politicalConnections = stmt.getInt(7),
    politicalExperience = stmt.getInt(8),
    campaignExperience = stmt.getInt(9),
    currentOfficeId = stmt.getNullableText(10),
    currentOfficeTitle = stmt.getNullableText(11),
    officeStartYear = stmt.getNullableInt(12),
    officeTermEndYear = stmt.getNullableInt(13),
    isPartyLeader = stmt.getBooleanInt(14),
    ideologyEconomic = stmt.getInt(15),
    ideologySocial = stmt.getInt(16),
  )

  private fun readRelationship(stmt: SQLiteStatement): RelationshipRecord = RelationshipRecord(
    id = stmt.getLong(0),
    sourceCharId = stmt.getLong(1),
    targetCharId = stmt.getLong(2),
    targetName = stmt.getText(3),
    targetAge = stmt.getInt(4),
    targetOccupation = stmt.getText(5),
    relationType = stmt.getEnum(6, RelationshipType.FRIEND),
    closeness = stmt.getInt(7),
    trust = stmt.getInt(8),
    romance = stmt.getInt(9),
    drama = stmt.getInt(10),
    startedYear = stmt.getInt(11),
    isActive = stmt.getBooleanInt(12),
    targetAlive = stmt.getBooleanInt(13),
  )

  private fun readEducation(stmt: SQLiteStatement): EducationRecord = EducationRecord(
    id = stmt.getLong(0),
    characterId = stmt.getLong(1),
    stage = stmt.getEnum(2, EducationStage.NONE),
    institutionName = stmt.getText(3),
    fieldOfStudy = stmt.getText(4),
    startYear = stmt.getInt(5),
    endYear = stmt.getNullableInt(6),
    gpa = stmt.getDouble(7),
    scholarshipPct = stmt.getInt(8),
    completed = stmt.getBooleanInt(9),
  )

  private fun readCareer(stmt: SQLiteStatement): CareerRecord = CareerRecord(
    id = stmt.getLong(0),
    characterId = stmt.getLong(1),
    professionId = stmt.getText(2),
    title = stmt.getText(3),
    employerName = stmt.getText(4),
    sector = stmt.getText(5),
    startYear = stmt.getInt(6),
    endYear = stmt.getNullableInt(7),
    annualSalary = stmt.getLong(8),
    isFreelance = stmt.getBooleanInt(9),
    isCurrent = stmt.getBooleanInt(10),
  )

  private fun readParty(stmt: SQLiteStatement): PoliticalParty = PoliticalParty(
    id = stmt.getText(0),
    countryId = stmt.getText(1),
    name = stmt.getText(2),
    shortCode = stmt.getText(3),
    foundedYear = stmt.getInt(4),
    ideologyEconomic = stmt.getInt(5),
    ideologySocial = stmt.getInt(6),
    leaderCharId = stmt.getNullableLong(7),
    leaderName = stmt.getText(8),
    popularityPct = stmt.getDouble(9),
    treasury = stmt.getLong(10),
    seatsNational = stmt.getInt(11),
    seatsRegional = stmt.getInt(12),
    isRuling = stmt.getBooleanInt(13),
    coalitionId = stmt.getNullableText(14),
    factionsSummary = stmt.getText(15),
  )

  private fun readElection(stmt: SQLiteStatement): ElectionRecord = ElectionRecord(
    id = stmt.getLong(0),
    countryId = stmt.getText(1),
    regionId = stmt.getNullableText(2),
    officeTypeId = stmt.getText(3),
    electionYear = stmt.getInt(4),
    status = stmt.getText(5),
    turnoutPct = stmt.getDouble(6),
    winnerCharId = stmt.getNullableLong(7),
    winningPartyId = stmt.getNullableText(8),
    coalitionFormed = stmt.getNullableText(9),
  )

  private fun readCandidate(stmt: SQLiteStatement): ElectionCandidate = ElectionCandidate(
    id = stmt.getLong(0),
    electionId = stmt.getLong(1),
    characterId = stmt.getLong(2),
    candidateName = stmt.getText(3),
    partyId = stmt.getNullableText(4),
    campaignBudget = stmt.getLong(5),
    pollSharePct = stmt.getDouble(6),
    debateScore = stmt.getInt(7),
    mediaCoverage = stmt.getInt(8),
    votesReceived = stmt.getLong(9),
    isWinner = stmt.getBooleanInt(10),
  )

  private fun readOffice(stmt: SQLiteStatement): GovernmentOfficeHolder = GovernmentOfficeHolder(
    id = stmt.getLong(0),
    countryId = stmt.getText(1),
    regionId = stmt.getNullableText(2),
    officeTypeId = stmt.getText(3),
    officeTitle = stmt.getText(4),
    holderCharId = stmt.getLong(5),
    holderName = stmt.getText(6),
    partyId = stmt.getNullableText(7),
    termStartYear = stmt.getInt(8),
    termEndYear = stmt.getInt(9),
    approvalRating = stmt.getInt(10),
    isAppointed = stmt.getBooleanInt(11),
  )

  private fun readBill(stmt: SQLiteStatement): LegislatureBill = LegislatureBill(
    id = stmt.getLong(0),
    countryId = stmt.getText(1),
    title = stmt.getText(2),
    category = stmt.getText(3),
    sponsorCharId = stmt.getLong(4),
    sponsoringPartyId = stmt.getNullableText(5),
    proposedYear = stmt.getInt(6),
    status = stmt.getText(7),
    votesFor = stmt.getInt(8),
    votesAgainst = stmt.getInt(9),
    fiscalImpact = stmt.getLong(10),
    approvalImpact = stmt.getInt(11),
    summary = stmt.getText(12),
  )

  private fun readBusiness(stmt: SQLiteStatement): BusinessRecord = BusinessRecord(
    id = stmt.getLong(0),
    ownerCharId = stmt.getLong(1),
    name = stmt.getText(2),
    sector = stmt.getEnum(3, BusinessSector.TECHNOLOGY),
    countryId = stmt.getText(4),
    cityId = stmt.getText(5),
    foundedYear = stmt.getInt(6),
    ownershipPct = stmt.getDouble(7),
    totalShares = stmt.getLong(8),
    valuation = stmt.getLong(9),
    cashReserve = stmt.getLong(10),
    quarterlyRevenue = stmt.getLong(11),
    quarterlyExpenses = stmt.getLong(12),
    quarterlyProfit = stmt.getLong(13),
    debt = stmt.getLong(14),
    employeesCount = stmt.getInt(15),
    branchesCount = stmt.getInt(16),
    reputation = stmt.getInt(17),
    status = stmt.getText(18),
    wagePerEmployeeAnnual = stmt.getLong(19),
    isPubliclyOwned = stmt.getBooleanInt(20),
    publicOwnershipPct = stmt.getDouble(21),
    subsidyReceivedTotal = stmt.getLong(22),
  )

  private fun readProperty(stmt: SQLiteStatement): PropertyRecord = PropertyRecord(
    id = stmt.getLong(0),
    ownerCharId = stmt.getLong(1),
    countryId = stmt.getText(2),
    cityId = stmt.getText(3),
    propertyType = stmt.getText(4),
    title = stmt.getText(5),
    purchasePrice = stmt.getLong(6),
    currentValue = stmt.getLong(7),
    mortgageRemaining = stmt.getLong(8),
    monthlyPayment = stmt.getLong(9),
    monthlyRentIncome = stmt.getLong(10),
    conditionPct = stmt.getInt(11),
    purchasedYear = stmt.getInt(12),
    interiorStyle = stmt.getEnum(13, PropertyInteriorStyle.BASIC),
    isPrimaryResidence = stmt.getBooleanInt(14),
    lifestylePrestige = stmt.getInt(15),
  )

  private fun readAccount(stmt: SQLiteStatement): FinancialAccount = FinancialAccount(
    id = stmt.getLong(0),
    characterId = stmt.getLong(1),
    accountType = stmt.getText(2),
    institutionName = stmt.getText(3),
    balance = stmt.getLong(4),
    interestRatePct = stmt.getDouble(5),
    monthlyContribution = stmt.getLong(6),
    openedYear = stmt.getInt(7),
  )

  private fun readLoan(stmt: SQLiteStatement): LoanRecord = LoanRecord(
    id = stmt.getLong(0),
    characterId = stmt.getLong(1),
    loanType = stmt.getText(2),
    principal = stmt.getLong(3),
    remainingBalance = stmt.getLong(4),
    annualInterestRatePct = stmt.getDouble(5),
    monthlyPayment = stmt.getLong(6),
    remainingMonths = stmt.getInt(7),
    originatedYear = stmt.getInt(8),
  )

  private fun readLifeEvent(stmt: SQLiteStatement): LifeEventRecord = LifeEventRecord(
    id = stmt.getLong(0),
    sequenceNo = stmt.getLong(1),
    year = stmt.getInt(2),
    month = stmt.getInt(3),
    day = stmt.getInt(4),
    category = stmt.getEnum(5, EventCategory.RANDOM),
    title = stmt.getText(6),
    description = stmt.getText(7),
    choiceMade = stmt.getNullableText(8),
    deltaSummary = stmt.getText(9),
    isMajor = stmt.getBooleanInt(10),
    isPolitical = stmt.getBooleanInt(11),
    isNews = stmt.getBooleanInt(12),
  )

  private fun readNewsItem(stmt: SQLiteStatement): NewsItem = NewsItem(
    id = stmt.getLong(0),
    year = stmt.getInt(1),
    month = stmt.getInt(2),
    countryId = stmt.getText(3),
    category = stmt.getText(4),
    headline = stmt.getText(5),
    summary = stmt.getText(6),
    impactTag = stmt.getText(7),
  )

  private fun readSocialPost(stmt: SQLiteStatement): SocialPost = SocialPost(
    id = stmt.getLong(0),
    authorCharId = stmt.getLong(1),
    authorName = stmt.getText(2),
    handle = stmt.getText(3),
    year = stmt.getInt(4),
    month = stmt.getInt(5),
    content = stmt.getText(6),
    likes = stmt.getInt(7),
    reposts = stmt.getInt(8),
    isPlayerPost = stmt.getBooleanInt(9),
  )

  private fun readAchievement(stmt: SQLiteStatement): AchievementRecord = AchievementRecord(
    code = stmt.getText(0),
    title = stmt.getText(1),
    description = stmt.getText(2),
    category = stmt.getText(3),
    unlockedYear = stmt.getNullableInt(4),
    isUnlocked = stmt.getBooleanInt(5),
  )

  private fun readExamRecord(stmt: SQLiteStatement): ExamRecord = ExamRecord(
    id = stmt.getLong(0),
    characterId = stmt.getLong(1),
    examId = stmt.getText(2),
    examCode = stmt.getText(3),
    examName = stmt.getText(4),
    targetCountryId = stmt.getText(5),
    prepLevel = stmt.getInt(6),
    attempts = stmt.getInt(7),
    bestScore = stmt.getInt(8),
    passed = stmt.getBooleanInt(9),
    passedYear = stmt.getNullableInt(10),
  )

  private fun readNpcDetail(stmt: SQLiteStatement): NpcDetail = NpcDetail(
    characterId = stmt.getLong(0),
    fullName = stmt.getText(1),
    gender = stmt.getEnum(2, Gender.NON_BINARY),
    birthYear = stmt.getInt(3),
    age = stmt.getInt(4),
    isAlive = stmt.getBooleanInt(5),
    countryId = stmt.getText(6),
    cityId = stmt.getText(7),
    occupationTitle = stmt.getText(8),
    annualIncome = stmt.getLong(9),
    netWorth = stmt.getLong(10),
    maritalStatus = stmt.getEnum(11, MaritalStatus.SINGLE),
    lifeGoal = stmt.getText(12),
    personalitySummary = stmt.getText(13),
    lastLifeUpdate = stmt.getText(14),
    temperament = stmt.getText(15),
    ambitionScore = stmt.getInt(16),
    memoriesSummary = stmt.getText(17),
    schoolOrigin = stmt.getBooleanInt(18),
  )

  private fun readDiplomacy(stmt: SQLiteStatement): DiplomacyRelation = DiplomacyRelation(
    countryAId = stmt.getText(0),
    countryBId = stmt.getText(1),
    tradeOpennessScore = stmt.getInt(2),
    visaEaseScore = stmt.getInt(3),
    diplomaticStanding = stmt.getInt(4),
    summary = stmt.getText(5),
  )

  private fun readBuyoutOffer(stmt: SQLiteStatement): BuyoutOffer = BuyoutOffer(
    businessId = stmt.getLong(0),
    businessName = stmt.getText(1),
    buyerName = stmt.getText(2),
    offerAmount = stmt.getLong(3),
    expiresYear = stmt.getInt(4),
  )

  private val UPSERT_WORLD_STATE_SQL = """
    INSERT INTO world_state (
      id, save_slot_id, save_version, seed, rng_state0, rng_state1,
      current_year, current_month, current_day, difficulty, scenario,
      player_character_id, active_country_id, inflation_index, global_gdp_growth_pct, next_sequence_no
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      save_slot_id = excluded.save_slot_id,
      save_version = excluded.save_version,
      seed = excluded.seed,
      rng_state0 = excluded.rng_state0,
      rng_state1 = excluded.rng_state1,
      current_year = excluded.current_year,
      current_month = excluded.current_month,
      current_day = excluded.current_day,
      difficulty = excluded.difficulty,
      scenario = excluded.scenario,
      player_character_id = excluded.player_character_id,
      active_country_id = excluded.active_country_id,
      inflation_index = excluded.inflation_index,
      global_gdp_growth_pct = excluded.global_gdp_growth_pct,
      next_sequence_no = excluded.next_sequence_no
  """.trimIndent()

  private val SELECT_WORLD_STATE_SQL = """
    SELECT save_slot_id, save_version, seed, rng_state0, rng_state1,
           current_year, current_month, current_day, difficulty, scenario,
           player_character_id, active_country_id, inflation_index, global_gdp_growth_pct, next_sequence_no
    FROM world_state
    WHERE id = 1
    LIMIT 1
  """.trimIndent()

  private val UPSERT_COUNTRY_SQL = """
    INSERT INTO countries (
      country_id, name, flag_emoji, system_name, legislature_name,
      currency_code, currency_symbol, config_version,
      gdp_growth_pct, inflation_pct, unemployment_pct,
      ruling_party_id, government_approval, next_election_year, diplomacy_score, is_active,
      macro_cycle, population_millions, healthcare_index, education_index
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(country_id) DO UPDATE SET
      name = CASE WHEN excluded.name != '' THEN excluded.name ELSE countries.name END,
      flag_emoji = CASE WHEN excluded.flag_emoji != '' THEN excluded.flag_emoji ELSE countries.flag_emoji END,
      system_name = CASE WHEN excluded.system_name != '' THEN excluded.system_name ELSE countries.system_name END,
      legislature_name = CASE WHEN excluded.legislature_name != '' THEN excluded.legislature_name ELSE countries.legislature_name END,
      currency_code = CASE WHEN excluded.currency_code != '' THEN excluded.currency_code ELSE countries.currency_code END,
      currency_symbol = CASE WHEN excluded.currency_symbol != '' THEN excluded.currency_symbol ELSE countries.currency_symbol END,
      config_version = CASE WHEN excluded.name != '' THEN excluded.config_version ELSE countries.config_version END,
      gdp_growth_pct = excluded.gdp_growth_pct,
      inflation_pct = excluded.inflation_pct,
      unemployment_pct = excluded.unemployment_pct,
      ruling_party_id = excluded.ruling_party_id,
      government_approval = excluded.government_approval,
      next_election_year = excluded.next_election_year,
      diplomacy_score = excluded.diplomacy_score,
      is_active = excluded.is_active,
      macro_cycle = excluded.macro_cycle,
      population_millions = excluded.population_millions,
      healthcare_index = excluded.healthcare_index,
      education_index = excluded.education_index
  """.trimIndent()

  private val SELECT_COUNTRIES_SQL = """
    SELECT country_id, gdp_growth_pct, inflation_pct, unemployment_pct,
           ruling_party_id, government_approval, next_election_year, diplomacy_score,
           macro_cycle, population_millions, healthcare_index, education_index
    FROM countries
    ORDER BY is_active DESC, country_id ASC
  """.trimIndent()

  private val UPSERT_REGION_SQL = """
    INSERT INTO regions (
      region_id, country_id, name, division_type, population_millions, prosperity_index
    ) VALUES (?, ?, ?, ?, ?, ?)
    ON CONFLICT(region_id) DO UPDATE SET
      country_id = excluded.country_id,
      name = excluded.name,
      division_type = excluded.division_type,
      population_millions = excluded.population_millions,
      prosperity_index = excluded.prosperity_index
  """.trimIndent()

  private val UPSERT_CITY_SQL = """
    INSERT INTO cities (
      city_id, region_id, country_id, name, cost_of_living_index, job_market_index, crime_index
    ) VALUES (?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(city_id) DO UPDATE SET
      region_id = excluded.region_id,
      country_id = excluded.country_id,
      name = excluded.name,
      cost_of_living_index = excluded.cost_of_living_index,
      job_market_index = excluded.job_market_index,
      crime_index = excluded.crime_index
  """.trimIndent()

  private val UPSERT_CHARACTER_SQL = """
    INSERT INTO characters (
      id, is_player, full_name, gender, birth_year, birth_month, birth_day,
      death_year, is_alive, country_id, city_id, background_tier, family_background_label,
      trait_ambition, trait_intelligence, trait_creativity, trait_discipline, trait_charisma,
      trait_empathy, trait_sociability, trait_risk_tolerance, trait_patience,
      health, happiness, looks, reputation, karma, stress,
      cash, savings, debt, retirement_savings, monthly_income, monthly_expenses,
      marital_status, education_stage, education_description,
      occupation_id, occupation_title, employer_name, career_level, job_performance, work_experience_years
    ) VALUES (
      ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
      ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
    )
    ON CONFLICT(id) DO UPDATE SET
      is_player = excluded.is_player,
      full_name = excluded.full_name,
      gender = excluded.gender,
      birth_year = excluded.birth_year,
      birth_month = excluded.birth_month,
      birth_day = excluded.birth_day,
      death_year = excluded.death_year,
      is_alive = excluded.is_alive,
      country_id = excluded.country_id,
      city_id = excluded.city_id,
      background_tier = excluded.background_tier,
      family_background_label = excluded.family_background_label,
      trait_ambition = excluded.trait_ambition,
      trait_intelligence = excluded.trait_intelligence,
      trait_creativity = excluded.trait_creativity,
      trait_discipline = excluded.trait_discipline,
      trait_charisma = excluded.trait_charisma,
      trait_empathy = excluded.trait_empathy,
      trait_sociability = excluded.trait_sociability,
      trait_risk_tolerance = excluded.trait_risk_tolerance,
      trait_patience = excluded.trait_patience,
      health = excluded.health,
      happiness = excluded.happiness,
      looks = excluded.looks,
      reputation = excluded.reputation,
      karma = excluded.karma,
      stress = excluded.stress,
      cash = excluded.cash,
      savings = excluded.savings,
      debt = excluded.debt,
      retirement_savings = excluded.retirement_savings,
      monthly_income = excluded.monthly_income,
      monthly_expenses = excluded.monthly_expenses,
      marital_status = excluded.marital_status,
      education_stage = excluded.education_stage,
      education_description = excluded.education_description,
      occupation_id = excluded.occupation_id,
      occupation_title = excluded.occupation_title,
      employer_name = excluded.employer_name,
      career_level = excluded.career_level,
      job_performance = excluded.job_performance,
      work_experience_years = excluded.work_experience_years
  """.trimIndent()

  private val SELECT_CHARACTER_COLUMNS = """
    id, is_player, full_name, gender, birth_year, birth_month, birth_day,
    death_year, is_alive, country_id, city_id, background_tier, family_background_label,
    trait_ambition, trait_intelligence, trait_creativity, trait_discipline, trait_charisma,
    trait_empathy, trait_sociability, trait_risk_tolerance, trait_patience,
    health, happiness, looks, reputation, karma, stress,
    cash, savings, debt, retirement_savings, monthly_income, monthly_expenses,
    marital_status, education_stage, education_description,
    occupation_id, occupation_title, employer_name, career_level, job_performance, work_experience_years
  """.trimIndent()

  private val SELECT_CHARACTER_BY_ID_SQL =
    "SELECT $SELECT_CHARACTER_COLUMNS FROM characters WHERE id = ? LIMIT 1"

  private val SELECT_PLAYER_CHARACTER_SQL =
    "SELECT $SELECT_CHARACTER_COLUMNS FROM characters WHERE is_player = 1 LIMIT 1"

  private val UPSERT_POLITICAL_PROFILE_SQL = """
    INSERT INTO political_profiles (
      character_id, political_influence, public_trust, political_reputation,
      party_id, party_loyalty, public_approval, political_connections,
      political_experience, campaign_experience, current_office_id, current_office_title,
      office_start_year, office_term_end_year, is_party_leader, ideology_economic, ideology_social
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(character_id) DO UPDATE SET
      political_influence = excluded.political_influence,
      public_trust = excluded.public_trust,
      political_reputation = excluded.political_reputation,
      party_id = excluded.party_id,
      party_loyalty = excluded.party_loyalty,
      public_approval = excluded.public_approval,
      political_connections = excluded.political_connections,
      political_experience = excluded.political_experience,
      campaign_experience = excluded.campaign_experience,
      current_office_id = excluded.current_office_id,
      current_office_title = excluded.current_office_title,
      office_start_year = excluded.office_start_year,
      office_term_end_year = excluded.office_term_end_year,
      is_party_leader = excluded.is_party_leader,
      ideology_economic = excluded.ideology_economic,
      ideology_social = excluded.ideology_social
  """.trimIndent()

  private val SELECT_POLITICAL_PROFILE_COLUMNS = """
    character_id, political_influence, public_trust, political_reputation,
    party_id, party_loyalty, public_approval, political_connections,
    political_experience, campaign_experience, current_office_id, current_office_title,
    office_start_year, office_term_end_year, is_party_leader, ideology_economic, ideology_social
  """.trimIndent()

  private val SELECT_POLITICAL_PROFILE_SQL =
    "SELECT $SELECT_POLITICAL_PROFILE_COLUMNS FROM political_profiles WHERE character_id = ? LIMIT 1"

  private val SELECT_ANY_POLITICAL_PROFILE_SQL =
    "SELECT $SELECT_POLITICAL_PROFILE_COLUMNS FROM political_profiles LIMIT 1"

  private val UPSERT_RELATIONSHIP_SQL = """
    INSERT INTO relationships (
      id, source_char_id, target_char_id, target_name, target_age, target_occupation,
      relation_type, closeness, trust, romance, drama, started_year, is_active, target_alive
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      source_char_id = excluded.source_char_id,
      target_char_id = excluded.target_char_id,
      target_name = excluded.target_name,
      target_age = excluded.target_age,
      target_occupation = excluded.target_occupation,
      relation_type = excluded.relation_type,
      closeness = excluded.closeness,
      trust = excluded.trust,
      romance = excluded.romance,
      drama = excluded.drama,
      started_year = excluded.started_year,
      is_active = excluded.is_active,
      target_alive = excluded.target_alive
  """.trimIndent()

  private val SELECT_RELATIONSHIPS_SQL = """
    SELECT id, source_char_id, target_char_id, target_name, target_age, target_occupation,
           relation_type, closeness, trust, romance, drama, started_year, is_active, target_alive
    FROM relationships
    ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_EDUCATION_SQL = """
    INSERT INTO education_records (
      id, character_id, stage, institution_name, field_of_study,
      start_year, end_year, gpa, scholarship_pct, completed
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      character_id = excluded.character_id,
      stage = excluded.stage,
      institution_name = excluded.institution_name,
      field_of_study = excluded.field_of_study,
      start_year = excluded.start_year,
      end_year = excluded.end_year,
      gpa = excluded.gpa,
      scholarship_pct = excluded.scholarship_pct,
      completed = excluded.completed
  """.trimIndent()

  private val SELECT_EDUCATION_SQL = """
    SELECT id, character_id, stage, institution_name, field_of_study,
           start_year, end_year, gpa, scholarship_pct, completed
    FROM education_records
    ORDER BY start_year ASC, id ASC
  """.trimIndent()

  private val UPSERT_CAREER_SQL = """
    INSERT INTO career_history (
      id, character_id, profession_id, title, employer_name, sector,
      start_year, end_year, annual_salary, is_freelance, is_current
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      character_id = excluded.character_id,
      profession_id = excluded.profession_id,
      title = excluded.title,
      employer_name = excluded.employer_name,
      sector = excluded.sector,
      start_year = excluded.start_year,
      end_year = excluded.end_year,
      annual_salary = excluded.annual_salary,
      is_freelance = excluded.is_freelance,
      is_current = excluded.is_current
  """.trimIndent()

  private val SELECT_CAREER_SQL = """
    SELECT id, character_id, profession_id, title, employer_name, sector,
           start_year, end_year, annual_salary, is_freelance, is_current
    FROM career_history
    ORDER BY start_year ASC, id ASC
  """.trimIndent()

  private val UPSERT_PARTY_SQL = """
    INSERT INTO political_parties (
      id, country_id, name, short_code, founded_year, ideology_economic, ideology_social,
      leader_char_id, leader_name, popularity_pct, treasury, seats_national, seats_regional,
      is_ruling, coalition_id, factions_summary
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      country_id = excluded.country_id,
      name = excluded.name,
      short_code = excluded.short_code,
      founded_year = excluded.founded_year,
      ideology_economic = excluded.ideology_economic,
      ideology_social = excluded.ideology_social,
      leader_char_id = excluded.leader_char_id,
      leader_name = excluded.leader_name,
      popularity_pct = excluded.popularity_pct,
      treasury = excluded.treasury,
      seats_national = excluded.seats_national,
      seats_regional = excluded.seats_regional,
      is_ruling = excluded.is_ruling,
      coalition_id = excluded.coalition_id,
      factions_summary = excluded.factions_summary
  """.trimIndent()

  private val SELECT_PARTIES_SQL = """
    SELECT id, country_id, name, short_code, founded_year, ideology_economic, ideology_social,
           leader_char_id, leader_name, popularity_pct, treasury, seats_national, seats_regional,
           is_ruling, coalition_id, factions_summary
    FROM political_parties
    ORDER BY popularity_pct DESC, id ASC
  """.trimIndent()

  private val UPSERT_ELECTION_SQL = """
    INSERT INTO elections (
      id, country_id, region_id, office_type_id, election_year, status,
      turnout_pct, winner_char_id, winning_party_id, coalition_formed
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      country_id = excluded.country_id,
      region_id = excluded.region_id,
      office_type_id = excluded.office_type_id,
      election_year = excluded.election_year,
      status = excluded.status,
      turnout_pct = excluded.turnout_pct,
      winner_char_id = excluded.winner_char_id,
      winning_party_id = excluded.winning_party_id,
      coalition_formed = excluded.coalition_formed
  """.trimIndent()

  private val SELECT_ELECTIONS_SQL = """
    SELECT id, country_id, region_id, office_type_id, election_year, status,
           turnout_pct, winner_char_id, winning_party_id, coalition_formed
    FROM elections
    ORDER BY election_year DESC, id DESC
  """.trimIndent()

  private val UPSERT_CANDIDATE_SQL = """
    INSERT INTO election_candidates (
      id, election_id, character_id, candidate_name, party_id, campaign_budget,
      poll_share_pct, debate_score, media_coverage, votes_received, is_winner
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      election_id = excluded.election_id,
      character_id = excluded.character_id,
      candidate_name = excluded.candidate_name,
      party_id = excluded.party_id,
      campaign_budget = excluded.campaign_budget,
      poll_share_pct = excluded.poll_share_pct,
      debate_score = excluded.debate_score,
      media_coverage = excluded.media_coverage,
      votes_received = excluded.votes_received,
      is_winner = excluded.is_winner
  """.trimIndent()

  private val SELECT_CANDIDATES_SQL = """
    SELECT id, election_id, character_id, candidate_name, party_id, campaign_budget,
           poll_share_pct, debate_score, media_coverage, votes_received, is_winner
    FROM election_candidates
    ORDER BY election_id ASC, votes_received DESC, id ASC
  """.trimIndent()

  private val UPSERT_OFFICE_SQL = """
    INSERT INTO government_offices (
      id, country_id, region_id, office_type_id, office_title, holder_char_id,
      holder_name, party_id, term_start_year, term_end_year, approval_rating, is_appointed
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      country_id = excluded.country_id,
      region_id = excluded.region_id,
      office_type_id = excluded.office_type_id,
      office_title = excluded.office_title,
      holder_char_id = excluded.holder_char_id,
      holder_name = excluded.holder_name,
      party_id = excluded.party_id,
      term_start_year = excluded.term_start_year,
      term_end_year = excluded.term_end_year,
      approval_rating = excluded.approval_rating,
      is_appointed = excluded.is_appointed
  """.trimIndent()

  private val SELECT_OFFICES_SQL = """
    SELECT id, country_id, region_id, office_type_id, office_title, holder_char_id,
           holder_name, party_id, term_start_year, term_end_year, approval_rating, is_appointed
    FROM government_offices
    ORDER BY term_start_year DESC, id ASC
  """.trimIndent()

  private val UPSERT_BILL_SQL = """
    INSERT INTO legislature_bills (
      id, country_id, title, category, sponsor_char_id, sponsoring_party_id,
      proposed_year, status, votes_for, votes_against, fiscal_impact, approval_impact, summary
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      country_id = excluded.country_id,
      title = excluded.title,
      category = excluded.category,
      sponsor_char_id = excluded.sponsor_char_id,
      sponsoring_party_id = excluded.sponsoring_party_id,
      proposed_year = excluded.proposed_year,
      status = excluded.status,
      votes_for = excluded.votes_for,
      votes_against = excluded.votes_against,
      fiscal_impact = excluded.fiscal_impact,
      approval_impact = excluded.approval_impact,
      summary = excluded.summary
  """.trimIndent()

  private val SELECT_BILLS_SQL = """
    SELECT id, country_id, title, category, sponsor_char_id, sponsoring_party_id,
           proposed_year, status, votes_for, votes_against, fiscal_impact, approval_impact, summary
    FROM legislature_bills
    ORDER BY proposed_year DESC, id DESC
  """.trimIndent()

  private val UPSERT_BUSINESS_SQL = """
    INSERT INTO businesses (
      id, owner_char_id, name, sector, country_id, city_id, founded_year,
      ownership_pct, total_shares, valuation, cash_reserve, quarterly_revenue,
      quarterly_expenses, quarterly_profit, debt, employees_count, branches_count, reputation, status,
      wage_per_employee_annual, is_publicly_owned, public_ownership_pct, subsidy_received_total
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      owner_char_id = excluded.owner_char_id,
      name = excluded.name,
      sector = excluded.sector,
      country_id = excluded.country_id,
      city_id = excluded.city_id,
      founded_year = excluded.founded_year,
      ownership_pct = excluded.ownership_pct,
      total_shares = excluded.total_shares,
      valuation = excluded.valuation,
      cash_reserve = excluded.cash_reserve,
      quarterly_revenue = excluded.quarterly_revenue,
      quarterly_expenses = excluded.quarterly_expenses,
      quarterly_profit = excluded.quarterly_profit,
      debt = excluded.debt,
      employees_count = excluded.employees_count,
      branches_count = excluded.branches_count,
      reputation = excluded.reputation,
      status = excluded.status,
      wage_per_employee_annual = excluded.wage_per_employee_annual,
      is_publicly_owned = excluded.is_publicly_owned,
      public_ownership_pct = excluded.public_ownership_pct,
      subsidy_received_total = excluded.subsidy_received_total
  """.trimIndent()

  private val SELECT_BUSINESSES_SQL = """
    SELECT id, owner_char_id, name, sector, country_id, city_id, founded_year,
           ownership_pct, total_shares, valuation, cash_reserve, quarterly_revenue,
           quarterly_expenses, quarterly_profit, debt, employees_count, branches_count, reputation, status,
           wage_per_employee_annual, is_publicly_owned, public_ownership_pct, subsidy_received_total
    FROM businesses
    ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_PROPERTY_SQL = """
    INSERT INTO properties (
      id, owner_char_id, country_id, city_id, property_type, title,
      purchase_price, current_value, mortgage_remaining, monthly_payment,
      monthly_rent_income, condition_pct, purchased_year,
      interior_style, is_primary_residence, lifestyle_prestige
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      owner_char_id = excluded.owner_char_id,
      country_id = excluded.country_id,
      city_id = excluded.city_id,
      property_type = excluded.property_type,
      title = excluded.title,
      purchase_price = excluded.purchase_price,
      current_value = excluded.current_value,
      mortgage_remaining = excluded.mortgage_remaining,
      monthly_payment = excluded.monthly_payment,
      monthly_rent_income = excluded.monthly_rent_income,
      condition_pct = excluded.condition_pct,
      purchased_year = excluded.purchased_year,
      interior_style = excluded.interior_style,
      is_primary_residence = excluded.is_primary_residence,
      lifestyle_prestige = excluded.lifestyle_prestige
  """.trimIndent()

  private val SELECT_PROPERTIES_SQL = """
    SELECT id, owner_char_id, country_id, city_id, property_type, title,
           purchase_price, current_value, mortgage_remaining, monthly_payment,
           monthly_rent_income, condition_pct, purchased_year,
           interior_style, is_primary_residence, lifestyle_prestige
    FROM properties
    ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_ACCOUNT_SQL = """
    INSERT INTO financial_accounts (
      id, character_id, account_type, institution_name, balance,
      interest_rate_pct, monthly_contribution, opened_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      character_id = excluded.character_id,
      account_type = excluded.account_type,
      institution_name = excluded.institution_name,
      balance = excluded.balance,
      interest_rate_pct = excluded.interest_rate_pct,
      monthly_contribution = excluded.monthly_contribution,
      opened_year = excluded.opened_year
  """.trimIndent()

  private val SELECT_ACCOUNTS_SQL = """
    SELECT id, character_id, account_type, institution_name, balance,
           interest_rate_pct, monthly_contribution, opened_year
    FROM financial_accounts
    ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_LOAN_SQL = """
    INSERT INTO loans (
      id, character_id, loan_type, principal, remaining_balance,
      annual_interest_rate_pct, monthly_payment, remaining_months, originated_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      character_id = excluded.character_id,
      loan_type = excluded.loan_type,
      principal = excluded.principal,
      remaining_balance = excluded.remaining_balance,
      annual_interest_rate_pct = excluded.annual_interest_rate_pct,
      monthly_payment = excluded.monthly_payment,
      remaining_months = excluded.remaining_months,
      originated_year = excluded.originated_year
  """.trimIndent()

  private val SELECT_LOANS_SQL = """
    SELECT id, character_id, loan_type, principal, remaining_balance,
           annual_interest_rate_pct, monthly_payment, remaining_months, originated_year
    FROM loans
    ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_LIFE_EVENT_SQL = """
    INSERT INTO life_events (
      id, sequence_no, year, month, day, category, title, description,
      choice_made, delta_summary, is_major, is_political, is_news
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      sequence_no = excluded.sequence_no,
      year = excluded.year,
      month = excluded.month,
      day = excluded.day,
      category = excluded.category,
      title = excluded.title,
      description = excluded.description,
      choice_made = excluded.choice_made,
      delta_summary = excluded.delta_summary,
      is_major = excluded.is_major,
      is_political = excluded.is_political,
      is_news = excluded.is_news
  """.trimIndent()

  private val SELECT_LIFE_EVENTS_BASE_SQL = """
    SELECT id, sequence_no, year, month, day, category, title, description,
           choice_made, delta_summary, is_major, is_political, is_news
    FROM life_events
  """.trimIndent()

  private val UPSERT_NEWS_ITEM_SQL = """
    INSERT INTO news_items (
      id, year, month, country_id, category, headline, summary, impact_tag
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      year = excluded.year,
      month = excluded.month,
      country_id = excluded.country_id,
      category = excluded.category,
      headline = excluded.headline,
      summary = excluded.summary,
      impact_tag = excluded.impact_tag
  """.trimIndent()

  private val SELECT_NEWS_BASE_SQL = """
    SELECT id, year, month, country_id, category, headline, summary, impact_tag
    FROM news_items
  """.trimIndent()

  private val UPSERT_SOCIAL_POST_SQL = """
    INSERT INTO social_posts (
      id, author_char_id, author_name, handle, year, month, content, likes, reposts, is_player_post
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      author_char_id = excluded.author_char_id,
      author_name = excluded.author_name,
      handle = excluded.handle,
      year = excluded.year,
      month = excluded.month,
      content = excluded.content,
      likes = excluded.likes,
      reposts = excluded.reposts,
      is_player_post = excluded.is_player_post
  """.trimIndent()

  private val SELECT_SOCIAL_POSTS_SQL = """
    SELECT id, author_char_id, author_name, handle, year, month, content, likes, reposts, is_player_post
    FROM social_posts
    ORDER BY year DESC, month DESC, id DESC
  """.trimIndent()

  private val UPSERT_ACHIEVEMENT_SQL = """
    INSERT INTO achievements (
      code, title, description, category, unlocked_year, is_unlocked
    ) VALUES (?, ?, ?, ?, ?, ?)
    ON CONFLICT(code) DO UPDATE SET
      title = excluded.title,
      description = excluded.description,
      category = excluded.category,
      unlocked_year = excluded.unlocked_year,
      is_unlocked = excluded.is_unlocked
  """.trimIndent()

  private val SELECT_ACHIEVEMENTS_SQL = """
    SELECT code, title, description, category, unlocked_year, is_unlocked
    FROM achievements
    ORDER BY code ASC
  """.trimIndent()

  private val UPSERT_META_SQL = """
    INSERT INTO meta_info (key, value) VALUES (?, ?)
    ON CONFLICT(key) DO UPDATE SET value = excluded.value
  """.trimIndent()

  private val UPSERT_NPC_CHARACTER_SQL = """
    INSERT INTO characters (
      id, is_player, full_name, gender, birth_year, birth_month, birth_day,
      death_year, is_alive, country_id, city_id, background_tier, family_background_label,
      trait_ambition, trait_intelligence, trait_creativity, trait_discipline, trait_charisma,
      trait_empathy, trait_sociability, trait_risk_tolerance, trait_patience,
      health, happiness, looks, reputation, karma, stress,
      cash, savings, debt, retirement_savings, monthly_income, monthly_expenses,
      marital_status, education_stage, education_description,
      occupation_id, occupation_title, employer_name, career_level, job_performance, work_experience_years
    ) VALUES (
      ?, 0, ?, ?, ?, 1, 1,
      ?, ?, ?, ?, 'MIDDLE_CLASS', 'NPC',
      50, 50, 50, 50, 50, 50, 50, 50, 50,
      75, 70, 55, 50, 50, 20,
      ?, 0, 0, 0, ?, 0,
      ?, 'NONE', '',
      NULL, ?, '', 1, 50, 0
    )
    ON CONFLICT(id) DO UPDATE SET
      full_name = excluded.full_name,
      gender = excluded.gender,
      birth_year = excluded.birth_year,
      death_year = excluded.death_year,
      is_alive = excluded.is_alive,
      country_id = excluded.country_id,
      city_id = excluded.city_id,
      cash = excluded.cash,
      monthly_income = excluded.monthly_income,
      marital_status = excluded.marital_status,
      occupation_title = excluded.occupation_title
    WHERE characters.is_player = 0
  """.trimIndent()

  private val UPSERT_EXAM_RECORD_SQL = """
    INSERT INTO exam_records (
      id, character_id, exam_id, exam_code, exam_name, target_country_id,
      prep_level, attempts, best_score, passed, passed_year
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      character_id = excluded.character_id,
      exam_id = excluded.exam_id,
      exam_code = excluded.exam_code,
      exam_name = excluded.exam_name,
      target_country_id = excluded.target_country_id,
      prep_level = excluded.prep_level,
      attempts = excluded.attempts,
      best_score = excluded.best_score,
      passed = excluded.passed,
      passed_year = excluded.passed_year
  """.trimIndent()

  private val SELECT_EXAM_RECORDS_SQL = """
    SELECT id, character_id, exam_id, exam_code, exam_name, target_country_id,
           prep_level, attempts, best_score, passed, passed_year
    FROM exam_records
    ORDER BY id ASC
  """.trimIndent()

  private val UPSERT_NPC_DETAIL_SQL = """
    INSERT INTO npc_details (
      character_id, full_name, gender, birth_year, age, is_alive,
      country_id, city_id, occupation_title, annual_income, net_worth,
      marital_status, life_goal, personality_summary, last_life_update,
      temperament, ambition_score, memories_summary, school_origin
    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    ON CONFLICT(character_id) DO UPDATE SET
      full_name = excluded.full_name,
      gender = excluded.gender,
      birth_year = excluded.birth_year,
      age = excluded.age,
      is_alive = excluded.is_alive,
      country_id = excluded.country_id,
      city_id = excluded.city_id,
      occupation_title = excluded.occupation_title,
      annual_income = excluded.annual_income,
      net_worth = excluded.net_worth,
      marital_status = excluded.marital_status,
      life_goal = excluded.life_goal,
      personality_summary = excluded.personality_summary,
      last_life_update = excluded.last_life_update,
      temperament = excluded.temperament,
      ambition_score = excluded.ambition_score,
      memories_summary = excluded.memories_summary,
      school_origin = excluded.school_origin
  """.trimIndent()

  private val SELECT_NPC_DETAILS_SQL = """
    SELECT character_id, full_name, gender, birth_year, age, is_alive,
           country_id, city_id, occupation_title, annual_income, net_worth,
           marital_status, life_goal, personality_summary, last_life_update,
           temperament, ambition_score, memories_summary, school_origin
    FROM npc_details
    ORDER BY character_id ASC
  """.trimIndent()

  private val UPSERT_DIPLOMACY_SQL = """
    INSERT INTO diplomacy_relations (
      country_a_id, country_b_id, trade_openness_score, visa_ease_score, diplomatic_standing, summary
    ) VALUES (?, ?, ?, ?, ?, ?)
    ON CONFLICT(country_a_id, country_b_id) DO UPDATE SET
      trade_openness_score = excluded.trade_openness_score,
      visa_ease_score = excluded.visa_ease_score,
      diplomatic_standing = excluded.diplomatic_standing,
      summary = excluded.summary
  """.trimIndent()

  private val SELECT_DIPLOMACY_SQL = """
    SELECT country_a_id, country_b_id, trade_openness_score, visa_ease_score, diplomatic_standing, summary
    FROM diplomacy_relations
    ORDER BY country_a_id ASC, country_b_id ASC
  """.trimIndent()

  private val UPSERT_BUYOUT_OFFER_SQL = """
    INSERT INTO buyout_offers (
      business_id, business_name, buyer_name, offer_amount, expires_year
    ) VALUES (?, ?, ?, ?, ?)
    ON CONFLICT(business_id) DO UPDATE SET
      business_name = excluded.business_name,
      buyer_name = excluded.buyer_name,
      offer_amount = excluded.offer_amount,
      expires_year = excluded.expires_year
  """.trimIndent()

  private val SELECT_BUYOUT_OFFERS_SQL = """
    SELECT business_id, business_name, buyer_name, offer_amount, expires_year
    FROM buyout_offers
    ORDER BY business_id ASC
  """.trimIndent()
}
