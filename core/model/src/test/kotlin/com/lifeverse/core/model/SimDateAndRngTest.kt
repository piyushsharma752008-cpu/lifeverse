package com.lifeverse.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SimDateAndRngTest {
  @Test
  fun ageCalculationHandlesMonthAndDayBoundaries() {
    val birth = SimDate(year = 2000, month = 6, day = 15)
    assertEquals(24, birth.ageAt(SimDate(2025, 6, 14)))
    assertEquals(25, birth.ageAt(SimDate(2025, 6, 15)))
    assertEquals(25, birth.ageAt(SimDate(2025, 12, 1)))
  }

  @Test
  fun deterministicRngReproducesSequenceAndSnapshot() {
    val rngA = DeterministicRng(424242L)
    val rngB = DeterministicRng(424242L)
    repeat(10) {
      assertEquals(rngA.nextLong(), rngB.nextLong())
    }
    val snap = rngA.snapshot()
    val restored = DeterministicRng.fromState(snap)
    repeat(10) {
      assertEquals(rngA.nextInt(1000), restored.nextInt(1000))
    }
    assertNotEquals(0L, rngA.nextLong())
  }
}
