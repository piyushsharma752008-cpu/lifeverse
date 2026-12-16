package com.lifeverse.core.engine

import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryRuntimeState
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.InvestmentOption
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.ProfessionCatalog
import com.lifeverse.core.model.PropertyRecord
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * Pure-Kotlin personal banking, market investments, personal/student loans, localized real estate
 * acquisition/rental/renovation/sale, and annual macro-linked market volatility engine.
 */
class FinanceAndPropertyEngine(
  private val professionCatalog: ProfessionCatalog,
  private val characterEngine: CharacterEngine = CharacterEngine(),
) {

  /**
   * Returns all available [InvestmentOption]s from the profession/economy catalog.
   */
  fun getInvestmentOptions(): List<InvestmentOption> =
    professionCatalog.getInvestmentOptions()

  /**
   * Returns minimum initial deposit localized into [country]'s currency.
   */
  fun getLocalizedMinDeposit(option: InvestmentOption, country: CountryConfig): Long =
    (option.minDepositUsd * country.currency.usdExchangeRate.coerceAtLeast(0.5))
      .roundToLong()
      .coerceAtLeast(10L)

  /**
   * Opens a new [FinancialAccount] or tops up an existing matching account by [amountLocal].
   */
  fun openOrDepositAccount(
    snapshot: GameSnapshot,
    optionId: String,
    amountLocal: Long,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (player.ageAt(date) < 18) {
      return EngineActionResult(snapshot, null, "Must be 18+ to open investment or savings accounts.", success = false)
    }
    if (amountLocal <= 0L) {
      return EngineActionResult(snapshot, null, "Deposit amount must be positive.", success = false)
    }
    val option = professionCatalog.getInvestmentOptions().firstOrNull { it.id == optionId }
      ?: return EngineActionResult(snapshot, null, "Investment option '$optionId' not found.", success = false)

    val country = snapshot.countryConfig
    if (player.cash < amountLocal) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient cash (need ${country.currency.formatExact(amountLocal)}).",
        success = false,
      )
    }

    val existingIndex = snapshot.accounts.indexOfFirst {
      it.accountType == option.accountType && it.institutionName == option.institutionName
    }

    val minDeposit = getLocalizedMinDeposit(option, country)
    if (existingIndex < 0 && amountLocal < minDeposit) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "${option.name} requires a minimum initial deposit of ${country.currency.formatExact(minDeposit)}.",
        success = false,
      )
    }

    val updatedAccounts = snapshot.accounts.toMutableList()
    if (existingIndex >= 0) {
      val prev = updatedAccounts[existingIndex]
      updatedAccounts[existingIndex] = prev.copy(balance = prev.balance + amountLocal)
    } else {
      val nextId = (updatedAccounts.maxOfOrNull { it.id } ?: 0L) + 1L
      updatedAccounts.add(
        FinancialAccount(
          id = nextId,
          characterId = player.id,
          accountType = option.accountType,
          institutionName = option.institutionName,
          balance = amountLocal,
          interestRatePct = option.expectedReturnPct,
          monthlyContribution = 0L,
          openedYear = date.year,
        )
      )
    }

    val updatedPlayer = player.copy(cash = player.cash - amountLocal)
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Deposited to ${option.name}",
      description = "Invested ${country.currency.format(amountLocal)} into ${option.name} at ${option.institutionName}.",
      deltaSummary = "Cash -${country.currency.format(amountLocal)}",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        accounts = updatedAccounts,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Deposited ${country.currency.format(amountLocal)} into ${option.name}.",
      success = true,
    )
  }

  /**
   * Withdraws [amountLocal] from [accountId] back into player cash.
   */
  fun withdrawFromAccount(
    snapshot: GameSnapshot,
    accountId: Long,
    amountLocal: Long,
  ): EngineActionResult {
    if (amountLocal <= 0L) return EngineActionResult(snapshot, null, "Withdrawal amount must be positive.", success = false)
    val index = snapshot.accounts.indexOfFirst { it.id == accountId }
    if (index < 0) return EngineActionResult(snapshot, null, "Financial account not found.", success = false)

    val account = snapshot.accounts[index]
    if (account.balance < amountLocal) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient balance in ${account.institutionName} (${snapshot.countryConfig.currency.formatExact(account.balance)} available).",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    val date = snapshot.world.currentDate
    val updatedAccounts = snapshot.accounts.toMutableList()
    updatedAccounts[index] = account.copy(balance = account.balance - amountLocal)

    val updatedPlayer = snapshot.player.copy(cash = snapshot.player.cash + amountLocal)
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Withdrew from ${account.institutionName}",
      description = "Transferred ${country.currency.format(amountLocal)} from ${account.accountType} to cash.",
      deltaSummary = "Cash +${country.currency.format(amountLocal)}",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        accounts = updatedAccounts,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Withdrew ${country.currency.format(amountLocal)} from ${account.institutionName}.",
      success = true,
    )
  }

  /**
   * Originates a fixed-rate personal or student loan, depositing proceeds into player cash.
   */
  fun takePersonalLoan(
    snapshot: GameSnapshot,
    loanType: String = "PERSONAL",
    amountLocal: Long,
    termMonths: Int = 36,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    if (!player.isAlive) return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    if (player.ageAt(date) < 18) return EngineActionResult(snapshot, null, "Must be 18+ to borrow.", success = false)
    if (amountLocal <= 0L) return EngineActionResult(snapshot, null, "Loan amount must be positive.", success = false)
    if (termMonths !in 6..360) return EngineActionResult(snapshot, null, "Loan term must be between 6 and 360 months.", success = false)

    val country = snapshot.countryConfig
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val annualIncome = player.monthlyIncome * 12L
    val baseCreditUsd = 15_000.0 * exchange
    val existingLoans = snapshot.loans.sumOf { it.remainingBalance }
    val creditLimit = maxOf(
      baseCreditUsd.roundToLong(),
      (annualIncome * 2L + player.netWorth().coerceAtLeast(0L)),
    )
    if (existingLoans + amountLocal > creditLimit) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Borrowing exceeds credit limit of ${country.currency.format(creditLimit)}.",
        success = false,
      )
    }

    val apr = when (loanType.uppercase()) {
      "STUDENT" -> 5.5
      "BUSINESS" -> 8.0
      else -> 9.5
    }
    val monthlyPayment = computeMonthlyLoanPayment(amountLocal, apr, termMonths)
    val nextId = (snapshot.loans.maxOfOrNull { it.id } ?: 0L) + 1L
    val newLoan = LoanRecord(
      id = nextId,
      characterId = player.id,
      loanType = loanType.uppercase(),
      principal = amountLocal,
      remainingBalance = amountLocal,
      annualInterestRatePct = apr,
      monthlyPayment = monthlyPayment,
      remainingMonths = termMonths,
      originatedYear = date.year,
    )

    val updatedPlayer = player.copy(
      cash = player.cash + amountLocal,
      monthlyExpenses = player.monthlyExpenses + monthlyPayment,
    )
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Took ${loanType.lowercase().replaceFirstChar { it.uppercase() }} Loan",
      description = "Borrowed ${country.currency.format(amountLocal)} at $apr% APR ($termMonths months, ${country.currency.format(monthlyPayment)}/mo).",
      deltaSummary = "Cash +${country.currency.format(amountLocal)}",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        loans = snapshot.loans + newLoan,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Received ${country.currency.format(amountLocal)} loan (${country.currency.format(monthlyPayment)}/mo).",
      success = true,
    )
  }

  /**
   * Pays down [amountLocal] against [loanId] from player cash.
   */
  fun repayLoan(snapshot: GameSnapshot, loanId: Long, amountLocal: Long): EngineActionResult {
    if (amountLocal <= 0L) return EngineActionResult(snapshot, null, "Repayment must be positive.", success = false)
    val index = snapshot.loans.indexOfFirst { it.id == loanId }
    if (index < 0) return EngineActionResult(snapshot, null, "Loan record not found.", success = false)

    val loan = snapshot.loans[index]
    if (loan.remainingBalance <= 0L) return EngineActionResult(snapshot, null, "Loan is already paid off.", success = false)

    val country = snapshot.countryConfig
    val payAmount = minOf(amountLocal, loan.remainingBalance)
    if (snapshot.player.cash < payAmount) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient cash to pay ${country.currency.formatExact(payAmount)}.",
        success = false,
      )
    }

    val nextBalance = (loan.remainingBalance - payAmount).coerceAtLeast(0L)
    val nextMonths = if (nextBalance == 0L) 0 else {
      val ratio = nextBalance.toDouble() / loan.remainingBalance.coerceAtLeast(1L).toDouble()
      (loan.remainingMonths * ratio).roundToLong().toInt().coerceIn(1, loan.remainingMonths)
    }
    val nextPayment = if (nextBalance == 0L) 0L else loan.monthlyPayment

    val updatedLoans = snapshot.loans.toMutableList()
    updatedLoans[index] = loan.copy(
      remainingBalance = nextBalance,
      remainingMonths = nextMonths,
      monthlyPayment = nextPayment,
    )

    val updatedPlayer = snapshot.player.copy(
      cash = snapshot.player.cash - payAmount,
      monthlyExpenses = if (nextBalance == 0L) {
        (snapshot.player.monthlyExpenses - loan.monthlyPayment).coerceAtLeast(0L)
      } else {
        snapshot.player.monthlyExpenses
      },
    )

    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = if (nextBalance == 0L) "Paid Off ${loan.loanType} Loan" else "Loan Payment Made",
      description = "Paid ${country.currency.format(payAmount)} toward ${loan.loanType} loan (remaining: ${country.currency.format(nextBalance)}).",
      deltaSummary = "Cash -${country.currency.format(payAmount)}",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        loans = updatedLoans,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = if (nextBalance == 0L) "Paid off ${loan.loanType} loan!" else "Remaining balance: ${country.currency.format(nextBalance)}.",
      success = true,
    )
  }

  /**
   * Returns all property listings localized to the player's current country and city cost-of-living index.
   */
  fun getAvailablePropertyListings(snapshot: GameSnapshot): List<LocalizedPropertyListing> {
    val country = snapshot.countryConfig
    val city = country.findCity(snapshot.player.cityId)
    val fx = country.currency.usdExchangeRate.coerceAtLeast(0.5) * city.costOfLivingIndex.coerceIn(0.6, 1.8)

    return professionCatalog.getPropertyListings().map { listing ->
      val localPrice = ((listing.basePriceUsd * fx) / 500.0).roundToLong().coerceAtLeast(2L) * 500L
      val localRent = ((listing.baseMonthlyRentUsd * fx) / 10.0).roundToLong().coerceAtLeast(10L) * 10L
      val downPct = if (listing.minDownPaymentPct > 0.0) listing.minDownPaymentPct else 20.0
      val minDown = (localPrice * (downPct / 100.0)).roundToLong().coerceAtLeast(100L)
      LocalizedPropertyListing(
        listing = listing,
        localPrice = localPrice,
        localMonthlyRent = localRent,
        minDownPaymentLocal = minDown,
      )
    }
  }

  /**
   * Purchases a property matching [templateId], either all-cash (`withMortgage = false`) or
   * with a 20%-down 30-year mortgage (`withMortgage = true`).
   */
  fun buyProperty(
    snapshot: GameSnapshot,
    templateId: String,
    withMortgage: Boolean = true,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    if (!player.isAlive) return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    if (player.ageAt(date) < 18) return EngineActionResult(snapshot, null, "Must be 18+ to purchase real estate.", success = false)

    val localized = getAvailablePropertyListings(snapshot).firstOrNull { it.listing.templateId == templateId }
      ?: return EngineActionResult(snapshot, null, "Property listing '$templateId' not found.", success = false)

    val country = snapshot.countryConfig
    val city = country.findCity(player.cityId)
    val downPayment = if (withMortgage) localized.minDownPaymentLocal else localized.localPrice
    if (player.cash < downPayment) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Need ${country.currency.formatExact(downPayment)} cash to buy ${localized.listing.title}.",
        success = false,
      )
    }

    val mortgagePrincipal = if (withMortgage) (localized.localPrice - downPayment).coerceAtLeast(0L) else 0L
    val monthlyMortgage = if (mortgagePrincipal > 0L) {
      computeMonthlyLoanPayment(mortgagePrincipal, 6.25, 360)
    } else {
      0L
    }

    val nextPropId = (snapshot.properties.maxOfOrNull { it.id } ?: 0L) + 1L
    val newProperty = PropertyRecord(
      id = nextPropId,
      ownerCharId = player.id,
      countryId = country.id,
      cityId = city.id,
      propertyType = localized.listing.propertyType,
      title = "${localized.listing.title} (${city.name})",
      purchasePrice = localized.localPrice,
      currentValue = localized.localPrice,
      mortgageRemaining = mortgagePrincipal,
      monthlyPayment = monthlyMortgage,
      monthlyRentIncome = 0L,
      conditionPct = 95,
      purchasedYear = date.year,
    )

    val updatedPlayer = player.copy(
      cash = player.cash - downPayment,
      happiness = (player.happiness + 6).coerceIn(0, 100),
      reputation = (player.reputation + 2).coerceIn(0, 100),
      monthlyExpenses = player.monthlyExpenses + monthlyMortgage,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val paymentMode = if (withMortgage) {
      "with ${country.currency.format(downPayment)} down & 30-yr mortgage (${country.currency.format(monthlyMortgage)}/mo)"
    } else {
      "in cash"
    }
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Purchased ${localized.listing.title}",
      description = "Bought ${newProperty.title} for ${country.currency.format(localized.localPrice)} $paymentMode.",
      deltaSummary = "Cash -${country.currency.format(downPayment)}",
      isMajor = true,
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        properties = snapshot.properties + newProperty,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Purchased ${newProperty.title}!",
      success = true,
    )
  }

  /**
   * Toggles rental status for [propertyId], computing localized monthly rent from property value & condition.
   */
  fun togglePropertyRental(snapshot: GameSnapshot, propertyId: Long): EngineActionResult {
    val index = snapshot.properties.indexOfFirst { it.id == propertyId }
    if (index < 0) return EngineActionResult(snapshot, null, "Property not found.", success = false)

    val property = snapshot.properties[index]
    val country = snapshot.countryConfig
    val date = snapshot.world.currentDate
    val isCurrentlyRented = property.monthlyRentIncome > 0L

    val nextRent = if (isCurrentlyRented) {
      0L
    } else {
      val matchingListing = professionCatalog.getPropertyListings()
        .firstOrNull { property.title.startsWith(it.title) || it.propertyType == property.propertyType }
      val yieldRatio = if (matchingListing != null && matchingListing.basePriceUsd > 0L) {
        matchingListing.baseMonthlyRentUsd.toDouble() / matchingListing.basePriceUsd.toDouble()
      } else {
        0.0055
      }
      val conditionMultiplier = (0.70 + (property.conditionPct / 100.0) * 0.35).coerceIn(0.65, 1.05)
      (property.currentValue * yieldRatio * conditionMultiplier).roundToLong().coerceAtLeast(100L)
    }

    val updatedProps = snapshot.properties.toMutableList()
    updatedProps[index] = property.copy(monthlyRentIncome = nextRent)

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = if (nextRent > 0L) "Rented Out ${property.title}" else "Ended Lease on ${property.title}",
      description = if (nextRent > 0L) {
        "Leased ${property.title} for ${country.currency.format(nextRent)}/month."
      } else {
        "Took ${property.title} off the rental market."
      },
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        properties = updatedProps,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = if (nextRent > 0L) {
        "Renting ${property.title} for ${country.currency.format(nextRent)}/mo."
      } else {
        "${property.title} is no longer rented."
      },
      success = true,
    )
  }

  /**
   * Renovates [propertyId], restoring `conditionPct` to 100 and boosting market valuation.
   */
  fun renovateProperty(snapshot: GameSnapshot, propertyId: Long): EngineActionResult {
    val index = snapshot.properties.indexOfFirst { it.id == propertyId }
    if (index < 0) return EngineActionResult(snapshot, null, "Property not found.", success = false)

    val property = snapshot.properties[index]
    val country = snapshot.countryConfig
    val renovationCost = (property.currentValue * 0.08).roundToLong().coerceAtLeast(100L)
    if (snapshot.player.cash < renovationCost) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Renovation requires ${country.currency.formatExact(renovationCost)} cash.",
        success = false,
      )
    }

    val valueGain = (property.currentValue * 0.13).roundToLong().coerceAtLeast(renovationCost + 100L)
    val updatedProps = snapshot.properties.toMutableList()
    updatedProps[index] = property.copy(
      conditionPct = 100,
      currentValue = property.currentValue + valueGain,
    )

    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Renovated ${property.title}",
      description = "Invested ${country.currency.format(renovationCost)} in upgrades; property value rose to ${country.currency.format(updatedProps[index].currentValue)}.",
      deltaSummary = "Cash -${country.currency.format(renovationCost)}",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(cash = snapshot.player.cash - renovationCost),
        properties = updatedProps,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Renovated ${property.title} to 100% condition!",
      success = true,
    )
  }

  /**
   * Sells [propertyId], settling any remaining mortgage and returning net equity to player cash.
   */
  fun sellProperty(snapshot: GameSnapshot, propertyId: Long): EngineActionResult {
    val index = snapshot.properties.indexOfFirst { it.id == propertyId }
    if (index < 0) return EngineActionResult(snapshot, null, "Property not found.", success = false)

    val property = snapshot.properties[index]
    val country = snapshot.countryConfig
    val date = snapshot.world.currentDate
    val conditionFactor = (0.75 + property.conditionPct / 400.0).coerceIn(0.75, 1.05)
    val salePrice = (property.currentValue * conditionFactor).roundToLong()
    val netProceeds = salePrice - property.mortgageRemaining

    val (nextCash, nextSavings, nextDebt) = characterEngine.applyCashDelta(
      cash = snapshot.player.cash,
      savings = snapshot.player.savings,
      debt = snapshot.player.debt,
      delta = netProceeds,
    )
    val updatedPlayer = snapshot.player.copy(
      cash = nextCash,
      savings = nextSavings,
      debt = nextDebt,
      monthlyExpenses = (snapshot.player.monthlyExpenses - property.monthlyPayment).coerceAtLeast(0L),
    )

    val updatedProps = snapshot.properties.toMutableList().apply { removeAt(index) }
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Sold ${property.title}",
      description = "Sold ${property.title} for ${country.currency.format(salePrice)} (net proceeds after mortgage: ${country.currency.format(netProceeds)}).",
      deltaSummary = if (netProceeds >= 0L) "Cash +${country.currency.format(netProceeds)}" else "Debt settled",
      isMajor = true,
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        properties = updatedProps,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Sold ${property.title} (net ${country.currency.format(netProceeds)}).",
      success = true,
    )
  }

  /**
   * Applies annual macro-cycle return volatility to volatile investment accounts and updates
   * property condition decay and condition-sensitive valuation adjustments during `ageUp`.
   */
  fun processAnnualMarketAndPropertyTick(
    accounts: List<FinancialAccount>,
    properties: List<PropertyRecord>,
    countryState: CountryRuntimeState,
    rng: DeterministicRng,
  ): Pair<List<FinancialAccount>, List<PropertyRecord>> {
    val optionsByType = professionCatalog.getInvestmentOptions().associateBy { it.accountType }

    val updatedAccounts = accounts.map { acc ->
      val option = optionsByType[acc.accountType]
      val volatility = option?.volatilityPct ?: when {
        acc.accountType.contains("SAVINGS", ignoreCase = true) ||
          acc.accountType.contains("HIGH_YIELD", ignoreCase = true) ||
          acc.accountType.contains("CD", ignoreCase = true) -> 0.0
        else -> 8.0
      }
      if (volatility <= 0.1 || acc.balance <= 0L) {
        acc
      } else {
        val macroShiftPct = when (countryState.macroCycle) {
          MacroCycle.EXPANSION -> 3.5 + rng.nextDouble() * (volatility * 0.55)
          MacroCycle.STEADY -> -1.0 + rng.nextDouble() * (volatility * 0.45)
          MacroCycle.SLOWDOWN -> -4.5 + rng.nextDouble() * (volatility * 0.35)
          MacroCycle.RECESSION -> -10.5 + rng.nextDouble() * (volatility * 0.30)
        }
        val nextBalance = (acc.balance * (1.0 + macroShiftPct / 100.0)).roundToLong().coerceAtLeast(0L)
        acc.copy(balance = nextBalance)
      }
    }

    val updatedProperties = properties.map { prop ->
      val nextCondition = (prop.conditionPct - rng.nextInt(1, 3)).coerceIn(20, 100)
      val conditionAdjustment = when {
        nextCondition < 50 -> 0.97
        nextCondition >= 90 -> 1.008
        else -> 1.0
      }
      val nextValue = (prop.currentValue * conditionAdjustment).roundToLong().coerceAtLeast(prop.purchasePrice / 3L)
      val nextPayment = if (prop.mortgageRemaining <= 0L) 0L else prop.monthlyPayment
      prop.copy(
        conditionPct = nextCondition,
        currentValue = nextValue,
        monthlyPayment = nextPayment,
      )
    }

    return updatedAccounts to updatedProperties
  }

  private fun computeMonthlyLoanPayment(principal: Long, annualRatePct: Double, termMonths: Int): Long {
    val r = annualRatePct / 100.0 / 12.0
    if (r <= 0.0) return (principal / termMonths.coerceAtLeast(1)).coerceAtLeast(1L)
    val denom = 1.0 - (1.0 + r).pow(-termMonths.toDouble())
    return ((principal * r) / denom).roundToLong().coerceAtLeast(1L)
  }
}
