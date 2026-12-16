package com.lifeverse.core.model

interface CountryRepository {
  fun getAllCountries(): List<CountryConfig>
  fun findCountry(countryId: String): CountryConfig
}

interface ExamCatalog {
  fun getAllExams(): List<ExamDefinition>
  fun findExam(examId: String): ExamDefinition?
  fun examsForCountry(targetCountryId: String): List<ExamDefinition>
}

interface ProfessionCatalog {
  fun getAllProfessions(): List<ProfessionDefinition>
  fun findProfession(professionId: String): ProfessionDefinition?
  fun getPropertyListings(): List<PropertyListing>
  fun getInvestmentOptions(): List<InvestmentOption>
}

interface PoliticalEconomyCatalog {
  fun getGovernanceRule(countryId: String): GovernmentGovernanceRule
  fun getAllGovernanceRules(): List<GovernmentGovernanceRule>
  fun seedSalaryStructures(country: CountryConfig, currentYear: Int): List<SalaryStructure>
  fun seedPensionPolicy(country: CountryConfig, currentYear: Int): PensionPolicy
  fun seedMinimumWagePolicies(country: CountryConfig, currentYear: Int): List<MinimumWagePolicy>
  fun seedPublicEnterprises(country: CountryConfig, currentYear: Int): List<PublicEnterprise>
  fun seedIndustrialZones(country: CountryConfig, currentYear: Int): List<IndustrialZone>
  fun seedSubsidyPrograms(country: CountryConfig, currentYear: Int): List<SubsidyProgram>
}

interface EventRepository {
  fun getAllEvents(): List<EventDefinition>
  fun findEvent(eventId: String): EventDefinition?
  fun evaluateEligibleEvents(context: EventEvalContext): List<EventDefinition>
  fun pickEventsForTick(
    context: EventEvalContext,
    rng: DeterministicRng,
    maxEvents: Int = 2,
  ): List<EventDefinition>
  fun buildProceduralEvent(context: EventEvalContext, rng: DeterministicRng): EventDefinition?
}

data class SaveSlotSummary(
  val slotId: String,
  val slotName: String,
  val playerName: String,
  val age: Int,
  val countryId: String,
  val countryName: String,
  val occupationTitle: String,
  val wealth: Long,
  val currencySymbol: String,
  val currentYear: Int,
  val isAlive: Boolean,
  val updatedAtEpochMs: Long,
  val schemaVersion: Int,
  val hasBackup: Boolean,
  val isHealthy: Boolean,
)

data class EventPage(
  val items: List<LifeEventRecord>,
  val page: Int,
  val pageSize: Int,
  val totalCount: Int,
  val hasMore: Boolean,
)

data class DatabaseHealthReport(
  val slotId: String,
  val integrityOk: Boolean,
  val schemaVersion: Int,
  val backupExists: Boolean,
  val recoveredFromBackup: Boolean,
  val message: String,
)

interface SaveRepository {
  suspend fun listSaveSlots(): List<SaveSlotSummary>
  suspend fun createNewSave(slotId: String, slotName: String, snapshot: GameSnapshot): Result<Unit>
  suspend fun saveSnapshot(snapshot: GameSnapshot, createBackup: Boolean = true): Result<Unit>
  suspend fun loadSnapshot(
    slotId: String,
    countryRepository: CountryRepository,
    eventPageSize: Int = 30,
  ): Result<GameSnapshot>
  suspend fun loadEventsPage(slotId: String, page: Int, pageSize: Int): Result<EventPage>
  suspend fun loadNewsPage(slotId: String, page: Int, pageSize: Int): Result<List<NewsItem>>
  suspend fun deleteSaveSlot(slotId: String): Result<Unit>
  suspend fun verifyAndRecoverIfNeeded(slotId: String): DatabaseHealthReport
  suspend fun restoreFromBackup(
    slotId: String,
    countryRepository: CountryRepository,
  ): Result<GameSnapshot>
  suspend fun appendTickResults(
    slotId: String,
    snapshot: GameSnapshot,
    newEvents: List<LifeEventRecord>,
    newNews: List<NewsItem>,
    createBackup: Boolean = true,
  ): Result<Unit>
}
