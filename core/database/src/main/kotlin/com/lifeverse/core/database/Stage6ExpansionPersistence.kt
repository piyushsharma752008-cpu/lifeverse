package com.lifeverse.core.database

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.lifeverse.core.model.CareerWorkplaceState
import com.lifeverse.core.model.ChildhoodProfile
import com.lifeverse.core.model.ClubMembership
import com.lifeverse.core.model.CrimeCategory
import com.lifeverse.core.model.CriminalProfile
import com.lifeverse.core.model.CriminalRecordEntry
import com.lifeverse.core.model.DeferredEventTrigger
import com.lifeverse.core.model.DynastyState
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.FameProfile
import com.lifeverse.core.model.FamilySecretRecord
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GenerationRecord
import com.lifeverse.core.model.LuxuryAssetCategory
import com.lifeverse.core.model.LuxuryAssetRecord
import com.lifeverse.core.model.PrisonState
import com.lifeverse.core.model.SchoolClubType
import com.lifeverse.core.model.VehicleCategory
import com.lifeverse.core.model.VehicleRecord
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Schema v4 normalized persistence tables and metadata for Generational Lineage,
 * Crime & Prison, Vehicles & Luxury Lifestyle, Fame, Childhood Clubs, Workplace State, and Deferred Events.
 */
internal object Stage6ExpansionPersistence {

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private const val META_DYNASTY_HEADER = "stage6_dynasty_header"
  private const val META_CRIMINAL_PROFILE = "stage6_criminal_profile"
  private const val META_PRISON_STATE = "stage6_prison_state"
  private const val META_FAME_PROFILE = "stage6_fame_profile"
  private const val META_CHILDHOOD_PROFILE = "stage6_childhood_profile"
  private const val META_WORKPLACE_STATE = "stage6_workplace_state"
  private const val META_STORY_FLAGS = "stage6_story_flags"

  val v4TableDdlStatements: List<String> = listOf(
    """
    CREATE TABLE IF NOT EXISTS generation_records (
      generation_number INTEGER PRIMARY KEY NOT NULL,
      character_id INTEGER NOT NULL,
      full_name TEXT NOT NULL,
      birth_year INTEGER NOT NULL,
      death_year INTEGER NOT NULL,
      lifespan INTEGER NOT NULL,
      country_id TEXT NOT NULL,
      city_name TEXT NOT NULL,
      peak_occupation TEXT NOT NULL,
      highest_political_office TEXT,
      peak_net_worth INTEGER NOT NULL,
      fame_level INTEGER NOT NULL,
      was_incarcerated INTEGER NOT NULL,
      achievements_unlocked INTEGER NOT NULL,
      legacy_highlight TEXT NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS family_secrets (
      id TEXT PRIMARY KEY NOT NULL,
      title TEXT NOT NULL,
      description TEXT NOT NULL,
      severity INTEGER NOT NULL,
      revealed_year INTEGER,
      is_discovered INTEGER NOT NULL,
      is_resolved INTEGER NOT NULL,
      reputation_risk INTEGER NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS criminal_records (
      id INTEGER PRIMARY KEY NOT NULL,
      year INTEGER NOT NULL,
      category TEXT NOT NULL,
      offense_title TEXT NOT NULL,
      outcome TEXT NOT NULL,
      sentence_years INTEGER NOT NULL,
      fine_amount INTEGER NOT NULL,
      is_expunged INTEGER NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS vehicles (
      id INTEGER PRIMARY KEY NOT NULL,
      owner_char_id INTEGER NOT NULL,
      country_id TEXT NOT NULL,
      name TEXT NOT NULL,
      category TEXT NOT NULL,
      purchase_price INTEGER NOT NULL,
      current_value INTEGER NOT NULL,
      condition_pct INTEGER NOT NULL,
      annual_maintenance_cost INTEGER NOT NULL,
      prestige_bonus INTEGER NOT NULL,
      purchased_year INTEGER NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS luxury_assets (
      id INTEGER PRIMARY KEY NOT NULL,
      owner_char_id INTEGER NOT NULL,
      name TEXT NOT NULL,
      category TEXT NOT NULL,
      purchase_price INTEGER NOT NULL,
      current_value INTEGER NOT NULL,
      prestige_bonus INTEGER NOT NULL,
      purchased_year INTEGER NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS school_clubs (
      club_type TEXT PRIMARY KEY NOT NULL,
      stage TEXT NOT NULL,
      role TEXT NOT NULL,
      joined_year INTEGER NOT NULL,
      competitions_won INTEGER NOT NULL,
      is_active INTEGER NOT NULL
    )
    """.trimIndent(),
    """
    CREATE TABLE IF NOT EXISTS deferred_events (
      id TEXT PRIMARY KEY NOT NULL,
      trigger_year INTEGER NOT NULL,
      event_id TEXT NOT NULL,
      category TEXT NOT NULL,
      title TEXT NOT NULL,
      context_tag TEXT NOT NULL,
      origin_summary TEXT NOT NULL
    )
    """.trimIndent(),
  )

  fun syncStage6Tables(conn: SQLiteConnection, snapshot: GameSnapshot) {
    conn.execSQL("DELETE FROM generation_records")
    conn.executeBatch(
      """
      INSERT INTO generation_records (
        generation_number, character_id, full_name, birth_year, death_year, lifespan,
        country_id, city_name, peak_occupation, highest_political_office, peak_net_worth,
        fame_level, was_incarcerated, achievements_unlocked, legacy_highlight
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.dynastyState.ancestors,
    ) { g ->
      bindInt(1, g.generationNumber)
      bindLong(2, g.characterId)
      bindText(3, g.fullName)
      bindInt(4, g.birthYear)
      bindInt(5, g.deathYear)
      bindInt(6, g.lifespan)
      bindText(7, g.countryId)
      bindText(8, g.cityName)
      bindText(9, g.peakOccupation)
      bindNullableText(10, g.highestPoliticalOffice)
      bindLong(11, g.peakNetWorth)
      bindInt(12, g.fameLevel)
      bindBooleanInt(13, g.wasIncarcerated)
      bindInt(14, g.achievementsUnlocked)
      bindText(15, g.legacyHighlight)
    }

    conn.execSQL("DELETE FROM family_secrets")
    conn.executeBatch(
      """
      INSERT INTO family_secrets (
        id, title, description, severity, revealed_year, is_discovered, is_resolved, reputation_risk
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.dynastyState.familySecrets,
    ) { s ->
      bindText(1, s.id)
      bindText(2, s.title)
      bindText(3, s.description)
      bindInt(4, s.severity)
      bindNullableInt(5, s.revealedYear)
      bindBooleanInt(6, s.isDiscovered)
      bindBooleanInt(7, s.isResolved)
      bindInt(8, s.reputationRisk)
    }

    conn.execSQL("DELETE FROM criminal_records")
    conn.executeBatch(
      """
      INSERT INTO criminal_records (
        id, year, category, offense_title, outcome, sentence_years, fine_amount, is_expunged
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.criminalProfile.criminalRecords,
    ) { r ->
      bindLong(1, r.id)
      bindInt(2, r.year)
      bindText(3, r.category.name)
      bindText(4, r.offenseTitle)
      bindText(5, r.outcome)
      bindInt(6, r.sentenceYears)
      bindLong(7, r.fineAmount)
      bindBooleanInt(8, r.isExpunged)
    }

    conn.execSQL("DELETE FROM vehicles")
    conn.executeBatch(
      """
      INSERT INTO vehicles (
        id, owner_char_id, country_id, name, category, purchase_price, current_value,
        condition_pct, annual_maintenance_cost, prestige_bonus, purchased_year
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.vehicles,
    ) { v ->
      bindLong(1, v.id)
      bindLong(2, v.ownerCharId)
      bindText(3, v.countryId)
      bindText(4, v.name)
      bindText(5, v.category.name)
      bindLong(6, v.purchasePrice)
      bindLong(7, v.currentValue)
      bindInt(8, v.conditionPct)
      bindLong(9, v.annualMaintenanceCost)
      bindInt(10, v.prestigeBonus)
      bindInt(11, v.purchasedYear)
    }

    conn.execSQL("DELETE FROM luxury_assets")
    conn.executeBatch(
      """
      INSERT INTO luxury_assets (
        id, owner_char_id, name, category, purchase_price, current_value, prestige_bonus, purchased_year
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.luxuryAssets,
    ) { a ->
      bindLong(1, a.id)
      bindLong(2, a.ownerCharId)
      bindText(3, a.name)
      bindText(4, a.category.name)
      bindLong(5, a.purchasePrice)
      bindLong(6, a.currentValue)
      bindInt(7, a.prestigeBonus)
      bindInt(8, a.purchasedYear)
    }

    conn.execSQL("DELETE FROM school_clubs")
    conn.executeBatch(
      """
      INSERT INTO school_clubs (
        club_type, stage, role, joined_year, competitions_won, is_active
      ) VALUES (?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.childhoodProfile.clubs,
    ) { c ->
      bindText(1, c.clubType.name)
      bindText(2, c.stage.name)
      bindText(3, c.role)
      bindInt(4, c.joinedYear)
      bindInt(5, c.competitionsWon)
      bindBooleanInt(6, c.isActive)
    }

    conn.execSQL("DELETE FROM deferred_events")
    conn.executeBatch(
      """
      INSERT INTO deferred_events (
        id, trigger_year, event_id, category, title, context_tag, origin_summary
      ) VALUES (?, ?, ?, ?, ?, ?, ?)
      """.trimIndent(),
      snapshot.deferredEvents,
    ) { d ->
      bindText(1, d.id)
      bindInt(2, d.triggerYear)
      bindText(3, d.eventId)
      bindText(4, d.category.name)
      bindText(5, d.title)
      bindText(6, d.contextTag)
      bindText(7, d.originSummary)
    }

    val metaPairs = listOf(
      META_DYNASTY_HEADER to json.encodeToString(
        DynastyState.serializer(),
        snapshot.dynastyState.copy(ancestors = emptyList(), familySecrets = emptyList()),
      ),
      META_CRIMINAL_PROFILE to json.encodeToString(
        CriminalProfile.serializer(),
        snapshot.criminalProfile.copy(criminalRecords = emptyList()),
      ),
      META_PRISON_STATE to json.encodeToString(PrisonState.serializer(), snapshot.prisonState),
      META_FAME_PROFILE to json.encodeToString(FameProfile.serializer(), snapshot.fameProfile),
      META_CHILDHOOD_PROFILE to json.encodeToString(
        ChildhoodProfile.serializer(),
        snapshot.childhoodProfile.copy(clubs = emptyList()),
      ),
      META_WORKPLACE_STATE to json.encodeToString(CareerWorkplaceState.serializer(), snapshot.workplaceState),
      META_STORY_FLAGS to json.encodeToString(SetSerializer(String.serializer()), snapshot.storyFlags),
    )
    conn.executeBatch(
      "INSERT INTO meta_info (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
      metaPairs,
    ) { (k, v) ->
      bindText(1, k)
      bindText(2, v)
    }
  }

  data class Stage6ReadData(
    val dynastyState: DynastyState = DynastyState(),
    val criminalProfile: CriminalProfile = CriminalProfile(),
    val prisonState: PrisonState = PrisonState(),
    val fameProfile: FameProfile = FameProfile(),
    val vehicles: List<VehicleRecord> = emptyList(),
    val luxuryAssets: List<LuxuryAssetRecord> = emptyList(),
    val childhoodProfile: ChildhoodProfile = ChildhoodProfile(),
    val workplaceState: CareerWorkplaceState = CareerWorkplaceState(),
    val deferredEvents: List<DeferredEventTrigger> = emptyList(),
    val storyFlags: Set<String> = emptySet(),
  )

  fun readStage6Data(conn: SQLiteConnection): Stage6ReadData {
    val ancestors = conn.queryList(
      """
      SELECT generation_number, character_id, full_name, birth_year, death_year, lifespan,
             country_id, city_name, peak_occupation, highest_political_office, peak_net_worth,
             fame_level, was_incarcerated, achievements_unlocked, legacy_highlight
      FROM generation_records
      ORDER BY generation_number ASC
      """.trimIndent(),
    ) { s ->
      GenerationRecord(
        generationNumber = s.getInt(0),
        characterId = s.getLong(1),
        fullName = s.getText(2),
        birthYear = s.getInt(3),
        deathYear = s.getInt(4),
        lifespan = s.getInt(5),
        countryId = s.getText(6),
        cityName = s.getText(7),
        peakOccupation = s.getText(8),
        highestPoliticalOffice = s.getNullableText(9),
        peakNetWorth = s.getLong(10),
        fameLevel = s.getInt(11),
        wasIncarcerated = s.getBooleanInt(12),
        achievementsUnlocked = s.getInt(13),
        legacyHighlight = s.getText(14),
      )
    }
    val secrets = conn.queryList(
      "SELECT id, title, description, severity, revealed_year, is_discovered, is_resolved, reputation_risk FROM family_secrets",
    ) { s ->
      FamilySecretRecord(
        id = s.getText(0),
        title = s.getText(1),
        description = s.getText(2),
        severity = s.getInt(3),
        revealedYear = s.getNullableInt(4),
        isDiscovered = s.getBooleanInt(5),
        isResolved = s.getBooleanInt(6),
        reputationRisk = s.getInt(7),
      )
    }
    val criminalRecords = conn.queryList(
      "SELECT id, year, category, offense_title, outcome, sentence_years, fine_amount, is_expunged FROM criminal_records ORDER BY id ASC",
    ) { s ->
      CriminalRecordEntry(
        id = s.getLong(0),
        year = s.getInt(1),
        category = s.getEnum(2, CrimeCategory.PETTY_OFFENSE),
        offenseTitle = s.getText(3),
        outcome = s.getText(4),
        sentenceYears = s.getInt(5),
        fineAmount = s.getLong(6),
        isExpunged = s.getBooleanInt(7),
      )
    }
    val vehicles = conn.queryList(
      """
      SELECT id, owner_char_id, country_id, name, category, purchase_price, current_value,
             condition_pct, annual_maintenance_cost, prestige_bonus, purchased_year
      FROM vehicles ORDER BY id ASC
      """.trimIndent(),
    ) { s ->
      VehicleRecord(
        id = s.getLong(0),
        ownerCharId = s.getLong(1),
        countryId = s.getText(2),
        name = s.getText(3),
        category = s.getEnum(4, VehicleCategory.COMMUTER),
        purchasePrice = s.getLong(5),
        currentValue = s.getLong(6),
        conditionPct = s.getInt(7),
        annualMaintenanceCost = s.getLong(8),
        prestigeBonus = s.getInt(9),
        purchasedYear = s.getInt(10),
      )
    }
    val luxuryAssets = conn.queryList(
      "SELECT id, owner_char_id, name, category, purchase_price, current_value, prestige_bonus, purchased_year FROM luxury_assets ORDER BY id ASC",
    ) { s ->
      LuxuryAssetRecord(
        id = s.getLong(0),
        ownerCharId = s.getLong(1),
        name = s.getText(2),
        category = s.getEnum(3, LuxuryAssetCategory.WATCH),
        purchasePrice = s.getLong(4),
        currentValue = s.getLong(5),
        prestigeBonus = s.getInt(6),
        purchasedYear = s.getInt(7),
      )
    }
    val clubs = conn.queryList(
      "SELECT club_type, stage, role, joined_year, competitions_won, is_active FROM school_clubs",
    ) { s ->
      ClubMembership(
        clubType = s.getEnum(0, SchoolClubType.DEBATE),
        stage = s.getEnum(1, EducationStage.SECONDARY),
        role = s.getText(2),
        joinedYear = s.getInt(3),
        competitionsWon = s.getInt(4),
        isActive = s.getBooleanInt(5),
      )
    }
    val deferred = conn.queryList(
      "SELECT id, trigger_year, event_id, category, title, context_tag, origin_summary FROM deferred_events",
    ) { s ->
      DeferredEventTrigger(
        id = s.getText(0),
        triggerYear = s.getInt(1),
        eventId = s.getText(2),
        category = s.getEnum(3, EventCategory.RANDOM),
        title = s.getText(4),
        contextTag = s.getText(5),
        originSummary = s.getText(6),
      )
    }

    val dynastyHeader = readMeta(conn, META_DYNASTY_HEADER)
      ?.let { runCatching { json.decodeFromString(DynastyState.serializer(), it) }.getOrNull() }
      ?: DynastyState()
    val criminalHeader = readMeta(conn, META_CRIMINAL_PROFILE)
      ?.let { runCatching { json.decodeFromString(CriminalProfile.serializer(), it) }.getOrNull() }
      ?: CriminalProfile()
    val prisonState = readMeta(conn, META_PRISON_STATE)
      ?.let { runCatching { json.decodeFromString(PrisonState.serializer(), it) }.getOrNull() }
      ?: PrisonState()
    val fameProfile = readMeta(conn, META_FAME_PROFILE)
      ?.let { runCatching { json.decodeFromString(FameProfile.serializer(), it) }.getOrNull() }
      ?: FameProfile()
    val childhoodHeader = readMeta(conn, META_CHILDHOOD_PROFILE)
      ?.let { runCatching { json.decodeFromString(ChildhoodProfile.serializer(), it) }.getOrNull() }
      ?: ChildhoodProfile()
    val workplaceState = readMeta(conn, META_WORKPLACE_STATE)
      ?.let { runCatching { json.decodeFromString(CareerWorkplaceState.serializer(), it) }.getOrNull() }
      ?: CareerWorkplaceState()
    val storyFlags = readMeta(conn, META_STORY_FLAGS)
      ?.let { runCatching { json.decodeFromString(SetSerializer(String.serializer()), it) }.getOrNull() }
      ?: emptySet()

    return Stage6ReadData(
      dynastyState = dynastyHeader.copy(ancestors = ancestors, familySecrets = secrets),
      criminalProfile = criminalHeader.copy(criminalRecords = criminalRecords),
      prisonState = prisonState,
      fameProfile = fameProfile,
      vehicles = vehicles,
      luxuryAssets = luxuryAssets,
      childhoodProfile = childhoodHeader.copy(clubs = clubs),
      workplaceState = workplaceState,
      deferredEvents = deferred,
      storyFlags = storyFlags,
    )
  }

  private fun readMeta(conn: SQLiteConnection, key: String): String? =
    conn.queryFirstOrNull("SELECT value FROM meta_info WHERE key = ? LIMIT 1", { bindText(1, key) }) {
      it.getText(0)
    }
}
