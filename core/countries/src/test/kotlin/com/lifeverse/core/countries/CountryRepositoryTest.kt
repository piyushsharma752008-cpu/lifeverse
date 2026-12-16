package com.lifeverse.core.countries

import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.ExamCatalog
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.ProfessionCatalog
import com.lifeverse.core.model.ProfessionSector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountryRepositoryTest {
  private val repository = DefaultCountryRepository()
  private val examCatalog: ExamCatalog = DefaultExamCatalog()
  private val professionCatalog: ProfessionCatalog = DefaultProfessionCatalog()

  @Test
  fun repositoryProvidesAllFourCountriesWithValidMetadata() {
    val countries = repository.getAllCountries()
    assertEquals(4, countries.size)
    assertEquals(
      setOf(
        CountryIds.INDIA,
        CountryIds.UNITED_STATES,
        CountryIds.UNITED_KINGDOM,
        CountryIds.AUSTRALIA,
      ),
      countries.map { it.id }.toSet(),
    )

    for (country in countries) {
      assertTrue(country.configVersion >= 1)
      assertEquals(4, country.regions.size)
      assertEquals(4, country.defaultParties.size)
      assertEquals(1, country.defaultParties.count { it.isRuling })
      assertTrue(country.holidays.isNotEmpty())
      assertTrue(country.familyBackgroundOptions.isNotEmpty())
      assertTrue(country.maleFirstNames.isNotEmpty())
      assertTrue(country.femaleFirstNames.isNotEmpty())
      assertTrue(country.neutralFirstNames.isNotEmpty())
      assertTrue(country.lastNames.isNotEmpty())
      assertEquals(BackgroundTier.entries.toSet(), country.currency.startingCashByTier.keys)

      // Progressive tax brackets must be sorted with non-decreasing rates
      val brackets = country.taxBrackets
      assertTrue(brackets.isNotEmpty())
      assertEquals(0L, brackets.first().minAnnualIncome)
      assertEquals(null, brackets.last().maxAnnualIncome)
      for (i in 1 until brackets.size) {
        assertTrue(brackets[i].minAnnualIncome >= brackets[i - 1].minAnnualIncome)
        assertTrue(brackets[i].ratePct >= brackets[i - 1].ratePct)
      }

      // City and region indices must be positive
      for (region in country.regions) {
        assertTrue(region.populationMillions > 0.0)
        assertTrue(region.prosperityIndex > 0.0)
        assertTrue(region.cities.isNotEmpty())
        for (city in region.cities) {
          assertEquals(region.id, city.regionId)
          assertTrue(city.costOfLivingIndex > 0.0)
          assertTrue(city.jobMarketIndex > 0.0)
          assertTrue(city.crimeIndex > 0.0)
          assertEquals(city, country.findCity(city.id))
        }
      }
    }
  }

  @Test
  fun indiaConfigMatchesConstitutionalEconomicAndGeographicSpecs() {
    val india = repository.findCountry(CountryIds.INDIA)
    assertEquals("India", india.name)
    assertEquals("Federal Parliamentary Republic", india.systemName)
    assertEquals("Parliament (Lok Sabha & Rajya Sabha)", india.legislatureName)
    assertEquals("INR", india.currency.code)
    assertEquals("₹", india.currency.symbol)
    assertEquals(25.0, india.corporateTaxRatePct, 0.001)
    assertEquals(18, india.votingAge)
    assertEquals(60, india.retirementAge)
    assertEquals(5, india.electionCycleYears)

    val regionNames = india.regions.map { it.name }.toSet()
    assertEquals(setOf("Maharashtra", "Delhi NCR", "Karnataka", "Tamil Nadu"), regionNames)

    val cityNames = india.allCities().map { it.name }.toSet()
    assertTrue(
      cityNames.containsAll(
        listOf("Mumbai", "Pune", "New Delhi", "Bengaluru", "Mysuru", "Chennai"),
      ),
    )

    val officeTitles = india.politicalOffices.map { it.title }.toSet()
    assertTrue(
      officeTitles.containsAll(
        listOf(
          "Municipal Councillor",
          "Mayor",
          "MLA (Member of Legislative Assembly)",
          "MP (Member of Parliament)",
          "Chief Minister",
          "Union Minister",
          "Prime Minister",
          "President",
        ),
      ),
    )

    val holidayNames = india.holidays.map { it.name }.toSet()
    assertTrue(
      holidayNames.containsAll(
        listOf("Republic Day", "Independence Day", "Gandhi Jayanti", "Diwali"),
      ),
    )

    assertEquals("₹2.5L", india.currency.format(250_000L))
    assertEquals("₹1.5Cr", india.currency.format(15_000_000L))
    assertEquals("₹40,000", india.currency.formatExact(40_000L))
  }

  @Test
  fun unitedStatesConfigMatchesSpecs() {
    val us = repository.findCountry(CountryIds.UNITED_STATES)
    assertEquals("United States", us.name)
    assertEquals("Federal Presidential Constitutional Republic", us.systemName)
    assertEquals("U.S. Congress (House & Senate)", us.legislatureName)
    assertEquals("USD", us.currency.code)
    assertEquals("$", us.currency.symbol)
    assertEquals(21.0, us.corporateTaxRatePct, 0.001)
    assertEquals(18, us.votingAge)
    assertEquals(65, us.retirementAge)
    assertEquals(4, us.electionCycleYears)

    assertEquals(
      setOf("New York", "California", "Texas", "Illinois"),
      us.regions.map { it.name }.toSet(),
    )
    assertTrue(
      us.allCities().map { it.name }.containsAll(
        listOf("New York City", "Buffalo", "San Francisco", "Los Angeles", "Austin", "Houston", "Chicago"),
      ),
    )
    assertTrue(
      us.politicalOffices.map { it.title }.containsAll(
        listOf(
          "City Council Member",
          "Mayor",
          "State Legislator",
          "Governor",
          "Congress Member",
          "Senator",
          "Cabinet Member",
          "President",
        ),
      ),
    )

    assertEquals("$20K", us.currency.format(20_000L))
    assertEquals("$1M", us.currency.format(1_000_000L))
  }

  @Test
  fun unitedKingdomConfigMatchesSpecs() {
    val uk = repository.findCountry(CountryIds.UNITED_KINGDOM)
    assertEquals("United Kingdom", uk.name)
    assertEquals("Parliamentary Constitutional Monarchy", uk.systemName)
    assertEquals("UK Parliament (Commons & Lords)", uk.legislatureName)
    assertEquals("GBP", uk.currency.code)
    assertEquals("£", uk.currency.symbol)
    assertEquals(25.0, uk.corporateTaxRatePct, 0.001)
    assertEquals(18, uk.votingAge)
    assertEquals(66, uk.retirementAge)
    assertEquals(5, uk.electionCycleYears)

    assertEquals(
      setOf("Greater London", "North West England", "Scotland", "West Midlands"),
      uk.regions.map { it.name }.toSet(),
    )
    assertTrue(
      uk.allCities().map { it.name }.containsAll(
        listOf("London", "Manchester", "Liverpool", "Edinburgh", "Glasgow", "Birmingham"),
      ),
    )
    assertTrue(
      uk.politicalOffices.map { it.title }.containsAll(
        listOf("Local Councillor", "Mayor", "MP", "Cabinet Minister", "Prime Minister"),
      ),
    )

    assertEquals("£16K", uk.currency.format(16_000L))
    assertEquals("£800K", uk.currency.format(800_000L))
  }

  @Test
  fun australiaConfigMatchesSpecs() {
    val au = repository.findCountry(CountryIds.AUSTRALIA)
    assertEquals("Australia", au.name)
    assertEquals("Federal Parliamentary Constitutional Monarchy", au.systemName)
    assertEquals("Parliament of Australia (House & Senate)", au.legislatureName)
    assertEquals("AUD", au.currency.code)
    assertEquals("A$", au.currency.symbol)
    assertEquals(1.54, au.currency.usdExchangeRate, 0.001)
    assertEquals(30.0, au.corporateTaxRatePct, 0.001)
    assertEquals(18, au.votingAge)
    assertEquals(67, au.retirementAge)
    assertEquals(3, au.electionCycleYears)

    assertEquals(
      setOf("New South Wales", "Victoria", "Queensland", "Western Australia"),
      au.regions.map { it.name }.toSet(),
    )
    assertEquals(
      setOf(
        "Sydney",
        "Newcastle",
        "Melbourne",
        "Geelong",
        "Brisbane",
        "Gold Coast",
        "Perth",
        "Fremantle",
      ),
      au.allCities().map { it.name }.toSet(),
    )
    assertTrue(
      au.politicalOffices.map { it.title }.containsAll(
        listOf(
          "Local Councillor",
          "Mayor",
          "State MP",
          "Premier",
          "Federal MP",
          "Senator",
          "Cabinet Minister",
          "Prime Minister",
        ),
      ),
    )
    assertEquals(
      setOf("Australia Day", "ANZAC Day", "King's Birthday", "Boxing Day"),
      au.holidays.map { it.name }.toSet(),
    )

    assertEquals("A$30K", au.currency.format(30_000L))
    assertEquals("A$1.5M", au.currency.format(1_500_000L))
    assertEquals("A$5,500", au.currency.formatExact(5_500L))
  }

  @Test
  fun findCountryResolvesCaseInsensitivelyAndFallsBackSafely() {
    assertEquals(CountryIds.UNITED_STATES, repository.findCountry("us").id)
    assertEquals(CountryIds.AUSTRALIA, repository.findCountry("au").id)
    assertEquals(CountryIds.INDIA, repository.findCountry("UNKNOWN_CODE").id)
  }

  @Test
  fun nameGeneratorProducesDeterministicLocalizedNamesForAllGenders() {
    for (country in repository.getAllCountries()) {
      for (gender in Gender.entries) {
        val rngA = DeterministicRng(987654321L)
        val rngB = DeterministicRng(987654321L)
        val nameA = NameGenerator.randomName(country, gender, rngA)
        val nameB = NameGenerator.randomName(country, gender, rngB)

        assertEquals(nameA, nameB)
        assertFalse(nameA.isBlank())
        assertTrue("Expected full name with space, got '$nameA'", nameA.contains(" "))

        val lastName = nameA.substringAfterLast(" ")
        assertTrue(country.lastNames.contains(lastName))
        val firstName = nameA.substringBeforeLast(" ")
        val expectedPool = when (gender) {
          Gender.MALE -> country.maleFirstNames
          Gender.FEMALE -> country.femaleFirstNames
          Gender.NON_BINARY -> country.neutralFirstNames
        }
        assertTrue(expectedPool.contains(firstName))
      }
    }
  }

  @Test
  fun examCatalogIncludesForeignLicensingAndDomesticEntranceExamsWithValidQuestions() {
    val exams = examCatalog.getAllExams()
    val ids = exams.map { it.id }.toSet()
    assertEquals(exams.size, ids.size)

    val requiredExamIds = listOf(
      "USMLE_STEP_1", "USMLE_STEP_2", "PLAB_1", "PLAB_2", "AMC_MCQ", "AMC_CLINICAL",
      "NCLEX_RN", "IELTS_PRO", "NY_BAR_FOREIGN", "SQE_FOREIGN", "CFA_L1",
      "NEET_UG", "JEE_MAIN", "CLAT", "CAT_MBA", "UPSC_CSE", "ICAI_CA",
      "SAT_ACT", "MCAT", "LSAT", "GMAT", "US_FE_PE",
      "UCAT", "LNAT", "UK_UCAS_STEM", "ATAR_MED", "GAMSAT",
    )
    assertTrue(ids.containsAll(requiredExamIds))

    // Key licensing exams match specifications
    val usmle1 = examCatalog.findExam("USMLE_STEP_1")!!
    assertEquals(CountryIds.UNITED_STATES, usmle1.targetCountryId)
    assertEquals(196, usmle1.passingScore)
    assertEquals(280, usmle1.maxScore)
    assertEquals(1_000L, usmle1.feeUsd)
    assertEquals(EducationStage.UNIVERSITY, usmle1.minEducation)
    assertTrue(usmle1.requiredFieldKeywords.any { it.equals("Medicine", ignoreCase = true) })

    val usmle2 = examCatalog.findExam("USMLE_STEP_2")!!
    assertEquals(listOf("USMLE_STEP_1"), usmle2.prerequisiteExamIds)
    assertEquals(214, usmle2.passingScore)
    assertEquals(290, usmle2.maxScore)

    val plab2 = examCatalog.findExam("PLAB_2")!!
    assertEquals(CountryIds.UNITED_KINGDOM, plab2.targetCountryId)
    assertEquals(listOf("PLAB_1"), plab2.prerequisiteExamIds)

    val amc2 = examCatalog.findExam("AMC_CLINICAL")!!
    assertEquals(CountryIds.AUSTRALIA, amc2.targetCountryId)
    assertEquals(listOf("AMC_MCQ"), amc2.prerequisiteExamIds)
    assertEquals(12, amc2.passingScore)
    assertEquals(16, amc2.maxScore)

    // Country filtering returns exams for each of the 4 countries
    for (countryId in listOf(CountryIds.INDIA, CountryIds.UNITED_STATES, CountryIds.UNITED_KINGDOM, CountryIds.AUSTRALIA)) {
      assertTrue(examCatalog.examsForCountry(countryId).isNotEmpty())
    }

    // All key exams have 3-4 well-formed sampleQuestions and valid metadata
    val keyQuizExamIds = setOf(
      "USMLE_STEP_1", "USMLE_STEP_2", "PLAB_1", "PLAB_2", "AMC_MCQ", "AMC_CLINICAL",
      "NEET_UG", "JEE_MAIN", "MCAT", "LSAT", "IELTS_PRO", "UPSC_CSE",
      "NY_BAR_FOREIGN", "SQE_FOREIGN", "CFA_L1",
    )
    for (exam in exams) {
      assertTrue(exam.passingScore in 1..exam.maxScore)
      assertTrue(exam.feeUsd > 0L)
      assertTrue(exam.difficultyRating in 1..10)
      assertFalse(exam.unlocksDescription.isBlank())
      for (prereq in exam.prerequisiteExamIds) {
        assertNotNull("Missing prerequisite exam '$prereq'", examCatalog.findExam(prereq))
      }
      if (exam.id in keyQuizExamIds) {
        assertTrue(
          "Expected 3..4 questions on ${exam.id}, got ${exam.sampleQuestions.size}",
          exam.sampleQuestions.size in 3..4,
        )
      }
      for (q in exam.sampleQuestions) {
        assertFalse(q.prompt.isBlank())
        assertTrue(q.options.size >= 4)
        assertTrue(q.correctIndex in q.options.indices)
        assertFalse(q.explanation.isBlank())
      }
    }
  }

  @Test
  fun professionCatalogCoversAllElevenSectorsWithExamMappingsPropertiesAndInvestments() {
    val professions = professionCatalog.getAllProfessions()
    assertTrue("Expected at least 36 professions, got ${professions.size}", professions.size >= 36)
    assertEquals(professions.size, professions.map { it.id }.toSet().size)
    assertEquals(ProfessionSector.entries.toSet(), professions.map { it.sector }.toSet())

    val expectedDoctorExams = mapOf(
      CountryIds.UNITED_STATES to listOf("USMLE_STEP_1", "USMLE_STEP_2"),
      CountryIds.UNITED_KINGDOM to listOf("PLAB_1", "PLAB_2"),
      CountryIds.AUSTRALIA to listOf("AMC_MCQ", "AMC_CLINICAL"),
      CountryIds.INDIA to listOf("NEET_UG"),
    )
    for (doctorId in listOf("prof_physician", "prof_surgeon", "prof_pediatrician", "prof_psychiatrist")) {
      val doc = professionCatalog.findProfession(doctorId)
      assertNotNull(doc)
      assertEquals(expectedDoctorExams, doc!!.requiredExamIdsByCountry)
    }

    val expectedLawExams = mapOf(
      CountryIds.INDIA to listOf("CLAT"),
      CountryIds.UNITED_STATES to listOf("LSAT", "NY_BAR_FOREIGN"),
      CountryIds.UNITED_KINGDOM to listOf("LNAT", "SQE_FOREIGN"),
    )
    for (lawId in listOf("prof_corporate_lawyer", "prof_public_prosecutor", "prof_judge")) {
      val legal = professionCatalog.findProfession(lawId)
      assertNotNull(legal)
      assertEquals(expectedLawExams, legal!!.requiredExamIdsByCountry)
    }

    for (profession in professions) {
      assertTrue(profession.baseAnnualSalaryUsd > 0L)
      assertTrue(profession.levels.size >= 4)
      assertTrue(profession.annualGrowthPct > 0.0)
      assertFalse(profession.description.isBlank())
      for (examList in profession.requiredExamIdsByCountry.values) {
        for (examId in examList) {
          assertNotNull("Unknown examId '$examId' on ${profession.id}", examCatalog.findExam(examId))
        }
      }
    }

    val properties = professionCatalog.getPropertyListings()
    assertEquals(10, properties.size)
    assertEquals(10, properties.map { it.templateId }.toSet().size)
    for (prop in properties) {
      assertTrue(prop.basePriceUsd > 0L)
      assertTrue(prop.baseMonthlyRentUsd > 0L)
      assertTrue(prop.minDownPaymentPct in 5.0..50.0)
      assertTrue(prop.appreciationPct > 0.0)
    }

    val investments = professionCatalog.getInvestmentOptions()
    assertEquals(6, investments.size)
    assertEquals(6, investments.map { it.id }.toSet().size)
    for (option in investments) {
      assertTrue(option.expectedReturnPct > 0.0)
      assertTrue(option.volatilityPct >= 0.0)
      assertTrue(option.minDepositUsd > 0L)
      assertFalse(option.description.isBlank())
    }
  }
}
