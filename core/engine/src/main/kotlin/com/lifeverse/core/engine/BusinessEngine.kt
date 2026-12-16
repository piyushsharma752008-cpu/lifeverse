package com.lifeverse.core.engine

import com.lifeverse.core.countries.DefaultPoliticalEconomyCatalog
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.BuyoutOffer
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.core.model.NewsItem
import com.lifeverse.core.model.SocialPost
import kotlin.math.roundToLong

/**
 * Pure-Kotlin corporate lifecycle engine supporting all 9 [BusinessSector]s:
 * startup formation, hiring/layoffs, branch expansion, corporate debt, equity issuance,
 * quarterly P&L simulation, M&A buyout offers, and insolvency liquidation.
 */
class BusinessEngine(
  private val wagePolicyEngine: WagePolicyEngine = WagePolicyEngine(DefaultPoliticalEconomyCatalog()),
) {

  private data class SectorProfile(
    val startupCostUsd: Long,
    val quarterlyRevPerEmployeeUsd: Long,
    val quarterlyCostPerEmployeeUsd: Long,
    val quarterlyBranchOverheadUsd: Long,
    val recessionSensitivity: Double,
    val tradeSensitivity: Double,
    val valuationMultiple: Double,
  )

  private val sectorProfiles: Map<BusinessSector, SectorProfile> = mapOf(
    BusinessSector.TECHNOLOGY to SectorProfile(35_000L, 28_000L, 18_500L, 7_500L, 0.85, 0.35, 3.6),
    BusinessSector.HEALTHCARE to SectorProfile(55_000L, 30_000L, 20_500L, 10_000L, 0.96, 0.15, 3.0),
    BusinessSector.RETAIL to SectorProfile(18_000L, 16_000L, 11_200L, 5_000L, 0.78, 0.25, 2.2),
    BusinessSector.MANUFACTURING to SectorProfile(70_000L, 32_000L, 22_000L, 12_500L, 0.80, 0.40, 2.5),
    BusinessSector.MEDIA to SectorProfile(16_000L, 17_500L, 11_800L, 4_500L, 0.76, 0.22, 2.7),
    BusinessSector.HOSPITALITY to SectorProfile(28_000L, 18_000L, 12_200L, 6_500L, 0.70, 0.20, 2.3),
    BusinessSector.FINANCE to SectorProfile(50_000L, 34_000L, 22_000L, 9_500L, 0.74, 0.30, 3.2),
    BusinessSector.TRANSPORTATION to SectorProfile(45_000L, 24_000L, 16_800L, 8_500L, 0.84, 0.38, 2.4),
    BusinessSector.REAL_ESTATE to SectorProfile(80_000L, 36_000L, 23_000L, 11_000L, 0.82, 0.12, 3.4),
  )

  data class QuarterlyCycleOutcome(
    val updatedBusinesses: List<BusinessRecord>,
    val updatedPlayer: Character,
    val updatedBuyoutOffers: List<BuyoutOffer>,
    val newEvents: List<LifeEventRecord>,
    val newNews: List<NewsItem>,
    val nextSequenceNo: Long,
  )

  /**
   * Computes localized startup capital required to launch a business in [sector] inside [country].
   */
  fun getStartupCostLocal(sector: BusinessSector, country: CountryConfig): Long {
    val profile = sectorProfiles.getValue(sector)
    val raw = profile.startupCostUsd * country.currency.usdExchangeRate.coerceAtLeast(0.5)
    return ((raw / 100.0).roundToLong() * 100L).coerceAtLeast(1_000L)
  }

  /**
   * Founds a new [BusinessRecord] in [sector], deducting [initialCapital] (or localized minimum) from player cash.
   */
  fun foundBusiness(
    snapshot: GameSnapshot,
    name: String,
    sector: BusinessSector,
    initialCapital: Long? = null,
  ): EngineActionResult {
    val player = snapshot.player
    val date = snapshot.world.currentDate
    val age = player.ageAt(date)
    if (!player.isAlive) {
      return EngineActionResult(snapshot, null, "${player.fullName} is no longer alive.", success = false)
    }
    if (age < 18) {
      return EngineActionResult(snapshot, null, "Must be at least 18 years old to found a company.", success = false)
    }
    val cleanName = name.trim()
    if (cleanName.isBlank()) {
      return EngineActionResult(snapshot, null, "Business name cannot be empty.", success = false)
    }

    val country = snapshot.countryConfig
    val minStartupCost = getStartupCostLocal(sector, country)
    val startupCost = initialCapital?.coerceAtLeast(minStartupCost) ?: minStartupCost
    if (initialCapital != null && initialCapital < minStartupCost) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Minimum seed capital for ${sector.label} is ${country.currency.formatExact(minStartupCost)}.",
        success = false,
      )
    }
    if (player.cash < startupCost) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Need ${country.currency.formatExact(startupCost)} cash to launch a ${sector.label} company.",
        success = false,
      )
    }

    val nextId = (snapshot.businesses.maxOfOrNull { it.id } ?: 0L) + 1L
    val workingCapital = (startupCost * 0.45).roundToLong()
    val profile = sectorProfiles.getValue(sector)
    val templateBiz = BusinessRecord(
      id = nextId,
      ownerCharId = player.id,
      name = cleanName,
      sector = sector,
      countryId = player.countryId,
      cityId = player.cityId,
      foundedYear = date.year,
      ownershipPct = 100.0,
      totalShares = 1_000_000L,
      valuation = startupCost,
      cashReserve = workingCapital,
      quarterlyRevenue = 0L,
      quarterlyExpenses = 0L,
      quarterlyProfit = 0L,
      debt = 0L,
      employeesCount = 2,
      branchesCount = 1,
      reputation = 52,
      status = STATUS_ACTIVE,
    )
    val minWagePolicy = wagePolicyEngine.applicableMinimumWageForBusiness(snapshot, templateBiz)
    val startingAnnualWage = minWagePolicy?.minimumAnnualWage?.let { (it * 1.15).roundToLong() }
      ?: ((profile.quarterlyCostPerEmployeeUsd * 3.0) * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val newBusiness = templateBiz.copy(wagePerEmployeeAnnual = startingAnnualWage)

    val updatedPlayer = player.copy(
      cash = player.cash - startupCost,
      reputation = (player.reputation + 4).coerceIn(0, 100),
      happiness = (player.happiness + 6).coerceIn(0, 100),
      stress = (player.stress + 5).coerceIn(0, 100),
      traits = player.traits.copy(
        ambition = player.traits.ambition + 2,
        riskTolerance = player.traits.riskTolerance + 1,
      ).clamped(),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Founded $cleanName",
      description = "Incorporated $cleanName (${sector.label}) in ${country.findCity(player.cityId).name} with ${country.currency.format(startupCost)} seed capital.",
      deltaSummary = "Cash -${country.currency.format(startupCost)}",
      isMajor = true,
    )

    val updatedSnapshot = snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
      player = updatedPlayer,
      businesses = snapshot.businesses + newBusiness,
      recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
      totalEventCount = snapshot.totalEventCount + 1,
    )

    return EngineActionResult(
      snapshot = updatedSnapshot,
      loggedEvent = event,
      feedbackMessage = "Launched $cleanName (${sector.label})!",
      success = true,
    )
  }

  /**
   * Hires [count] additional employees for [businessId], paying a modest onboarding fee from business reserve or cash.
   */
  fun hireStaff(snapshot: GameSnapshot, businessId: Long, count: Int = 1): EngineActionResult {
    if (count <= 0) return EngineActionResult(snapshot, null, "Hire count must be positive.", success = false)
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)

    val country = snapshot.countryConfig
    val onboardingCost = ((2_500.0 * count) * country.currency.usdExchangeRate).roundToLong().coerceAtLeast(100L)
    var updatedReserve = business.cashReserve
    var updatedCash = snapshot.player.cash
    when {
      updatedReserve >= onboardingCost -> updatedReserve -= onboardingCost
      updatedCash >= onboardingCost -> updatedCash -= onboardingCost
      else -> return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient business reserve or cash to hire $count staff (${country.currency.formatExact(onboardingCost)} needed).",
        success = false,
      )
    }

    val updatedBiz = business.copy(
      employeesCount = business.employeesCount + count,
      cashReserve = updatedReserve,
      reputation = (business.reputation + 1).coerceIn(0, 100),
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
      title = "${business.name}: Hired $count Staff",
      description = "Expanded ${business.name} headcount to ${updatedBiz.employeesCount} employees.",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(cash = updatedCash),
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "${business.name} now employs ${updatedBiz.employeesCount} people.",
      success = true,
    )
  }

  /**
   * Lays off [count] employees from [businessId], keeping at least 1 employee active.
   */
  fun layoffStaff(snapshot: GameSnapshot, businessId: Long, count: Int = 1): EngineActionResult {
    if (count <= 0) return EngineActionResult(snapshot, null, "Layoff count must be positive.", success = false)
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)

    val removable = (business.employeesCount - 1).coerceAtLeast(0)
    if (removable == 0) {
      return EngineActionResult(snapshot, null, "${business.name} must retain at least 1 employee.", success = false)
    }
    val actualRemoved = minOf(count, removable)
    val updatedBiz = business.copy(
      employeesCount = business.employeesCount - actualRemoved,
      reputation = (business.reputation - actualRemoved * 2).coerceIn(10, 100),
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
      title = "${business.name}: Downsized $actualRemoved Staff",
      description = "Reduced ${business.name} headcount to ${updatedBiz.employeesCount} employees to cut payroll.",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Reduced ${business.name} staff to ${updatedBiz.employeesCount}.",
      success = true,
    )
  }

  /**
   * Opens an additional branch for [businessId], boosting operational scale and valuation.
   */
  fun openBranch(snapshot: GameSnapshot, businessId: Long): EngineActionResult {
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)

    val country = snapshot.countryConfig
    val branchCost = (getStartupCostLocal(business.sector, country) * 0.65).roundToLong().coerceAtLeast(1_000L)
    var updatedReserve = business.cashReserve
    var updatedCash = snapshot.player.cash
    when {
      updatedReserve >= branchCost -> updatedReserve -= branchCost
      updatedCash >= branchCost -> updatedCash -= branchCost
      else -> return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Need ${country.currency.formatExact(branchCost)} in reserve or personal cash to open a new branch.",
        success = false,
      )
    }

    val updatedBiz = business.copy(
      branchesCount = business.branchesCount + 1,
      employeesCount = business.employeesCount + 2,
      cashReserve = updatedReserve,
      valuation = business.valuation + (branchCost * 0.8).roundToLong(),
      reputation = (business.reputation + 4).coerceIn(0, 100),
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
      title = "${business.name}: Opened Branch #${updatedBiz.branchesCount}",
      description = "Expanded ${business.name} to ${updatedBiz.branchesCount} branches and ${updatedBiz.employeesCount} employees.",
      isMajor = true,
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(cash = updatedCash),
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Opened branch #${updatedBiz.branchesCount} for ${business.name}!",
      success = true,
    )
  }

  /**
   * Secures a corporate credit facility for [businessId], increasing corporate debt and cash reserve.
   */
  fun takeBusinessLoan(snapshot: GameSnapshot, businessId: Long, amountLocal: Long): EngineActionResult {
    if (amountLocal <= 0L) return EngineActionResult(snapshot, null, "Loan amount must be positive.", success = false)
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)

    val country = snapshot.countryConfig
    val creditLimit = maxOf(business.valuation * 2L, getStartupCostLocal(business.sector, country) * 2L)
    if (business.debt + amountLocal > creditLimit) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Exceeds corporate credit ceiling of ${country.currency.format(creditLimit)}.",
        success = false,
      )
    }

    val updatedBiz = business.copy(
      cashReserve = business.cashReserve + amountLocal,
      debt = business.debt + amountLocal,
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
      title = "${business.name}: Corporate Credit Drawn",
      description = "Took a ${country.currency.format(amountLocal)} business loan for working capital.",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Added ${country.currency.format(amountLocal)} credit to ${business.name} reserve.",
      success = true,
    )
  }

  /**
   * Repays corporate debt for [businessId] using business reserve or player cash.
   */
  fun repayBusinessDebt(snapshot: GameSnapshot, businessId: Long, amountLocal: Long): EngineActionResult {
    if (amountLocal <= 0L) return EngineActionResult(snapshot, null, "Repayment amount must be positive.", success = false)
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)
    if (business.debt <= 0L) return EngineActionResult(snapshot, null, "${business.name} has no outstanding debt.", success = false)

    val country = snapshot.countryConfig
    val payAmount = minOf(amountLocal, business.debt)
    var updatedReserve = business.cashReserve
    var updatedCash = snapshot.player.cash
    when {
      updatedReserve >= payAmount -> updatedReserve -= payAmount
      updatedCash >= payAmount -> updatedCash -= payAmount
      else -> return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Insufficient reserve or cash to repay ${country.currency.formatExact(payAmount)}.",
        success = false,
      )
    }

    val updatedBiz = business.copy(
      cashReserve = updatedReserve,
      debt = business.debt - payAmount,
      reputation = (business.reputation + 2).coerceIn(0, 100),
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
      title = "${business.name}: Debt Repaid",
      description = "Paid down ${country.currency.format(payAmount)} of corporate debt (remaining ${country.currency.format(updatedBiz.debt)}).",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(cash = updatedCash),
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Repaid ${country.currency.format(payAmount)} of ${business.name} debt.",
      success = true,
    )
  }

  /**
   * Issues equity shares to outside investors, raising cash capital while diluting ownership percentage.
   */
  fun issueShares(snapshot: GameSnapshot, businessId: Long, equityPctToSell: Double): EngineActionResult {
    if (equityPctToSell !in 5.0..49.0) {
      return EngineActionResult(snapshot, null, "Equity issuance must be between 5% and 49%.", success = false)
    }
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)
    if (business.ownershipPct - equityPctToSell < 15.0) {
      return EngineActionResult(
        snapshot = snapshot,
        loggedEvent = null,
        feedbackMessage = "Must retain at least 15% founder ownership (current ${business.ownershipPct}%).",
        success = false,
      )
    }

    val country = snapshot.countryConfig
    val capitalRaised = (business.valuation * (equityPctToSell / 100.0)).roundToLong().coerceAtLeast(500L)
    val nextOwnership = ((business.ownershipPct - equityPctToSell) * 100.0).roundToLong() / 100.0
    val updatedBiz = business.copy(
      ownershipPct = nextOwnership,
      cashReserve = business.cashReserve + capitalRaised,
      valuation = business.valuation + (capitalRaised / 2L),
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
      title = "${business.name}: Issued Equity Shares",
      description = "Raised ${country.currency.format(capitalRaised)} by selling $equityPctToSell% equity (ownership now $nextOwnership%).",
      isMajor = true,
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Raised ${country.currency.format(capitalRaised)} in growth equity!",
      success = true,
    )
  }

  /**
   * Accepts an active M&A [BuyoutOffer] for [businessId], paying out the founder's ownership share.
   */
  fun acceptBuyoutOffer(snapshot: GameSnapshot, businessId: Long): EngineActionResult {
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)

    val date = snapshot.world.currentDate
    val offer = snapshot.pendingBuyoutOffers.firstOrNull {
      it.businessId == businessId && it.expiresYear >= date.year
    } ?: return EngineActionResult(snapshot, null, "No valid buyout offer pending for ${business.name}.", success = false)

    val country = snapshot.countryConfig
    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val founderPayout = (offer.offerAmount * (business.ownershipPct / 100.0)).roundToLong().coerceAtLeast(0L)

    val updatedBiz = business.copy(
      status = STATUS_ACQUIRED,
      ownershipPct = 0.0,
      valuation = offer.offerAmount,
    )
    val updatedPlayer = snapshot.player.copy(
      cash = snapshot.player.cash + founderPayout,
      reputation = (snapshot.player.reputation + 10).coerceIn(0, 100),
      happiness = (snapshot.player.happiness + 12).coerceIn(0, 100),
    )

    val seqNo = snapshot.world.nextSequenceNo
    val nextNewsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L
    val nextPostId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L

    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "M&A Exit: ${business.name} Acquired!",
      description = "${offer.buyerName} acquired ${business.name} for ${country.currency.format(offer.offerAmount)}. Personal payout: ${country.currency.format(founderPayout)}.",
      deltaSummary = "Cash +${country.currency.format(founderPayout)}",
      isMajor = true,
      isNews = true,
    )
    val news = NewsItem(
      id = nextNewsId,
      year = date.year,
      month = date.month,
      countryId = country.id,
      category = "Markets",
      headline = "${offer.buyerName} Acquires ${business.name} in ${country.currency.format(offer.offerAmount)} Deal",
      summary = "Founder ${updatedPlayer.fullName} completed a high-profile exit in the ${business.sector.label} sector.",
      impactTag = "M_AND_A",
    )
    val post = SocialPost(
      id = nextPostId,
      authorCharId = updatedPlayer.id,
      authorName = updatedPlayer.fullName,
      handle = "@${updatedPlayer.fullName.lowercase().replace(" ", "")}",
      year = date.year,
      month = date.month,
      content = "Bittersweet but proud day: ${business.name} is joining ${offer.buyerName}! Grateful to our entire team.",
      likes = rng.nextInt(120, 650),
      reposts = rng.nextInt(18, 95),
      isPlayerPost = true,
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        pendingBuyoutOffers = snapshot.pendingBuyoutOffers.filterNot { it.businessId == businessId },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
        recentNews = (snapshot.recentNews + news).takeLast(SimulationEngine.MAX_RECENT_NEWS),
        socialPosts = (snapshot.socialPosts + post).takeLast(50),
      ),
      loggedEvent = event,
      feedbackMessage = "Sold ${business.name} to ${offer.buyerName} for ${country.currency.format(founderPayout)}!",
      success = true,
    )
  }

  /**
   * Voluntarily sells or winds down [businessId], returning net liquidation proceeds to player cash.
   */
  fun sellOrCloseBusiness(snapshot: GameSnapshot, businessId: Long): EngineActionResult {
    val business = snapshot.businesses.firstOrNull { it.id == businessId && it.status == STATUS_ACTIVE }
      ?: return EngineActionResult(snapshot, null, "Active business not found.", success = false)

    val country = snapshot.countryConfig
    val date = snapshot.world.currentDate
    val netEquity = (business.valuation * 0.72 + business.cashReserve - business.debt).roundToLong()
    val payout = (netEquity * (business.ownershipPct / 100.0)).roundToLong().coerceAtLeast(0L)

    val updatedBiz = business.copy(status = STATUS_CLOSED, ownershipPct = 0.0, cashReserve = 0L)
    val updatedPlayer = snapshot.player.copy(cash = snapshot.player.cash + payout)

    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FINANCE,
      title = "Closed ${business.name}",
      description = "Wound down ${business.name} with net founder payout of ${country.currency.format(payout)}.",
      deltaSummary = if (payout > 0L) "Cash +${country.currency.format(payout)}" else "",
    )

    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        businesses = snapshot.businesses.map { if (it.id == businessId) updatedBiz else it },
        pendingBuyoutOffers = snapshot.pendingBuyoutOffers.filterNot { it.businessId == businessId },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Closed ${business.name} (received ${country.currency.format(payout)}).",
      success = true,
    )
  }

  /**
   * Simulates one quarterly financial cycle across all active businesses, called 4 times per `ageUp` year.
   * Incorporates `macroCycle`, GDP, inflation, bilateral diplomacy trade openness, corporate taxes,
   * valuation updates, M&A buyout generation, and insolvency bankruptcy checks.
   */
  fun processQuarterlyCycles(
    snapshot: GameSnapshot,
    rng: DeterministicRng,
    quarter: Int = 1,
  ): QuarterlyCycleOutcome {
    val activeCount = snapshot.businesses.count { it.status == STATUS_ACTIVE }
    if (activeCount == 0 && snapshot.pendingBuyoutOffers.isEmpty()) {
      return QuarterlyCycleOutcome(
        updatedBusinesses = snapshot.businesses,
        updatedPlayer = snapshot.player,
        updatedBuyoutOffers = emptyList(),
        newEvents = emptyList(),
        newNews = emptyList(),
        nextSequenceNo = snapshot.world.nextSequenceNo,
      )
    }

    val country = snapshot.countryConfig
    val countryState = snapshot.countryState
    val date = snapshot.world.currentDate
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val cityMultiplier = country.findCity(snapshot.player.cityId).jobMarketIndex.coerceIn(0.7, 1.5)

    val relevantRelations = snapshot.diplomacyRelations.filter {
      it.countryAId == country.id || it.countryBId == country.id
    }
    val avgTradeOpenness = if (relevantRelations.isNotEmpty()) {
      relevantRelations.map { it.tradeOpennessScore }.average()
    } else {
      65.0
    }

    var updatedPlayer = snapshot.player
    val updatedOffers = snapshot.pendingBuyoutOffers
      .filter { it.expiresYear >= date.year }
      .toMutableList()
    val newEvents = mutableListOf<LifeEventRecord>()
    val newNews = mutableListOf<NewsItem>()
    var seq = snapshot.world.nextSequenceNo
    var nextNewsId = (snapshot.recentNews.maxOfOrNull { it.id } ?: 0L) + 1L

    val founderSkillBoost = 1.0 + (
      updatedPlayer.traits.intelligence * 0.002 +
        updatedPlayer.traits.creativity * 0.0015 +
        updatedPlayer.traits.discipline * 0.0015
      )

    val updatedBusinesses = snapshot.businesses.map { biz ->
      if (biz.status != STATUS_ACTIVE) {
        biz
      } else {
        val profile = sectorProfiles.getValue(biz.sector)
        val macroMultiplier = when (countryState.macroCycle) {
          MacroCycle.EXPANSION -> 1.16 + (countryState.gdpGrowthPct * 0.01).coerceIn(0.0, 0.08)
          MacroCycle.STEADY -> 1.03
          MacroCycle.SLOWDOWN -> 0.90 * profile.recessionSensitivity + 0.10
          MacroCycle.RECESSION -> 0.74 * profile.recessionSensitivity + 0.08
        }
        val tradeBoost = 1.0 + ((avgTradeOpenness - 60.0) / 100.0) * profile.tradeSensitivity
        val repBoost = 0.85 + (biz.reputation / 250.0)
        val branchFactor = 1.0 + (biz.branchesCount - 1).coerceAtLeast(0) * 0.14
        val jitter = 0.94 + rng.nextDouble() * 0.12
        val applicablePolicy = wagePolicyEngine.applicableMinimumWageForBusiness(snapshot, biz)
        val statutoryFloor = applicablePolicy?.minimumAnnualWage ?: 0L
        val effectiveAnnualWage = if (!biz.isPubliclyOwned && biz.publicOwnershipPct < 50.0 && statutoryFloor > 0L) {
          maxOf(biz.wagePerEmployeeAnnual, statutoryFloor)
        } else {
          biz.wagePerEmployeeAnnual
        }
        val moraleBoost = if (statutoryFloor > 0L && effectiveAnnualWage > statutoryFloor) {
          val premiumRatio = ((effectiveAnnualWage - statutoryFloor).toDouble() / statutoryFloor.toDouble()).coerceIn(0.0, 1.5)
          1.0 + premiumRatio * 0.08
        } else {
          1.0
        }

        val qRevenue = (
          biz.employeesCount *
            profile.quarterlyRevPerEmployeeUsd *
            exchange *
            cityMultiplier *
            branchFactor *
            macroMultiplier *
            tradeBoost *
            repBoost *
            founderSkillBoost *
            moraleBoost *
            jitter
          ).roundToLong().coerceAtLeast(0L)

        val inflationFactor = 1.0 + (countryState.inflationPct / 100.0) * 0.5
        val opsOverhead = (
          biz.branchesCount * profile.quarterlyBranchOverheadUsd * exchange * cityMultiplier * inflationFactor
          ).roundToLong()
        val payrollAndOps = if (effectiveAnnualWage > 0L) {
          val statutoryBurdenPct = ((applicablePolicy?.employerContributionPct ?: 10.0) +
            (applicablePolicy?.mandatoryPensionPct ?: 5.0)).coerceIn(0.0, 45.0)
          val quarterlyWageBill = (
            biz.employeesCount * (effectiveAnnualWage / 4.0) * (1.0 + statutoryBurdenPct / 100.0)
            ).roundToLong()
          val variableOps = (biz.employeesCount * profile.quarterlyCostPerEmployeeUsd * 0.35 * exchange * cityMultiplier * inflationFactor).roundToLong()
          quarterlyWageBill + variableOps + opsOverhead
        } else {
          (
            (biz.employeesCount * profile.quarterlyCostPerEmployeeUsd +
              biz.branchesCount * profile.quarterlyBranchOverheadUsd) *
              exchange *
              cityMultiplier *
              inflationFactor
            ).roundToLong()
        }
        val debtInterest = (biz.debt * 0.022).roundToLong().coerceAtLeast(0L)
        val qExpenses = payrollAndOps + debtInterest

        val preTaxProfit = qRevenue - qExpenses
        val corpTax = if (preTaxProfit > 0L) {
          (preTaxProfit * (country.corporateTaxRatePct / 100.0)).roundToLong().coerceAtLeast(0L)
        } else {
          0L
        }
        val afterTaxProfit = preTaxProfit - corpTax

        val nextReserveBeforeDiv = biz.cashReserve + afterTaxProfit
        val dividend = if (afterTaxProfit > 0L && nextReserveBeforeDiv > qExpenses * 1.5) {
          (afterTaxProfit * 0.25 * (biz.ownershipPct / 100.0)).roundToLong().coerceAtLeast(0L)
        } else {
          0L
        }
        if (dividend > 0L) {
          updatedPlayer = updatedPlayer.copy(cash = updatedPlayer.cash + dividend)
        }

        val nextReserve = nextReserveBeforeDiv - dividend
        val annualizedRevVal = (qRevenue * 4L * profile.valuationMultiple * 0.4).roundToLong()
        val annualizedProfitVal = maxOf(0L, afterTaxProfit * 4L * 8L)
        val nextValuation = maxOf(
          nextReserve - biz.debt,
          annualizedRevVal + annualizedProfitVal - biz.debt,
        ).coerceAtLeast(0L)

        val nextRep = (biz.reputation + if (afterTaxProfit > 0L) 1 else -1).coerceIn(10, 100)
        val insolvencyThreshold = -((profile.startupCostUsd * 0.6) * exchange).roundToLong()

        if (nextReserve < insolvencyThreshold && afterTaxProfit < 0L) {
          updatedOffers.removeAll { it.businessId == biz.id }
          newEvents.add(
            LifeEventRecord(
              id = seq,
              sequenceNo = seq++,
              year = date.year,
              month = date.month,
              day = date.day,
              category = EventCategory.FINANCE,
              title = "Bankruptcy: ${biz.name}",
              description = "${biz.name} entered insolvency in Q$quarter ${date.year} and ceased operations.",
              isMajor = true,
            )
          )
          biz.copy(
            cashReserve = 0L,
            valuation = 0L,
            quarterlyRevenue = qRevenue,
            quarterlyExpenses = qExpenses,
            quarterlyProfit = afterTaxProfit,
            reputation = 10,
            status = STATUS_BANKRUPT,
          )
        } else {
          // Check M&A buyout offer eligibility for thriving businesses
          val minOfferThreshold = (55_000.0 * exchange).roundToLong()
          val alreadyHasOffer = updatedOffers.any { it.businessId == biz.id }
          if (!alreadyHasOffer &&
            afterTaxProfit > 0L &&
            nextRep >= 55 &&
            nextValuation >= minOfferThreshold &&
            biz.ownershipPct >= 25.0
          ) {
            val offerChance = if (nextValuation >= minOfferThreshold * 3L) 0.22 else 0.12
            if (rng.chance(offerChance)) {
              val premium = 1.24 + rng.nextDouble() * 0.34
              val offerAmount = (nextValuation * premium).roundToLong().coerceAtLeast(nextValuation + 1_000L)
              val buyer = rng.pick(BUYER_NAMES)
              updatedOffers.add(
                BuyoutOffer(
                  businessId = biz.id,
                  businessName = biz.name,
                  buyerName = buyer,
                  offerAmount = offerAmount,
                  expiresYear = date.year + 2,
                )
              )
              newEvents.add(
                LifeEventRecord(
                  id = seq,
                  sequenceNo = seq++,
                  year = date.year,
                  month = date.month,
                  day = date.day,
                  category = EventCategory.FINANCE,
                  title = "Buyout Offer for ${biz.name}",
                  description = "$buyer offered ${country.currency.format(offerAmount)} to acquire ${biz.name}!",
                  isMajor = true,
                )
              )
              newNews.add(
                NewsItem(
                  id = nextNewsId++,
                  year = date.year,
                  month = date.month,
                  countryId = country.id,
                  category = "Markets",
                  headline = "$buyer Eyes ${biz.name} in ${country.currency.format(offerAmount)} Takeover Bid",
                  summary = "Rising ${biz.sector.label} firm ${biz.name} attracted strategic M&A interest.",
                  impactTag = "BUYOUT_BID",
                )
              )
            }
          }

          biz.copy(
            cashReserve = nextReserve,
            valuation = nextValuation,
            quarterlyRevenue = qRevenue,
            quarterlyExpenses = qExpenses,
            quarterlyProfit = afterTaxProfit,
            reputation = nextRep,
          )
        }
      }
    }

    return QuarterlyCycleOutcome(
      updatedBusinesses = updatedBusinesses,
      updatedPlayer = updatedPlayer,
      updatedBuyoutOffers = updatedOffers,
      newEvents = newEvents,
      newNews = newNews,
      nextSequenceNo = seq,
    )
  }

  companion object {
    const val STATUS_ACTIVE = "ACTIVE"
    const val STATUS_ACQUIRED = "ACQUIRED"
    const val STATUS_CLOSED = "CLOSED"
    const val STATUS_BANKRUPT = "BANKRUPT"

    private val BUYER_NAMES = listOf(
      "Apex Horizon Ventures",
      "Vanguard Global Holdings",
      "Sterling Capital Partners",
      "Meridian Strategic Corp",
      "Pacific Sovereign Partners",
      "Helios Industrial Group",
    )
  }
}
