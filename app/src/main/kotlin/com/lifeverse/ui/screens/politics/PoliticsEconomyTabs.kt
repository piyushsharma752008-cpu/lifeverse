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
import com.lifeverse.core.engine.BudgetEngine
import com.lifeverse.core.engine.WagePolicyEngine
import com.lifeverse.core.model.BudgetAllocation
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.MinimumWagePolicy
import com.lifeverse.core.model.PensionPolicy
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SalaryStructure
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

// ── Tab 3: Wages & Public-Sector Pay ────────────────────────────────────────

/**
 * Displays public-sector salary structures, pay commission governance & proposals,
 * player public compensation records, national pension policy, and statutory minimum wage rules.
 */
@Composable
fun WagesAndPayTab(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val country = snapshot.countryConfig
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors

  val rule = remember(snapshot.governanceRules, country.id) { governanceRuleFor(snapshot) }
  val structures = remember(snapshot.salaryStructures, country.id) {
    snapshot.salaryStructures.filter { it.countryId == country.id }
  }
  val proposals = remember(snapshot.payCommissionProposals, country.id) {
    snapshot.payCommissionProposals.filter { it.countryId == country.id }.sortedByDescending { it.id }
  }
  val playerCompRecords = remember(snapshot.publicCompensationRecords, country.id, player.id) {
    snapshot.publicCompensationRecords
      .filter { it.countryId == country.id && it.characterId == player.id }
      .sortedByDescending { it.effectiveYear }
  }
  val pensionPolicy = remember(snapshot.pensionPolicies, country.id) {
    snapshot.pensionPolicies.firstOrNull { it.countryId == country.id }
  }
  val wagePolicies = remember(snapshot.minimumWagePolicies, country.id) {
    snapshot.minimumWagePolicies.filter { it.countryId == country.id }
  }

  var showPayAdjustDialog by remember { mutableStateOf(false) }
  var preselectedCategory by remember { mutableStateOf<PublicServiceCategory?>(null) }
  var showPensionDialog by remember { mutableStateOf(false) }
  var editingWagePolicy by remember { mutableStateOf<MinimumWagePolicy?>(null) }
  var showCreateWageDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Public Compensation Governance & Quick Actions
    item {
      SectionCard {
        SectionHeader(
          title = "Public-Sector Pay & Pensions",
          trailing = if (rule?.compensationCommissionIndependent == true) "Independent Review" else "Direct Authority",
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (rule != null) {
          Text(text = rule.commissionName, style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(6.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            StatusBadgePill(
              text = if (rule.selfPayRaiseBlocked) "Self-Pay Raise Blocked" else "Self-Pay Allowed",
              accentColor = if (rule.selfPayRaiseBlocked) semantic.politicsCrimson else semantic.health,
            )
            StatusBadgePill(
              text = "Review Cycle: ${rule.payReviewCycleYears} yrs",
              accentColor = MaterialTheme.colorScheme.primary,
            )
          }
        }
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(12.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = {
                preselectedCategory = structures.firstOrNull()?.category ?: PublicServiceCategory.CIVIL_SERVANTS
                showPayAdjustDialog = true
              },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Propose Pay Adjustment")
            }
            OutlinedButton(
              onClick = { showPensionDialog = true },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Update Pension Policy")
            }
          }
        }
      }
    }

    // Player's Personal Public Compensation Breakdown (if serving in public office/service)
    if (playerCompRecords.isNotEmpty()) {
      item {
        SectionHeader(title = "Your Public Compensation Breakdown")
      }
      items(playerCompRecords, key = { "pcomp_${it.id}" }) { rec ->
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Grade ${rec.gradeCode} (${rec.regionId})", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Effective FY ${rec.effectiveYear} • Seniority ${rec.seniorityYears} yrs",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(text = "Perf ${rec.performanceRating}/100", accentColor = semantic.health)
          }
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Base Annual Salary", currency.formatExact(rec.annualSalary))
          ProfileKeyValueRow("Monthly Gross", currency.formatExact(rec.monthlySalary))
          ProfileKeyValueRow("Annual Allowances", currency.formatExact(rec.allowancesAnnual))
          ProfileKeyValueRow("Performance Bonus", currency.formatExact(rec.bonusesAnnual))
          ProfileKeyValueRow("Overtime Pay", currency.formatExact(rec.overtimeAnnual))
          ProfileKeyValueRow("Pension Accrued / Yr", currency.formatExact(rec.pensionAccruedAnnual), showDivider = false)
        }
      }
    }

    // National Pension Policy Card
    if (pensionPolicy != null) {
      item {
        SectionCard {
          SectionHeader(title = "National Pension Policy", trailing = "Updated ${pensionPolicy.lastUpdatedYear}")
          Spacer(modifier = Modifier.height(6.dp))
          Text(text = pensionPolicy.name, style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Eligibility Age", "${pensionPolicy.eligibilityAge} years")
          ProfileKeyValueRow("Income Replacement Rate", formatCleanPct(pensionPolicy.replacementRatePct))
          ProfileKeyValueRow(
            "Contributions (Employer / Employee)",
            "${formatOneDecimal(pensionPolicy.employerContributionPct)}% / ${formatOneDecimal(pensionPolicy.employeeContributionPct)}%",
          )
          ProfileKeyValueRow("Annual Budget Cost", currency.format(pensionPolicy.annualBudgetCost), showDivider = false)
        }
      }
    }

    // Public-Sector Salary Structures
    item {
      SectionHeader(
        title = "Public-Sector Salary Schedules",
        trailing = "${structures.size} grades",
      )
    }
    if (structures.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "Salary schedules initialize when fiscal governance ticks run or when a pay proposal is submitted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(structures, key = { "sal_${it.id}" }) { s ->
        val effComp = s.effectiveAnnualCompensationPerEmployee()
        val totalPayroll = s.totalAnnualPayrollCost()
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = s.title, style = MaterialTheme.typography.titleMedium)
              Text(
                text = s.category.label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              StatusBadgePill(text = s.gradeCode, accentColor = MaterialTheme.colorScheme.primary)
              if (s.requiresCommissionApproval) {
                StatusBadgePill(text = "Commission", accentColor = semantic.politicsGold)
              }
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Base Salary", "${currency.formatExact(s.baseAnnualSalary)}/yr")
          ProfileKeyValueRow(
            "Statutory Band",
            "${currency.format(s.minBandAnnual)} – ${currency.format(s.maxBandAnnual)}",
          )
          ProfileKeyValueRow("Effective Comp / Staff", "${currency.formatExact(effComp)}/yr")
          ProfileKeyValueRow(
            "Allowances / Bonus / Pension",
            "${formatOneDecimal(s.allowancePct)}% / ${formatOneDecimal(s.bonusMaxPct)}% / ${formatOneDecimal(s.pensionContributionPct)}%",
          )
          ProfileKeyValueRow(
            "Headcount & Total Payroll",
            "${s.headcount} staff • ${currency.format(totalPayroll)}/yr",
            showDivider = false,
          )
          if (player.isAlive) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
              onClick = {
                preselectedCategory = s.category
                showPayAdjustDialog = true
              },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Adjust ${s.gradeCode}")
            }
          }
        }
      }
    }

    // Pay Commission Proposal Feed
    if (proposals.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Pay Commission Proposal Feed",
          trailing = "${proposals.size} entries",
        )
      }
      items(proposals, key = { "prop_${it.id}" }) { proposal ->
        val badgeColor = statusAccentColor(proposal.status)
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "${proposal.targetCategory.label} (${formatSignedPct(proposal.proposedAdjustmentPct)})",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = "By ${proposal.proposerOfficeTitle} • Year ${proposal.proposedYear}" +
                  (proposal.resolvedYear?.let { " (Resolved $it)" } ?: ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(text = proposal.status, accentColor = badgeColor)
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = proposal.commissionReviewNotes,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Estimated Annual Fiscal Impact: ${currency.format(proposal.fiscalCostAnnual)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }

    // National Wage & Labour Policy Section
    item {
      SectionCard {
        SectionHeader(
          title = "National Wage & Labour Policy",
          trailing = "${wagePolicies.size} active rules",
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = "Statutory minimum wages govern private-sector labor floors, overtime multipliers, workweeks, and mandatory employer/pension contributions.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(10.dp))
          Button(
            onClick = { showCreateWageDialog = true },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
          ) {
            Text("Enact / Update Minimum Wage")
          }
        }
      }
    }

    items(wagePolicies, key = { "mwage_${it.id}" }) { policy ->
      val regionName = policy.regionId?.let { rid ->
        country.regions.firstOrNull { it.id == rid }?.name ?: rid
      } ?: "Nationwide"
      val sectorLabel = policy.sector?.let { sec ->
        BusinessSector.entries.firstOrNull { it.name.equals(sec, ignoreCase = true) }?.label ?: sec
      } ?: "All Sectors"

      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(text = policy.label, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              StatusBadgePill(text = regionName, accentColor = MaterialTheme.colorScheme.primary)
              StatusBadgePill(text = sectorLabel, accentColor = semantic.reputation)
            }
          }
          CurrencyPill(formattedAmount = "${currency.format(policy.minimumAnnualWage)}/yr")
        }
        Spacer(modifier = Modifier.height(8.dp))
        ProfileKeyValueRow("Monthly Floor", "${currency.formatExact(policy.minimumMonthlyWage)}/mo")
        ProfileKeyValueRow("Annual Floor", "${currency.formatExact(policy.minimumAnnualWage)}/yr")
        ProfileKeyValueRow(
          "Hours & Overtime",
          "Max ${policy.maxWeeklyHours} hrs/wk • ${policy.overtimeMultiplier}x OT",
        )
        ProfileKeyValueRow(
          "Paid Leave & Mandatory Contrib",
          "${policy.paidLeaveDays} days • ${formatOneDecimal(policy.employerContributionPct)}% Emp + ${formatOneDecimal(policy.mandatoryPensionPct)}% Pens",
          showDivider = false,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "Effective ${policy.effectiveYear} • Next Review ${policy.nextReviewYear}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(8.dp))
          OutlinedButton(
            onClick = { editingWagePolicy = policy },
            enabled = !isBusy,
            shape = RoundedCornerShape(10.dp),
          ) {
            Text("Edit Rule")
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  // Propose Pay Adjustment Dialog
  if (showPayAdjustDialog) {
    ProposePayAdjustmentDialog(
      country = country,
      rule = rule,
      structures = structures,
      initialCategory = preselectedCategory ?: PublicServiceCategory.CIVIL_SERVANTS,
      onConfirm = { cat, pct, mult ->
        showPayAdjustDialog = false
        callbacks.onProposeSalaryAdjustment(cat, pct, mult)
      },
      onDismiss = { showPayAdjustDialog = false },
    )
  }

  // Update Pension Policy Dialog
  if (showPensionDialog) {
    UpdatePensionPolicyDialog(
      country = country,
      currentPolicy = pensionPolicy,
      onConfirm = { repRate, empContrib, age ->
        showPensionDialog = false
        callbacks.onUpdatePensionPolicy(repRate, empContrib, age)
      },
      onDismiss = { showPensionDialog = false },
    )
  }

  // Enact / Update Minimum Wage Dialog
  if (showCreateWageDialog || editingWagePolicy != null) {
    EnactMinimumWageDialog(
      country = country,
      existingPolicy = editingWagePolicy,
      existingPolicies = wagePolicies,
      onConfirm = { policyId, regionId, sector, monthlyWage, otMult, maxHours, empPct, pensPct, leaveDays ->
        showCreateWageDialog = false
        editingWagePolicy = null
        callbacks.onEnactMinimumWage(
          policyId,
          regionId,
          sector,
          monthlyWage,
          otMult,
          maxHours,
          empPct,
          pensPct,
          leaveDays,
        )
      },
      onDismiss = {
        showCreateWageDialog = false
        editingWagePolicy = null
      },
    )
  }
}

@Composable
private fun ProposePayAdjustmentDialog(
  country: CountryConfig,
  rule: GovernmentGovernanceRule?,
  structures: List<SalaryStructure>,
  initialCategory: PublicServiceCategory,
  onConfirm: (PublicServiceCategory, Double, Double) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors
  var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
  val selectedStructure = remember(structures, selectedCategory) {
    structures.firstOrNull { it.category == selectedCategory }
  }
  var adjustmentPct by remember(selectedCategory) { mutableDoubleStateOf(5.0) }
  var regionalMultiplier by remember(selectedCategory, selectedStructure) {
    mutableDoubleStateOf(selectedStructure?.regionalCostMultiplier ?: 1.0)
  }

  val isSelfPayConflict = selectedCategory == PublicServiceCategory.MINISTERS_ELECTED &&
    (rule?.selfPayRaiseBlocked != false) &&
    (adjustmentPct > 0.0 || regionalMultiplier > (selectedStructure?.regionalCostMultiplier ?: 1.0))

  val statusBadge = when {
    isSelfPayConflict -> "REJECTED_CONFLICT"
    rule?.compensationCommissionIndependent == true || selectedStructure?.requiresCommissionApproval == true ->
      "PENDING_COMMISSION"
    else -> "APPROVED_DIRECT"
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Propose Pay Adjustment", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Public Service Category", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          PublicServiceCategory.entries.forEach { cat ->
            FilterChip(
              selected = selectedCategory == cat,
              onClick = { selectedCategory = cat },
              label = { Text(cat.label) },
            )
          }
        }

        if (selectedStructure != null) {
          val projectedBase = (selectedStructure.baseAnnualSalary * (1.0 + adjustmentPct / 100.0))
            .roundToLong()
            .coerceIn(selectedStructure.minBandAnnual, selectedStructure.maxBandAnnual)
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text("${selectedStructure.gradeCode} • ${selectedStructure.title}", style = MaterialTheme.typography.labelLarge)
                StatusBadgePill(text = statusBadge, accentColor = statusAccentColor(statusBadge))
              }
              Text(
                text = "Current: ${currency.formatExact(selectedStructure.baseAnnualSalary)}/yr → Projected: ${currency.formatExact(projectedBase)}/yr",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "Statutory Band: ${currency.format(selectedStructure.minBandAnnual)} – ${currency.format(selectedStructure.maxBandAnnual)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        Text(
          text = "Adjustment: ${formatSignedPct(adjustmentPct)}",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
        )
        Slider(
          value = adjustmentPct.toFloat(),
          onValueChange = { adjustmentPct = ((it * 2.0).roundToInt() / 2.0).coerceIn(-30.0, 50.0) },
          valueRange = -30f..50f,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(-10.0, -5.0, 3.0, 5.0, 10.0, 20.0).forEach { pct ->
            FilterChip(
              selected = adjustmentPct == pct,
              onClick = { adjustmentPct = pct },
              label = { Text(formatSignedPct(pct)) },
            )
          }
        }

        Text(
          text = "Regional Cost Multiplier: ${formatOneDecimal(regionalMultiplier)}x",
          style = MaterialTheme.typography.labelLarge,
        )
        Slider(
          value = regionalMultiplier.toFloat(),
          onValueChange = { regionalMultiplier = ((it * 20.0).roundToInt() / 20.0).coerceIn(0.6, 2.0) },
          valueRange = 0.6f..2.0f,
        )

        if (isSelfPayConflict) {
          InfoCalloutBox(
            message = "Conflict-of-interest rule active: ${rule?.commissionName ?: "Ethics rules"} blocks officials from directly raising ministerial/elected pay.",
            accent = semantic.politicsCrimson,
            isWarning = true,
          )
        }
      }
    },
    confirmButton = {
      Button(onClick = { onConfirm(selectedCategory, adjustmentPct, regionalMultiplier) }) {
        Text("Submit Proposal")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun UpdatePensionPolicyDialog(
  country: CountryConfig,
  currentPolicy: PensionPolicy?,
  onConfirm: (Double, Double, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var replacementRate by remember(currentPolicy) {
    mutableDoubleStateOf(currentPolicy?.replacementRatePct ?: 50.0)
  }
  var employerContrib by remember(currentPolicy) {
    mutableDoubleStateOf(currentPolicy?.employerContributionPct ?: 10.0)
  }
  var eligibilityAge by remember(currentPolicy) {
    mutableIntStateOf((currentPolicy?.eligibilityAge ?: country.retirementAge).coerceIn(55, 72))
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Update National Pension Policy", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (currentPolicy != null) {
          Text(
            text = "${currentPolicy.name} • Current Annual Cost: ${country.currency.format(currentPolicy.annualBudgetCost)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        Text("Income Replacement Rate: ${formatOneDecimal(replacementRate)}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = replacementRate.toFloat(),
          onValueChange = { replacementRate = it.roundToInt().toDouble().coerceIn(20.0, 85.0) },
          valueRange = 20f..85f,
        )

        Text("Employer Contribution: ${formatOneDecimal(employerContrib)}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = employerContrib.toFloat(),
          onValueChange = { employerContrib = ((it * 2.0).roundToInt() / 2.0).coerceIn(2.0, 25.0) },
          valueRange = 2f..25f,
        )

        Text("Retirement Eligibility Age: $eligibilityAge yrs", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = eligibilityAge.toFloat(),
          onValueChange = { eligibilityAge = it.roundToInt().coerceIn(55, 72) },
          valueRange = 55f..72f,
        )
      }
    },
    confirmButton = {
      Button(onClick = { onConfirm(replacementRate, employerContrib, eligibilityAge) }) {
        Text("Enact Reform")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun EnactMinimumWageDialog(
  country: CountryConfig,
  existingPolicy: MinimumWagePolicy?,
  existingPolicies: List<MinimumWagePolicy>,
  onConfirm: (String?, String?, String?, Long, Double, Int, Double, Double, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val baselineMonthly = remember(existingPolicies, country) {
    existingPolicies.firstOrNull { it.regionId == null && it.sector == null }?.minimumMonthlyWage
      ?: localizedUsd(1_800L, country)
  }
  val minMonthlyFloor = localizedUsd(400L, country).coerceAtLeast(100L)
  val maxMonthlyFloor = maxOf(baselineMonthly * 4L, minMonthlyFloor * 8L)

  var selectedRegionId by remember(existingPolicy) { mutableStateOf(existingPolicy?.regionId) }
  var selectedSector by remember(existingPolicy) { mutableStateOf(existingPolicy?.sector) }
  var monthlyWageText by remember(existingPolicy, baselineMonthly) {
    mutableStateOf((existingPolicy?.minimumMonthlyWage ?: baselineMonthly).toString())
  }
  var overtimeMult by remember(existingPolicy) {
    mutableDoubleStateOf(existingPolicy?.overtimeMultiplier ?: 1.5)
  }
  var maxHours by remember(existingPolicy) {
    mutableIntStateOf((existingPolicy?.maxWeeklyHours ?: 42).coerceIn(WagePolicyEngine.WEEKLY_HOURS_RANGE))
  }
  var employerPct by remember(existingPolicy) {
    mutableDoubleStateOf(existingPolicy?.employerContributionPct ?: 8.5)
  }
  var pensionPct by remember(existingPolicy) {
    mutableDoubleStateOf(existingPolicy?.mandatoryPensionPct ?: 5.5)
  }
  var paidLeaveDays by remember(existingPolicy) {
    mutableIntStateOf((existingPolicy?.paidLeaveDays ?: 20).coerceIn(WagePolicyEngine.PAID_LEAVE_DAYS_RANGE))
  }

  val monthlyWage = monthlyWageText.toLongOrNull()?.coerceAtLeast(1L) ?: baselineMonthly
  val annualWage = monthlyWage * 12L

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = if (existingPolicy != null) "Update ${existingPolicy.label}" else "Enact / Update Minimum Wage",
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (existingPolicy == null) {
          Text("Geographic Scope", style = MaterialTheme.typography.labelMedium)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = selectedRegionId == null,
              onClick = { selectedRegionId = null },
              label = { Text("Nationwide") },
            )
            country.regions.forEach { region ->
              FilterChip(
                selected = selectedRegionId == region.id,
                onClick = { selectedRegionId = region.id },
                label = { Text(region.name) },
              )
            }
          }

          Text("Sector Scope", style = MaterialTheme.typography.labelMedium)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            FilterChip(
              selected = selectedSector == null,
              onClick = { selectedSector = null },
              label = { Text("All Sectors") },
            )
            BusinessSector.entries.forEach { sector ->
              FilterChip(
                selected = selectedSector.equals(sector.name, ignoreCase = true),
                onClick = { selectedSector = sector.name },
                label = { Text(sector.label) },
              )
            }
          }
        }

        Text(
          text = "Monthly Floor: ${currency.formatExact(monthlyWage)}/mo (${currency.formatExact(annualWage)}/yr)",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
        )
        Slider(
          value = monthlyWage.coerceIn(minMonthlyFloor, maxMonthlyFloor).toFloat(),
          onValueChange = {
            monthlyWageText = it.toLong().coerceIn(minMonthlyFloor, maxMonthlyFloor).toString()
          },
          valueRange = minMonthlyFloor.toFloat()..maxMonthlyFloor.toFloat(),
        )
        OutlinedTextField(
          value = monthlyWageText,
          onValueChange = { next ->
            if (next.all { it.isDigit() } && next.length <= 12) monthlyWageText = next
          },
          label = { Text("Monthly Minimum Wage (${currency.code})") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )

        Text("Overtime Multiplier: ${formatOneDecimal(overtimeMult)}x", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = overtimeMult.toFloat(),
          onValueChange = {
            overtimeMult = ((it * 4.0).roundToInt() / 4.0)
              .coerceIn(WagePolicyEngine.OVERTIME_MULTIPLIER_RANGE.start, WagePolicyEngine.OVERTIME_MULTIPLIER_RANGE.endInclusive)
          },
          valueRange = WagePolicyEngine.OVERTIME_MULTIPLIER_RANGE.start.toFloat()..WagePolicyEngine.OVERTIME_MULTIPLIER_RANGE.endInclusive.toFloat(),
        )

        Text("Max Weekly Hours: $maxHours hrs/wk", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = maxHours.toFloat(),
          onValueChange = { maxHours = it.roundToInt().coerceIn(WagePolicyEngine.WEEKLY_HOURS_RANGE) },
          valueRange = WagePolicyEngine.WEEKLY_HOURS_RANGE.first.toFloat()..WagePolicyEngine.WEEKLY_HOURS_RANGE.last.toFloat(),
        )

        Text("Employer Statutory Contribution: ${formatOneDecimal(employerPct)}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = employerPct.toFloat(),
          onValueChange = {
            employerPct = ((it * 2.0).roundToInt() / 2.0)
              .coerceIn(WagePolicyEngine.EMPLOYER_CONTRIBUTION_RANGE.start, WagePolicyEngine.EMPLOYER_CONTRIBUTION_RANGE.endInclusive)
          },
          valueRange = WagePolicyEngine.EMPLOYER_CONTRIBUTION_RANGE.start.toFloat()..WagePolicyEngine.EMPLOYER_CONTRIBUTION_RANGE.endInclusive.toFloat(),
        )

        Text("Mandatory Pension: ${formatOneDecimal(pensionPct)}%", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = pensionPct.toFloat(),
          onValueChange = {
            pensionPct = ((it * 2.0).roundToInt() / 2.0)
              .coerceIn(WagePolicyEngine.MANDATORY_PENSION_RANGE.start, WagePolicyEngine.MANDATORY_PENSION_RANGE.endInclusive)
          },
          valueRange = WagePolicyEngine.MANDATORY_PENSION_RANGE.start.toFloat()..WagePolicyEngine.MANDATORY_PENSION_RANGE.endInclusive.toFloat(),
        )

        Text("Paid Annual Leave: $paidLeaveDays days", style = MaterialTheme.typography.labelLarge)
        Slider(
          value = paidLeaveDays.toFloat(),
          onValueChange = { paidLeaveDays = it.roundToInt().coerceIn(WagePolicyEngine.PAID_LEAVE_DAYS_RANGE) },
          valueRange = WagePolicyEngine.PAID_LEAVE_DAYS_RANGE.first.toFloat()..WagePolicyEngine.PAID_LEAVE_DAYS_RANGE.last.toFloat(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onConfirm(
            existingPolicy?.id,
            selectedRegionId,
            selectedSector,
            monthlyWage,
            overtimeMult,
            maxHours,
            employerPct,
            pensionPct,
            paidLeaveDays,
          )
        },
        enabled = monthlyWage > 0L,
      ) {
        Text(if (existingPolicy != null) "Update Policy" else "Enact Wage Floor")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

// ── Tab 4: Sovereign Treasury & National Budget ─────────────────────────────

/**
 * Displays sovereign treasury revenue streams, public debt & credit rating controls,
 * annual national budget approval status, all 11 department allocations, and 3-year projections.
 */
@Composable
fun TreasuryAndBudgetTab(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val country = snapshot.countryConfig
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors

  val debt = snapshot.governmentDebt?.takeIf { it.countryId == country.id } ?: snapshot.governmentDebt
  val latestRevenue = remember(snapshot.governmentRevenues, country.id) {
    snapshot.governmentRevenues
      .filter { it.countryId == country.id }
      .maxByOrNull { it.fiscalYear }
  }
  val activeBudget = remember(snapshot.governmentBudgets, country.id, snapshot.world.currentDate.year) {
    val countryBudgets = snapshot.governmentBudgets.filter { it.countryId == country.id }
    countryBudgets.firstOrNull { it.fiscalYear == snapshot.world.currentDate.year }
      ?: countryBudgets.maxByOrNull { it.fiscalYear }
  }
  val allocations = remember(snapshot.budgetAllocations, activeBudget) {
    if (activeBudget == null) emptyList()
    else {
      val byDept = snapshot.budgetAllocations
        .filter { it.budgetId == activeBudget.id }
        .associateBy { it.department }
      BudgetDepartment.entries.mapNotNull { dept -> byDept[dept] }
    }
  }
  val budgetEngine = remember { BudgetEngine() }
  val projections = remember(
    snapshot.governmentBudgets,
    snapshot.budgetAllocations,
    snapshot.governmentDebt,
    snapshot.countryState,
    country.id,
  ) {
    budgetEngine.buildMultiYearProjections(snapshot, horizonYears = 3)
  }

  var showIssueDebtDialog by remember { mutableStateOf(false) }
  var showRepayDebtDialog by remember { mutableStateOf(false) }
  var adjustAllocationTarget by remember { mutableStateOf<BudgetAllocation?>(null) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Sovereign Debt & Bond Market Card
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            SectionHeader(
              title = "Sovereign Treasury & Debt",
              trailing = debt?.let { "FY ${it.fiscalYear}" },
            )
          }
          if (debt != null) {
            val ratingColor = when {
              debt.creditRating.startsWith("AAA") || debt.creditRating.startsWith("AA") || debt.creditRating.startsWith("A") ->
                semantic.health
              debt.creditRating.startsWith("BBB") -> semantic.happiness
              else -> MaterialTheme.colorScheme.error
            }
            StatusBadgePill(text = "Rating ${debt.creditRating}", accentColor = ratingColor)
          }
        }
        Spacer(modifier = Modifier.height(10.dp))

        if (debt == null) {
          Text(
            text = "Treasury debt metrics initialize after the first fiscal tick or budget revision.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          ProfileKeyValueRow("Total Public Debt", currency.format(debt.totalPublicDebt))
          ProfileKeyValueRow("Bond Yield / Interest", "${debt.bondYieldPct}% / ${debt.annualInterestRatePct}%")
          ProfileKeyValueRow("Annual Debt Service", currency.format(debt.annualDebtService))
          ProfileKeyValueRow("Deficit This Year", currency.format(debt.deficitThisYear), showDivider = false)

          if (player.isAlive) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = { showIssueDebtDialog = true },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Issue Bonds")
              }
              OutlinedButton(
                onClick = { showRepayDebtDialog = true },
                enabled = !isBusy && debt.totalPublicDebt > 0L,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Repay Debt")
              }
            }
          }
        }
      }
    }

    // Government Revenue (7 Streams)
    item {
      SectionCard {
        SectionHeader(
          title = "Government Revenues (7 Streams)",
          trailing = latestRevenue?.let { "FY ${it.fiscalYear}" },
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (latestRevenue == null) {
          Text(
            text = "Revenue stream breakdown populates upon fiscal settlement.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          val totalRev = latestRevenue.totalRevenue.coerceAtLeast(1L)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(text = "Total Treasury Revenue", style = MaterialTheme.typography.titleMedium)
            CurrencyPill(formattedAmount = currency.format(latestRevenue.totalRevenue))
          }
          Spacer(modifier = Modifier.height(10.dp))
          val streams = listOf(
            "Income Tax" to latestRevenue.incomeTax,
            "Corporate Tax" to latestRevenue.corporateTax,
            "Consumption Tax" to latestRevenue.consumptionTax,
            "Customs Duties" to latestRevenue.customsDuties,
            "SOE Dividends" to latestRevenue.soeDividends,
            "Service Fees" to latestRevenue.serviceFees,
            "Asset Sales" to latestRevenue.assetSales,
          )
          streams.forEachIndexed { idx, (label, amount) ->
            val sharePct = ((amount.toDouble() / totalRev.toDouble()) * 100.0).coerceIn(0.0, 100.0)
            ProfileKeyValueRow(
              label = "$label (${formatOneDecimal(sharePct)}%)",
              value = currency.format(amount),
              showDivider = idx < streams.lastIndex,
            )
          }
        }
      }
    }

    // Annual National Budget Summary + Legislature Approval
    item {
      SectionCard {
        SectionHeader(
          title = "Annual National Budget",
          trailing = activeBudget?.let { "FY ${it.fiscalYear}" },
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (activeBudget == null) {
          Text(
            text = "Annual budget draft initializes automatically when fiscal operations begin.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          val isSurplus = activeBudget.surplusOrDeficit >= 0L
          val balanceColor = if (isSurplus) semantic.health else MaterialTheme.colorScheme.error
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            StatusBadgePill(text = activeBudget.status, accentColor = statusAccentColor(activeBudget.status))
            StatusBadgePill(
              text = if (activeBudget.approvedByLegislature) "Legislature Approved" else "Pending Legislature Vote",
              accentColor = if (activeBudget.approvedByLegislature) semantic.health else semantic.happiness,
            )
            StatusBadgePill(
              text = "${if (isSurplus) "Surplus" else "Deficit"} ${currency.format(activeBudget.surplusOrDeficit)}",
              accentColor = balanceColor,
            )
          }
          Spacer(modifier = Modifier.height(10.dp))
          ProfileKeyValueRow("Projected Revenue", currency.format(activeBudget.projectedRevenue))
          ProfileKeyValueRow("Actual Revenue Collected", currency.format(activeBudget.actualRevenue))
          ProfileKeyValueRow("Approved Expenditure Cap", currency.format(activeBudget.approvedExpenditureCap))
          ProfileKeyValueRow("Actual Expenditure Spent", currency.format(activeBudget.actualExpenditure), showDivider = false)

          if (activeBudget.multiYearProjectionNote.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = activeBudget.multiYearProjectionNote,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          val needsLegislatureApproval = !activeBudget.approvedByLegislature ||
            activeBudget.status.equals("DRAFT", ignoreCase = true) ||
            activeBudget.status.equals("PROPOSED", ignoreCase = true)

          if (player.isAlive && needsLegislatureApproval) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
              onClick = { callbacks.onApproveBudget() },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(containerColor = semantic.health),
            ) {
              Text("Legislature Approval Vote")
            }
          }
        }
      }
    }

    // 11 Budget Department Allocations
    if (allocations.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Department Allocations (11 Ministries)",
          trailing = "${allocations.size} depts",
        )
      }
      items(allocations, key = { "bdept_${it.id}_${it.department.name}" }) { alloc ->
        val pctSpent = if (alloc.allocatedAmount > 0L) {
          ((alloc.spentAmount.toDouble() / alloc.allocatedAmount.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
        } else {
          0
        }
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = alloc.department.label, style = MaterialTheme.typography.titleSmall)
              Text(
                text = "Budget Share ${formatOneDecimal(alloc.multiYearTargetPct)}% • Remaining ${currency.format(alloc.remainingBudget)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = currency.format(alloc.allocatedAmount))
          }
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar(
            label = "Spent ${currency.format(alloc.spentAmount)} / ${currency.format(alloc.allocatedAmount)}",
            value = pctSpent,
            accentColor = if (pctSpent >= 90) semantic.happiness else MaterialTheme.colorScheme.primary,
          )
          if (player.isAlive) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
              onClick = { adjustAllocationTarget = alloc },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Adjust Allocation")
            }
          }
        }
      }
    }

    // 3-Year Budget Projections Summary
    if (projections.isNotEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(title = "3-Year Fiscal Projections", trailing = "Macro Trend")
          Spacer(modifier = Modifier.height(8.dp))
          projections.forEachIndexed { idx, proj ->
            if (idx > 0) {
              HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
              )
            }
            val balColor = if (proj.projectedDeficitOrSurplus >= 0L) semantic.health else MaterialTheme.colorScheme.error
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(text = "FY ${proj.fiscalYear}", style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${if (proj.projectedDeficitOrSurplus >= 0L) "+" else ""}${currency.format(proj.projectedDeficitOrSurplus)}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = balColor,
              )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "Rev ${currency.format(proj.projectedRevenue)} • Exp ${currency.format(proj.projectedExpenditure)} • Est Debt ${currency.format(proj.projectedDebt)}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  // Issue Bonds Dialog
  if (showIssueDebtDialog) {
    IssueBondsDialog(
      country = country,
      currentDebt = debt?.totalPublicDebt ?: 0L,
      onConfirm = { amount, purpose ->
        showIssueDebtDialog = false
        callbacks.onIssueDebt(amount, purpose)
      },
      onDismiss = { showIssueDebtDialog = false },
    )
  }

  // Repay Debt Dialog
  if (showRepayDebtDialog && debt != null && debt.totalPublicDebt > 0L) {
    val maxRepay = debt.totalPublicDebt.coerceAtLeast(1L)
    val minRepay = minOf(localizedUsd(1_000_000L, country), maxRepay).coerceAtLeast(1L)
    AmountSelectionDialog(
      title = "Repay Sovereign Debt",
      subtitle = "Outstanding Public Debt: ${currency.format(debt.totalPublicDebt)} • Rating ${debt.creditRating} (${debt.bondYieldPct}% yield)",
      confirmLabel = "Repay Principal",
      currency = currency,
      minAmount = minRepay,
      maxAmount = maxRepay,
      initialAmount = minOf(maxRepay, (maxRepay * 0.10).toLong().coerceAtLeast(minRepay)),
      onConfirm = { amt ->
        showRepayDebtDialog = false
        callbacks.onRepayDebt(amt)
      },
      onDismiss = { showRepayDebtDialog = false },
    )
  }

  // Adjust Budget Allocation Dialog
  adjustAllocationTarget?.let { alloc ->
    val minAlloc = alloc.spentAmount.coerceAtLeast(1L)
    val capBase = activeBudget?.approvedExpenditureCap ?: alloc.allocatedAmount
    val maxAlloc = maxOf(capBase, alloc.allocatedAmount * 3L, minAlloc + localizedUsd(5_000_000L, country))
    AmountSelectionDialog(
      title = "Adjust ${alloc.department.label}",
      subtitle = "Current: ${currency.format(alloc.allocatedAmount)} • Already Spent: ${currency.format(alloc.spentAmount)}",
      confirmLabel = "Save Allocation",
      currency = currency,
      minAmount = minAlloc,
      maxAmount = maxAlloc,
      initialAmount = alloc.allocatedAmount.coerceIn(minAlloc, maxAlloc),
      onConfirm = { newAmt ->
        adjustAllocationTarget = null
        callbacks.onAllocateBudget(alloc.department, newAmt)
      },
      onDismiss = { adjustAllocationTarget = null },
    )
  }
}

@Composable
private fun IssueBondsDialog(
  country: CountryConfig,
  currentDebt: Long,
  onConfirm: (Long, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val currency = country.currency
  val minIssue = localizedUsd(5_000_000L, country)
  val maxIssue = maxOf(minIssue * 200L, (currentDebt / 2L).coerceAtLeast(minIssue * 20L))
  val purposes = remember {
    listOf(
      "Infrastructure & Rail",
      "Healthcare & Hospitals",
      "Education & Research",
      "SOE Capital Support",
      "General Treasury Liquidity",
    )
  }
  var purpose by remember { mutableStateOf(purposes.first()) }
  var amountText by remember { mutableStateOf((minIssue * 5L).coerceIn(minIssue, maxIssue).toString()) }
  val parsed = amountText.toLongOrNull()?.coerceIn(minIssue, maxIssue) ?: minIssue

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Issue Sovereign Bonds", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = "Appropriates proceeds to the matching ministry budget cap and updates sovereign bond yield & credit rating.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("Appropriation Purpose", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          purposes.forEach { p ->
            FilterChip(
              selected = purpose == p,
              onClick = { purpose = p },
              label = { Text(p) },
            )
          }
        }
        Text(
          text = "Issuance Amount: ${currency.format(parsed)}",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
        )
        if (maxIssue > minIssue) {
          Slider(
            value = parsed.toFloat(),
            onValueChange = { amountText = it.toLong().coerceIn(minIssue, maxIssue).toString() },
            valueRange = minIssue.toFloat()..maxIssue.toFloat(),
          )
        }
        OutlinedTextField(
          value = amountText,
          onValueChange = { next ->
            if (next.all { it.isDigit() } && next.length <= 15) amountText = next
          },
          label = { Text("Exact Issuance (${currency.code})") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(parsed, purpose) },
        enabled = parsed in minIssue..maxIssue && purpose.isNotBlank(),
      ) {
        Text("Issue Bonds")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
