package com.lifeverse.ui.screens.politics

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.BusinessRecord
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PublicEnterprise
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.SubsidyCategory
import com.lifeverse.ui.components.AmountSelectionDialog
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ── Tab 5: State-Owned Enterprises (SOEs) ───────────────────────────────────

/**
 * Displays all State-Owned Enterprises across 17 sectors, ownership breakdown,
 * director competence, financials, workforce, infrastructure capex, and annual SOE results.
 */
@Composable
fun EnterprisesTab(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val country = snapshot.countryConfig
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors

  val enterprises = remember(snapshot.publicEnterprises, country.id) {
    snapshot.publicEnterprises.filter { it.countryId == country.id }
  }
  val activeEnterprises = remember(enterprises) {
    enterprises.filter { it.status != "CLOSED" && it.status != "PRIVATIZED" }
  }
  val enterpriseNameById = remember(enterprises) {
    enterprises.associate { it.id to it.name }
  }
  val recentFinancials = remember(snapshot.enterpriseFinancials, enterprises) {
    val ids = enterprises.mapTo(mutableSetOf()) { it.id }
    snapshot.enterpriseFinancials
      .filter { it.enterpriseId in ids }
      .sortedWith(compareByDescending<com.lifeverse.core.model.EnterpriseFinancialRecord> { it.fiscalYear }.thenByDescending { it.id })
      .take(15)
  }

  var showEstablishDialog by remember { mutableStateOf(false) }
  var directorTarget by remember { mutableStateOf<PublicEnterprise?>(null) }
  var recruitTarget by remember { mutableStateOf<PublicEnterprise?>(null) }
  var infraTarget by remember { mutableStateOf<PublicEnterprise?>(null) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // SOE Portfolio Summary + Establish SOE CTA
    item {
      val totalWorkforce = activeEnterprises.sumOf { it.workforceCount }
      val totalAssets = activeEnterprises.sumOf { it.assets }
      val totalProfit = activeEnterprises.sumOf { it.annualProfitOrLoss }
      val profitColor = if (totalProfit >= 0L) semantic.health else MaterialTheme.colorScheme.error

      SectionCard {
        SectionHeader(
          title = "Public Enterprises (SOEs)",
          trailing = "${activeEnterprises.size} operational",
        )
        Spacer(modifier = Modifier.height(10.dp))
        ProfileKeyValueRow("Total SOE Assets", currency.format(totalAssets))
        ProfileKeyValueRow("Combined Workforce", "$totalWorkforce employees")
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Combined Annual Profit / Loss",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = currency.format(totalProfit),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = profitColor,
          )
        }
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(10.dp))
          Button(
            onClick = { showEstablishDialog = true },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Text("Establish SOE")
          }
        }
      }
    }

    if (enterprises.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No State-Owned Enterprises chartered in ${country.name} yet. Establish a strategic public enterprise across 17 sectors above.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(enterprises, key = { "soe_${it.id}" }) { soe ->
        val isOperational = soe.status != "CLOSED" && soe.status != "PRIVATIZED"
        val profitColor = if (soe.annualProfitOrLoss >= 0L) semantic.health else MaterialTheme.colorScheme.error

        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = soe.name, style = MaterialTheme.typography.titleLarge)
              Spacer(modifier = Modifier.height(4.dp))
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                StatusBadgePill(text = soe.sector.label, accentColor = MaterialTheme.colorScheme.primary)
                StatusBadgePill(text = soe.status, accentColor = statusAccentColor(soe.status))
                StatusBadgePill(
                  text = "Gov ${formatCleanPct(soe.governmentOwnershipPct)} / Priv ${formatCleanPct(soe.privateOwnershipPct)}",
                  accentColor = semantic.politicsGold,
                )
              }
            }
            CurrencyPill(formattedAmount = currency.format(soe.assets), label = "Assets")
          }

          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = "${soe.ownershipStructure.label} • Est. ${soe.foundedYear} • Mandate: ${soe.strategicMandate}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Spacer(modifier = Modifier.height(10.dp))
          StatProgressBar(
            label = "Director: ${soe.appointedDirectorName} (Competence)",
            value = soe.directorCompetence,
            accentColor = semantic.reputation,
          )

          Spacer(modifier = Modifier.height(10.dp))
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column {
                Text("Revenue", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(currency.format(soe.annualRevenue), style = MaterialTheme.typography.titleSmall)
              }
              Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Costs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(currency.format(soe.annualCosts), style = MaterialTheme.typography.titleSmall)
              }
              Column(horizontalAlignment = Alignment.End) {
                Text("Profit / Loss", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = currency.format(soe.annualProfitOrLoss),
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = profitColor,
                )
              }
            }
          }

          Spacer(modifier = Modifier.height(10.dp))
          ProfileKeyValueRow("Cash Reserve / Debt", "${currency.format(soe.cashReserve)} / ${currency.format(soe.debt)}")
          ProfileKeyValueRow("Workforce & Avg Wage", "${soe.workforceCount} staff @ ${currency.formatExact(soe.wagePerEmployeeAnnual)}/yr")
          ProfileKeyValueRow("Output & Productivity", "Output ${formatOneDecimal(soe.productionOutputIndex)} • Prod ${formatOneDecimal(soe.productivityIndex)}")
          ProfileKeyValueRow(
            "Market Share & Service Score",
            "${formatOneDecimal(soe.marketSharePct)}% • Service ${soe.publicServiceObligationScore}/100",
            showDivider = false,
          )

          if (player.isAlive && isOperational) {
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = { directorTarget = soe },
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Appoint Director")
              }
              OutlinedButton(
                onClick = { recruitTarget = soe },
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Recruit Workforce")
              }
              Button(
                onClick = { infraTarget = soe },
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Invest Infrastructure")
              }
            }
          }
        }
      }
    }

    // Recent SOE Financial Statements
    if (recentFinancials.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Recent SOE Financial Statements",
          trailing = "${recentFinancials.size} records",
        )
      }
      items(recentFinancials, key = { "soefin_${it.id}" }) { fin ->
        val entName = enterpriseNameById[fin.enterpriseId] ?: "SOE #${fin.enterpriseId}"
        val plColor = if (fin.profitOrLoss >= 0L) semantic.health else MaterialTheme.colorScheme.error
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "$entName (FY ${fin.fiscalYear})", style = MaterialTheme.typography.titleSmall)
              Text(
                text = "Rev ${currency.format(fin.revenue)} • Payroll ${currency.format(fin.payrollCost)} • OpEx ${currency.format(fin.operatingCost)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Text(
              text = currency.format(fin.profitOrLoss),
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = plColor,
            )
          }
          if (fin.dividendPaidToTreasury > 0L || fin.treasuryBailoutReceived > 0L) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = buildString {
                if (fin.dividendPaidToTreasury > 0L) append("Dividend to Treasury: ${currency.format(fin.dividendPaidToTreasury)}")
                if (fin.dividendPaidToTreasury > 0L && fin.treasuryBailoutReceived > 0L) append(" • ")
                if (fin.treasuryBailoutReceived > 0L) append("Treasury Bailout: ${currency.format(fin.treasuryBailoutReceived)}")
              },
              style = MaterialTheme.typography.labelSmall,
              color = if (fin.treasuryBailoutReceived > 0L) semantic.politicsCrimson else semantic.wealth,
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  // Establish SOE Dialog
  if (showEstablishDialog) {
    EstablishEnterpriseDialog(
      country = country,
      onConfirm = { name, sector, structure, cap, mandate ->
        showEstablishDialog = false
        callbacks.onEstablishEnterprise(name, sector, structure, cap, mandate)
      },
      onDismiss = { showEstablishDialog = false },
    )
  }

  // Appoint Director Dialog
  directorTarget?.let { soe ->
    AppointDirectorDialog(
      enterprise = soe,
      onConfirm = { name, comp ->
        directorTarget = null
        callbacks.onAppointEnterpriseDirector(soe.id, name, comp)
      },
      onDismiss = { directorTarget = null },
    )
  }

  // Recruit Workforce Dialog
  recruitTarget?.let { soe ->
    val applicableFloor = snapshot.minimumWagePolicies
      .filter { it.countryId == country.id }
      .firstOrNull { it.regionId == null && it.sector == null }
      ?.minimumAnnualWage
      ?: localizedUsd(18_000L, country)
    RecruitWorkforceDialog(
      country = country,
      enterprise = soe,
      minWageFloor = applicableFloor,
      onConfirm = { count, wage ->
        recruitTarget = null
        callbacks.onRecruitEnterpriseWorkforce(soe.id, count, wage)
      },
      onDismiss = { recruitTarget = null },
    )
  }

  // Invest Infrastructure Dialog
  infraTarget?.let { soe ->
    val minCapex = localizedUsd(2_500_000L, country)
    val maxCapex = maxOf(minCapex * 40L, soe.assets.coerceAtLeast(minCapex * 10L))
    AmountSelectionDialog(
      title = "Invest in ${soe.name}",
      subtitle = "Allocates modernization capex from SOE Support / Public Investments to lift assets, output & productivity.",
      confirmLabel = "Invest Capex",
      currency = currency,
      minAmount = minCapex,
      maxAmount = maxCapex,
      initialAmount = minOf(maxCapex, minCapex * 4L),
      onConfirm = { amt ->
        infraTarget = null
        callbacks.onInvestEnterpriseInfra(soe.id, amt)
      },
      onDismiss = { infraTarget = null },
    )
  }
}

@Composable
private fun EstablishEnterpriseDialog(
  country: CountryConfig,
  onConfirm: (String, PublicEnterpriseSector, PublicOwnershipStructure, Long, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val minCap = localizedUsd(5_000_000L, country)
  val maxCap = localizedUsd(250_000_000L, country)

  var name by remember { mutableStateOf("${country.name} Strategic Power & Grid") }
  var selectedSector by remember { mutableStateOf(PublicEnterpriseSector.ENERGY) }
  var selectedStructure by remember { mutableStateOf(PublicOwnershipStructure.FULL_STATE) }
  var capital by remember { mutableLongStateOf((minCap * 5L).coerceIn(minCap, maxCap)) }
  var mandate by remember { mutableStateOf("Expand reliable domestic industrial capacity and universal public access.") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Charter State-Owned Enterprise", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.length <= 56) name = it },
          label = { Text("Enterprise Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Text("Sector (17 Public Sectors)", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PublicEnterpriseSector.entries.forEach { sector ->
            FilterChip(
              selected = selectedSector == sector,
              onClick = { selectedSector = sector },
              label = { Text(sector.label) },
            )
          }
        }

        Text("Ownership Structure", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PublicOwnershipStructure.entries.forEach { structure ->
            FilterChip(
              selected = selectedStructure == structure,
              onClick = { selectedStructure = structure },
              label = { Text("${structure.label} (${structure.defaultGovPct.toInt()}%)") },
            )
          }
        }

        Text(
          text = "Initial Capital: ${currency.format(capital)}",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
        )
        Slider(
          value = capital.toFloat(),
          onValueChange = { capital = it.toLong().coerceIn(minCap, maxCap) },
          valueRange = minCap.toFloat()..maxCap.toFloat(),
        )

        OutlinedTextField(
          value = mandate,
          onValueChange = { if (it.length <= 140) mandate = it },
          label = { Text("Strategic Mandate") },
          minLines = 2,
          maxLines = 3,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.trim(), selectedSector, selectedStructure, capital, mandate.trim()) },
        enabled = name.isNotBlank() && capital > 0L,
      ) {
        Text("Establish SOE")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun AppointDirectorDialog(
  enterprise: PublicEnterprise,
  onConfirm: (String, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var directorName by remember(enterprise) { mutableStateOf(enterprise.appointedDirectorName) }
  var competence by remember(enterprise) { mutableIntStateOf(enterprise.directorCompetence.coerceIn(30, 95)) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Appoint Managing Director", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Executive leadership directly impacts ${enterprise.name} productivity and annual operating margins.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = directorName,
          onValueChange = { if (it.length <= 48) directorName = it },
          label = { Text("Director Full Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Executive Competence Rating: $competence/100", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = competence.toFloat(),
          onValueChange = { competence = it.roundToInt().coerceIn(20, 98) },
          valueRange = 20f..98f,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(directorName.trim(), competence) },
        enabled = directorName.isNotBlank(),
      ) {
        Text("Confirm Appointment")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun RecruitWorkforceDialog(
  country: CountryConfig,
  enterprise: PublicEnterprise,
  minWageFloor: Long,
  onConfirm: (Int, Long) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val safeFloor = minWageFloor.coerceAtLeast(1_000L)
  val maxWage = maxOf(safeFloor * 4L, enterprise.wagePerEmployeeAnnual * 2L)
  var headcount by remember { mutableIntStateOf(150) }
  var wageText by remember(enterprise, safeFloor) {
    mutableStateOf(maxOf(enterprise.wagePerEmployeeAnnual, safeFloor).toString())
  }
  val annualWage = wageText.toLongOrNull()?.coerceAtLeast(1L) ?: safeFloor

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Recruit SOE Workforce", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Statutory minimum wage floor: ${currency.formatExact(safeFloor)}/yr. Current SOE avg: ${currency.formatExact(enterprise.wagePerEmployeeAnnual)}/yr.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("New Hires: +$headcount employees", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = headcount.toFloat(),
          onValueChange = { headcount = it.roundToInt().coerceIn(10, 2_000) },
          valueRange = 10f..2000f,
        )
        Text(
          text = "Annual Wage / Hire: ${currency.formatExact(annualWage)}/yr",
          style = MaterialTheme.typography.labelLarge,
          color = if (annualWage >= safeFloor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Slider(
          value = annualWage.coerceIn(safeFloor, maxWage).toFloat(),
          onValueChange = { wageText = it.toLong().coerceIn(safeFloor, maxWage).toString() },
          valueRange = safeFloor.toFloat()..maxWage.toFloat(),
        )
        OutlinedTextField(
          value = wageText,
          onValueChange = { next ->
            if (next.all { it.isDigit() } && next.length <= 12) wageText = next
          },
          label = { Text("Annual Wage (${currency.code})") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(headcount, annualWage) },
        enabled = headcount > 0 && annualWage > 0L,
      ) {
        Text("Hire $headcount Staff")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

// ── Tab 6: Policy, Industrial Development, Subsidies, Transitions & History ─

/**
 * Displays industrial development programs & zones, subsidies/grants/PPPs,
 * SOE privatization/restructuring & private business nationalization with impact previews
 * and permanent audit logs, plus macroeconomic indicators and policy history.
 */
@Composable
fun PolicyAndTransitionsTab(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val country = snapshot.countryConfig
  val currency = country.currency
  val currentYear = snapshot.world.currentDate.year
  val semantic = MaterialTheme.lifeverseColors
  val rule = remember(snapshot.governanceRules, country.id) { governanceRuleFor(snapshot) }

  val programs = remember(snapshot.industrialPrograms, country.id) {
    snapshot.industrialPrograms.filter { it.countryId == country.id }
  }
  val zones = remember(snapshot.industrialZones, country.id) {
    snapshot.industrialZones.filter { it.countryId == country.id }
  }
  val latestSectorYear = remember(snapshot.industrialSectors, country.id) {
    snapshot.industrialSectors.filter { it.countryId == country.id }.maxOfOrNull { it.fiscalYear }
  }
  val sectorMetrics = remember(snapshot.industrialSectors, country.id, latestSectorYear) {
    if (latestSectorYear == null) emptyList()
    else snapshot.industrialSectors.filter { it.countryId == country.id && it.fiscalYear == latestSectorYear }
  }
  val subsidies = remember(snapshot.subsidyPrograms, country.id) {
    snapshot.subsidyPrograms.filter { it.countryId == country.id }
  }
  val subsidyPayments = remember(snapshot.subsidyPayments, country.id) {
    snapshot.subsidyPayments.filter { it.countryId == country.id }.sortedByDescending { it.fiscalYear }.take(10)
  }
  val ppps = remember(snapshot.ppps, country.id) {
    snapshot.ppps.filter { it.countryId == country.id }
  }
  val activeSoeTargets = remember(snapshot.publicEnterprises, country.id) {
    snapshot.publicEnterprises.filter {
      it.countryId == country.id && it.status != "CLOSED" && it.status != "PRIVATIZED" && it.governmentOwnershipPct > 0.0
    }
  }
  val privateBusinessTargets = remember(snapshot.businesses, country.id) {
    snapshot.businesses.filter {
      it.countryId == country.id && it.status == "ACTIVE" && !it.isPubliclyOwned
    }
  }
  val privatizationRecords = remember(snapshot.privatizationRecords, country.id) {
    snapshot.privatizationRecords.filter { it.countryId == country.id }.sortedByDescending { it.year }
  }
  val nationalizationRecords = remember(snapshot.nationalizationRecords, country.id) {
    snapshot.nationalizationRecords.filter { it.countryId == country.id }.sortedByDescending { it.year }
  }
  val countryIndicators = remember(snapshot.economicIndicators, country.id) {
    snapshot.economicIndicators.filter { it.countryId == country.id }.sortedByDescending { it.fiscalYear }
  }
  val policyHistory = remember(snapshot.economicPolicyHistory, country.id) {
    snapshot.economicPolicyHistory.filter { it.countryId == country.id }.sortedByDescending { it.id }.take(25)
  }

  var showProgramDialog by remember { mutableStateOf(false) }
  var showZoneDialog by remember { mutableStateOf(false) }
  var showSubsidyDialog by remember { mutableStateOf(false) }
  var showPppDialog by remember { mutableStateOf(false) }
  var privatizeTarget by remember { mutableStateOf<PublicEnterprise?>(null) }
  var nationalizeTarget by remember { mutableStateOf<BusinessRecord?>(null) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // ── 1. Industrial Development ─────────────────────────────────────────────
    item {
      SectionCard {
        SectionHeader(
          title = "Industrial Development",
          trailing = "${programs.size} programs • ${zones.size} zones",
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "Multi-year industrial missions carry a realistic maturation lag before full productivity, job, and GDP gains kick in.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { showProgramDialog = true },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Launch Program")
            }
            OutlinedButton(
              onClick = { showZoneDialog = true },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Create Zone")
            }
          }
        }
      }
    }

    items(programs, key = { "indprog_${it.id}" }) { prog ->
      val elapsed = (currentYear - prog.startYear).coerceAtLeast(0)
      val lagRemaining = (prog.lagYears - elapsed).coerceAtLeast(0)
      val budgetPct = if (prog.totalBudget > 0L) {
        ((prog.spentBudget.toDouble() / prog.totalBudget.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
      } else {
        0
      }

      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = prog.name, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              StatusBadgePill(text = prog.focus.label, accentColor = MaterialTheme.colorScheme.primary)
              StatusBadgePill(
                text = if (lagRemaining > 0) "Lag: $lagRemaining yr(s) to maturity" else "Mature Impact",
                accentColor = if (lagRemaining > 0) semantic.happiness else semantic.health,
              )
              StatusBadgePill(text = prog.status, accentColor = statusAccentColor(prog.status))
            }
          }
          CurrencyPill(formattedAmount = currency.format(prog.totalBudget))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = "Sector: ${prog.targetSector} • Year $elapsed/${prog.durationYears} • Annual ${currency.format(prog.annualAllocation)}/yr",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar(
          label = "Disbursed (${currency.format(prog.spentBudget)} / ${currency.format(prog.totalBudget)})",
          value = budgetPct,
          accentColor = semantic.wealth,
        )
        Spacer(modifier = Modifier.height(8.dp))
        ProfileKeyValueRow(
          "Maturity Gains",
          "GDP +${formatOneDecimal(prog.gdpImpactAccumulated)}% • Prod +${formatOneDecimal(prog.productivityGainPct)}% • ${prog.jobsCreated} jobs • Exports +${formatOneDecimal(prog.exportBoostPct)}%",
          showDivider = false,
        )
      }
    }

    items(zones, key = { "indzone_${it.id}" }) { zone ->
      val regionName = zone.regionId?.let { rid ->
        country.regions.firstOrNull { it.id == rid }?.name ?: rid
      } ?: "National"
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = zone.name, style = MaterialTheme.typography.titleSmall)
            Text(
              text = "$regionName • ${zone.primarySector} • Est. ${zone.establishedYear}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusBadgePill(
            text = "${formatOneDecimal(zone.taxIncentivePct)}% Tax Relief",
            accentColor = semantic.wealth,
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar(
          label = "Zone Infrastructure",
          value = zone.infrastructureLevel,
          accentColor = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "${zone.tenantCompaniesCount} tenants • ${zone.employmentCount} jobs • Output ${currency.format(zone.annualOutputValue)}/yr",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    if (sectorMetrics.isNotEmpty()) {
      item {
        SectionCard {
          SectionHeader(title = "Industrial Sector Metrics", trailing = "FY $latestSectorYear")
          Spacer(modifier = Modifier.height(8.dp))
          sectorMetrics.forEachIndexed { idx, m ->
            ProfileKeyValueRow(
              label = m.sectorName,
              value = "Out ${formatOneDecimal(m.outputIndex)} • Prod ${formatOneDecimal(m.productivityIndex)} • Jobs ${formatOneDecimal(m.employmentSharePct)}% • Exp ${formatOneDecimal(m.exportCompetitiveness)}",
              showDivider = idx < sectorMetrics.lastIndex,
            )
          }
        }
      }
    }

    // ── 2. Subsidies, Grants & PPPs ─────────────────────────────────────────
    item {
      SectionCard {
        SectionHeader(
          title = "Subsidies, Grants & PPPs",
          trailing = "${subsidies.size} grants • ${ppps.size} PPPs",
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "Support strategic industries, R&D, households, or co-invest in Public-Private Partnerships across 10 grant categories.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { showSubsidyDialog = true },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Launch Subsidy/Grant")
            }
            OutlinedButton(
              onClick = { showPppDialog = true },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Create PPP")
            }
          }
        }
      }
    }

    items(subsidies, key = { "sub_${it.id}" }) { sub ->
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = sub.name, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              StatusBadgePill(text = sub.category.label, accentColor = semantic.reputation)
              StatusBadgePill(
                text = if (sub.isActive) "Active" else "Ended",
                accentColor = if (sub.isActive) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          CurrencyPill(formattedAmount = "${currency.format(sub.annualBudget)}/yr")
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = sub.eligibilityRule,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        ProfileKeyValueRow("Disbursed (Year / Total)", "${currency.format(sub.disbursedThisYear)} / ${currency.format(sub.totalDisbursed)}")
        ProfileKeyValueRow(
          "Recipients & Outcome",
          "${sub.recipientCount} recipients • Score ${sub.outcomeScore}/100 • Review ${sub.nextReviewYear}",
          showDivider = false,
        )
      }
    }

    if (subsidyPayments.isNotEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(title = "Recent Subsidy Disbursements", trailing = "${subsidyPayments.size} recent")
          Spacer(modifier = Modifier.height(6.dp))
          subsidyPayments.forEachIndexed { idx, pay ->
            ProfileKeyValueRow(
              label = "${pay.recipientName} (${pay.recipientType}, ${pay.fiscalYear})",
              value = currency.format(pay.amount),
              showDivider = idx < subsidyPayments.lastIndex,
            )
          }
        }
      }
    }

    items(ppps, key = { "ppp_${it.id}" }) { ppp ->
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = ppp.name, style = MaterialTheme.typography.titleMedium)
            Text(
              text = "${ppp.sector.label} • Partner: ${ppp.privatePartnerName}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusBadgePill(text = ppp.status, accentColor = statusAccentColor(ppp.status))
        }
        Spacer(modifier = Modifier.height(8.dp))
        ProfileKeyValueRow("Public / Private Capex", "${currency.format(ppp.publicContribution)} / ${currency.format(ppp.privateContribution)}")
        ProfileKeyValueRow("Public Revenue Share", "${formatOneDecimal(ppp.revenueSharePublicPct)}% (${ppp.durationYears} yrs from ${ppp.startYear})")
        ProfileKeyValueRow(
          "Annual Return & Quality",
          "${currency.format(ppp.annualPublicReturn)}/yr • Quality ${ppp.serviceQualityIndex}/100",
          showDivider = false,
        )
      }
    }

    // ── 3. Privatization & Nationalization ──────────────────────────────────
    item {
      SectionCard {
        SectionHeader(title = "Privatization & Nationalization")
        Spacer(modifier = Modifier.height(8.dp))
        if (rule != null) {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            StatusBadgePill(
              text = if (rule.nationalizationPermitted) "Nationalization Permitted" else "Nationalization Barred",
              accentColor = if (rule.nationalizationPermitted) semantic.happiness else MaterialTheme.colorScheme.error,
            )
            if (rule.nationalizationRequiresSupermajority) {
              StatusBadgePill(text = "Supermajority Required", accentColor = semantic.politicsCrimson)
            }
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "Privatization Process: ${rule.privatizationApprovalLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "Nationalization Rule: ${rule.nationalizationApprovalLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    if (activeSoeTargets.isNotEmpty()) {
      item {
        SectionHeader(title = "Privatize or Restructure Active SOEs")
      }
      items(activeSoeTargets, key = { "privsoe_${it.id}" }) { soe ->
        val estValuation = remember(soe) { estimateSoeValuation(soe) }
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = soe.name, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${soe.sector.label} • Gov ${formatCleanPct(soe.governmentOwnershipPct)} • Est. Val ${currency.format(estValuation)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(text = soe.status, accentColor = statusAccentColor(soe.status))
          }
          if (player.isAlive) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = { privatizeTarget = soe },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Privatize / Sale")
              }
              OutlinedButton(
                onClick = { callbacks.onRestructureEnterprise(soe.id) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Restructure SOE")
              }
            }
          }
        }
      }
    }

    if (privateBusinessTargets.isNotEmpty()) {
      item {
        SectionHeader(title = "Nationalize Private Firm")
      }
      items(privateBusinessTargets, key = { "natbiz_${it.id}" }) { biz ->
        val permitted = rule?.nationalizationPermitted != false
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = biz.name, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${biz.sector.label} • Est. Compensation ${currency.format(biz.valuation)} • Debt ${currency.format(biz.debt)} • ${biz.employeesCount} staff",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(
              text = if (permitted) "Eligible" else "Barred",
              accentColor = if (permitted) semantic.happiness else MaterialTheme.colorScheme.error,
            )
          }
          if (player.isAlive) {
            Spacer(modifier = Modifier.height(8.dp))
            Button(
              onClick = { nationalizeTarget = biz },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(10.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = if (permitted) semantic.politicsCrimson else MaterialTheme.colorScheme.surfaceVariant,
              ),
            ) {
              Text("Review & Nationalize")
            }
          }
        }
      }
    }

    // Permanent Privatization & Nationalization Audit Logs
    if (privatizationRecords.isNotEmpty()) {
      item {
        SectionHeader(title = "Privatization Audit Log", trailing = "${privatizationRecords.size} records")
      }
      items(privatizationRecords, key = { "privlog_${it.id}" }) { rec ->
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(text = "${rec.enterpriseName} (${rec.year})", style = MaterialTheme.typography.titleSmall)
            StatusBadgePill(text = rec.transitionType.label, accentColor = semantic.politicsGold)
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Sold ${formatOneDecimal(rec.ownershipSoldPct)}% to ${rec.buyerName} • Proceeds ${currency.format(rec.saleProceedsToTreasury)} • Employment ${if (rec.employmentImpact >= 0) "+${rec.employmentImpact}" else rec.employmentImpact}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "Approval: ${rec.approvalProcess}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    if (nationalizationRecords.isNotEmpty()) {
      item {
        SectionHeader(title = "Nationalization Audit Log", trailing = "${nationalizationRecords.size} records")
      }
      items(nationalizationRecords, key = { "natlog_${it.id}" }) { rec ->
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(text = "${rec.targetName} (${rec.year})", style = MaterialTheme.typography.titleSmall)
            StatusBadgePill(text = rec.sector, accentColor = semantic.politicsCrimson)
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Compensation ${currency.format(rec.compensationPaid)} • Assumed Debt ${currency.format(rec.assumedDebt)} • Vote ${rec.legislatureVoteMargin}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "Authority: ${rec.legalAuthority}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // ── 4. Economic Indicators & Policy History ─────────────────────────────
    item {
      val latest = countryIndicators.firstOrNull()
      val prev = countryIndicators.getOrNull(1)
      SectionCard {
        SectionHeader(
          title = "Economic Indicators Trend",
          trailing = latest?.let { "FY ${it.fiscalYear}" },
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (latest == null) {
          Text(
            text = "Annual macroeconomic indicator snapshots record as fiscal years advance.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          fun deltaText(curr: Double, old: Double?, suffix: String = "%"): String =
            if (old == null) "${formatOneDecimal(curr)}$suffix"
            else "${formatOneDecimal(curr)}$suffix (${formatSignedPct(curr - old)})"

          ProfileKeyValueRow("GDP Growth", deltaText(latest.gdpGrowthPct, prev?.gdpGrowthPct))
          ProfileKeyValueRow("Inflation", deltaText(latest.inflationPct, prev?.inflationPct))
          ProfileKeyValueRow("Unemployment Rate", deltaText(latest.unemploymentRatePct, prev?.unemploymentRatePct))
          ProfileKeyValueRow("Employment Rate", deltaText(latest.employmentRatePct, prev?.employmentRatePct))
          ProfileKeyValueRow("Avg Household Income", currency.formatExact(latest.avgHouseholdIncome))
          ProfileKeyValueRow("Productivity Index", deltaText(latest.productivityIndex, prev?.productivityIndex, ""))
          ProfileKeyValueRow("Business Profitability / Competition", "${formatOneDecimal(latest.businessProfitabilityIndex)} / ${formatOneDecimal(latest.competitionIndex)}")
          ProfileKeyValueRow("Public Debt / Public Approval", "${currency.format(latest.publicDebt)} • ${latest.publicApproval}%", showDivider = false)
        }
      }
    }

    item {
      SectionHeader(
        title = "Economic Policy History",
        trailing = "${policyHistory.size} entries",
      )
    }
    if (policyHistory.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "All enacted bills, wage rules, budgets, SOE charters, subsidies, and ownership transitions are logged permanently here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(policyHistory, key = { "polhist_${it.id}" }) { entry ->
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = entry.title, style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${entry.policyArea} • ${entry.year} • ${entry.actorName} (${entry.actorOfficeTitle})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(text = entry.outcomeStatus, accentColor = statusAccentColor(entry.outcomeStatus))
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = entry.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Fiscal Impact: ${currency.format(entry.fiscalImpact)} • Approval ${if (entry.approvalImpact >= 0) "+${entry.approvalImpact}" else entry.approvalImpact}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  // Dialogs
  if (showProgramDialog) {
    LaunchIndustrialProgramDialog(
      country = country,
      onConfirm = { name, focus, sector, regionId, budget, duration ->
        showProgramDialog = false
        callbacks.onLaunchIndustrialProgram(name, focus, sector, regionId, budget, duration)
      },
      onDismiss = { showProgramDialog = false },
    )
  }

  if (showZoneDialog) {
    CreateIndustrialZoneDialog(
      country = country,
      onConfirm = { name, regionId, sector, incentive ->
        showZoneDialog = false
        callbacks.onEstablishIndustrialZone(name, regionId, sector, incentive)
      },
      onDismiss = { showZoneDialog = false },
    )
  }

  if (showSubsidyDialog) {
    LaunchSubsidyDialog(
      country = country,
      onConfirm = { name, cat, regionId, annualBudget, duration, ruleText ->
        showSubsidyDialog = false
        callbacks.onLaunchSubsidyProgram(name, cat, regionId, annualBudget, duration, ruleText)
      },
      onDismiss = { showSubsidyDialog = false },
    )
  }

  if (showPppDialog) {
    CreatePppDialog(
      country = country,
      onConfirm = { name, regionId, sector, partner, pubCap, privCap, revShare, duration ->
        showPppDialog = false
        callbacks.onCreatePpp(name, regionId, sector, partner, pubCap, privCap, revShare, duration)
      },
      onDismiss = { showPppDialog = false },
    )
  }

  privatizeTarget?.let { soe ->
    PrivatizeEnterpriseDialog(
      country = country,
      enterprise = soe,
      rule = rule,
      onConfirm = { transitionType, salePct, buyerName ->
        privatizeTarget = null
        callbacks.onPrivatizeEnterprise(soe.id, transitionType, salePct, buyerName)
      },
      onDismiss = { privatizeTarget = null },
    )
  }

  nationalizeTarget?.let { biz ->
    NationalizeBusinessDialog(
      country = country,
      business = biz,
      rule = rule,
      onConfirm = { authority ->
        nationalizeTarget = null
        callbacks.onNationalizeBusiness(biz.id, authority)
      },
      onDismiss = { nationalizeTarget = null },
    )
  }
}

private fun estimateSoeValuation(soe: PublicEnterprise): Long {
  val bookEquity = (soe.assets - soe.liabilities).coerceAtLeast(soe.assets / 4L)
  val earningsMultiple = soe.annualProfitOrLoss.coerceAtLeast(0L) * 4L
  return (bookEquity + earningsMultiple).coerceAtLeast(1_000_000L)
}

@Composable
private fun LaunchIndustrialProgramDialog(
  country: CountryConfig,
  onConfirm: (String, IndustrialProgramFocus, String, String?, Long, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val minBudget = localizedUsd(10_000_000L, country)
  val maxBudget = localizedUsd(500_000_000L, country)
  val sectors = remember { listOf("TECHNOLOGY", "MANUFACTURING", "ENERGY", "TRANSPORTATION", "PHARMACEUTICALS", "AGRICULTURE") }

  var name by remember { mutableStateOf("${country.name} Advanced Manufacturing Mission") }
  var focus by remember { mutableStateOf(IndustrialProgramFocus.MANUFACTURING_FUND) }
  var sector by remember { mutableStateOf(sectors.first()) }
  var regionId by remember { mutableStateOf<String?>(null) }
  var budget by remember { mutableLongStateOf((minBudget * 6L).coerceIn(minBudget, maxBudget)) }
  var duration by remember { mutableIntStateOf(5) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Launch Industrial Program", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.length <= 64) name = it },
          label = { Text("Program Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Program Focus", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          IndustrialProgramFocus.entries.forEach { f ->
            FilterChip(selected = focus == f, onClick = { focus = f }, label = { Text(f.label) })
          }
        }
        Text("Target Sector", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          sectors.forEach { sec ->
            FilterChip(selected = sector == sec, onClick = { sector = sec }, label = { Text(sec) })
          }
        }
        Text("Region Scope", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FilterChip(selected = regionId == null, onClick = { regionId = null }, label = { Text("Nationwide") })
          country.regions.forEach { r ->
            FilterChip(selected = regionId == r.id, onClick = { regionId = r.id }, label = { Text(r.name) })
          }
        }
        Text("Total Multi-Year Budget: ${currency.format(budget)}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Slider(
          value = budget.toFloat(),
          onValueChange = { budget = it.toLong().coerceIn(minBudget, maxBudget) },
          valueRange = minBudget.toFloat()..maxBudget.toFloat(),
        )
        Text("Duration: $duration years (2-year maturation lag)", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = duration.toFloat(),
          onValueChange = { duration = it.roundToInt().coerceIn(3, 10) },
          valueRange = 3f..10f,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.trim(), focus, sector, regionId, budget, duration) },
        enabled = name.isNotBlank(),
      ) {
        Text("Launch Program")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun CreateIndustrialZoneDialog(
  country: CountryConfig,
  onConfirm: (String, String?, String, Double) -> Unit,
  onDismiss: () -> Unit,
) {
  val sectors = remember { listOf("TECHNOLOGY", "MANUFACTURING", "LOGISTICS", "ENERGY", "PHARMACEUTICALS") }
  var name by remember { mutableStateOf("${country.name} Innovation & Export Zone") }
  var regionId by remember { mutableStateOf(country.regions.firstOrNull()?.id) }
  var sector by remember { mutableStateOf(sectors.first()) }
  var taxIncentivePct by remember { mutableDoubleStateOf(15.0) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create Development Zone", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.length <= 64) name = it },
          label = { Text("Zone Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Host Region", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          country.regions.forEach { r ->
            FilterChip(selected = regionId == r.id, onClick = { regionId = r.id }, label = { Text(r.name) })
          }
        }
        Text("Primary Cluster Sector", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          sectors.forEach { sec ->
            FilterChip(selected = sector == sec, onClick = { sector = sec }, label = { Text(sec) })
          }
        }
        Text("Corporate Tax Incentive: ${formatOneDecimal(taxIncentivePct)}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = taxIncentivePct.toFloat(),
          onValueChange = { taxIncentivePct = it.roundToInt().toDouble().coerceIn(5.0, 30.0) },
          valueRange = 5f..30f,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.trim(), regionId, sector, taxIncentivePct) },
        enabled = name.isNotBlank(),
      ) {
        Text("Establish Zone")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun LaunchSubsidyDialog(
  country: CountryConfig,
  onConfirm: (String, SubsidyCategory, String?, Long, Int, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val minAnnual = localizedUsd(5_000_000L, country)
  val maxAnnual = localizedUsd(300_000_000L, country)

  var name by remember { mutableStateOf("${country.name} Growth & Skills Grant") }
  var category by remember { mutableStateOf(SubsidyCategory.SMALL_BUSINESS_GRANTS) }
  var regionId by remember { mutableStateOf<String?>(null) }
  var annualBudget by remember { mutableLongStateOf((minAnnual * 4L).coerceIn(minAnnual, maxAnnual)) }
  var duration by remember { mutableIntStateOf(4) }
  var eligibilityRule by remember { mutableStateOf("Active domestic firms maintaining full statutory wage compliance.") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Launch Subsidy / Grant Program", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.length <= 64) name = it },
          label = { Text("Grant Program Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Category (10 Grant Domains)", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          SubsidyCategory.entries.forEach { cat ->
            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
          }
        }
        Text("Geographic Scope", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          FilterChip(selected = regionId == null, onClick = { regionId = null }, label = { Text("Nationwide") })
          country.regions.forEach { r ->
            FilterChip(selected = regionId == r.id, onClick = { regionId = r.id }, label = { Text(r.name) })
          }
        }
        Text("Annual Budget: ${currency.format(annualBudget)}/yr", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Slider(
          value = annualBudget.toFloat(),
          onValueChange = { annualBudget = it.toLong().coerceIn(minAnnual, maxAnnual) },
          valueRange = minAnnual.toFloat()..maxAnnual.toFloat(),
        )
        Text("Duration: $duration years", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = duration.toFloat(),
          onValueChange = { duration = it.roundToInt().coerceIn(1, 10) },
          valueRange = 1f..10f,
        )
        OutlinedTextField(
          value = eligibilityRule,
          onValueChange = { if (it.length <= 160) eligibilityRule = it },
          label = { Text("Eligibility Rule") },
          minLines = 2,
          maxLines = 3,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.trim(), category, regionId, annualBudget, duration, eligibilityRule.trim()) },
        enabled = name.isNotBlank() && eligibilityRule.isNotBlank(),
      ) {
        Text("Authorize Program")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun CreatePppDialog(
  country: CountryConfig,
  onConfirm: (String, String?, PublicEnterpriseSector, String, Long, Long, Double, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val minCap = localizedUsd(5_000_000L, country)
  val maxCap = localizedUsd(300_000_000L, country)

  var name by remember { mutableStateOf("${country.name} Clean Transit PPP") }
  var regionId by remember { mutableStateOf<String?>(country.regions.firstOrNull()?.id) }
  var sector by remember { mutableStateOf(PublicEnterpriseSector.TRANSPORTATION) }
  var partner by remember { mutableStateOf("Meridian Infrastructure Partners") }
  var publicCap by remember { mutableLongStateOf((minCap * 4L).coerceIn(minCap, maxCap)) }
  var privateCap by remember { mutableLongStateOf((minCap * 6L).coerceIn(minCap, maxCap)) }
  var revSharePublic by remember { mutableDoubleStateOf(40.0) }
  var duration by remember { mutableIntStateOf(15) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Create Public-Private Partnership", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = name,
          onValueChange = { if (it.length <= 64) name = it },
          label = { Text("PPP Project Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = partner,
          onValueChange = { if (it.length <= 48) partner = it },
          label = { Text("Private Partner Consortium") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text("Sector", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(
            PublicEnterpriseSector.TRANSPORTATION,
            PublicEnterpriseSector.ENERGY,
            PublicEnterpriseSector.WATER,
            PublicEnterpriseSector.HEALTHCARE,
            PublicEnterpriseSector.LOGISTICS,
            PublicEnterpriseSector.TELECOMMUNICATIONS,
            PublicEnterpriseSector.HOUSING,
          ).forEach { s ->
            FilterChip(selected = sector == s, onClick = { sector = s }, label = { Text(s.label) })
          }
        }
        Text("Region", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FilterChip(selected = regionId == null, onClick = { regionId = null }, label = { Text("National") })
          country.regions.forEach { r ->
            FilterChip(selected = regionId == r.id, onClick = { regionId = r.id }, label = { Text(r.name) })
          }
        }
        Text("Public Contribution: ${currency.format(publicCap)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Slider(
          value = publicCap.toFloat(),
          onValueChange = { publicCap = it.toLong().coerceIn(minCap, maxCap) },
          valueRange = minCap.toFloat()..maxCap.toFloat(),
        )
        Text("Private Contribution: ${currency.format(privateCap)}", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = privateCap.toFloat(),
          onValueChange = { privateCap = it.toLong().coerceIn(minCap, maxCap) },
          valueRange = minCap.toFloat()..maxCap.toFloat(),
        )
        Text("Public Revenue Share: ${formatOneDecimal(revSharePublic)}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = revSharePublic.toFloat(),
          onValueChange = { revSharePublic = it.roundToInt().toDouble().coerceIn(15.0, 80.0) },
          valueRange = 15f..80f,
        )
        Text("Concession Duration: $duration years", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = duration.toFloat(),
          onValueChange = { duration = it.roundToInt().coerceIn(5, 30) },
          valueRange = 5f..30f,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name.trim(), regionId, sector, partner.trim(), publicCap, privateCap, revSharePublic, duration) },
        enabled = name.isNotBlank() && partner.isNotBlank(),
      ) {
        Text("Sign PPP Accord")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun PrivatizeEnterpriseDialog(
  country: CountryConfig,
  enterprise: PublicEnterprise,
  rule: GovernmentGovernanceRule?,
  onConfirm: (OwnershipTransitionType, Double, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors
  val transitionOptions = remember {
    listOf(
      OwnershipTransitionType.PARTIAL_PRIVATIZATION,
      OwnershipTransitionType.MAJORITY_SALE,
      OwnershipTransitionType.FULL_PRIVATIZATION,
      OwnershipTransitionType.SUBSIDIARY_SALE,
      OwnershipTransitionType.JOINT_VENTURE_CONVERSION,
    )
  }
  val maxSalePct = enterprise.governmentOwnershipPct.coerceIn(10.0, 100.0)
  var transitionType by remember { mutableStateOf(OwnershipTransitionType.PARTIAL_PRIVATIZATION) }
  var salePct by remember(enterprise, transitionType) {
    mutableDoubleStateOf(
      when (transitionType) {
        OwnershipTransitionType.FULL_PRIVATIZATION -> maxSalePct
        OwnershipTransitionType.MAJORITY_SALE -> minOf(maxSalePct, maxOf(51.0, maxSalePct * 0.6))
        OwnershipTransitionType.PARTIAL_PRIVATIZATION -> minOf(maxSalePct, 25.0)
        OwnershipTransitionType.SUBSIDIARY_SALE -> minOf(maxSalePct, 20.0)
        else -> minOf(maxSalePct, 49.0)
      }
    )
  }
  var buyerName by remember { mutableStateOf("National Institutional Consortium") }

  val estValuation = remember(enterprise) { estimateSoeValuation(enterprise) }
  val estProceeds = (estValuation * (salePct / 100.0)).roundToLong()
  val estEmploymentDelta = when (transitionType) {
    OwnershipTransitionType.FULL_PRIVATIZATION -> -(enterprise.workforceCount * 0.08).roundToInt()
    OwnershipTransitionType.MAJORITY_SALE -> -(enterprise.workforceCount * 0.05).roundToInt()
    OwnershipTransitionType.PARTIAL_PRIVATIZATION -> -(enterprise.workforceCount * 0.02).roundToInt()
    else -> 0
  }
  val competitionDelta = when (transitionType) {
    OwnershipTransitionType.FULL_PRIVATIZATION,
    OwnershipTransitionType.SUBSIDIARY_SALE -> "+6 Competition Index"
    OwnershipTransitionType.MAJORITY_SALE -> "+4 Competition Index"
    else -> "+2 Competition Index"
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Privatize ${enterprise.name}", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Transition Type", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          transitionOptions.forEach { t ->
            FilterChip(
              selected = transitionType == t,
              onClick = { transitionType = t },
              label = { Text(t.label) },
            )
          }
        }

        Text("Ownership Sold: ${formatOneDecimal(salePct)}% (Gov holds ${formatCleanPct(enterprise.governmentOwnershipPct)})", style = MaterialTheme.typography.labelLarge)
        if (maxSalePct > 10.0 && transitionType != OwnershipTransitionType.FULL_PRIVATIZATION) {
          Slider(
            value = salePct.coerceIn(10.0, maxSalePct).toFloat(),
            onValueChange = { salePct = it.roundToInt().toDouble().coerceIn(10.0, maxSalePct) },
            valueRange = 10f..maxSalePct.toFloat(),
          )
        }

        OutlinedTextField(
          value = buyerName,
          onValueChange = { if (it.length <= 52) buyerName = it },
          label = { Text("Buyer / Investor Group") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        // Transition Impact Preview Card
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
          border = BorderStroke(1.dp, semantic.politicsGold.copy(alpha = 0.4f)),
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "TRANSITION IMPACT PREVIEW",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatusBadgePill(
              text = rule?.privatizationApprovalLabel ?: "Cabinet & Legislature Review",
              accentColor = semantic.politicsGold,
            )
            Text("Est. Enterprise Valuation: ${currency.format(estValuation)}", style = MaterialTheme.typography.bodySmall)
            Text("Est. Treasury Sale Proceeds: ${currency.format(estProceeds)}", style = MaterialTheme.typography.labelLarge, color = semantic.health)
            Text("Competition & Jobs: $competitionDelta • Est. Employment $estEmploymentDelta", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(transitionType, salePct, buyerName.trim()) },
        enabled = buyerName.isNotBlank() && salePct > 0.0,
      ) {
        Text("Execute Sale")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
private fun NationalizeBusinessDialog(
  country: CountryConfig,
  business: BusinessRecord,
  rule: GovernmentGovernanceRule?,
  onConfirm: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors
  val permitted = rule?.nationalizationPermitted != false
  var authority by remember(rule) {
    mutableStateOf(rule?.nationalizationApprovalLabel ?: "Parliamentary Public-Interest Act")
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Nationalize ${business.name}", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          StatusBadgePill(
            text = if (permitted) "Constitutionally Permitted" else "Barred by Constitution",
            accentColor = if (permitted) semantic.health else MaterialTheme.colorScheme.error,
          )
          if (rule?.nationalizationRequiresSupermajority == true) {
            StatusBadgePill(text = "Supermajority Required", accentColor = semantic.politicsCrimson)
          }
        }

        if (!permitted) {
          InfoCalloutBox(
            message = "${country.name} constitutional rules prohibit private firm nationalization (${rule.nationalizationApprovalLabel}). Submitting will be rejected by constitutional safeguards.",
            accent = MaterialTheme.colorScheme.error,
            isWarning = true,
          )
        }

        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("ACQUISITION & COMPENSATION PREVIEW", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Fair-Value Compensation: ${currency.formatExact(business.valuation)}", style = MaterialTheme.typography.bodySmall)
            Text("Assumed Corporate Debt: ${currency.formatExact(business.debt)}", style = MaterialTheme.typography.bodySmall)
            Text("Workforce Absorbed: ${business.employeesCount} employees", style = MaterialTheme.typography.bodySmall)
          }
        }

        OutlinedTextField(
          value = authority,
          onValueChange = { if (it.length <= 100) authority = it },
          label = { Text("Legal Authority / Statute") },
          minLines = 2,
          maxLines = 3,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(authority.trim()) },
        enabled = authority.isNotBlank(),
        colors = ButtonDefaults.buttonColors(containerColor = semantic.politicsCrimson),
      ) {
        Text("Submit Nationalization")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
