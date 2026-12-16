# PROJECT: LIFEVERSE — System & Engine Architecture

> **Document Status**: Stage 1 Architecture Baseline  
> **Module Count**: 6 Gradle Modules (`:app` + 5 `:core:*` libraries)  
> **Primary Performance Budget**: `< 500 ms` full annual Age-Up simulation + persistence

---

## 1. Layered Modular Architecture

LIFEVERSE follows a strict unidirectional dependency hierarchy that isolates pure simulation rules from SQLite persistence and Android UI rendering. No `:core:*` module may depend on `:app` or Android framework classes.

### 1.1 Module Responsibilities

| Module | Plugin & Scope | Responsibilities |
| :--- | :--- | :--- |
| **`:core:model`** | `kotlin-jvm` | Immutable `@Serializable` domain DTOs (`Character`, `WorldState`, `GameSnapshot`, `CountryConfig`, `PoliticalProfile`, `BusinessRecord`, `LifeEventRecord`, etc.), `SimDate`, `DeterministicRng` (`Xoroshiro128+`), and repository contracts (`CountryRepository`, `EventRepository`, `SaveRepository`). |
| **`:core:countries`** | `kotlin-jvm` | Static national simulation definitions implementing `CountryRepository` for **India (`IN`)**, **United States (`US`)**, and **United Kingdom (`UK`)**: regions, cities, currency formatting, progressive tax brackets, political offices, political parties, national holidays, education labels, and localized name pools. |
| **`:core:events`** | `kotlin-jvm` | Curated and procedural event catalogs implementing `EventRepository`: 8 `EventSourceType` pipelines, `EventCondition` evaluation against `EventEvalContext`, `EventChoice` stat gating, weighted probabilistic selection, and procedural narrative synthesis. |
| **`:core:engine`** | `kotlin-jvm` | Deterministic simulation kernel (`SimulationEngine` + 5 domain sub-engines: `TimeEngine`, `CharacterEngine`, `EconomyEngine`, `WorldEngine`, `ActivityEngine`). Pure state transitions over `GameSnapshot` with millisecond instrumentation (`lastAgeUpDurationMs`). |
| **`:core:database`** | `kotlin-jvm` | `androidx.sqlite` (`2.7.1`) persistence layer implementing `SaveRepository`: `lifeverse_master.db` slot registry, 22-table `<slotId>.db` relational schema, WAL mode, `LIMIT`/`OFFSET` pagination, `onUpgrade` migrations, atomic `.bak` snapshots, and `PRAGMA integrity_check` auto-recovery. |
| **`:app`** | `android-application` | Jetpack Compose Material 3 UI, Navigation 3 back-stack & tabs, manual `AppContainer` DI, screen ViewModels (`StateFlow`), `AndroidSQLiteDriver` provisioning, and edge-to-edge `MainActivity`. |

### 1.2 Dependency Graph

```mermaid
flowchart TD
    app[":app (Compose UI, Nav3, ViewModels, AppContainer)"]
    engine[":core:engine (SimulationEngine & Sub-Engines)"]
    database[":core:database (SQLite WAL, Migrations, Backup/Recovery)"]
    countries[":core:countries (IN, US, UK CountryConfig Catalogs)"]
    events[":core:events (EventRepository, Evaluator, Procedural Gen)"]
    model[":core:model (DTOs, SimDate, DeterministicRng, Contracts)"]

    app --> engine
    app --> database
    app --> countries
    app --> events
    app --> model

    engine --> countries
    engine --> events
    engine --> model

    database --> model
    countries --> model
    events --> model
```

**Architectural Invariants**:
1. `:core:engine` never touches files, SQLite drivers, or UI state—it transforms an immutable `GameSnapshot` into an updated `GameSnapshot` plus newly emitted `LifeEventRecord` and `NewsItem` deltas.
2. `:core:database` depends only on `:core:model` and `androidx.sqlite:sqlite`—it never imports engine logic or Android context.
3. `:core:countries` and `:core:events` are decoupled peer modules communicating strictly through `:core:model` interfaces.

---

## 2. Simulation Engine Orchestration

The simulation core is coordinated by **`SimulationEngine`**, which composes five focused sub-engines. Every simulation mutation runs deterministically using the `DeterministicRng` instance reconstructed from `WorldState.rngState`.

### 2.1 Engine Responsibilities

| Engine | Primary Domain | Key Inputs / Outputs (`core/model` Types) |
| :--- | :--- | :--- |
| **`TimeEngine`** | Calendar & Lifecycle Cadence | Advances `SimDate` (`advanceMonths`, `advanceYears`), evaluates birthday age transitions (`birthDate.ageAt()`), triggers monthly payroll/living-expense cycles, quarterly corporate/macro ticks, annual tax/aging/election cycles, and matches `HolidayConfig` calendar milestones. |
| **`CharacterEngine`** | Bio, Traits, Education & Career | Updates `Character` vitals (`health`, `happiness`, `looks`, `reputation`, `karma`, `stress`), applies `Difficulty.healthDecayBonus` and aging curves, evaluates `EducationStage` graduation/GPA/scholarships, handles `CareerRecord` performance/promotions/retirement (`CountryConfig.retirementAge`), ages NPC `RelationshipRecord` entries, and performs age-adjusted mortality checks (`isAlive`, `deathYear`). |
| **`EconomyEngine`** | Personal, Corporate & Macro Finance | Calculates progressive income tax via `CountryConfig.taxBrackets` and `Difficulty.financialMultiplier`, processes `FinancialAccount` interest & monthly contributions, amortizes `LoanRecord` balances, computes `PropertyRecord` rental income/mortgage/appreciation/condition decay, simulates `BusinessRecord` quarterly revenue/expenses/profit/valuation/corporate tax (`corporateTaxRatePct`), and updates `WorldState.inflationIndex` & `globalGdpGrowthPct`. |
| **`WorldEngine`** | National & Geopolitical Simulation | Updates `CountryRuntimeState` (`gdpGrowthPct`, `inflationPct`, `unemploymentPct`, `governmentApproval`, `diplomacyScore`) across `IN`, `US`, and `UK`; simulates `PoliticalParty` popularity, seats, and ruling coalitions; executes scheduled `ElectionRecord` cycles (`ElectionCandidate` polling, debate scores, votes, winner resolution); updates `GovernmentOfficeHolder` terms; resolves `LegislatureBill` voting; and emits `NewsItem` and `SocialPost` entries. |
| **`ActivityEngine`** | Player Discretionary Actions | Validates age (`minAge..maxAge`) and affordability (`cost <= player.cash`) on `ActivityDefinition` across 6 `ActivityCategory` buckets (`HEALTH`, `MIND`, `SOCIAL`, `CAREER`, `CIVIC`, `LEISURE`), applies deterministic attribute/skill/political gains, logs `LifeEventRecord`, and evaluates `AchievementRecord` unlocks. |
| **`SimulationEngine`** | Top-Level Tick & Action Coordinator | Exposes `startNewLife(CharacterCreationRequest)`, `advanceYear(GameSnapshot)`, `advanceMonths(GameSnapshot, count)`, `resolveEventChoice(GameSnapshot, EventChoice)`, and `executeActivity(GameSnapshot, ActivityDefinition)`. Captures wall-clock timing into `GameSnapshot.lastAgeUpDurationMs` and hands incremental tick deltas to `SaveRepository.appendTickResults()`. |

### 2.2 Multi-Cadence Execution Pipeline (`< 500 ms` Age-Up Target)

When the player triggers **Age Up (+1 Year)**, `SimulationEngine` executes a deterministic 12-month roll-up on `Dispatchers.Default`:

```mermaid
flowchart LR
    Start["Load In-Memory GameSnapshot + RngState"] --> Loop["Monthly Loop (1..12 Months)"]
    Loop --> M1["1. TimeEngine: Advance 1 Month & Check Holidays"]
    M1 --> M2["2. EconomyEngine: Monthly Income, Taxes, Loans, Rent"]
    M2 --> QCheck{"Quarter Boundary (Month 3,6,9,12)?"}
    QCheck -- Yes --> Q1["EconomyEngine: Business P&L + Macro Drift"]
    QCheck -- No --> YCheck{"Annual / Birthday Boundary?"}
    Q1 --> YCheck
    YCheck -- Yes --> Y1["CharacterEngine: Age, Vitals, Education, Career, NPCs, Mortality"]
    Y1 --> Y2["WorldEngine: Country States, Parties, Elections, Bills, News, Social"]
    Y2 --> E1["EventRepository: Evaluate & Pick Prompt or Auto-Event"]
    YCheck -- No --> NextM["Next Month"]
    E1 --> NextM
    NextM --> Persist["Dispatchers.IO: SaveRepository.appendTickResults (Single WAL Transaction)"]
    Persist --> Done["Emit Updated GameSnapshot + lastAgeUpDurationMs (under 500 ms)"]
```

**Why `< 500 ms` Is Guaranteed**:
- **Zero full-history reloads during tick**: `GameSnapshot` holds active records and the latest 30 `recentEvents` in memory (`EventPage` handles older history lazily).
- **Single batched SQLite transaction**: `appendTickResults()` writes updated tables and inserts only the newly produced `LifeEventRecord` and `NewsItem` rows in one `BEGIN IMMEDIATE ... COMMIT` WAL transaction.
- **No reflection or JSON full-world dumps**: Relational row updates touch only dirty entities, avoiding multi-megabyte JSON re-serialization on every year tick.

---

## 3. Event Engine Design

`:core:events` powers narrative replayability across every stage of life while preserving strict determinism.

### 3.1 Eight Event Source Types (`EventSourceType`)

| Source Type | Enum Value | Generation & Trigger Mechanism |
| :--- | :--- | :--- |
| **Handwritten** | `HANDWRITTEN` | Curated designer-authored scenarios with bespoke multi-choice trade-offs and custom `outcomeLog` text. |
| **Procedural** | `PROCEDURAL` | Parameterized template engine (`EventRepository.buildProceduralEvent`) synthesizing dynamic events from current traits, city, job, and RNG rolls. |
| **Scheduled** | `SCHEDULED` | Age-, calendar-, and term-anchored milestones (starting primary school, voting age eligibility, graduation, retirement age, election years). |
| **Character-Specific** | `CHARACTER_SPECIFIC` | Triggered by extreme stats, trait spikes, health thresholds, or active `StartingScenario` traits (`SCHOLAR`, `GARAGE_FOUNDER`, `CIVIC_ACTIVIST`, `POLITICAL_DYNASTY`, `LATE_BLOOMER`). |
| **Country-Specific** | `COUNTRY_SPECIFIC` | Culturally and institutionally tailored to `IN`, `US`, or `UK` (`CountryIds`), referencing regional divisions, local holidays, and national institutions. |
| **Political** | `POLITICAL` | Activated when `PoliticalProfile.isActiveInPolitics` is true: party faction disputes, campaign debates, legislative scandals, coalition negotiations, and policy votes. |
| **Economic** | `ECONOMIC` | Driven by `WorldState.inflationIndex`, recessions, market booms, business sector shocks (`BusinessSector`), and property valuation swings. |
| **Relationship** | `RELATIONSHIP` | Generated from active `RelationshipRecord` closeness, trust, romance, and drama scores (friendships, marriage proposals, rivalries, family milestones). |

### 3.2 Condition Evaluation, Choice Gating & Weighted Selection

1. **Snapshot Context (`EventEvalContext`)**: Constructed per tick containing `player`, `politicalProfile`, `currentDate`, `country` (`CountryConfig`), `triggeredEventIds`, and `recentCategories`.
2. **Hard Precondition Filter (`EventCondition`)**:
   - Excludes non-repeatable events already present in `triggeredEventIds`.
   - Checks `minAge..maxAge`, `countryIds` (empty = global), `educationStages`, `requiresOccupation`, `requiresPoliticalInvolvement`, `minWealth`, `minHealth..maxHealth`, and trait floors (`minAmbition`, `minIntelligence`, `minCharisma`, `minRiskTolerance`).
3. **Weighted Priority Selection (`pickEventsForTick`)**:
   - Computes effective selection weight from `EventDefinition.probabilityWeight`, boosts higher-`priority` milestone events, and applies a diversity dampening factor if `EventDefinition.category` appeared in `recentCategories`.
   - Draws `maxEvents` (default `2`) via `DeterministicRng.pickWeighted(...)`.
   - Interactive events with >1 `EventChoice` pause the tick or surface as `PendingEventPrompt` (`choices` gated at UI/engine level by `minIntelligence`, `minCharisma`, `minCash`); single-outcome events resolve immediately into `LifeEventRecord` entries.
4. **Consequence Application (`EventConsequence`)**:
   - Applies bounded integer deltas (`healthDelta`, `happinessDelta`, `looksDelta`, `reputationDelta`, `karmaDelta`, `stressDelta`, 9 trait deltas, 4 political deltas) and `cashDelta`.
   - Generates a sequential `LifeEventRecord` (`sequenceNo` from `WorldState.nextSequenceNo`) and optional `NewsItem` when `newsHeadline != null`.
5. **Deterministic Reproducibility**:
   - Because `WorldState.seed` and `WorldState.rngState` (`RngState(state0, state1)`) are persisted in `world_state` after every tick and choice resolution, re-opening a save and taking the same choice guarantees identical downstream RNG outcomes.

---

## 4. Navigation Architecture (Navigation 3)

LIFEVERSE uses **Jetpack Navigation 3** (`androidx.navigation3:navigation3-runtime:1.0.1` + `navigation3-ui:1.0.1`) with `@Serializable NavKey` routes, `rememberNavBackStack`, and screen-scoped ViewModels (`lifecycle-viewmodel-navigation3:2.10.0`).

### 4.1 Top-Level Navigation Flow

```mermaid
flowchart LR
    Slots["SaveSlotsKey (Save Slot Manager & Integrity Recovery)"] --> Creator["CharacterCreatorKey (Life Setup Wizard)"]
    Slots -- "Load Existing Slot" --> Shell["GameShellKey (5-Tab Simulation Shell)"]
    Creator -- "Confirm & Initialize DB" --> Shell

    subgraph ShellTabs ["Primary Simulation Shell (Bottom Navigation Bar)"]
        T1["LIFE Tab (Timeline, Age Up, Event Prompts)"]
        T2["PROFILE Tab (Vitals, 9 Traits, Net Worth)"]
        T3["CAREER Tab (Job, Performance, Promotions)"]
        T4["POLITICS Tab (Party, Elections, Bills, Office)"]
        T5["MORE Tab (10-Tile Hub)"]
    end

    Shell --> ShellTabs
    T5 --> MoreSub["10 MORE Sub-Screens (Pushed on NavDisplay Back Stack)"]
```

### 4.2 Primary Tabs & 10 `MORE` Sub-Screens

| Tier | Route / Destination | Primary Responsibilities & Data Sources |
| :--- | :--- | :--- |
| **Entry Flow** | `SaveSlotsKey` | Lists `SaveSlotSummary` cards from `lifeverse_master.db`; surfaces `DatabaseHealthReport` integrity/recovery status; allows slot creation, resume, backup restore, and deletion. |
| **Entry Flow** | `CharacterCreatorKey` | Collects `CharacterCreationRequest` (slot name, full name, `Gender`, `CountryConfig` & `CityConfig`, birth date, `BackgroundTier`, family label, 9 `PersonalityTraits`, `StartingScenario`, `Difficulty`, RNG seed). |
| **Tab 1** | `LIFE` | Chronological `LifeEventRecord` feed (paginated via `loadEventsPage`), prominent **Age Up (+1 Year)** FAB/bar, active `PendingEventPrompt` decision sheet, and current year/vitals header. |
| **Tab 2** | `PROFILE` | Core stats (`health`, `happiness`, `looks`, `reputation`, `karma`, `stress`), 9 `PersonalityTraits` bars, marital status, education summary, and net-worth summary (`cash + savings + retirementSavings - debt`). |
| **Tab 3** | `CAREER` | Current `CareerRecord`, job performance meter, salary & tax breakdown, job market browser (`CityConfig.jobMarketIndex`), promotions, freelance toggle, and retirement progress. |
| **Tab 4** | `POLITICS` | `PoliticalProfile` metrics (`politicalInfluence`, `publicTrust`, `politicalReputation`, `politicalConnections`), `PoliticalParty` membership & ideology alignment, active `ElectionRecord` / `ElectionCandidate` campaigns, `LegislatureBill` docket, and `GovernmentOfficeHolder` roster. |
| **Tab 5** | `MORE` | Clean launcher grid navigating onto the Navigation 3 back stack to **10 specialized sub-screens**: |
| **More #1** | `RelationshipsScreen` | Family, partners, friends, colleagues, and rivals (`RelationshipRecord` closeness/trust/romance/drama + interaction actions). |
| **More #2** | `ActivitiesScreen` | Discretionary actions organized by the 6 `ActivityCategory` tabs (`HEALTH`, `MIND`, `SOCIAL`, `CAREER`, `CIVIC`, `LEISURE`). |
| **More #3** | `FinanceBankScreen` | Checking/savings/retirement `FinancialAccount` management, `LoanRecord` originations & payoffs, and national `TaxBracket` calculator. |
| **More #4** | `BusinessEmpireScreen` | Founding and scaling `BusinessRecord` ventures across 9 `BusinessSector` verticals, quarterly P&L, employees, branches, and valuation. |
| **More #5** | `RealEstateAssetsScreen` | Buying, renting, maintaining, and mortgaging `PropertyRecord` assets across cities. |
| **More #6** | `EducationScreen` | Enrolling in institutions, tracking `EducationRecord` GPA & scholarships across `EducationStage` tiers. |
| **More #7** | `WorldEconomyScreen` | Multi-country macro dashboard (`CountryRuntimeState` for `IN`, `US`, `UK`), GDP/inflation/unemployment, diplomacy score, and relocation options. |
| **More #8** | `NewsSocialScreen` | Paginated `NewsItem` national press wire (`loadNewsPage`) and `SocialPost` public feed. |
| **More #9** | `AchievementsScreen` | Unlocked and locked `AchievementRecord` milestones grouped by category. |
| **More #10** | `SettingsDiagnosticsScreen` | Save slot `.bak` manual backup/restore controls, `PRAGMA integrity_check` diagnostics, deterministic seed inspector, and difficulty/theme preferences. |

---

## 5. Stage 1–6 Engineering Roadmap & Current Status

| Stage | Scope & Deliverables | Current Repository Status |
| :--- | :--- | :--- |
| **Stage 1** | Architecture design, technology stack evaluation, database schema specification, and `:core:model` pure-Kotlin domain contracts, `SimDate`, `DeterministicRng` (`Xoroshiro128+`), and unit tests. | **Completed & Verified** (`SimDateAndRngTest` passing; architecture docs in `docs/`). |
| **Stage 2** | `:core:countries`, `:core:events`, `:core:engine`, `:core:database` (WAL, pagination, `.bak` integrity recovery), manual `AppContainer` DI, Navigation 3 shell, Save Slots, Character Creator, `LIFE`, `PROFILE`. | **Completed & Verified** (`SimulationEngineTest`, `CountryRepositoryTest`, `EventRepositoryTest` passing). |
| **Stage 3 & 5** | Education & foreign medical/professional exams (`USMLE`, `PLAB`, `AMC`, `NEET`, `UPSC`), 36+ careers, 9-sector business simulation, finance & real estate, independent NPCs/family tree, 4-country global simulation (`IN`, `US`, `UK`, `AU`), diplomacy, news & social feed, SQLite v2 migration. | **Completed & Verified** (`Stage3And5EngineTest` & v1->v2 SQLite tests passing). |
| **Stage 4 Expansion** | Complete Politics & Political Economy Simulator (`PoliticsGovernanceEngine`, `CompensationEngine`, `WagePolicyEngine`, `BudgetEngine`, `TreasuryEngine`, `PublicEnterpriseEngine`, `IndustrialPolicyEngine`, `SubsidyEngine`, `OwnershipTransitionEngine`, `EconomicConsequenceEngine`), normalized SQLite v3 persistence (24 new tables + business wage/ownership columns), and 6-tab Politics/Governance Compose UI + Private Business Wage controls. | **Completed & Verified** (`Stage4PoliticalEconomyTest`, SQLite v2->v3 migration/round-trip tests, and `LifeverseViewModelTest` passing; `<200 ms` across 80-year simulation loop). |
| **Stage 6** | Polish, build verification (`assembleDebug` & `assembleRelease` R8-shrunk APK), and documentation. | **Completed / Verified** (release signing credentials remain user-supplied for Play Store release signing). |
