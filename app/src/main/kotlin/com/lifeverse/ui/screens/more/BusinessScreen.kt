package com.lifeverse.ui.screens.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.WagePolicyEngine
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.BuyoutOffer
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.ui.components.AmountSelectionDialog
import com.lifeverse.ui.components.ConfirmActionDialog
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors

@Composable
fun BusinessSubScreen(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: BusinessCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val city = remember(snapshot) { snapshot.countryConfig.findCity(player.cityId) }
  val semantic = MaterialTheme.lifeverseColors
  val wagePolicyEngine = remember { WagePolicyEngine() }

  var showLaunchDialog by remember { mutableStateOf(false) }
  var loanTarget by remember { mutableStateOf<BusinessRecord?>(null) }
  var repayTarget by remember { mutableStateOf<BusinessRecord?>(null) }
  var shareTarget by remember { mutableStateOf<BusinessRecord?>(null) }
  var closeTarget by remember { mutableStateOf<BusinessRecord?>(null) }
  var buyoutTarget by remember { mutableStateOf<BuyoutOffer?>(null) }
  var wageTarget by remember { mutableStateOf<BusinessRecord?>(null) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Entrepreneurial Overview + Launch Venture CTA
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            SectionHeader(title = "Entrepreneurial Profile", trailing = city.name)
          }
        }
        Spacer(modifier = Modifier.height(10.dp))
        StatProgressBar("Ambition", player.traits.ambition, MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar("Creativity", player.traits.creativity, semantic.reputation)
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar("Risk Tolerance", player.traits.riskTolerance, semantic.happiness)
        Spacer(modifier = Modifier.height(10.dp))
        ProfileKeyValueRow("Liquid Cash Available", currency.formatExact(player.cash))
        ProfileKeyValueRow("Corporate Tax Rate", "${snapshot.countryConfig.corporateTaxRatePct}%")
        ProfileKeyValueRow("GDP Growth (${snapshot.countryConfig.id})", "${snapshot.countryState.gdpGrowthPct}%", showDivider = false)

        if (player.isAlive) {
          Spacer(modifier = Modifier.height(12.dp))
          Button(
            onClick = { showLaunchDialog = true },
            enabled = !isBusy && player.cash > 0L,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Text("Launch New Venture")
          }
        }
      }
    }

    // Pending M&A Buyout Offers Banner
    if (snapshot.pendingBuyoutOffers.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Incoming M&A Buyout Offers",
          trailing = "${snapshot.pendingBuyoutOffers.size} active",
        )
      }
      items(snapshot.pendingBuyoutOffers, key = { "${it.businessId}_${it.buyerName}_${it.expiresYear}" }) { offer ->
        SectionCard(
          containerColor = semantic.politicsGold.copy(alpha = 0.08f),
          borderColor = semantic.politicsGold.copy(alpha = 0.55f),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              StatusBadgePill(
                text = "ACQUISITION OFFER • EXPIRES ${offer.expiresYear}",
                accentColor = semantic.politicsGold,
              )
              Spacer(modifier = Modifier.height(6.dp))
              Text(text = offer.businessName, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Buyer: ${offer.buyerName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = currency.format(offer.offerAmount), label = "Offer")
          }
          Spacer(modifier = Modifier.height(10.dp))
          Button(
            onClick = { buyoutTarget = offer },
            enabled = player.isAlive && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = semantic.politicsGold),
          ) {
            Text("Accept Buyout (${currency.formatExact(offer.offerAmount)})")
          }
        }
      }
    }

    // Owned Businesses P&L Dashboard
    item {
      SectionHeader(
        title = "Your Companies & P&L",
        trailing = "${snapshot.businesses.size} active",
      )
    }

    if (snapshot.businesses.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text("No Active Companies", style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Tap Launch New Venture above to incorporate a startup across 9 global sectors, hire teams, expand branches, and scale toward acquisition.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(snapshot.businesses, key = { it.id }) { biz ->
        val applicableMinWage = remember(snapshot.minimumWagePolicies, snapshot.countryConfig, biz) {
          wagePolicyEngine.applicableMinimumWageForBusiness(snapshot, biz)
        }
        BusinessDashboardCard(
          biz = biz,
          currency = currency,
          applicableMinWage = applicableMinWage,
          playerAlive = player.isAlive,
          isBusy = isBusy,
          onHire = { count -> callbacks.onHireBusinessStaff(biz.id, count) },
          onLayoff = { count -> callbacks.onLayoffBusinessStaff(biz.id, count) },
          onOpenBranch = { callbacks.onOpenBusinessBranch(biz.id) },
          onAdjustWage = { wageTarget = biz },
          onIssueShares = { shareTarget = biz },
          onTakeLoan = { loanTarget = biz },
          onRepayDebt = { repayTarget = biz },
          onSellOrClose = { closeTarget = biz },
        )
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }

  // Launch Venture Dialog
  if (showLaunchDialog) {
    LaunchVentureDialog(
      currency = currency,
      maxCapital = player.cash,
      onConfirm = { name, sector, capital ->
        showLaunchDialog = false
        callbacks.onFoundBusiness(name, sector, capital)
      },
      onDismiss = { showLaunchDialog = false },
    )
  }

  // Issue Shares Dialog
  shareTarget?.let { biz ->
    IssueSharesDialog(
      biz = biz,
      currency = currency,
      onConfirm = { pct ->
        shareTarget = null
        callbacks.onIssueBusinessShares(biz.id, pct)
      },
      onDismiss = { shareTarget = null },
    )
  }

  // Business Loan Dialog
  loanTarget?.let { biz ->
    val maxBizLoan = maxOf(biz.valuation / 2L, (25_000L * currency.usdExchangeRate).toLong()).coerceAtLeast(10_000L)
    val minBizLoan = (1_000L * currency.usdExchangeRate).toLong().coerceAtMost(maxBizLoan).coerceAtLeast(500L)
    AmountSelectionDialog(
      title = "Business Loan for ${biz.name}",
      subtitle = "Valuation: ${currency.formatExact(biz.valuation)} • Current Debt: ${currency.formatExact(biz.debt)}",
      confirmLabel = "Borrow Funds",
      currency = currency,
      minAmount = minBizLoan,
      maxAmount = maxBizLoan,
      onConfirm = { amt ->
        loanTarget = null
        callbacks.onTakeBusinessLoan(biz.id, amt)
      },
      onDismiss = { loanTarget = null },
    )
  }

  // Repay Business Debt Dialog
  repayTarget?.let { biz ->
    val maxRepay = minOf(biz.debt, maxOf(biz.cashReserve, player.cash)).coerceAtLeast(1L)
    AmountSelectionDialog(
      title = "Repay Debt for ${biz.name}",
      subtitle = "Outstanding Debt: ${currency.formatExact(biz.debt)} • Company Cash: ${currency.formatExact(biz.cashReserve)}",
      confirmLabel = "Repay Debt",
      currency = currency,
      minAmount = 1L,
      maxAmount = maxRepay,
      onConfirm = { amt ->
        repayTarget = null
        callbacks.onRepayBusinessDebt(biz.id, amt)
      },
      onDismiss = { repayTarget = null },
    )
  }

  // Confirm Buyout
  buyoutTarget?.let { offer ->
    ConfirmActionDialog(
      title = "Accept Acquisition Offer?",
      message = "${offer.buyerName} is offering ${currency.formatExact(offer.offerAmount)} to acquire ${offer.businessName}. Your equity share will be paid out in cash.",
      confirmLabel = "Accept Buyout",
      onConfirm = {
        buyoutTarget = null
        callbacks.onAcceptBuyoutOffer(offer.businessId)
      },
      onDismiss = { buyoutTarget = null },
    )
  }

  // Set Employee Wage Dialog
  wageTarget?.let { biz ->
    val floorPolicy = remember(snapshot.minimumWagePolicies, snapshot.countryConfig, biz) {
      wagePolicyEngine.applicableMinimumWageForBusiness(snapshot, biz)
    }
    val minAnnualFloor = (floorPolicy?.minimumAnnualWage ?: (1_200.0 * currency.usdExchangeRate).toLong())
      .coerceAtLeast(1_000L)
    val maxAnnualWage = maxOf(minAnnualFloor * 6L, biz.wagePerEmployeeAnnual * 2L, minAnnualFloor + 50_000L)
    val startingWage = biz.wagePerEmployeeAnnual.takeIf { it >= minAnnualFloor }
      ?: minAnnualFloor
    val floorNote = if (floorPolicy != null) {
      "Statutory floor (${floorPolicy.label}): ${currency.formatExact(floorPolicy.minimumAnnualWage)}/yr (${currency.formatExact(floorPolicy.minimumMonthlyWage)}/mo)"
    } else {
      "Current annual wage per employee: ${currency.formatExact(biz.wagePerEmployeeAnnual)}/yr"
    }

    AmountSelectionDialog(
      title = "Set Employee Wage — ${biz.name}",
      subtitle = floorNote,
      confirmLabel = "Set Annual Wage",
      currency = currency,
      minAmount = minAnnualFloor,
      maxAmount = maxAnnualWage,
      initialAmount = startingWage.coerceIn(minAnnualFloor, maxAnnualWage),
      onConfirm = { newAnnualWage ->
        wageTarget = null
        callbacks.onSetBusinessWage(biz.id, newAnnualWage)
      },
      onDismiss = { wageTarget = null },
    )
  }

  // Confirm Sell / Close
  closeTarget?.let { biz ->
    ConfirmActionDialog(
      title = "Sell or Close ${biz.name}?",
      message = "Liquidate ${biz.name} (${biz.sector.label}) at current valuation ${currency.formatExact(biz.valuation)} minus corporate debt ${currency.formatExact(biz.debt)}?",
      confirmLabel = "Sell / Close",
      isDestructive = true,
      onConfirm = {
        closeTarget = null
        callbacks.onSellOrCloseBusiness(biz.id)
      },
      onDismiss = { closeTarget = null },
    )
  }
}

@Composable
private fun BusinessDashboardCard(
  biz: BusinessRecord,
  currency: CurrencyConfig,
  applicableMinWage: MinimumWagePolicy?,
  playerAlive: Boolean,
  isBusy: Boolean,
  onHire: (Int) -> Unit,
  onLayoff: (Int) -> Unit,
  onOpenBranch: () -> Unit,
  onAdjustWage: () -> Unit,
  onIssueShares: () -> Unit,
  onTakeLoan: () -> Unit,
  onRepayDebt: () -> Unit,
  onSellOrClose: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors
  val profitColor = if (biz.quarterlyProfit >= 0L) semantic.health else MaterialTheme.colorScheme.error

  SectionCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = biz.name, style = MaterialTheme.typography.titleLarge)
        Text(
          text = "${biz.sector.label} • Founded ${biz.foundedYear} • ${biz.countryId}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          StatusBadgePill(text = biz.status, accentColor = MaterialTheme.colorScheme.primary)
          StatusBadgePill(text = "${biz.ownershipPct}% Owned", accentColor = semantic.reputation)
          if (biz.isPubliclyOwned) {
            val stakePct = if (biz.publicOwnershipPct > 0.0) biz.publicOwnershipPct else 100.0
            val stakeLabel = if (stakePct % 1.0 == 0.0) "${stakePct.toInt()}%" else "${((stakePct * 10.0).toLong() / 10.0)}%"
            StatusBadgePill(text = "Public Stake: $stakeLabel", accentColor = semantic.politicsGold)
          }
          if (biz.subsidyReceivedTotal > 0L) {
            StatusBadgePill(
              text = "Subsidies Received (${currency.format(biz.subsidyReceivedTotal)})",
              accentColor = semantic.wealth,
            )
          }
        }
      }
      CurrencyPill(formattedAmount = currency.format(biz.valuation), label = "Val")
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Quarterly P&L Summary Strip
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
      Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("QUARTERLY P&L STATEMENT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column {
            Text("Revenue", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(currency.format(biz.quarterlyRevenue), style = MaterialTheme.typography.titleSmall)
          }
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Expenses", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(currency.format(biz.quarterlyExpenses), style = MaterialTheme.typography.titleSmall)
          }
          Column(horizontalAlignment = Alignment.End) {
            Text("Net Profit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(currency.format(biz.quarterlyProfit), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = profitColor)
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(10.dp))
    StatProgressBar(
      label = "Brand Reputation",
      value = biz.reputation,
      accentColor = semantic.reputation,
    )
    Spacer(modifier = Modifier.height(8.dp))
    ProfileKeyValueRow("Company Cash Reserve", currency.formatExact(biz.cashReserve))
    ProfileKeyValueRow("Corporate Debt", currency.formatExact(biz.debt))
    ProfileKeyValueRow("Workforce & Footprint", "${biz.employeesCount} employees • ${biz.branchesCount} branches")
    ProfileKeyValueRow(
      label = "Employee Wage",
      value = if (biz.wagePerEmployeeAnnual > 0L) "${currency.formatExact(biz.wagePerEmployeeAnnual)}/yr" else "Not Set",
      showDivider = applicableMinWage != null,
    )
    if (applicableMinWage != null) {
      val floorAnnual = applicableMinWage.minimumAnnualWage.coerceAtLeast(1L)
      val (comparisonText, comparisonColor) = when {
        biz.wagePerEmployeeAnnual < floorAnnual -> "Below Floor" to MaterialTheme.colorScheme.error
        biz.wagePerEmployeeAnnual > (floorAnnual * 1.05).toLong() -> {
          val pctAbove = (((biz.wagePerEmployeeAnnual - floorAnnual) * 100L) / floorAnnual).coerceAtLeast(1L)
          "Above Floor (+$pctAbove%)" to semantic.health
        }
        else -> "Meets Floor" to MaterialTheme.colorScheme.primary
      }
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Statutory Floor (${applicableMinWage.label}): ${currency.formatExact(floorAnnual)}/yr",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
        StatusBadgePill(text = comparisonText, accentColor = comparisonColor)
      }
    }

    if (playerAlive) {
      Spacer(modifier = Modifier.height(10.dp))
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
      Spacer(modifier = Modifier.height(10.dp))
      Text("OPERATIONS & EXPANSION", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(modifier = Modifier.height(6.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(onClick = { onHire(1) }, enabled = !isBusy, shape = RoundedCornerShape(10.dp)) {
          Text("Hire +1")
        }
        OutlinedButton(onClick = { onHire(5) }, enabled = !isBusy, shape = RoundedCornerShape(10.dp)) {
          Text("Hire +5")
        }
        OutlinedButton(
          onClick = { onLayoff(1) },
          enabled = !isBusy && biz.employeesCount > 0,
          shape = RoundedCornerShape(10.dp),
        ) {
          Text("Layoff -1")
        }
        Button(onClick = onOpenBranch, enabled = !isBusy, shape = RoundedCornerShape(10.dp)) {
          Text("Open Branch")
        }
        if (!biz.isPubliclyOwned && biz.status == "ACTIVE") {
          OutlinedButton(onClick = onAdjustWage, enabled = !isBusy, shape = RoundedCornerShape(10.dp)) {
            Text("Adjust Wage")
          }
        }
      }

      Spacer(modifier = Modifier.height(8.dp))
      Text("CAPITAL & EXIT", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(modifier = Modifier.height(6.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = onIssueShares,
          enabled = !isBusy && biz.ownershipPct > 20.0,
          shape = RoundedCornerShape(10.dp),
        ) {
          Text("Issue Shares")
        }
        OutlinedButton(onClick = onTakeLoan, enabled = !isBusy, shape = RoundedCornerShape(10.dp)) {
          Text("Biz Loan")
        }
        OutlinedButton(
          onClick = onRepayDebt,
          enabled = !isBusy && biz.debt > 0L,
          shape = RoundedCornerShape(10.dp),
        ) {
          Text("Repay Debt")
        }
        Button(
          onClick = onSellOrClose,
          enabled = !isBusy,
          shape = RoundedCornerShape(10.dp),
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
          Text("Sell / Close")
        }
      }
    }
  }
}

@Composable
private fun LaunchVentureDialog(
  currency: CurrencyConfig,
  maxCapital: Long,
  onConfirm: (String, BusinessSector, Long) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf("Apex Ventures") }
  var selectedSector by remember { mutableStateOf(BusinessSector.TECHNOLOGY) }
  val minCap = (2_000L * currency.usdExchangeRate).toLong().coerceAtMost(maxCapital.coerceAtLeast(1L)).coerceAtLeast(1L)
  val safeMax = maxCapital.coerceAtLeast(minCap)
  var capital by remember(minCap, safeMax) {
    mutableLongStateOf(((minCap + safeMax) / 4L).coerceIn(minCap, safeMax))
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Launch New Venture", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.length <= 42) name = it },
          label = { Text("Company Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Text("Select Industry Sector (9 Sectors)", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          BusinessSector.entries.forEach { sector ->
            FilterChip(
              selected = selectedSector == sector,
              onClick = { selectedSector = sector },
              label = { Text(sector.label) },
            )
          }
        }

        Text(
          text = "Initial Capital: ${currency.formatExact(capital)}",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        if (safeMax > minCap) {
          Slider(
            value = capital.toFloat(),
            onValueChange = { capital = it.toLong().coerceIn(minCap, safeMax) },
            valueRange = minCap.toFloat()..safeMax.toFloat(),
          )
        }
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(0.10, 0.25, 0.50).forEach { pct ->
            val preset = (safeMax * pct).toLong().coerceIn(minCap, safeMax)
            FilterChip(
              selected = capital == preset,
              onClick = { capital = preset },
              label = { Text("${(pct * 100).toInt()}% (${currency.format(preset)})") },
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.trim().ifEmpty { "Apex Ventures" }, selectedSector, capital) },
        enabled = name.isNotBlank() && capital > 0L,
      ) {
        Text("Incorporate")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}

@Composable
private fun IssueSharesDialog(
  biz: BusinessRecord,
  currency: CurrencyConfig,
  onConfirm: (Double) -> Unit,
  onDismiss: () -> Unit,
) {
  var dilutionPct by remember { mutableDoubleStateOf(10.0) }
  val estRaise = ((biz.valuation * dilutionPct) / 100.0).toLong()

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Issue Equity Shares — ${biz.name}", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Current ownership: ${biz.ownershipPct}% • Valuation: ${currency.formatExact(biz.valuation)}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Select Equity Dilution", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(5.0, 10.0, 15.0, 25.0).forEach { pct ->
            FilterChip(
              selected = dilutionPct == pct,
              onClick = { dilutionPct = pct },
              label = { Text("${pct.toInt()}%") },
            )
          }
        }
        Text(
          text = "Estimated Capital Raised: ~${currency.formatExact(estRaise)}",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    },
    confirmButton = {
      Button(onClick = { onConfirm(dilutionPct) }) {
        Text("Issue ${dilutionPct.toInt()}% Shares")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}
