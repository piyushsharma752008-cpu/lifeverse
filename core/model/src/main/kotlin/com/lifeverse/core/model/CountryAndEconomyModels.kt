package com.lifeverse.core.model

import kotlinx.serialization.Serializable

object CountryIds {
  const val INDIA = "IN"
  const val UNITED_STATES = "US"
  const val UNITED_KINGDOM = "UK"
  const val AUSTRALIA = "AU"
}

@Serializable
data class CurrencyConfig(
  val code: String,
  val symbol: String,
  val usdExchangeRate: Double,
  val startingCashByTier: Map<BackgroundTier, Long>,
) {
  fun format(amount: Long): String {
    val negative = amount < 0
    val abs = if (negative) -amount else amount
    val formatted = when {
      code == "INR" && abs >= 10_000_000L -> "${formatOneDecimal(abs / 10_000_000.0)}Cr"
      code == "INR" && abs >= 100_000L -> "${formatOneDecimal(abs / 100_000.0)}L"
      abs >= 1_000_000_000L -> "${formatOneDecimal(abs / 1_000_000_000.0)}B"
      abs >= 1_000_000L -> "${formatOneDecimal(abs / 1_000_000.0)}M"
      abs >= 10_000L -> "${formatOneDecimal(abs / 1_000.0)}K"
      else -> formatWithCommas(abs)
    }
    return if (negative) "-$symbol$formatted" else "$symbol$formatted"
  }

  fun formatExact(amount: Long): String {
    val negative = amount < 0
    val abs = if (negative) -amount else amount
    val raw = formatWithCommas(abs)
    return if (negative) "-$symbol$raw" else "$symbol$raw"
  }

  private fun formatOneDecimal(value: Double): String {
    val tenths = ((value * 10.0) + 0.5).toLong()
    val whole = tenths / 10L
    val frac = tenths % 10L
    return if (frac == 0L) "$whole" else "$whole.$frac"
  }

  private fun formatWithCommas(value: Long): String {
    val s = value.toString()
    if (s.length <= 3) return s
    val sb = StringBuilder()
    var count = 0
    for (i in s.length - 1 downTo 0) {
      sb.append(s[i])
      count++
      if (count % 3 == 0 && i != 0) sb.append(',')
    }
    return sb.reverse().toString()
  }
}

@Serializable
data class TaxBracket(
  val minAnnualIncome: Long,
  val maxAnnualIncome: Long?,
  val ratePct: Double,
)

@Serializable
data class CityConfig(
  val id: String,
  val regionId: String,
  val name: String,
  val costOfLivingIndex: Double,
  val jobMarketIndex: Double,
  val crimeIndex: Double,
)

@Serializable
data class RegionConfig(
  val id: String,
  val name: String,
  val divisionType: String,
  val populationMillions: Double,
  val prosperityIndex: Double,
  val cities: List<CityConfig>,
)

@Serializable
enum class PoliticalLevel(val label: String, val tierRank: Int) {
  LOCAL("Local / Municipal", 1),
  REGIONAL("State / Regional", 2),
  NATIONAL_LEGISLATURE("National Legislature", 3),
  NATIONAL_EXECUTIVE("National Cabinet / Executive", 4),
  HEAD_OF_STATE("National Leadership", 5),
}

@Serializable
data class PoliticalOfficeConfig(
  val id: String,
  val title: String,
  val level: PoliticalLevel,
  val minAge: Int,
  val termYears: Int,
  val annualSalary: Long,
  val requiresElection: Boolean,
  val requiresLegislatureSeat: Boolean,
  val description: String,
)

@Serializable
data class HolidayConfig(
  val month: Int,
  val day: Int,
  val name: String,
  val description: String,
)

@Serializable
data class PartySeedConfig(
  val id: String,
  val name: String,
  val shortCode: String,
  val foundedYear: Int,
  val ideologyEconomic: Int,
  val ideologySocial: Int,
  val initialPopularityPct: Double,
  val initialSeatsNational: Int,
  val initialSeatsRegional: Int,
  val isRuling: Boolean,
  val factionsSummary: String,
)

@Serializable
data class CountryConfig(
  val id: String,
  val name: String,
  val flagEmoji: String,
  val systemName: String,
  val legislatureName: String,
  val configVersion: Int,
  val currency: CurrencyConfig,
  val divisionLabel: String,
  val regions: List<RegionConfig>,
  val primarySchoolLabel: String,
  val secondarySchoolLabel: String,
  val universityLabel: String,
  val taxBrackets: List<TaxBracket>,
  val corporateTaxRatePct: Double,
  val baseInflationPct: Double,
  val baseGdpGrowthPct: Double,
  val baseUnemploymentPct: Double,
  val votingAge: Int,
  val retirementAge: Int,
  val electionCycleYears: Int,
  val politicalOffices: List<PoliticalOfficeConfig>,
  val holidays: List<HolidayConfig>,
  val defaultParties: List<PartySeedConfig>,
  val maleFirstNames: List<String>,
  val femaleFirstNames: List<String>,
  val neutralFirstNames: List<String>,
  val lastNames: List<String>,
  val familyBackgroundOptions: List<String>,
) {
  fun allCities(): List<CityConfig> = regions.flatMap { it.cities }
  fun findCity(cityId: String): CityConfig =
    allCities().firstOrNull { it.id == cityId } ?: regions.first().cities.first()
}

@Serializable
data class CountryRuntimeState(
  val countryId: String,
  val gdpGrowthPct: Double,
  val inflationPct: Double,
  val unemploymentPct: Double,
  val rulingPartyId: String?,
  val governmentApproval: Int,
  val nextElectionYear: Int,
  val diplomacyScore: Int,
  val macroCycle: MacroCycle = MacroCycle.STEADY,
  val populationMillions: Double = 0.0,
  val healthcareIndex: Int = 70,
  val educationIndex: Int = 70,
)
