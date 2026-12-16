package com.lifeverse.core.countries

import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.Gender

/**
 * Generates localized full names deterministically for a given [CountryConfig] and [Gender].
 */
object NameGenerator {
  fun randomName(country: CountryConfig, gender: Gender, rng: DeterministicRng): String {
    val firstPool = when (gender) {
      Gender.MALE -> country.maleFirstNames.ifEmpty { country.neutralFirstNames }
      Gender.FEMALE -> country.femaleFirstNames.ifEmpty { country.neutralFirstNames }
      Gender.NON_BINARY -> country.neutralFirstNames.ifEmpty {
        country.maleFirstNames + country.femaleFirstNames
      }
    }
    require(firstPool.isNotEmpty()) { "Country ${country.id} has no first names configured" }
    val firstName = rng.pick(firstPool)
    if (country.lastNames.isEmpty()) return firstName
    val lastName = rng.pick(country.lastNames)
    return "$firstName $lastName"
  }
}
