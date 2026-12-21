package com.lifeverse.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.LifestyleAndFameEngine
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors
import kotlin.math.roundToLong

@Composable
fun LifestyleAndFameSubScreen(
  snapshot: GameSnapshot,
  vehicleCatalog: List<LifestyleAndFameEngine.VehicleListing>,
  luxuryCatalog: List<LifestyleAndFameEngine.LuxuryListing>,
  brandDealCatalog: List<LifestyleAndFameEngine.BrandDealTemplate>,
  isBusy: Boolean,
  callbacks: LifestyleFameCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val fp = snapshot.fameProfile
  val currency = snapshot.countryConfig.currency
  val exchange = snapshot.countryConfig.currency.usdExchangeRate.coerceAtLeast(0.5)
  val semantic = MaterialTheme.lifeverseColors

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Fame, Celebrity & Brand Partnerships
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            SectionHeader(title = "Fame & Public Status", trailing = fp.celebrityTier.label)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "${fp.followersCount} Followers • ${fp.awards.size} Awards • ${fp.activeBrandDeals.size} Brand Deals",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusBadgePill(text = "Fame ${fp.fameScore}%", accentColor = semantic.politicsGold)
        }
        Spacer(modifier = Modifier.height(10.dp))
        StatProgressBar("Fame Score", fp.fameScore, semantic.politicsGold)
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar("Public Approval", fp.publicApproval, semantic.health)
        if (fp.controversyHeat > 0) {
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Controversy Heat", fp.controversyHeat, MaterialTheme.colorScheme.error)
        }

        if (player.isAlive && !snapshot.prisonState.isIncarcerated) {
          Spacer(modifier = Modifier.height(12.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { callbacks.onGoViralOrInterview(false) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Post Viral", maxLines = 1)
            }
            OutlinedButton(
              onClick = { callbacks.onGoViralOrInterview(true) },
              enabled = !isBusy && fp.fameScore >= 15,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Interview", maxLines = 1)
            }
            if (fp.controversyHeat > 5) {
              OutlinedButton(
                onClick = callbacks.onResolveFameControversy,
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
              ) {
                Text("PR Fix", maxLines = 1)
              }
            }
          }
        }
      }
    }

    // Active & Available Brand Endorsements
    item {
      SectionHeader(title = "Sponsorships & Brand Deals", trailing = "${fp.activeBrandDeals.size} active")
    }
    if (fp.activeBrandDeals.isNotEmpty()) {
      items(fp.activeBrandDeals, key = { "active_deal_${it.id}" }) { deal ->
        SectionCard(borderColor = semantic.health.copy(alpha = 0.5f)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = deal.brandName, style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${deal.category} • ${deal.yearsRemaining} yr(s) left",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = "${currency.format(deal.annualPayout)}/yr")
          }
        }
      }
    }
    items(brandDealCatalog, key = { it.id }) { tpl ->
      val annualLocal = (tpl.baseAnnualPayoutUsd * exchange).roundToLong()
      val signed = fp.activeBrandDeals.any { it.brandName == tpl.brandName }
      val eligible = fp.fameScore >= tpl.minFameRequired && !signed && !snapshot.prisonState.isIncarcerated
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = tpl.brandName, style = MaterialTheme.typography.titleSmall)
            Text(
              text = "${tpl.category} • Requires Fame ${tpl.minFameRequired}+ (${tpl.durationYears} yrs)",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
            onClick = { callbacks.onSignBrandDeal(tpl.id) },
            enabled = player.isAlive && !isBusy && eligible,
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(if (signed) "Signed" else "${currency.format(annualLocal)}/yr")
          }
        }
      }
    }

    // 2. Owned Garage
    if (snapshot.vehicles.isNotEmpty()) {
      item {
        SectionHeader(title = "Your Garage", trailing = "${snapshot.vehicles.size} vehicles")
      }
      items(snapshot.vehicles, key = { "veh_${it.id}" }) { vehicle ->
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = vehicle.name, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${vehicle.category.label} • Bought ${vehicle.purchasedYear} • +${vehicle.prestigeBonus} Prestige",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = currency.format(vehicle.currentValue))
          }
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Condition", vehicle.conditionPct, semantic.health)
          Spacer(modifier = Modifier.height(6.dp))
          ProfileKeyValueRow("Annual Maintenance", currency.formatExact(vehicle.annualMaintenanceCost), showDivider = false)
          if (player.isAlive && !snapshot.prisonState.isIncarcerated) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { callbacks.onServiceOrDriveVehicle(vehicle.id, false) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Joyride")
              }
              OutlinedButton(
                onClick = { callbacks.onServiceOrDriveVehicle(vehicle.id, true) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Service")
              }
              OutlinedButton(
                onClick = { callbacks.onSellVehicle(vehicle.id) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
              ) {
                Text("Sell")
              }
            }
          }
        }
      }
    }

    // 3. Dealership Catalog
    item {
      SectionHeader(title = "Vehicle Dealership", trailing = "${vehicleCatalog.size} models")
    }
    items(vehicleCatalog, key = { it.id }) { listing ->
      val price = (listing.basePriceUsd * exchange).roundToLong()
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = listing.name, style = MaterialTheme.typography.titleSmall)
            Text(
              text = "${listing.category.label} • Prestige +${listing.prestigeBonus}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
            onClick = { callbacks.onBuyVehicle(listing.id) },
            enabled = player.isAlive && !isBusy && !snapshot.prisonState.isIncarcerated && player.cash >= price,
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(currency.format(price))
          }
        }
      }
    }

    // 4. Luxury Collectibles
    if (snapshot.luxuryAssets.isNotEmpty()) {
      item {
        SectionHeader(title = "Owned Luxury & Collectibles", trailing = "${snapshot.luxuryAssets.size} items")
      }
      items(snapshot.luxuryAssets, key = { "lux_${it.id}" }) { item ->
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = item.name, style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${item.category.label} • Value ${currency.format(item.currentValue)} • +${item.prestigeBonus} Prestige",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            OutlinedButton(
              onClick = { callbacks.onSellLuxuryAsset(item.id) },
              enabled = player.isAlive && !isBusy,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Sell")
            }
          }
        }
      }
    }

    item {
      SectionHeader(title = "Luxury & Collectibles Boutique", trailing = "${luxuryCatalog.size} items")
    }
    items(luxuryCatalog, key = { it.id }) { item ->
      val price = (item.basePriceUsd * exchange).roundToLong()
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = item.name, style = MaterialTheme.typography.titleSmall)
            Text(
              text = "${item.category.label} • +${item.prestigeBonus} Prestige",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
            onClick = { callbacks.onBuyLuxuryAsset(item.id) },
            enabled = player.isAlive && !isBusy && !snapshot.prisonState.isIncarcerated && player.cash >= price,
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(currency.format(price))
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}
