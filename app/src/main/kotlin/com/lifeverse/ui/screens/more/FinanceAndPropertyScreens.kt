package com.lifeverse.ui.screens.more

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.LocalizedPropertyListing
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.FinancialAccount
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.InvestmentOption
import com.lifeverse.core.model.LoanRecord
import com.lifeverse.core.model.PropertyInteriorStyle
import com.lifeverse.core.model.PropertyRecord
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
fun FinanceSubScreen(
  snapshot: GameSnapshot,
  investmentOptions: List<InvestmentOption>,
  isBusy: Boolean,
  callbacks: FinancePropertyCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val semantic = MaterialTheme.lifeverseColors
  val annualNet = (player.monthlyIncome - player.monthlyExpenses) * 12L

  var depositTarget by remember { mutableStateOf<InvestmentOption?>(null) }
  var withdrawTarget by remember { mutableStateOf<FinancialAccount?>(null) }
  var repayTarget by remember { mutableStateOf<LoanRecord?>(null) }
  var showLoanDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Net Worth & Cashflow Summary
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column {
            Text(
              text = "NET WORTH",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = currency.formatExact(player.netWorth()),
              style = MaterialTheme.typography.headlineMedium,
            )
          }
          CurrencyPill(formattedAmount = currency.format(player.cash), label = "Cash")
        }
        Spacer(modifier = Modifier.height(12.dp))
        ProfileKeyValueRow("Liquid Cash", currency.formatExact(player.cash))
        ProfileKeyValueRow("Bank & Investment Balances", currency.formatExact(player.savings))
        ProfileKeyValueRow("Retirement Savings", currency.formatExact(player.retirementSavings))
        ProfileKeyValueRow("Total Debt", currency.formatExact(player.debt))
        ProfileKeyValueRow("Monthly Income", currency.formatExact(player.monthlyIncome))
        ProfileKeyValueRow("Monthly Expenses", currency.formatExact(player.monthlyExpenses))
        ProfileKeyValueRow("Annual Net Cashflow", currency.formatExact(annualNet), showDivider = false)
      }
    }

    // Active Accounts
    item {
      SectionHeader(
        title = "Your Accounts & Portfolios",
        trailing = "${snapshot.accounts.size} active",
      )
    }
    if (snapshot.accounts.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No specialized savings or investment accounts opened yet. Choose a banking or market product below to grow idle cash.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(snapshot.accounts, key = { it.id }) { account ->
        val matchingOption = investmentOptions.firstOrNull {
          it.accountType.equals(account.accountType, ignoreCase = true) ||
            it.institutionName.equals(account.institutionName, ignoreCase = true)
        }
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = account.institutionName, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${account.accountType} • Opened ${account.openedYear}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = currency.format(account.balance))
          }
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Annual Return Rate", "${account.interestRatePct}%")
          ProfileKeyValueRow(
            "Monthly Contribution",
            currency.formatExact(account.monthlyContribution),
            showDivider = false,
          )
          if (player.isAlive) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (matchingOption != null) {
                Button(
                  onClick = { depositTarget = matchingOption },
                  enabled = !isBusy && player.cash > 0L,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Deposit")
                }
              }
              OutlinedButton(
                onClick = { withdrawTarget = account },
                enabled = !isBusy && account.balance > 0L,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Withdraw")
              }
            }
          }
        }
      }
    }

    // Bank & Investment Catalog
    if (investmentOptions.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Banks & Investment Products",
          trailing = "${investmentOptions.size} products",
        )
      }
      items(investmentOptions, key = { it.id }) { option ->
        val approxMinLocal = ((option.minDepositUsd.coerceAtLeast(10L)) * currency.usdExchangeRate).toLong()
        val canAfford = player.cash >= approxMinLocal && player.cash > 0L
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = option.name, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${option.institutionName} • ${option.accountType}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(
              text = "${option.expectedReturnPct}% APY",
              accentColor = semantic.health,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = option.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Min ~${currency.format(approxMinLocal)} • Volatility ${option.volatilityPct}%",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
            Button(
              onClick = { depositTarget = option },
              enabled = player.isAlive && !isBusy && canAfford,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Open / Deposit")
            }
          }
        }
      }
    }

    // Loans & Credit Section
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        SectionHeader(
          title = "Loans & Credit",
          modifier = Modifier.weight(1f),
        )
        if (player.isAlive) {
          OutlinedButton(
            onClick = { showLoanDialog = true },
            enabled = !isBusy,
            shape = RoundedCornerShape(10.dp),
          ) {
            Text("+ Take Loan")
          }
        }
      }
    }

    if (snapshot.loans.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "Debt-free personal credit sheet. You can apply for personal, education, or liquidity loans anytime.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(snapshot.loans, key = { it.id }) { loan ->
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = loan.loanType, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Originated ${loan.originatedYear} • ${loan.annualInterestRatePct}% APR • ${loan.remainingMonths}m left",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(
              text = currency.format(loan.remainingBalance),
              accentColor = semantic.stress,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Original Principal", currency.formatExact(loan.principal))
          ProfileKeyValueRow("Monthly Installment", currency.formatExact(loan.monthlyPayment), showDivider = false)
          if (player.isAlive && loan.remainingBalance > 0L) {
            Spacer(modifier = Modifier.height(8.dp))
            Button(
              onClick = { repayTarget = loan },
              enabled = !isBusy && player.cash > 0L,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Repay Loan")
            }
          }
        }
      }
    }

    // Tax Brackets Card
    item {
      SectionCard {
        SectionHeader(
          title = "${snapshot.countryConfig.name} Tax Brackets",
          trailing = "Corp Tax ${snapshot.countryConfig.corporateTaxRatePct}%",
        )
        Spacer(modifier = Modifier.height(10.dp))
        snapshot.countryConfig.taxBrackets.forEachIndexed { idx, bracket ->
          if (idx > 0) {
            HorizontalDivider(
              modifier = Modifier.padding(vertical = 6.dp),
              color = MaterialTheme.colorScheme.outlineVariant,
            )
          }
          val maxIncome = bracket.maxAnnualIncome
          val range = if (maxIncome == null) {
            "${currency.format(bracket.minAnnualIncome)}+"
          } else {
            "${currency.format(bracket.minAnnualIncome)} – ${currency.format(maxIncome)}"
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(text = range, style = MaterialTheme.typography.bodyMedium)
            Text(
              text = "${bracket.ratePct}%",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }

  // Modals
  depositTarget?.let { option ->
    val minLocal = ((option.minDepositUsd.coerceAtLeast(10L)) * currency.usdExchangeRate).toLong()
      .coerceAtMost(player.cash.coerceAtLeast(1L))
    AmountSelectionDialog(
      title = "Deposit to ${option.name}",
      subtitle = "${option.institutionName} • Expected return ${option.expectedReturnPct}% APY",
      confirmLabel = "Deposit",
      currency = currency,
      minAmount = minLocal.coerceAtLeast(1L),
      maxAmount = player.cash.coerceAtLeast(minLocal.coerceAtLeast(1L)),
      onConfirm = { amt ->
        depositTarget = null
        callbacks.onOpenOrDepositAccount(option.id, amt)
      },
      onDismiss = { depositTarget = null },
    )
  }

  withdrawTarget?.let { account ->
    AmountSelectionDialog(
      title = "Withdraw from ${account.institutionName}",
      subtitle = "${account.accountType} • Available: ${currency.formatExact(account.balance)}",
      confirmLabel = "Withdraw",
      currency = currency,
      minAmount = 1L,
      maxAmount = account.balance.coerceAtLeast(1L),
      onConfirm = { amt ->
        withdrawTarget = null
        callbacks.onWithdrawFromAccount(account.id, amt)
      },
      onDismiss = { withdrawTarget = null },
    )
  }

  repayTarget?.let { loan ->
    val maxPayable = minOf(loan.remainingBalance, player.cash).coerceAtLeast(1L)
    AmountSelectionDialog(
      title = "Repay ${loan.loanType}",
      subtitle = "Remaining balance: ${currency.formatExact(loan.remainingBalance)}",
      confirmLabel = "Pay Now",
      currency = currency,
      minAmount = 1L,
      maxAmount = maxPayable,
      initialAmount = minOf(loan.monthlyPayment.coerceAtLeast(1L), maxPayable),
      onConfirm = { amt ->
        repayTarget = null
        callbacks.onRepayLoan(loan.id, amt)
      },
      onDismiss = { repayTarget = null },
    )
  }

  if (showLoanDialog) {
    TakePersonalLoanDialog(
      currency = currency,
      maxEligibleLoan = (maxOf(player.monthlyIncome * 24L, (15_000L * currency.usdExchangeRate).toLong()))
        .coerceAtLeast(10_000L),
      onConfirm = { loanType, amount, termMonths ->
        showLoanDialog = false
        callbacks.onTakePersonalLoan(loanType, amount, termMonths)
      },
      onDismiss = { showLoanDialog = false },
    )
  }
}

@Composable
private fun TakePersonalLoanDialog(
  currency: CurrencyConfig,
  maxEligibleLoan: Long,
  onConfirm: (String, Long, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val loanTypes = listOf("Personal Loan", "Education Loan", "Emergency Credit", "Investment Bridge")
  val terms = listOf(12, 24, 36, 60)
  var selectedType by remember { mutableStateOf(loanTypes.first()) }
  var selectedTerm by remember { mutableIntStateOf(36) }
  val minLoan = (1_000L * currency.usdExchangeRate).toLong().coerceAtLeast(500L)
  val safeMax = maxEligibleLoan.coerceAtLeast(minLoan * 2L)
  var amountText by remember { mutableStateOf(((minLoan + safeMax) / 3L).toString()) }
  val amount = amountText.toLongOrNull()?.coerceIn(minLoan, safeMax) ?: minLoan

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Apply for Personal Loan", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Loan Purpose", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          loanTypes.forEach { kind ->
            FilterChip(
              selected = selectedType == kind,
              onClick = { selectedType = kind },
              label = { Text(kind) },
            )
          }
        }

        Text("Repayment Term", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          terms.forEach { months ->
            FilterChip(
              selected = selectedTerm == months,
              onClick = { selectedTerm = months },
              label = { Text("${months}m") },
            )
          }
        }

        Text(
          text = "Principal: ${currency.formatExact(amount)}",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        Slider(
          value = amount.toFloat(),
          onValueChange = { amountText = it.toLong().coerceIn(minLoan, safeMax).toString() },
          valueRange = minLoan.toFloat()..safeMax.toFloat(),
        )
        OutlinedTextField(
          value = amountText,
          onValueChange = { next -> if (next.all { it.isDigit() } && next.length <= 12) amountText = next },
          label = { Text("Loan Amount (${currency.code})") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(onClick = { onConfirm(selectedType, amount, selectedTerm) }) {
        Text("Borrow ${currency.format(amount)}")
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
fun PropertiesSubScreen(
  snapshot: GameSnapshot,
  propertyListings: List<LocalizedPropertyListing>,
  isBusy: Boolean,
  callbacks: FinancePropertyCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val city = remember(snapshot) { snapshot.countryConfig.findCity(player.cityId) }
  val totalEquity = remember(snapshot.properties) {
    snapshot.properties.sumOf { (it.currentValue - it.mortgageRemaining).coerceAtLeast(0L) }
  }
  val totalRent = remember(snapshot.properties) {
    snapshot.properties.sumOf { it.monthlyRentIncome }
  }
  var sellTarget by remember { mutableStateOf<PropertyRecord?>(null) }
  var customizeTarget by remember { mutableStateOf<PropertyRecord?>(null) }
  val exchange = currency.usdExchangeRate.coerceAtLeast(0.5)

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Market Climate & Portfolio Summary
    item {
      SectionCard {
        SectionHeader(
          title = "${city.name} Real Estate Portfolio",
          trailing = "${snapshot.properties.size} owned",
        )
        Spacer(modifier = Modifier.height(8.dp))
        ProfileKeyValueRow("Total Property Equity", currency.formatExact(totalEquity))
        ProfileKeyValueRow("Monthly Rental Income", currency.formatExact(totalRent))
        ProfileKeyValueRow("City Cost of Living Index", "${city.costOfLivingIndex}x")
        ProfileKeyValueRow("City Crime Index", "${city.crimeIndex}", showDivider = false)
      }
    }

    // Owned Properties
    if (snapshot.properties.isNotEmpty()) {
      item {
        SectionHeader(title = "Your Properties", trailing = "${snapshot.properties.size} deeds")
      }
      items(snapshot.properties, key = { it.id }) { prop ->
        val isRented = prop.monthlyRentIncome > 0L
        val equity = (prop.currentValue - prop.mortgageRemaining).coerceAtLeast(0L)
        val semantic = MaterialTheme.lifeverseColors

        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = prop.title, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${prop.propertyType} • Purchased ${prop.purchasedYear}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(4.dp))
              StatusBadgePill(
                text = if (isRented) "Rented (+${currency.format(prop.monthlyRentIncome)}/mo)" else "Owner-Occupied / Vacant",
                accentColor = if (isRented) semantic.health else MaterialTheme.colorScheme.primary,
              )
              Spacer(modifier = Modifier.height(4.dp))
              StatusBadgePill(
                text = prop.interiorStyle.label,
                accentColor = semantic.reputation,
              )
            }
            CurrencyPill(formattedAmount = currency.format(prop.currentValue))
          }

          Spacer(modifier = Modifier.height(10.dp))
          StatProgressBar(
            label = "Property Condition",
            value = prop.conditionPct,
            accentColor = if (prop.conditionPct >= 70) semantic.health else semantic.happiness,
          )
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Net Equity", currency.formatExact(equity))
          ProfileKeyValueRow("Mortgage Remaining", currency.formatExact(prop.mortgageRemaining))
          ProfileKeyValueRow("Monthly Mortgage Payment", currency.formatExact(prop.monthlyPayment), showDivider = false)

          if (player.isAlive) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { callbacks.onTogglePropertyRental(prop.id) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
              ) {
                Text(if (isRented) "Vacate" else "Rent Out", maxLines = 1)
              }
              OutlinedButton(
                onClick = { callbacks.onRenovateProperty(prop.id) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
              ) {
                Text("Renovate", maxLines = 1)
              }
              OutlinedButton(
                onClick = { customizeTarget = prop },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
              ) {
                Text("Interior", maxLines = 1)
              }
              Button(
                onClick = { sellTarget = prop },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
              ) {
                Text("Sell", maxLines = 1)
              }
            }
          }
        }
      }
    }

    // Real Estate Market Listings
    item {
      SectionHeader(
        title = "Property Market (${city.name})",
        trailing = "${propertyListings.size} listings",
      )
    }

    if (propertyListings.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No market listings available right now.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(propertyListings, key = { it.listing.templateId }) { item ->
        val listing = item.listing
        val canBuyCash = player.isAlive && !isBusy && player.cash >= item.localPrice
        val canMortgage = player.isAlive && !isBusy && player.cash >= item.minDownPaymentLocal

        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = listing.title, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${listing.propertyType} • +${listing.appreciationPct}%/yr appreciation",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = currency.format(item.localPrice))
          }

          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Est. Monthly Rent", "${currency.formatExact(item.localMonthlyRent)}/mo")
          ProfileKeyValueRow(
            "Min Down Payment (${listing.minDownPaymentPct}%)",
            currency.formatExact(item.minDownPaymentLocal),
            showDivider = false,
          )

          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { callbacks.onBuyProperty(listing.templateId, false) },
              enabled = canBuyCash,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Buy Cash")
            }
            Button(
              onClick = { callbacks.onBuyProperty(listing.templateId, true) },
              enabled = canMortgage,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("20% Mortgage")
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }

  sellTarget?.let { prop ->
    val estProceeds = (prop.currentValue - prop.mortgageRemaining).coerceAtLeast(0L)
    ConfirmActionDialog(
      title = "Sell ${prop.title}?",
      message = "Market value: ${currency.formatExact(prop.currentValue)}. After settling ${currency.formatExact(prop.mortgageRemaining)} mortgage, estimated net proceeds: ${currency.formatExact(estProceeds)}.",
      confirmLabel = "Sell Property",
      isDestructive = true,
      onConfirm = {
        sellTarget = null
        callbacks.onSellProperty(prop.id)
      },
      onDismiss = { sellTarget = null },
    )
  }

  customizeTarget?.let { prop ->
    AlertDialog(
      onDismissRequest = { customizeTarget = null },
      title = { Text("Customize Interior: ${prop.title}", style = MaterialTheme.typography.titleLarge) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Current style: ${prop.interiorStyle.label}. Upgrade interiors to raise property value and rental income.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          PropertyInteriorStyle.entries.forEach { style ->
            val cost = (style.upgradeUsdCost * exchange).toLong()
            val selected = prop.interiorStyle == style
            OutlinedButton(
              onClick = {
                customizeTarget = null
                callbacks.onCustomizePropertyInterior(prop.id, style)
              },
              enabled = !isBusy && !selected && player.cash >= cost,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(style.label)
                Text(if (selected) "Active" else if (cost == 0L) "Base" else currency.format(cost))
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { customizeTarget = null }) {
          Text("Close")
        }
      },
    )
  }
}
