package com.lifeverse.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.lifeverse.R
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DatabaseHealthReport
import com.lifeverse.core.model.SaveSlotSummary
import com.lifeverse.di.ThemeMode
import com.lifeverse.ui.components.BannerStrip
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.preview.PreviewData
import com.lifeverse.ui.theme.LIFEVERSETheme
import com.lifeverse.ui.theme.lifeverseColors
import com.lifeverse.update.AppUpdateState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSlotsScreen(
  slots: List<SaveSlotSummary>,
  countries: List<CountryConfig>,
  themeMode: ThemeMode,
  isLoading: Boolean,
  errorMessage: String?,
  statusMessage: String?,
  healthReportBanner: DatabaseHealthReport?,
  appUpdateState: AppUpdateState = AppUpdateState.Idle,
  appVersionName: String = "0.5.0",
  onCreateNewLife: () -> Unit,
  onLoadSlot: (String) -> Unit,
  onRestoreBackup: (String) -> Unit,
  onDeleteSlot: (String) -> Unit,
  onRefresh: () -> Unit,
  onCycleThemeMode: () -> Unit,
  onCheckForUpdate: () -> Unit = {},
  onDownloadUpdate: () -> Unit = {},
  onDismissUpdate: () -> Unit = {},
  onDismissError: () -> Unit,
  onDismissStatus: () -> Unit,
  onDismissHealthReport: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var slotPendingDelete by remember { mutableStateOf<SaveSlotSummary?>(null) }
  var slotPendingRestore by remember { mutableStateOf<SaveSlotSummary?>(null) }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background,
        ),
        title = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Image(
              painter = painterResource(id = R.drawable.lifeverse_logo),
              contentDescription = "LifeVerse logo",
              modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp)),
              contentScale = ContentScale.Crop,
            )
            Column {
              Text(
                text = "LIFEVERSE",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
              )
              Text(
                text = "\uD83C\uDF0D Life \u2022 Career \u2022 Politics \u2022 v$appVersionName",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        actions = {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            onClick = onCycleThemeMode,
          ) {
            Text(
              text = when (themeMode) {
                ThemeMode.SYSTEM -> "\uD83C\uDF17 Auto"
                ThemeMode.LIGHT -> "\u2600\uFE0F Light"
                ThemeMode.DARK -> "\uD83C\uDF19 Dark"
              },
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          IconButton(onClick = onRefresh, enabled = !isLoading) {
            Icon(
              imageVector = Icons.Filled.Refresh,
              contentDescription = "Refresh saves",
            )
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      if (isLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        item {
          BannerStrip(
            errorMessage = errorMessage,
            statusMessage = statusMessage,
            healthReport = healthReportBanner,
            onDismissError = onDismissError,
            onDismissStatus = onDismissStatus,
            onDismissHealth = onDismissHealthReport,
          )
        }

        item {
          AppUpdateBannerCard(
            updateState = appUpdateState,
            onCheckForUpdate = onCheckForUpdate,
            onDownloadOrInstall = onDownloadUpdate,
            onDismiss = onDismissUpdate,
          )
        }

        item {
          HeroCreateLifeCard(
            saveCount = slots.size,
            onCreateNewLife = onCreateNewLife,
          )
        }

        item {
          SectionHeader(
            title = "\uD83D\uDCBE Saved Lives",
            trailing = "${slots.size} ${if (slots.size == 1) "slot" else "slots"}",
          )
        }

        if (slots.isEmpty()) {
          item {
            SectionCard(
              containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
              ) {
                Text(text = "\uD83C\uDF31", style = MaterialTheme.typography.displaySmall)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                  text = "No saved lives yet",
                  style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                  text = "\u2728 Tap Create New Life to start.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        } else {
          items(slots, key = { it.slotId }) { slot ->
            val country = countries.firstOrNull { it.id == slot.countryId }
            SaveSlotCard(
              slot = slot,
              flagEmoji = country?.flagEmoji ?: countryFlagFallback(slot.countryId),
              formattedWealth = country?.currency?.format(slot.wealth)
                ?: formatFallbackWealth(slot.currencySymbol, slot.wealth),
              isBusy = isLoading,
              onLoad = { onLoadSlot(slot.slotId) },
              onRestoreBackup = { slotPendingRestore = slot },
              onDelete = { slotPendingDelete = slot },
            )
          }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
      }
    }
  }

  slotPendingDelete?.let { slot ->
    AlertDialog(
      onDismissRequest = { slotPendingDelete = null },
      title = { Text("Delete Save Slot?") },
      text = {
        Text("Permanently remove \"${slot.playerName}\" (${slot.slotName}) and its backup? This cannot be undone.")
      },
      confirmButton = {
        Button(
          onClick = {
            slotPendingDelete = null
            onDeleteSlot(slot.slotId)
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
          Text("Delete")
        }
      },
      dismissButton = {
        TextButton(onClick = { slotPendingDelete = null }) {
          Text("Cancel")
        }
      },
    )
  }

  slotPendingRestore?.let { slot ->
    AlertDialog(
      onDismissRequest = { slotPendingRestore = null },
      title = { Text("Restore Backup?") },
      text = {
        Text("Replace the active snapshot of \"${slot.playerName}\" with its most recent backup and load it now?")
      },
      confirmButton = {
        Button(
          onClick = {
            slotPendingRestore = null
            onRestoreBackup(slot.slotId)
          },
        ) {
          Text("Restore & Load")
        }
      },
      dismissButton = {
        TextButton(onClick = { slotPendingRestore = null }) {
          Text("Cancel")
        }
      },
    )
  }
}

@Composable
private fun HeroCreateLifeCard(
  saveCount: Int,
  onCreateNewLife: () -> Unit,
) {
  SectionCard(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
  ) {
    Text(
      text = "\u2728 OPEN WORLD LIFE SIM",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.primary,
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = if (saveCount == 0) "Begin your story \uD83C\uDF31" else "Start another life \uD83C\uDF31",
      style = MaterialTheme.typography.headlineSmall,
      color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      text = "\uD83D\uDD12 Offline SQLite \u2022 Forge any path from birth",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(14.dp))
    Button(
      onClick = onCreateNewLife,
      modifier = Modifier
        .fillMaxWidth()
        .height(48.dp),
      shape = RoundedCornerShape(14.dp),
    ) {
      Text("\u2728 Create New Life", style = MaterialTheme.typography.labelLarge)
    }
  }
}

@Composable
private fun SaveSlotCard(
  slot: SaveSlotSummary,
  flagEmoji: String,
  formattedWealth: String,
  isBusy: Boolean,
  onLoad: () -> Unit,
  onRestoreBackup: () -> Unit,
  onDelete: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors

  SectionCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(text = flagEmoji, style = MaterialTheme.typography.titleLarge)
          Column {
            Text(
              text = slot.playerName,
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${slot.countryName} • Age ${slot.age} • Year ${slot.currentYear}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      CurrencyPill(formattedAmount = formattedWealth)
    }

    Spacer(modifier = Modifier.height(10.dp))
    Text(
      text = slot.occupationTitle,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
    if (slot.slotName != slot.playerName) {
      Text(
        text = "Slot: ${slot.slotName}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      StatusMiniChip(
        label = if (slot.isAlive) "\u2764\uFE0F Alive" else "\uD83D\uDD4A\uFE0F Deceased",
        tint = if (slot.isAlive) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      StatusMiniChip(
        label = "\uD83D\uDCBE v${slot.schemaVersion}",
        tint = MaterialTheme.colorScheme.primary,
      )
      StatusMiniChip(
        label = if (slot.hasBackup) "\uD83D\uDEE1\uFE0F Backup" else "No Backup",
        tint = if (slot.hasBackup) semantic.wealth else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      StatusMiniChip(
        label = if (slot.isHealthy) "\uD83D\uDC9A Healthy" else "\u26A0\uFE0F Risk",
        tint = if (slot.isHealthy) semantic.health else semantic.stress,
      )
    }

    Spacer(modifier = Modifier.height(12.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Button(
        onClick = onLoad,
        enabled = !isBusy,
        modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(12.dp),
      ) {
        Text("\u25B6\uFE0F Load")
      }

      if (slot.hasBackup) {
        OutlinedButton(
          onClick = onRestoreBackup,
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
        ) {
          Text("\u267B\uFE0F Restore")
        }
      }

      IconButton(
        onClick = onDelete,
        enabled = !isBusy,
      ) {
        Icon(
          imageVector = Icons.Filled.Delete,
          contentDescription = "Delete save slot",
          tint = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
private fun StatusMiniChip(
  label: String,
  tint: Color,
) {
  Surface(
    shape = RoundedCornerShape(6.dp),
    color = tint.copy(alpha = 0.12f),
  ) {
    Text(
      text = label,
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
      style = MaterialTheme.typography.labelSmall,
      color = tint,
      maxLines = 1,
    )
  }
}

private fun countryFlagFallback(countryId: String): String =
  when (countryId) {
    "IN" -> "\uD83C\uDDEE\uD83C\uDDF3"
    "US" -> "\uD83C\uDDFA\uD83C\uDDF8"
    "UK" -> "\uD83C\uDDEC\uD83C\uDDE7"
    else -> "\uD83C\uDF0D"
  }

private fun formatFallbackWealth(symbol: String, amount: Long): String {
  val negative = amount < 0
  val abs = if (negative) -amount else amount
  val raw = when {
    abs >= 1_000_000L -> "${abs / 1_000_000L}M"
    abs >= 10_000L -> "${abs / 1_000L}K"
    else -> abs.toString()
  }
  return if (negative) "-$symbol$raw" else "$symbol$raw"
}

@Composable
private fun AppUpdateBannerCard(
  updateState: AppUpdateState,
  onCheckForUpdate: () -> Unit,
  onDownloadOrInstall: () -> Unit,
  onDismiss: () -> Unit,
) {
  when (updateState) {
    AppUpdateState.Idle -> Unit
    AppUpdateState.Checking -> {
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text("\uD83D\uDD04 Checking for updates...", style = MaterialTheme.typography.labelMedium)
      }
    }
    is AppUpdateState.UpToDate -> Unit
    is AppUpdateState.UpdateAvailable -> {
      SectionCard(
        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "\uD83D\uDE80 Update Ready: v${updateState.manifest.versionName}",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
            )
            if (updateState.manifest.releaseNotes.isNotBlank()) {
              Text(
                text = updateState.manifest.releaseNotes,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Button(onClick = onDownloadOrInstall, shape = RoundedCornerShape(10.dp)) {
            Text("\u2B07\uFE0F Update")
          }
        }
      }
    }
    is AppUpdateState.Downloading -> {
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(
          text = "\u2B07\uFE0F Downloading v${updateState.manifest.versionName}... ${updateState.progressPct}%",
          style = MaterialTheme.typography.labelMedium,
        )
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
          progress = { updateState.progressPct / 100f },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
    is AppUpdateState.ReadyToInstall -> {
      SectionCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "\u2705 v${updateState.manifest.versionName} ready to install",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
          )
          Button(onClick = onDownloadOrInstall, shape = RoundedCornerShape(10.dp)) {
            Text("\uD83D\uDCE6 Install")
          }
        }
      }
    }
    is AppUpdateState.Error -> {
      SectionCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "\u26A0\uFE0F ${updateState.message}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
          )
          TextButton(onClick = onDismiss) { Text("OK") }
        }
      }
    }
  }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun SaveSlotsScreenPreview() {
  LIFEVERSETheme {
    SaveSlotsScreen(
      slots = listOf(PreviewData.sampleSaveSlot),
      countries = listOf(PreviewData.indiaConfig),
      themeMode = ThemeMode.LIGHT,
      isLoading = false,
      errorMessage = null,
      statusMessage = null,
      healthReportBanner = null,
      onCreateNewLife = {},
      onLoadSlot = {},
      onRestoreBackup = {},
      onDeleteSlot = {},
      onRefresh = {},
      onCycleThemeMode = {},
      onDismissError = {},
      onDismissStatus = {},
      onDismissHealthReport = {},
    )
  }
}
