package com.lifeverse.core.engine

import com.lifeverse.core.model.BrandDealRecord
import com.lifeverse.core.model.DeterministicRng
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.FameAwardRecord
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.LuxuryAssetCategory
import com.lifeverse.core.model.LuxuryAssetRecord
import com.lifeverse.core.model.PropertyInteriorStyle
import com.lifeverse.core.model.SocialPost
import com.lifeverse.core.model.VehicleCategory
import com.lifeverse.core.model.VehicleRecord
import kotlin.math.roundToLong

/**
 * Manages vehicles, property interior customization, luxury & collectibles, celebrity fame,
 * social follower growth, brand sponsorships, interviews, controversies, and awards.
 */
class LifestyleAndFameEngine {

  data class VehicleListing(
    val id: String,
    val name: String,
    val category: VehicleCategory,
    val basePriceUsd: Long,
    val annualMaintenanceUsd: Long,
    val prestigeBonus: Int,
  )

  data class LuxuryListing(
    val id: String,
    val name: String,
    val category: LuxuryAssetCategory,
    val basePriceUsd: Long,
    val prestigeBonus: Int,
  )

  data class BrandDealTemplate(
    val id: String,
    val brandName: String,
    val category: String,
    val baseAnnualPayoutUsd: Long,
    val minFameRequired: Int,
    val durationYears: Int,
    val reputationImpact: Int,
  )

  val vehicleCatalog: List<VehicleListing> = listOf(
    VehicleListing("veh_civic_hatch", "Metro Compact Hatchback", VehicleCategory.COMMUTER, 14_000L, 600L, 3),
    VehicleListing("veh_family_suv", "Apex Horizon SUV", VehicleCategory.SUV, 32_000L, 1_100L, 7),
    VehicleListing("veh_volt_ev", "VoltAir Long-Range EV", VehicleCategory.ELECTRIC, 46_000L, 750L, 11),
    VehicleListing("veh_apex_gt", "Veloce Twin-Turbo GT", VehicleCategory.SPORTS, 88_000L, 2_800L, 18),
    VehicleListing("veh_sovereign_saloon", "Sovereign Executive Flagship", VehicleCategory.LUXURY, 145_000L, 4_200L, 25),
    VehicleListing("veh_classic_1968", "1968 Heritage Grand Coupe", VehicleCategory.CLASSIC, 210_000L, 3_200L, 30),
  )

  val luxuryCatalog: List<LuxuryListing> = listOf(
    LuxuryListing("lux_chrono", "Geneva Mechanical Chronograph", LuxuryAssetCategory.WATCH, 12_000L, 8),
    LuxuryListing("lux_wardrobe", "Bespoke Tailored Couture Vault", LuxuryAssetCategory.DESIGNER, 18_000L, 10),
    LuxuryListing("lux_jewelry", "Heirloom Emerald & Diamond Set", LuxuryAssetCategory.JEWELRY, 42_000L, 14),
    LuxuryListing("lux_art", "Modernist Gallery Canvas", LuxuryAssetCategory.FINE_ART, 75_000L, 18),
    LuxuryListing("lux_rare_coins", "Sovereign Vintage Mint Collection", LuxuryAssetCategory.COLLECTIBLE, 55_000L, 16),
    LuxuryListing("lux_yacht", "Adriatic Private Motor Yacht", LuxuryAssetCategory.AVIATION_YACHT, 680_000L, 42),
  )

  val brandDealTemplates: List<BrandDealTemplate> = listOf(
    BrandDealTemplate("deal_fitness", "Pulse Activewear", "Fitness & Gear", 18_000L, 15, 2, 3),
    BrandDealTemplate("deal_tech", "Nova Consumer Tech", "Consumer Electronics", 48_000L, 35, 2, 4),
    BrandDealTemplate("deal_luxury", "Atelier Vesper", "Luxury Lifestyle", 125_000L, 62, 3, 6),
    BrandDealTemplate("deal_global", "Aura Global Beverage", "Worldwide Campaign", 260_000L, 84, 3, 5),
  )

  fun buyVehicle(snapshot: GameSnapshot, listingId: String): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Cannot purchase vehicles right now.", success = false)
    }
    if (player.ageAt(snapshot.world.currentDate) < 18) {
      return EngineActionResult(snapshot, null, "Must be 18+ to purchase a vehicle.", success = false)
    }
    val listing = vehicleCatalog.firstOrNull { it.id == listingId }
      ?: return EngineActionResult(snapshot, null, "Vehicle listing not found.", success = false)
    val country = snapshot.countryConfig
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val price = (listing.basePriceUsd * exchange).roundToLong()
    val maintenance = (listing.annualMaintenanceUsd * exchange).roundToLong()
    if (player.cash < price) {
      return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(price)} to purchase ${listing.name}.", success = false)
    }
    val date = snapshot.world.currentDate
    val nextId = (snapshot.vehicles.maxOfOrNull { it.id } ?: 0L) + 1L
    val vehicle = VehicleRecord(
      id = nextId,
      ownerCharId = player.id,
      countryId = country.id,
      name = listing.name,
      category = listing.category,
      purchasePrice = price,
      currentValue = price,
      conditionPct = 100,
      annualMaintenanceCost = maintenance,
      prestigeBonus = listing.prestigeBonus,
      purchasedYear = date.year,
    )
    val updatedPlayer = player.copy(
      cash = player.cash - price,
      happiness = (player.happiness + 6).coerceIn(0, 100),
      reputation = (player.reputation + (listing.prestigeBonus / 5)).coerceIn(0, 100),
    )
    val updatedFame = snapshot.fameProfile.copy(
      fameScore = (snapshot.fameProfile.fameScore + if (listing.prestigeBonus >= 18) 2 else 0).coerceIn(0, 100),
    )
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.LIFESTYLE,
      title = "Purchased ${listing.name}",
      description = "Added a ${listing.category.label} (${listing.name}) for ${country.currency.format(price)}.",
      deltaSummary = "Happiness +6, Prestige +${listing.prestigeBonus}",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = updatedPlayer,
        fameProfile = updatedFame,
        vehicles = snapshot.vehicles + vehicle,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Bought ${listing.name}!",
      success = true,
    )
  }

  fun sellVehicle(snapshot: GameSnapshot, vehicleId: Long): EngineActionResult {
    val v = snapshot.vehicles.firstOrNull { it.id == vehicleId }
      ?: return EngineActionResult(snapshot, null, "Vehicle not found.", success = false)
    val saleProceeds = (v.currentValue * 0.92).roundToLong().coerceAtLeast(100L)
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.LIFESTYLE,
      title = "Sold ${v.name}",
      description = "Sold ${v.name} for ${snapshot.countryConfig.currency.format(saleProceeds)}.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(cash = snapshot.player.cash + saleProceeds),
        vehicles = snapshot.vehicles.filterNot { it.id == vehicleId },
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Sold ${v.name} for ${snapshot.countryConfig.currency.format(saleProceeds)}.",
      success = true,
    )
  }

  fun serviceOrDriveVehicle(snapshot: GameSnapshot, vehicleId: Long, serviceRepair: Boolean): EngineActionResult {
    val idx = snapshot.vehicles.indexOfFirst { it.id == vehicleId }
    if (idx < 0) return EngineActionResult(snapshot, null, "Vehicle not found.", success = false)
    if (snapshot.prisonState.isIncarcerated) return EngineActionResult(snapshot, null, "Unavailable while incarcerated.", success = false)
    val v = snapshot.vehicles[idx]
    val country = snapshot.countryConfig
    val cost = if (serviceRepair) (v.annualMaintenanceCost / 2L).coerceAtLeast(100L) else (v.annualMaintenanceCost / 6L).coerceAtLeast(40L)
    if (snapshot.player.cash < cost) {
      return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(cost)}.", success = false)
    }
    val nextVehicle = if (serviceRepair) {
      v.copy(conditionPct = (v.conditionPct + 25).coerceIn(0, 100))
    } else {
      v.copy(conditionPct = (v.conditionPct - 4).coerceIn(15, 100))
    }
    val nextList = snapshot.vehicles.toMutableList().apply { set(idx, nextVehicle) }
    val nextPlayer = snapshot.player.copy(
      cash = snapshot.player.cash - cost,
      happiness = (snapshot.player.happiness + if (serviceRepair) 2 else 5).coerceIn(0, 100),
      stress = (snapshot.player.stress - if (serviceRepair) 1 else 4).coerceIn(0, 100),
    )
    return EngineActionResult(
      snapshot = snapshot.copy(player = nextPlayer, vehicles = nextList),
      loggedEvent = null,
      feedbackMessage = if (serviceRepair) "Serviced ${v.name} (${nextVehicle.conditionPct}% condition)." else "Took ${v.name} for a scenic weekend drive!",
      success = true,
    )
  }

  fun customizePropertyInterior(
    snapshot: GameSnapshot,
    propertyId: Long,
    style: PropertyInteriorStyle,
  ): EngineActionResult {
    val idx = snapshot.properties.indexOfFirst { it.id == propertyId }
    if (idx < 0) return EngineActionResult(snapshot, null, "Property not found.", success = false)
    val prop = snapshot.properties[idx]
    if (prop.interiorStyle == style) {
      return EngineActionResult(snapshot, null, "Property already features ${style.label}.", success = false)
    }
    val country = snapshot.countryConfig
    val exchange = country.currency.usdExchangeRate.coerceAtLeast(0.5)
    val cost = (style.upgradeUsdCost * exchange).roundToLong()
    if (snapshot.player.cash < cost) {
      return EngineActionResult(snapshot, null, "Interior upgrade requires ${country.currency.formatExact(cost)}.", success = false)
    }
    val baseVal = (prop.currentValue / prop.interiorStyle.valueMultiplier.coerceAtLeast(1.0)).roundToLong()
    val baseRent = (prop.monthlyRentIncome / prop.interiorStyle.rentMultiplier.coerceAtLeast(1.0)).roundToLong()
    val updatedProp = prop.copy(
      interiorStyle = style,
      currentValue = (baseVal * style.valueMultiplier).roundToLong(),
      monthlyRentIncome = (baseRent * style.rentMultiplier).roundToLong(),
      lifestylePrestige = style.prestigeBonus,
      conditionPct = (prop.conditionPct + 10).coerceIn(0, 100),
    )
    val updatedProps = snapshot.properties.toMutableList().apply { set(idx, updatedProp) }
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.LIFESTYLE,
      title = "Redesigned ${prop.title}",
      description = "Upgraded interior of ${prop.title} to ${style.label}, raising property value to ${country.currency.format(updatedProp.currentValue)}.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(
          cash = snapshot.player.cash - cost,
          happiness = (snapshot.player.happiness + 6).coerceIn(0, 100),
          reputation = (snapshot.player.reputation + 2).coerceIn(0, 100),
        ),
        properties = updatedProps,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "${prop.title} upgraded to ${style.label}!",
      success = true,
    )
  }

  fun buyLuxuryAsset(snapshot: GameSnapshot, listingId: String): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Unavailable right now.", success = false)
    }
    val listing = luxuryCatalog.firstOrNull { it.id == listingId }
      ?: return EngineActionResult(snapshot, null, "Luxury item not found.", success = false)
    val country = snapshot.countryConfig
    val price = (listing.basePriceUsd * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    if (player.cash < price) {
      return EngineActionResult(snapshot, null, "Need ${country.currency.formatExact(price)} for ${listing.name}.", success = false)
    }
    val date = snapshot.world.currentDate
    val nextId = (snapshot.luxuryAssets.maxOfOrNull { it.id } ?: 0L) + 1L
    val asset = LuxuryAssetRecord(
      id = nextId,
      ownerCharId = player.id,
      name = listing.name,
      category = listing.category,
      purchasePrice = price,
      currentValue = price,
      prestigeBonus = listing.prestigeBonus,
      purchasedYear = date.year,
    )
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.LIFESTYLE,
      title = "Acquired ${listing.name}",
      description = "Purchased ${listing.category.label}: ${listing.name} for ${country.currency.format(price)}.",
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = player.copy(
          cash = player.cash - price,
          happiness = (player.happiness + 5).coerceIn(0, 100),
          reputation = (player.reputation + (listing.prestigeBonus / 5).coerceAtLeast(1)).coerceIn(0, 100),
        ),
        fameProfile = snapshot.fameProfile.copy(
          fameScore = (snapshot.fameProfile.fameScore + if (listing.prestigeBonus >= 16) 3 else 1).coerceIn(0, 100),
        ),
        luxuryAssets = snapshot.luxuryAssets + asset,
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Acquired ${listing.name}!",
      success = true,
    )
  }

  fun sellLuxuryAsset(snapshot: GameSnapshot, assetId: Long): EngineActionResult {
    val asset = snapshot.luxuryAssets.firstOrNull { it.id == assetId }
      ?: return EngineActionResult(snapshot, null, "Collectible not found.", success = false)
    val payout = asset.currentValue
    return EngineActionResult(
      snapshot = snapshot.copy(
        player = snapshot.player.copy(cash = snapshot.player.cash + payout),
        luxuryAssets = snapshot.luxuryAssets.filterNot { it.id == assetId },
      ),
      loggedEvent = null,
      feedbackMessage = "Sold ${asset.name} for ${snapshot.countryConfig.currency.format(payout)}.",
      success = true,
    )
  }

  fun goViralOrInterview(snapshot: GameSnapshot, isInterview: Boolean): EngineActionResult {
    val player = snapshot.player
    if (!player.isAlive || snapshot.prisonState.isIncarcerated) {
      return EngineActionResult(snapshot, null, "Unavailable while incarcerated.", success = false)
    }
    val age = player.ageAt(snapshot.world.currentDate)
    if (age < 13) return EngineActionResult(snapshot, null, "Social & media campaigns require age 13+.", success = false)
    val fp = snapshot.fameProfile
    if (isInterview && fp.fameScore < 15) {
      return EngineActionResult(snapshot, null, "Need Fame 15+ (Local Buzz) to book media interviews.", success = false)
    }

    val rng = DeterministicRng.fromState(snapshot.world.rngState)
    val date = snapshot.world.currentDate
    val fameGain = if (isInterview) rng.nextInt(4, 9) else rng.nextInt(2, 6)
    val followerGain = (fameGain * (400L + fp.fameScore * 85L)).coerceAtLeast(150L)
    val scandal = rng.chance(if (isInterview) 0.14 else 0.10)

    val nextFame = (fp.fameScore + fameGain).coerceIn(0, 100)
    val nextControversy = if (scandal) (fp.controversyHeat + 18).coerceIn(0, 100) else (fp.controversyHeat - 3).coerceIn(0, 100)
    val nextApproval = if (scandal) (fp.publicApproval - 10).coerceIn(0, 100) else (fp.publicApproval + 4).coerceIn(0, 100)

    val handle = fp.verifiedHandle ?: "@${player.fullName.lowercase().replace(" ", "")}"
    val postContent = if (isInterview) {
      "Great conversation on stage tonight sharing updates on ${player.occupationTitle} life!"
    } else {
      "Sharing a big personal milestone from ${snapshot.countryConfig.findCity(player.cityId).name} — grateful for the momentum!"
    }
    val nextPostId = (snapshot.socialPosts.maxOfOrNull { it.id } ?: 0L) + 1L
    val newPost = SocialPost(
      id = nextPostId,
      authorCharId = player.id,
      authorName = player.fullName,
      handle = handle,
      year = date.year,
      month = date.month,
      content = postContent,
      likes = rng.nextInt(120, 900) + (nextFame * 35),
      reposts = rng.nextInt(15, 220) + (nextFame * 5),
      isPlayerPost = true,
    )

    val updatedFp = fp.copy(
      fameScore = nextFame,
      followersCount = fp.followersCount + followerGain,
      publicApproval = nextApproval,
      controversyHeat = nextControversy,
      verifiedHandle = handle,
      interviewsDone = fp.interviewsDone + if (isInterview) 1 else 0,
      viralPostsCount = fp.viralPostsCount + if (!isInterview) 1 else 0,
    )

    val seqNo = snapshot.world.nextSequenceNo
    val title = if (isInterview) "Featured Media Interview" else "Viral Social Post"
    val desc = if (scandal) {
      "Your ${if (isInterview) "interview" else "post"} sparked intense public debate! +$followerGain followers, Controversy +18%."
    } else {
      "Gained +$followerGain followers (${updatedFp.celebrityTier.label}). Fame is now $nextFame%."
    }
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FAME,
      title = title,
      description = desc,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(rngState = rng.snapshot(), nextSequenceNo = seqNo + 1L),
        fameProfile = updatedFp,
        socialPosts = (snapshot.socialPosts + newPost).takeLast(50),
        player = player.copy(reputation = (player.reputation + if (scandal) -4 else 3).coerceIn(0, 100)),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = desc,
      success = true,
    )
  }

  fun signBrandDeal(snapshot: GameSnapshot, templateId: String): EngineActionResult {
    val fp = snapshot.fameProfile
    if (snapshot.prisonState.isIncarcerated) return EngineActionResult(snapshot, null, "Unavailable while incarcerated.", success = false)
    val tpl = brandDealTemplates.firstOrNull { it.id == templateId }
      ?: return EngineActionResult(snapshot, null, "Brand offer not found.", success = false)
    if (fp.fameScore < tpl.minFameRequired) {
      return EngineActionResult(snapshot, null, "Requires Fame >= ${tpl.minFameRequired} (currently ${fp.fameScore}).", success = false)
    }
    if (fp.activeBrandDeals.any { it.brandName == tpl.brandName }) {
      return EngineActionResult(snapshot, null, "Already contracted with ${tpl.brandName}.", success = false)
    }
    if (fp.controversyHeat >= 65) {
      return EngineActionResult(snapshot, null, "Controversy heat (${fp.controversyHeat}%) is too high — address PR backlash first.", success = false)
    }
    val country = snapshot.countryConfig
    val annualLocal = (tpl.baseAnnualPayoutUsd * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    val nextId = (fp.activeBrandDeals.maxOfOrNull { it.id } ?: 0L) + 1L
    val deal = BrandDealRecord(
      id = nextId,
      brandName = tpl.brandName,
      category = tpl.category,
      annualPayout = annualLocal,
      yearsRemaining = tpl.durationYears,
      minFameRequired = tpl.minFameRequired,
      reputationImpact = tpl.reputationImpact,
    )
    val date = snapshot.world.currentDate
    val seqNo = snapshot.world.nextSequenceNo
    val event = LifeEventRecord(
      id = seqNo,
      sequenceNo = seqNo,
      year = date.year,
      month = date.month,
      day = date.day,
      category = EventCategory.FAME,
      title = "Signed Brand Partnership: ${tpl.brandName}",
      description = "Signed a ${tpl.durationYears}-year ${tpl.category} endorsement paying ${country.currency.format(annualLocal)}/yr.",
      isMajor = true,
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        world = snapshot.world.copy(nextSequenceNo = seqNo + 1L),
        player = snapshot.player.copy(
          cash = snapshot.player.cash + annualLocal,
          reputation = (snapshot.player.reputation + tpl.reputationImpact).coerceIn(0, 100),
        ),
        fameProfile = fp.copy(activeBrandDeals = fp.activeBrandDeals + deal),
        recentEvents = (snapshot.recentEvents + event).takeLast(SimulationEngine.MAX_RECENT_EVENTS),
        totalEventCount = snapshot.totalEventCount + 1,
      ),
      loggedEvent = event,
      feedbackMessage = "Signed ${tpl.brandName} for ${country.currency.format(annualLocal)}/yr!",
      success = true,
    )
  }

  fun resolveControversy(snapshot: GameSnapshot): EngineActionResult {
    val fp = snapshot.fameProfile
    if (fp.controversyHeat <= 5) return EngineActionResult(snapshot, null, "No active public controversy to manage.", success = false)
    val country = snapshot.countryConfig
    val prCost = (1_800.0 * country.currency.usdExchangeRate.coerceAtLeast(0.5)).roundToLong()
    if (snapshot.player.cash < prCost) {
      return EngineActionResult(snapshot, null, "PR crisis campaign requires ${country.currency.formatExact(prCost)}.", success = false)
    }
    val nextFp = fp.copy(
      controversyHeat = (fp.controversyHeat - 35).coerceIn(0, 100),
      publicApproval = (fp.publicApproval + 12).coerceIn(0, 100),
    )
    return EngineActionResult(
      snapshot = snapshot.copy(
        player = snapshot.player.copy(cash = snapshot.player.cash - prCost, reputation = (snapshot.player.reputation + 5).coerceIn(0, 100)),
        fameProfile = nextFp,
      ),
      loggedEvent = null,
      feedbackMessage = "Issued transparent public statement; controversy fell to ${nextFp.controversyHeat}%.",
      success = true,
    )
  }

  fun processAnnualLifestyleAndFameTick(
    snapshot: GameSnapshot,
    rng: DeterministicRng,
  ): Pair<GameSnapshot, List<LifeEventRecord>> {
    if (!snapshot.player.isAlive) return snapshot to emptyList()
    var player = snapshot.player
    var fp = snapshot.fameProfile
    val events = mutableListOf<LifeEventRecord>()
    var nextSeq = snapshot.world.nextSequenceNo
    val date = snapshot.world.currentDate

    // 1. Vehicles maintenance & depreciation (classic appreciates)
    var vehicleMaintTotal = 0L
    val updatedVehicles = snapshot.vehicles.map { v ->
      vehicleMaintTotal += v.annualMaintenanceCost
      val valueMult = if (v.category == VehicleCategory.CLASSIC) 1.04 else 0.90
      v.copy(
        currentValue = (v.currentValue * valueMult).roundToLong().coerceAtLeast(500L),
        conditionPct = (v.conditionPct - 4).coerceIn(20, 100),
      )
    }
    // 2. Luxury appreciation
    val updatedLuxury = snapshot.luxuryAssets.map { a ->
      val mult = when (a.category) {
        LuxuryAssetCategory.FINE_ART, LuxuryAssetCategory.COLLECTIBLE, LuxuryAssetCategory.WATCH -> 1.05
        LuxuryAssetCategory.JEWELRY -> 1.03
        else -> 0.94
      }
      a.copy(currentValue = (a.currentValue * mult).roundToLong().coerceAtLeast(200L))
    }

    // 3. Brand deal annual payouts
    var dealPayout = 0L
    val remainingDeals = fp.activeBrandDeals.mapNotNull { deal ->
      dealPayout += deal.annualPayout
      val left = deal.yearsRemaining - 1
      if (left <= 0) null else deal.copy(yearsRemaining = left)
    }
    player = player.copy(cash = (player.cash + dealPayout - vehicleMaintTotal).coerceAtLeast(0L))

    // 4. Fame natural drift & awards milestone
    val isPublicCareer = player.occupationId?.contains("actor") == true ||
      player.occupationId?.contains("musician") == true ||
      player.occupationId?.contains("athlete") == true ||
      player.occupationId?.contains("journalist") == true ||
      snapshot.politicalProfile.currentOfficeId != null
    val fameDrift = if (isPublicCareer) rng.nextInt(1, 5) else if (fp.fameScore > 5) -1 else 0
    val nextFame = (fp.fameScore + fameDrift).coerceIn(0, 100)
    var updatedAwards = fp.awards
    if (nextFame >= 45 && rng.chance(0.18)) {
      val awardTitle = when {
        player.occupationId?.contains("actor") == true -> "Best Lead Screen Performance"
        player.occupationId?.contains("musician") == true -> "Album of the Year Honor"
        player.occupationId?.contains("athlete") == true -> "National Sportsmanship Trophy"
        snapshot.politicalProfile.isActiveInPolitics -> "Distinguished Civic Leadership Medal"
        else -> "Cultural Creator Spotlight Award"
      }
      val awardId = (updatedAwards.maxOfOrNull { it.id } ?: 0L) + 1L
      updatedAwards = updatedAwards + FameAwardRecord(
        id = awardId,
        year = date.year,
        title = awardTitle,
        category = fp.celebrityTier.label,
        prestigeGain = 6,
      )
      events.add(
        LifeEventRecord(
          id = nextSeq,
          sequenceNo = nextSeq++,
          year = date.year,
          month = date.month,
          day = date.day,
          category = EventCategory.FAME,
          title = "Award Won: $awardTitle",
          description = "Recognized nationally with '$awardTitle'!",
          isMajor = true,
        )
      )
    }

    fp = fp.copy(
      fameScore = nextFame,
      activeBrandDeals = remainingDeals,
      awards = updatedAwards,
      controversyHeat = (fp.controversyHeat - 6).coerceIn(0, 100),
    )

    return snapshot.copy(
      world = snapshot.world.copy(nextSequenceNo = nextSeq),
      player = player,
      fameProfile = fp,
      vehicles = updatedVehicles,
      luxuryAssets = updatedLuxury,
    ) to events
  }
}
