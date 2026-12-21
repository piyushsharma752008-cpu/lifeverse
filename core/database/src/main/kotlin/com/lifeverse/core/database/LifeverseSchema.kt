package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

const val MASTER_SCHEMA_VERSION = 1
const val SLOT_SCHEMA_VERSION = 4

/**
 * Defines normalized SQLite DDL for both the master save-slot index database and each per-slot
 * relational game database, along with deterministic version migration scaffolding.
 */
object LifeverseSchema {
  const val META_KEY_SCHEMA_VERSION = "slot_schema_version"
  const val META_KEY_SLOT_ID = "slot_id"
  const val META_KEY_SLOT_NAME = "slot_name"
  const val META_KEY_PENDING_EVENT = "pending_event_json"
  const val META_KEY_ACTIVE_CAMPAIGN = "active_campaign_json"
  const val META_KEY_LAST_AGE_UP_MS = "last_age_up_duration_ms"
  const val META_KEY_UPDATED_AT_MS = "updated_at_epoch_ms"
  const val META_KEY_ACTIVE_COUNTRY_ID = "active_country_id"

  val masterDdlStatements: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS save_slots (
      slot_id TEXT PRIMARY KEY NOT NULL,
      slot_name TEXT NOT NULL,
      player_name TEXT NOT NULL,
      age INTEGER NOT NULL,
      country_id TEXT NOT NULL,
      country_name TEXT NOT NULL,
      occupation_title TEXT NOT NULL,
      wealth INTEGER NOT NULL,
      currency_symbol TEXT NOT NULL,
      current_year INTEGER NOT NULL,
      is_alive INTEGER NOT NULL,
      updated_at_epoch_ms INTEGER NOT NULL,
      schema_version INTEGER NOT NULL,
      checksum_note TEXT NOT NULL DEFAULT ''
    )
    """.trimIndent(),
    """
    CREATE INDEX IF NOT EXISTS idx_save_slots_updated
      ON save_slots(updated_at_epoch_ms DESC)
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS master_meta (
      key TEXT PRIMARY KEY NOT NULL,
      value TEXT NOT NULL
    )
    """.trimIndent(),
  )

  /** Schema v2 tables introduced for Stage 3 & Stage 5 relational persistence. */
  val v2TableDdlStatements: List<String> = listOf(
    // 23. exam_records
    """
    CREATE TABLE IF NOT EXISTS exam_records (
      id INTEGER PRIMARY KEY NOT NULL,
      character_id INTEGER NOT NULL REFERENCES characters(id) ON DELETE CASCADE,
      exam_id TEXT NOT NULL,
      exam_code TEXT NOT NULL,
      exam_name TEXT NOT NULL,
      target_country_id TEXT NOT NULL,
      prep_level INTEGER NOT NULL,
      attempts INTEGER NOT NULL,
      best_score INTEGER NOT NULL,
      passed INTEGER NOT NULL,
      passed_year INTEGER,
      UNIQUE(character_id, exam_id)
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_exam_records_char ON exam_records(character_id)",
    // 24. npc_details
    """
    CREATE TABLE IF NOT EXISTS npc_details (
      character_id INTEGER PRIMARY KEY NOT NULL REFERENCES characters(id) ON DELETE CASCADE,
      full_name TEXT NOT NULL,
      gender TEXT NOT NULL,
      birth_year INTEGER NOT NULL,
      age INTEGER NOT NULL,
      is_alive INTEGER NOT NULL,
      country_id TEXT NOT NULL,
      city_id TEXT NOT NULL,
      occupation_title TEXT NOT NULL,
      annual_income INTEGER NOT NULL,
      net_worth INTEGER NOT NULL,
      marital_status TEXT NOT NULL,
      life_goal TEXT NOT NULL,
      personality_summary TEXT NOT NULL,
      last_life_update TEXT NOT NULL,
      temperament TEXT NOT NULL DEFAULT 'Balanced',
      ambition_score INTEGER NOT NULL DEFAULT 55,
      memories_summary TEXT NOT NULL DEFAULT '',
      school_origin INTEGER NOT NULL DEFAULT 0
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_npc_details_country ON npc_details(country_id, is_alive)",
    // 25. diplomacy_relations
    """
    CREATE TABLE IF NOT EXISTS diplomacy_relations (
      country_a_id TEXT NOT NULL,
      country_b_id TEXT NOT NULL,
      trade_openness_score INTEGER NOT NULL,
      visa_ease_score INTEGER NOT NULL,
      diplomatic_standing INTEGER NOT NULL,
      summary TEXT NOT NULL,
      PRIMARY KEY(country_a_id, country_b_id)
    )
    """.trimIndent(),
    // 26. buyout_offers
    """
    CREATE TABLE IF NOT EXISTS buyout_offers (
      business_id INTEGER PRIMARY KEY NOT NULL,
      business_name TEXT NOT NULL,
      buyer_name TEXT NOT NULL,
      offer_amount INTEGER NOT NULL,
      expires_year INTEGER NOT NULL
    )
    """.trimIndent(),
  )

  val slotDdlStatements: List<String> = listOf(
    // 1. world_state
    """
    CREATE TABLE IF NOT EXISTS world_state (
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
    // 2. countries
    """
    CREATE TABLE IF NOT EXISTS countries (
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
      is_active INTEGER NOT NULL DEFAULT 0,
      macro_cycle TEXT NOT NULL DEFAULT 'STEADY',
      population_millions REAL NOT NULL DEFAULT 0.0,
      healthcare_index INTEGER NOT NULL DEFAULT 70,
      education_index INTEGER NOT NULL DEFAULT 70
    )
    """.trimIndent(),
    // 3. regions
    """
    CREATE TABLE IF NOT EXISTS regions (
      region_id TEXT PRIMARY KEY NOT NULL,
      country_id TEXT NOT NULL REFERENCES countries(country_id) ON DELETE CASCADE,
      name TEXT NOT NULL,
      division_type TEXT NOT NULL,
      population_millions REAL NOT NULL,
      prosperity_index REAL NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_regions_country ON regions(country_id)",
    // 4. cities
    """
    CREATE TABLE IF NOT EXISTS cities (
      city_id TEXT PRIMARY KEY NOT NULL,
      region_id TEXT NOT NULL REFERENCES regions(region_id) ON DELETE CASCADE,
      country_id TEXT NOT NULL REFERENCES countries(country_id) ON DELETE CASCADE,
      name TEXT NOT NULL,
      cost_of_living_index REAL NOT NULL,
      job_market_index REAL NOT NULL,
      crime_index REAL NOT NULL
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_cities_region ON cities(region_id)",
    "CREATE INDEX IF NOT EXISTS idx_cities_country ON cities(country_id)",
    // 5. characters
    """
    CREATE TABLE IF NOT EXISTS characters (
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
    "CREATE INDEX IF NOT EXISTS idx_characters_player ON characters(is_player)",
    // 6. political_profiles
    """
    CREATE TABLE IF NOT EXISTS political_profiles (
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
    // 7. relationships
    """
    CREATE TABLE IF NOT EXISTS relationships (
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
    "CREATE INDEX IF NOT EXISTS idx_relationships_source ON relationships(source_char_id, is_active)",
    // 8. education_records
    """
    CREATE TABLE IF NOT EXISTS education_records (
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
    "CREATE INDEX IF NOT EXISTS idx_education_char ON education_records(character_id, start_year)",
    // 9. career_history
    """
    CREATE TABLE IF NOT EXISTS career_history (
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
    "CREATE INDEX IF NOT EXISTS idx_career_char ON career_history(character_id, start_year)",
    // 10. political_parties
    """
    CREATE TABLE IF NOT EXISTS political_parties (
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
    "CREATE INDEX IF NOT EXISTS idx_parties_country ON political_parties(country_id)",
    // 11. elections
    """
    CREATE TABLE IF NOT EXISTS elections (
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
    "CREATE INDEX IF NOT EXISTS idx_elections_country_year ON elections(country_id, election_year DESC)",
    // 12. election_candidates
    """
    CREATE TABLE IF NOT EXISTS election_candidates (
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
    "CREATE INDEX IF NOT EXISTS idx_candidates_election ON election_candidates(election_id)",
    // 13. government_offices
    """
    CREATE TABLE IF NOT EXISTS government_offices (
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
    "CREATE INDEX IF NOT EXISTS idx_offices_country ON government_offices(country_id, term_end_year)",
    // 14. legislature_bills
    """
    CREATE TABLE IF NOT EXISTS legislature_bills (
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
    "CREATE INDEX IF NOT EXISTS idx_bills_country_year ON legislature_bills(country_id, proposed_year DESC)",
    // 15. businesses
    """
    CREATE TABLE IF NOT EXISTS businesses (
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
      status TEXT NOT NULL,
      wage_per_employee_annual INTEGER NOT NULL DEFAULT 0,
      is_publicly_owned INTEGER NOT NULL DEFAULT 0,
      public_ownership_pct REAL NOT NULL DEFAULT 0.0,
      subsidy_received_total INTEGER NOT NULL DEFAULT 0
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_businesses_owner ON businesses(owner_char_id)",
    // 16. properties
    """
    CREATE TABLE IF NOT EXISTS properties (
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
      purchased_year INTEGER NOT NULL,
      interior_style TEXT NOT NULL DEFAULT 'BASIC',
      is_primary_residence INTEGER NOT NULL DEFAULT 0,
      lifestyle_prestige INTEGER NOT NULL DEFAULT 0
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS idx_properties_owner ON properties(owner_char_id)",
    // 17. financial_accounts
    """
    CREATE TABLE IF NOT EXISTS financial_accounts (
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
    "CREATE INDEX IF NOT EXISTS idx_accounts_char ON financial_accounts(character_id)",
    // 18. loans
    """
    CREATE TABLE IF NOT EXISTS loans (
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
    "CREATE INDEX IF NOT EXISTS idx_loans_char ON loans(character_id)",
    // 19. life_events
    """
    CREATE TABLE IF NOT EXISTS life_events (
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
    "CREATE INDEX IF NOT EXISTS idx_life_events_year_seq ON life_events(year DESC, sequence_no DESC)",
    "CREATE INDEX IF NOT EXISTS idx_life_events_seq ON life_events(sequence_no DESC)",
    // 20. news_items
    """
    CREATE TABLE IF NOT EXISTS news_items (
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
    "CREATE INDEX IF NOT EXISTS idx_news_items_year_id ON news_items(year DESC, id DESC)",
    // 21. social_posts
    """
    CREATE TABLE IF NOT EXISTS social_posts (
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
    "CREATE INDEX IF NOT EXISTS idx_social_posts_year_month ON social_posts(year DESC, month DESC, id DESC)",
    // 22. achievements
    """
    CREATE TABLE IF NOT EXISTS achievements (
      code TEXT PRIMARY KEY NOT NULL,
      title TEXT NOT NULL,
      description TEXT NOT NULL,
      category TEXT NOT NULL,
      unlocked_year INTEGER,
      is_unlocked INTEGER NOT NULL
    )
    """.trimIndent(),
    // Helper tables
    """
    CREATE TABLE IF NOT EXISTS triggered_events (
      event_id TEXT PRIMARY KEY NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS meta_info (
      key TEXT PRIMARY KEY NOT NULL,
      value TEXT NOT NULL
    )
    """.trimIndent(),
  ) + v2TableDdlStatements + Stage4PoliticalEconomyPersistence.v3TableDdlStatements + Stage6ExpansionPersistence.v4TableDdlStatements

  /** Ensures the master index database has all required tables at [MASTER_SCHEMA_VERSION]. */
  fun ensureMasterSchema(conn: SQLiteConnection) {
    val currentVersion = conn.userVersion()
    if (currentVersion < MASTER_SCHEMA_VERSION) {
      conn.inTransaction {
        migrateMasterDatabase(this, currentVersion, MASTER_SCHEMA_VERSION)
      }
    }
  }

  /** Ensures a slot database has all 26 tables + helper tables at [SLOT_SCHEMA_VERSION]. */
  fun ensureSlotSchema(conn: SQLiteConnection) {
    val currentVersion = conn.userVersion()
    if (currentVersion < SLOT_SCHEMA_VERSION) {
      conn.inTransaction {
        migrateSlotDatabase(this, currentVersion, SLOT_SCHEMA_VERSION)
      }
    }
  }
}

/**
 * Applies incremental schema migrations to the master index database from [fromVersion] to [toVersion].
 */
fun migrateMasterDatabase(conn: SQLiteConnection, fromVersion: Int, toVersion: Int) {
  if (fromVersion >= toVersion) return
  if (fromVersion <= 0) {
    LifeverseSchema.masterDdlStatements.forEach { ddl ->
      conn.execSQL(ddl)
    }
  }
  for (version in (fromVersion.coerceAtLeast(1) + 1)..toVersion) {
    when (version) {
      // Future master schema migrations (e.g. 2 -> ALTER TABLE save_slots ...) go here.
      else -> Unit
    }
  }
  conn.setUserVersion(toVersion)
  conn.prepare(
    "INSERT INTO master_meta (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
  ).use { stmt ->
    stmt.bindText(1, "master_schema_version")
    stmt.bindText(2, toVersion.toString())
    stmt.step()
  }
}

/**
 * Applies incremental schema migrations to a save-slot database from [fromVersion] to [toVersion].
 * Version `0` initializes the full normalized schema directly at the latest version, while
 * upgrades from existing versions apply step-by-step transactional DDL migrations.
 */
fun migrateSlotDatabase(conn: SQLiteConnection, fromVersion: Int, toVersion: Int) {
  if (fromVersion >= toVersion) return
  // SAVEPOINT works both standalone and nested inside ensureSlotSchema's BEGIN IMMEDIATE transaction.
  conn.execSQL("SAVEPOINT lifeverse_migrate_slot")
  var released = false
  try {
    if (fromVersion <= 0) {
      LifeverseSchema.slotDdlStatements.forEach { ddl ->
        conn.execSQL(ddl)
      }
    } else {
      for (version in (fromVersion + 1)..toVersion) {
        when (version) {
          2 -> migrateSlotV1ToV2(conn)
          3 -> migrateSlotV2ToV3(conn)
          4 -> migrateSlotV3ToV4(conn)
          else -> Unit
        }
      }
    }
    conn.setUserVersion(toVersion)
    conn.prepare(
      "INSERT INTO meta_info (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
    ).use { stmt ->
      stmt.bindText(1, LifeverseSchema.META_KEY_SCHEMA_VERSION)
      stmt.bindText(2, toVersion.toString())
      stmt.step()
    }
    conn.execSQL("RELEASE SAVEPOINT lifeverse_migrate_slot")
    released = true
  } finally {
    if (!released) {
      runCatching { conn.execSQL("ROLLBACK TO SAVEPOINT lifeverse_migrate_slot") }
      runCatching { conn.execSQL("RELEASE SAVEPOINT lifeverse_migrate_slot") }
    }
  }
}

private fun migrateSlotV1ToV2(conn: SQLiteConnection) {
  val countryAlterStatements = listOf(
    "macro_cycle" to "ALTER TABLE countries ADD COLUMN macro_cycle TEXT NOT NULL DEFAULT 'STEADY'",
    "population_millions" to "ALTER TABLE countries ADD COLUMN population_millions REAL NOT NULL DEFAULT 0.0",
    "healthcare_index" to "ALTER TABLE countries ADD COLUMN healthcare_index INTEGER NOT NULL DEFAULT 70",
    "education_index" to "ALTER TABLE countries ADD COLUMN education_index INTEGER NOT NULL DEFAULT 70",
  )
  countryAlterStatements.forEach { (columnName, alterSql) ->
    if (!conn.columnExists("countries", columnName)) {
      conn.execSQL(alterSql)
    }
  }
  LifeverseSchema.v2TableDdlStatements.forEach { ddl ->
    conn.execSQL(ddl)
  }
}

private fun migrateSlotV2ToV3(conn: SQLiteConnection) {
  val businessAlterStatements = listOf(
    "wage_per_employee_annual" to "ALTER TABLE businesses ADD COLUMN wage_per_employee_annual INTEGER NOT NULL DEFAULT 0",
    "is_publicly_owned" to "ALTER TABLE businesses ADD COLUMN is_publicly_owned INTEGER NOT NULL DEFAULT 0",
    "public_ownership_pct" to "ALTER TABLE businesses ADD COLUMN public_ownership_pct REAL NOT NULL DEFAULT 0.0",
    "subsidy_received_total" to "ALTER TABLE businesses ADD COLUMN subsidy_received_total INTEGER NOT NULL DEFAULT 0",
  )
  businessAlterStatements.forEach { (columnName, alterSql) ->
    if (!conn.columnExists("businesses", columnName)) {
      conn.execSQL(alterSql)
    }
  }
  Stage4PoliticalEconomyPersistence.v3TableDdlStatements.forEach { ddl ->
    conn.execSQL(ddl)
  }
}

private fun migrateSlotV3ToV4(conn: SQLiteConnection) {
  val propertyAlters = listOf(
    "interior_style" to "ALTER TABLE properties ADD COLUMN interior_style TEXT NOT NULL DEFAULT 'BASIC'",
    "is_primary_residence" to "ALTER TABLE properties ADD COLUMN is_primary_residence INTEGER NOT NULL DEFAULT 0",
    "lifestyle_prestige" to "ALTER TABLE properties ADD COLUMN lifestyle_prestige INTEGER NOT NULL DEFAULT 0",
  )
  propertyAlters.forEach { (col, sql) ->
    if (!conn.columnExists("properties", col)) conn.execSQL(sql)
  }
  val npcAlters = listOf(
    "temperament" to "ALTER TABLE npc_details ADD COLUMN temperament TEXT NOT NULL DEFAULT 'Balanced'",
    "ambition_score" to "ALTER TABLE npc_details ADD COLUMN ambition_score INTEGER NOT NULL DEFAULT 55",
    "memories_summary" to "ALTER TABLE npc_details ADD COLUMN memories_summary TEXT NOT NULL DEFAULT ''",
    "school_origin" to "ALTER TABLE npc_details ADD COLUMN school_origin INTEGER NOT NULL DEFAULT 0",
  )
  npcAlters.forEach { (col, sql) ->
    if (!conn.columnExists("npc_details", col)) conn.execSQL(sql)
  }
  Stage6ExpansionPersistence.v4TableDdlStatements.forEach { ddl ->
    conn.execSQL(ddl)
  }
}
