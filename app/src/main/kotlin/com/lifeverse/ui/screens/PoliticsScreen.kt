package com.lifeverse.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.CivicPoliticalAction
import com.lifeverse.core.model.ActivityCategory
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.ui.components.AmountSelectionDialog
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.politics.CampaignsAndLawsTab
import com.lifeverse.ui.screens.politics.EnterprisesTab
import com.lifeverse.ui.screens.politics.PolicyAndTransitionsTab
import com.lifeverse.ui.screens.politics.PoliticsCallbacks
import com.lifeverse.ui.screens.politics.TreasuryAndBudgetTab
import com.lifeverse.ui.screens.politics.WagesAndPayTab
import com.lifeverse.ui.screens.politics.localizedUsd
import com.lifeverse.ui.theme.lifeverseColors

private enum class PoliticsHubTab(val label: String) {
  OVERVIEW("\uD83C\uDFDB\uFE0F Overview"),
  CAMPAIGNS_LAWS("\uD83D\uDDF3\uFE0F Campaigns"),
  WAGES_PAY("\uD83D\uDCBC Wages"),
  TREASURY_BUDGET("\uD83C\uDFE6 Treasury"),
  ENTERPRISES("\uD83C\uDFED State Firms"),
  POLICY_TRANSITIONS("\u2696\uFE0F Policy"),
}

/**
 * Stage 4 Political Economy & Governance Hub organized across 6 focused portrait tabs:
 * Overview, Campaigns & Laws, Wages & Pay, Treasury & Budget, Enterprises, and Policy & Transitions.
 */
@Composable
fun PoliticsScreen(
  snapshot: GameSnapshot,
  availableActivities: List<ActivityDefinition>,
  isBusy: Boolean,
  onPerformActivity: (ActivityDefinition) -> Unit,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember { mutableStateOf(PoliticsHubTab.OVERVIEW) }

  Column(modifier = modifier.fillMaxSize()) {
    // Compact scrollable pill bar across the 6 political economy tabs
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      PoliticsHubTab.entries.forEach { tab ->
        val selected = tab == selectedTab
        Surface(
          modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable { selectedTab = tab },
          shape = RoundedCornerShape(999.dp),
          color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
          border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
          ),
        ) {
          Text(
            text = tab.label,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))

    when (selectedTab) {
      PoliticsHubTab.OVERVIEW -> PoliticsOverviewTab(
        snapshot = snapshot,
        availableActivities = availableActivities,
        isBusy = isBusy,
        onPerformActivity = onPerformActivity,
        callbacks = callbacks,
        modifier = Modifier.weight(1f),
      )

      PoliticsHubTab.CAMPAIGNS_LAWS -> CampaignsAndLawsTab(
        snapshot = snapshot,
        isBusy = isBusy,
        callbacks = callbacks,
        modifier = Modifier.weight(1f),
      )

      PoliticsHubTab.WAGES_PAY -> WagesAndPayTab(
        snapshot = snapshot,
        isBusy = isBusy,
        callbacks = callbacks,
        modifier = Modifier.weight(1f),
      )

      PoliticsHubTab.TREASURY_BUDGET -> TreasuryAndBudgetTab(
        snapshot = snapshot,
        isBusy = isBusy,
        callbacks = callbacks,
        modifier = Modifier.weight(1f),
      )

      PoliticsHubTab.ENTERPRISES -> EnterprisesTab(
        snapshot = snapshot,
        isBusy = isBusy,
        callbacks = callbacks,
        modifier = Modifier.weight(1f),
      )

      PoliticsHubTab.POLICY_TRANSITIONS -> PolicyAndTransitionsTab(
        snapshot = snapshot,
        isBusy = isBusy,
        callbacks = callbacks,
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
private fun PoliticsOverviewTab(
  snapshot: GameSnapshot,
  availableActivities: List<ActivityDefinition>,
  isBusy: Boolean,
  onPerformActivity: (ActivityDefinition) -> Unit,
  callbacks: PoliticsCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val political = snapshot.politicalProfile
  val country = snapshot.countryConfig
  val currency = country.currency
  val countryState = snapshot.countryState
  val age = player.ageAt(snapshot.world.currentDate)
  val semantic = MaterialTheme.lifeverseColors

  val countryParties = remember(snapshot.parties, country.id) {
    snapshot.parties.filter { it.countryId == country.id }.ifEmpty { snapshot.parties }
  }
  val rulingParty = remember(countryParties, countryState.rulingPartyId) {
    countryParties.firstOrNull { it.id == countryState.rulingPartyId || it.isRuling }
  }
  val playerParty = remember(countryParties, political.partyId) {
    political.partyId?.let { pid -> countryParties.firstOrNull { it.id == pid } }
  }
  val civicActivities = remember(availableActivities) {
    availableActivities.filter { it.category == ActivityCategory.CIVIC }
  }

  var showDonationDialog by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Constitutional System & Ruling Government Card
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "${country.flagEmoji} ${country.name.uppercase()} CONSTITUTION",
              style = MaterialTheme.typography.labelSmall,
              color = semantic.politicsCrimson,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = country.systemName,
              style = MaterialTheme.typography.titleLarge,
            )
            Text(
              text = country.legislatureName,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusBadgePill(
            text = if (age >= country.votingAge) "Voter Eligible (${country.votingAge}+)" else "Vote at ${country.votingAge}",
            accentColor = if (age >= country.votingAge) semantic.health else semantic.happiness,
          )
        }

        Spacer(modifier = Modifier.height(12.dp))
        StatProgressBar(
          label = "Government Approval (${rulingParty?.shortCode ?: "Incumbent"})",
          value = countryState.governmentApproval,
          accentColor = semantic.politicsCrimson,
        )
        Spacer(modifier = Modifier.height(10.dp))
        ProfileKeyValueRow("Ruling Party", rulingParty?.name ?: "Coalition Government")
        ProfileKeyValueRow("Your Party", playerParty?.let { "${it.name} (${it.shortCode})" } ?: "Independent")
        ProfileKeyValueRow("Next Election", "Year ${countryState.nextElectionYear} (Every ${country.electionCycleYears} yrs)")
        ProfileKeyValueRow(
          "Your Political Status",
          political.currentOfficeTitle ?: if (political.isActiveInPolitics) "Active Civic Figure" else "Private Citizen",
          showDivider = false,
        )
      }
    }

    // All 8 Political Attributes
    item {
      SectionCard {
        SectionHeader(
          title = "Political Profile (8 Attributes)",
          trailing = if (political.isPartyLeader) "Party Leader" else null,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          StatProgressBar("Political Influence", political.politicalInfluence, semantic.politicsCrimson)
          StatProgressBar("Public Trust", political.publicTrust, semantic.health)
          StatProgressBar("Political Reputation", political.politicalReputation, semantic.reputation)
          StatProgressBar("Party Loyalty", political.partyLoyalty, MaterialTheme.colorScheme.primary)
          StatProgressBar("Public Approval", political.publicApproval, semantic.happinessSky)
          StatProgressBar("Connections", political.politicalConnections, semantic.politicsGold)
          StatProgressBar("Political XP", political.politicalExperience, semantic.wealth)
          StatProgressBar("Campaign XP", political.campaignExperience, semantic.happiness)
        }
      }
    }

    // Playable Civic & Grassroots Actions
    if (player.isAlive) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(title = "Civic & Grassroots Actions")
          Spacer(modifier = Modifier.height(8.dp))
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CivicPoliticalAction.entries.forEach { civicAction ->
              val reqAge = if (civicAction == CivicPoliticalAction.VOLUNTEER) 16 else country.votingAge
              val ageOk = age >= reqAge
              val cost = when (civicAction) {
                CivicPoliticalAction.ORGANIZE_RALLY -> localizedUsd(350L, country)
                CivicPoliticalAction.NETWORK_LEADERS -> localizedUsd(200L, country)
                else -> 0L
              }
              val isLeadershipBlocked = civicAction == CivicPoliticalAction.RUN_FOR_PARTY_LEADER &&
                (playerParty == null || political.isPartyLeader)
              val affordable = player.cash >= cost
              val enabled = !isBusy && ageOk && affordable && !isLeadershipBlocked

              val subtitle = when (civicAction) {
                CivicPoliticalAction.VOLUNTEER -> "Free (Age 16+) • +Public Trust, +Influence, +XP"
                CivicPoliticalAction.DONATE -> "Choose amount • +Connections, +Party Loyalty & Treasury"
                CivicPoliticalAction.ORGANIZE_RALLY -> "+Influence, +Approval, +Charisma • Rally permit cost"
                CivicPoliticalAction.NETWORK_LEADERS -> "+Connections, +Influence, +Sociability"
                CivicPoliticalAction.RUN_FOR_PARTY_LEADER -> when {
                  playerParty == null -> "Join a party first to challenge for leadership"
                  political.isPartyLeader -> "You already lead ${playerParty.shortCode}"
                  else -> "Requires Loyalty 35+ & strong standing inside ${playerParty.shortCode}"
                }
              }

              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable(enabled = enabled) {
                    if (civicAction == CivicPoliticalAction.DONATE) {
                      showDonationDialog = true
                    } else {
                      callbacks.onPerformCivicAction(civicAction, 0L)
                    }
                  },
                shape = RoundedCornerShape(12.dp),
                color = if (enabled) MaterialTheme.colorScheme.surfaceContainerLowest
                else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f),
                border = BorderStroke(
                  1.dp,
                  if (enabled) semantic.politicsCrimson.copy(alpha = 0.25f) else MaterialTheme.colorScheme.outlineVariant,
                ),
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(text = civicAction.label, style = MaterialTheme.typography.titleSmall)
                    Text(
                      text = if (!ageOk) "Unlocks at age $reqAge+" else subtitle,
                      style = MaterialTheme.typography.bodySmall,
                      color = if (ageOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                  }
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = when {
                      civicAction == CivicPoliticalAction.DONATE -> "Custom"
                      cost == 0L -> "Free"
                      else -> currency.format(cost)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (affordable && ageOk && !isLeadershipBlocked) semantic.politicsCrimson
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }

            // General CIVIC activities from ActivityCatalog (if any)
            civicActivities.forEach { activity ->
              val affordable = player.cash >= activity.cost
              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable(enabled = affordable && !isBusy) { onPerformActivity(activity) },
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(text = activity.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                      text = activity.subtitle,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = if (activity.cost == 0L) "Free" else currency.format(activity.cost),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (affordable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                  )
                }
              }
            }
          }
        }
      }
    }

    // Political Parties Directory with Join / Leave Actions
    if (countryParties.isNotEmpty()) {
      item {
        SectionCard {
          SectionHeader(title = "National Parties", trailing = "${countryParties.size} active")
          Spacer(modifier = Modifier.height(8.dp))
          countryParties.forEachIndexed { idx, party ->
            if (idx > 0) {
              HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
              )
            }
            val isMember = political.partyId == party.id
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = "${party.name} (${party.shortCode})",
                    style = MaterialTheme.typography.titleSmall,
                  )
                  if (party.isRuling) {
                    StatusBadgePill(text = "Ruling", accentColor = semantic.politicsGold)
                  }
                  if (isMember) {
                    StatusBadgePill(text = "Your Party", accentColor = MaterialTheme.colorScheme.primary)
                  }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                  text = "Leader: ${party.leaderName} • ${party.seatsNational} nat / ${party.seatsRegional} reg seats",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "Treasury: ${currency.format(party.treasury)} • Factions: ${party.factionsSummary}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = "${party.popularityPct}%",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
            }

            if (player.isAlive) {
              Spacer(modifier = Modifier.height(8.dp))
              if (isMember) {
                OutlinedButton(
                  onClick = { callbacks.onLeaveParty() },
                  enabled = !isBusy,
                  shape = RoundedCornerShape(10.dp),
                  colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                  Text("Leave Party")
                }
              } else {
                Button(
                  onClick = { callbacks.onJoinParty(party.id) },
                  enabled = !isBusy && age >= country.votingAge,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text(if (political.partyId != null) "Switch to ${party.shortCode}" else "Join Party")
                }
              }
            }
          }
        }
      }
    }

    // Country-Specific Constitutional Political Offices
    item {
      SectionHeader(
        title = "${country.name} Public Offices",
        trailing = "${country.politicalOffices.size} offices",
      )
    }
    items(country.politicalOffices, key = { "office_${it.id}" }) { office ->
      val ageEligible = age >= office.minAge
      val isCurrentOffice = political.currentOfficeId == office.id
      SectionCard(
        borderColor = if (isCurrentOffice) semantic.politicsCrimson else MaterialTheme.colorScheme.outlineVariant,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(text = office.title, style = MaterialTheme.typography.titleMedium)
              if (isCurrentOffice) {
                StatusBadgePill(text = "Held", accentColor = semantic.politicsCrimson)
              }
            }
            Text(
              text = "${office.level.label} • Term ${office.termYears} yrs • Min Age ${office.minAge}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusBadgePill(
            text = if (ageEligible) "Age Eligible" else "Age ${office.minAge}+",
            accentColor = if (ageEligible) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = office.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "Salary: ${currency.format(office.annualSalary)}/yr • ${if (office.requiresElection) "Elected" else "Appointed"}" +
            if (office.requiresLegislatureSeat) " • Requires Legislature Seat" else "",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  // Campaign Donation Amount Dialog
  if (showDonationDialog) {
    val minDonation = localizedUsd(100L, country).coerceAtMost(player.cash.coerceAtLeast(1L)).coerceAtLeast(1L)
    val maxDonation = player.cash.coerceAtLeast(minDonation)
    AmountSelectionDialog(
      title = "Political Contribution",
      subtitle = if (playerParty != null) {
        "Donate to ${playerParty.name} (${playerParty.shortCode}) to build Connections, Party Loyalty, and party treasury."
      } else {
        "Contribute to a Local Civic Action Committee to build Connections and Influence."
      },
      confirmLabel = "Donate",
      currency = currency,
      minAmount = minDonation,
      maxAmount = maxDonation,
      initialAmount = minOf(maxDonation, localizedUsd(500L, country).coerceAtLeast(minDonation)),
      onConfirm = { amount ->
        showDonationDialog = false
        callbacks.onPerformCivicAction(CivicPoliticalAction.DONATE, amount)
      },
      onDismiss = { showDonationDialog = false },
    )
  }
}
