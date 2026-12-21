package com.lifeverse.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.ActivityCategory
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SuccessorCandidate
import com.lifeverse.ui.components.AgeGroupCard
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.DeathSummaryCard
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.preview.PreviewData
import com.lifeverse.ui.theme.LIFEVERSETheme
import com.lifeverse.ui.theme.lifeverseColors

private data class AgeEventGroup(
  val age: Int,
  val year: Int,
  val events: List<LifeEventRecord>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LifeDashboardScreen(
  snapshot: GameSnapshot,
  loadedEvents: List<LifeEventRecord>,
  hasMoreEvents: Boolean,
  availableActivities: List<ActivityDefinition>,
  showActivitiesSheet: Boolean,
  isBusy: Boolean,
  onAgeUp: () -> Unit,
  onOpenActivities: () -> Unit,
  onDismissActivities: () -> Unit,
  onPerformActivity: (ActivityDefinition) -> Unit,
  onInspectEvent: (LifeEventRecord) -> Unit,
  onLoadMoreEvents: () -> Unit,
  onStartNewLife: () -> Unit,
  onBackToSlots: () -> Unit,
  eligibleSuccessors: List<SuccessorCandidate> = emptyList(),
  onContinueAsChild: (Long) -> Unit = {},
  onOpenCrimePrison: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val world = snapshot.world
  val country = snapshot.countryConfig
  val city = remember(country, player.cityId) { country.findCity(player.cityId) }
  val currency = country.currency
  val age = player.ageAt(world.currentDate)
  val semantic = MaterialTheme.lifeverseColors

  val groupedEvents = remember(loadedEvents, player.birthDate) {
    val sorted = loadedEvents.sortedByDescending { it.sequenceNo }
    val byAge = linkedMapOf<Pair<Int, Int>, MutableList<LifeEventRecord>>()
    sorted.forEach { event ->
      val eventAge = player.birthDate.ageAt(SimDate(event.year, event.month, event.day))
      val key = eventAge to event.year
      byAge.getOrPut(key) { mutableListOf() }.add(event)
    }
    byAge.entries.map { (key, list) ->
      AgeEventGroup(age = key.first, year = key.second, events = list)
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Character Identity Header Card
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(
              modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
              contentAlignment = Alignment.Center,
            ) {
              Text(text = country.flagEmoji, style = MaterialTheme.typography.headlineSmall)
            }
            Column {
              Text(
                text = player.fullName,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${if (player.isAlive) "Age $age" else "Deceased at $age"} • ${city.name}, ${country.name} • Gen ${snapshot.dynastyState.generationNumber}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (snapshot.fameProfile.fameScore >= 15 || snapshot.prisonState.isIncarcerated) {
                Text(
                  text = when {
                    snapshot.prisonState.isIncarcerated -> "Incarcerated • ${snapshot.prisonState.yearsRemaining} yr(s) remaining"
                    else -> "${snapshot.fameProfile.celebrityTier.label} (${snapshot.fameProfile.followersCount} followers)"
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = if (snapshot.prisonState.isIncarcerated) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          CurrencyPill(
            formattedAmount = currency.format(player.cash),
            label = "\uD83D\uDCB5",
          )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          DashboardMetaPair(
            label = "\uD83D\uDCC5 Date",
            value = world.currentDate.formatReadable(),
            modifier = Modifier.weight(1f),
          )
          DashboardMetaPair(
            label = "\uD83C\uDF82 Born",
            value = player.birthDate.formatReadable(),
            modifier = Modifier.weight(1f),
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          DashboardMetaPair(
            label = "\uD83D\uDCBC Job",
            value = player.occupationTitle,
            modifier = Modifier.weight(1f),
          )
          DashboardMetaPair(
            label = "\uD83C\uDF93 Study",
            value = player.educationDescription.ifBlank { player.educationStage.label },
            modifier = Modifier.weight(1f),
          )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          DashboardMetaPair(
            label = "\u2764\uFE0F Status",
            value = player.maritalStatus.label,
            modifier = Modifier.weight(1f),
          )
          DashboardMetaPair(
            label = "\uD83C\uDFAE Mode",
            value = world.difficulty.label,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    // Active Prison or Legal Docket Alert Card
    if (player.isAlive && (snapshot.prisonState.isIncarcerated || snapshot.criminalProfile.activeCase != null)) {
      item {
        SectionCard(
          borderColor = MaterialTheme.colorScheme.error,
          containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.22f),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (snapshot.prisonState.isIncarcerated) "INCARCERATED — ${snapshot.prisonState.facilityName}" else "ACTIVE COURT CASE — ${snapshot.criminalProfile.activeCase?.stage?.label}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = if (snapshot.prisonState.isIncarcerated) {
                  "${snapshot.prisonState.yearsRemaining} yr(s) remaining • Conduct ${snapshot.prisonState.conductScore}%"
                } else {
                  snapshot.criminalProfile.activeCase?.summary ?: "Pending hearing"
                },
                style = MaterialTheme.typography.bodySmall,
              )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
              onClick = onOpenCrimePrison,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text(if (snapshot.prisonState.isIncarcerated) "Prison Hub" else "Court")
            }
          }
        }
      }
    }

    // Death Summary Card if player is deceased
    if (!player.isAlive) {
      item {
        DeathSummaryCard(
          snapshot = snapshot,
          eligibleSuccessors = eligibleSuccessors,
          onContinueAsChild = onContinueAsChild,
          onStartNewLife = onStartNewLife,
          onBackToSlots = onBackToSlots,
        )
      }
    }

    // Primary Vitals Card
    item {
      SectionCard {
        SectionHeader(title = "\uD83D\uDC93 Vitals", trailing = "\uD83D\uDC8E ${currency.format(player.netWorth())}")
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          StatProgressBar(
            label = "\u2764\uFE0F Health",
            value = player.health,
            accentColor = semantic.health,
            modifier = Modifier.weight(1f),
          )
          StatProgressBar(
            label = "\uD83D\uDE0A Joy",
            value = player.happiness,
            accentColor = semantic.happiness,
            modifier = Modifier.weight(1f),
          )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          StatProgressBar(
            label = "\u2B50 Rep",
            value = player.reputation,
            accentColor = semantic.reputation,
            modifier = Modifier.weight(1f),
          )
          StatProgressBar(
            label = "\u26A1 Stress",
            value = player.stress,
            accentColor = semantic.stress,
            modifier = Modifier.weight(1f),
          )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column {
              Text(
                text = "\uD83D\uDCB5 Income/mo",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = currency.format(player.monthlyIncome),
                style = MaterialTheme.typography.titleSmall,
                color = semantic.wealth,
              )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = "\uD83E\uDDFE Spend/mo",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = currency.format(player.monthlyExpenses),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Column(horizontalAlignment = Alignment.End) {
              Text(
                text = "\uD83C\uDFE6 Savings",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = currency.format(player.savings),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }

    // Family Updates & News Ticker Strip
    if (snapshot.relationships.isNotEmpty() || snapshot.recentNews.isNotEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          if (snapshot.relationships.isNotEmpty()) {
            val topFamily = snapshot.relationships.take(3)
            Text(
              text = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67 FAMILY",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = topFamily.joinToString("  •  ") {
                "${it.targetName} (${it.relationType.label}, ${it.closeness}%)"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
          if (snapshot.relationships.isNotEmpty() && snapshot.recentNews.isNotEmpty()) {
            HorizontalDivider(
              modifier = Modifier.padding(vertical = 8.dp),
              color = MaterialTheme.colorScheme.outlineVariant,
            )
          }
          snapshot.recentNews.firstOrNull()?.let { headline ->
            Text(
              text = "\uD83D\uDCF0 NEWS • ${headline.category.uppercase()}",
              style = MaterialTheme.typography.labelSmall,
              color = semantic.happinessSky,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
              text = headline.headline,
              style = MaterialTheme.typography.titleSmall,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = headline.summary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    // Primary Simulation Controls (Activities + Age Up)
    if (player.isAlive) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = onOpenActivities,
            enabled = !isBusy && availableActivities.isNotEmpty(),
            modifier = Modifier
              .weight(0.9f)
              .height(52.dp),
            shape = RoundedCornerShape(14.dp),
          ) {
            Text(
              text = "\uD83C\uDFAF Actions (${availableActivities.size})",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Button(
            onClick = onAgeUp,
            enabled = !isBusy && snapshot.pendingEvent == null,
            modifier = Modifier
              .weight(1.1f)
              .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
            ),
          ) {
            Text(
              text = "\u23E9 AGE UP (+1 Yr)",
              style = MaterialTheme.typography.labelLarge,
              maxLines = 1,
            )
          }
        }
      }
    }

    // Life Chronicle Header
    item {
      SectionHeader(
        title = "\uD83D\uDCD6 Chronicle",
        trailing = "${loadedEvents.size} / ${snapshot.totalEventCount.coerceAtLeast(loadedEvents.size)}",
      )
    }

    if (groupedEvents.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "\uD83C\uDF31 Tap \u23E9 AGE UP or \uD83C\uDFAF Actions to start your timeline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(
        items = groupedEvents,
        key = { "${it.age}_${it.year}_${it.events.firstOrNull()?.sequenceNo ?: 0L}" },
      ) { group ->
        AgeGroupCard(
          age = group.age,
          year = group.year,
          events = group.events,
          onEventClick = onInspectEvent,
        )
      }
    }

    if (hasMoreEvents) {
      item {
        OutlinedButton(
          onClick = onLoadMoreEvents,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(14.dp),
        ) {
          Text(if (isBusy) "Loading..." else "Load Earlier Events")
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }

  if (showActivitiesSheet) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
      onDismissRequest = onDismissActivities,
      sheetState = sheetState,
      containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
      ActivitiesBottomSheetContent(
        activities = availableActivities,
        playerCash = player.cash,
        currencyFormat = { currency.format(it) },
        isBusy = isBusy,
        onPerformActivity = onPerformActivity,
      )
    }
  }
}

@Composable
private fun DashboardMetaPair(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.Medium,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun ActivitiesBottomSheetContent(
  activities: List<ActivityDefinition>,
  playerCash: Long,
  currencyFormat: (Long) -> String,
  isBusy: Boolean,
  onPerformActivity: (ActivityDefinition) -> Unit,
) {
  val grouped = remember(activities) {
    ActivityCategory.entries.mapNotNull { category ->
      val list = activities.filter { it.category == category }
      if (list.isEmpty()) null else category to list
    }
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 16.dp),
  ) {
    Text(
      text = "Activities & Actions",
      style = MaterialTheme.typography.headlineSmall,
    )
    Text(
      text = "Shape your stats, career, relationships, and civic standing.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
      modifier = Modifier
        .fillMaxWidth()
        .height(420.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      contentPadding = PaddingValues(bottom = 24.dp),
    ) {
      grouped.forEach { (category, list) ->
        item(key = "cat_${category.name}") {
          Text(
            text = category.label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp),
          )
        }
        items(list, key = { it.id }) { activity ->
          val affordable = playerCash >= activity.cost
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .clickable(enabled = affordable && !isBusy) { onPerformActivity(activity) },
            shape = RoundedCornerShape(14.dp),
            color = if (affordable) {
              MaterialTheme.colorScheme.surfaceContainerLow
            } else {
              MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f)
            },
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = activity.title,
                  style = MaterialTheme.typography.titleSmall,
                  color = if (affordable) {
                    MaterialTheme.colorScheme.onSurface
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                )
                Text(
                  text = activity.subtitle,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(modifier = Modifier.width(8.dp))
              Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (activity.cost == 0L) {
                  MaterialTheme.lifeverseColors.health.copy(alpha = 0.14f)
                } else if (affordable) {
                  MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                  MaterialTheme.colorScheme.errorContainer
                },
              ) {
                Text(
                  text = if (activity.cost == 0L) "Free" else currencyFormat(activity.cost),
                  modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                  style = MaterialTheme.typography.labelSmall,
                  color = if (activity.cost == 0L) {
                    MaterialTheme.lifeverseColors.health
                  } else if (affordable) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.error
                  },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun LifeDashboardPreview() {
  LIFEVERSETheme {
    Surface(color = MaterialTheme.colorScheme.background) {
      LifeDashboardScreen(
        snapshot = PreviewData.sampleSnapshot,
        loadedEvents = PreviewData.sampleEvents,
        hasMoreEvents = true,
        availableActivities = PreviewData.sampleActivities,
        showActivitiesSheet = false,
        isBusy = false,
        onAgeUp = {},
        onOpenActivities = {},
        onDismissActivities = {},
        onPerformActivity = {},
        onInspectEvent = {},
        onLoadMoreEvents = {},
        onStartNewLife = {},
        onBackToSlots = {},
      )
    }
  }
}
