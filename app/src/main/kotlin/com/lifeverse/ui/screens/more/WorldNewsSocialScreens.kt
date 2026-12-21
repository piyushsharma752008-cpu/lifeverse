package com.lifeverse.ui.screens.more

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.RelocationEligibility
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.DiplomacyRelation
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.MacroCycle
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.components.countryDisplayLabel
import com.lifeverse.ui.components.countryFlagEmoji
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors

@Composable
fun WorldMapSubScreen(
  snapshot: GameSnapshot,
  countries: List<CountryConfig>,
  relocationOptions: List<RelocationEligibility>,
  isBusy: Boolean,
  callbacks: WorldSocialCallbacks,
  modifier: Modifier = Modifier,
) {
  val semantic = MaterialTheme.lifeverseColors
  val statesByCountry = remember(snapshot.allCountriesState, snapshot.countryState) {
    val map = snapshot.allCountriesState.associateBy { it.countryId }.toMutableMap()
    map[snapshot.countryState.countryId] = snapshot.countryState
    map
  }
  val allConfigs = remember(countries, snapshot.countryConfig) {
    if (countries.isNotEmpty()) countries else listOf(snapshot.countryConfig)
  }
  val relocByCountry = remember(relocationOptions) {
    relocationOptions.associateBy { it.targetCountryId }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Global Macro Snapshot
    item {
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        SectionHeader(title = "Global Macro Snapshot", trailing = "Year ${snapshot.world.currentDate.year}")
        Spacer(modifier = Modifier.height(6.dp))
        ProfileKeyValueRow("Global GDP Growth", "${snapshot.world.globalGdpGrowthPct}%")
        ProfileKeyValueRow("Global Inflation Index", "${snapshot.world.inflationIndex}x")
        ProfileKeyValueRow("Tracked Nations", "${allConfigs.size} Sovereign Powers", showDivider = false)
      }
    }

    // 4-Country World Map Cards
    item {
      SectionHeader(title = "World Nations", trailing = "${allConfigs.size} countries")
    }

    items(allConfigs, key = { it.id }) { country ->
      val runtime = statesByCountry[country.id]
      val isHome = country.id == snapshot.world.activeCountryId
      val cycle = runtime?.macroCycle ?: MacroCycle.STEADY
      val cycleColor = when (cycle) {
        MacroCycle.EXPANSION -> semantic.health
        MacroCycle.STEADY -> MaterialTheme.colorScheme.primary
        MacroCycle.SLOWDOWN -> semantic.happiness
        MacroCycle.RECESSION -> MaterialTheme.colorScheme.error
      }
      val rulingPartyName = remember(runtime?.rulingPartyId, snapshot.parties, country.defaultParties) {
        val id = runtime?.rulingPartyId
        snapshot.parties.firstOrNull { it.id == id }?.name
          ?: country.defaultParties.firstOrNull { it.id == id || it.isRuling }?.name
          ?: "Coalition Government"
      }
      val reloc = relocByCountry[country.id]

      SectionCard(
        borderColor = if (isHome) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(text = country.flagEmoji, style = MaterialTheme.typography.headlineSmall)
            Column {
              Text(text = country.name, style = MaterialTheme.typography.titleMedium)
              Text(
                text = "${country.systemName} • ${country.currency.code}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isHome) {
              StatusBadgePill(text = "Home Nation", accentColor = semantic.health)
            }
            StatusBadgePill(text = cycle.label, accentColor = cycleColor)
          }
        }

        Spacer(modifier = Modifier.height(10.dp))
        ProfileKeyValueRow("GDP Growth", "${runtime?.gdpGrowthPct ?: country.baseGdpGrowthPct}%")
        ProfileKeyValueRow("Inflation", "${runtime?.inflationPct ?: country.baseInflationPct}%")
        ProfileKeyValueRow("Unemployment", "${runtime?.unemploymentPct ?: country.baseUnemploymentPct}%")
        ProfileKeyValueRow("Ruling Party", rulingPartyName)
        ProfileKeyValueRow("Next Election", "Year ${runtime?.nextElectionYear ?: (snapshot.world.currentDate.year + country.electionCycleYears)}")
        if (runtime != null) {
          ProfileKeyValueRow("Gov. Approval / Diplomacy", "${runtime.governmentApproval}% / ${runtime.diplomacyScore}/100", showDivider = false)
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          StatProgressBar(
            label = "Healthcare Index",
            value = runtime?.healthcareIndex ?: 70,
            accentColor = semantic.health,
            modifier = Modifier.weight(1f),
          )
          StatProgressBar(
            label = "Education Index",
            value = runtime?.educationIndex ?: 70,
            accentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
          )
        }

        if (!isHome) {
          Spacer(modifier = Modifier.height(10.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = reloc?.visaPathwayLabel ?: "International Relocation",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
              if (reloc != null) {
                Text(
                  text = "Move Cost: ${snapshot.countryConfig.currency.format(reloc.relocationCostLocal)}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (reloc?.isEligible == true && snapshot.player.isAlive) {
              val defaultCity = country.allCities().firstOrNull()?.id.orEmpty()
              Button(
                onClick = {
                  if (defaultCity.isNotBlank()) {
                    callbacks.onRelocateToCountry(country.id, defaultCity)
                  }
                },
                enabled = !isBusy && defaultCity.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Relocate")
              }
            } else {
              OutlinedButton(
                onClick = callbacks.onOpenExamsAndVisas,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Check Visas")
              }
            }
          }
        }
      }
    }

    // Bilateral Diplomacy & Trade Matrix
    if (snapshot.diplomacyRelations.isNotEmpty()) {
      item {
        SectionHeader(
          title = "Bilateral Diplomacy & Trade Matrix",
          trailing = "${snapshot.diplomacyRelations.size} treaties",
        )
      }
      items(
        snapshot.diplomacyRelations,
        key = { "${it.countryAId}_${it.countryBId}" },
      ) { relation ->
        DiplomacyRelationCard(relation = relation, countries = allConfigs)
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}

@Composable
private fun DiplomacyRelationCard(
  relation: DiplomacyRelation,
  countries: List<CountryConfig>,
) {
  val semantic = MaterialTheme.lifeverseColors
  val labelA = countryDisplayLabel(relation.countryAId, countries)
  val labelB = countryDisplayLabel(relation.countryBId, countries)

  SectionCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "$labelA  ↔  $labelB",
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.weight(1f),
      )
      StatusBadgePill(
        text = "Standing ${relation.diplomaticStanding}/100",
        accentColor = if (relation.diplomaticStanding >= 65) semantic.health else semantic.happiness,
      )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      StatProgressBar("Trade Openness", relation.tradeOpennessScore, semantic.wealth, modifier = Modifier.weight(1f))
      StatProgressBar("Visa Ease", relation.visaEaseScore, MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
    }
    if (relation.summary.isNotBlank()) {
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = relation.summary,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun NewsSubScreen(
  snapshot: GameSnapshot,
  countries: List<CountryConfig>,
  modifier: Modifier = Modifier,
) {
  val categories = remember(snapshot.recentNews) {
    listOf("All") + snapshot.recentNews.map { it.category }.distinct()
  }
  val nationIds = remember(snapshot.recentNews) {
    listOf("ALL") + snapshot.recentNews.map { it.countryId }.distinct()
  }
  var selectedCategory by remember { mutableStateOf("All") }
  var selectedCountryId by remember { mutableStateOf("ALL") }

  val filteredNews = remember(snapshot.recentNews, selectedCategory, selectedCountryId) {
    snapshot.recentNews.asReversed().filter { item ->
      (selectedCategory == "All" || item.category == selectedCategory) &&
        (selectedCountryId == "ALL" || item.countryId == selectedCountryId)
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(title = "World & National Press", trailing = "${filteredNews.size} articles")
        if (categories.size > 2) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            categories.forEach { cat ->
              FilterChip(
                selected = selectedCategory == cat,
                onClick = { selectedCategory = cat },
                label = { Text(cat) },
              )
            }
          }
        }
        if (nationIds.size > 2) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            nationIds.forEach { code ->
              FilterChip(
                selected = selectedCountryId == code,
                onClick = { selectedCountryId = code },
                label = {
                  Text(
                    if (code == "ALL") "All Nations" else "${countryFlagEmoji(code, countries)} $code",
                  )
                },
              )
            }
          }
        }
      }
    }

    if (filteredNews.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No headlines match this filter yet. Advance years or shift categories to view world developments.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      itemsIndexed(filteredNews, key = { idx, item -> "${idx}_${item.id}_${item.year}_${item.month}" }) { _, item ->
        SectionCard {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            StatusBadgePill(
              text = "${item.category} • ${item.impactTag}",
              accentColor = MaterialTheme.lifeverseColors.happinessSky,
            )
            Text(
              text = "${item.month.toString().padStart(2, '0')}/${item.year} • ${countryFlagEmoji(item.countryId, countries)} ${item.countryId}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(text = item.headline, style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(3.dp))
          Text(
            text = item.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}

@Composable
fun SocialMediaSubScreen(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: WorldSocialCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val semantic = MaterialTheme.lifeverseColors
  var draftPost by remember { mutableStateOf("") }
  val likedPosts = remember { mutableStateMapOf<Long, Boolean>() }
  val repostedPosts = remember { mutableStateMapOf<Long, Boolean>() }

  val orderedPosts = remember(snapshot.socialPosts) {
    snapshot.socialPosts.sortedWith(compareByDescending<com.lifeverse.core.model.SocialPost> { it.year }.thenByDescending { it.month }.thenByDescending { it.id })
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Public Presence Stats
    item {
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        SectionHeader(
          title = "Public Presence & Celebrity",
          trailing = "${snapshot.fameProfile.celebrityTier.label} • ${snapshot.fameProfile.followersCount} followers",
        )
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar("Fame Score", snapshot.fameProfile.fameScore, semantic.politicsGold)
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar("Reputation", player.reputation, semantic.reputation)
        Spacer(modifier = Modifier.height(8.dp))
        StatProgressBar("Public Approval", snapshot.fameProfile.publicApproval, semantic.happinessSky)
      }
    }

    // Post Composer
    if (player.isAlive) {
      item {
        SectionCard {
          SectionHeader(title = "Compose Update", trailing = "${draftPost.length}/220")
          Spacer(modifier = Modifier.height(8.dp))
          OutlinedTextField(
            value = draftPost,
            onValueChange = { if (it.length <= 220) draftPost = it },
            placeholder = { Text("Share news on your career, ventures, exams, or public views...") },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          )
          Spacer(modifier = Modifier.height(8.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf(
              "Excited for the next chapter as ${player.occupationTitle}!",
              "Big milestones ahead in ${snapshot.countryConfig.name}.",
              "Grateful for family and mentors pushing me forward.",
            ).forEachIndexed { idx, prompt ->
              val label = when (idx) {
                0 -> "Career Take"
                1 -> "Market Note"
                else -> "Gratitude"
              }
              FilterChip(
                selected = false,
                onClick = { draftPost = prompt },
                label = { Text(label) },
              )
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          Button(
            onClick = {
              val trimmed = draftPost.trim()
              if (trimmed.isNotEmpty()) {
                callbacks.onPublishSocialPost(trimmed)
                draftPost = ""
              }
            },
            enabled = !isBusy && draftPost.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
          ) {
            Text("Publish Post")
          }
        }
      }
    }

    if (orderedPosts.isEmpty()) {
      item {
        SectionCard {
          Text("Quiet Timeline", style = MaterialTheme.typography.titleMedium)
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "Publish a status update above or reach career, exam, and business milestones to spark viral commentary.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(orderedPosts, key = { it.id }) { post ->
        val isLiked = likedPosts[post.id] == true
        val isReposted = repostedPosts[post.id] == true
        val displayLikes = post.likes + (if (isLiked) 1 else 0)
        val displayReposts = post.reposts + (if (isReposted) 1 else 0)

        SectionCard(
          borderColor = if (post.isPlayerPost) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(text = "${post.authorName} ${post.handle}", style = MaterialTheme.typography.titleSmall)
              if (post.isPlayerPost) {
                StatusBadgePill(text = "You", accentColor = MaterialTheme.colorScheme.primary)
              }
            }
            Text(
              text = "${post.month}/${post.year}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(text = post.content, style = MaterialTheme.typography.bodyMedium)
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(
              onClick = { likedPosts[post.id] = !isLiked },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
              Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = "Like",
                tint = if (isLiked) semantic.stress else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                text = "$displayLikes Likes",
                style = MaterialTheme.typography.labelSmall,
                color = if (isLiked) semantic.stress else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            TextButton(
              onClick = { repostedPosts[post.id] = !isReposted },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
              Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = "Repost",
                tint = if (isReposted) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                text = "$displayReposts Reposts",
                style = MaterialTheme.typography.labelSmall,
                color = if (isReposted) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}
