package com.lifeverse.core.model

import kotlinx.serialization.Serializable

/**
 * Pure-Kotlin calendar date representation using integer math (no JVM/Android java.time dependency),
 * making simulation and serialization portable to iOS via Kotlin Multiplatform.
 */
@Serializable
data class SimDate(
  val year: Int,
  val month: Int,
  val day: Int,
) {
  init {
    require(month in 1..12) { "Month must be in 1..12, got $month" }
    require(day in 1..31) { "Day must be in 1..31, got $day" }
  }

  fun ageAt(current: SimDate): Int {
    var age = current.year - year
    if (current.month < month || (current.month == month && current.day < day)) {
      age -= 1
    }
    return age.coerceAtLeast(0)
  }

  fun advanceYears(years: Int): SimDate {
    val targetYear = year + years
    val maxDay = daysInMonth(targetYear, month)
    return copy(year = targetYear, day = day.coerceAtMost(maxDay))
  }

  fun advanceMonths(months: Int): SimDate {
    val totalMonths = (year * 12 + (month - 1)) + months
    val targetYear = totalMonths.floorDiv(12)
    val targetMonth = totalMonths.mod(12) + 1
    val maxDay = daysInMonth(targetYear, targetMonth)
    return SimDate(year = targetYear, month = targetMonth, day = day.coerceAtMost(maxDay))
  }

  fun formatIso(): String {
    val m = month.toString().padStart(2, '0')
    val d = day.toString().padStart(2, '0')
    return "$year-$m-$d"
  }

  fun formatReadable(): String {
    val monthName = MONTH_SHORT_NAMES[month - 1]
    return "$day $monthName $year"
  }

  companion object {
    private val MONTH_SHORT_NAMES =
      listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun isLeapYear(year: Int): Boolean =
      (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    fun daysInMonth(year: Int, month: Int): Int =
      when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 30
      }

    fun parseIso(value: String): SimDate {
      val parts = value.split("-")
      require(parts.size == 3) { "Invalid ISO date: $value" }
      return SimDate(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
    }
  }
}

@Serializable
data class RngState(
  val state0: Long,
  val state1: Long,
)

/**
 * Deterministic Xoroshiro128+ PRNG seeded via SplitMix64.
 * Restoring [RngState] from a save guarantees exact reproducibility of simulation ticks.
 */
class DeterministicRng private constructor(
  private var s0: Long,
  private var s1: Long,
) {
  constructor(seed: Long) : this(0L, 0L) {
    var z = seed
    s0 = splitMix64(z)
    z += -7046029254386353131L
    s1 = splitMix64(z)
    if (s0 == 0L && s1 == 0L) {
      s0 = -49064778989728563L
      s1 = 72485284920384711L
    }
  }

  fun snapshot(): RngState = RngState(s0, s1)

  fun nextLong(): Long {
    val result = s0 + s1
    var t1 = s1 xor s0
    s0 = s0.rotateLeft(24) xor t1 xor (t1 shl 16)
    s1 = t1.rotateLeft(37)
    return result
  }

  fun nextInt(bound: Int): Int {
    require(bound > 0) { "Bound must be positive, got $bound" }
    val raw = (nextLong() ushr 1) % bound.toLong()
    return raw.toInt()
  }

  fun nextInt(minInclusive: Int, maxInclusive: Int): Int {
    require(maxInclusive >= minInclusive) { "Invalid range [$minInclusive, $maxInclusive]" }
    if (maxInclusive == minInclusive) return minInclusive
    return minInclusive + nextInt(maxInclusive - minInclusive + 1)
  }

  fun nextDouble(): Double {
    val bits = nextLong() ushr 11
    return bits.toDouble() / (1L shl 53).toDouble()
  }

  fun chance(probability: Double): Boolean {
    if (probability <= 0.0) return false
    if (probability >= 1.0) return true
    return nextDouble() < probability
  }

  fun <T> pick(items: List<T>): T {
    require(items.isNotEmpty()) { "Cannot pick from empty list" }
    return items[nextInt(items.size)]
  }

  fun <T> pickWeighted(items: List<T>, weightSelector: (T) -> Double): T? {
    if (items.isEmpty()) return null
    val weights = items.map { weightSelector(it).coerceAtLeast(0.0) }
    val total = weights.sum()
    if (total <= 0.0) return items[nextInt(items.size)]
    var roll = nextDouble() * total
    for (i in items.indices) {
      roll -= weights[i]
      if (roll <= 0.0) return items[i]
    }
    return items.last()
  }

  companion object {
    fun fromState(state: RngState): DeterministicRng =
      if (state.state0 == 0L && state.state1 == 0L) DeterministicRng(1L)
      else DeterministicRng(state.state0, state.state1)

    private fun splitMix64(x: Long): Long {
      var z = x + -7046029254386353131L
      z = (z xor (z ushr 30)) * -4658895280553007687L
      z = (z xor (z ushr 27)) * -7723592293110705685L
      return z xor (z ushr 31)
    }
  }
}
