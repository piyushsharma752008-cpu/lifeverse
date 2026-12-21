package com.lifeverse.ui.screens.more

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.NpcInteractionType
import com.lifeverse.core.model.CurrencyConfig
import com.lifeverse.core.model.GameSnapshot
import com.lifeverse.core.model.NpcDetail
import com.lifeverse.core.model.RelationshipRecord
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.WillStrategy
import com.lifeverse.ui.components.ConfirmActionDialog
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.screens.ProfileKeyValueRow
import com.lifeverse.ui.theme.lifeverseColors

private enum class RelationshipFilter(val label: String) {
  ALL("All"),
  FAMILY("Family"),
  ROMANTIC("Romantic"),
  FRIENDS("Friends"),
  WORK_RIVALS("Work & Rivals"),
}

@Composable
fun FamilyTreeSubScreen(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: RelationshipCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val npcById = remember(snapshot.npcDetails) {
    snapshot.npcDetails.associateBy { it.characterId }
  }
  val parents = remember(snapshot.relationships) {
    snapshot.relationships.filter { it.relationType == RelationshipType.PARENT }
  }
  val spouseOrPartner = remember(snapshot.relationships) {
    snapshot.relationships.filter {
      it.relationType == RelationshipType.SPOUSE || it.relationType == RelationshipType.PARTNER
    }
  }
  val siblings = remember(snapshot.relationships) {
    snapshot.relationships.filter { it.relationType == RelationshipType.SIBLING }
  }
  val children = remember(snapshot.relationships) {
    snapshot.relationships.filter { it.relationType == RelationshipType.CHILD }
  }
  val extended = remember(snapshot.relationships) {
    snapshot.relationships.filter { it.relationType == RelationshipType.EXTENDED }
  }

  var selectedNpcRecord by remember { mutableStateOf<RelationshipRecord?>(null) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      val dynasty = snapshot.dynastyState
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        SectionHeader(
          title = "Interactive Lineage & Dynasty",
          trailing = "Gen ${dynasty.generationNumber} • Prestige ${dynasty.familyPrestige}%",
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = "${dynasty.dynastyName.ifBlank { player.familyBackgroundLabel }} • Family Reputation ${dynasty.familyReputation}%. Set inheritance strategy or inspect relatives.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (player.isAlive) {
          Spacer(modifier = Modifier.height(8.dp))
          Text("WILL & SUCCESSION STRATEGY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Spacer(modifier = Modifier.height(4.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            WillStrategy.entries.forEach { strat ->
              FilterChip(
                selected = dynasty.willStrategy == strat,
                onClick = { callbacks.onSetWillStrategy(strat, children.firstOrNull()?.targetCharId) },
                enabled = !isBusy,
                label = { Text(strat.label) },
              )
            }
          }
        }
      }
    }

    if (snapshot.dynastyState.ancestors.isNotEmpty()) {
      item {
        SectionCard {
          SectionHeader(title = "Ancestors Chronicle", trailing = "${snapshot.dynastyState.ancestors.size} generations")
          Spacer(modifier = Modifier.height(8.dp))
          snapshot.dynastyState.ancestors.forEach { anc ->
            ProfileKeyValueRow(
              label = "Gen ${anc.generationNumber}: ${anc.fullName} (${anc.birthYear}–${anc.deathYear})",
              value = "${anc.legacyHighlight} • ${currency.format(anc.peakNetWorth)}",
            )
          }
        }
      }
    }

    val unresolvedSecrets = snapshot.dynastyState.familySecrets.filter { !it.isResolved }
    if (unresolvedSecrets.isNotEmpty()) {
      item {
        SectionCard(borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f)) {
          SectionHeader(title = "Family Secrets & Disputes", trailing = "${unresolvedSecrets.size} open")
          Spacer(modifier = Modifier.height(8.dp))
          unresolvedSecrets.forEach { sec ->
            Text(text = sec.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text = sec.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (player.isAlive) {
              Spacer(modifier = Modifier.height(6.dp))
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                  onClick = { callbacks.onResolveFamilySecret(sec.id, true) },
                  enabled = !isBusy,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Share Openly", maxLines = 1)
                }
                Button(
                  onClick = { callbacks.onResolveFamilySecret(sec.id, false) },
                  enabled = !isBusy,
                  modifier = Modifier.weight(1f),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Settle Privately", maxLines = 1)
                }
              }
            }
            Spacer(modifier = Modifier.height(8.dp))
          }
        }
      }
    }

    // Generation I: Parents
    item {
      GenerationTierHeader(title = "Generation I • Parents", count = parents.size)
    }
    if (parents.isEmpty()) {
      item {
        EmptyTreeTierCard("No parent records in this timeline.")
      }
    } else {
      item {
        TreeRowNodes(
          members = parents,
          npcById = npcById,
          onSelect = { selectedNpcRecord = it },
        )
      }
    }

    item { LineageConnectorLine() }

    // Generation II: Player + Spouse/Partner + Siblings
    item {
      GenerationTierHeader(
        title = "Generation II • You, Spouse & Siblings",
        count = 1 + spouseOrPartner.size + siblings.size,
      )
    }
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Player & Spouse Coupled Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          SectionCard(
            modifier = Modifier.weight(1f),
            borderColor = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
          ) {
            StatusBadgePill(text = "YOU", accentColor = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = player.fullName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
              text = "Age ${player.ageAt(snapshot.world.currentDate)} • ${player.occupationTitle}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = player.maritalStatus.label,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }

          if (spouseOrPartner.isNotEmpty()) {
            Text(
              text = if (spouseOrPartner.any { it.relationType == RelationshipType.SPOUSE }) "\uD83D\uDC8D" else "\u2764\uFE0F",
              style = MaterialTheme.typography.titleLarge,
            )
            TreeMemberNode(
              record = spouseOrPartner.first(),
              npcDetail = npcById[spouseOrPartner.first().targetCharId],
              onClick = { selectedNpcRecord = spouseOrPartner.first() },
              modifier = Modifier.weight(1f),
            )
          }
        }

        if (siblings.isNotEmpty()) {
          Text(
            text = "Siblings",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TreeRowNodes(
            members = siblings,
            npcById = npcById,
            onSelect = { selectedNpcRecord = it },
          )
        }
      }
    }

    item { LineageConnectorLine() }

    // Generation III: Children
    item {
      GenerationTierHeader(title = "Generation III • Children", count = children.size)
    }
    if (children.isEmpty()) {
      item {
        EmptyTreeTierCard("No children yet. Build a relationship or adopt to continue your family lineage.")
      }
    } else {
      item {
        TreeRowNodes(
          members = children,
          npcById = npcById,
          onSelect = { selectedNpcRecord = it },
        )
      }
    }

    if (extended.isNotEmpty()) {
      item {
        GenerationTierHeader(title = "Extended Kin", count = extended.size)
      }
      item {
        TreeRowNodes(
          members = extended,
          npcById = npcById,
          onSelect = { selectedNpcRecord = it },
        )
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }

  selectedNpcRecord?.let { record ->
    val liveRecord = snapshot.relationships.firstOrNull { it.id == record.id } ?: record
    NpcDetailAndInteractionDialog(
      record = liveRecord,
      npcDetail = npcById[liveRecord.targetCharId],
      currency = currency,
      playerAlive = player.isAlive,
      isBusy = isBusy,
      onInteract = { type -> callbacks.onInteractWithNpc(liveRecord.id, type) },
      onDismiss = { selectedNpcRecord = null },
    )
  }
}

@Composable
fun RelationshipsSubScreen(
  snapshot: GameSnapshot,
  isBusy: Boolean,
  callbacks: RelationshipCallbacks,
  modifier: Modifier = Modifier,
) {
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val npcById = remember(snapshot.npcDetails) {
    snapshot.npcDetails.associateBy { it.characterId }
  }

  var filter by remember { mutableStateOf(RelationshipFilter.ALL) }
  var selectedRecord by remember { mutableStateOf<RelationshipRecord?>(null) }

  val filteredRelations = remember(snapshot.relationships, filter) {
    snapshot.relationships.filter { rel ->
      when (filter) {
        RelationshipFilter.ALL -> true
        RelationshipFilter.FAMILY -> rel.relationType.isFamilyRelation()
        RelationshipFilter.ROMANTIC -> rel.relationType == RelationshipType.PARTNER || rel.relationType == RelationshipType.SPOUSE || rel.romance > 0
        RelationshipFilter.FRIENDS -> rel.relationType == RelationshipType.FRIEND
        RelationshipFilter.WORK_RIVALS -> rel.relationType == RelationshipType.COLLEAGUE || rel.relationType == RelationshipType.RIVAL
      }
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Meet New People Card
    if (player.isAlive) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(title = "Meet New People", trailing = "${snapshot.relationships.size} in circle")
          Spacer(modifier = Modifier.height(8.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { callbacks.onMeetNewPerson(RelationshipType.FRIEND) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            ) {
              Text("+ Friend", maxLines = 1)
            }
            Button(
              onClick = { callbacks.onMeetNewPerson(RelationshipType.PARTNER) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            ) {
              Text("+ Romance", maxLines = 1)
            }
            OutlinedButton(
              onClick = { callbacks.onMeetNewPerson(RelationshipType.COLLEAGUE) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            ) {
              Text("+ Colleague", maxLines = 1)
            }
          }
        }
      }
    }

    // Filter Chips
    item {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        RelationshipFilter.entries.forEach { item ->
          FilterChip(
            selected = filter == item,
            onClick = { filter = item },
            label = { Text(item.label) },
          )
        }
      }
    }

    if (filteredRelations.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No connections in this filter yet. Meet new people above or advance your timeline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(filteredRelations, key = { it.id }) { relation ->
        EnrichedRelationshipCard(
          record = relation,
          npcDetail = npcById[relation.targetCharId],
          currency = currency,
          onOpenInteractions = { selectedRecord = relation },
        )
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }

  selectedRecord?.let { record ->
    val liveRecord = snapshot.relationships.firstOrNull { it.id == record.id } ?: record
    NpcDetailAndInteractionDialog(
      record = liveRecord,
      npcDetail = npcById[liveRecord.targetCharId],
      currency = currency,
      playerAlive = player.isAlive,
      isBusy = isBusy,
      onInteract = { type -> callbacks.onInteractWithNpc(liveRecord.id, type) },
      onDismiss = { selectedRecord = null },
    )
  }
}

@Composable
private fun GenerationTierHeader(title: String, count: Int) {
  SectionHeader(title = title, trailing = "$count")
}

@Composable
private fun LineageConnectorLine() {
  Box(
    modifier = Modifier
      .fillMaxWidth()
      .height(16.dp),
    contentAlignment = Alignment.Center,
  ) {
    Box(
      modifier = Modifier
        .width(2.dp)
        .height(16.dp)
        .background(MaterialTheme.colorScheme.outlineVariant),
    )
  }
}

@Composable
private fun EmptyTreeTierCard(text: String) {
  SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
    Text(
      text = text,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun TreeRowNodes(
  members: List<RelationshipRecord>,
  npcById: Map<Long, NpcDetail>,
  onSelect: (RelationshipRecord) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    members.chunked(2).forEach { pair ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        pair.forEach { member ->
          TreeMemberNode(
            record = member,
            npcDetail = npcById[member.targetCharId],
            onClick = { onSelect(member) },
            modifier = Modifier.weight(1f),
          )
        }
        if (pair.size == 1) {
          Spacer(modifier = Modifier.weight(1f))
        }
      }
    }
  }
}

@Composable
private fun TreeMemberNode(
  record: RelationshipRecord,
  npcDetail: NpcDetail?,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val semantic = MaterialTheme.lifeverseColors
  Surface(
    modifier = modifier
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(
      1.dp,
      if (record.targetAlive) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
    ),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        StatusBadgePill(
          text = record.relationType.label,
          accentColor = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = if (record.targetAlive) "${record.closeness}%" else "Deceased",
          style = MaterialTheme.typography.labelSmall,
          color = if (record.targetAlive) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        text = record.targetName,
        style = MaterialTheme.typography.titleSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "Age ${record.targetAge} • ${npcDetail?.occupationTitle ?: record.targetOccupation}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (npcDetail != null && npcDetail.lastLifeUpdate.isNotBlank()) {
        Text(
          text = npcDetail.lastLifeUpdate,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun EnrichedRelationshipCard(
  record: RelationshipRecord,
  npcDetail: NpcDetail?,
  currency: CurrencyConfig,
  onOpenInteractions: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors

  SectionCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = record.targetName, style = MaterialTheme.typography.titleMedium)
        Text(
          text = "${record.relationType.label} • Age ${record.targetAge} • ${npcDetail?.occupationTitle ?: record.targetOccupation}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      StatusBadgePill(
        text = if (record.targetAlive) "Alive" else "Deceased",
        accentColor = if (record.targetAlive) semantic.health else MaterialTheme.colorScheme.outline,
      )
    }

    if (npcDetail != null) {
      Spacer(modifier = Modifier.height(8.dp))
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Text(
            text = "Income ${currency.format(npcDetail.annualIncome)}/yr • Net Worth ${currency.format(npcDetail.netWorth)} • ${npcDetail.maritalStatus.label}",
            style = MaterialTheme.typography.labelSmall,
            color = semantic.wealth,
          )
          Text(
            text = "Goal: ${npcDetail.lifeGoal}",
            style = MaterialTheme.typography.bodySmall,
          )
          if (npcDetail.lastLifeUpdate.isNotBlank()) {
            Text(
              text = "Recent update: ${npcDetail.lastLifeUpdate}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      StatProgressBar("Closeness", record.closeness, semantic.health, modifier = Modifier.weight(1f))
      StatProgressBar("Trust", record.trust, MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
    }
    if (record.romance > 0 || record.drama > 0) {
      Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        StatProgressBar("Romance", record.romance, semantic.stress, modifier = Modifier.weight(1f))
        StatProgressBar("Drama", record.drama, semantic.happiness, modifier = Modifier.weight(1f))
      }
    }

    Spacer(modifier = Modifier.height(10.dp))
    OutlinedButton(
      onClick = onOpenInteractions,
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(10.dp),
    ) {
      Text(if (record.targetAlive) "Inspect & Interact" else "View Life Profile")
    }
  }
}

@Composable
private fun NpcDetailAndInteractionDialog(
  record: RelationshipRecord,
  npcDetail: NpcDetail?,
  currency: CurrencyConfig,
  playerAlive: Boolean,
  isBusy: Boolean,
  onInteract: (NpcInteractionType) -> Unit,
  onDismiss: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors
  val canInteract = playerAlive && record.targetAlive && !isBusy
  var confirmBreakup by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StatusBadgePill(
          text = "${record.relationType.label} • ${if (record.targetAlive) "Alive" else "Deceased"}",
          accentColor = MaterialTheme.colorScheme.primary,
        )
        Text(text = record.targetName, style = MaterialTheme.typography.titleLarge)
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (npcDetail != null) {
          ProfileKeyValueRow("Occupation", npcDetail.occupationTitle)
          ProfileKeyValueRow("Annual Income", currency.formatExact(npcDetail.annualIncome))
          ProfileKeyValueRow("Net Worth", currency.formatExact(npcDetail.netWorth))
          ProfileKeyValueRow("Marital Status", npcDetail.maritalStatus.label)
          ProfileKeyValueRow("Location", "${npcDetail.cityId} (${npcDetail.countryId})")
          ProfileKeyValueRow("Temperament & Ambition", "${npcDetail.temperament} (${npcDetail.ambitionScore}%)")
          ProfileKeyValueRow("Personality", npcDetail.personalitySummary)
          ProfileKeyValueRow("Life Goal", npcDetail.lifeGoal, showDivider = npcDetail.memoriesSummary.isNotBlank())
          if (npcDetail.memoriesSummary.isNotBlank()) {
            ProfileKeyValueRow("Shared Memory", npcDetail.memoriesSummary, showDivider = false)
          }

          if (npcDetail.lastLifeUpdate.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            ) {
              Text(
                text = "Latest Update: ${npcDetail.lastLifeUpdate}",
                modifier = Modifier.padding(10.dp),
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }
        } else {
          ProfileKeyValueRow("Age", "${record.targetAge} years")
          ProfileKeyValueRow("Occupation", record.targetOccupation, showDivider = false)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        StatProgressBar("Closeness", record.closeness, semantic.health)
        StatProgressBar("Trust", record.trust, MaterialTheme.colorScheme.primary)
        if (record.romance > 0 || record.relationType == RelationshipType.PARTNER || record.relationType == RelationshipType.SPOUSE) {
          StatProgressBar("Romance", record.romance, semantic.stress)
        }

        if (record.targetAlive && playerAlive) {
          HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          Text("INTERACTIONS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { onInteract(NpcInteractionType.CHAT) },
              enabled = canInteract,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Chat")
            }
            OutlinedButton(
              onClick = { onInteract(NpcInteractionType.DEEP_TALK) },
              enabled = canInteract,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Deep Talk")
            }
            OutlinedButton(
              onClick = { onInteract(NpcInteractionType.GIFT) },
              enabled = canInteract,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Send Gift")
            }
            OutlinedButton(
              onClick = { onInteract(NpcInteractionType.FAMILY_CELEBRATION) },
              enabled = canInteract,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Celebration")
            }
            if (record.drama > 25) {
              OutlinedButton(
                onClick = { onInteract(NpcInteractionType.RESOLVE_DISPUTE) },
                enabled = canInteract,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Resolve Dispute")
              }
            }
            OutlinedButton(
              onClick = { onInteract(NpcInteractionType.MEND_FENCES) },
              enabled = canInteract,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Mend Fences")
            }

            if (!record.relationType.isBloodFamily()) {
              if (record.relationType == RelationshipType.FRIEND || record.relationType == RelationshipType.COLLEAGUE) {
                OutlinedButton(
                  onClick = { onInteract(NpcInteractionType.FIRST_DATE) },
                  enabled = canInteract,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("First Date")
                }
              }
              OutlinedButton(
                onClick = { onInteract(NpcInteractionType.DATE) },
                enabled = canInteract,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text("Go on Date")
              }
              if (record.relationType == RelationshipType.PARTNER || record.relationType == RelationshipType.SPOUSE) {
                OutlinedButton(
                  onClick = { onInteract(NpcInteractionType.ANNIVERSARY_CELEBRATION) },
                  enabled = canInteract,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Anniversary")
                }
                OutlinedButton(
                  onClick = { onInteract(NpcInteractionType.COUPLES_THERAPY) },
                  enabled = canInteract,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Therapy")
                }
              }
              if (record.relationType != RelationshipType.SPOUSE) {
                Button(
                  onClick = { onInteract(NpcInteractionType.PROPOSE_MARRIAGE) },
                  enabled = canInteract,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Propose")
                }
              }
              if (record.relationType == RelationshipType.SPOUSE || record.relationType == RelationshipType.PARTNER) {
                Button(
                  onClick = { onInteract(NpcInteractionType.HAVE_CHILD) },
                  enabled = canInteract,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Have Child")
                }
                OutlinedButton(
                  onClick = { onInteract(NpcInteractionType.ADOPT_CHILD) },
                  enabled = canInteract,
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Text("Adopt Child")
                }
              }
              OutlinedButton(
                onClick = { confirmBreakup = true },
                enabled = canInteract,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
              ) {
                Text("Break Up")
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text("Close")
      }
    },
  )

  if (confirmBreakup) {
    ConfirmActionDialog(
      title = "End Relationship with ${record.targetName}?",
      message = "This will break off your relationship and affect happiness and drama.",
      confirmLabel = "Break Up",
      isDestructive = true,
      onConfirm = {
        confirmBreakup = false
        onInteract(NpcInteractionType.BREAK_UP)
        onDismiss()
      },
      onDismiss = { confirmBreakup = false },
    )
  }
}

private fun RelationshipType.isFamilyRelation(): Boolean =
  when (this) {
    RelationshipType.PARENT,
    RelationshipType.SIBLING,
    RelationshipType.SPOUSE,
    RelationshipType.CHILD,
    RelationshipType.EXTENDED -> true
    else -> false
  }

private fun RelationshipType.isBloodFamily(): Boolean =
  when (this) {
    RelationshipType.PARENT,
    RelationshipType.SIBLING,
    RelationshipType.CHILD,
    RelationshipType.EXTENDED -> true
    else -> false
  }
