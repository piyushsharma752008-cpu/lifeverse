package com.lifeverse.core.countries

import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRepository

/**
 * Default in-memory implementation of [CountryRepository] backed by versioned [CountryConfigs]
 * for India, United States, United Kingdom, and Australia.
 */
class DefaultCountryRepository : CountryRepository {
  private val countries: List<CountryConfig> = CountryConfigs.buildAll()
  private val countriesById: Map<String, CountryConfig> = countries.associateBy { it.id }

  override fun getAllCountries(): List<CountryConfig> = countries

  override fun findCountry(countryId: String): CountryConfig =
    countriesById[countryId]
      ?: countries.firstOrNull { it.id.equals(countryId, ignoreCase = true) }
      ?: countries.first()
}
