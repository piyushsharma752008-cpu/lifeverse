package com.lifeverse.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.di.ThemeMode
import com.lifeverse.ui.LifeverseScreen
import com.lifeverse.ui.MoreSubScreen
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.screens.more.BusinessSubScreen
import com.lifeverse.ui.screens.more.FamilyTreeSubScreen
import com.lifeverse.ui.screens.more.FinanceSubScreen
import com.lifeverse.ui.screens.more.MoreModuleCallbacks
import com.lifeverse.ui.screens.more.NewsSubScreen
import com.lifeverse.ui.screens.more.PropertiesSubScreen
import com.lifeverse.ui.screens.more.RelationshipsSubScreen
import com.lifeverse.ui.screens.more.SocialMediaSubScreen
import com.lifeverse.ui.screens.more.WorldMapSubScreen
import com.lifeverse.ui.theme.lifeverseColors

@Composable
fun MoreHubScreen(
  snapshot: GameSnapshot,
  countriesCount: Int,
  onSelectSubScreen: (MoreSubScreen) -> Unit,
  modifier: Modifier = Modifier,
) {
  val currency = snapshot.countryConfig.currency
  val entries = MoreSubScreen.entries

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      SectionHeader(title = "World, Assets & System", trailing = "10 modules")
    }

    items(entries.chunked(2), key = { pair -> pair.joinToString("_") { it.name } }) { rowItems ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        rowItems.forEach { screen ->
          val badge = when (screen) {
            MoreSubScreen.FINANCE -> currency.format(snapshot.player.netWorth())
            MoreSubScreen.BUSINESS -> if (snapshot.pendingBuyoutOffers.isNotEmpty()) {
              "${snapshot.businesses.size} • ${snapshot.pendingBuyoutOffers.size} offer!"
            } else {
              "${snapshot.businesses.size} active"
            }
            MoreSubScreen.FAMILY_TREE -> "${snapshot.relationships.count { it.relationType.isFamily() }} kin"
            MoreSubScreen.RELATIONSHIPS -> "${snapshot.relationships.size} people"
            MoreSubScreen.PROPERTIES -> "${snapshot.properties.size} owned"
            MoreSubScreen.WORLD_MAP -> "${countriesCount.coerceAtLeast(snapshot.allCountriesState.size).coerceAtLeast(1)} nations"
            MoreSubScreen.NEWS -> "${snapshot.recentNews.size} stories"
            MoreSubScreen.SOCIAL_MEDIA -> "${snapshot.socialPosts.size} posts"
            MoreSubScreen.ACHIEVEMENTS -> "${snapshot.achievements.count { it.isUnlocked }}/${snapshot.achievements.size}"
            MoreSubScreen.SETTINGS -> "v${snapshot.world.saveVersion}"
          }
          MoreHubTile(
            screen = screen,
            badgeText = badge,
            onClick = { onSelectSubScreen(screen) },
            modifier = Modifier.weight(1f),
          )
        }
        if (rowItems.size == 1) {
          Spacer(modifier = Modifier.weight(1f))
        }
      }
    }

    item { Spacer(modifier = Modifier.height(12.dp)) }
  }
}

@Composable
private fun MoreHubTile(
  screen: MoreSubScreen,
  badgeText: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    onClick = onClick,
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(text = screen.emoji, style = MaterialTheme.typography.headlineSmall)
        Icon(
          imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(18.dp),
        )
      }
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = screen.title,
        style = MaterialTheme.typography.titleMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = screen.subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
      ) {
        Text(
          text = badgeText,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
fun MoreSubScreenContent(
  subScreen: MoreSubScreen,
  activeGame: LifeverseScreen.ActiveGame,
  countries: List<CountryConfig>,
  themeMode: ThemeMode,
  isBusy: Boolean,
  callbacks: MoreModuleCallbacks,
  onThemeModeChange: (ThemeMode) -> Unit,
  onSaveNow: () -> Unit,
  onRunIntegrityCheck: () -> Unit,
  onRestoreBackup: () -> Unit,
  onExitToSaveSlots: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val snapshot = activeGame.snapshot
  when (subScreen) {
    MoreSubScreen.FINANCE -> FinanceSubScreen(
      snapshot = snapshot,
      investmentOptions = activeGame.investmentOptions,
      isBusy = isBusy,
      callbacks = callbacks.financeProperty,
      modifier = modifier,
    )

    MoreSubScreen.BUSINESS -> BusinessSubScreen(
      snapshot = snapshot,
      isBusy = isBusy,
      callbacks = callbacks.business,
      modifier = modifier,
    )

    MoreSubScreen.FAMILY_TREE -> FamilyTreeSubScreen(
      snapshot = snapshot,
      isBusy = isBusy,
      callbacks = callbacks.relationships,
      modifier = modifier,
    )

    MoreSubScreen.RELATIONSHIPS -> RelationshipsSubScreen(
      snapshot = snapshot,
      isBusy = isBusy,
      callbacks = callbacks.relationships,
      modifier = modifier,
    )

    MoreSubScreen.PROPERTIES -> PropertiesSubScreen(
      snapshot = snapshot,
      propertyListings = activeGame.propertyListings,
      isBusy = isBusy,
      callbacks = callbacks.financeProperty,
      modifier = modifier,
    )

    MoreSubScreen.WORLD_MAP -> WorldMapSubScreen(
      snapshot = snapshot,
      countries = countries,
      relocationOptions = activeGame.relocationOptions,
      isBusy = isBusy,
      callbacks = callbacks.worldSocial,
      modifier = modifier,
    )

    MoreSubScreen.NEWS -> NewsSubScreen(
      snapshot = snapshot,
      countries = countries,
      modifier = modifier,
    )

    MoreSubScreen.SOCIAL_MEDIA -> SocialMediaSubScreen(
      snapshot = snapshot,
      isBusy = isBusy,
      callbacks = callbacks.worldSocial,
      modifier = modifier,
    )

    MoreSubScreen.ACHIEVEMENTS -> AchievementsSubScreen(snapshot, modifier)

    MoreSubScreen.SETTINGS -> SettingsSubScreen(
      snapshot = snapshot,
      themeMode = themeMode,
      isBusy = isBusy,
      onThemeModeChange = onThemeModeChange,
      onSaveNow = onSaveNow,
      onRunIntegrityCheck = onRunIntegrityCheck,
      onRestoreBackup = onRestoreBackup,
      onExitToSaveSlots = onExitToSaveSlots,
      modifier = modifier,
    )
  }
}

@Composable
private fun AchievementsSubScreen(snapshot: GameSnapshot, modifier: Modifier = Modifier) {
  val unlockedCount = snapshot.achievements.count { it.isUnlocked }
  val total = snapshot.achievements.size
  val pct = if (total > 0) (unlockedCount * 100) / total else 0
  val semantic = MaterialTheme.lifeverseColors

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      SectionCard {
        SectionHeader(title = "Milestones Progress", trailing = "$unlockedCount / $total")
        Spacer(modifier = Modifier.height(10.dp))
        StatProgressBar("Unlocked", pct, semantic.politicsGold)
      }
    }

    if (snapshot.achievements.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "Milestones unlock dynamically as you graduate, earn wealth, and enter civic leadership.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(snapshot.achievements, key = { it.code }) { badge ->
        SectionCard(
          containerColor = if (badge.isUnlocked) {
            MaterialTheme.colorScheme.surfaceContainerLowest
          } else {
            MaterialTheme.colorScheme.surfaceContainerLow
          },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = if (badge.isUnlocked) Icons.Filled.Check else Icons.Filled.Lock,
              contentDescription = null,
              tint = if (badge.isUnlocked) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(text = badge.title, style = MaterialTheme.typography.titleSmall)
              Text(
                text = badge.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (badge.unlockedYear != null) {
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = badge.unlockedYear.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSubScreen(
  snapshot: GameSnapshot,
  themeMode: ThemeMode,
  isBusy: Boolean,
  onThemeModeChange: (ThemeMode) -> Unit,
  onSaveNow: () -> Unit,
  onRunIntegrityCheck: () -> Unit,
  onRestoreBackup: () -> Unit,
  onExitToSaveSlots: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var confirmRestore by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Theme Switcher
    item {
      SectionCard {
        SectionHeader(title = "Appearance")
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = "Select Light, Dark, or System appearance.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ThemeMode.entries.forEach { mode ->
            FilterChip(
              selected = themeMode == mode,
              onClick = { onThemeModeChange(mode) },
              label = { Text(mode.label) },
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    // Save, Integrity & Backup Controls
    item {
      SectionCard {
        SectionHeader(title = "Save & Integrity Controls")
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = onSaveNow,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Text("Save Now & Refresh Backup")
          }
          OutlinedButton(
            onClick = onRunIntegrityCheck,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Text("Run SQLite Integrity Check")
          }
          OutlinedButton(
            onClick = { confirmRestore = true },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Text("Restore Latest Backup")
          }
        }
      }
    }

    // Seed & Version Diagnostics
    item {
      SectionCard {
        SectionHeader(title = "Simulation & Diagnostics")
        Spacer(modifier = Modifier.height(8.dp))
        ProfileKeyValueRow("Save Slot ID", snapshot.world.saveSlotId)
        ProfileKeyValueRow("Deterministic Seed", snapshot.world.seed.toString())
        ProfileKeyValueRow("Save Schema Version", "v${snapshot.world.saveVersion}")
        ProfileKeyValueRow("Country Config Version", "${snapshot.countryConfig.id} v${snapshot.countryConfig.configVersion}")
        ProfileKeyValueRow("Total Events Logged", snapshot.totalEventCount.toString())
        ProfileKeyValueRow("Last Age-Up Time", "${snapshot.lastAgeUpDurationMs} ms", showDivider = false)
      }
    }

    item {
      OutlinedButton(
        onClick = onExitToSaveSlots,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
          contentColor = MaterialTheme.colorScheme.primary,
        ),
      ) {
        Text("Return to Save Slots", fontWeight = FontWeight.SemiBold)
      }
    }
  }

  if (confirmRestore) {
    AlertDialog(
      onDismissRequest = { confirmRestore = false },
      title = { Text("Restore Backup?") },
      text = { Text("Revert the current timeline to the last saved backup file?") },
      confirmButton = {
        Button(
          onClick = {
            confirmRestore = false
            onRestoreBackup()
          },
        ) {
          Text("Restore")
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmRestore = false }) {
          Text("Cancel")
        }
      },
    )
  }
}

private fun RelationshipType.isFamily(): Boolean =
  when (this) {
    RelationshipType.PARENT,
    RelationshipType.SIBLING,
    RelationshipType.SPOUSE,
    RelationshipType.CHILD,
    RelationshipType.EXTENDED -> true
    else -> false
  }
