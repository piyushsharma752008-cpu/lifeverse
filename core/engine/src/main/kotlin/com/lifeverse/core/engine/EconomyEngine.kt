package com.lifeverse.core.engine

import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CityConfig
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.PropertyRecord
import com.lifeverse.core.model.TaxBracket
import com.lifeverse.core.model.WorldState
import kotlin.math.roundToLong

/**
 * Pure-Kotlin tax, living expense, inflation, loan amortization, and annual savings simulation engine.
 */
class EconomyEngine(
  private val characterEngine: CharacterEngine = CharacterEngine(),
) {

  data class AnnualEconomyResult(
    val updatedPlayer: Character,
    val updatedAccounts: List<FinancialAccount>,
    val updatedLoans: List<LoanRecord>,
    val updatedProperties: List<PropertyRecord>,
    val updatedInflationIndex: Double,
    val annualGrossIncome: Long,
    val annualTaxPaid: Long,
    val annualNetIncome: Long,
    val annualExpenses: Long,
    val annualNetCashflow: Long,
    val interestEarned: Long,
    val debtInterestAccrued: Long,
  )

  /**
   * Computes progressive income tax over [annualGrossIncome] using [taxBrackets].
   * Supports both contiguous (`0..10_000`, `10_000..50_000`) and `+1` stepped (`0..10_000`, `10_001..50_000`) bracket definitions.
   */
  fun calculateProgressiveTax(annualGrossIncome: Long, taxBrackets: List<TaxBracket>): Long {
    if (annualGrossIncome <= 0L || taxBrackets.isEmpty()) return 0L

    val sorted = taxBrackets.sortedBy { it.minAnnualIncome }
    var totalTax = 0.0
    var previousUpper: Long? = null

    for (bracket in sorted) {
      val effectiveFloor = if (previousUpper != null && bracket.minAnnualIncome == previousUpper + 1L) {
        previousUpper
      } else {
        bracket.minAnnualIncome.coerceAtLeast(0L)
      }
      val ceiling = bracket.maxAnnualIncome ?: Long.MAX_VALUE
      if (annualGrossIncome > effectiveFloor && ceiling > effectiveFloor) {
        val taxableSlice = minOf(annualGrossIncome, ceiling) - effectiveFloor
        if (taxableSlice > 0L) {
          totalTax += taxableSlice * (bracket.ratePct.coerceAtLeast(0.0) / 100.0)
        }
      }
      previousUpper = bracket.maxAnnualIncome
      if (bracket.maxAnnualIncome == null || annualGrossIncome <= ceiling) {
        if (bracket.maxAnnualIncome != null && annualGrossIncome <= ceiling) break
      }
    }

    return totalTax.roundToLong().coerceAtLeast(0L)
  }

  /**
   * Returns the effective average tax rate percentage for [annualGrossIncome].
   */
  fun effectiveTaxRatePct(annualGrossIncome: Long, taxBrackets: List<TaxBracket>): Double {
    if (annualGrossIncome <= 0L) return 0.0
    val tax = calculateProgressiveTax(annualGrossIncome, taxBrackets)
    return (tax.toDouble() / annualGrossIncome.toDouble()) * 100.0
  }

  /**
   * Estimates monthly living expenses in local currency based on city cost-of-living index,
   * accumulated inflation, difficulty, and lifestyle scaling. Minors without employment incur 0 personal rent/living bills.
   */
  fun calculateMonthlyLivingExpenses(
    player: Character,
    age: Int,
    country: CountryConfig,
    city: CityConfig,
    inflationIndex: Double,
    difficulty: Difficulty,
  ): Long {
    val isEmployed = player.occupationId != null || player.monthlyIncome > 0L
    if (age < 18 && !isEmployed) return 0L

    val baseUsdMonthly = if (isEmployed) 1_350.0 else 350.0
    val exchangeRate = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val colFactor = city.costOfLivingIndex.coerceIn(0.25, 2.5)
    val inflation = inflationIndex.coerceIn(0.5, 10.0)
    val difficultyCostFactor = 1.0 / difficulty.financialMultiplier.coerceAtLeast(0.5)

    val baseline = (baseUsdMonthly * exchangeRate * colFactor * inflation * difficultyCostFactor).roundToLong()
    val lifestyleCreep = if (player.monthlyIncome > baseline * 2L) {
      ((player.monthlyIncome - baseline * 2L) * 0.15).roundToLong()
    } else {
      0L
    }
    return (baseline + lifestyleCreep).coerceAtLeast(0L)
  }

  /**
   * Advances cumulative inflation index by one year at [annualInflationPct].
   */
  fun updateInflationIndex(currentIndex: Double, annualInflationPct: Double): Double {
    val next = currentIndex * (1.0 + annualInflationPct / 100.0)
    return next.coerceIn(0.5, 10.0)
  }

  /**
   * Executes one full year of personal taxation, living costs, interest compounding, and loan servicing.
   */
  fun processAnnualEconomy(
    player: Character,
    age: Int,
    country: CountryConfig,
    countryState: CountryRuntimeState,
    world: WorldState,
    accounts: List<FinancialAccount>,
    loans: List<LoanRecord>,
    properties: List<PropertyRecord>,
  ): AnnualEconomyResult {
    val updatedInflation = updateInflationIndex(world.inflationIndex, countryState.inflationPct)
    if (!player.isAlive) {
      return AnnualEconomyResult(
        updatedPlayer = player,
        updatedAccounts = accounts,
        updatedLoans = loans,
        updatedProperties = properties,
        updatedInflationIndex = updatedInflation,
        annualGrossIncome = 0L,
        annualTaxPaid = 0L,
        annualNetIncome = 0L,
        annualExpenses = 0L,
        annualNetCashflow = 0L,
        interestEarned = 0L,
        debtInterestAccrued = 0L,
      )
    }

    val city = country.findCity(player.cityId)
    val annualGrossIncome = (player.monthlyIncome * 12L).coerceAtLeast(0L)
    val annualTaxPaid = calculateProgressiveTax(annualGrossIncome, country.taxBrackets)
    val annualNetIncome = annualGrossIncome - annualTaxPaid

    val monthlyLiving = calculateMonthlyLivingExpenses(
      player = player,
      age = age,
      country = country,
      city = city,
      inflationIndex = updatedInflation,
      difficulty = world.difficulty,
    )
    val annualLivingExpenses = monthlyLiving * 12L

    // Compound bank savings & retirement savings
    val savingsRatePct = maxOf(2.0, countryState.inflationPct * 0.6)
    val bankSavingsInterest = (player.savings * (savingsRatePct / 100.0)).roundToLong().coerceAtLeast(0L)
    val retirementGrowth = (player.retirementSavings * 0.06).roundToLong().coerceAtLeast(0L)

    // Compound financial accounts
    var accountsInterest = 0L
    val updatedAccounts = accounts.map { acc ->
      val earned = (acc.balance * (acc.interestRatePct / 100.0)).roundToLong().coerceAtLeast(0L)
      accountsInterest += earned
      acc.copy(balance = acc.balance + earned)
    }

    // Amortize active loans over 12 monthly installments
    var totalLoanPayments = 0L
    val updatedLoans = loans.map { loan ->
      if (loan.remainingBalance <= 0L || loan.remainingMonths <= 0) {
        loan
      } else {
        var balance = loan.remainingBalance
        var monthsLeft = loan.remainingMonths
        val monthlyRate = loan.annualInterestRatePct.coerceAtLeast(0.0) / 100.0 / 12.0
        repeat(minOf(12, monthsLeft)) {
          if (balance > 0L && monthsLeft > 0) {
            val interest = (balance * monthlyRate).roundToLong()
            val totalDue = balance + interest
            val payment = minOf(loan.monthlyPayment.coerceAtLeast(1L), totalDue)
            totalLoanPayments += payment
            balance = (totalDue - payment).coerceAtLeast(0L)
            monthsLeft -= 1
          }
        }
        loan.copy(remainingBalance = balance, remainingMonths = monthsLeft)
      }
    }

    // Property appreciation & rent/mortgage cashflow
    var propertyNetCashflow = 0L
    val updatedProperties = properties.map { prop ->
      val annualRent = prop.monthlyRentIncome * 12L
      val annualMortgage = prop.monthlyPayment * 12L
      propertyNetCashflow += (annualRent - annualMortgage)
      val appreciationPct = (countryState.gdpGrowthPct * 0.4 + countryState.inflationPct * 0.3) / 100.0
      val updatedValue = (prop.currentValue * (1.0 + appreciationPct)).roundToLong().coerceAtLeast(prop.purchasePrice / 2L)
      prop.copy(
        currentValue = updatedValue,
        mortgageRemaining = (prop.mortgageRemaining - (annualMortgage * 0.55).roundToLong()).coerceAtLeast(0L),
      )
    }

    // Unsecured personal debt interest
    val debtInterest = if (player.debt > 0L) (player.debt * 0.08).roundToLong().coerceAtLeast(1L) else 0L

    val annualNetCashflow = annualNetIncome + propertyNetCashflow - annualLivingExpenses - totalLoanPayments
    val (nextCash, nextSavings, nextDebt) = characterEngine.applyCashDelta(
      cash = player.cash,
      savings = player.savings + bankSavingsInterest,
      debt = player.debt + debtInterest,
      delta = annualNetCashflow,
    )

    val activeMonthlyDebtService = updatedLoans.filter { it.remainingBalance > 0L }.sumOf { it.monthlyPayment }
    val updatedPlayer = player.copy(
      cash = nextCash,
      savings = nextSavings,
      debt = nextDebt,
      retirementSavings = player.retirementSavings + retirementGrowth,
      monthlyExpenses = monthlyLiving + activeMonthlyDebtService,
    )

    return AnnualEconomyResult(
      updatedPlayer = updatedPlayer,
      updatedAccounts = updatedAccounts,
      updatedLoans = updatedLoans,
      updatedProperties = updatedProperties,
      updatedInflationIndex = updatedInflation,
      annualGrossIncome = annualGrossIncome,
      annualTaxPaid = annualTaxPaid,
      annualNetIncome = annualNetIncome,
      annualExpenses = annualLivingExpenses + totalLoanPayments,
      annualNetCashflow = annualNetCashflow,
      interestEarned = bankSavingsInterest + retirementGrowth + accountsInterest,
      debtInterestAccrued = debtInterest,
    )
  }
}
