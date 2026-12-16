package com.lifeverse.ui.screens.politics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.CampaignActionType
import com.lifeverse.core.engine.PoliticsGovernanceEngine
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.GovernmentGovernanceRule
import com.lifeverse.core.model.PoliticalLevel
import com.lifeverse.core.model.PoliticalOfficeConfig
import com.lifeverse.ui.components.ConfirmActionDialog
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// ── Shared Package Helpers for Politics UI ──────────────────────────────────

internal fun formatOneDecimal(value: Double): String {
  val tenths = (value * 10.0).roundToLong()
  val whole = tenths / 10L
  val frac = abs(tenths % 10L)
  return "$whole.$frac"
}

internal fun formatSignedPct(value: Double): String =
  if (value >= 0.0) "+${formatOneDecimal(value)}%" else "${formatOneDecimal(value)}%"

internal fun formatCleanPct(value: Double): String {
  val rounded = (value * 10.0).roundToLong()
  return if (rounded % 10L == 0L) "${rounded / 10L}%" else "${formatOneDecimal(value)}%"
}

internal fun localizedUsd(usdAmount: Long, country: CountryConfig): Long {
  val raw = usdAmount * country.currency.usdExchangeRate.coerceAtLeast(0.5)
  return ((raw / 50.0).roundToLong() * 50L).coerceAtLeast(50L)
}

internal fun governanceRuleFor(snapshot: GameSnapshot): GovernmentGovernanceRule? =
  snapshot.governanceRules.firstOrNull { it.countryId == snapshot.countryConfig.id }
    ?: snapshot.governanceRules.firstOrNull()

internal fun heldOfficeFor(snapshot: GameSnapshot): PoliticalOfficeConfig? {
  val officeId = snapshot.politicalProfile.currentOfficeId ?: return null
  return snapshot.countryConfig.politicalOffices.firstOrNull { it.id == officeId }
}

@Composable
internal fun statusAccentColor(status: String): Color {
  val semantic = MaterialTheme.lifeverseColors
  return when (status.uppercase()) {
    "PASSED", "APPROVED", "APPROVED_DIRECT", "ENACTED", "ACTIVE", "COMPLETED" -> semantic.health
    "PENDING_COMMISSION", "PROPOSED", "DRAFT", "CAMPAIGNING", "RESTRUCTURING", "REVISED" -> semantic.happiness
    "REJECTED", "REJECTED_CONFLICT", "CLOSED" -> MaterialTheme.colorScheme.error
    "PRIVATIZED" -> semantic.politicsGold
    else -> MaterialTheme.colorScheme.primary
  }
}

@Composable
internal fun InfoCalloutBox(
  message: String,
  accent: Color,
  isWarning: Boolean = false,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    color = accent.copy(alpha = 0.10f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
  ) {
    Row(
      modifier = Modifier.padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = if (isWarning) Icons.Filled.Warning else Icons.Filled.Info,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(16.dp),
      )
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.weight(1f),
      )
    }
  }
}

// ── Tab 2: Campaigns & Laws ─────────────────────────────────────────────────

/**
 * Displays active election campaigns, campaign trail actions, executive appointment paths,
 * legislature bill sponsorship/voting history, and recent election outcomes.
 */
@Composable
fun CampaignsAndLawsTab(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val political = snapshot.politicalProfile
  val country = snapshot.countryConfig
  val currency = country.currency
  val age = player.ageAt(snapshot.world.currentDate)
  val semantic = MaterialTheme.lifeverseColors
  val governanceEngine = remember { PoliticsGovernanceEngine() }
  val heldOffice = remember(snapshot) { governanceEngine.getHeldOfficeConfig(snapshot) }
  val activeCampaign = snapshot.activeCampaign

  val electedOffices = remember(country) { country.politicalOffices.filter { it.requiresElection } }
  val appointedOffices = remember(country) { country.politicalOffices.filter { !it.requiresElection } }
  val countryBills = remember(snapshot.bills, country.id) {
    snapshot.bills.filter { it.countryId == country.id }.sortedByDescending { it.id }
  }
  val countryElections = remember(snapshot.elections, country.id) {
    snapshot.elections.filter { it.countryId == country.id }.sortedByDescending { it.electionYear }
  }

  var showLaunchCampaignDialog by remember { mutableStateOf(false) }
  var showAppointmentDialog by remember { mutableStateOf(false) }
  var showStepDownDialog by remember { mutableStateOf(false) }
  var showProposeBillDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Current Constitutional Office & Executive Appointment Card
    item {
      SectionCard {
        SectionHeader(
          title = "Public Office & Appointments",
          trailing = heldOffice?.level?.label ?: "Citizen",
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (heldOffice != null) {
          Text(text = heldOffice.title, style = MaterialTheme.typography.titleLarge)
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Term ${political.officeStartYear ?: snapshot.world.currentDate.year}–" +
              "${political.officeTermEndYear ?: (snapshot.world.currentDate.year + heldOffice.termYears)} • " +
              "Salary ${currency.formatExact(heldOffice.annualSalary)}/yr",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Text(
            text = "Currently Out of Public Office",
            style = MaterialTheme.typography.titleMedium,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Run in an election campaign below or pursue an executive/parliamentary appointment.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        if (player.isAlive) {
          Spacer(modifier = Modifier.height(12.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (appointedOffices.isNotEmpty()) {
              OutlinedButton(
                onClick = { showAppointmentDialog = true },
                enabled = !isBusy && age >= country.votingAge,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Seek Appointment")
              }
            }
            if (heldOffice != null) {
              OutlinedButton(
                onClick = { showStepDownDialog = true },
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
              ) {
                Text("Step Down")
              }
            }
          }
        }
      }
    }

    // Active Election Campaign OR Launch Campaign CTA
    item {
      if (activeCampaign != null) {
        val campaignCandidates = snapshot.electionCandidates
          .filter { it.electionId == activeCampaign.electionId }
          .sortedByDescending { it.pollSharePct }

        SectionCard(
          containerColor = semantic.politicsCrimson.copy(alpha = 0.05f),
          borderColor = semantic.politicsCrimson.copy(alpha = 0.38f),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              StatusBadgePill(
                text = "ACTIVE CAMPAIGN • ${activeCampaign.electionYear}",
                accentColor = semantic.politicsCrimson,
              )
              Spacer(modifier = Modifier.height(6.dp))
              Text(text = activeCampaign.targetOfficeTitle, style = MaterialTheme.typography.titleLarge)
              Text(
                text = "\"${activeCampaign.slogan}\"",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(
              formattedAmount = currency.format(activeCampaign.campaignBudget),
              label = "Chest",
            )
          }

          Spacer(modifier = Modifier.height(12.dp))
          StatProgressBar(
            label = "Polling Share (${formatOneDecimal(activeCampaign.pollSharePct)}%)",
            value = activeCampaign.pollSharePct.roundToInt(),
            accentColor = semantic.politicsCrimson,
          )
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Debate Score", activeCampaign.debateScore, MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Media Coverage", activeCampaign.mediaCoverage, semantic.happinessSky)
          Spacer(modifier = Modifier.height(8.dp))
          ProfileKeyValueRow("Active Volunteers", "${activeCampaign.volunteersCount} organizers", showDivider = false)

          if (campaignCandidates.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))
            Text("TRACKED POLLING FIELD", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(6.dp))
            campaignCandidates.forEach { cand ->
              val partyCode = cand.partyId?.let { pid ->
                snapshot.parties.firstOrNull { it.id == pid }?.shortCode
              } ?: "IND"
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "${cand.candidateName} ($partyCode)",
                  style = MaterialTheme.typography.bodySmall,
                  fontWeight = if (cand.characterId == player.id) FontWeight.Bold else FontWeight.Normal,
                  color = if (cand.characterId == player.id) semantic.politicsCrimson else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "${formatOneDecimal(cand.pollSharePct)}%",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }

          if (player.isAlive) {
            Spacer(modifier = Modifier.height(12.dp))
            Text("CAMPAIGN TRAIL ACTIONS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              CampaignActionType.entries.forEach { action ->
                val cost = governanceEngine.getLocalizedCampaignActionCost(action, country)
                val affordable = activeCampaign.campaignBudget >= cost || player.cash >= cost
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = affordable && !isBusy) {
                      callbacks.onRunCampaignActivity(action)
                    },
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.surfaceContainerLowest,
                  border = BorderStroke(1.dp, semantic.politicsCrimson.copy(alpha = 0.25f)),
                ) {
                  Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(text = action.label, style = MaterialTheme.typography.titleSmall)
                      Text(
                        text = if (activeCampaign.campaignBudget >= cost) "Paid from campaign war chest" else "Paid from personal cash",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    Text(
                      text = currency.format(cost),
                      style = MaterialTheme.typography.labelMedium,
                      color = if (affordable) semantic.politicsCrimson else MaterialTheme.colorScheme.error,
                    )
                  }
                }
              }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
              onClick = { callbacks.onResolveElection() },
              enabled = !isBusy,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(containerColor = semantic.politicsCrimson),
            ) {
              Text("Resolve Election Day Vote")
            }
          }
        }
      } else {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(title = "Electoral Campaigns", trailing = "Year ${snapshot.countryState.nextElectionYear} Next")
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = if (age >= country.votingAge) {
              "Launch a formal election campaign for local, regional, or national office."
            } else {
              "Eligibility to file electoral candidacy begins at age ${country.votingAge}."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (player.isAlive && electedOffices.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
              onClick = { showLaunchCampaignDialog = true },
              enabled = !isBusy && age >= country.votingAge,
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(containerColor = semantic.politicsCrimson),
            ) {
              Text("Launch Election Campaign")
            }
          }
        }
      }
    }

    // Legislature Bills Section
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            SectionHeader(
              title = "${country.legislatureName} Bills",
              trailing = "${countryBills.size} total",
            )
          }
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (player.isAlive) {
          Button(
            onClick = { showProposeBillDialog = true },
            enabled = !isBusy && heldOffice != null,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Text(
              if (heldOffice != null) "Propose & Vote Bill"
              else "Hold Office to Sponsor Bills"
            )
          }
        }
      }
    }

    if (countryBills.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No bills voted in ${country.legislatureName} yet. Once in public office, sponsor legislation to shape taxes, welfare, labor, and infrastructure.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(countryBills, key = { "bill_${it.id}" }) { bill ->
        val statusColor = statusAccentColor(bill.status)
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = bill.title, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${bill.category} • Year ${bill.proposedYear}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(text = bill.status, accentColor = statusColor)
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = bill.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "Vote: ${bill.votesFor} For – ${bill.votesAgainst} Against",
              style = MaterialTheme.typography.labelMedium,
              color = statusColor,
            )
            Text(
              text = "Fiscal ${currency.format(bill.fiscalImpact)} • Approval ${if (bill.approvalImpact >= 0) "+${bill.approvalImpact}" else bill.approvalImpact}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // Recent Elections History
    if (countryElections.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Recent Elections",
          trailing = "${countryElections.size} recorded",
        )
      }
      items(countryElections, key = { "elec_${it.id}" }) { election ->
        val officeTitle = country.politicalOffices.firstOrNull { it.id == election.officeTypeId }?.title
          ?: election.officeTypeId
        val candidates = snapshot.electionCandidates
          .filter { it.electionId == election.id }
          .sortedByDescending { it.votesReceived }
        val winner = candidates.firstOrNull { it.isWinner }

        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "$officeTitle (${election.electionYear})", style = MaterialTheme.typography.titleMedium)
              if (election.turnoutPct > 0.0) {
                Text(
                  text = "Turnout ${formatOneDecimal(election.turnoutPct)}%" +
                    (election.coalitionFormed?.let { " • $it" } ?: ""),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            StatusBadgePill(text = election.status, accentColor = statusAccentColor(election.status))
          }
          if (winner != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = "Winner: ${winner.candidateName} (${formatOneDecimal(winner.pollSharePct)}% share)",
              style = MaterialTheme.typography.labelMedium,
              color = semantic.health,
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  // Launch Election Campaign Dialog
  if (showLaunchCampaignDialog && electedOffices.isNotEmpty()) {
    LaunchCampaignDialog(
      snapshot = snapshot,
      electedOffices = electedOffices,
      governanceEngine = governanceEngine,
      onConfirm = { officeId, slogan, budget ->
        showLaunchCampaignDialog = false
        callbacks.onStartCampaign(officeId, slogan, budget)
      },
      onDismiss = { showLaunchCampaignDialog = false },
    )
  }

  // Seek Executive Appointment Dialog
  if (showAppointmentDialog && appointedOffices.isNotEmpty()) {
    SeekAppointmentDialog(
      snapshot = snapshot,
      appointedOffices = appointedOffices,
      heldOffice = heldOffice,
      onSelectOffice = { officeId ->
        showAppointmentDialog = false
        callbacks.onSeekAppointment(officeId)
      },
      onDismiss = { showAppointmentDialog = false },
    )
  }

  // Step Down Confirmation
  if (showStepDownDialog && heldOffice != null) {
    ConfirmActionDialog(
      title = "Step Down as ${heldOffice.title}?",
      message = "Resign from ${heldOffice.title} in ${country.name}? Your party membership and private career remain intact.",
      confirmLabel = "Step Down",
      isDestructive = true,
      onConfirm = {
        showStepDownDialog = false
        callbacks.onStepDownOffice()
      },
      onDismiss = { showStepDownDialog = false },
    )
  }

  // Propose & Vote Bill Dialog
  if (showProposeBillDialog) {
    ProposeBillDialog(
      country = country,
      onConfirm = { title, category, fiscalImpact, approvalImpact, summary ->
        showProposeBillDialog = false
        callbacks.onProposeBill(title, category, fiscalImpact, approvalImpact, summary)
      },
      onDismiss = { showProposeBillDialog = false },
    )
  }
}

@Composable
private fun LaunchCampaignDialog(
  snapshot: GameSnapshot,
  electedOffices: List<PoliticalOfficeConfig>,
  governanceEngine: PoliticsGovernanceEngine,
  onConfirm: (String, String, Long) -> Unit,
  onDismiss: () -> Unit,
) {
  val country = snapshot.countryConfig
  val currency = country.currency
  val age = snapshot.player.ageAt(snapshot.world.currentDate)

  var selectedOffice by remember(electedOffices) {
    mutableStateOf(
      electedOffices.firstOrNull { age >= it.minAge } ?: electedOffices.first()
    )
  }
  var slogan by remember { mutableStateOf("Jobs, Accountability & Growth") }
  val minBudget = remember(selectedOffice, country) {
    governanceEngine.getMinCampaignBudgetLocal(selectedOffice.level, country)
  }
  val maxBudget = remember(minBudget, snapshot.player.cash) {
    maxOf(minBudget * 6L, snapshot.player.cash).coerceAtLeast(minBudget)
  }
  var budget by remember(selectedOffice, minBudget, maxBudget) {
    mutableLongStateOf(minBudget.coerceAtMost(maxBudget))
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Launch Election Campaign", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Target Elected Office", style = MaterialTheme.typography.labelMedium)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          electedOffices.forEach { office ->
            val selected = office.id == selectedOffice.id
            val officeMin = governanceEngine.getMinCampaignBudgetLocal(office.level, country)
            val ageOk = age >= office.minAge
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { selectedOffice = office },
              shape = RoundedCornerShape(10.dp),
              color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
              else MaterialTheme.colorScheme.surfaceContainerLow,
              border = BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
              ),
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text(text = office.title, style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "${office.level.label} • Min Age ${office.minAge}${if (!ageOk) " (Locked)" else ""} • Min ${currency.format(officeMin)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (ageOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }

        OutlinedTextField(
          value = slogan,
          onValueChange = { if (it.length <= 64) slogan = it },
          label = { Text("Campaign Slogan") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Text(
          text = "Campaign Budget: ${currency.formatExact(budget)}",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
        )
        if (maxBudget > minBudget) {
          Slider(
            value = budget.coerceIn(minBudget, maxBudget).toFloat(),
            onValueChange = { budget = it.toLong().coerceIn(minBudget, maxBudget) },
            valueRange = minBudget.toFloat()..maxBudget.toFloat(),
          )
        }
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(minBudget, (minBudget * 2L).coerceAtMost(maxBudget), (minBudget * 4L).coerceAtMost(maxBudget))
            .distinct()
            .forEach { preset ->
              FilterChip(
                selected = budget == preset,
                onClick = { budget = preset },
                label = { Text(currency.format(preset)) },
              )
            }
        }
        Text(
          text = "Personal Cash: ${currency.formatExact(snapshot.player.cash)} • Min Required: ${currency.formatExact(minBudget)}",
          style = MaterialTheme.typography.labelSmall,
          color = if (snapshot.player.cash >= budget) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(selectedOffice.id, slogan.trim().ifBlank { "Progress Together" }, budget) },
        enabled = slogan.isNotBlank() && snapshot.player.cash >= budget && budget >= minBudget,
      ) {
        Text("File Candidacy")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun SeekAppointmentDialog(
  snapshot: GameSnapshot,
  appointedOffices: List<PoliticalOfficeConfig>,
  heldOffice: PoliticalOfficeConfig?,
  onSelectOffice: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  val age = snapshot.player.ageAt(snapshot.world.currentDate)
  val politics = snapshot.politicalProfile
  val currency = snapshot.countryConfig.currency

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Executive & Parliamentary Appointments", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "Appointed cabinet and leadership offices evaluate legislative standing, Influence (30+), and Connections (25+).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        appointedOffices.forEach { office ->
          val ageOk = age >= maxOf(snapshot.countryConfig.votingAge, office.minAge)
          val seatOk = !office.requiresLegislatureSeat ||
            (heldOffice != null && heldOffice.level.tierRank >= PoliticalLevel.NATIONAL_LEGISLATURE.tierRank) ||
            (office.level == PoliticalLevel.REGIONAL && heldOffice?.level == PoliticalLevel.REGIONAL)
          val statsOk = politics.politicalInfluence >= 30 && politics.politicalConnections >= 25
          val unlocked = ageOk && seatOk && statsOk

          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .clickable(enabled = unlocked) { onSelectOffice(office.id) },
            shape = RoundedCornerShape(12.dp),
            color = if (unlocked) MaterialTheme.colorScheme.surfaceContainerLow
            else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f),
            border = BorderStroke(
              1.dp,
              if (unlocked) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
              else MaterialTheme.colorScheme.outlineVariant,
            ),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              if (!unlocked) {
                Icon(
                  imageVector = Icons.Filled.Lock,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(18.dp),
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(text = office.title, style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "${office.level.label} • ${currency.format(office.annualSalary)}/yr",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
                val reqs = buildList {
                  if (!ageOk) add("Age ${maxOf(snapshot.countryConfig.votingAge, office.minAge)}+")
                  if (!seatOk) add("Legislature Seat")
                  if (!statsOk) add("Influence 30+, Connections 25+")
                }
                if (reqs.isNotEmpty()) {
                  Text(
                    text = "Requires: ${reqs.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    },
  )
}

@Composable
private fun ProposeBillDialog(
  country: CountryConfig,
  onConfirm: (String, String, Long, Int, String) -> Unit,
  onDismiss: () -> Unit,
) {
  val categories = remember {
    listOf(
      "Economy & Tax",
      "Healthcare & Education",
      "Labor & Wage",
      "Climate & Energy",
      "Infrastructure",
      "Defense & Justice",
    )
  }
  val currency = country.currency
  val scaleUnit = localizedUsd(1_000_000L, country)

  var title by remember { mutableStateOf("National Productivity & Infrastructure Act") }
  var category by remember { mutableStateOf(categories.first()) }
  var isRevenuePositive by remember { mutableStateOf(false) }
  var fiscalMillions by remember { mutableIntStateOf(25) }
  var approvalImpact by remember { mutableIntStateOf(2) }
  var summary by remember { mutableStateOf("Targeted investment in public modernization, skills, and regional growth.") }

  val signedFiscalImpact = (fiscalMillions.toLong() * scaleUnit) * (if (isRevenuePositive) 1L else -1L)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Propose & Vote Bill", style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = title,
          onValueChange = { if (it.length <= 72) title = it },
          label = { Text("Bill Title") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Text("Legislative Policy Domain", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          categories.forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = { category = cat },
              label = { Text(cat) },
            )
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
            selected = !isRevenuePositive,
            onClick = { isRevenuePositive = false },
            label = { Text("Public Outlay (-)") },
          )
          FilterChip(
            selected = isRevenuePositive,
            onClick = { isRevenuePositive = true },
            label = { Text("Revenue Raise (+)") },
          )
        }

        Text(
          text = "Projected Fiscal Impact: ${currency.format(signedFiscalImpact)}",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
        Slider(
          value = fiscalMillions.toFloat(),
          onValueChange = { fiscalMillions = it.roundToInt().coerceIn(0, 250) },
          valueRange = 0f..250f,
        )

        Text(
          text = "Public Approval Shift: ${if (approvalImpact >= 0) "+$approvalImpact" else approvalImpact}",
          style = MaterialTheme.typography.labelMedium,
        )
        Slider(
          value = approvalImpact.toFloat(),
          onValueChange = { approvalImpact = it.roundToInt().coerceIn(-5, 8) },
          valueRange = -5f..8f,
        )

        OutlinedTextField(
          value = summary,
          onValueChange = { if (it.length <= 180) summary = it },
          label = { Text("Bill Summary") },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onConfirm(
            title.trim(),
            category,
            signedFiscalImpact,
            approvalImpact,
            summary.trim(),
          )
        },
        enabled = title.isNotBlank() && summary.isNotBlank(),
      ) {
        Text("Call Floor Vote")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}
