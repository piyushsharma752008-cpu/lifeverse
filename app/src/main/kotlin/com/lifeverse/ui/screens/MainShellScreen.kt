package com.lifeverse.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.lifeverse.MoreDetailKey
import com.lifeverse.MoreHubKey
import com.lifeverse.core.model.ActivityDefinition
import com.lifeverse.core.model.CountryConfig
import com.lifeverse.core.model.ExamDefinition
import com.lifeverse.core.model.LifeEventRecord
import com.lifeverse.di.ThemeMode
import com.lifeverse.ui.LifeverseScreen
import com.lifeverse.ui.LifeverseUiState
import com.lifeverse.ui.MainTab
import com.lifeverse.ui.MoreSubScreen
import com.lifeverse.ui.components.BannerStrip
import com.lifeverse.ui.components.CurrencyPill
import com.lifeverse.ui.components.EventInspectionDialog
import com.lifeverse.ui.components.PendingEventModal
import com.lifeverse.ui.screens.more.MoreModuleCallbacks
import com.lifeverse.ui.screens.politics.PoliticsCallbacks

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShellScreen(
  activeGame: LifeverseScreen.ActiveGame,
  uiState: LifeverseUiState,
  countries: List<CountryConfig>,
  careerCallbacks: CareerCallbacks,
  politicsCallbacks: PoliticsCallbacks,
  moreCallbacks: MoreModuleCallbacks,
  onSelectTab: (MainTab) -> Unit,
  onOpenMoreSubScreen: (MoreSubScreen?) -> Unit,
  onCloseMoreSubScreen: () -> Unit,
  onAgeUp: () -> Unit,
  onOpenActivities: () -> Unit,
  onDismissActivities: () -> Unit,
  onPerformActivity: (ActivityDefinition) -> Unit,
  onSelectPendingChoice: (String) -> Unit,
  onInspectEvent: (LifeEventRecord?) -> Unit,
  onLoadMoreEvents: () -> Unit,
  onSubmitExam: (ExamDefinition, Int?, Int?) -> Unit,
  onDismissExamQuiz: () -> Unit,
  onDismissExamResult: () -> Unit,
  onStartNewLife: () -> Unit,
  onBackToSlots: () -> Unit,
  onContinueAsChild: (Long) -> Unit = {},
  onAnswerInterview: (Int) -> Unit = {},
  onThemeModeChange: (ThemeMode) -> Unit,
  onSaveNow: () -> Unit,
  onRunIntegrityCheck: () -> Unit,
  onRestoreBackup: () -> Unit,
  onCheckForUpdate: () -> Unit = {},
  onDownloadUpdate: () -> Unit = {},
  onDismissError: () -> Unit,
  onDismissStatus: () -> Unit,
  onDismissHealthReport: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val snapshot = activeGame.snapshot
  val player = snapshot.player
  val age = player.ageAt(snapshot.world.currentDate)
  val activeSub = uiState.activeMoreSubScreen

  // Navigation 3 back stack for the MORE tab sub-screens
  val moreBackStack = rememberNavBackStack(MoreHubKey)
  LaunchedEffect(activeGame.selectedTab, activeSub) {
    if (activeGame.selectedTab == MainTab.MORE) {
      if (activeSub == null) {
        while (moreBackStack.size > 1) {
          moreBackStack.removeLastOrNull()
        }
      } else {
        val target = MoreDetailKey(activeSub)
        if (moreBackStack.lastOrNull() != target) {
          while (moreBackStack.size > 1) {
            moreBackStack.removeLastOrNull()
          }
          moreBackStack.add(target)
        }
      }
    }
  }

  // System Back pops from More Sub-screen -> More Hub -> Life Tab
  BackHandler(enabled = activeSub != null || activeGame.selectedTab != MainTab.LIFE) {
    if (activeSub != null) {
      onCloseMoreSubScreen()
    } else if (activeGame.selectedTab != MainTab.LIFE) {
      onSelectTab(MainTab.LIFE)
    }
  }

  Scaffold(
    modifier = modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        navigationIcon = {
          if (activeGame.selectedTab == MainTab.MORE && activeSub != null) {
            IconButton(onClick = onCloseMoreSubScreen) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back to More",
              )
            }
          }
        },
        title = {
          if (activeGame.selectedTab == MainTab.MORE && activeSub != null) {
            Column {
              Text(text = "${activeSub.emoji} ${activeSub.title}", style = MaterialTheme.typography.titleLarge)
              Text(
                text = activeSub.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          } else {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(text = snapshot.countryConfig.flagEmoji, style = MaterialTheme.typography.titleLarge)
              Column {
                Text(
                  text = player.fullName,
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "${if (player.isAlive) "Age $age" else "Deceased"} • ${snapshot.world.currentDate.year} • ${activeGame.selectedTab.label}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        },
        actions = {
          CurrencyPill(
            formattedAmount = snapshot.countryConfig.currency.format(snapshot.totalComprehensiveWealth()),
            modifier = Modifier.padding(end = 12.dp),
          )
        },
      )
    },
    bottomBar = {
      NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
      ) {
        MainTab.entries.forEach { tab ->
          NavigationBarItem(
            selected = activeGame.selectedTab == tab,
            onClick = { onSelectTab(tab) },
            icon = { Text(text = tab.emoji, style = MaterialTheme.typography.titleLarge) },
            label = { Text(tab.label, maxLines = 1) },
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
      if (uiState.isLoading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      if (!uiState.errorMessage.isNullOrBlank() ||
        !uiState.statusMessage.isNullOrBlank() ||
        uiState.healthReportBanner != null
      ) {
        BannerStrip(
          errorMessage = uiState.errorMessage,
          statusMessage = uiState.statusMessage,
          healthReport = uiState.healthReportBanner,
          onDismissError = onDismissError,
          onDismissStatus = onDismissStatus,
          onDismissHealth = onDismissHealthReport,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
      }

      when (activeGame.selectedTab) {
        MainTab.LIFE -> LifeDashboardScreen(
          snapshot = snapshot,
          loadedEvents = uiState.loadedEvents,
          hasMoreEvents = uiState.hasMoreEvents,
          availableActivities = activeGame.availableActivities,
          showActivitiesSheet = uiState.showActivitiesSheet,
          isBusy = uiState.isLoading,
          onAgeUp = onAgeUp,
          onOpenActivities = onOpenActivities,
          onDismissActivities = onDismissActivities,
          onPerformActivity = onPerformActivity,
          onInspectEvent = { onInspectEvent(it) },
          onLoadMoreEvents = onLoadMoreEvents,
          onStartNewLife = onStartNewLife,
          onBackToSlots = onBackToSlots,
          eligibleSuccessors = activeGame.eligibleSuccessors,
          onContinueAsChild = onContinueAsChild,
          onOpenCrimePrison = { onOpenMoreSubScreen(MoreSubScreen.CRIME_PRISON) },
        )

        MainTab.PROFILE -> ProfileScreen(
          snapshot = snapshot,
          activeLifePaths = activeGame.activeLifePaths,
        )

        MainTab.CAREER -> CareerScreen(
          activeGame = activeGame,
          countries = countries,
          selectedCareerTab = uiState.selectedCareerTab,
          isBusy = uiState.isLoading,
          callbacks = careerCallbacks,
        )

        MainTab.POLITICS -> PoliticsScreen(
          snapshot = snapshot,
          availableActivities = activeGame.availableActivities,
          isBusy = uiState.isLoading,
          onPerformActivity = onPerformActivity,
          callbacks = politicsCallbacks,
        )

        MainTab.MORE -> NavDisplay(
          backStack = moreBackStack,
          onBack = { onCloseMoreSubScreen() },
          entryProvider = entryProvider {
            entry<MoreHubKey> {
              MoreHubScreen(
                snapshot = snapshot,
                countriesCount = countries.size,
                onSelectSubScreen = { sub -> onOpenMoreSubScreen(sub) },
              )
            }
            entry<MoreDetailKey> { key ->
              MoreSubScreenContent(
                subScreen = key.subScreen,
                activeGame = activeGame,
                countries = countries,
                themeMode = uiState.themeMode,
                isBusy = uiState.isLoading,
                callbacks = moreCallbacks,
                onThemeModeChange = onThemeModeChange,
                onSaveNow = onSaveNow,
                onRunIntegrityCheck = onRunIntegrityCheck,
                onRestoreBackup = onRestoreBackup,
                appUpdateState = uiState.appUpdateState,
                appVersionCode = uiState.appVersionCode,
                appVersionName = uiState.appVersionName,
                onCheckForUpdate = onCheckForUpdate,
                onDownloadUpdate = onDownloadUpdate,
                onExitToSaveSlots = onBackToSlots,
              )
            }
          },
        )
      }
    }
  }

  // Pending Life Event Interactive Modal
  snapshot.pendingEvent?.let { pending ->
    PendingEventModal(
      pendingEvent = pending,
      player = player,
      currency = snapshot.countryConfig.currency,
      isBusy = uiState.isLoading,
      onSelectChoice = onSelectPendingChoice,
    )
  }

  // Interactive Exam Quiz Modal
  uiState.activeExamQuiz?.let { quizExam ->
    val existingRecord = snapshot.examRecords.firstOrNull { it.examId == quizExam.id }
    ExamQuizDialog(
      exam = quizExam,
      existingRecord = existingRecord,
      isBusy = uiState.isLoading,
      onSubmitExam = onSubmitExam,
      onDismiss = onDismissExamQuiz,
    )
  }

  // Official Exam Score Percentile Report Modal
  uiState.lastExamResult?.let { resultState ->
    ExamResultModal(
      state = resultState,
      onDismiss = onDismissExamResult,
    )
  }

  // Event Inspection Dialog
  uiState.selectedEventForInspection?.let { event ->
    EventInspectionDialog(
      event = event,
      onDismiss = { onInspectEvent(null) },
    )
  }

  // Interactive Job Interview Dialog
  snapshot.pendingInterview?.let { interview ->
    JobInterviewDialog(
      session = interview,
      isBusy = uiState.isLoading,
      onSelectOption = onAnswerInterview,
    )
  }
}
