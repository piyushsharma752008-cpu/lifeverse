package com.lifeverse.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.ui.TraitKind
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.theme.lifeverseColors

@Composable
fun ProfileScreen(
  snapshot: GameSnapshot,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val world = snapshot.world
  val country = snapshot.countryConfig
  val city = remember(country, player.cityId) { country.findCity(player.cityId) }
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors

  val traitEntries = remember(player.traits) {
    val t = player.traits
    listOf(
      TraitKind.AMBITION to t.ambition,
      TraitKind.INTELLIGENCE to t.intelligence,
      TraitKind.CREATIVITY to t.creativity,
      TraitKind.DISCIPLINE to t.discipline,
      TraitKind.CHARISMA to t.charisma,
      TraitKind.EMPATHY to t.empathy,
      TraitKind.SOCIABILITY to t.sociability,
      TraitKind.RISK_TOLERANCE to t.riskTolerance,
      TraitKind.PATIENCE to t.patience,
    )
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Personal Identity & World Origin
    item {
      SectionCard {
        SectionHeader(title = "Personal Identity")
        Spacer(modifier = Modifier.height(10.dp))
        ProfileKeyValueRow("Full Name", player.fullName)
        ProfileKeyValueRow("Gender", player.gender.label)
        ProfileKeyValueRow("Age", "${player.ageAt(world.currentDate)} years")
        ProfileKeyValueRow("Born", "${player.birthDate.formatReadable()} in ${city.name}, ${country.flagEmoji} ${country.name}")
        ProfileKeyValueRow("Marital Status", player.maritalStatus.label)
        ProfileKeyValueRow("Family Origin", player.familyBackgroundLabel)
        ProfileKeyValueRow("Economic Tier", player.backgroundTier.label)
        ProfileKeyValueRow("Scenario", world.scenario.label)
        ProfileKeyValueRow("Difficulty", world.difficulty.label)
        ProfileKeyValueRow("Deterministic Seed", world.seed.toString(), showDivider = false)
      }
    }

    // Core Metrics: Health, Happiness, Looks, Reputation, Karma, Stress, Net Worth
    item {
      SectionCard {
        SectionHeader(title = "Life Metrics", trailing = "Net Worth ${currency.format(player.netWorth())}")
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          StatProgressBar("Health", player.health, semantic.health)
          StatProgressBar("Happiness", player.happiness, semantic.happiness)
          StatProgressBar("Reputation", player.reputation, semantic.reputation)
          StatProgressBar("Looks", player.looks, semantic.happinessSky)
          StatProgressBar("Karma", player.karma, semantic.wealth)
          StatProgressBar("Stress", player.stress, semantic.stress)
        }
        Spacer(modifier = Modifier.height(12.dp))
        ProfileKeyValueRow("Liquid Cash", currency.formatExact(player.cash))
        ProfileKeyValueRow("Bank Savings", currency.formatExact(player.savings))
        ProfileKeyValueRow("Retirement Fund", currency.formatExact(player.retirementSavings))
        ProfileKeyValueRow("Outstanding Debt", currency.formatExact(player.debt))
        ProfileKeyValueRow("Net Worth", currency.formatExact(player.netWorth()), showDivider = false)
      }
    }

    // 9 Personality Traits Breakdown
    item {
      SectionCard {
        SectionHeader(
          title = "9 Personality Traits",
          trailing = "${player.traits.totalPoints()} / 900",
        )
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          traitEntries.forEachIndexed { index, (kind, value) ->
            val accent = when (index % 4) {
              0 -> MaterialTheme.colorScheme.primary
              1 -> semantic.reputation
              2 -> semantic.wealth
              else -> semantic.happiness
            }
            StatProgressBar(
              label = kind.label,
              value = value,
              accentColor = accent,
            )
          }
        }
      }
    }

    // Education Summary
    item {
      SectionCard {
        SectionHeader(
          title = "Education Summary",
          trailing = player.educationStage.label,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
          text = player.educationDescription.ifBlank { "No formal credentials recorded yet." },
          style = MaterialTheme.typography.bodyMedium,
        )
        if (snapshot.educationHistory.isNotEmpty()) {
          Spacer(modifier = Modifier.height(10.dp))
          snapshot.educationHistory.forEachIndexed { idx, record ->
            if (idx > 0) {
              HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${record.institutionName} (${record.stage.label})",
                  style = MaterialTheme.typography.titleSmall,
                )
                Text(
                  text = "${record.fieldOfStudy} • GPA ${record.gpa} • Scholarship ${record.scholarshipPct}%",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Text(
                text = "${record.startYear}–${record.endYear ?: "Now"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }
}

@Composable
internal fun ProfileKeyValueRow(
  label: String,
  value: String,
  showDivider: Boolean = true,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 36.dp)
        .padding(vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.width(12.dp))
      Text(
        text = value,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.End,
        modifier = Modifier.weight(1f),
      )
    }
    if (showDivider) {
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    }
  }
}
