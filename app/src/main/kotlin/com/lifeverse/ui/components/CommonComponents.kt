package com.lifeverse.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.Character
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.CountryIds
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.EventCategory
import com.lifeverse.core.model.EventChoice
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.core.model.PendingEventPrompt
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.SuccessorCandidate
import com.lifeverse.ui.theme.lifeverseColors

/** Clean minimalist rounded card container used across all LIFEVERSE screens. */
@Composable
fun SectionCard(
  modifier: Modifier = Modifier,
  containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
  borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
  content: @Composable ColumnScope.() -> Unit,
) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    color = containerColor,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      content = content,
    )
  }
}

/** Uppercase minimalist section header label. */
@Composable
fun SectionHeader(
  title: String,
  modifier: Modifier = Modifier,
  trailing: String? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = title.uppercase(),
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!trailing.isNullOrBlank()) {
      Text(
        text = trailing,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }
  }
}

/** Animated stat progress bar with semantic accent color and crisp numeric readout. */
@Composable
fun StatProgressBar(
  label: String,
  value: Int,
  accentColor: Color,
  modifier: Modifier = Modifier,
  maxValue: Int = 100,
) {
  val clamped = value.coerceIn(0, maxValue)
  val targetFraction = if (maxValue > 0) clamped.toFloat() / maxValue.toFloat() else 0f
  val animatedFraction by animateFloatAsState(
    targetValue = targetFraction,
    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
    label = "stat_bar_$label",
  )

  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "$clamped%",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
    Spacer(modifier = Modifier.height(6.dp))
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(8.dp)
        .clip(RoundedCornerShape(999.dp))
        .background(accentColor.copy(alpha = 0.16f)),
    ) {
      Box(
        modifier = Modifier
          .fillMaxWidth(animatedFraction)
          .height(8.dp)
          .clip(RoundedCornerShape(999.dp))
          .background(accentColor),
      )
    }
  }
}

/** Compact pill displaying formatted currency amount with semantic teal styling. */
@Composable
fun CurrencyPill(
  formattedAmount: String,
  modifier: Modifier = Modifier,
  label: String? = null,
) {
  val wealthColor = MaterialTheme.lifeverseColors.wealth
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(999.dp),
    color = wealthColor.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, wealthColor.copy(alpha = 0.30f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (!label.isNullOrBlank()) {
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = wealthColor,
        )
      }
      Text(
        text = formattedAmount,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = wealthColor,
        maxLines = 1,
      )
    }
  }
}

/** Semantic category badge for life events, news items, and achievements. */
@Composable
fun CategoryBadge(
  category: EventCategory,
  modifier: Modifier = Modifier,
) {
  val accent = categoryAccentColor(category)
  val emoji = when (category) {
    EventCategory.LIFE_MILESTONE -> "\uD83C\uDFC6"
    EventCategory.CHILDHOOD -> "\uD83E\uDDF8"
    EventCategory.EDUCATION -> "\uD83C\uDF93"
    EventCategory.CAREER -> "\uD83D\uDCBC"
    EventCategory.FINANCE -> "\uD83D\uDCB0"
    EventCategory.RELATIONSHIP -> "\u2764\uFE0F"
    EventCategory.HEALTH -> "\uD83E\uDE7A"
    EventCategory.POLITICAL -> "\uD83C\uDFDB\uFE0F"
    EventCategory.ECONOMIC -> "\uD83D\uDCC8"
    EventCategory.COUNTRY -> "\uD83C\uDF0D"
    EventCategory.NEWS -> "\uD83D\uDCF0"
    EventCategory.CRIME -> "\u2696\uFE0F"
    EventCategory.PRISON -> "\uD83D\uDD12"
    EventCategory.LIFESTYLE -> "\uD83D\uDE97"
    EventCategory.FAME -> "\uD83C\uDF1F"
    EventCategory.DYNASTY -> "\uD83C\uDF33"
    EventCategory.RANDOM -> "\u26A1"
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = accent.copy(alpha = 0.14f),
  ) {
    Text(
      text = "$emoji ${category.label}",
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      style = MaterialTheme.typography.labelSmall,
      color = accent,
      maxLines = 1,
    )
  }
}

@Composable
fun categoryAccentColor(category: EventCategory): Color {
  val semantic = MaterialTheme.lifeverseColors
  return when (category) {
    EventCategory.LIFE_MILESTONE -> MaterialTheme.colorScheme.primary
    EventCategory.CHILDHOOD -> semantic.happinessSky
    EventCategory.EDUCATION -> semantic.reputation
    EventCategory.CAREER -> MaterialTheme.colorScheme.primary
    EventCategory.FINANCE -> semantic.wealth
    EventCategory.RELATIONSHIP -> semantic.stress
    EventCategory.HEALTH -> semantic.health
    EventCategory.POLITICAL -> semantic.politicsCrimson
    EventCategory.ECONOMIC -> semantic.wealth
    EventCategory.COUNTRY -> semantic.politicsGold
    EventCategory.NEWS -> semantic.happinessSky
    EventCategory.CRIME -> MaterialTheme.colorScheme.error
    EventCategory.PRISON -> MaterialTheme.colorScheme.error
    EventCategory.LIFESTYLE -> semantic.wealth
    EventCategory.FAME -> semantic.politicsGold
    EventCategory.DYNASTY -> MaterialTheme.colorScheme.primary
    EventCategory.RANDOM -> semantic.happiness
  }
}

/** Dismissible notification banners for errors, status updates, and SQLite health reports. */
@Composable
fun BannerStrip(
  errorMessage: String?,
  statusMessage: String?,
  healthReport: DatabaseHealthReport?,
  onDismissError: () -> Unit,
  onDismissStatus: () -> Unit,
  onDismissHealth: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (!errorMessage.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
          )
          IconButton(onClick = onDismissError, modifier = Modifier.size(28.dp)) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = "Dismiss error",
              tint = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
    }

    if (healthReport != null) {
      val okColor = if (healthReport.integrityOk && !healthReport.recoveredFromBackup) {
        MaterialTheme.lifeverseColors.health
      } else {
        MaterialTheme.lifeverseColors.happiness
      }
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = okColor.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, okColor.copy(alpha = 0.35f)),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = null,
            tint = okColor,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (healthReport.recoveredFromBackup) {
                "Recovered from Backup (Schema v${healthReport.schemaVersion})"
              } else {
                "Database Integrity ${if (healthReport.integrityOk) "OK" else "Warning"} • v${healthReport.schemaVersion}"
              },
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = healthReport.message,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(onClick = onDismissHealth, modifier = Modifier.size(28.dp)) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = "Dismiss health report",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
    }

    if (!statusMessage.isNullOrBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.weight(1f),
          )
          IconButton(onClick = onDismissStatus, modifier = Modifier.size(26.dp)) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = "Dismiss message",
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(16.dp),
            )
          }
        }
      }
    }
  }
}

/** Groups chronological life events under an age badge card; tap any event row to inspect. */
@Composable
fun AgeGroupCard(
  age: Int,
  year: Int,
  events: List<LifeEventRecord>,
  onEventClick: (LifeEventRecord) -> Unit,
  modifier: Modifier = Modifier,
) {
  SectionCard(modifier = modifier) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        ) {
          Text(
            text = "AGE $age",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Text(
          text = year.toString(),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        text = "${events.size} ${if (events.size == 1) "event" else "events"}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Spacer(modifier = Modifier.height(10.dp))

    events.forEachIndexed { index, event ->
      if (index > 0) {
        HorizontalDivider(
          modifier = Modifier.padding(vertical = 8.dp),
          color = MaterialTheme.colorScheme.outlineVariant,
        )
      }
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .clip(RoundedCornerShape(10.dp))
          .clickable { onEventClick(event) }
          .padding(vertical = 4.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            CategoryBadge(category = event.category)
            if (event.isMajor) {
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.lifeverseColors.politicsGold.copy(alpha = 0.16f),
              ) {
                Text(
                  text = "Major",
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.lifeverseColors.politicsGold,
                )
              }
            }
          }
          Text(
            text = SimDate(event.year, event.month, event.day).formatReadable(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = event.title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = event.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        val choiceMade = event.choiceMade
        if (!choiceMade.isNullOrBlank() || event.deltaSummary.isNotBlank()) {
          Spacer(modifier = Modifier.height(4.dp))
          val footer = buildString {
            if (!choiceMade.isNullOrBlank()) append("Choice: $choiceMade")
            if (!choiceMade.isNullOrBlank() && event.deltaSummary.isNotBlank()) append("  •  ")
            if (event.deltaSummary.isNotBlank()) append(event.deltaSummary)
          }
          Text(
            text = footer,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }
  }
}

/** Detailed modal inspection dialog when a player taps any event record. */
@Composable
fun EventInspectionDialog(
  event: LifeEventRecord,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          CategoryBadge(category = event.category)
          Text(
            text = SimDate(event.year, event.month, event.day).formatReadable(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Text(
          text = event.title,
          style = MaterialTheme.typography.titleLarge,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = event.description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        val choiceMade = event.choiceMade
        if (!choiceMade.isNullOrBlank()) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(modifier = Modifier.padding(10.dp)) {
              Text(
                text = "DECISION MADE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = choiceMade,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
              )
            }
          }
        }
        if (event.deltaSummary.isNotBlank()) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
          ) {
            Column(modifier = Modifier.padding(10.dp)) {
              Text(
                text = "IMPACT",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = event.deltaSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
            }
          }
        }
        val tags = buildList {
          if (event.isMajor) add("Major Milestone")
          if (event.isPolitical) add("Political Event")
          if (event.isNews) add("Public News")
          add("Entry #${event.sequenceNo}")
        }
        Text(
          text = tags.joinToString(" • "),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Close")
      }
    },
  )
}

/** Interactive modal prompt for pending life decisions, displaying locked requirements clearly. */
@Composable
fun PendingEventModal(
  pendingEvent: PendingEventPrompt,
  player: Character,
  currency: CurrencyConfig,
  isBusy: Boolean,
  onSelectChoice: (String) -> Unit,
) {
  AlertDialog(
    onDismissRequest = { /* Pending events require an explicit decision. */ },
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          CategoryBadge(category = pendingEvent.category)
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Text(
              text = pendingEvent.sourceType.label,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Text(
          text = pendingEvent.title,
          style = MaterialTheme.typography.headlineSmall,
        )
      }
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = pendingEvent.description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          pendingEvent.choices.forEach { choice ->
            val lockReason = choiceLockReason(choice, player, currency)
            val isUnlocked = lockReason == null
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = isUnlocked && !isBusy) { onSelectChoice(choice.id) },
              shape = RoundedCornerShape(14.dp),
              color = if (isUnlocked) {
                MaterialTheme.colorScheme.surfaceContainerLow
              } else {
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f)
              },
              border = BorderStroke(
                1.dp,
                if (isUnlocked) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.outlineVariant,
              ),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                if (!isUnlocked) {
                  Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Locked choice",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(10.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = choice.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isUnlocked) {
                      MaterialTheme.colorScheme.onSurface
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                  )
                  if (choice.hint.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                      text = choice.hint,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                  if (lockReason != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                      text = lockReason,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.error,
                    )
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {},
  )
}

private fun choiceLockReason(
  choice: EventChoice,
  player: Character,
  currency: CurrencyConfig,
): String? {
  val missing = buildList {
    if (choice.minIntelligence > 0 && player.traits.intelligence < choice.minIntelligence) {
      add("Intelligence ${choice.minIntelligence}+ (you: ${player.traits.intelligence})")
    }
    if (choice.minCharisma > 0 && player.traits.charisma < choice.minCharisma) {
      add("Charisma ${choice.minCharisma}+ (you: ${player.traits.charisma})")
    }
    if (choice.minCash > 0L && player.cash < choice.minCash) {
      add("Cash ${currency.format(choice.minCash)}+")
    }
  }
  return if (missing.isEmpty()) null else "Locked • Requires ${missing.joinToString(", ")}"
}

/** End-of-life summary card rendered when `!player.isAlive`, including multigenerational succession. */
@Composable
fun DeathSummaryCard(
  snapshot: GameSnapshot,
  eligibleSuccessors: List<SuccessorCandidate> = emptyList(),
  onContinueAsChild: (Long) -> Unit = {},
  onStartNewLife: () -> Unit,
  onBackToSlots: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val deathYear = player.deathYear ?: snapshot.world.currentDate.year
  val finalAge = player.ageAt(snapshot.world.currentDate)
  val unlockedCount = snapshot.achievements.count { it.isUnlocked }
  val semantic = MaterialTheme.lifeverseColors
  var showSuccessorPicker by remember { mutableStateOf(false) }

  SectionCard(
    modifier = modifier,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor = MaterialTheme.colorScheme.outline,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Box(
        modifier = Modifier
          .size(40.dp)
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center,
      ) {
        Text(text = "\uD83D\uDD4A\uFE0F", style = MaterialTheme.typography.titleMedium)
      }
      Column {
        Text(
          text = "IN MEMORIAM",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "${player.fullName} (${player.birthDate.year} – $deathYear)",
          style = MaterialTheme.typography.titleLarge,
        )
      }
    }

    Spacer(modifier = Modifier.height(12.dp))
    Text(
      text = "Lived to age $finalAge in ${snapshot.countryConfig.findCity(player.cityId).name}, ${snapshot.countryConfig.name}.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(14.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      SummaryMetricTile(
        label = "Final Net Worth",
        value = currency.format(player.netWorth()),
        accent = semantic.wealth,
        modifier = Modifier.weight(1f),
      )
      SummaryMetricTile(
        label = "Final Career",
        value = player.occupationTitle,
        accent = MaterialTheme.colorScheme.primary,
        modifier = Modifier.weight(1f),
      )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      SummaryMetricTile(
        label = "Political Career",
        value = snapshot.politicalProfile.currentOfficeTitle
          ?: if (snapshot.politicalProfile.isActiveInPolitics) {
            "Influence ${snapshot.politicalProfile.politicalInfluence} • XP ${snapshot.politicalProfile.politicalExperience}"
          } else {
            "Private Citizen"
          },
        accent = semantic.politicsCrimson,
        modifier = Modifier.weight(1f),
      )
      SummaryMetricTile(
        label = "Legacy & Karma",
        value = "Karma ${player.karma} • $unlockedCount Badges",
        accent = semantic.reputation,
        modifier = Modifier.weight(1f),
      )
    }

    Spacer(modifier = Modifier.height(16.dp))
    if (eligibleSuccessors.isNotEmpty()) {
      Button(
        onClick = { showSuccessorPicker = true },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = semantic.wealth),
      ) {
        Text("Continue Dynasty as Child (${eligibleSuccessors.size} eligible)")
      }
      Spacer(modifier = Modifier.height(8.dp))
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      OutlinedButton(
        onClick = onBackToSlots,
        modifier = Modifier.weight(1f),
      ) {
        Text("Save Slots")
      }
      Button(
        onClick = onStartNewLife,
        modifier = Modifier.weight(1f),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
      ) {
        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("New Life")
      }
    }
  }

  if (showSuccessorPicker) {
    AlertDialog(
      onDismissRequest = { showSuccessorPicker = false },
      title = {
        Column {
          Text("Choose Your Successor", style = MaterialTheme.typography.titleLarge)
          Text(
            text = "Continue Generation ${snapshot.dynastyState.generationNumber + 1} with inherited wealth, properties & businesses.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          eligibleSuccessors.forEach { child ->
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable {
                  showSuccessorPicker = false
                  onContinueAsChild(child.characterId)
                },
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLow,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "${child.fullName} (Age ${child.age})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = currency.format(child.estimatedInheritanceCash),
                    style = MaterialTheme.typography.labelMedium,
                    color = semantic.wealth,
                  )
                }
                Text(
                  text = "${child.occupationTitle} • Bond ${child.closeness}% • ${child.maritalStatus.label}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (child.willInheritBusinessesCount > 0 || child.willInheritPropertiesCount > 0 || child.willInheritVehiclesCount > 0) {
                  Text(
                    text = "Inherits: ${child.willInheritBusinessesCount} biz, ${child.willInheritPropertiesCount} prop, ${child.willInheritVehiclesCount} car(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
                if (child.hasDisputeRisk && child.disputeNote.isNotBlank()) {
                  Text(
                    text = child.disputeNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showSuccessorPicker = false }) {
          Text("Cancel")
        }
      },
    )
  }
}

@Composable
private fun SummaryMetricTile(
  label: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.padding(10.dp)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = value,
        style = MaterialTheme.typography.titleSmall,
        color = accent,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Compact tinted status chip used across career, exams, business, world, and relationships. */
@Composable
fun StatusBadgePill(
  text: String,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = accentColor.copy(alpha = 0.14f),
  ) {
    Text(
      text = text,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      style = MaterialTheme.typography.labelSmall,
      color = accentColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Reusable dialog for choosing a currency amount via presets, slider, or manual input. */
@Composable
fun AmountSelectionDialog(
  title: String,
  subtitle: String,
  confirmLabel: String,
  currency: CurrencyConfig,
  minAmount: Long,
  maxAmount: Long,
  initialAmount: Long = ((minAmount + maxAmount) / 2L).coerceIn(minAmount.coerceAtLeast(1L), maxAmount.coerceAtLeast(minAmount.coerceAtLeast(1L))),
  onConfirm: (Long) -> Unit,
  onDismiss: () -> Unit,
) {
  val safeMin = minAmount.coerceAtLeast(1L)
  val safeMax = maxAmount.coerceAtLeast(safeMin)
  val starting = initialAmount.coerceIn(safeMin, safeMax)
  var amountText by remember(safeMin, safeMax) { mutableStateOf(starting.toString()) }
  val parsedAmount = amountText.toLongOrNull()?.coerceIn(safeMin, safeMax) ?: starting

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "Selected: ${currency.formatExact(parsedAmount)}",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        if (safeMax > safeMin) {
          Slider(
            value = parsedAmount.toFloat(),
            onValueChange = { amountText = it.toLong().coerceIn(safeMin, safeMax).toString() },
            valueRange = safeMin.toFloat()..safeMax.toFloat(),
          )
        }
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val presets = listOf(
            "10%" to (safeMax * 0.10).toLong().coerceIn(safeMin, safeMax),
            "25%" to (safeMax * 0.25).toLong().coerceIn(safeMin, safeMax),
            "50%" to (safeMax * 0.50).toLong().coerceIn(safeMin, safeMax),
            "Max" to safeMax,
          ).distinctBy { it.second }
          presets.forEach { (label, presetVal) ->
            FilterChip(
              selected = parsedAmount == presetVal,
              onClick = { amountText = presetVal.toString() },
              label = { Text("$label (${currency.format(presetVal)})") },
            )
          }
        }
        OutlinedTextField(
          value = amountText,
          onValueChange = { next ->
            if (next.all { it.isDigit() } && next.length <= 13) {
              amountText = next
            }
          },
          label = { Text("Exact Amount (${currency.code})") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
        )
        Text(
          text = "Range: ${currency.formatExact(safeMin)} – ${currency.formatExact(safeMax)}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(parsedAmount) },
        enabled = parsedAmount in safeMin..safeMax,
      ) {
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}

/** Reusable confirmation modal for irreversible financial, career, or relationship actions. */
@Composable
fun ConfirmActionDialog(
  title: String,
  message: String,
  confirmLabel: String,
  isDestructive: Boolean = false,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(text = title, style = MaterialTheme.typography.titleLarge) },
    text = {
      Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirm,
        colors = if (isDestructive) {
          ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        } else {
          ButtonDefaults.buttonColors()
        },
      ) {
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
  )
}

/** Resolves a country flag emoji cleanly from loaded [CountryConfig]s with standard fallbacks. */
fun countryFlagEmoji(countryId: String, countries: List<CountryConfig>): String =
  countries.firstOrNull { it.id == countryId }?.flagEmoji ?: when (countryId) {
    CountryIds.INDIA -> "\uD83C\uDDEE\uD83C\uDDF3"
    CountryIds.UNITED_STATES -> "\uD83C\uDDFA\uD83C\uDDF8"
    CountryIds.UNITED_KINGDOM -> "\uD83C\uDDEC\uD83C\uDDE7"
    CountryIds.AUSTRALIA -> "\uD83C\uDDE6\uD83C\uDDFA"
    else -> "\uD83C\uDF0D"
  }

/** Resolves a country's flag + full name cleanly from loaded [CountryConfig]s. */
fun countryDisplayLabel(countryId: String, countries: List<CountryConfig>): String {
  val match = countries.firstOrNull { it.id == countryId }
  if (match != null) return "${match.flagEmoji} ${match.name}"
  val name = when (countryId) {
    CountryIds.INDIA -> "India"
    CountryIds.UNITED_STATES -> "United States"
    CountryIds.UNITED_KINGDOM -> "United Kingdom"
    CountryIds.AUSTRALIA -> "Australia"
    else -> countryId
  }
  return "${countryFlagEmoji(countryId, countries)} $name"
}
