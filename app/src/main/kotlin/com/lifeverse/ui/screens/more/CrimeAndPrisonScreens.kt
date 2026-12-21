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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.CourtStage
import com.lifeverse.core.model.CrimeActionDefinition
import com.lifeverse.core.model.DefenseCounselTier
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.PrisonJobType
import com.lifeverse.core.model.PrisonProgramType
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors
import kotlin.math.roundToLong

@Composable
fun CrimeAndPrisonSubScreen(
  snapshot: GameSnapshot,
  crimeCatalog: List<CrimeActionDefinition>,
  isBusy: Boolean,
  callbacks: CrimePrisonCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val cp = snapshot.criminalProfile
  val ps = snapshot.prisonState
  val currency = snapshot.countryConfig.currency
  val exchange = snapshot.countryConfig.currency.usdExchangeRate.coerceAtLeast(0.5)
  val semantic = MaterialTheme.lifeverseColors

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Prison Interactive Dashboard (highest priority when incarcerated)
    if (ps.isIncarcerated) {
      item {
        SectionCard(
          borderColor = MaterialTheme.colorScheme.error,
          containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.20f),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              StatusBadgePill(text = ps.securityLevel.label, accentColor = MaterialTheme.colorScheme.error)
              Spacer(modifier = Modifier.height(6.dp))
              Text(text = ps.facilityName, style = MaterialTheme.typography.titleLarge)
              Text(
                text = "Served ${ps.yearsServed} yrs • ${ps.yearsRemaining} yrs remaining (Sentence: ${ps.totalSentenceYears} yrs)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          if (ps.lastIncidentSummary.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = ps.lastIncidentSummary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(modifier = Modifier.height(10.dp))
          StatProgressBar("Conduct Score", ps.conductScore, semantic.health)
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Guard Standing", ps.guardStanding, MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Prison Respect", ps.prisonReputation, semantic.happiness)

          if (player.isAlive) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = callbacks.onRequestPrisonFamilyVisit,
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Family Visit", maxLines = 1)
              }
              Button(
                onClick = callbacks.onPetitionParoleOrAppeal,
                enabled = !isBusy && ps.appealCooldownYears == 0,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text(
                  if (ps.appealCooldownYears == 0) "Appeal / Parole" else "Wait ${ps.appealCooldownYears}y",
                  maxLines = 1,
                )
              }
            }
          }
        }
      }

      // Prison Jobs
      item {
        SectionCard {
          SectionHeader(title = "Prison Jobs", trailing = ps.activeJob?.label ?: "Unassigned")
          Spacer(modifier = Modifier.height(8.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            PrisonJobType.entries.forEach { job ->
              val isCurrent = ps.activeJob == job
              val annualLocal = (job.annualUsdPay * exchange).roundToLong()
              OutlinedButton(
                onClick = { callbacks.onAssignPrisonJob(job) },
                enabled = player.isAlive && !isBusy && !isCurrent,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("${job.label} (${currency.format(annualLocal)}/yr)")
              }
            }
          }
        }
      }

      // Rehabilitation & Prison Education
      item {
        SectionCard {
          SectionHeader(title = "Education & Rehabilitation", trailing = "${ps.completedPrograms.size}/${PrisonProgramType.entries.size}")
          Spacer(modifier = Modifier.height(8.dp))
          PrisonProgramType.entries.forEachIndexed { idx, program ->
            if (idx > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val done = program in ps.completedPrograms
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(text = program.label, style = MaterialTheme.typography.titleSmall)
                Text(text = program.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              Spacer(modifier = Modifier.width(8.dp))
              Button(
                onClick = { callbacks.onCompletePrisonProgram(program) },
                enabled = player.isAlive && !isBusy && !done,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text(if (done) "Done" else "Complete")
              }
            }
          }
        }
      }

      // Inmate Yard NPCs
      if (ps.inmates.isNotEmpty()) {
        item {
          SectionHeader(title = "Cellblock & Yard Circle", trailing = "${ps.inmates.size} inmates")
        }
        items(ps.inmates, key = { it.id }) { inmate ->
          SectionCard {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(text = "${inmate.name} (Age ${inmate.age})", style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "${inmate.crewTag} • ${inmate.temperament}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              StatusBadgePill(
                text = when {
                  inmate.isAlly -> "Ally"
                  inmate.isRival -> "Rival"
                  else -> "Respect ${inmate.respect}%"
                },
                accentColor = if (inmate.isRival) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
              )
            }
            Spacer(modifier = Modifier.height(8.dp))
            StatProgressBar("Bond", inmate.closeness, semantic.health)
            if (player.isAlive) {
              Spacer(modifier = Modifier.height(8.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                  onClick = { callbacks.onInteractWithInmate(inmate.id, true) },
                  enabled = !isBusy,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Befriend")
                }
                OutlinedButton(
                  onClick = { callbacks.onInteractWithInmate(inmate.id, false) },
                  enabled = !isBusy,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                  colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                  Text("Confront")
                }
              }
            }
          }
        }
      }
    } else {
      // 2. Active Legal Case / Court Trial Panel
      cp.activeCase?.let { legal ->
        item {
          SectionCard(
            borderColor = MaterialTheme.colorScheme.error,
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.16f),
          ) {
            SectionHeader(title = "Active Court Docket", trailing = legal.stage.label)
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = legal.offenseTitle, style = MaterialTheme.typography.titleMedium)
            Text(
              text = legal.summary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            ProfileKeyValueRow("Evidence Strength", "${legal.evidenceStrength}%")
            ProfileKeyValueRow("Defense Counsel", legal.defenseTier.label)
            if (legal.stage == CourtStage.PROBATION) {
              ProfileKeyValueRow("Probation Remaining", "${legal.probationYearsRemaining} yr(s)", showDivider = false)
            } else {
              ProfileKeyValueRow("Bail Status", if (legal.isOutOnBail) "Out on Bail" else "Remanded (${currency.format(legal.bailAmount)} bail)", showDivider = false)
              Spacer(modifier = Modifier.height(10.dp))
              Text("CHOOSE DEFENSE COUNSEL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Spacer(modifier = Modifier.height(6.dp))
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                DefenseCounselTier.entries.forEach { tier ->
                  val fee = (tier.feeUsd * exchange).roundToLong()
                  OutlinedButton(
                    onClick = { callbacks.onHireDefenseAndBail(tier, false) },
                    enabled = player.isAlive && !isBusy && legal.defenseTier != tier,
                    shape = RoundedCornerShape(10.dp),
                  ) {
                    Text("${tier.label} (${if (fee == 0L) "Free" else currency.format(fee)})")
                  }
                }
                if (!legal.isOutOnBail) {
                  OutlinedButton(
                    onClick = { callbacks.onHireDefenseAndBail(legal.defenseTier, true) },
                    enabled = player.isAlive && !isBusy && player.cash >= legal.bailAmount,
                    shape = RoundedCornerShape(10.dp),
                  ) {
                    Text("Post Bail (${currency.format(legal.bailAmount)})")
                  }
                }
              }
              Spacer(modifier = Modifier.height(10.dp))
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = { callbacks.onResolveTrial(true) },
                  enabled = player.isAlive && !isBusy,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Plea Guilty (Lighter)", maxLines = 1)
                }
                Button(
                  onClick = { callbacks.onResolveTrial(false) },
                  enabled = player.isAlive && !isBusy,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Contest Trial", maxLines = 1)
                }
              }
            }
          }
        }
      }

      // 3. Criminal Overview & Syndicate
      item {
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              SectionHeader(title = "Underworld & Law", trailing = cp.rankTitle)
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = cp.syndicateName?.let { "Syndicate: $it (Loyalty ${cp.syndicateLoyalty}%)" }
                  ?: "Independent Operator (No Syndicate)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            CurrencyPill(formattedAmount = currency.format(cp.totalIllicitEarnings), label = "Illicit")
          }
          Spacer(modifier = Modifier.height(10.dp))
          StatProgressBar("Investigation Heat", cp.investigationHeat, MaterialTheme.colorScheme.error)
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Notoriety", cp.notoriety, semantic.happiness)
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Rehabilitation Score", cp.rehabilitationScore, semantic.health)

          if (player.isAlive) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (cp.syndicateName == null) {
                Button(
                  onClick = callbacks.onJoinCriminalSyndicate,
                  enabled = !isBusy && player.ageAt(snapshot.world.currentDate) >= 18,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Join Crime Syndicate")
                }
              }
              if (cp.hasActiveConvictionRecord) {
                OutlinedButton(
                  onClick = callbacks.onExpungeCriminalRecord,
                  enabled = !isBusy && cp.activeCase == null,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Petition Expungement")
                }
              }
            }
          }
        }
      }

      // 4. Crime Operations Catalog
      item {
        SectionHeader(title = "Fictional Crime Operations", trailing = "${crimeCatalog.size} storylines")
      }
      if (crimeCatalog.isEmpty()) {
        item {
          SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            Text(
              text = "Criminal operations unlock from age 16 onward.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      } else {
        items(crimeCatalog, key = { it.id }) { crime ->
          val estPayout = (crime.baseUsdPayout * exchange).roundToLong()
          val unlocked = cp.criminalRank >= crime.minCriminalRank
          SectionCard {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                StatusBadgePill(text = crime.category.label, accentColor = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = crime.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                  text = crime.subtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              CurrencyPill(formattedAmount = currency.format(estPayout), label = "Est.")
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Rank ${crime.minCriminalRank}+ • Heat +${crime.heatDelta}% • ${crime.sentenceYearsMin}–${crime.sentenceYearsMax}y risk",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Button(
                onClick = { callbacks.onCommitCrime(crime.id) },
                enabled = player.isAlive && !isBusy && unlocked,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text(if (unlocked) "Execute" else "Rank ${crime.minCriminalRank}")
              }
            }
          }
        }
      }
    }

    // 5. Criminal Record History
    if (cp.criminalRecords.isNotEmpty()) {
      item {
        SectionHeader(title = "Criminal Record", trailing = "${cp.criminalRecords.size} entries")
      }
      items(cp.criminalRecords.reversed(), key = { "${it.id}_${it.year}" }) { rec ->
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "${rec.year} • ${rec.offenseTitle}", style = MaterialTheme.typography.titleSmall)
              Text(
                text = "${rec.category.label} • ${rec.outcome}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            StatusBadgePill(
              text = if (rec.isExpunged) "Expunged" else "On Record",
              accentColor = if (rec.isExpunged) semantic.health else MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}
