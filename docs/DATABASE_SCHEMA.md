# PROJECT: LIFEVERSE — Relational SQLite Database Schema & Persistence Spec

> **Document Status**: Stage 1 Architecture Baseline  
> **Driver Abstraction**: `androidx.sqlite:sqlite:2.7.1` (`AndroidSQLiteDriver` on Android, `BundledSQLiteDriver` in JVM tests, `NativeSQLiteDriver` path for iOS)  
> **Schema Version**: `1` (`PRAGMA user_version = 1`)  
> **Storage Topology**: 1 Master Registry DB (`lifeverse_master.db`) + 1 Isolated Relational DB per Save Slot (`<slotId>.db`)

---

## 1. Two-Tier Database Topology

LIFEVERSE separates global slot metadata from per-life simulation worlds rather than storing multiple saves inside one monolithic database or serializing giant JSON blobs.

```text
app_files/databases/
├── lifeverse_master.db          # Global slot registry (table: save_slots)
├── lifeverse_master.db-wal      # WAL journal (when active)
├── lifeverse_master.db-shm      # WAL shared memory index
└── slots/
    ├── slot_01.db               # 22 normalized relational tables for Slot 01
    ├── slot_01.db-wal
    ├── slot_01.db-shm
    ├── slot_01.db.bak           # Verified atomic backup snapshot
    └── slot_02.db               # Completely isolated Slot 02 world
```

### Why Master + Per-Slot Databases?
1. **O(1) Slot Picker Startup**: Listing saves reads only `lifeverse_master.db` (`save_slots`) without opening or querying large event/character histories.
2. **Fault Isolation**: If a write error ever impacts one save file, every other save slot remains untouched.
3. **Trivial Backup, Restore & Deletion**: Backing up or deleting a save operates cleanly on `<slotId>.db` and `<slotId>.db.bak` without multi-table cascade locks across unrelated lives.
4. **Relational Scalability**: Each save holds 22 indexed tables, enabling `LIMIT`/`OFFSET` pagination on thousands of `life_events`, `news_items`, and NPC `characters` with constant memory usage.

---

## 2. Master Database: `lifeverse_master.db`

### Table: `save_slots` (Maps to `SaveSlotSummary`)

| Column | SQLite Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `slot_id` | `TEXT` | `PRIMARY KEY` | Stable UUID/slug identifying `<slotId>.db`. |
| `slot_name` | `TEXT` | `NOT NULL` | Player-chosen save label. |
| `player_name` | `TEXT` | `NOT NULL` | Cached full name of active player character. |
| `age` | `INTEGER` | `NOT NULL` | Cached player age in years. |
| `country_id` | `TEXT` | `NOT NULL` | Active country code (`IN`, `US`, `UK`). |
| `country_name` | `TEXT` | `NOT NULL` | Display name of active country. |
| `occupation_title` | `TEXT` | `NOT NULL` | Cached current career/student/retired title. |
| `wealth` | `INTEGER` | `NOT NULL` | Cached player net worth (`cash + savings + retirementSavings - debt`). |
| `currency_symbol` | `TEXT` | `NOT NULL` | Country currency symbol (`₹`, `$`, `£`). |
| `current_year` | `INTEGER` | `NOT NULL` | Cached simulation year from `world_state`. |
| `is_alive` | `INTEGER` | `NOT NULL DEFAULT 1` | Boolean flag (`1` alive, `0` deceased). |
| `updated_at_epoch_ms` | `INTEGER` | `NOT NULL` | Last save timestamp (UTC epoch ms). |
| `schema_version` | `INTEGER` | `NOT NULL` | Schema version of `<slotId>.db`. |
| `has_backup` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` when `<slotId>.db.bak` exists and is valid. |
| `is_healthy` | `INTEGER` | `NOT NULL DEFAULT 1` | Result of latest integrity verification. |

**Index**:
- `CREATE INDEX IF NOT EXISTS idx_save_slots_updated ON save_slots(updated_at_epoch_ms DESC);`

---

## 3. Per-Slot Database: `<slotId>.db` (22 Normalized Tables)

All 22 tables below enforce `PRAGMA foreign_keys = ON;`. Booleans are stored as `INTEGER` (`0`/`1`), currency amounts as `INTEGER` (`Long` in Kotlin to avoid floating-point drift), and decimal rates/indices as `REAL` (`Double`).

### 3.1 World & Geography Tables (4 Tables)

#### 1. `world_state` (`WorldState`)
Single-row simulation clock, seed, and macro baseline (`id = 1`).

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY CHECK (id = 1)` | Enforces single world header row per slot DB. |
| `save_slot_id` | `TEXT` | `NOT NULL` | Matches `save_slots.slot_id`. |
| `save_version` | `INTEGER` | `NOT NULL` | Mirrors save format revision. |
| `seed` | `INTEGER` | `NOT NULL` | Initial deterministic seed. |
| `rng_state_0` | `INTEGER` | `NOT NULL` | `RngState.state0` (`Xoroshiro128+` lane 0). |
| `rng_state_1` | `INTEGER` | `NOT NULL` | `RngState.state1` (`Xoroshiro128+` lane 1). |
| `current_year` | `INTEGER` | `NOT NULL` | `SimDate.year`. |
| `current_month` | `INTEGER` | `NOT NULL CHECK (current_month BETWEEN 1 AND 12)` | `SimDate.month`. |
| `current_day` | `INTEGER` | `NOT NULL CHECK (current_day BETWEEN 1 AND 31)` | `SimDate.day`. |
| `difficulty` | `TEXT` | `NOT NULL` | `Difficulty` enum name (`STORY`, `REALISTIC`, `HARDCORE`). |
| `scenario` | `TEXT` | `NOT NULL` | `StartingScenario` enum name. |
| `player_character_id` | `INTEGER` | `NOT NULL` | Active protagonist ID in `characters(id)`. |
| `active_country_id` | `TEXT` | `NOT NULL REFERENCES countries(id)` | Player's current country of residence. |
| `inflation_index` | `REAL` | `NOT NULL DEFAULT 1.0` | Cumulative global CPI multiplier. |
| `global_gdp_growth_pct` | `REAL` | `NOT NULL` | Global macroeconomic growth rate. |
| `next_sequence_no` | `INTEGER` | `NOT NULL DEFAULT 1` | Monotonic counter for `life_events.sequence_no`. |
| `pending_event_json` | `TEXT` | `NULL` | Serialized `PendingEventPrompt` if awaiting player choice. |
| `triggered_event_ids_json` | `TEXT` | `NOT NULL DEFAULT '[]'` | JSON array of non-repeatable triggered event IDs. |

#### 2. `countries` (`CountryConfig` summary + `CountryRuntimeState`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `TEXT` | `PRIMARY KEY` | `IN`, `US`, `UK`. |
| `name` | `TEXT` | `NOT NULL` | Country display name. |
| `config_version` | `INTEGER` | `NOT NULL` | Static catalog version (`CountryConfig.configVersion`). |
| `currency_code` | `TEXT` | `NOT NULL` | `INR`, `USD`, `GBP`. |
| `gdp_growth_pct` | `REAL` | `NOT NULL` | Runtime GDP growth (%). |
| `inflation_pct` | `REAL` | `NOT NULL` | Runtime annual inflation (%). |
| `unemployment_pct` | `REAL` | `NOT NULL` | Runtime unemployment (%). |
| `ruling_party_id` | `TEXT` | `NULL` | Active ruling `political_parties(id)`. |
| `government_approval` | `INTEGER` | `NOT NULL` | `0..100` approval rating. |
| `next_election_year` | `INTEGER` | `NOT NULL` | Next scheduled national election year. |
| `diplomacy_score` | `INTEGER` | `NOT NULL` | `0..100` international standing score. |

#### 3. `regions` (`RegionConfig`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `TEXT` | `PRIMARY KEY` | Unique region ID. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Parent country. |
| `name` | `TEXT` | `NOT NULL` | State / Province / Nation name. |
| `division_type` | `TEXT` | `NOT NULL` | e.g., State, Federal District, Constituent Country. |
| `population_millions` | `REAL` | `NOT NULL` | Regional population metric. |
| `prosperity_index` | `REAL` | `NOT NULL` | Economic vitality multiplier. |

#### 4. `cities` (`CityConfig`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `TEXT` | `PRIMARY KEY` | Unique city ID. |
| `region_id` | `TEXT` | `NOT NULL REFERENCES regions(id) ON DELETE CASCADE` | Parent region. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Denormalized for fast country-wide city filtering. |
| `name` | `TEXT` | `NOT NULL` | City display name. |
| `cost_of_living_index` | `REAL` | `NOT NULL` | Multiplier on monthly expenses & housing. |
| `job_market_index` | `REAL` | `NOT NULL` | Hiring/promotion probability modifier. |
| `crime_index` | `REAL` | `NOT NULL` | Safety / random risk modifier. |

---

### 3.2 Character, Education & Career Tables (5 Tables)

#### 5. `characters` (`Character`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Character identifier (`player_character_id` points here). |
| `is_player` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` for protagonist, `0` for simulated NPCs. |
| `full_name` | `TEXT` | `NOT NULL` | Full display name. |
| `gender` | `TEXT` | `NOT NULL` | `Gender` enum (`MALE`, `FEMALE`, `NON_BINARY`). |
| `birth_year` | `INTEGER` | `NOT NULL` | `SimDate.year`. |
| `birth_month` | `INTEGER` | `NOT NULL` | `SimDate.month`. |
| `birth_day` | `INTEGER` | `NOT NULL` | `SimDate.day`. |
| `death_year` | `INTEGER` | `NULL` | Year of death if deceased. |
| `is_alive` | `INTEGER` | `NOT NULL DEFAULT 1` | Living status (`1`/`0`). |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id)` | Current country. |
| `city_id` | `TEXT` | `NOT NULL REFERENCES cities(id)` | Current city. |
| `background_tier` | `TEXT` | `NOT NULL` | `BackgroundTier` enum. |
| `family_background_label` | `TEXT` | `NOT NULL` | Family upbringing label. |
| `ambition` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `intelligence` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `creativity` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `discipline` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `charisma` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `empathy` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `sociability` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `risk_tolerance` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `patience` | `INTEGER` | `NOT NULL` | `PersonalityTraits` (`0..100`). |
| `health` | `INTEGER` | `NOT NULL` | `0..100` vitality. |
| `happiness` | `INTEGER` | `NOT NULL` | `0..100` mood. |
| `looks` | `INTEGER` | `NOT NULL` | `0..100` appearance. |
| `reputation` | `INTEGER` | `NOT NULL` | `0..100` social standing. |
| `karma` | `INTEGER` | `NOT NULL` | `0..100` ethical balance. |
| `stress` | `INTEGER` | `NOT NULL` | `0..100` burnout pressure. |
| `cash` | `INTEGER` | `NOT NULL` | Liquid checking/wallet balance. |
| `savings` | `INTEGER` | `NOT NULL` | Total savings balance. |
| `debt` | `INTEGER` | `NOT NULL` | Total outstanding debt. |
| `retirement_savings` | `INTEGER` | `NOT NULL` | Long-term pension/401k/PPF balance. |
| `monthly_income` | `INTEGER` | `NOT NULL` | Current monthly net/gross cash inflow. |
| `monthly_expenses` | `INTEGER` | `NOT NULL` | Current monthly baseline expenses. |
| `marital_status` | `TEXT` | `NOT NULL` | `MaritalStatus` enum. |
| `education_stage` | `TEXT` | `NOT NULL` | Highest `EducationStage` enum. |
| `education_description` | `TEXT` | `NOT NULL` | Summary credential label. |
| `occupation_id` | `TEXT` | `NULL` | Profession catalog ID. |
| `occupation_title` | `TEXT` | `NOT NULL` | Current job/role title. |
| `employer_name` | `TEXT` | `NOT NULL` | Current employer or self-employed label. |
| `career_level` | `INTEGER` | `NOT NULL` | Seniority tier. |
| `job_performance` | `INTEGER` | `NOT NULL` | `0..100` work rating. |
| `work_experience_years` | `INTEGER` | `NOT NULL` | Cumulative career years. |

#### 6. `political_profiles` (`PoliticalProfile`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `character_id` | `INTEGER` | `PRIMARY KEY REFERENCES characters(id) ON DELETE CASCADE` | 1:1 extension of `characters`. |
| `political_influence` | `INTEGER` | `NOT NULL DEFAULT 5` | Clout score (`0..100`). |
| `public_trust` | `INTEGER` | `NOT NULL DEFAULT 50` | Public credibility (`0..100`). |
| `political_reputation` | `INTEGER` | `NOT NULL DEFAULT 50` | Media/establishment standing (`0..100`). |
| `party_id` | `TEXT` | `NULL REFERENCES political_parties(id) ON DELETE SET NULL` | Active party affiliation. |
| `party_loyalty` | `INTEGER` | `NOT NULL DEFAULT 0` | Standing within party (`0..100`). |
| `public_approval` | `INTEGER` | `NOT NULL DEFAULT 50` | Voter approval (`0..100`). |
| `political_connections` | `INTEGER` | `NOT NULL DEFAULT 5` | Backroom/donor network (`0..100`). |
| `political_experience` | `INTEGER` | `NOT NULL DEFAULT 0` | Years/points in civic life. |
| `campaign_experience` | `INTEGER` | `NOT NULL DEFAULT 0` | Campaigns run. |
| `current_office_id` | `TEXT` | `NULL` | Held `PoliticalOfficeConfig.id`. |
| `current_office_title` | `TEXT` | `NULL` | Held office title. |
| `office_start_year` | `INTEGER` | `NULL` | Term start year. |
| `office_term_end_year` | `INTEGER` | `NULL` | Term expiration year. |
| `is_party_leader` | `INTEGER` | `NOT NULL DEFAULT 0` | Boolean leader flag. |
| `ideology_economic` | `INTEGER` | `NOT NULL DEFAULT 50` | `0` (state-led) .. `100` (free-market). |
| `ideology_social` | `INTEGER` | `NOT NULL DEFAULT 50` | `0` (traditional) .. `100` (progressive). |

#### 7. `relationships` (`RelationshipRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Relationship row ID. |
| `source_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Subject character (typically player). |
| `target_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Related NPC character. |
| `target_name` | `TEXT` | `NOT NULL` | Snapshot/cached NPC name for fast list queries. |
| `target_age` | `INTEGER` | `NOT NULL` | Cached NPC age. |
| `target_occupation` | `TEXT` | `NOT NULL` | Cached NPC role. |
| `relation_type` | `TEXT` | `NOT NULL` | `RelationshipType` (`PARENT`, `SIBLING`, `FRIEND`, `PARTNER`, `SPOUSE`, `CHILD`, `COLLEAGUE`, `RIVAL`, `EXTENDED`). |
| `closeness` | `INTEGER` | `NOT NULL` | `0..100` bond strength. |
| `trust` | `INTEGER` | `NOT NULL` | `0..100` reliability. |
| `romance` | `INTEGER` | `NOT NULL` | `0..100` romantic intensity. |
| `drama` | `INTEGER` | `NOT NULL` | `0..100` conflict meter. |
| `started_year` | `INTEGER` | `NOT NULL` | Year bond began. |
| `is_active` | `INTEGER` | `NOT NULL DEFAULT 1` | `0` if estranged/ended. |
| `target_alive` | `INTEGER` | `NOT NULL DEFAULT 1` | Mirrors target NPC mortality. |

#### 8. `education_records` (`EducationRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Record ID. |
| `character_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Student character. |
| `stage` | `TEXT` | `NOT NULL` | `EducationStage` enum. |
| `institution_name` | `TEXT` | `NOT NULL` | School/university name. |
| `field_of_study` | `TEXT` | `NOT NULL` | Major or track. |
| `start_year` | `INTEGER` | `NOT NULL` | Enrollment year. |
| `end_year` | `INTEGER` | `NULL` | Graduation year (`NULL` if ongoing). |
| `gpa` | `REAL` | `NOT NULL` | Academic score (`0.0..4.0` / normalized). |
| `scholarship_pct` | `INTEGER` | `NOT NULL DEFAULT 0` | Tuition coverage percentage. |
| `completed` | `INTEGER` | `NOT NULL DEFAULT 0` | Completion flag (`1`/`0`). |

#### 9. `career_history` (`CareerRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Career entry ID. |
| `character_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Worker character. |
| `profession_id` | `TEXT` | `NOT NULL` | Profession identifier. |
| `title` | `TEXT` | `NOT NULL` | Job title. |
| `employer_name` | `TEXT` | `NOT NULL` | Company or institution name. |
| `sector` | `TEXT` | `NOT NULL` | Industry sector label. |
| `start_year` | `INTEGER` | `NOT NULL` | Start year. |
| `end_year` | `INTEGER` | `NULL` | End year (`NULL` if active). |
| `annual_salary` | `INTEGER` | `NOT NULL` | Annual gross pay in local currency. |
| `is_freelance` | `INTEGER` | `NOT NULL DEFAULT 0` | Self-employed/gig flag. |
| `is_current` | `INTEGER` | `NOT NULL DEFAULT 1` | Active role flag. |

---

### 3.3 Politics & Governance Tables (5 Tables)

#### 10. `political_parties` (`PoliticalParty`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `TEXT` | `PRIMARY KEY` | Party ID (country-prefixed). |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Country where party competes. |
| `name` | `TEXT` | `NOT NULL` | Official party name. |
| `short_code` | `TEXT` | `NOT NULL` | Ballot abbreviation. |
| `founded_year` | `INTEGER` | `NOT NULL` | Historical or player-founded year. |
| `ideology_economic` | `INTEGER` | `NOT NULL` | `0..100` economic axis. |
| `ideology_social` | `INTEGER` | `NOT NULL` | `0..100` social axis. |
| `leader_char_id` | `INTEGER` | `NULL REFERENCES characters(id) ON DELETE SET NULL` | Current party leader. |
| `leader_name` | `TEXT` | `NOT NULL` | Cached leader display name. |
| `popularity_pct` | `REAL` | `NOT NULL` | National polling share. |
| `treasury` | `INTEGER` | `NOT NULL` | Party campaign funds. |
| `seats_national` | `INTEGER` | `NOT NULL` | Seats in national legislature. |
| `seats_regional` | `INTEGER` | `NOT NULL` | Seats across regional assemblies. |
| `is_ruling` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` if in governing coalition/majority. |
| `coalition_id` | `TEXT` | `NULL` | Optional coalition identifier. |
| `factions_summary` | `TEXT` | `NOT NULL` | Description of internal party wings. |

#### 11. `elections` (`ElectionRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Election ID. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Country holding vote. |
| `region_id` | `TEXT` | `NULL REFERENCES regions(id) ON DELETE SET NULL` | `NULL` for national elections. |
| `office_type_id` | `TEXT` | `NOT NULL` | Contested `PoliticalOfficeConfig.id`. |
| `election_year` | `INTEGER` | `NOT NULL` | Year contested. |
| `status` | `TEXT` | `NOT NULL` | `UPCOMING`, `CAMPAIGNING`, `COMPLETED`. |
| `turnout_pct` | `REAL` | `NOT NULL` | Voter turnout percentage. |
| `winner_char_id` | `INTEGER` | `NULL REFERENCES characters(id) ON DELETE SET NULL` | Winning candidate ID. |
| `winning_party_id` | `TEXT` | `NULL REFERENCES political_parties(id) ON DELETE SET NULL` | Winning party ID. |
| `coalition_formed` | `TEXT` | `NULL` | Coalition summary if hung legislature. |

#### 12. `election_candidates` (`ElectionCandidate`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Candidacy entry ID. |
| `election_id` | `INTEGER` | `NOT NULL REFERENCES elections(id) ON DELETE CASCADE` | Parent election. |
| `character_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Running character (player or NPC). |
| `candidate_name` | `TEXT` | `NOT NULL` | Cached ballot name. |
| `party_id` | `TEXT` | `NULL REFERENCES political_parties(id) ON DELETE SET NULL` | Endorsing party (`NULL` = Independent). |
| `campaign_budget` | `INTEGER` | `NOT NULL` | Allocated campaign spend. |
| `poll_share_pct` | `REAL` | `NOT NULL` | Pre-election polling projection. |
| `debate_score` | `INTEGER` | `NOT NULL` | `0..100` debate rating. |
| `media_coverage` | `INTEGER` | `NOT NULL` | `0..100` earned media score. |
| `votes_received` | `INTEGER` | `NOT NULL DEFAULT 0` | Final vote count (`Long`). |
| `is_winner` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` for elected winner. |

#### 13. `government_offices` (`GovernmentOfficeHolder`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Tenure record ID. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Country of office. |
| `region_id` | `TEXT` | `NULL REFERENCES regions(id) ON DELETE SET NULL` | Regional scope if applicable. |
| `office_type_id` | `TEXT` | `NOT NULL` | `PoliticalOfficeConfig.id`. |
| `office_title` | `TEXT` | `NOT NULL` | Display title (e.g., Mayor, MP, President, PM). |
| `holder_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Office holder. |
| `holder_name` | `TEXT` | `NOT NULL` | Cached holder name. |
| `party_id` | `TEXT` | `NULL REFERENCES political_parties(id) ON DELETE SET NULL` | Holder's party. |
| `term_start_year` | `INTEGER` | `NOT NULL` | Term start year. |
| `term_end_year` | `INTEGER` | `NOT NULL` | Term end year. |
| `approval_rating` | `INTEGER` | `NOT NULL` | Holder approval (`0..100`). |
| `is_appointed` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` for cabinet/appointed roles, `0` for elected. |

#### 14. `legislature_bills` (`LegislatureBill`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Bill ID. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Legislature country. |
| `title` | `TEXT` | `NOT NULL` | Bill title. |
| `category` | `TEXT` | `NOT NULL` | Policy domain (`Tax`, `Health`, `Education`, `Defense`, `Economy`). |
| `sponsor_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Lead sponsor. |
| `sponsoring_party_id` | `TEXT` | `NULL REFERENCES political_parties(id) ON DELETE SET NULL` | Sponsoring party. |
| `proposed_year` | `INTEGER` | `NOT NULL` | Year introduced. |
| `status` | `TEXT` | `NOT NULL` | `PROPOSED`, `PASSED`, `REJECTED`, `VETOED`. |
| `votes_for` | `INTEGER` | `NOT NULL DEFAULT 0` | Ayes count. |
| `votes_against` | `INTEGER` | `NOT NULL DEFAULT 0` | Nays count. |
| `fiscal_impact` | `INTEGER` | `NOT NULL` | Projected national budget delta. |
| `approval_impact` | `INTEGER` | `NOT NULL` | Public approval shift. |
| `summary` | `TEXT` | `NOT NULL` | Plain-language legislative summary. |

---

### 3.4 Business, Assets & Personal Finance Tables (4 Tables)

#### 15. `businesses` (`BusinessRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Business entity ID. |
| `owner_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Founder/majority owner. |
| `name` | `TEXT` | `NOT NULL` | Registered company name. |
| `sector` | `TEXT` | `NOT NULL` | `BusinessSector` enum (9 sectors). |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id)` | Country of incorporation. |
| `city_id` | `TEXT` | `NOT NULL REFERENCES cities(id)` | Headquarters city. |
| `founded_year` | `INTEGER` | `NOT NULL` | Founding year. |
| `ownership_pct` | `REAL` | `NOT NULL` | Player equity percentage (`0.0..100.0`). |
| `total_shares` | `INTEGER` | `NOT NULL` | Issued share count. |
| `valuation` | `INTEGER` | `NOT NULL` | Enterprise valuation. |
| `cash_reserve` | `INTEGER` | `NOT NULL` | Corporate operating cash. |
| `quarterly_revenue` | `INTEGER` | `NOT NULL` | Latest quarterly top-line revenue. |
| `quarterly_expenses` | `INTEGER` | `NOT NULL` | Latest quarterly opex + payroll. |
| `quarterly_profit` | `INTEGER` | `NOT NULL` | Net quarterly profit/loss. |
| `debt` | `INTEGER` | `NOT NULL` | Corporate debt obligations. |
| `employees_count` | `INTEGER` | `NOT NULL` | Headcount. |
| `branches_count` | `INTEGER` | `NOT NULL` | Operating locations. |
| `reputation` | `INTEGER` | `NOT NULL` | Brand reputation (`0..100`). |
| `status` | `TEXT` | `NOT NULL` | `ACTIVE`, `SOLD`, `BANKRUPT`. |

#### 16. `properties` (`PropertyRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Asset ID. |
| `owner_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Owner character. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id)` | Country location. |
| `city_id` | `TEXT` | `NOT NULL REFERENCES cities(id)` | City location. |
| `property_type` | `TEXT` | `NOT NULL` | Apartment, House, Villa, Commercial, etc. |
| `title` | `TEXT` | `NOT NULL` | Property address/name. |
| `purchase_price` | `INTEGER` | `NOT NULL` | Acquisition price. |
| `current_value` | `INTEGER` | `NOT NULL` | Market valuation updated annually. |
| `mortgage_remaining` | `INTEGER` | `NOT NULL` | Outstanding principal. |
| `monthly_payment` | `INTEGER` | `NOT NULL` | Monthly mortgage/maintenance cost. |
| `monthly_rent_income` | `INTEGER` | `NOT NULL` | Rental yield if leased (`0` if primary home). |
| `condition_pct` | `INTEGER` | `NOT NULL` | Maintenance health (`0..100`). |
| `purchased_year` | `INTEGER` | `NOT NULL` | Year acquired. |

#### 17. `financial_accounts` (`FinancialAccount`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Account ID. |
| `character_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Account holder. |
| `account_type` | `TEXT` | `NOT NULL` | `CHECKING`, `SAVINGS`, `RETIREMENT`, `INVESTMENT`. |
| `institution_name` | `TEXT` | `NOT NULL` | Bank or fund name. |
| `balance` | `INTEGER` | `NOT NULL` | Current account balance. |
| `interest_rate_pct` | `REAL` | `NOT NULL` | Annual APY/return rate. |
| `monthly_contribution` | `INTEGER` | `NOT NULL` | Automated monthly deposit. |
| `opened_year` | `INTEGER` | `NOT NULL` | Opening year. |

#### 18. `loans` (`LoanRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Loan ID. |
| `character_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Borrower. |
| `loan_type` | `TEXT` | `NOT NULL` | `STUDENT`, `PERSONAL`, `BUSINESS`, `MORTGAGE`. |
| `principal` | `INTEGER` | `NOT NULL` | Original borrowed amount. |
| `remaining_balance` | `INTEGER` | `NOT NULL` | Unpaid principal. |
| `annual_interest_rate_pct` | `REAL` | `NOT NULL` | APR (%). |
| `monthly_payment` | `INTEGER` | `NOT NULL` | Scheduled installment. |
| `remaining_months` | `INTEGER` | `NOT NULL` | Months left to maturity. |
| `originated_year` | `INTEGER` | `NOT NULL` | Year originated. |

---

### 3.5 History, Media & Progression Tables (4 Tables)

#### 19. `life_events` (`LifeEventRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Storage row ID. |
| `sequence_no` | `INTEGER` | `NOT NULL UNIQUE` | Strict chronological order across multi-event years. |
| `year` | `INTEGER` | `NOT NULL` | Event year. |
| `month` | `INTEGER` | `NOT NULL` | Event month. |
| `day` | `INTEGER` | `NOT NULL` | Event day. |
| `category` | `TEXT` | `NOT NULL` | `EventCategory` enum (12 values). |
| `title` | `TEXT` | `NOT NULL` | Short log heading. |
| `description` | `TEXT` | `NOT NULL` | Narrative outcome description. |
| `choice_made` | `TEXT` | `NULL` | Player selection label if interactive. |
| `delta_summary` | `TEXT` | `NOT NULL DEFAULT ''` | Compact stat/cash badge summary (e.g. `"+4 Intelligence, -$1,200"`). |
| `is_major` | `INTEGER` | `NOT NULL DEFAULT 0` | Highlights key life milestones in UI. |
| `is_political` | `INTEGER` | `NOT NULL DEFAULT 0` | Filterable flag for political timeline. |
| `is_news` | `INTEGER` | `NOT NULL DEFAULT 0` | Indicates corresponding press coverage. |

#### 20. `news_items` (`NewsItem`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Article ID. |
| `year` | `INTEGER` | `NOT NULL` | Publication year. |
| `month` | `INTEGER` | `NOT NULL` | Publication month. |
| `country_id` | `TEXT` | `NOT NULL REFERENCES countries(id) ON DELETE CASCADE` | Country edition. |
| `category` | `TEXT` | `NOT NULL` | Desk (`Politics`, `Economy`, `Society`, `World`). |
| `headline` | `TEXT` | `NOT NULL` | Newspaper headline. |
| `summary` | `TEXT` | `NOT NULL` | Short article copy. |
| `impact_tag` | `TEXT` | `NOT NULL` | Impact badge (`Bullish`, `Scandal`, `Election`, `Policy`, etc.). |

#### 21. `social_posts` (`SocialPost`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Post ID. |
| `author_char_id` | `INTEGER` | `NOT NULL REFERENCES characters(id) ON DELETE CASCADE` | Author character. |
| `author_name` | `TEXT` | `NOT NULL` | Cached author display name. |
| `handle` | `TEXT` | `NOT NULL` | Social handle (`@name`). |
| `year` | `INTEGER` | `NOT NULL` | Post year. |
| `month` | `INTEGER` | `NOT NULL` | Post month. |
| `content` | `TEXT` | `NOT NULL` | Post text. |
| `likes` | `INTEGER` | `NOT NULL DEFAULT 0` | Like counter. |
| `reposts` | `INTEGER` | `NOT NULL DEFAULT 0` | Repost counter. |
| `is_player_post` | `INTEGER` | `NOT NULL DEFAULT 0` | `1` if authored by player. |

#### 22. `achievements` (`AchievementRecord`)

| Column | Type | Constraints | Notes |
| :--- | :--- | :--- | :--- |
| `code` | `TEXT` | `PRIMARY KEY` | Stable achievement key (e.g., `FIRST_MILLION`, `HEAD_OF_STATE`). |
| `title` | `TEXT` | `NOT NULL` | Display title. |
| `description` | `TEXT` | `NOT NULL` | Unlock criteria text. |
| `category` | `TEXT` | `NOT NULL` | Grouping (`Life`, `Wealth`, `Business`, `Politics`). |
| `unlocked_year` | `INTEGER` | `NULL` | Year earned (`NULL` while locked). |
| `is_unlocked` | `INTEGER` | `NOT NULL DEFAULT 0` | Unlock flag (`1`/`0`). |

---

## 4. Performance Indexes

Every hot query path in `SaveRepository` is backed by targeted B-tree indexes created alongside the schema:

```sql
-- Geography & NPC lookups
CREATE INDEX IF NOT EXISTS idx_regions_country ON regions(country_id);
CREATE INDEX IF NOT EXISTS idx_cities_country_region ON cities(country_id, region_id);
CREATE INDEX IF NOT EXISTS idx_characters_country_alive ON characters(country_id, is_alive, is_player);

-- Relationships, Education & Career
CREATE INDEX IF NOT EXISTS idx_relationships_source_active ON relationships(source_char_id, is_active, relation_type);
CREATE INDEX IF NOT EXISTS idx_education_char_year ON education_records(character_id, start_year DESC);
CREATE INDEX IF NOT EXISTS idx_career_char_current ON career_history(character_id, is_current, start_year DESC);

-- Politics & Elections
CREATE INDEX IF NOT EXISTS idx_parties_country ON political_parties(country_id, popularity_pct DESC);
CREATE INDEX IF NOT EXISTS idx_elections_country_year ON elections(country_id, election_year DESC, status);
CREATE INDEX IF NOT EXISTS idx_candidates_election_votes ON election_candidates(election_id, votes_received DESC);
CREATE INDEX IF NOT EXISTS idx_offices_country_term ON government_offices(country_id, term_end_year DESC);
CREATE INDEX IF NOT EXISTS idx_bills_country_status ON legislature_bills(country_id, status, proposed_year DESC);

-- Assets, Businesses & Finance
CREATE INDEX IF NOT EXISTS idx_businesses_owner_status ON businesses(owner_char_id, status);
CREATE INDEX IF NOT EXISTS idx_properties_owner ON properties(owner_char_id);
CREATE INDEX IF NOT EXISTS idx_accounts_char ON financial_accounts(character_id, account_type);
CREATE INDEX IF NOT EXISTS idx_loans_char_balance ON loans(character_id, remaining_balance);

-- Paginated Feeds (Critical for O(1) Load on 100+ Year Runs)
CREATE INDEX IF NOT EXISTS idx_life_events_seq_desc ON life_events(sequence_no DESC);
CREATE INDEX IF NOT EXISTS idx_life_events_year_cat ON life_events(year DESC, category);
CREATE INDEX IF NOT EXISTS idx_news_country_date ON news_items(country_id, year DESC, month DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_social_date_desc ON social_posts(year DESC, month DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_achievements_unlocked ON achievements(is_unlocked, category);
```

---

## 5. WAL Mode, Pagination, Migrations & Corruption Recovery

### 5.1 Write-Ahead Logging (WAL) & Connection Pragmas

Every opened database (`lifeverse_master.db` and each `<slotId>.db`) applies deterministic safety and concurrency pragmas on connection open:

```sql
PRAGMA journal_mode = WAL;
PRAGMA synchronous = NORMAL;
PRAGMA foreign_keys = ON;
PRAGMA busy_timeout = 5000;
```

- **WAL Mode** allows Compose UI read queries (e.g., scrolling `life_events` pages) to execute without blocking background tick writes (`appendTickResults`).
- **`synchronous = NORMAL`** provides safe crash resilience under WAL while avoiding full fsync stalls on every small statement, keeping tick saves well under the `< 500 ms` age-up budget.

### 5.2 Pagination Strategy (`LIMIT` / `OFFSET`)

To guarantee constant initial load times regardless of whether a run is 5 years old or 120 years old (with 2,000+ logged events):
- `SaveRepository.loadSnapshot(slotId, countryRepository, eventPageSize = 30)` loads only the latest `30` events (`ORDER BY sequence_no DESC LIMIT ? OFFSET 0`) plus `SELECT COUNT(*) FROM life_events` into `GameSnapshot.totalEventCount`.
- Older timeline history is paged on demand via `SaveRepository.loadEventsPage(slotId, page, pageSize) -> EventPage`:
  ```sql
  SELECT * FROM life_events
  ORDER BY sequence_no DESC
  LIMIT ? OFFSET ?; -- offset = page * pageSize
  ```
- National press history uses `SaveRepository.loadNewsPage(slotId, page, pageSize)`:
  ```sql
  SELECT * FROM news_items
  ORDER BY year DESC, month DESC, id DESC
  LIMIT ? OFFSET ?;
  ```

### 5.3 Schema Versioning & `onUpgrade` Migrations

- Both `lifeverse_master.db` and `<slotId>.db` track schema version in SQLite's built-in header (`PRAGMA user_version`), synchronized with `save_slots.schema_version` and `world_state.save_version`.
- On opening any database:
  1. Read `currentVersion = PRAGMA user_version`.
  2. If `currentVersion == 0`, execute DDL creation for all tables + indexes inside a single `BEGIN IMMEDIATE` transaction and set `PRAGMA user_version = CURRENT_SCHEMA_VERSION`.
  3. If `0 < currentVersion < CURRENT_SCHEMA_VERSION`:
     - First ensure a verified `.bak` copy exists before mutating schema.
     - Execute sequential step migrations (`1 -> 2`, `2 -> 3`, ...) inside `BEGIN IMMEDIATE ... COMMIT` inside `onUpgrade(connection, oldVersion, newVersion)`.
     - Update `PRAGMA user_version` atomically with the schema migration so interrupted upgrades roll back cleanly.

### 5.4 Atomic `.bak` Backup & `PRAGMA integrity_check` Recovery Protocol

LIFEVERSE implements automated corruption prevention and self-healing across `saveSnapshot`, `appendTickResults`, `verifyAndRecoverIfNeeded`, and `restoreFromBackup`:

```mermaid
flowchart TD
    Write["Save / Tick Commit (BEGIN IMMEDIATE ... COMMIT)"] --> BackupCheck{"createBackup == true?"}
    BackupCheck -- Yes --> Checkpoint["PRAGMA wal_checkpoint(TRUNCATE)"]
    Checkpoint --> TempCopy["Copy slotId.db to slotId.db.bak.tmp"]
    TempCopy --> VerifyBak["Open .bak.tmp & Run PRAGMA integrity_check"]
    VerifyBak -- "ok" --> AtomicSwap["Atomic Rename .bak.tmp to slotId.db.bak"]
    AtomicSwap --> UpdateMaster["Update lifeverse_master.db (has_backup=1, is_healthy=1)"]

    Open["Open Slot / verifyAndRecoverIfNeeded(slotId)"] --> CheckMain["Run PRAGMA integrity_check + world_state check on slotId.db"]
    CheckMain -- "ok" --> Healthy["Return DatabaseHealthReport(integrityOk=true, recoveredFromBackup=false)"]
    CheckMain -- "Corrupt / Missing" --> CheckBak{"slotId.db.bak exists & passes integrity_check?"}
    CheckBak -- Yes --> Quarantine["Move corrupt DB to slotId.db.corrupt & delete stale -wal/-shm"]
    Quarantine --> Restore["Copy .bak to .restore.tmp & Atomic Rename to slotId.db"]
    Restore --> MarkRecovered["Update save_slots & Return DatabaseHealthReport(integrityOk=true, recoveredFromBackup=true)"]
    CheckBak -- No --> Failed["Mark is_healthy=0 in save_slots & Return DatabaseHealthReport(integrityOk=false)"]
```

**Key Guarantees**:
1. **No Half-Written Backups**: Backups are always preceded by `PRAGMA wal_checkpoint(TRUNCATE)` so uncheckpointed WAL pages are flushed into the main `.db` file before copying to `.bak.tmp`, verified, and atomically swapped to `.bak`.
2. **Stale Sidecar Cleanup**: During restoration from `.bak`, any leftover `<slotId>.db-wal` or `<slotId>.db-shm` files from the damaged primary DB are removed so SQLite never replays corrupt WAL frames onto the clean backup.
3. **Forensic Preservation & Transparent Reporting**: Damaged primaries are quarantined as `.corrupt` rather than silently discarded, and `DatabaseHealthReport` notifies the UI layer (`SaveSlots` / `SettingsDiagnostics`) whenever automatic recovery occurs.

---

## 6. Stage 3/5 (`v2`) & Stage 4 Political Economy (`v3`) Extensions

Current slot database schema version (`SLOT_SCHEMA_VERSION` in [LifeverseSchema.kt](file:///c:/Users/piyus/Downloads/New%20folder%20(2)/core/database/src/main/kotlin/com/lifeverse/core/database/LifeverseSchema.kt)) is **3** (50+ tables total including v1/v2/v3 normalized entities plus `triggered_events` and `meta_info`).

### 6.1 Version 2 Migration (`1 -> 2`)
- Extended `countries` with `macro_cycle`, `population_millions`, `healthcare_index`, and `education_index`.
- Added 4 normalized tables: `exam_records` (with `UNIQUE(character_id, exam_id)`), `npc_details`, `diplomacy_relations`, and `buyout_offers`.

### 6.2 Version 3 Migration (`2 -> 3` — Political Economy)
Implemented in [Stage4PoliticalEconomyPersistence.kt](file:///c:/Users/piyus/Downloads/New%20folder%20(2)/core/database/src/main/kotlin/com/lifeverse/core/database/Stage4PoliticalEconomyPersistence.kt):
- Extended `businesses` with `wage_per_employee_annual`, `is_publicly_owned`, `public_ownership_pct`, and `subsidy_received_total`.
- Persists active election campaigns in `meta_info` (`active_campaign_json`).
- Added **24 normalized tables** with foreign keys and query indexes:
  1. `governance_rules` (`country_id` PK) — pay commissions, budget rules, self-pay blocks, nationalization & tax baselines.
  2. `salary_structures` & `employee_compensation` (FK -> `salary_structures(id)`), `public_pay_commissions`, `pension_policies`.
  3. `minimum_wage_policies` (`country_id`, `region_id`, `sector` index).
  4. `government_budgets`, `budget_allocations` (FK -> `government_budgets(id)`, indexed on `(country_id, fiscal_year)`), `government_revenue`, `government_debt`.
  5. `public_enterprises`, `enterprise_ownership` (FK -> `public_enterprises(id)`), `enterprise_financial_records` (FK -> `public_enterprises(id)`), `enterprise_employees` (FK -> `public_enterprises(id)`).
  6. `industrial_programs`, `industrial_sectors`, `industrial_zones`.
  7. `subsidy_programs`, `subsidy_payments` (FK -> `subsidy_programs(id)`), `public_private_partnerships`.
  8. `privatization_records`, `nationalization_records`.
  9. `economic_policy_history`, `economic_indicators`.
