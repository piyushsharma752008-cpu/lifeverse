package com.lifeverse.core.database

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.lifeverse.core.model.AchievementRecord
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.BuyoutOffer
import com.lifeverse.core.model.CareerRecord
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CountryRepository
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.DiplomacyRelation
import com.lifeverse.core.model.EducationRecord
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.ElectionCandidate
import com.lifeverse.core.model.ElectionRecord
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.EventConsequence
import com.lifeverse.core.model.EventSourceType
import com.lifeverse.core.model.ExamRecord
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.GovernmentOfficeHolder
import com.lifeverse.core.model.HolidayConfig
import com.lifeverse.core.model.LegislatureBill
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.MaritalStatus
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.NpcDetail
import com.lifeverse.core.model.PartySeedConfig
import com.lifeverse.core.model.PendingEventPrompt
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import com.lifeverse.core.model.PoliticalParty
import com.lifeverse.core.model.PoliticalProfile
import com.lifeverse.core.model.PropertyRecord
import com.lifeverse.core.model.RegionConfig
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.RngState
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SocialPost
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.core.model.TaxBracket
import com.lifeverse.core.model.WorldState
import com.lifeverse.core.model.BudgetAllocation
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.EconomicIndicatorSnapshot
import com.lifeverse.core.model.EconomicPolicyHistoryEntry
import com.lifeverse.core.model.EnterpriseEmployeeSummary
import com.lifeverse.core.model.EnterpriseFinancialRecord
import com.lifeverse.core.model.EnterpriseOwnershipRecord
import com.lifeverse.core.model.GovernmentBudget
import com.lifeverse.core.model.GovernmentDebtRecord
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.GovernmentRevenueRecord
import com.lifeverse.core.model.IndustrialProgram
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.IndustrialSectorMetric
import com.lifeverse.core.model.IndustrialZone
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.core.model.NationalizationRecord
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PensionPolicy
import com.lifeverse.core.model.PoliticalCampaignState
import com.lifeverse.core.model.PrivatizationRecord
import com.lifeverse.core.model.PublicEmployeeCompensationRecord
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicPayCommissionProposal
import com.lifeverse.core.model.PublicPrivatePartnership
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SalaryStructure
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.core.model.SubsidyPaymentRecord
import com.lifeverse.core.model.SubsidyProgram
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class SqliteSaveRepositoryTest {
  @get:Rule
  val tempFolder = TemporaryFolder()

  private lateinit var repository: SqliteSaveRepository
  private lateinit var countryRepository: CountryRepository
  private lateinit var indiaConfig: CountryConfig
  private lateinit var usConfig: CountryConfig

  @Before
  fun setUp() {
    val dbDir = tempFolder.newFolder("lifeverse_dbs").absolutePath
    repository = SqliteSaveRepository(
      databaseDirectory = dbDir,
      driverFactory = { BundledSQLiteDriver() },
    )
    indiaConfig = buildCountryConfig(
      id = CountryIds.INDIA,
      name = "India",
      currencyCode = "INR",
      currencySymbol = "₹",
      regionId = "IN_MH",
      regionName = "Maharashtra",
      cityId = "IN_MUM",
      cityName = "Mumbai",
    )
    usConfig = buildCountryConfig(
      id = CountryIds.UNITED_STATES,
      name = "United States",
      currencyCode = "USD",
      currencySymbol = "$",
      regionId = "US_CA",
      regionName = "California",
      cityId = "US_SF",
      cityName = "San Francisco",
    )
    countryRepository = object : CountryRepository {
      private val all = listOf(indiaConfig, usConfig)
      override fun getAllCountries(): List<CountryConfig> = all
      override fun findCountry(countryId: String): CountryConfig =
        all.firstOrNull { it.id == countryId } ?: indiaConfig
    }
  }

  @Test
  fun createNewSavePopulatesAll22NormalizedTablesAndMasterIndex() = runTest {
    val snapshot = buildRichSnapshot(slotId = "slot_alpha")
    val createResult = repository.createNewSave(
      slotId = "slot_alpha",
      slotName = "Alpha Dynasty",
      snapshot = snapshot,
    )
    assertTrue("createNewSave failed: ${createResult.exceptionOrNull()}", createResult.isSuccess)

    val dbFile = repository.slotDatabaseFile("slot_alpha")
    val bakFile = repository.slotBackupFile("slot_alpha")
    assertTrue("Primary DB file should exist", dbFile.exists())
    assertTrue("Backup .bak file should exist", bakFile.exists())

    val requiredTables = listOf(
      "world_state",
      "countries",
      "regions",
      "cities",
      "characters",
      "political_profiles",
      "relationships",
      "education_records",
      "career_history",
      "political_parties",
      "elections",
      "election_candidates",
      "government_offices",
      "legislature_bills",
      "businesses",
      "properties",
      "financial_accounts",
      "loans",
      "life_events",
      "news_items",
      "social_posts",
      "achievements",
      "triggered_events",
      "meta_info",
    )

    BundledSQLiteDriver().openAndUse(dbFile.absolutePath, enableWal = false) { conn ->
      for (table in requiredTables) {
        val count = conn.queryInt("SELECT COUNT(*) FROM $table")
        assertTrue("Expected non-empty normalized table '$table', got count=$count", count > 0)
      }
      val (integrityOk, diag) = conn.runIntegrityCheck()
      assertTrue("Integrity check failed: $diag", integrityOk)
    }

    val slots = repository.listSaveSlots()
    assertEquals(1, slots.size)
    val summary = slots.single()
    assertEquals("slot_alpha", summary.slotId)
    assertEquals("Alpha Dynasty", summary.slotName)
    assertEquals("Aarav Mehta", summary.playerName)
    assertEquals(32, summary.age)
    assertEquals(CountryIds.INDIA, summary.countryId)
    assertEquals("India", summary.countryName)
    assertEquals("Senior Architect", summary.occupationTitle)
    assertEquals(snapshot.player.netWorth(), summary.wealth)
    assertEquals("₹", summary.currencySymbol)
    assertEquals(2032, summary.currentYear)
    assertTrue(summary.isAlive)
    assertEquals(SLOT_SCHEMA_VERSION, summary.schemaVersion)
    assertTrue(summary.hasBackup)
    assertTrue(summary.isHealthy)
  }

  @Test
  fun loadSnapshotPreservesFullRelationalRoundTripFidelity() = runTest {
    val expected = buildRichSnapshot(slotId = "slot_roundtrip")
    assertTrue(repository.createNewSave("slot_roundtrip", "Roundtrip Slot", expected).isSuccess)

    val loadedResult = repository.loadSnapshot("slot_roundtrip", countryRepository, eventPageSize = 30)
    assertTrue("loadSnapshot failed: ${loadedResult.exceptionOrNull()}", loadedResult.isSuccess)
    val loaded = loadedResult.getOrThrow()

    assertEquals(expected.world, loaded.world)
    assertEquals(expected.player, loaded.player)
    assertEquals(expected.player.traits, loaded.player.traits)
    assertEquals(expected.politicalProfile, loaded.politicalProfile)
    assertEquals(expected.countryState, loaded.countryState)
    assertEquals(expected.countryConfig.id, loaded.countryConfig.id)
    assertEquals(expected.allCountriesState, loaded.allCountriesState)
    assertEquals(expected.relationships, loaded.relationships)
    assertEquals(expected.educationHistory, loaded.educationHistory)
    assertEquals(expected.careerHistory, loaded.careerHistory)
    assertEquals(expected.parties, loaded.parties)
    assertEquals(expected.elections, loaded.elections)
    assertEquals(expected.electionCandidates, loaded.electionCandidates)
    assertEquals(expected.officeHolders, loaded.officeHolders)
    assertEquals(expected.bills, loaded.bills)
    assertEquals(expected.businesses, loaded.businesses)
    assertEquals(expected.properties, loaded.properties)
    assertEquals(expected.accounts, loaded.accounts)
    assertEquals(expected.loans, loaded.loans)
    assertEquals(expected.achievements.sortedBy { it.code }, loaded.achievements)
    assertEquals(expected.recentEvents.sortedByDescending { it.sequenceNo }, loaded.recentEvents)
    assertEquals(expected.recentEvents.size, loaded.totalEventCount)
    assertEquals(expected.recentNews.sortedWith(compareByDescending<NewsItem> { it.year }.thenByDescending { it.id }), loaded.recentNews)
    assertEquals(expected.socialPosts, loaded.socialPosts)
    assertEquals(expected.pendingEvent, loaded.pendingEvent)
    assertEquals(expected.triggeredEventIds, loaded.triggeredEventIds)
    assertEquals(expected.lastAgeUpDurationMs, loaded.lastAgeUpDurationMs)
  }

  @Test
  fun appendTickResultsAndSqlPaginationWorkAcross100PlusEventsAndNews() = runTest {
    val initial = buildRichSnapshot(slotId = "slot_paging")
    assertTrue(repository.createNewSave("slot_paging", "Paging Run", initial).isSuccess)

    val extraEvents = (1..100).map { offset ->
      val seq = 2L + offset
      LifeEventRecord(
        id = 100L + offset,
        sequenceNo = seq,
        year = 2032 + (offset / 4),
        month = ((offset - 1) % 12) + 1,
        day = ((offset - 1) % 28) + 1,
        category = if (offset % 2 == 0) EventCategory.CAREER else EventCategory.POLITICAL,
        title = "Milestone #$seq",
        description = "Generated life event sequence $seq",
        choiceMade = if (offset % 3 == 0) "Take Initiative" else null,
        deltaSummary = "+2 Reputation",
        isMajor = offset % 10 == 0,
        isPolitical = offset % 2 != 0,
        isNews = offset % 5 == 0,
      )
    }
    val extraNews = (1..35).map { idx ->
      NewsItem(
        id = 200L + idx,
        year = 2033 + (idx / 5),
        month = ((idx - 1) % 12) + 1,
        countryId = CountryIds.INDIA,
        category = "Economy",
        headline = "Bulletin #$idx",
        summary = "Economic update #$idx",
        impactTag = "+GDP",
      )
    }

    val updatedSnapshot = initial.copy(
      world = initial.world.copy(
        currentDate = SimDate(year = 2057, month = 6, day = 15),
        nextSequenceNo = 103L,
      ),
      player = initial.player.copy(
        cash = initial.player.cash + 500_000L,
        reputation = 92,
      ),
      politicalProfile = initial.politicalProfile.copy(
        publicApproval = 78,
        politicalInfluence = 64,
      ),
      countryState = initial.countryState.copy(gdpGrowthPct = 7.4),
      achievements = initial.achievements.map { ach ->
        if (ach.code == "FIRST_BILL") ach.copy(isUnlocked = true, unlockedYear = 2040) else ach
      },
      pendingEvent = null,
      triggeredEventIds = initial.triggeredEventIds + "EVT_CENTURY_BILL",
    )

    val appendResult = repository.appendTickResults(
      slotId = "slot_paging",
      snapshot = updatedSnapshot,
      newEvents = extraEvents,
      newNews = extraNews,
      createBackup = true,
    )
    assertTrue("appendTickResults failed: ${appendResult.exceptionOrNull()}", appendResult.isSuccess)

    // Snapshot load caps recentEvents at eventPageSize (30) and recentNews at 30 while reporting full totalEventCount.
    val loaded = repository.loadSnapshot("slot_paging", countryRepository, eventPageSize = 30).getOrThrow()
    assertEquals(102, loaded.totalEventCount)
    assertEquals(30, loaded.recentEvents.size)
    assertEquals(102L, loaded.recentEvents.first().sequenceNo)
    assertEquals(73L, loaded.recentEvents.last().sequenceNo)
    assertEquals(30, loaded.recentNews.size)
    assertEquals(initial.player.cash + 500_000L, loaded.player.cash)
    assertEquals(78, loaded.politicalProfile.publicApproval)
    assertEquals(7.4, loaded.countryState.gdpGrowthPct, 0.0001)
    assertTrue(loaded.achievements.first { it.code == "FIRST_BILL" }.isUnlocked)
    assertTrue(loaded.triggeredEventIds.contains("EVT_CENTURY_BILL"))
    assertNull(loaded.pendingEvent)

    // SQL pagination page=0, page=1, final page
    val page0 = repository.loadEventsPage("slot_paging", page = 0, pageSize = 40).getOrThrow()
    assertEquals(0, page0.page)
    assertEquals(40, page0.pageSize)
    assertEquals(102, page0.totalCount)
    assertTrue(page0.hasMore)
    assertEquals(40, page0.items.size)
    assertEquals(102L, page0.items.first().sequenceNo)
    assertEquals(63L, page0.items.last().sequenceNo)

    val page1 = repository.loadEventsPage("slot_paging", page = 1, pageSize = 40).getOrThrow()
    assertEquals(1, page1.page)
    assertEquals(102, page1.totalCount)
    assertTrue(page1.hasMore)
    assertEquals(40, page1.items.size)
    assertEquals(62L, page1.items.first().sequenceNo)
    assertEquals(23L, page1.items.last().sequenceNo)

    val page2 = repository.loadEventsPage("slot_paging", page = 2, pageSize = 40).getOrThrow()
    assertEquals(2, page2.page)
    assertEquals(102, page2.totalCount)
    assertFalse(page2.hasMore)
    assertEquals(22, page2.items.size)
    assertEquals(22L, page2.items.first().sequenceNo)
    assertEquals(1L, page2.items.last().sequenceNo)

    val newsPage0 = repository.loadNewsPage("slot_paging", page = 0, pageSize = 20).getOrThrow()
    val newsPage1 = repository.loadNewsPage("slot_paging", page = 1, pageSize = 20).getOrThrow()
    assertEquals(20, newsPage0.size)
    assertEquals(17, newsPage1.size) // 2 initial + 35 appended = 37 total

    // Saving loaded snapshot (with only 30 recentEvents in memory) must NOT delete older 72 events.
    assertTrue(repository.saveSnapshot(loaded, createBackup = false).isSuccess)
    val postSavePage = repository.loadEventsPage("slot_paging", page = 0, pageSize = 10).getOrThrow()
    assertEquals(102, postSavePage.totalCount)
  }

  @Test
  fun corruptPrimaryDatabaseAutomaticallyRecoversFromBackup() = runTest {
    val initial = buildRichSnapshot(slotId = "slot_recovery")
    assertTrue(repository.createNewSave("slot_recovery", "Resilient Save", initial).isSuccess)

    val dbFile = repository.slotDatabaseFile("slot_recovery")
    val bakFile = repository.slotBackupFile("slot_recovery")
    assertTrue(dbFile.exists())
    assertTrue(bakFile.exists())

    // Corrupt primary DB header & initial pages intentionally.
    RandomAccessFile(dbFile, "rw").use { raf ->
      raf.seek(0)
      raf.write("CORRUPTED_SQLITE_HEADER_BYTES_FOR_RECOVERY_TEST_0123456789".repeat(8).toByteArray())
    }

    val unhealthySummary = repository.listSaveSlots().single { it.slotId == "slot_recovery" }
    assertTrue(unhealthySummary.hasBackup)
    assertFalse("Corrupted primary DB must report isHealthy=false", unhealthySummary.isHealthy)

    // 1) Explicit verifyAndRecoverIfNeeded recovers from .bak
    val healthReport = repository.verifyAndRecoverIfNeeded("slot_recovery")
    assertTrue(healthReport.integrityOk)
    assertTrue(healthReport.backupExists)
    assertTrue(healthReport.recoveredFromBackup)
    assertEquals(SLOT_SCHEMA_VERSION, healthReport.schemaVersion)

    val recoveredAfterVerify = repository.loadSnapshot("slot_recovery", countryRepository).getOrThrow()
    assertEquals(initial.player, recoveredAfterVerify.player)

    // 2) Direct loadSnapshot on a newly corrupted primary DB also auto-recovers seamlessly
    RandomAccessFile(dbFile, "rw").use { raf ->
      raf.seek(0)
      raf.write("SECOND_CORRUPTION_TEST_PAYLOAD_".repeat(16).toByteArray())
    }
    val autoRecovered = repository.loadSnapshot("slot_recovery", countryRepository).getOrThrow()
    assertEquals(initial.world, autoRecovered.world)
    assertEquals(initial.player, autoRecovered.player)
    assertEquals(initial.politicalProfile, autoRecovered.politicalProfile)

    val healthyAgain = repository.listSaveSlots().single { it.slotId == "slot_recovery" }
    assertTrue(healthyAgain.isHealthy)

    // 3) Explicit restoreFromBackup rolls back an unbacked-up mutation to .bak state
    val unbackedMutation = autoRecovered.copy(
      player = autoRecovered.player.copy(cash = 999_999_999L),
    )
    assertTrue(repository.saveSnapshot(unbackedMutation, createBackup = false).isSuccess)
    val rolledBack = repository.restoreFromBackup("slot_recovery", countryRepository).getOrThrow()
    assertEquals(initial.player.cash, rolledBack.player.cash)
  }

  @Test
  fun deleteSaveSlotRemovesDatabaseBackupAndMasterEntry() = runTest {
    val snap1 = buildRichSnapshot(slotId = "slot_delete_1")
    val snap2 = buildRichSnapshot(slotId = "slot_delete_2")
    assertTrue(repository.createNewSave("slot_delete_1", "Delete Me", snap1).isSuccess)
    assertTrue(repository.createNewSave("slot_delete_2", "Keep Me", snap2).isSuccess)

    val db1 = repository.slotDatabaseFile("slot_delete_1")
    val bak1 = repository.slotBackupFile("slot_delete_1")
    assertTrue(db1.exists())
    assertTrue(bak1.exists())

    val deleteResult = repository.deleteSaveSlot("slot_delete_1")
    assertTrue("deleteSaveSlot failed: ${deleteResult.exceptionOrNull()}", deleteResult.isSuccess)

    assertFalse("Primary DB should be deleted", db1.exists())
    assertFalse("Backup DB should be deleted", bak1.exists())

    val remainingSlots = repository.listSaveSlots()
    assertEquals(1, remainingSlots.size)
    assertEquals("slot_delete_2", remainingSlots.single().slotId)

    val loadDeleted = repository.loadSnapshot("slot_delete_1", countryRepository)
    assertTrue("Loading deleted slot should fail", loadDeleted.isFailure)
  }

  @Test
  fun v1DatabaseMigratesCleanlyToV2PreservingExistingData() = runTest {
    val slotId = "slot_v1_migration"
    val dbFile = repository.slotDatabaseFile(slotId)
    val v1DdlStatements = listOf(
      """
      CREATE TABLE world_state (
        id INTEGER PRIMARY KEY NOT NULL CHECK (id = 1),
        save_slot_id TEXT NOT NULL,
        save_version INTEGER NOT NULL,
        seed INTEGER NOT NULL,
        rng_state0 INTEGER NOT NULL,
        rng_state1 INTEGER NOT NULL,
        current_year INTEGER NOT NULL,
        current_month INTEGER NOT NULL,
        current_day INTEGER NOT NULL,
        difficulty TEXT NOT NULL,
        scenario TEXT NOT NULL,
        player_character_id INTEGER NOT NULL,
        active_country_id TEXT NOT NULL,
        inflation_index REAL NOT NULL,
        global_gdp_growth_pct REAL NOT NULL,
        next_sequence_no INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE countries (
        country_id TEXT PRIMARY KEY NOT NULL,
        name TEXT NOT NULL DEFAULT '',
        flag_emoji TEXT NOT NULL DEFAULT '',
        system_name TEXT NOT NULL DEFAULT '',
        legislature_name TEXT NOT NULL DEFAULT '',
        currency_code TEXT NOT NULL DEFAULT '',
        currency_symbol TEXT NOT NULL DEFAULT '',
        config_version INTEGER NOT NULL DEFAULT 1,
        gdp_growth_pct REAL NOT NULL,
        inflation_pct REAL NOT NULL,
        unemployment_pct REAL NOT NULL,
        ruling_party_id TEXT,
        government_approval INTEGER NOT NULL,
        next_election_year INTEGER NOT NULL,
        diplomacy_score INTEGER NOT NULL,
        is_active INTEGER NOT NULL DEFAULT 0
      )
      """.trimIndent(),
      """
      CREATE TABLE regions (
        region_id TEXT PRIMARY KEY NOT NULL,
        country_id TEXT NOT NULL REFERENCES countries(country_id) ON DELETE CASCADE,
        name TEXT NOT NULL,
        division_type TEXT NOT NULL,
        population_millions REAL NOT NULL,
        prosperity_index REAL NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE cities (
        city_id TEXT PRIMARY KEY NOT NULL,
        region_id TEXT NOT NULL REFERENCES regions(region_id) ON DELETE CASCADE,
        country_id TEXT NOT NULL REFERENCES countries(country_id) ON DELETE CASCADE,
        name TEXT NOT NULL,
        cost_of_living_index REAL NOT NULL,
        job_market_index REAL NOT NULL,
        crime_index REAL NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE characters (
        id INTEGER PRIMARY KEY NOT NULL,
        is_player INTEGER NOT NULL,
        full_name TEXT NOT NULL,
        gender TEXT NOT NULL,
        birth_year INTEGER NOT NULL,
        birth_month INTEGER NOT NULL,
        birth_day INTEGER NOT NULL,
        death_year INTEGER,
        is_alive INTEGER NOT NULL,
        country_id TEXT NOT NULL,
        city_id TEXT NOT NULL,
        background_tier TEXT NOT NULL,
        family_background_label TEXT NOT NULL,
        trait_ambition INTEGER NOT NULL,
        trait_intelligence INTEGER NOT NULL,
        trait_creativity INTEGER NOT NULL,
        trait_discipline INTEGER NOT NULL,
        trait_charisma INTEGER NOT NULL,
        trait_empathy INTEGER NOT NULL,
        trait_sociability INTEGER NOT NULL,
        trait_risk_tolerance INTEGER NOT NULL,
        trait_patience INTEGER NOT NULL,
        health INTEGER NOT NULL,
        happiness INTEGER NOT NULL,
        looks INTEGER NOT NULL,
        reputation INTEGER NOT NULL,
        karma INTEGER NOT NULL,
        stress INTEGER NOT NULL,
        cash INTEGER NOT NULL,
        savings INTEGER NOT NULL,
        debt INTEGER NOT NULL,
        retirement_savings INTEGER NOT NULL,
        monthly_income INTEGER NOT NULL,
        monthly_expenses INTEGER NOT NULL,
        marital_status TEXT NOT NULL,
        education_stage TEXT NOT NULL,
        education_description TEXT NOT NULL,
        occupation_id TEXT,
        occupation_title TEXT NOT NULL,
        employer_name TEXT NOT NULL,
        career_level INTEGER NOT NULL,
        job_performance INTEGER NOT NULL,
        work_experience_years INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE political_profiles (
        character_id INTEGER PRIMARY KEY NOT NULL REFERENCES characters(id) ON DELETE CASCADE,
        political_influence INTEGER NOT NULL,
        public_trust INTEGER NOT NULL,
        political_reputation INTEGER NOT NULL,
        party_id TEXT,
        party_loyalty INTEGER NOT NULL,
        public_approval INTEGER NOT NULL,
        political_connections INTEGER NOT NULL,
        political_experience INTEGER NOT NULL,
        campaign_experience INTEGER NOT NULL,
        current_office_id TEXT,
        current_office_title TEXT,
        office_start_year INTEGER,
        office_term_end_year INTEGER,
        is_party_leader INTEGER NOT NULL,
        ideology_economic INTEGER NOT NULL,
        ideology_social INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE relationships (
        id INTEGER PRIMARY KEY NOT NULL,
        source_char_id INTEGER NOT NULL,
        target_char_id INTEGER NOT NULL,
        target_name TEXT NOT NULL,
        target_age INTEGER NOT NULL,
        target_occupation TEXT NOT NULL,
        relation_type TEXT NOT NULL,
        closeness INTEGER NOT NULL,
        trust INTEGER NOT NULL,
        romance INTEGER NOT NULL,
        drama INTEGER NOT NULL,
        started_year INTEGER NOT NULL,
        is_active INTEGER NOT NULL,
        target_alive INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE education_records (
        id INTEGER PRIMARY KEY NOT NULL,
        character_id INTEGER NOT NULL,
        stage TEXT NOT NULL,
        institution_name TEXT NOT NULL,
        field_of_study TEXT NOT NULL,
        start_year INTEGER NOT NULL,
        end_year INTEGER,
        gpa REAL NOT NULL,
        scholarship_pct INTEGER NOT NULL,
        completed INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE career_history (
        id INTEGER PRIMARY KEY NOT NULL,
        character_id INTEGER NOT NULL,
        profession_id TEXT NOT NULL,
        title TEXT NOT NULL,
        employer_name TEXT NOT NULL,
        sector TEXT NOT NULL,
        start_year INTEGER NOT NULL,
        end_year INTEGER,
        annual_salary INTEGER NOT NULL,
        is_freelance INTEGER NOT NULL,
        is_current INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE political_parties (
        id TEXT PRIMARY KEY NOT NULL,
        country_id TEXT NOT NULL,
        name TEXT NOT NULL,
        short_code TEXT NOT NULL,
        founded_year INTEGER NOT NULL,
        ideology_economic INTEGER NOT NULL,
        ideology_social INTEGER NOT NULL,
        leader_char_id INTEGER,
        leader_name TEXT NOT NULL,
        popularity_pct REAL NOT NULL,
        treasury INTEGER NOT NULL,
        seats_national INTEGER NOT NULL,
        seats_regional INTEGER NOT NULL,
        is_ruling INTEGER NOT NULL,
        coalition_id TEXT,
        factions_summary TEXT NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE elections (
        id INTEGER PRIMARY KEY NOT NULL,
        country_id TEXT NOT NULL,
        region_id TEXT,
        office_type_id TEXT NOT NULL,
        election_year INTEGER NOT NULL,
        status TEXT NOT NULL,
        turnout_pct REAL NOT NULL,
        winner_char_id INTEGER,
        winning_party_id TEXT,
        coalition_formed TEXT
      )
      """.trimIndent(),
      """
      CREATE TABLE election_candidates (
        id INTEGER PRIMARY KEY NOT NULL,
        election_id INTEGER NOT NULL,
        character_id INTEGER NOT NULL,
        candidate_name TEXT NOT NULL,
        party_id TEXT,
        campaign_budget INTEGER NOT NULL,
        poll_share_pct REAL NOT NULL,
        debate_score INTEGER NOT NULL,
        media_coverage INTEGER NOT NULL,
        votes_received INTEGER NOT NULL,
        is_winner INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE government_offices (
        id INTEGER PRIMARY KEY NOT NULL,
        country_id TEXT NOT NULL,
        region_id TEXT,
        office_type_id TEXT NOT NULL,
        office_title TEXT NOT NULL,
        holder_char_id INTEGER NOT NULL,
        holder_name TEXT NOT NULL,
        party_id TEXT,
        term_start_year INTEGER NOT NULL,
        term_end_year INTEGER NOT NULL,
        approval_rating INTEGER NOT NULL,
        is_appointed INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE legislature_bills (
        id INTEGER PRIMARY KEY NOT NULL,
        country_id TEXT NOT NULL,
        title TEXT NOT NULL,
        category TEXT NOT NULL,
        sponsor_char_id INTEGER NOT NULL,
        sponsoring_party_id TEXT,
        proposed_year INTEGER NOT NULL,
        status TEXT NOT NULL,
        votes_for INTEGER NOT NULL,
        votes_against INTEGER NOT NULL,
        fiscal_impact INTEGER NOT NULL,
        approval_impact INTEGER NOT NULL,
        summary TEXT NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE businesses (
        id INTEGER PRIMARY KEY NOT NULL,
        owner_char_id INTEGER NOT NULL,
        name TEXT NOT NULL,
        sector TEXT NOT NULL,
        country_id TEXT NOT NULL,
        city_id TEXT NOT NULL,
        founded_year INTEGER NOT NULL,
        ownership_pct REAL NOT NULL,
        total_shares INTEGER NOT NULL,
        valuation INTEGER NOT NULL,
        cash_reserve INTEGER NOT NULL,
        quarterly_revenue INTEGER NOT NULL,
        quarterly_expenses INTEGER NOT NULL,
        quarterly_profit INTEGER NOT NULL,
        debt INTEGER NOT NULL,
        employees_count INTEGER NOT NULL,
        branches_count INTEGER NOT NULL,
        reputation INTEGER NOT NULL,
        status TEXT NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE properties (
        id INTEGER PRIMARY KEY NOT NULL,
        owner_char_id INTEGER NOT NULL,
        country_id TEXT NOT NULL,
        city_id TEXT NOT NULL,
        property_type TEXT NOT NULL,
        title TEXT NOT NULL,
        purchase_price INTEGER NOT NULL,
        current_value INTEGER NOT NULL,
        mortgage_remaining INTEGER NOT NULL,
        monthly_payment INTEGER NOT NULL,
        monthly_rent_income INTEGER NOT NULL,
        condition_pct INTEGER NOT NULL,
        purchased_year INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE financial_accounts (
        id INTEGER PRIMARY KEY NOT NULL,
        character_id INTEGER NOT NULL,
        account_type TEXT NOT NULL,
        institution_name TEXT NOT NULL,
        balance INTEGER NOT NULL,
        interest_rate_pct REAL NOT NULL,
        monthly_contribution INTEGER NOT NULL,
        opened_year INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE loans (
        id INTEGER PRIMARY KEY NOT NULL,
        character_id INTEGER NOT NULL,
        loan_type TEXT NOT NULL,
        principal INTEGER NOT NULL,
        remaining_balance INTEGER NOT NULL,
        annual_interest_rate_pct REAL NOT NULL,
        monthly_payment INTEGER NOT NULL,
        remaining_months INTEGER NOT NULL,
        originated_year INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE life_events (
        id INTEGER PRIMARY KEY NOT NULL,
        sequence_no INTEGER NOT NULL,
        year INTEGER NOT NULL,
        month INTEGER NOT NULL,
        day INTEGER NOT NULL,
        category TEXT NOT NULL,
        title TEXT NOT NULL,
        description TEXT NOT NULL,
        choice_made TEXT,
        delta_summary TEXT NOT NULL,
        is_major INTEGER NOT NULL,
        is_political INTEGER NOT NULL,
        is_news INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE news_items (
        id INTEGER PRIMARY KEY NOT NULL,
        year INTEGER NOT NULL,
        month INTEGER NOT NULL,
        country_id TEXT NOT NULL,
        category TEXT NOT NULL,
        headline TEXT NOT NULL,
        summary TEXT NOT NULL,
        impact_tag TEXT NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE social_posts (
        id INTEGER PRIMARY KEY NOT NULL,
        author_char_id INTEGER NOT NULL,
        author_name TEXT NOT NULL,
        handle TEXT NOT NULL,
        year INTEGER NOT NULL,
        month INTEGER NOT NULL,
        content TEXT NOT NULL,
        likes INTEGER NOT NULL,
        reposts INTEGER NOT NULL,
        is_player_post INTEGER NOT NULL
      )
      """.trimIndent(),
      """
      CREATE TABLE achievements (
        code TEXT PRIMARY KEY NOT NULL,
        title TEXT NOT NULL,
        description TEXT NOT NULL,
        category TEXT NOT NULL,
        unlocked_year INTEGER,
        is_unlocked INTEGER NOT NULL
      )
      """.trimIndent(),
      "CREATE TABLE triggered_events (event_id TEXT PRIMARY KEY NOT NULL)",
      "CREATE TABLE meta_info (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
    )

    BundledSQLiteDriver().openAndUse(dbFile.absolutePath, enableWal = false) { conn ->
      v1DdlStatements.forEach { ddl -> conn.execSQL(ddl) }
      conn.execSQL(
        """
        INSERT INTO world_state (
          id, save_slot_id, save_version, seed, rng_state0, rng_state1,
          current_year, current_month, current_day, difficulty, scenario,
          player_character_id, active_country_id, inflation_index, global_gdp_growth_pct, next_sequence_no
        ) VALUES (
          1, '$slotId', 1, 424242, 111, 222,
          2029, 7, 19, 'REALISTIC', 'SCHOLAR',
          1, 'IN', 1.12, 3.1, 3
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO countries (
          country_id, name, flag_emoji, system_name, legislature_name,
          currency_code, currency_symbol, config_version,
          gdp_growth_pct, inflation_pct, unemployment_pct,
          ruling_party_id, government_approval, next_election_year, diplomacy_score, is_active
        ) VALUES (
          'IN', 'India', '🌐', 'Parliamentary Republic', 'National Assembly',
          'INR', '₹', 1,
          6.5, 4.4, 5.2,
          'IN_CIVIC', 61, 2034, 72, 1
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO regions (region_id, country_id, name, division_type, population_millions, prosperity_index)
        VALUES ('IN_MH', 'IN', 'Maharashtra', 'State', 120.0, 1.15)
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO cities (city_id, region_id, country_id, name, cost_of_living_index, job_market_index, crime_index)
        VALUES ('IN_MUM', 'IN_MH', 'IN', 'Mumbai', 1.2, 1.3, 0.35)
        """.trimIndent(),
      )
      conn.execSQL(
        """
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
          1, 1, 'Vikram Rao', 'MALE', 1998, 3, 21,
          NULL, 1, 'IN', 'IN_MUM', 'MIDDLE_CLASS', 'Service Family',
          78, 86, 70, 81, 69, 64, 60, 58, 72,
          90, 79, 71, 74, 80, 26,
          450000, 300000, 20000, 100000, 95000, 40000,
          'SINGLE', 'UNIVERSITY', 'B.Tech Computer Science',
          'ENG_SWE', 'Software Engineer', 'Deccan Soft', 3, 86, 6
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO political_profiles (
          character_id, political_influence, public_trust, political_reputation,
          party_id, party_loyalty, public_approval, political_connections,
          political_experience, campaign_experience, current_office_id, current_office_title,
          office_start_year, office_term_end_year, is_party_leader, ideology_economic, ideology_social
        ) VALUES (1, 10, 52, 54, NULL, 0, 50, 8, 0, 0, NULL, NULL, NULL, NULL, 0, 50, 55)
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO life_events (
          id, sequence_no, year, month, day, category, title, description,
          choice_made, delta_summary, is_major, is_political, is_news
        ) VALUES
          (1, 1, 2020, 6, 15, 'EDUCATION', 'Graduated University', 'Earned engineering degree with honors.', 'Accept Honors', '+6 Intelligence', 1, 0, 0),
          (2, 2, 2024, 9, 1, 'CAREER', 'Promoted to Senior Role', 'Led backend migration project.', NULL, '+15000 Income', 1, 0, 0)
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO meta_info (key, value) VALUES
          ('slot_schema_version', '1'),
          ('slot_id', '$slotId'),
          ('slot_name', 'Legacy V1 Slot'),
          ('active_country_id', 'IN')
        """.trimIndent(),
      )
      conn.setUserVersion(1)
      assertFalse(conn.tableExists("exam_records"))
      assertFalse(conn.columnExists("countries", "macro_cycle"))
    }

    val loadedResult = repository.loadSnapshot(slotId, countryRepository)
    assertTrue("Migration loadSnapshot failed: ${loadedResult.exceptionOrNull()}", loadedResult.isSuccess)
    val loaded = loadedResult.getOrThrow()

    assertEquals(424242L, loaded.world.seed)
    assertEquals(SimDate(2029, 7, 19), loaded.world.currentDate)
    assertEquals(StartingScenario.SCHOLAR, loaded.world.scenario)
    assertEquals("Vikram Rao", loaded.player.fullName)
    assertEquals(450_000L, loaded.player.cash)
    assertEquals("Software Engineer", loaded.player.occupationTitle)
    assertEquals(6.5, loaded.countryState.gdpGrowthPct, 0.0001)
    assertEquals(MacroCycle.STEADY, loaded.countryState.macroCycle)
    assertEquals(0.0, loaded.countryState.populationMillions, 0.0001)
    assertEquals(70, loaded.countryState.healthcareIndex)
    assertEquals(70, loaded.countryState.educationIndex)
    assertEquals(2, loaded.totalEventCount)
    assertEquals(listOf("Promoted to Senior Role", "Graduated University"), loaded.recentEvents.map { it.title })

    BundledSQLiteDriver().openAndUse(dbFile.absolutePath, enableWal = false) { conn ->
      assertEquals(SLOT_SCHEMA_VERSION, conn.userVersion())
      assertEquals(SLOT_SCHEMA_VERSION.toString(), SlotTablePersistence.readMetaValue(conn, LifeverseSchema.META_KEY_SCHEMA_VERSION))
      assertTrue(conn.columnExists("countries", "macro_cycle"))
      assertTrue(conn.columnExists("countries", "population_millions"))
      assertTrue(conn.columnExists("countries", "healthcare_index"))
      assertTrue(conn.columnExists("countries", "education_index"))
      assertTrue(conn.columnExists("businesses", "wage_per_employee_annual"))
      assertTrue(conn.tableExists("exam_records"))
      assertTrue(conn.tableExists("npc_details"))
      assertTrue(conn.tableExists("diplomacy_relations"))
      assertTrue(conn.tableExists("buyout_offers"))
      assertTrue(conn.tableExists("governance_rules"))
      assertTrue(conn.tableExists("public_enterprises"))
    }

    val postMigrationHealth = repository.verifyAndRecoverIfNeeded(slotId)
    assertTrue(postMigrationHealth.integrityOk)
    assertEquals(SLOT_SCHEMA_VERSION, postMigrationHealth.schemaVersion)

    val newV2Event = LifeEventRecord(
      id = 3L,
      sequenceNo = 3L,
      year = 2030,
      month = 2,
      day = 10,
      category = EventCategory.CAREER,
      title = "Cleared Licensing Exam",
      description = "Passed international licensing exam.",
      choiceMade = null,
      deltaSummary = "+10 Reputation",
      isMajor = true,
    )
    val migratedMutation = loaded.copy(
      world = loaded.world.copy(currentDate = SimDate(2030, 2, 10), nextSequenceNo = 4L),
      countryState = loaded.countryState.copy(
        macroCycle = MacroCycle.EXPANSION,
        populationMillions = 1428.6,
        healthcareIndex = 74,
        educationIndex = 78,
      ),
      examRecords = listOf(
        ExamRecord(
          id = 1L,
          characterId = 1L,
          examId = "USMLE",
          examCode = "USMLE",
          examName = "United States Medical Licensing Exam",
          targetCountryId = CountryIds.UNITED_STATES,
          prepLevel = 92,
          attempts = 1,
          bestScore = 252,
          passed = true,
          passedYear = 2030,
        ),
      ),
      npcDetails = listOf(
        NpcDetail(
          characterId = 20L,
          fullName = "Ananya Verma",
          gender = Gender.FEMALE,
          birthYear = 1999,
          age = 31,
          isAlive = true,
          countryId = CountryIds.INDIA,
          cityId = "IN_MUM",
          occupationTitle = "Resident Doctor",
          annualIncome = 1_400_000L,
          netWorth = 950_000L,
          maritalStatus = MaritalStatus.SINGLE,
          lifeGoal = "Lead public health research",
          personalitySummary = "Focused and empathetic",
          lastLifeUpdate = "Started fellowship in Mumbai",
        ),
      ),
      diplomacyRelations = listOf(
        DiplomacyRelation(
          countryAId = CountryIds.INDIA,
          countryBId = CountryIds.UNITED_STATES,
          tradeOpennessScore = 76,
          visaEaseScore = 62,
          diplomaticStanding = 81,
          summary = "Strong technology and academic corridor",
        ),
      ),
      pendingBuyoutOffers = listOf(
        BuyoutOffer(
          businessId = 500L,
          businessName = "Deccan AI Tools",
          buyerName = "Indus Ventures",
          offerAmount = 8_500_000L,
          expiresYear = 2032,
        ),
      ),
    )

    val appendResult = repository.appendTickResults(
      slotId = slotId,
      snapshot = migratedMutation,
      newEvents = listOf(newV2Event),
      newNews = emptyList(),
      createBackup = true,
    )
    assertTrue("appendTickResults on migrated DB failed: ${appendResult.exceptionOrNull()}", appendResult.isSuccess)

    val reloaded = repository.loadSnapshot(slotId, countryRepository).getOrThrow()
    assertEquals(3, reloaded.totalEventCount)
    assertEquals(MacroCycle.EXPANSION, reloaded.countryState.macroCycle)
    assertEquals(1428.6, reloaded.countryState.populationMillions, 0.0001)
    assertEquals(74, reloaded.countryState.healthcareIndex)
    assertEquals(78, reloaded.countryState.educationIndex)
    assertEquals(migratedMutation.examRecords, reloaded.examRecords)
    assertEquals(migratedMutation.npcDetails, reloaded.npcDetails)
    assertEquals(migratedMutation.diplomacyRelations, reloaded.diplomacyRelations)
    assertEquals(migratedMutation.pendingBuyoutOffers, reloaded.pendingBuyoutOffers)
  }

  @Test
  fun stage3And5EntitiesRoundTripCorrectly() = runTest {
    val slotId = "slot_stage3_5"
    val base = buildRichSnapshot(slotId = slotId)

    val indiaExpanded = base.countryState.copy(
      macroCycle = MacroCycle.EXPANSION,
      populationMillions = 1440.5,
      healthcareIndex = 79,
      educationIndex = 83,
    )
    val usRecession = CountryRuntimeState(
      countryId = CountryIds.UNITED_STATES,
      gdpGrowthPct = -0.8,
      inflationPct = 3.2,
      unemploymentPct = 6.1,
      rulingPartyId = "US_PROGRESS",
      governmentApproval = 43,
      nextElectionYear = 2036,
      diplomacyScore = 71,
      macroCycle = MacroCycle.RECESSION,
      populationMillions = 335.2,
      healthcareIndex = 84,
      educationIndex = 88,
    )

    val initialExams = listOf(
      ExamRecord(
        id = 1L,
        characterId = 1L,
        examId = "USMLE_ALL",
        examCode = "USMLE",
        examName = "USMLE Step 1 & 2",
        targetCountryId = CountryIds.UNITED_STATES,
        prepLevel = 95,
        attempts = 1,
        bestScore = 261,
        passed = true,
        passedYear = 2031,
      ),
      ExamRecord(
        id = 2L,
        characterId = 1L,
        examId = "PLAB_UK",
        examCode = "PLAB",
        examName = "PLAB Medical Licensing",
        targetCountryId = CountryIds.UNITED_KINGDOM,
        prepLevel = 68,
        attempts = 1,
        bestScore = 64,
        passed = false,
        passedYear = null,
      ),
      ExamRecord(
        id = 3L,
        characterId = 1L,
        examId = "AMC_AU",
        examCode = "AMC",
        examName = "Australian Medical Council Exam",
        targetCountryId = CountryIds.AUSTRALIA,
        prepLevel = 88,
        attempts = 2,
        bestScore = 81,
        passed = true,
        passedYear = 2032,
      ),
    )

    val initialNpcs = listOf(
      NpcDetail(
        characterId = 2L,
        fullName = "Kavya Nair",
        gender = Gender.FEMALE,
        birthYear = 2001,
        age = 31,
        isAlive = true,
        countryId = CountryIds.INDIA,
        cityId = "IN_MUM",
        occupationTitle = "Product Designer",
        annualIncome = 1_800_000L,
        netWorth = 2_600_000L,
        maritalStatus = MaritalStatus.MARRIED,
        lifeGoal = "Found an industrial design studio",
        personalitySummary = "Creative, calm, high empathy",
        lastLifeUpdate = "Won design award in Mumbai",
      ),
      NpcDetail(
        characterId = 3L,
        fullName = "Dr. Marcus Vance",
        gender = Gender.MALE,
        birthYear = 1972,
        age = 60,
        isAlive = false,
        countryId = CountryIds.UNITED_STATES,
        cityId = "US_SF",
        occupationTitle = "Chief Surgeon",
        annualIncome = 0L,
        netWorth = 4_200_000L,
        maritalStatus = MaritalStatus.WIDOWED,
        lifeGoal = "Mentor international medical fellows",
        personalitySummary = "Disciplined mentor and researcher",
        lastLifeUpdate = "Retired after 32 years of practice",
      ),
    )

    val initialDiplomacy = listOf(
      DiplomacyRelation(
        countryAId = CountryIds.INDIA,
        countryBId = CountryIds.UNITED_KINGDOM,
        tradeOpennessScore = 74,
        visaEaseScore = 69,
        diplomaticStanding = 78,
        summary = "Mutual healthcare and fintech talent corridor",
      ),
      DiplomacyRelation(
        countryAId = CountryIds.INDIA,
        countryBId = CountryIds.UNITED_STATES,
        tradeOpennessScore = 82,
        visaEaseScore = 64,
        diplomaticStanding = 85,
        summary = "Expanding enterprise software and research treaty",
      ),
    )

    val initialOffers = listOf(
      BuyoutOffer(
        businessId = 80L,
        businessName = "Konkan Cloud Systems",
        buyerName = "Pacific Cloud Holdings",
        offerAmount = 22_500_000L,
        expiresYear = 2034,
      ),
    )

    val initialBusinesses = base.businesses + BusinessRecord(
      id = 81L,
      ownerCharId = 1L,
      name = "Sahyadri Diagnostics",
      sector = BusinessSector.HEALTHCARE,
      countryId = CountryIds.INDIA,
      cityId = "IN_MUM",
      foundedYear = 2031,
      ownershipPct = 100.0,
      totalShares = 50_000L,
      valuation = 6_400_000L,
      cashReserve = 900_000L,
      quarterlyRevenue = 1_450_000L,
      quarterlyExpenses = 980_000L,
      quarterlyProfit = 470_000L,
      debt = 120_000L,
      employeesCount = 14,
      branchesCount = 1,
      reputation = 79,
      status = "ACTIVE",
    )

    val initialProperties = base.properties + PropertyRecord(
      id = 91L,
      ownerCharId = 1L,
      countryId = CountryIds.UNITED_STATES,
      cityId = "US_SF",
      propertyType = "Townhouse",
      title = "Sunset District Duplex",
      purchasePrice = 1_200_000L,
      currentValue = 1_310_000L,
      mortgageRemaining = 780_000L,
      monthlyPayment = 5_400L,
      monthlyRentIncome = 6_200L,
      conditionPct = 91,
      purchasedYear = 2031,
    )

    val initialAccounts = base.accounts + FinancialAccount(
      id = 101L,
      characterId = 1L,
      accountType = "High-Yield Reserve",
      institutionName = "Pacific Horizon Bank",
      balance = 450_000L,
      interestRatePct = 4.9,
      monthlyContribution = 12_000L,
      openedYear = 2030,
    )

    val initialLoans = base.loans + LoanRecord(
      id = 111L,
      characterId = 1L,
      loanType = "Clinic Equipment Loan",
      principal = 600_000L,
      remainingBalance = 480_000L,
      annualInterestRatePct = 7.8,
      monthlyPayment = 18_500L,
      remainingMonths = 30,
      originatedYear = 2031,
    )

    val initialSnapshot = base.copy(
      countryState = indiaExpanded,
      allCountriesState = listOf(indiaExpanded, usRecession),
      businesses = initialBusinesses,
      properties = initialProperties,
      accounts = initialAccounts,
      loans = initialLoans,
      examRecords = initialExams,
      npcDetails = initialNpcs,
      diplomacyRelations = initialDiplomacy,
      pendingBuyoutOffers = initialOffers,
    )

    assertTrue(repository.createNewSave(slotId, "Stage 3 & 5", initialSnapshot).isSuccess)
    val loadedInitial = repository.loadSnapshot(slotId, countryRepository).getOrThrow()

    assertEquals(indiaExpanded, loadedInitial.countryState)
    assertEquals(listOf(indiaExpanded, usRecession), loadedInitial.allCountriesState)
    assertEquals(initialExams, loadedInitial.examRecords)
    assertEquals(initialNpcs, loadedInitial.npcDetails)
    assertEquals(initialDiplomacy, loadedInitial.diplomacyRelations)
    assertEquals(initialOffers, loadedInitial.pendingBuyoutOffers)
    assertEquals(initialBusinesses, loadedInitial.businesses)
    assertEquals(initialProperties, loadedInitial.properties)
    assertEquals(initialAccounts, loadedInitial.accounts)
    assertEquals(initialLoans, loadedInitial.loans)
    assertEquals(base.socialPosts, loadedInitial.socialPosts)

    // Mutate all Stage 3 & Stage 5 collections in appendTickResults and append ONLY a new social post.
    val newSocialPost = SocialPost(
      id = 121L,
      authorCharId = 2L,
      authorName = "Kavya Nair",
      handle = "@kavya_design",
      year = 2033,
      month = 4,
      content = "Celebrating PLAB pass and a major buyout bid!",
      likes = 689,
      reposts = 104,
      isPlayerPost = false,
    )
    val mutatedSnapshot = loadedInitial.copy(
      world = loadedInitial.world.copy(
        currentDate = SimDate(year = 2033, month = 4, day = 10),
        nextSequenceNo = 4L,
      ),
      countryState = indiaExpanded.copy(macroCycle = MacroCycle.SLOWDOWN, healthcareIndex = 82),
      allCountriesState = listOf(
        indiaExpanded.copy(macroCycle = MacroCycle.SLOWDOWN, healthcareIndex = 82),
        usRecession.copy(macroCycle = MacroCycle.STEADY, gdpGrowthPct = 1.9),
      ),
      relationships = loadedInitial.relationships.map { it.copy(closeness = 98, targetAge = 32) },
      npcDetails = loadedInitial.npcDetails.map { npc ->
        if (npc.characterId == 2L) npc.copy(age = 32, netWorth = 3_150_000L, lastLifeUpdate = "Opened studio")
        else npc
      },
      educationHistory = loadedInitial.educationHistory + EducationRecord(
        id = 21L,
        characterId = 1L,
        stage = EducationStage.DOCTORATE,
        institutionName = "Global Health Institute",
        fieldOfStudy = "Medical Informatics",
        startYear = 2032,
        endYear = null,
        gpa = 3.95,
        scholarshipPct = 75,
        completed = false,
      ),
      careerHistory = loadedInitial.careerHistory + CareerRecord(
        id = 31L,
        characterId = 1L,
        professionId = "MED_DIR",
        title = "Clinical Systems Director",
        employerName = "Sahyadri Diagnostics",
        sector = "Medicine & Healthcare",
        startYear = 2033,
        endYear = null,
        annualSalary = 3_100_000L,
        isFreelance = false,
        isCurrent = true,
      ),
      examRecords = loadedInitial.examRecords.map { exam ->
        if (exam.examCode == "PLAB") exam.copy(prepLevel = 91, attempts = 2, bestScore = 85, passed = true, passedYear = 2033)
        else exam
      },
      businesses = loadedInitial.businesses.map { biz ->
        if (biz.id == 80L) biz.copy(valuation = 24_000_000L, branchesCount = 4, quarterlyProfit = 1_650_000L)
        else biz
      },
      properties = loadedInitial.properties.map { prop ->
        if (prop.id == 90L) prop.copy(mortgageRemaining = 2_600_000L, currentValue = 12_100_000L)
        else prop
      },
      accounts = loadedInitial.accounts.map { acc ->
        if (acc.id == 100L) acc.copy(balance = 1_120_000L)
        else acc
      },
      loans = loadedInitial.loans.map { loan ->
        if (loan.id == 110L) loan.copy(remainingBalance = 65_000L, remainingMonths = 5)
        else loan
      },
      diplomacyRelations = loadedInitial.diplomacyRelations.map { rel ->
        if (rel.countryBId == CountryIds.UNITED_KINGDOM) rel.copy(visaEaseScore = 81, diplomaticStanding = 86)
        else rel
      },
      pendingBuyoutOffers = listOf(
        BuyoutOffer(
          businessId = 81L,
          businessName = "Sahyadri Diagnostics",
          buyerName = "Apollo MedGroup",
          offerAmount = 9_200_000L,
          expiresYear = 2035,
        ),
      ),
      // Deliberately pass only the newly generated post to verify writeTickDelta appends without wiping old posts.
      socialPosts = listOf(newSocialPost),
    )

    val tickEvent = LifeEventRecord(
      id = 3L,
      sequenceNo = 3L,
      year = 2033,
      month = 4,
      day = 10,
      category = EventCategory.CAREER,
      title = "Passed PLAB & Expanded Ventures",
      description = "Completed PLAB licensing and received a new buyout bid.",
      choiceMade = null,
      deltaSummary = "+12 Reputation",
      isMajor = true,
    )
    val tickResult = repository.appendTickResults(
      slotId = slotId,
      snapshot = mutatedSnapshot,
      newEvents = listOf(tickEvent),
      newNews = emptyList(),
      createBackup = true,
    )
    assertTrue("appendTickResults failed: ${tickResult.exceptionOrNull()}", tickResult.isSuccess)

    val loadedMutated = repository.loadSnapshot(slotId, countryRepository).getOrThrow()
    assertEquals(MacroCycle.SLOWDOWN, loadedMutated.countryState.macroCycle)
    assertEquals(82, loadedMutated.countryState.healthcareIndex)
    assertEquals(MacroCycle.STEADY, loadedMutated.allCountriesState.first { it.countryId == CountryIds.UNITED_STATES }.macroCycle)
    assertEquals(98, loadedMutated.relationships.single().closeness)
    assertEquals("Opened studio", loadedMutated.npcDetails.first { it.characterId == 2L }.lastLifeUpdate)
    assertEquals(2, loadedMutated.educationHistory.size)
    assertEquals(2, loadedMutated.careerHistory.size)
    assertTrue(loadedMutated.examRecords.first { it.examCode == "PLAB" }.passed)
    assertEquals(2033, loadedMutated.examRecords.first { it.examCode == "PLAB" }.passedYear)
    assertEquals(24_000_000L, loadedMutated.businesses.first { it.id == 80L }.valuation)
    assertEquals(2_600_000L, loadedMutated.properties.first { it.id == 90L }.mortgageRemaining)
    assertEquals(1_120_000L, loadedMutated.accounts.first { it.id == 100L }.balance)
    assertEquals(65_000L, loadedMutated.loans.first { it.id == 110L }.remainingBalance)
    assertEquals(81, loadedMutated.diplomacyRelations.first { it.countryBId == CountryIds.UNITED_KINGDOM }.visaEaseScore)
    assertEquals(mutatedSnapshot.pendingBuyoutOffers, loadedMutated.pendingBuyoutOffers)
    assertEquals(2, loadedMutated.socialPosts.size)
    assertEquals(listOf(121L, 120L), loadedMutated.socialPosts.map { it.id })
  }

  @Test
  fun v2DatabaseMigratesCleanlyToV3PreservingExistingData() = runTest {
    val slotId = "slot_v2_migration"
    val dbFile = repository.slotDatabaseFile(slotId)
    val stripBusinessV3ColsRegex = Regex(""",\s*wage_per_employee_annual.*?subsidy_received_total[^)\n]*""", RegexOption.DOT_MATCHES_ALL)
    val v2Statements = LifeverseSchema.slotDdlStatements
      .dropLast(
        Stage4PoliticalEconomyPersistence.v3TableDdlStatements.size +
          Stage6ExpansionPersistence.v4TableDdlStatements.size,
      )
      .map { ddl ->
        if (ddl.contains("CREATE TABLE IF NOT EXISTS businesses")) {
          stripBusinessV3ColsRegex.replace(ddl, "")
        } else {
          ddl
        }
      }

    BundledSQLiteDriver().openAndUse(dbFile.absolutePath, enableWal = false) { conn ->
      v2Statements.forEach { ddl -> conn.execSQL(ddl) }
      conn.execSQL(
        """
        INSERT INTO world_state (
          id, save_slot_id, save_version, seed, rng_state0, rng_state1,
          current_year, current_month, current_day, difficulty, scenario,
          player_character_id, active_country_id, inflation_index, global_gdp_growth_pct, next_sequence_no
        ) VALUES (
          1, '$slotId', 1, 778899, 10, 20,
          2032, 8, 15, 'BALANCED', 'CIVIC_LEADER',
          1, 'IN', 1.15, 3.2, 2
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO countries (
          country_id, name, flag_emoji, system_name, legislature_name,
          currency_code, currency_symbol, config_version,
          gdp_growth_pct, inflation_pct, unemployment_pct,
          ruling_party_id, government_approval, next_election_year, diplomacy_score, is_active,
          macro_cycle, population_millions, healthcare_index, education_index
        ) VALUES (
          'IN', 'India', '🌐', 'Parliamentary Republic', 'National Assembly',
          'INR', '₹', 1,
          6.8, 4.1, 4.9,
          'IN_CIVIC', 64, 2034, 75, 1,
          'EXPANSION', 1425.0, 74, 76
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO regions (region_id, country_id, name, division_type, population_millions, prosperity_index)
        VALUES ('IN_MH', 'IN', 'Maharashtra', 'State', 120.0, 1.15)
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO cities (city_id, region_id, country_id, name, cost_of_living_index, job_market_index, crime_index)
        VALUES ('IN_MUM', 'IN_MH', 'IN', 'Mumbai', 1.2, 1.3, 0.35)
        """.trimIndent(),
      )
      conn.execSQL(
        """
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
          1, 1, 'Meera Deshmukh', 'FEMALE', 1995, 5, 14,
          NULL, 1, 'IN', 'IN_MUM', 'MIDDLE_CLASS', 'Civic Household',
          80, 82, 68, 79, 85, 76, 74, 62, 70,
          92, 81, 75, 84, 83, 22,
          900000, 600000, 0, 250000, 140000, 48000,
          'SINGLE', 'UNIVERSITY', 'MPA Public Policy',
          'POL_MP', 'Member of Parliament', 'Union Legislature', 4, 88, 9
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO political_profiles (
          character_id, political_influence, public_trust, political_reputation,
          party_id, party_loyalty, public_approval, political_connections,
          political_experience, campaign_experience, current_office_id, current_office_title,
          office_start_year, office_term_end_year, is_party_leader, ideology_economic, ideology_social
        ) VALUES (1, 68, 72, 70, 'IN_CIVIC', 78, 69, 60, 45, 32, 'IN_MP', 'Member of Parliament', 2029, 2034, 0, 52, 58)
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO businesses (
          id, owner_char_id, name, sector, country_id, city_id, founded_year,
          ownership_pct, total_shares, valuation, cash_reserve, quarterly_revenue,
          quarterly_expenses, quarterly_profit, debt, employees_count, branches_count, reputation, status
        ) VALUES (
          71, 1, 'Sahyadri Logistics', 'TRANSPORTATION', 'IN', 'IN_MUM', 2027,
          80.0, 50000, 12000000, 1800000, 2400000, 1700000, 700000, 150000, 24, 2, 79, 'ACTIVE'
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO life_events (
          id, sequence_no, year, month, day, category, title, description,
          choice_made, delta_summary, is_major, is_political, is_news
        ) VALUES (
          1, 1, 2029, 6, 1, 'POLITICAL', 'Elected to Parliament', 'Won parliamentary seat.', NULL, '+25 Influence', 1, 1, 1
        )
        """.trimIndent(),
      )
      conn.execSQL(
        """
        INSERT INTO meta_info (key, value) VALUES
          ('slot_schema_version', '2'),
          ('slot_id', '$slotId'),
          ('slot_name', 'Legacy V2 Slot'),
          ('active_country_id', 'IN')
        """.trimIndent(),
      )
      conn.setUserVersion(2)
      assertFalse(conn.columnExists("businesses", "wage_per_employee_annual"))
      assertFalse(conn.tableExists("governance_rules"))
      assertFalse(conn.tableExists("public_enterprises"))
    }

    val loadedResult = repository.loadSnapshot(slotId, countryRepository)
    assertTrue("V2->V3 migration failed: ${loadedResult.exceptionOrNull()}", loadedResult.isSuccess)
    val loaded = loadedResult.getOrThrow()

    assertEquals("Meera Deshmukh", loaded.player.fullName)
    assertEquals(MacroCycle.EXPANSION, loaded.countryState.macroCycle)
    val migratedBiz = loaded.businesses.single()
    assertEquals("Sahyadri Logistics", migratedBiz.name)
    assertEquals(0L, migratedBiz.wagePerEmployeeAnnual)
    assertFalse(migratedBiz.isPubliclyOwned)
    assertEquals(0.0, migratedBiz.publicOwnershipPct, 0.0001)
    assertEquals(0L, migratedBiz.subsidyReceivedTotal)

    BundledSQLiteDriver().openAndUse(dbFile.absolutePath, enableWal = false) { conn ->
      assertEquals(SLOT_SCHEMA_VERSION, conn.userVersion())
      assertEquals(SLOT_SCHEMA_VERSION.toString(), SlotTablePersistence.readMetaValue(conn, LifeverseSchema.META_KEY_SCHEMA_VERSION))
      assertTrue(conn.columnExists("businesses", "wage_per_employee_annual"))
      assertTrue(conn.columnExists("businesses", "is_publicly_owned"))
      assertTrue(conn.columnExists("businesses", "public_ownership_pct"))
      assertTrue(conn.columnExists("businesses", "subsidy_received_total"))
      listOf(
        "governance_rules",
        "salary_structures",
        "employee_compensation",
        "public_pay_commissions",
        "pension_policies",
        "minimum_wage_policies",
        "government_budgets",
        "budget_allocations",
        "government_revenue",
        "government_debt",
        "public_enterprises",
        "enterprise_ownership",
        "enterprise_financial_records",
        "enterprise_employees",
        "industrial_programs",
        "industrial_sectors",
        "industrial_zones",
        "subsidy_programs",
        "subsidy_payments",
        "privatization_records",
        "nationalization_records",
        "public_private_partnerships",
        "economic_policy_history",
        "economic_indicators",
        "generation_records",
        "family_secrets",
        "criminal_records",
        "vehicles",
        "luxury_assets",
        "school_clubs",
        "deferred_events",
      ).forEach { table ->
        assertTrue("Expected migrated table '$table' to exist", conn.tableExists(table))
      }
    }

    val health = repository.verifyAndRecoverIfNeeded(slotId)
    assertTrue(health.integrityOk)
    assertEquals(SLOT_SCHEMA_VERSION, health.schemaVersion)
  }

  @Test
  fun stage4PoliticalEconomyEntitiesRoundTripCorrectly() = runTest {
    val slotId = "slot_stage4_roundtrip"
    val base = buildRichSnapshot(slotId)
    val updatedBiz = base.businesses.first().copy(
      wagePerEmployeeAnnual = 960_000L,
      isPubliclyOwned = true,
      publicOwnershipPct = 35.0,
      subsidyReceivedTotal = 1_800_000L,
    )
    val stage4Snapshot = base.copy(
      businesses = listOf(updatedBiz),
      activeCampaign = PoliticalCampaignState(
        electionId = 30L,
        targetOfficeId = "IN_MP",
        targetOfficeTitle = "Member of Parliament",
        partyId = "IN_CIVIC",
        campaignBudget = 4_500_000L,
        pollSharePct = 44.2,
        debateScore = 82,
        mediaCoverage = 76,
        volunteersCount = 140,
        slogan = "Clean Rail & Fair Wages",
        platformEconomic = 60,
        platformSocial = 65,
        electionYear = 2034,
      ),
      governanceRules = listOf(
        GovernmentGovernanceRule(
          countryId = CountryIds.INDIA,
          compensationCommissionIndependent = true,
          commissionName = "8th Central Pay Commission",
          legislativeApprovalForBudget = true,
          nationalizationPermitted = true,
          nationalizationApprovalLabel = "Act of Parliament (Public Interest Clause)",
          nationalizationRequiresSupermajority = true,
          privatizationApprovalLabel = "Cabinet Committee on Disinvestment",
          selfPayRaiseBlocked = true,
          payReviewCycleYears = 3,
          baseConsumptionTaxRatePct = 12.0,
          baseCustomsDutyRatePct = 7.5,
        ),
      ),
      salaryStructures = listOf(
        SalaryStructure(
          id = "IN_SAL_DOC",
          countryId = CountryIds.INDIA,
          category = PublicServiceCategory.GOVERNMENT_DOCTORS,
          gradeCode = "MED-L11",
          title = "Government Hospital Physician",
          minBandAnnual = 1_200_000L,
          maxBandAnnual = 2_400_000L,
          baseAnnualSalary = 1_650_000L,
          allowancePct = 18.0,
          bonusMaxPct = 8.0,
          pensionContributionPct = 14.0,
          overtimeMultiplier = 1.5,
          seniorityStepPct = 3.0,
          regionalCostMultiplier = 1.15,
          headcount = 180_000,
          lastReviewedYear = 2031,
          requiresCommissionApproval = true,
        ),
      ),
      publicCompensationRecords = listOf(
        PublicEmployeeCompensationRecord(
          id = 1L,
          characterId = 1L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          salaryStructureId = "IN_SAL_DOC",
          gradeCode = "MED-L11",
          monthlySalary = 160_000L,
          annualSalary = 1_920_000L,
          allowancesAnnual = 297_000L,
          bonusesAnnual = 90_000L,
          overtimeAnnual = 45_000L,
          pensionAccruedAnnual = 231_000L,
          performanceRating = 88,
          seniorityYears = 4,
          effectiveYear = 2032,
        ),
      ),
      payCommissionProposals = listOf(
        PublicPayCommissionProposal(
          id = 10L,
          countryId = CountryIds.INDIA,
          proposedByCharId = 1L,
          proposerOfficeTitle = "Minister",
          targetCategory = PublicServiceCategory.GOVERNMENT_DOCTORS,
          proposedAdjustmentPct = 6.5,
          status = "APPROVED",
          commissionReviewNotes = "Recommended 6.5% clinical retention adjustment.",
          fiscalCostAnnual = 19_305_000_000L,
          proposedYear = 2032,
          resolvedYear = 2032,
        ),
      ),
      pensionPolicies = listOf(
        PensionPolicy(
          id = "IN_PEN_NPS",
          countryId = CountryIds.INDIA,
          name = "Unified Public Pension Scheme",
          eligibilityAge = 60,
          replacementRatePct = 50.0,
          employerContributionPct = 14.0,
          employeeContributionPct = 10.0,
          annualBudgetCost = 1_850_000_000_000L,
          lastUpdatedYear = 2031,
        ),
      ),
      minimumWagePolicies = listOf(
        MinimumWagePolicy(
          id = "IN_MW_NAT",
          countryId = CountryIds.INDIA,
          regionId = null,
          sector = null,
          label = "National Floor Wage",
          minimumMonthlyWage = 18_000L,
          minimumAnnualWage = 216_000L,
          overtimeMultiplier = 2.0,
          maxWeeklyHours = 48,
          employerContributionPct = 12.0,
          mandatoryPensionPct = 12.0,
          paidLeaveDays = 18,
          effectiveYear = 2032,
          nextReviewYear = 2035,
        ),
      ),
      governmentBudgets = listOf(
        GovernmentBudget(
          id = 201L,
          countryId = CountryIds.INDIA,
          fiscalYear = 2032,
          status = "APPROVED",
          projectedRevenue = 28_500_000_000_000L,
          actualRevenue = 28_900_000_000_000L,
          approvedExpenditureCap = 31_200_000_000_000L,
          actualExpenditure = 30_400_000_000_000L,
          surplusOrDeficit = -1_500_000_000_000L,
          approvedByLegislature = true,
          multiYearProjectionNote = "3-year glidepath toward 3.5% fiscal deficit.",
        ),
      ),
      budgetAllocations = listOf(
        BudgetAllocation(
          id = 301L,
          budgetId = 201L,
          countryId = CountryIds.INDIA,
          fiscalYear = 2032,
          department = BudgetDepartment.INFRASTRUCTURE,
          allocatedAmount = 6_200_000_000_000L,
          spentAmount = 5_850_000_000_000L,
          multiYearTargetPct = 19.8,
        ),
      ),
      governmentRevenues = listOf(
        GovernmentRevenueRecord(
          id = 401L,
          countryId = CountryIds.INDIA,
          fiscalYear = 2032,
          incomeTax = 8_200_000_000_000L,
          corporateTax = 7_900_000_000_000L,
          consumptionTax = 8_500_000_000_000L,
          customsDuties = 2_100_000_000_000L,
          soeDividends = 950_000_000_000L,
          serviceFees = 750_000_000_000L,
          assetSales = 500_000_000_000L,
          totalRevenue = 28_900_000_000_000L,
        ),
      ),
      governmentDebt = GovernmentDebtRecord(
        id = 501L,
        countryId = CountryIds.INDIA,
        totalPublicDebt = 152_000_000_000_000L,
        annualInterestRatePct = 6.9,
        annualDebtService = 10_488_000_000_000L,
        creditRating = "BBB",
        bondYieldPct = 7.1,
        deficitThisYear = 1_500_000_000_000L,
        fiscalYear = 2032,
      ),
      publicEnterprises = listOf(
        PublicEnterprise(
          id = 601L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          name = "Bharat Grid & Renewables Corp",
          sector = PublicEnterpriseSector.ENERGY,
          ownershipStructure = PublicOwnershipStructure.MAJORITY_STATE,
          governmentOwnershipPct = 65.0,
          privateOwnershipPct = 35.0,
          appointedDirectorName = "R. Subramanian",
          directorCompetence = 84,
          strategicMandate = "Expand national high-voltage clean transmission.",
          assets = 42_000_000_000L,
          liabilities = 18_000_000_000L,
          debt = 12_000_000_000L,
          cashReserve = 4_800_000_000L,
          annualRevenue = 16_500_000_000L,
          annualCosts = 14_900_000_000L,
          annualProfitOrLoss = 1_600_000_000L,
          workforceCount = 12_400,
          wagePerEmployeeAnnual = 720_000L,
          productivityIndex = 108.5,
          productionOutputIndex = 112.0,
          marketSharePct = 38.0,
          publicServiceObligationScore = 85,
          foundedYear = 2024,
          status = "ACTIVE",
        ),
      ),
      enterpriseOwnerships = listOf(
        EnterpriseOwnershipRecord(
          id = 611L,
          enterpriseId = 601L,
          ownerType = "CENTRAL_GOVERNMENT",
          ownerName = "Government of India",
          ownershipPct = 65.0,
          effectiveYear = 2024,
        ),
      ),
      enterpriseFinancials = listOf(
        EnterpriseFinancialRecord(
          id = 621L,
          enterpriseId = 601L,
          fiscalYear = 2032,
          revenue = 16_500_000_000L,
          payrollCost = 8_928_000_000L,
          operatingCost = 5_144_000_000L,
          debtServiceCost = 828_000_000L,
          profitOrLoss = 1_600_000_000L,
          dividendPaidToTreasury = 520_000_000L,
          treasuryBailoutReceived = 0L,
          assets = 42_000_000_000L,
          liabilities = 18_000_000_000L,
        ),
      ),
      enterpriseEmployees = listOf(
        EnterpriseEmployeeSummary(
          id = 631L,
          enterpriseId = 601L,
          gradeCode = "SOE-ENG-2",
          roleCategory = PublicServiceCategory.SOE_EMPLOYEES,
          headcount = 12_400,
          avgAnnualWage = 720_000L,
        ),
      ),
      industrialPrograms = listOf(
        IndustrialProgram(
          id = 701L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          name = "Western Semiconductor & Robotics Mission",
          focus = IndustrialProgramFocus.TECH_DEVELOPMENT,
          targetSector = "TECHNOLOGY",
          totalBudget = 250_000_000_000L,
          spentBudget = 100_000_000_000L,
          annualAllocation = 50_000_000_000L,
          startYear = 2030,
          durationYears = 5,
          lagYears = 2,
          eligibleRecipientsSummary = "Domestic fab & precision electronics producers",
          objectiveSummary = "Reduce import reliance and scale coastal assembly clusters.",
          gdpImpactAccumulated = 0.42,
          productivityGainPct = 4.6,
          jobsCreated = 48_000,
          exportBoostPct = 6.2,
          status = "ACTIVE",
        ),
      ),
      industrialZones = listOf(
        IndustrialZone(
          id = 711L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          name = "Pune-Thane DeepTech Corridor",
          primarySector = "TECHNOLOGY",
          infrastructureLevel = 82,
          tenantCompaniesCount = 145,
          employmentCount = 62_000,
          taxIncentivePct = 15.0,
          annualOutputValue = 320_000_000_000L,
          establishedYear = 2028,
        ),
      ),
      industrialSectors = listOf(
        IndustrialSectorMetric(
          id = 721L,
          countryId = CountryIds.INDIA,
          sectorName = "TECHNOLOGY",
          outputIndex = 124.5,
          employmentSharePct = 9.4,
          productivityIndex = 118.2,
          exportCompetitiveness = 84.0,
          fiscalYear = 2032,
        ),
      ),
      subsidyPrograms = listOf(
        SubsidyProgram(
          id = 801L,
          countryId = CountryIds.INDIA,
          regionId = null,
          name = "Green Grid MSME Modernisation Grant",
          category = SubsidyCategory.SMALL_BUSINESS_GRANTS,
          eligibilityRule = "Active small firms adopting domestic solar backups",
          annualBudget = 25_000_000_000L,
          disbursedThisYear = 12_000_000_000L,
          totalDisbursed = 42_000_000_000L,
          durationYears = 4,
          startYear = 2030,
          nextReviewYear = 2033,
          recipientCount = 18_500,
          outcomeScore = 79,
          isActive = true,
        ),
      ),
      subsidyPayments = listOf(
        SubsidyPaymentRecord(
          id = 811L,
          programId = 801L,
          countryId = CountryIds.INDIA,
          recipientType = "BUSINESS",
          recipientRefId = 80L,
          recipientName = "Konkan Cloud Systems",
          amount = 1_800_000L,
          fiscalYear = 2032,
          outcomeNote = "Funded rooftop microgrid and server cooling efficiency.",
        ),
      ),
      ppps = listOf(
        PublicPrivatePartnership(
          id = 821L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          name = "Coastal Freight Rail Connector PPP",
          sector = PublicEnterpriseSector.LOGISTICS,
          privatePartnerName = "Konkan Rail Infra Ltd",
          publicContribution = 18_000_000_000L,
          privateContribution = 24_000_000_000L,
          revenueSharePublicPct = 38.0,
          durationYears = 20,
          startYear = 2031,
          serviceQualityIndex = 83,
          annualPublicReturn = 1_450_000_000L,
          status = "OPERATIONAL",
        ),
      ),
      privatizationRecords = listOf(
        PrivatizationRecord(
          id = 901L,
          countryId = CountryIds.INDIA,
          enterpriseId = 601L,
          enterpriseName = "Bharat Grid & Renewables Corp",
          transitionType = OwnershipTransitionType.PARTIAL_PRIVATIZATION,
          ownershipSoldPct = 35.0,
          saleProceedsToTreasury = 14_700_000_000L,
          buyerName = "Institutional Pension Consortium",
          valuationAtSale = 42_000_000_000L,
          employmentImpact = 0,
          approvalProcess = "Cabinet Committee on Disinvestment",
          year = 2031,
        ),
      ),
      nationalizationRecords = listOf(
        NationalizationRecord(
          id = 911L,
          countryId = CountryIds.INDIA,
          targetBusinessId = 80L,
          targetName = "Strategic Grid Telemetry Unit",
          sector = "ENERGY",
          compensationPaid = 4_200_000_000L,
          assumedDebt = 300_000_000L,
          legalAuthority = "Act of Parliament (Public Interest Clause)",
          legislatureVoteMargin = "2/3 Supermajority (378-112)",
          publicApprovalDelta = 4,
          year = 2032,
        ),
      ),
      economicPolicyHistory = listOf(
        EconomicPolicyHistoryEntry(
          id = 951L,
          countryId = CountryIds.INDIA,
          year = 2032,
          policyArea = "PUBLIC_COMPENSATION",
          title = "Approved 8th CPC Clinical Retention Package",
          actorName = "Aarav Mehta",
          actorOfficeTitle = "Minister",
          summary = "Raised medical salary band by 6.5% within approved treasury cap.",
          fiscalImpact = -19_305_000_000L,
          approvalImpact = 3,
          outcomeStatus = "ENACTED",
        ),
      ),
      economicIndicators = listOf(
        EconomicIndicatorSnapshot(
          id = 961L,
          countryId = CountryIds.INDIA,
          fiscalYear = 2032,
          employmentRatePct = 95.1,
          unemploymentRatePct = 4.9,
          avgHouseholdIncome = 460_000L,
          consumptionIndex = 109.4,
          productivityIndex = 113.8,
          inflationPct = 4.2,
          gdpGrowthPct = 6.9,
          taxRevenue = 28_900_000_000_000L,
          govExpenditure = 30_400_000_000_000L,
          publicDebt = 152_000_000_000_000L,
          businessProfitabilityIndex = 106.2,
          competitionIndex = 79.5,
          regionalDisparityIndex = 27.8,
          publicApproval = 66,
        ),
      ),
    )

    val createResult = repository.createNewSave(slotId = slotId, slotName = "Stage 4 Economic Test", snapshot = stage4Snapshot)
    assertTrue("createNewSave Stage 4 failed: ${createResult.exceptionOrNull()}", createResult.isSuccess)

    val reloaded = repository.loadSnapshot(slotId, countryRepository).getOrThrow()
    assertEquals(updatedBiz, reloaded.businesses.first())
    assertEquals(stage4Snapshot.activeCampaign, reloaded.activeCampaign)
    assertEquals(stage4Snapshot.governanceRules, reloaded.governanceRules)
    assertEquals(stage4Snapshot.salaryStructures, reloaded.salaryStructures)
    assertEquals(stage4Snapshot.publicCompensationRecords, reloaded.publicCompensationRecords)
    assertEquals(stage4Snapshot.payCommissionProposals, reloaded.payCommissionProposals)
    assertEquals(stage4Snapshot.pensionPolicies, reloaded.pensionPolicies)
    assertEquals(stage4Snapshot.minimumWagePolicies, reloaded.minimumWagePolicies)
    assertEquals(stage4Snapshot.governmentBudgets, reloaded.governmentBudgets)
    assertEquals(stage4Snapshot.budgetAllocations, reloaded.budgetAllocations)
    assertEquals(stage4Snapshot.governmentRevenues, reloaded.governmentRevenues)
    assertEquals(stage4Snapshot.governmentDebt, reloaded.governmentDebt)
    assertEquals(stage4Snapshot.publicEnterprises, reloaded.publicEnterprises)
    assertEquals(stage4Snapshot.enterpriseOwnerships, reloaded.enterpriseOwnerships)
    assertEquals(stage4Snapshot.enterpriseFinancials, reloaded.enterpriseFinancials)
    assertEquals(stage4Snapshot.enterpriseEmployees, reloaded.enterpriseEmployees)
    assertEquals(stage4Snapshot.industrialPrograms, reloaded.industrialPrograms)
    assertEquals(stage4Snapshot.industrialZones, reloaded.industrialZones)
    assertEquals(stage4Snapshot.industrialSectors, reloaded.industrialSectors)
    assertEquals(stage4Snapshot.subsidyPrograms, reloaded.subsidyPrograms)
    assertEquals(stage4Snapshot.subsidyPayments, reloaded.subsidyPayments)
    assertEquals(stage4Snapshot.ppps, reloaded.ppps)
    assertEquals(stage4Snapshot.privatizationRecords, reloaded.privatizationRecords)
    assertEquals(stage4Snapshot.nationalizationRecords, reloaded.nationalizationRecords)
    assertEquals(stage4Snapshot.economicPolicyHistory, reloaded.economicPolicyHistory)
    assertEquals(stage4Snapshot.economicIndicators, reloaded.economicIndicators)
  }

  @Test
  fun schemaV4PersistsDynastyCrimePrisonLifestyleFameClubsAndDeferredEvents() = runTest {
    val slotId = "slot_stage6_v4"
    val base = buildRichSnapshot(slotId = slotId)
    val enriched = base.copy(
      dynastyState = com.lifeverse.core.model.DynastyState(
        generationNumber = 2,
        dynastyName = "Mercer Lineage",
        familyReputation = 82,
        familyPrestige = 74,
        totalLegacyWealthTransferred = 2_400_000L,
        willStrategy = com.lifeverse.core.model.WillStrategy.DESIGNATED_HEIR,
        ancestors = listOf(
          com.lifeverse.core.model.GenerationRecord(
            generationNumber = 1,
            characterId = 99L,
            fullName = "Founder Mercer",
            birthYear = 1970,
            deathYear = 2048,
            lifespan = 78,
            countryId = CountryIds.UNITED_STATES,
            cityName = "New York",
            peakOccupation = "Chief Architect",
            peakNetWorth = 3_100_000L,
            fameLevel = 42,
            legacyHighlight = "Founded Studio",
          )
        ),
        familySecrets = listOf(
          com.lifeverse.core.model.FamilySecretRecord(
            id = "sec_1",
            title = "Hidden Trust Deed",
            description = "Sealed family charter.",
            severity = 3,
            revealedYear = 2048,
            isDiscovered = true,
            isResolved = false,
            reputationRisk = 12,
          )
        ),
      ),
      criminalProfile = com.lifeverse.core.model.CriminalProfile(
        criminalRank = 2,
        syndicateName = "Vanguard Cartel",
        notoriety = 44,
        criminalRecords = listOf(
          com.lifeverse.core.model.CriminalRecordEntry(
            id = 1L,
            year = 2031,
            category = com.lifeverse.core.model.CrimeCategory.PETTY_OFFENSE,
            offenseTitle = "Street Hustle",
            outcome = "Probation",
            sentenceYears = 0,
            fineAmount = 500L,
          )
        ),
      ),
      vehicles = listOf(
        com.lifeverse.core.model.VehicleRecord(
          id = 1L,
          ownerCharId = base.player.id,
          countryId = base.countryConfig.id,
          name = "VoltAir Long-Range EV",
          category = com.lifeverse.core.model.VehicleCategory.ELECTRIC,
          purchasePrice = 46_000L,
          currentValue = 41_400L,
          conditionPct = 95,
          annualMaintenanceCost = 750L,
          prestigeBonus = 11,
          purchasedYear = 2034,
        )
      ),
      luxuryAssets = listOf(
        com.lifeverse.core.model.LuxuryAssetRecord(
          id = 1L,
          ownerCharId = base.player.id,
          name = "Geneva Mechanical Chronograph",
          category = com.lifeverse.core.model.LuxuryAssetCategory.WATCH,
          purchasePrice = 12_000L,
          currentValue = 12_600L,
          prestigeBonus = 8,
          purchasedYear = 2035,
        )
      ),
      fameProfile = com.lifeverse.core.model.FameProfile(
        fameScore = 38,
        followersCount = 24_500L,
        publicApproval = 72,
      ),
      childhoodProfile = com.lifeverse.core.model.ChildhoodProfile(
        clubs = listOf(
          com.lifeverse.core.model.ClubMembership(
            clubType = com.lifeverse.core.model.SchoolClubType.ROBOTICS,
            stage = EducationStage.UNIVERSITY,
            role = "Captain / President",
            joinedYear = 2026,
            competitionsWon = 3,
          )
        ),
        teacherRapport = 84,
        academicHonors = listOf("2028: Robotics Champion"),
      ),
      deferredEvents = listOf(
        com.lifeverse.core.model.DeferredEventTrigger(
          id = "def_1",
          triggerYear = 2042,
          eventId = "evt_return_mentor_venture",
          category = EventCategory.FINANCE,
          title = "Mentor Callback",
          contextTag = "apprentice_weekends",
          originSummary = "2030 bond",
        )
      ),
      storyFlags = setOf("CHILDHOOD_MENTOR_BOND"),
    )

    repository.createNewSave(slotId, "DynastyV4", enriched).getOrThrow()
    val loaded = repository.loadSnapshot(slotId, countryRepository).getOrThrow()

    assertEquals(2, loaded.dynastyState.generationNumber)
    assertEquals("Founder Mercer", loaded.dynastyState.ancestors.single().fullName)
    assertEquals("Hidden Trust Deed", loaded.dynastyState.familySecrets.single().title)
    assertEquals(2, loaded.criminalProfile.criminalRank)
    assertEquals("Vanguard Cartel", loaded.criminalProfile.syndicateName)
    assertEquals(1, loaded.criminalProfile.criminalRecords.size)
    assertEquals("VoltAir Long-Range EV", loaded.vehicles.single().name)
    assertEquals("Geneva Mechanical Chronograph", loaded.luxuryAssets.single().name)
    assertEquals(38, loaded.fameProfile.fameScore)
    assertEquals(24_500L, loaded.fameProfile.followersCount)
    assertEquals(1, loaded.childhoodProfile.clubs.size)
    assertEquals(3, loaded.childhoodProfile.clubs.single().competitionsWon)
    assertEquals(setOf("CHILDHOOD_MENTOR_BOND"), loaded.storyFlags)
    assertEquals("evt_return_mentor_venture", loaded.deferredEvents.single().eventId)
  }

  private fun buildRichSnapshot(slotId: String): GameSnapshot {
    val world = WorldState(
      saveSlotId = slotId,
      saveVersion = 1,
      seed = 987654321L,
      rngState = RngState(state0 = 1122334455L, state1 = 6677889900L),
      currentDate = SimDate(year = 2032, month = 4, day = 10),
      difficulty = Difficulty.REALISTIC,
      scenario = StartingScenario.GARAGE_FOUNDER,
      playerCharacterId = 1L,
      activeCountryId = CountryIds.INDIA,
      inflationIndex = 1.18,
      globalGdpGrowthPct = 3.4,
      nextSequenceNo = 3L,
    )

    val player = Character(
      id = 1L,
      isPlayer = true,
      fullName = "Aarav Mehta",
      gender = Gender.MALE,
      birthDate = SimDate(year = 2000, month = 1, day = 15),
      deathYear = null,
      isAlive = true,
      countryId = CountryIds.INDIA,
      cityId = "IN_MUM",
      backgroundTier = BackgroundTier.MIDDLE_CLASS,
      familyBackgroundLabel = "Academic Household",
      traits = PersonalityTraits(
        ambition = 82,
        intelligence = 88,
        creativity = 76,
        discipline = 79,
        charisma = 71,
        empathy = 68,
        sociability = 64,
        riskTolerance = 73,
        patience = 66,
      ),
      health = 89,
      happiness = 81,
      looks = 72,
      reputation = 78,
      karma = 84,
      stress = 31,
      cash = 1_250_000L,
      savings = 800_000L,
      debt = 150_000L,
      retirementSavings = 400_000L,
      monthlyIncome = 180_000L,
      monthlyExpenses = 65_000L,
      maritalStatus = MaritalStatus.MARRIED,
      educationStage = EducationStage.POSTGRADUATE,
      educationDescription = "M.Tech Computer Science",
      occupationId = "ENG_SR_ARCH",
      occupationTitle = "Senior Architect",
      employerName = "Sahyadri Labs",
      careerLevel = 4,
      jobPerformance = 91,
      workExperienceYears = 8,
    )

    val politicalProfile = PoliticalProfile(
      characterId = 1L,
      politicalInfluence = 42,
      publicTrust = 67,
      politicalReputation = 63,
      partyId = "IN_CIVIC",
      partyLoyalty = 72,
      publicApproval = 61,
      politicalConnections = 38,
      politicalExperience = 4,
      campaignExperience = 2,
      currentOfficeId = "IN_CITY_COUNCIL",
      currentOfficeTitle = "Municipal Councillor",
      officeStartYear = 2030,
      officeTermEndYear = 2035,
      isPartyLeader = false,
      ideologyEconomic = 58,
      ideologySocial = 62,
    )

    val indiaState = CountryRuntimeState(
      countryId = CountryIds.INDIA,
      gdpGrowthPct = 6.8,
      inflationPct = 4.6,
      unemploymentPct = 5.1,
      rulingPartyId = "IN_CIVIC",
      governmentApproval = 59,
      nextElectionYear = 2034,
      diplomacyScore = 74,
    )
    val usState = CountryRuntimeState(
      countryId = CountryIds.UNITED_STATES,
      gdpGrowthPct = 2.6,
      inflationPct = 2.9,
      unemploymentPct = 4.0,
      rulingPartyId = "US_PROGRESS",
      governmentApproval = 52,
      nextElectionYear = 2036,
      diplomacyScore = 79,
    )

    return GameSnapshot(
      world = world,
      player = player,
      politicalProfile = politicalProfile,
      countryState = indiaState,
      countryConfig = indiaConfig,
      allCountriesState = listOf(indiaState, usState),
      relationships = listOf(
        RelationshipRecord(
          id = 10L,
          sourceCharId = 1L,
          targetCharId = 2L,
          targetName = "Kavya Nair",
          targetAge = 31,
          targetOccupation = "Product Designer",
          relationType = RelationshipType.SPOUSE,
          closeness = 92,
          trust = 94,
          romance = 88,
          drama = 8,
          startedYear = 2026,
          isActive = true,
          targetAlive = true,
        ),
      ),
      educationHistory = listOf(
        EducationRecord(
          id = 20L,
          characterId = 1L,
          stage = EducationStage.POSTGRADUATE,
          institutionName = "Bombay Institute of Technology",
          fieldOfStudy = "Distributed Systems",
          startYear = 2022,
          endYear = 2024,
          gpa = 3.92,
          scholarshipPct = 50,
          completed = true,
        ),
      ),
      careerHistory = listOf(
        CareerRecord(
          id = 30L,
          characterId = 1L,
          professionId = "ENG_SR_ARCH",
          title = "Senior Architect",
          employerName = "Sahyadri Labs",
          sector = "Technology",
          startYear = 2027,
          endYear = null,
          annualSalary = 2_160_000L,
          isFreelance = false,
          isCurrent = true,
        ),
      ),
      parties = listOf(
        PoliticalParty(
          id = "IN_CIVIC",
          countryId = CountryIds.INDIA,
          name = "Civic Progress Front",
          shortCode = "CPF",
          foundedYear = 1998,
          ideologyEconomic = 55,
          ideologySocial = 60,
          leaderCharId = 50L,
          leaderName = "Neha Deshmukh",
          popularityPct = 44.5,
          treasury = 50_000_000L,
          seatsNational = 242,
          seatsRegional = 110,
          isRuling = true,
          coalitionId = "UNITY_ALLIANCE",
          factionsSummary = "Urban Reformers & Tech Moderates",
        ),
      ),
      elections = listOf(
        ElectionRecord(
          id = 40L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          officeTypeId = "IN_CITY_COUNCIL",
          electionYear = 2030,
          status = "COMPLETED",
          turnoutPct = 68.4,
          winnerCharId = 1L,
          winningPartyId = "IN_CIVIC",
          coalitionFormed = "Civic Urban Pact",
        ),
      ),
      electionCandidates = listOf(
        ElectionCandidate(
          id = 50L,
          electionId = 40L,
          characterId = 1L,
          candidateName = "Aarav Mehta",
          partyId = "IN_CIVIC",
          campaignBudget = 400_000L,
          pollSharePct = 51.2,
          debateScore = 84,
          mediaCoverage = 76,
          votesReceived = 148_200L,
          isWinner = true,
        ),
      ),
      officeHolders = listOf(
        GovernmentOfficeHolder(
          id = 60L,
          countryId = CountryIds.INDIA,
          regionId = "IN_MH",
          officeTypeId = "IN_CITY_COUNCIL",
          officeTitle = "Municipal Councillor",
          holderCharId = 1L,
          holderName = "Aarav Mehta",
          partyId = "IN_CIVIC",
          termStartYear = 2030,
          termEndYear = 2035,
          approvalRating = 65,
          isAppointed = false,
        ),
      ),
      bills = listOf(
        LegislatureBill(
          id = 70L,
          countryId = CountryIds.INDIA,
          title = "Clean Transit Electrification Act",
          category = "Infrastructure",
          sponsorCharId = 1L,
          sponsoringPartyId = "IN_CIVIC",
          proposedYear = 2031,
          status = "PASSED",
          votesFor = 68,
          votesAgainst = 24,
          fiscalImpact = -12_000_000L,
          approvalImpact = 5,
          summary = "Expands electric metro feeder buses across Mumbai.",
        ),
      ),
      businesses = listOf(
        BusinessRecord(
          id = 80L,
          ownerCharId = 1L,
          name = "Konkan Cloud Systems",
          sector = BusinessSector.TECHNOLOGY,
          countryId = CountryIds.INDIA,
          cityId = "IN_MUM",
          foundedYear = 2028,
          ownershipPct = 65.0,
          totalShares = 100_000L,
          valuation = 15_000_000L,
          cashReserve = 2_400_000L,
          quarterlyRevenue = 3_200_000L,
          quarterlyExpenses = 2_100_000L,
          quarterlyProfit = 1_100_000L,
          debt = 300_000L,
          employeesCount = 28,
          branchesCount = 2,
          reputation = 82,
          status = "ACTIVE",
        ),
      ),
      properties = listOf(
        PropertyRecord(
          id = 90L,
          ownerCharId = 1L,
          countryId = CountryIds.INDIA,
          cityId = "IN_MUM",
          propertyType = "Apartment",
          title = "Bandra Sea-View Flat",
          purchasePrice = 9_500_000L,
          currentValue = 11_200_000L,
          mortgageRemaining = 3_100_000L,
          monthlyPayment = 42_000L,
          monthlyRentIncome = 0L,
          conditionPct = 94,
          purchasedYear = 2029,
        ),
      ),
      accounts = listOf(
        FinancialAccount(
          id = 100L,
          characterId = 1L,
          accountType = "Index Portfolio",
          institutionName = "Bharat Wealth",
          balance = 800_000L,
          interestRatePct = 8.5,
          monthlyContribution = 25_000L,
          openedYear = 2025,
        ),
      ),
      loans = listOf(
        LoanRecord(
          id = 110L,
          characterId = 1L,
          loanType = "Startup Credit",
          principal = 300_000L,
          remainingBalance = 150_000L,
          annualInterestRatePct = 9.2,
          monthlyPayment = 14_000L,
          remainingMonths = 12,
          originatedYear = 2029,
        ),
      ),
      achievements = listOf(
        AchievementRecord(
          code = "FIRST_VENTURE",
          title = "Founder",
          description = "Founded your first company.",
          category = "Business",
          unlockedYear = 2028,
          isUnlocked = true,
        ),
        AchievementRecord(
          code = "FIRST_BILL",
          title = "Lawmaker",
          description = "Pass a civic or national bill.",
          category = "Politics",
          unlockedYear = null,
          isUnlocked = false,
        ),
      ),
      recentEvents = listOf(
        LifeEventRecord(
          id = 1L,
          sequenceNo = 1L,
          year = 2028,
          month = 5,
          day = 12,
          category = EventCategory.CAREER,
          title = "Founded Konkan Cloud Systems",
          description = "Launched an enterprise cloud studio.",
          choiceMade = "Bootstrap with savings",
          deltaSummary = "+5 Ambition",
          isMajor = true,
          isPolitical = false,
          isNews = false,
        ),
        LifeEventRecord(
          id = 2L,
          sequenceNo = 2L,
          year = 2030,
          month = 11,
          day = 4,
          category = EventCategory.POLITICAL,
          title = "Won Municipal Seat",
          description = "Elected to Mumbai Municipal Council.",
          choiceMade = "Focus on transit reform",
          deltaSummary = "+15 Influence",
          isMajor = true,
          isPolitical = true,
          isNews = true,
        ),
      ),
      totalEventCount = 2,
      recentNews = listOf(
        NewsItem(
          id = 1L,
          year = 2030,
          month = 11,
          countryId = CountryIds.INDIA,
          category = "Politics",
          headline = "New Tech Councillors Sweep Urban Wards",
          summary = "Younger reform candidates gain ground in civic polls.",
          impactTag = "Civic Reform",
        ),
        NewsItem(
          id = 2L,
          year = 2031,
          month = 8,
          countryId = CountryIds.INDIA,
          category = "Economy",
          headline = "Domestic Software Exports Surge",
          summary = "Mid-sized firms report 18% annual growth.",
          impactTag = "Tech Boom",
        ),
      ),
      socialPosts = listOf(
        SocialPost(
          id = 120L,
          authorCharId = 1L,
          authorName = "Aarav Mehta",
          handle = "@aarav_dev",
          year = 2032,
          month = 3,
          content = "Excited for the new electric transit corridors rolling out next quarter!",
          likes = 412,
          reposts = 58,
          isPlayerPost = true,
        ),
      ),
      pendingEvent = PendingEventPrompt(
        eventId = "EVT_CITY_BUDGET_VOTE",
        title = "Municipal Budget Standoff",
        description = "Coalition partners disagree on allocating surplus to transit vs schools.",
        category = EventCategory.POLITICAL,
        sourceType = EventSourceType.POLITICAL,
        choices = listOf(
          EventChoice(
            id = "CH_COMPROMISE",
            label = "Broker a 50/50 split",
            hint = "Requires strong charisma",
            minIntelligence = 50,
            minCharisma = 65,
            minCash = 0L,
            consequence = EventConsequence(
              reputationDelta = 4,
              politicalInfluenceDelta = 5,
              publicTrustDelta = 3,
              outcomeLog = "Passed a balanced compromise budget.",
              newsHeadline = "Council Reaches Bipartisan Budget Deal",
            ),
          ),
        ),
      ),
      triggeredEventIds = setOf("EVT_FOUNDED_STARTUP", "EVT_CITY_COUNCIL_WIN"),
      lastAgeUpDurationMs = 14L,
    )
  }

  private fun buildCountryConfig(
    id: String,
    name: String,
    currencyCode: String,
    currencySymbol: String,
    regionId: String,
    regionName: String,
    cityId: String,
    cityName: String,
  ): CountryConfig = CountryConfig(
    id = id,
    name = name,
    flagEmoji = "🌐",
    systemName = "Parliamentary Republic",
    legislatureName = "National Assembly",
    configVersion = 1,
    currency = CurrencyConfig(
      code = currencyCode,
      symbol = currencySymbol,
      usdExchangeRate = if (currencyCode == "USD") 1.0 else 83.0,
      startingCashByTier = mapOf(
        BackgroundTier.IMPOVERISHED to 1_000L,
        BackgroundTier.WORKING_CLASS to 5_000L,
        BackgroundTier.MIDDLE_CLASS to 25_000L,
        BackgroundTier.AFFLUENT to 100_000L,
        BackgroundTier.WEALTHY to 500_000L,
      ),
    ),
    divisionLabel = "State",
    regions = listOf(
      RegionConfig(
        id = regionId,
        name = regionName,
        divisionType = "State",
        populationMillions = 120.0,
        prosperityIndex = 1.15,
        cities = listOf(
          CityConfig(
            id = cityId,
            regionId = regionId,
            name = cityName,
            costOfLivingIndex = 1.2,
            jobMarketIndex = 1.3,
            crimeIndex = 0.35,
          ),
        ),
      ),
    ),
    primarySchoolLabel = "Primary School",
    secondarySchoolLabel = "High School",
    universityLabel = "University",
    taxBrackets = listOf(TaxBracket(0L, null, 20.0)),
    corporateTaxRatePct = 22.0,
    baseInflationPct = 4.2,
    baseGdpGrowthPct = 6.1,
    baseUnemploymentPct = 5.0,
    votingAge = 18,
    retirementAge = 65,
    electionCycleYears = 5,
    politicalOffices = listOf(
      PoliticalOfficeConfig(
        id = "IN_CITY_COUNCIL",
        title = "Municipal Councillor",
        level = PoliticalLevel.LOCAL,
        minAge = 21,
        termYears = 5,
        annualSalary = 600_000L,
        requiresElection = true,
        requiresLegislatureSeat = false,
        description = "Local ward representative.",
      ),
    ),
    holidays = listOf(HolidayConfig(1, 26, "Republic Day", "National civic holiday")),
    defaultParties = listOf(
      PartySeedConfig(
        id = "${id}_CIVIC",
        name = "Civic Progress Front",
        shortCode = "CPF",
        foundedYear = 1998,
        ideologyEconomic = 55,
        ideologySocial = 60,
        initialPopularityPct = 45.0,
        initialSeatsNational = 240,
        initialSeatsRegional = 100,
        isRuling = true,
        factionsSummary = "Moderates",
      ),
    ),
    maleFirstNames = listOf("Aarav"),
    femaleFirstNames = listOf("Kavya"),
    neutralFirstNames = listOf("Kiran"),
    lastNames = listOf("Mehta"),
    familyBackgroundOptions = listOf("Academic Household"),
  )
}
