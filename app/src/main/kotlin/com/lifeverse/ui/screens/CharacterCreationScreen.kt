package com.lifeverse.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.lifeverse.core.model.BackgroundTier
import com.lifeverse.core.model.Difficulty
import com.lifeverse.core.model.Gender
import com.lifeverse.core.model.PersonalityTraits
import com.lifeverse.core.model.SimDate
import com.lifeverse.core.model.StartingScenario
import com.lifeverse.ui.LifeverseScreen
import com.lifeverse.ui.TraitKind
import com.lifeverse.ui.components.BannerStrip
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.preview.PreviewData
import com.lifeverse.ui.theme.LIFEVERSETheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CharacterCreationScreen(
  state: LifeverseScreen.CharacterCreator,
  isLoading: Boolean,
  errorMessage: String?,
  onBack: () -> Unit,
  onNameChange: (String) -> Unit,
  onSlotNameChange: (String) -> Unit,
  onRandomizeName: () -> Unit,
  onSelectGender: (Gender) -> Unit,
  onSelectCountry: (String) -> Unit,
  onSelectCity: (String) -> Unit,
  onBirthDateChange: (year: Int, month: Int, day: Int) -> Unit,
  onSelectFamilyBackground: (String) -> Unit,
  onSelectEconomicTier: (BackgroundTier) -> Unit,
  onTraitChange: (TraitKind, Int) -> Unit,
  onRandomizeTraits: () -> Unit,
  onResetTraitsBalanced: () -> Unit,
  onSelectScenario: (StartingScenario) -> Unit,
  onSelectDifficulty: (Difficulty) -> Unit,
  onSeedChange: (String) -> Unit,
  onRandomizeSeed: () -> Unit,
  onStartLife: () -> Unit,
  onDismissError: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val selectedCountry = state.selectedCountry
  val cities = selectedCountry?.allCities().orEmpty()
  val familyOptions = selectedCountry?.familyBackgroundOptions.orEmpty().ifEmpty {
    listOf("Nuclear Family", "Single-Parent Home", "Extended Family")
  }
  val maxDay = SimDate.daysInMonth(state.birthYear, state.birthMonth)

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background,
        ),
        navigationIcon = {
          IconButton(onClick = onBack, enabled = !isLoading) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = "Back to save slots",
            )
          }
        },
        title = {
          Column {
            Text("Create New Life", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Customize origin, traits & deterministic seed",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
      )
    },
    bottomBar = {
      Surface(
        tonalElevation = 3.dp,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      ) {
        Button(
          onClick = onStartLife,
          enabled = !isLoading && state.fullName.isNotBlank(),
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .height(50.dp),
          shape = RoundedCornerShape(14.dp),
        ) {
          Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = if (isLoading) "Creating Life..." else "Start Life",
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }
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
        if (!errorMessage.isNullOrBlank()) {
          item {
            BannerStrip(
              errorMessage = errorMessage,
              statusMessage = null,
              healthReport = null,
              onDismissError = onDismissError,
              onDismissStatus = {},
              onDismissHealth = {},
            )
          }
        }

        // 1. Identity
        item {
          SectionCard {
            SectionHeader(title = "Identity")
            Spacer(modifier = Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = state.fullName,
                onValueChange = onNameChange,
                label = { Text("Full Name") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedButton(
                onClick = onRandomizeName,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
              ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Randomize name", modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Random")
              }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
              value = state.slotName,
              onValueChange = onSlotNameChange,
              label = { Text("Save Slot Label") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
              text = "Gender",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Gender.entries.forEach { gender ->
                FilterChip(
                  selected = state.gender == gender,
                  onClick = { onSelectGender(gender) },
                  label = { Text(gender.label) },
                )
              }
            }
          }
        }

        // 2. Birth Country & City
        item {
          SectionCard {
            SectionHeader(title = "Birth Country & City")
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              state.countries.forEach { country ->
                val selected = country.id == state.countryId
                Surface(
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(14.dp),
                  color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                  } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                  },
                  border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                  ),
                  onClick = { onSelectCountry(country.id) },
                ) {
                  Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(text = country.flagEmoji, style = MaterialTheme.typography.headlineSmall)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = country.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                      )
                      Text(
                        text = "${country.systemName} • ${country.currency.code} (${country.currency.symbol})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            }

            if (cities.isNotEmpty()) {
              Spacer(modifier = Modifier.height(12.dp))
              Text(
                text = "Birth City",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(modifier = Modifier.height(6.dp))
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                cities.forEach { city ->
                  FilterChip(
                    selected = city.id == state.cityId,
                    onClick = { onSelectCity(city.id) },
                    label = { Text(city.name) },
                  )
                }
              }
            }
          }
        }

        // 3. Birth Date
        item {
          SectionCard {
            SectionHeader(
              title = "Birth Date",
              trailing = SimDate(
                state.birthYear,
                state.birthMonth,
                state.birthDay.coerceIn(1, maxDay),
              ).formatReadable(),
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              DateAdjusterTile(
                label = "Year",
                valueText = state.birthYear.toString(),
                onDecrement = { onBirthDateChange(state.birthYear - 1, state.birthMonth, state.birthDay) },
                onIncrement = { onBirthDateChange(state.birthYear + 1, state.birthMonth, state.birthDay) },
                modifier = Modifier.weight(1f),
              )
              DateAdjusterTile(
                label = "Month",
                valueText = state.birthMonth.toString().padStart(2, '0'),
                onDecrement = {
                  val nextMonth = if (state.birthMonth <= 1) 12 else state.birthMonth - 1
                  onBirthDateChange(state.birthYear, nextMonth, state.birthDay)
                },
                onIncrement = {
                  val nextMonth = if (state.birthMonth >= 12) 1 else state.birthMonth + 1
                  onBirthDateChange(state.birthYear, nextMonth, state.birthDay)
                },
                modifier = Modifier.weight(1f),
              )
              DateAdjusterTile(
                label = "Day",
                valueText = state.birthDay.coerceIn(1, maxDay).toString().padStart(2, '0'),
                onDecrement = {
                  val nextDay = if (state.birthDay <= 1) maxDay else state.birthDay - 1
                  onBirthDateChange(state.birthYear, state.birthMonth, nextDay)
                },
                onIncrement = {
                  val nextDay = if (state.birthDay >= maxDay) 1 else state.birthDay + 1
                  onBirthDateChange(state.birthYear, state.birthMonth, nextDay)
                },
                modifier = Modifier.weight(1f),
              )
            }
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(1990, 1998, 2004, 2010, 2020).forEach { presetYear ->
                FilterChip(
                  selected = state.birthYear == presetYear,
                  onClick = { onBirthDateChange(presetYear, state.birthMonth, state.birthDay) },
                  label = { Text(presetYear.toString()) },
                )
              }
            }
          }
        }

        // 4. Family Background & Starting Economic Tier
        item {
          SectionCard {
            SectionHeader(title = "Origin & Economic Tier")
            Spacer(modifier = Modifier.height(10.dp))
            Text(
              text = "Family Background",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              familyOptions.forEach { option ->
                FilterChip(
                  selected = state.familyBackgroundLabel == option,
                  onClick = { onSelectFamilyBackground(option) },
                  label = { Text(option) },
                )
              }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
              text = "Starting Economic Tier",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              BackgroundTier.entries.forEach { tier ->
                val selected = state.economicTier == tier
                val formattedStartingCash = selectedCountry?.let { country ->
                  country.currency.startingCashByTier[tier]?.let { amount ->
                    country.currency.format(amount)
                  }
                }
                Surface(
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(12.dp),
                  color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                  } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                  },
                  border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                  ),
                  onClick = { onSelectEconomicTier(tier) },
                ) {
                  Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(text = tier.label, style = MaterialTheme.typography.titleSmall)
                      Text(
                        text = tier.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    if (formattedStartingCash != null) {
                      Spacer(modifier = Modifier.width(8.dp))
                      Text(
                        text = formattedStartingCash,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                }
              }
            }
          }
        }

        // 5. Nine Personality Trait Sliders
        item {
          SectionCard {
            SectionHeader(
              title = "Personality Traits",
              trailing = "${state.traits.totalPoints()} / 900 pts",
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = onRandomizeTraits,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Randomize Traits")
              }
              OutlinedButton(
                onClick = onResetTraitsBalanced,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Balanced (50)")
              }
            }
            Spacer(modifier = Modifier.height(10.dp))

            TraitKind.entries.forEach { kind ->
              val value = traitValue(state.traits, kind)
              Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(text = kind.label, style = MaterialTheme.typography.titleSmall)
                  Text(
                    text = value.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
                Text(
                  text = kind.description,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                  value = value.toFloat(),
                  onValueChange = { onTraitChange(kind, it.toInt()) },
                  valueRange = 0f..100f,
                )
              }
            }
          }
        }

        // 6. Scenario, Difficulty & Deterministic Seed
        item {
          SectionCard {
            SectionHeader(title = "Scenario, Difficulty & Seed")
            Spacer(modifier = Modifier.height(10.dp))
            Text(
              text = "Starting Scenario",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              StartingScenario.entries.forEach { scenario ->
                val selected = state.scenario == scenario
                Surface(
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(12.dp),
                  color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                  } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                  },
                  border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                  ),
                  onClick = { onSelectScenario(scenario) },
                ) {
                  Column(modifier = Modifier.padding(12.dp)) {
                    Text(text = scenario.label, style = MaterialTheme.typography.titleSmall)
                    Text(
                      text = scenario.description,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
              text = "Difficulty",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Difficulty.entries.forEach { diff ->
                FilterChip(
                  selected = state.difficulty == diff,
                  onClick = { onSelectDifficulty(diff) },
                  label = { Text(diff.label) },
                )
              }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = state.difficulty.description,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(14.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = state.seedText,
                onValueChange = { input ->
                  if (input.isEmpty() || input.all { it.isDigit() || it == '-' }) {
                    onSeedChange(input)
                  }
                },
                label = { Text("Deterministic Seed") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
              )
              OutlinedButton(
                onClick = onRandomizeSeed,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
              ) {
                Text("New Seed")
              }
            }
          }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
      }
    }
  }
}

@Composable
private fun DateAdjusterTile(
  label: String,
  valueText: String,
  onDecrement: () -> Unit,
  onIncrement: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = valueText,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        TextButton(
          onClick = onDecrement,
          contentPadding = PaddingValues(0.dp),
        ) {
          Text("−", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(
          onClick = onIncrement,
          contentPadding = PaddingValues(0.dp),
        ) {
          Text("+", style = MaterialTheme.typography.titleMedium)
        }
      }
    }
  }
}

private fun traitValue(traits: PersonalityTraits, kind: TraitKind): Int =
  when (kind) {
    TraitKind.AMBITION -> traits.ambition
    TraitKind.INTELLIGENCE -> traits.intelligence
    TraitKind.CREATIVITY -> traits.creativity
    TraitKind.DISCIPLINE -> traits.discipline
    TraitKind.CHARISMA -> traits.charisma
    TraitKind.EMPATHY -> traits.empathy
    TraitKind.SOCIABILITY -> traits.sociability
    TraitKind.RISK_TOLERANCE -> traits.riskTolerance
    TraitKind.PATIENCE -> traits.patience
  }

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun CharacterCreationPreview() {
  LIFEVERSETheme {
    CharacterCreationScreen(
      state = PreviewData.sampleCreatorState,
      isLoading = false,
      errorMessage = null,
      onBack = {},
      onNameChange = {},
      onSlotNameChange = {},
      onRandomizeName = {},
      onSelectGender = {},
      onSelectCountry = {},
      onSelectCity = {},
      onBirthDateChange = { _, _, _ -> },
      onSelectFamilyBackground = {},
      onSelectEconomicTier = {},
      onTraitChange = { _, _ -> },
      onRandomizeTraits = {},
      onResetTraitsBalanced = {},
      onSelectScenario = {},
      onSelectDifficulty = {},
      onSeedChange = {},
      onRandomizeSeed = {},
      onStartLife = {},
      onDismissError = {},
    )
  }
}
