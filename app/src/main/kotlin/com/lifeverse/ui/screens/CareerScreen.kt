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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lifeverse.core.engine.EducationProgramOption
import com.lifeverse.core.engine.ProfessionEligibility
import com.lifeverse.core.engine.RelocationEligibility
import com.lifeverse.core.model.ActivityCategory
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.EducationStage
import com.lifeverse.core.model.ExamCategory
import com.lifeverse.core.model.ExamDefinition
import com.lifeverse.core.model.ExamRecord
import com.lifeverse.core.model.ProfessionSector
import com.lifeverse.core.model.SchoolClubType
import com.lifeverse.ui.CareerSubTab
import com.lifeverse.ui.LifeverseScreen
import com.lifeverse.ui.components.ConfirmActionDialog
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.SectionCard
import com.lifeverse.ui.components.SectionHeader
import com.lifeverse.ui.components.StatProgressBar
import com.lifeverse.ui.components.StatusBadgePill
import com.lifeverse.ui.components.countryDisplayLabel
import com.lifeverse.ui.components.countryFlagEmoji
import com.lifeverse.ui.theme.lifeverseColors

private enum class ExamFilterGroup(val label: String) {
  ALL("All"),
  FOREIGN_LICENSES("Foreign Licenses"),
  DOMESTIC_ENTRANCE("Domestic Entrance"),
}

@Composable
fun CareerScreen(
  activeGame: LifeverseScreen.ActiveGame,
  countries: List<CountryConfig>,
  selectedCareerTab: CareerSubTab,
  isBusy: Boolean,
  callbacks: CareerCallbacks,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize()) {
    // Segmented Sub-Tab Switcher
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 10.dp),
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        CareerSubTab.entries.forEach { tab ->
          val selected = tab == selectedCareerTab
          Surface(
            modifier = Modifier
              .weight(1f)
              .clip(RoundedCornerShape(10.dp))
              .clickable { callbacks.onSelectCareerTab(tab) },
            shape = RoundedCornerShape(10.dp),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Text(
              text = tab.label,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
              style = MaterialTheme.typography.labelMedium,
              color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
          }
        }
      }
    }

    when (selectedCareerTab) {
      CareerSubTab.JOBS -> CareerJobsTab(
        activeGame = activeGame,
        isBusy = isBusy,
        callbacks = callbacks,
      )

      CareerSubTab.EDUCATION -> CareerEducationTab(
        activeGame = activeGame,
        isBusy = isBusy,
        callbacks = callbacks,
      )

      CareerSubTab.EXAMS -> CareerExamsAndVisasTab(
        activeGame = activeGame,
        countries = countries,
        isBusy = isBusy,
        callbacks = callbacks,
      )
    }
  }
}

@Composable
private fun CareerJobsTab(
  activeGame: LifeverseScreen.ActiveGame,
  isBusy: Boolean,
  callbacks: CareerCallbacks,
) {
  val snapshot = activeGame.snapshot
  val player = snapshot.player
  val country = snapshot.countryConfig
  val currency = country.currency
  val semantic = MaterialTheme.lifeverseColors

  var searchQuery by remember { mutableStateOf("") }
  var selectedSector by remember { mutableStateOf<ProfessionSector?>(null) }
  var eligibleOnly by remember { mutableStateOf(false) }
  var confirmResign by remember { mutableStateOf(false) }

  val hasActiveJob = !player.occupationId.isNullOrBlank() || player.monthlyIncome > 0L
  val careerActivities = remember(activeGame.availableActivities) {
    activeGame.availableActivities.filter {
      it.category == ActivityCategory.CAREER || it.category == ActivityCategory.MIND
    }
  }

  val filteredJobs = remember(
    activeGame.professionEligibilities,
    searchQuery,
    selectedSector,
    eligibleOnly,
  ) {
    val q = searchQuery.trim().lowercase()
    activeGame.professionEligibilities.filter { item ->
      val p = item.profession
      val matchesSector = selectedSector == null || p.sector == selectedSector
      val matchesEligible = !eligibleOnly || item.isEligible
      val matchesQuery = q.isEmpty() ||
        p.title.lowercase().contains(q) ||
        p.sector.label.lowercase().contains(q) ||
        p.description.lowercase().contains(q) ||
        p.preferredFields.any { it.lowercase().contains(q) } ||
        item.missingRequirements.any { it.lowercase().contains(q) }
      matchesSector && matchesEligible && matchesQuery
    }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Current Occupation & Career Actions
    item {
      SectionCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "CURRENT OCCUPATION",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = player.occupationTitle,
              style = MaterialTheme.typography.headlineSmall,
            )
            Text(
              text = player.employerName.ifBlank { "Independent / Seeking Placement" },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          CurrencyPill(
            formattedAmount = currency.format(player.monthlyIncome * 12L),
            label = "Annual",
          )
        }

        Spacer(modifier = Modifier.height(12.dp))
        StatProgressBar(
          label = "Job Performance",
          value = player.jobPerformance,
          accentColor = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(10.dp))
        ProfileKeyValueRow("Career Level", "Level ${player.careerLevel}")
        ProfileKeyValueRow("Work Experience", "${player.workExperienceYears} years")
        ProfileKeyValueRow("Monthly Salary", currency.formatExact(player.monthlyIncome))
        ProfileKeyValueRow("Retirement Age (${country.id})", "${country.retirementAge} yrs", showDivider = false)

        if (player.isAlive) {
          Spacer(modifier = Modifier.height(12.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = callbacks.onWorkHarder,
              enabled = !isBusy && hasActiveJob,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Work Harder")
            }
            OutlinedButton(
              onClick = callbacks.onPerformSpecialtyWorkAction,
              enabled = !isBusy && hasActiveJob && !snapshot.prisonState.isIncarcerated,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Specialty Task")
            }
            OutlinedButton(
              onClick = callbacks.onRunPerformanceReview,
              enabled = !isBusy && hasActiveJob,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Annual Review")
            }
            OutlinedButton(
              onClick = callbacks.onRequestRaiseOrPromotion,
              enabled = !isBusy && hasActiveJob,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Ask Raise / Promote")
            }
            OutlinedButton(
              onClick = callbacks.onSwitchToFreelance,
              enabled = !isBusy && hasActiveJob,
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Freelance")
            }
            OutlinedButton(
              onClick = { confirmResign = true },
              enabled = !isBusy && hasActiveJob,
              shape = RoundedCornerShape(10.dp),
              colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
              Text("Resign")
            }
            OutlinedButton(
              onClick = callbacks.onRetireFromCareer,
              enabled = !isBusy && (hasActiveJob || player.workExperienceYears > 0),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Retire")
            }
          }
        }
      }
    }

    // Workplace Dynamics (Manager, Colleagues & Rivals)
    if (hasActiveJob && player.isAlive) {
      item {
        val wp = snapshot.workplaceState
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(
            title = "Workplace Dynamics",
            trailing = "Review ${wp.annualReviewRating}/5 • ${wp.warningCount} warns",
          )
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "Manager: ${wp.bossName.ifBlank { "Department Lead" }} • Rival: ${wp.workplaceRivalName ?: "Office Competitor"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (wp.lastReviewSummary.isNotBlank()) {
            Text(
              text = wp.lastReviewSummary,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Spacer(modifier = Modifier.height(8.dp))
          StatProgressBar("Manager Rapport", wp.bossRapport, semantic.health)
          Spacer(modifier = Modifier.height(6.dp))
          StatProgressBar("Colleague Harmony", wp.colleagueHarmony, MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { callbacks.onInteractWorkplace(false) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Team Lunch", maxLines = 1)
            }
            OutlinedButton(
              onClick = { callbacks.onInteractWorkplace(true) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Confront Rival", maxLines = 1)
            }
          }
        }
      }
    }

    // Career History
    if (snapshot.careerHistory.isNotEmpty()) {
      item {
        SectionCard {
          SectionHeader(title = "Career History", trailing = "${snapshot.careerHistory.size} roles")
          Spacer(modifier = Modifier.height(8.dp))
          snapshot.careerHistory.forEachIndexed { idx, role ->
            if (idx > 0) {
              HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
              )
            }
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
                  Text(text = role.title, style = MaterialTheme.typography.titleSmall)
                  if (role.isFreelance) {
                    StatusBadgePill(text = "Freelance", accentColor = semantic.reputation)
                  }
                }
                Text(
                  text = "${role.employerName} • ${role.sector}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "${role.startYear}–${role.endYear ?: "Present"}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              Text(
                text = "${currency.format(role.annualSalary)}/yr",
                style = MaterialTheme.typography.labelMedium,
                color = semantic.wealth,
              )
            }
          }
        }
      }
    }

    // Quick Skill & Work Activities
    if (player.isAlive && careerActivities.isNotEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          SectionHeader(title = "Daily Skill & Hustle Actions", trailing = "${careerActivities.size} options")
          Spacer(modifier = Modifier.height(8.dp))
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            careerActivities.take(4).forEach { activity ->
              val affordable = player.cash >= activity.cost
              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable(enabled = affordable && !isBusy) { callbacks.onPerformActivity(activity) },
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

    // 36+ Profession Job Board Header + Search + Filters
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
          title = "Profession Job Board (${country.name})",
          trailing = "${filteredJobs.size} of ${activeGame.professionEligibilities.size} roles",
        )
        OutlinedTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          placeholder = { Text("Search professions, fields, or required exams (USMLE, PLAB, NEET...)") },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          trailingIcon = {
            if (searchQuery.isNotEmpty()) {
              IconButton(onClick = { searchQuery = "" }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = eligibleOnly,
            onClick = { eligibleOnly = !eligibleOnly },
            label = { Text("Eligible Only") },
          )
          FilterChip(
            selected = selectedSector == null,
            onClick = { selectedSector = null },
            label = { Text("All Sectors") },
          )
          ProfessionSector.entries.forEach { sector ->
            FilterChip(
              selected = selectedSector == sector,
              onClick = { selectedSector = if (selectedSector == sector) null else sector },
              label = { Text(sector.label) },
            )
          }
        }
      }
    }

    if (filteredJobs.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No professions match your current filters. Clear search or explore Exams & Visas to unlock specialized licenses.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(filteredJobs, key = { it.profession.id }) { item ->
        ProfessionJobCard(
          item = item,
          currentOccupationId = player.occupationId,
          countryId = country.id,
          currencyFormat = { currency.format(it) },
          examCatalogById = activeGame.allCatalogExams.associateBy { it.id },
          playerAlive = player.isAlive,
          isBusy = isBusy,
          onApply = { callbacks.onStartJobInterview(item.profession.id) },
          onGoToExams = { callbacks.onSelectCareerTab(CareerSubTab.EXAMS) },
        )
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }

  if (confirmResign) {
    ConfirmActionDialog(
      title = "Resign from ${player.occupationTitle}?",
      message = "You will leave your current position and stop receiving monthly salary until you join another role or launch a venture.",
      confirmLabel = "Resign",
      isDestructive = true,
      onConfirm = {
        confirmResign = false
        callbacks.onResignFromJob()
      },
      onDismiss = { confirmResign = false },
    )
  }
}

@Composable
private fun ProfessionJobCard(
  item: ProfessionEligibility,
  currentOccupationId: String?,
  countryId: String,
  currencyFormat: (Long) -> String,
  examCatalogById: Map<String, ExamDefinition>,
  playerAlive: Boolean,
  isBusy: Boolean,
  onApply: () -> Unit,
  onGoToExams: () -> Unit,
) {
  val profession = item.profession
  val semantic = MaterialTheme.lifeverseColors
  val isCurrentRole = currentOccupationId == profession.id
  val requiredCountryExams = profession.requiredExamIdsByCountry[countryId].orEmpty()
  val hasExamBlocker = item.missingRequirements.any { req ->
    req.contains("exam", ignoreCase = true) ||
      requiredCountryExams.any { exId ->
        val code = examCatalogById[exId]?.shortCode ?: exId
        req.contains(code, ignoreCase = true) || req.contains(exId, ignoreCase = true)
      }
  }

  SectionCard(
    borderColor = if (isCurrentRole) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = profession.title, style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(2.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          StatusBadgePill(text = profession.sector.label, accentColor = MaterialTheme.colorScheme.primary)
          if (profession.supportsFreelance) {
            StatusBadgePill(text = "Freelance Eligible", accentColor = semantic.reputation)
          }
          if (isCurrentRole) {
            StatusBadgePill(text = "Current Role", accentColor = semantic.health)
          }
        }
      }
      Spacer(modifier = Modifier.width(8.dp))
      CurrencyPill(
        formattedAmount = "${currencyFormat(item.localizedAnnualSalary)}/yr",
      )
    }

    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = profession.description,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = "Min ${profession.minEducation.label} • INT ${profession.minIntelligence}+ • CHA ${profession.minCharisma}+ • DISC ${profession.minDiscipline}+ • +${profession.annualGrowthPct}%/yr",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (requiredCountryExams.isNotEmpty() || item.missingRequirements.isNotEmpty() || item.isEligible) {
      Spacer(modifier = Modifier.height(8.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (item.isEligible) {
          StatusBadgePill(text = "All Requirements Met", accentColor = semantic.health)
        } else {
          item.missingRequirements.forEach { reason ->
            StatusBadgePill(text = reason, accentColor = MaterialTheme.colorScheme.error)
          }
        }
        requiredCountryExams.forEach { examId ->
          val code = examCatalogById[examId]?.shortCode ?: examId
          StatusBadgePill(text = "License: $code", accentColor = semantic.politicsGold)
        }
      }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.End,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (hasExamBlocker && !item.isEligible) {
        TextButton(onClick = onGoToExams) {
          Text("Prep Required Exam")
        }
        Spacer(modifier = Modifier.width(6.dp))
      }
      Button(
        onClick = onApply,
        enabled = playerAlive && !isBusy && item.isEligible && !isCurrentRole,
        shape = RoundedCornerShape(10.dp),
      ) {
        Text(if (isCurrentRole) "Employed" else "Apply Now")
      }
    }
  }
}

@Composable
private fun CareerEducationTab(
  activeGame: LifeverseScreen.ActiveGame,
  isBusy: Boolean,
  callbacks: CareerCallbacks,
) {
  val snapshot = activeGame.snapshot
  val player = snapshot.player
  val currency = snapshot.countryConfig.currency
  val semantic = MaterialTheme.lifeverseColors
  val examsById = remember(activeGame.allCatalogExams) {
    activeGame.allCatalogExams.associateBy { it.id }
  }
  var stageFilter by remember { mutableStateOf<EducationStage?>(null) }

  val filteredPrograms = remember(activeGame.educationPrograms, stageFilter) {
    if (stageFilter == null) activeGame.educationPrograms
    else activeGame.educationPrograms.filter { it.stage == stageFilter }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Current Education Status & Academic Transcript
    item {
      SectionCard {
        SectionHeader(title = "Academic Standing", trailing = player.educationStage.label)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = player.educationDescription.ifBlank { "Currently at ${player.educationStage.label} level." },
          style = MaterialTheme.typography.bodyMedium,
        )
        if (snapshot.educationHistory.isNotEmpty()) {
          Spacer(modifier = Modifier.height(10.dp))
          snapshot.educationHistory.forEachIndexed { idx, edu ->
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
                Text(text = edu.institutionName, style = MaterialTheme.typography.titleSmall)
                Text(
                  text = "${edu.stage.label} • ${edu.fieldOfStudy}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = "GPA ${edu.gpa} • Scholarship ${edu.scholarshipPct}% • ${edu.startYear}–${edu.endYear ?: "Present"}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              StatusBadgePill(
                text = if (edu.completed) "Graduated" else "Enrolled",
                accentColor = if (edu.completed) semantic.health else MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }
    }

    // School Clubs, Campus Societies & Teacher Mentorship
    if (player.isAlive) {
      item {
        val childhood = snapshot.childhoodProfile
        val activeClubs = childhood.clubs.filter { it.isActive }
        SectionCard {
          SectionHeader(
            title = "School & Campus Clubs",
            trailing = "Teacher Rapport ${childhood.teacherRapport}%",
          )
          Spacer(modifier = Modifier.height(6.dp))
          if (childhood.academicHonors.isNotEmpty()) {
            Text(
              text = "Honors: ${childhood.academicHonors.joinToString(" • ")}",
              style = MaterialTheme.typography.labelSmall,
              color = semantic.politicsGold,
            )
            Spacer(modifier = Modifier.height(6.dp))
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            SchoolClubType.entries.forEach { club ->
              val joined = activeClubs.firstOrNull { it.clubType == club }
              OutlinedButton(
                onClick = {
                  if (joined == null) callbacks.onJoinSchoolClub(club)
                  else callbacks.onCompeteInSchoolClub(club)
                },
                enabled = !isBusy,
                shape = RoundedCornerShape(10.dp),
              ) {
                Text(if (joined == null) "+ ${club.label}" else "${club.label} (${joined.competitionsWon}W)")
              }
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
              onClick = { callbacks.onMeetSchoolPeerOrMentor(false) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Mentor / Peer", maxLines = 1)
            }
            OutlinedButton(
              onClick = { callbacks.onMeetSchoolPeerOrMentor(true) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
            ) {
              Text("Campus Rival", maxLines = 1)
            }
          }
        }
      }
    }

    // Enrollable Programs Filter
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
          title = "Higher & Vocational Programs",
          trailing = "${filteredPrograms.size} programs",
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = stageFilter == null,
            onClick = { stageFilter = null },
            label = { Text("All Stages") },
          )
          listOf(
            EducationStage.VOCATIONAL,
            EducationStage.UNIVERSITY,
            EducationStage.POSTGRADUATE,
            EducationStage.DOCTORATE,
          ).forEach { stage ->
            FilterChip(
              selected = stageFilter == stage,
              onClick = { stageFilter = if (stageFilter == stage) null else stage },
              label = { Text(stage.label) },
            )
          }
        }
      }
    }

    if (filteredPrograms.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No enrollable programs in this filter right now. Age up through secondary school or check another degree tier.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(filteredPrograms, key = { it.id }) { program ->
        EducationProgramCard(
          program = program,
          requiredExamLabel = program.requiredExamId?.let { id -> examsById[id]?.shortCode ?: id },
          tuitionText = if (program.annualTuitionLocal <= 0L) "Public / Free" else "${currency.format(program.annualTuitionLocal)}/yr",
          playerAlive = player.isAlive,
          isBusy = isBusy,
          onEnroll = { callbacks.onEnrollInEducation(program.id) },
          onGoToExams = { callbacks.onSelectCareerTab(CareerSubTab.EXAMS) },
        )
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}

@Composable
private fun EducationProgramCard(
  program: EducationProgramOption,
  requiredExamLabel: String?,
  tuitionText: String,
  playerAlive: Boolean,
  isBusy: Boolean,
  onEnroll: () -> Unit,
  onGoToExams: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors
  SectionCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(text = program.title, style = MaterialTheme.typography.titleMedium)
        Text(
          text = "${program.stage.label} • ${program.fieldOfStudy} • ${program.durationYears} yrs",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      CurrencyPill(formattedAmount = tuitionText)
    }

    Spacer(modifier = Modifier.height(8.dp))
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      if (!requiredExamLabel.isNullOrBlank()) {
        StatusBadgePill(
          text = "Requires $requiredExamLabel",
          accentColor = semantic.politicsGold,
        )
      }
      if (program.isEligible) {
        StatusBadgePill(text = "Eligible to Enroll", accentColor = semantic.health)
      } else if (!program.missingReason.isNullOrBlank()) {
        StatusBadgePill(text = program.missingReason.orEmpty(), accentColor = MaterialTheme.colorScheme.error)
      }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.End,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (!program.isEligible && !requiredExamLabel.isNullOrBlank()) {
        TextButton(onClick = onGoToExams) {
          Text("Go to $requiredExamLabel")
        }
        Spacer(modifier = Modifier.width(6.dp))
      }
      Button(
        onClick = onEnroll,
        enabled = playerAlive && !isBusy && program.isEligible,
        shape = RoundedCornerShape(10.dp),
      ) {
        Text("Enroll")
      }
    }
  }
}

@Composable
private fun CareerExamsAndVisasTab(
  activeGame: LifeverseScreen.ActiveGame,
  countries: List<CountryConfig>,
  isBusy: Boolean,
  callbacks: CareerCallbacks,
) {
  val snapshot = activeGame.snapshot
  val player = snapshot.player
  val activeCountry = snapshot.countryConfig
  val currency = activeCountry.currency
  val semantic = MaterialTheme.lifeverseColors

  var filterGroup by remember { mutableStateOf(ExamFilterGroup.ALL) }
  var examSearch by remember { mutableStateOf("") }
  val selectedCityByCountry = remember { mutableStateMapOf<String, String>() }

  val availableExamIds = remember(activeGame.availableExams) {
    activeGame.availableExams.map { it.id }.toSet()
  }
  val mergedExams = remember(activeGame.availableExams, activeGame.allCatalogExams) {
    (activeGame.availableExams + activeGame.allCatalogExams).distinctBy { it.id }
  }
  val recordsByExamId = remember(snapshot.examRecords) {
    snapshot.examRecords.associateBy { it.examId }
  }

  val filteredExams = remember(mergedExams, filterGroup, examSearch, activeCountry.id) {
    val q = examSearch.trim().lowercase()
    mergedExams.filter { exam ->
      val isForeignOrLicense = exam.category == ExamCategory.FOREIGN_WORKING_PERMIT ||
        exam.category == ExamCategory.LANGUAGE_PROFICIENCY ||
        (exam.category == ExamCategory.PROFESSIONAL_LICENSE && exam.targetCountryId != activeCountry.id)
      val matchesGroup = when (filterGroup) {
        ExamFilterGroup.ALL -> true
        ExamFilterGroup.FOREIGN_LICENSES -> isForeignOrLicense
        ExamFilterGroup.DOMESTIC_ENTRANCE -> !isForeignOrLicense
      }
      val matchesSearch = q.isEmpty() ||
        exam.shortCode.lowercase().contains(q) ||
        exam.name.lowercase().contains(q) ||
        exam.targetCountryId.lowercase().contains(q) ||
        exam.unlocksDescription.lowercase().contains(q)
      matchesGroup && matchesSearch
    }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // International Relocation & Visa Readiness Section
    item {
      SectionHeader(
        title = "International Relocation & Visas",
        trailing = "Currently in ${activeCountry.flagEmoji} ${activeCountry.id}",
      )
    }
    item {
      SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        val currentCity = activeCountry.findCity(player.cityId)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "${activeCountry.flagEmoji} ${activeCountry.name} (${currentCity.name})",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = "${activeCountry.systemName} • Currency ${currency.code}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          StatusBadgePill(text = "Current Residence", accentColor = semantic.health)
        }
      }
    }

    items(activeGame.relocationOptions, key = { it.targetCountryId }) { reloc ->
      val targetConfig = countries.firstOrNull { it.id == reloc.targetCountryId }
      val cities = targetConfig?.allCities().orEmpty()
      val selectedCityId = selectedCityByCountry[reloc.targetCountryId]
        ?: cities.firstOrNull()?.id.orEmpty()

      RelocationCountryCard(
        reloc = reloc,
        targetConfig = targetConfig,
        countries = countries,
        localCurrency = currency,
        selectedCityId = selectedCityId,
        onSelectCity = { selectedCityByCountry[reloc.targetCountryId] = it },
        playerAlive = player.isAlive,
        isBusy = isBusy,
        onRelocate = {
          if (selectedCityId.isNotBlank()) {
            callbacks.onRelocateToCountry(reloc.targetCountryId, selectedCityId)
          }
        },
      )
    }

    // Licensing & Entrance Exams Header + Search + Filters
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
          title = "Global Exams & Licensing Catalog",
          trailing = "${filteredExams.size} exams",
        )
        OutlinedTextField(
          value = examSearch,
          onValueChange = { examSearch = it },
          placeholder = { Text("Search USMLE, PLAB, AMC, NCLEX, IELTS, NEET, JEE, SAT, MCAT...") },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          trailingIcon = {
            if (examSearch.isNotEmpty()) {
              IconButton(onClick = { examSearch = "" }) {
                Icon(Icons.Filled.Close, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ExamFilterGroup.entries.forEach { group ->
            FilterChip(
              selected = filterGroup == group,
              onClick = { filterGroup = group },
              label = { Text(group.label) },
            )
          }
        }
      }
    }

    if (filteredExams.isEmpty()) {
      item {
        SectionCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
          Text(
            text = "No exams match this filter.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    } else {
      items(filteredExams, key = { it.id }) { exam ->
        val record = recordsByExamId[exam.id]
        val isUnlocked = exam.id in availableExamIds || activeGame.availableExams.isEmpty()
        ExamCatalogCard(
          exam = exam,
          record = record,
          isUnlocked = isUnlocked,
          countries = countries,
          approxLocalFee = currency.format((exam.feeUsd * currency.usdExchangeRate).toLong()),
          playerAlive = player.isAlive,
          isBusy = isBusy,
          onSelfStudy = { callbacks.onStudyForExam(exam.id, false) },
          onCoaching = { callbacks.onStudyForExam(exam.id, true) },
          onTakeExam = { callbacks.onOpenExamQuiz(exam) },
        )
      }
    }

    item { Spacer(modifier = Modifier.height(14.dp)) }
  }
}

@Composable
private fun RelocationCountryCard(
  reloc: RelocationEligibility,
  targetConfig: CountryConfig?,
  countries: List<CountryConfig>,
  localCurrency: com.lifeverse.core.model.CurrencyConfig,
  selectedCityId: String,
  onSelectCity: (String) -> Unit,
  playerAlive: Boolean,
  isBusy: Boolean,
  onRelocate: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors
  val cities = targetConfig?.allCities().orEmpty()

  SectionCard(
    borderColor = if (reloc.isEligible) semantic.health.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant,
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = countryDisplayLabel(reloc.targetCountryId, countries),
          style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(3.dp))
        StatusBadgePill(
          text = reloc.visaPathwayLabel,
          accentColor = if (reloc.isEligible) semantic.health else MaterialTheme.colorScheme.primary,
        )
      }
      CurrencyPill(
        formattedAmount = localCurrency.format(reloc.relocationCostLocal),
        label = "Move",
      )
    }

    if (reloc.reasons.isNotEmpty()) {
      Spacer(modifier = Modifier.height(8.dp))
      Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        reloc.reasons.forEach { reason ->
          Text(
            text = "• $reason",
            style = MaterialTheme.typography.bodySmall,
            color = if (reloc.isEligible) semantic.health else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    if (cities.isNotEmpty()) {
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = "Destination City",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        cities.forEach { city ->
          FilterChip(
            selected = city.id == selectedCityId,
            onClick = { onSelectCity(city.id) },
            label = { Text(city.name) },
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(8.dp))
    Button(
      onClick = onRelocate,
      enabled = playerAlive && !isBusy && reloc.isEligible && selectedCityId.isNotBlank(),
      modifier = Modifier.fillMaxWidth(),
      shape = RoundedCornerShape(10.dp),
    ) {
      Text(
        if (reloc.isEligible) "Relocate & Transfer Practice" else "Complete Visa Requirements Above",
      )
    }
  }
}

@Composable
private fun ExamCatalogCard(
  exam: ExamDefinition,
  record: ExamRecord?,
  isUnlocked: Boolean,
  countries: List<CountryConfig>,
  approxLocalFee: String,
  playerAlive: Boolean,
  isBusy: Boolean,
  onSelfStudy: () -> Unit,
  onCoaching: () -> Unit,
  onTakeExam: () -> Unit,
) {
  val semantic = MaterialTheme.lifeverseColors
  val passed = record?.passed == true
  val attempts = record?.attempts ?: 0
  val prepLevel = record?.prepLevel ?: 0
  val bestScore = record?.bestScore ?: 0
  val targetFlag = countryFlagEmoji(exam.targetCountryId, countries)

  SectionCard(
    borderColor = when {
      passed -> semantic.health.copy(alpha = 0.5f)
      attempts > 0 -> semantic.happiness.copy(alpha = 0.45f)
      else -> MaterialTheme.colorScheme.outlineVariant
    },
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
          Text(text = exam.shortCode, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          StatusBadgePill(text = "$targetFlag ${exam.targetCountryId}", accentColor = MaterialTheme.colorScheme.primary)
        }
        Text(
          text = exam.name,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Spacer(modifier = Modifier.width(8.dp))
      val (statusText, statusColor) = when {
        passed -> "PASSED${record?.passedYear?.let { " ($it)" } ?: ""}" to semantic.health
        attempts > 0 -> "ATTEMPTED" to semantic.happiness
        !isUnlocked -> "LOCKED" to MaterialTheme.colorScheme.error
        else -> "READY" to MaterialTheme.colorScheme.primary
      }
      StatusBadgePill(text = statusText, accentColor = statusColor)
    }

    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = exam.unlocksDescription,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurface,
    )

    Spacer(modifier = Modifier.height(8.dp))
    StatProgressBar(
      label = "Preparation Level",
      value = prepLevel,
      accentColor = if (prepLevel >= 70) semantic.health else MaterialTheme.colorScheme.primary,
    )

    Spacer(modifier = Modifier.height(8.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = "Attempts: $attempts • Best: $bestScore / ${exam.maxScore} ${exam.scoreUnit}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = "Pass: ${exam.passingScore} • Fee ~$approxLocalFee",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }

    if (!isUnlocked) {
      Spacer(modifier = Modifier.height(6.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        StatusBadgePill(text = "Min Age ${exam.minAge}", accentColor = MaterialTheme.colorScheme.error)
        StatusBadgePill(text = "Min ${exam.minEducation.label}", accentColor = MaterialTheme.colorScheme.error)
        if (exam.prerequisiteExamIds.isNotEmpty()) {
          StatusBadgePill(
            text = "Prereq: ${exam.prerequisiteExamIds.joinToString(", ")}",
            accentColor = MaterialTheme.colorScheme.error,
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedButton(
        onClick = onSelfStudy,
        enabled = playerAlive && !isBusy && isUnlocked,
        modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
      ) {
        Text("Self-Study", maxLines = 1, style = MaterialTheme.typography.labelMedium)
      }
      OutlinedButton(
        onClick = onCoaching,
        enabled = playerAlive && !isBusy && isUnlocked,
        modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
      ) {
        Text("Coaching", maxLines = 1, style = MaterialTheme.typography.labelMedium)
      }
      Button(
        onClick = onTakeExam,
        enabled = playerAlive && !isBusy && isUnlocked,
        modifier = Modifier.weight(1f),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
      ) {
        Text("Take Exam", maxLines = 1, style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}
