package com.lifeverse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.lifeverse.di.ThemeMode
import com.lifeverse.ui.CareerSubTab
import com.lifeverse.ui.LifeverseScreen
import com.lifeverse.ui.LifeverseViewModel
import com.lifeverse.ui.screens.CareerCallbacks
import com.lifeverse.ui.screens.CharacterCreationScreen
import com.lifeverse.ui.screens.MainShellScreen
import com.lifeverse.ui.screens.SaveSlotsScreen
import com.lifeverse.ui.screens.more.BusinessCallbacks
import com.lifeverse.ui.screens.more.CrimePrisonCallbacks
import com.lifeverse.ui.screens.more.FinancePropertyCallbacks
import com.lifeverse.ui.screens.more.LifestyleFameCallbacks
import com.lifeverse.ui.screens.more.MoreModuleCallbacks
import com.lifeverse.ui.screens.more.RelationshipCallbacks
import com.lifeverse.ui.screens.more.WorldSocialCallbacks
import com.lifeverse.ui.screens.politics.PoliticsCallbacks

/**
 * Top-level Navigation 3 host synchronizing [LifeverseViewModel.uiState]
 * with a serializable [NavDisplay] back stack.
 */
@Composable
fun MainNavigation(
  viewModel: LifeverseViewModel,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val backStack = rememberNavBackStack(SaveSlotsKey)

  LaunchedEffect(uiState.screen) {
    when (uiState.screen) {
      is LifeverseScreen.SaveSlots -> {
        while (backStack.size > 1) {
          backStack.removeLastOrNull()
        }
      }
      is LifeverseScreen.CharacterCreator -> {
        if (backStack.lastOrNull() != CharacterCreatorKey) {
          while (backStack.size > 1) {
            backStack.removeLastOrNull()
          }
          backStack.add(CharacterCreatorKey)
        }
      }
      is LifeverseScreen.ActiveGame -> {
        if (backStack.lastOrNull() != GameShellKey) {
          while (backStack.size > 1) {
            backStack.removeLastOrNull()
          }
          backStack.add(GameShellKey)
        }
      }
    }
  }

  val countries = uiState.countries

  NavDisplay(
    modifier = modifier.fillMaxSize(),
    backStack = backStack,
    onBack = { viewModel.backToSaveSlots() },
    entryProvider = entryProvider {
      entry<SaveSlotsKey> {
        val slotsScreen = uiState.screen as? LifeverseScreen.SaveSlots
        if (slotsScreen != null) {
          SaveSlotsScreen(
            slots = slotsScreen.slots,
            countries = slotsScreen.countries,
            themeMode = uiState.themeMode,
            isLoading = uiState.isLoading,
            errorMessage = uiState.errorMessage,
            statusMessage = uiState.statusMessage,
            healthReportBanner = uiState.healthReportBanner,
            appUpdateState = uiState.appUpdateState,
            appVersionName = uiState.appVersionName,
            onCreateNewLife = viewModel::openCharacterCreator,
            onLoadSlot = viewModel::loadSaveSlot,
            onRestoreBackup = viewModel::restoreBackup,
            onDeleteSlot = viewModel::deleteSaveSlot,
            onRefresh = viewModel::refreshSaveSlots,
            onCycleThemeMode = {
              val next = when (uiState.themeMode) {
                ThemeMode.SYSTEM -> ThemeMode.LIGHT
                ThemeMode.LIGHT -> ThemeMode.DARK
                ThemeMode.DARK -> ThemeMode.SYSTEM
              }
              viewModel.setThemeMode(next)
            },
            onCheckForUpdate = { viewModel.checkForAppUpdate(silent = false) },
            onDownloadUpdate = viewModel::downloadAndInstallUpdate,
            onDismissUpdate = viewModel::dismissAppUpdateBanner,
            onDismissError = viewModel::dismissError,
            onDismissStatus = viewModel::dismissStatus,
            onDismissHealthReport = viewModel::dismissHealthReport,
          )
        } else {
          Box(modifier = Modifier.fillMaxSize())
        }
      }

      entry<CharacterCreatorKey> {
        val creator = uiState.screen as? LifeverseScreen.CharacterCreator
        if (creator != null) {
          CharacterCreationScreen(
            state = creator,
            isLoading = uiState.isLoading,
            errorMessage = uiState.errorMessage,
            onBack = viewModel::backToSaveSlots,
            onNameChange = viewModel::updateCreatorName,
            onSlotNameChange = viewModel::updateCreatorSlotName,
            onRandomizeName = viewModel::randomizeCreatorName,
            onSelectGender = viewModel::selectCreatorGender,
            onSelectCountry = viewModel::selectCreatorCountry,
            onSelectCity = viewModel::selectCreatorCity,
            onBirthDateChange = viewModel::updateCreatorBirthDate,
            onSelectFamilyBackground = { bg ->
              viewModel.updateCreator { it.copy(familyBackgroundLabel = bg) }
            },
            onSelectEconomicTier = { tier ->
              viewModel.updateCreator { it.copy(economicTier = tier) }
            },
            onTraitChange = viewModel::updateCreatorTrait,
            onRandomizeTraits = viewModel::randomizeCreatorTraits,
            onResetTraitsBalanced = viewModel::resetCreatorTraitsBalanced,
            onSelectDifficulty = { diff ->
              viewModel.updateCreator { it.copy(difficulty = diff) }
            },
            onSeedChange = { seed ->
              viewModel.updateCreator { it.copy(seedText = seed) }
            },
            onRandomizeSeed = viewModel::randomizeCreatorSeed,
            onStartLife = viewModel::createNewLife,
            onDismissError = viewModel::dismissError,
          )
        } else {
          Box(modifier = Modifier.fillMaxSize())
        }
      }

      entry<GameShellKey> {
        val activeGame = uiState.screen as? LifeverseScreen.ActiveGame
        if (activeGame != null) {
          val allCountries = countries.ifEmpty { listOf(activeGame.snapshot.countryConfig) }
          val careerCallbacks = remember(viewModel) {
            CareerCallbacks(
              onSelectCareerTab = viewModel::selectCareerTab,
              onPerformActivity = viewModel::performActivity,
              onApplyForProfession = viewModel::applyForProfession,
              onWorkHarder = viewModel::workHarder,
              onRequestRaiseOrPromotion = viewModel::requestRaiseOrPromotion,
              onSwitchToFreelance = viewModel::switchToFreelance,
              onResignFromJob = viewModel::resignFromJob,
              onRetireFromCareer = viewModel::retireFromCareer,
              onEnrollInEducation = viewModel::enrollInEducation,
              onStudyForExam = viewModel::studyForExam,
              onOpenExamQuiz = viewModel::openExamQuiz,
              onRelocateToCountry = viewModel::relocateToCountry,
              onStartJobInterview = viewModel::startJobInterview,
              onPerformSpecialtyWorkAction = viewModel::performSpecialtyWorkAction,
              onInteractWorkplace = viewModel::interactWorkplace,
              onRunPerformanceReview = viewModel::runPerformanceReview,
              onJoinSchoolClub = viewModel::joinSchoolClub,
              onCompeteInSchoolClub = viewModel::competeInSchoolClub,
              onMeetSchoolPeerOrMentor = viewModel::meetSchoolPeerOrMentor,
            )
          }
          val moreCallbacks = remember(viewModel) {
            MoreModuleCallbacks(
              financeProperty = FinancePropertyCallbacks(
                onOpenOrDepositAccount = viewModel::openOrDepositAccount,
                onWithdrawFromAccount = viewModel::withdrawFromAccount,
                onTakePersonalLoan = viewModel::takePersonalLoan,
                onRepayLoan = viewModel::repayLoan,
                onBuyProperty = viewModel::buyProperty,
                onTogglePropertyRental = viewModel::togglePropertyRental,
                onRenovateProperty = viewModel::renovateProperty,
                onSellProperty = viewModel::sellProperty,
                onCustomizePropertyInterior = viewModel::customizePropertyInterior,
              ),
              business = BusinessCallbacks(
                onFoundBusiness = viewModel::foundBusiness,
                onHireBusinessStaff = viewModel::hireBusinessStaff,
                onLayoffBusinessStaff = viewModel::layoffBusinessStaff,
                onOpenBusinessBranch = viewModel::openBusinessBranch,
                onTakeBusinessLoan = viewModel::takeBusinessLoan,
                onRepayBusinessDebt = viewModel::repayBusinessDebt,
                onIssueBusinessShares = viewModel::issueBusinessShares,
                onAcceptBuyoutOffer = viewModel::acceptBuyoutOffer,
                onSellOrCloseBusiness = viewModel::sellOrCloseBusiness,
                onSetBusinessWage = viewModel::setPrivateBusinessWage,
              ),
              relationships = RelationshipCallbacks(
                onInteractWithNpc = viewModel::interactWithNpc,
                onMeetNewPerson = viewModel::meetNewPerson,
                onSetWillStrategy = viewModel::setWillStrategy,
                onResolveFamilySecret = viewModel::resolveFamilySecret,
              ),
              worldSocial = WorldSocialCallbacks(
                onRelocateToCountry = viewModel::relocateToCountry,
                onOpenExamsAndVisas = { viewModel.selectCareerTab(CareerSubTab.EXAMS) },
                onPublishSocialPost = viewModel::publishSocialPost,
              ),
              crimePrison = CrimePrisonCallbacks(
                onJoinCriminalSyndicate = viewModel::joinCriminalSyndicate,
                onCommitCrime = viewModel::commitCrime,
                onHireDefenseAndBail = viewModel::hireDefenseAndBail,
                onResolveTrial = viewModel::resolveTrial,
                onAssignPrisonJob = viewModel::assignPrisonJob,
                onCompletePrisonProgram = viewModel::completePrisonProgram,
                onInteractWithInmate = viewModel::interactWithPrisonInmate,
                onRequestPrisonFamilyVisit = viewModel::requestPrisonFamilyVisit,
                onPetitionParoleOrAppeal = viewModel::petitionParoleOrAppeal,
                onExpungeCriminalRecord = viewModel::expungeCriminalRecord,
              ),
              lifestyleFame = LifestyleFameCallbacks(
                onBuyVehicle = viewModel::buyVehicle,
                onSellVehicle = viewModel::sellVehicle,
                onServiceOrDriveVehicle = viewModel::serviceOrDriveVehicle,
                onBuyLuxuryAsset = viewModel::buyLuxuryAsset,
                onSellLuxuryAsset = viewModel::sellLuxuryAsset,
                onGoViralOrInterview = viewModel::goViralOrInterview,
                onSignBrandDeal = viewModel::signBrandDeal,
                onResolveFameControversy = viewModel::resolveFameControversy,
              ),
            )
          }
          val politicsCallbacks = remember(viewModel) {
            PoliticsCallbacks(
              onJoinParty = viewModel::joinPoliticalParty,
              onLeaveParty = viewModel::leavePoliticalParty,
              onPerformCivicAction = viewModel::performCivicPoliticalAction,
              onStartCampaign = viewModel::startElectionCampaign,
              onRunCampaignActivity = viewModel::runCampaignActivity,
              onResolveElection = viewModel::resolvePlayerElection,
              onSeekAppointment = viewModel::seekExecutiveAppointment,
              onStepDownOffice = viewModel::stepDownFromOffice,
              onProposeBill = viewModel::proposeAndVoteBill,
              onProposeSalaryAdjustment = viewModel::proposeSalaryAdjustment,
              onUpdatePensionPolicy = viewModel::updatePensionPolicy,
              onEnactMinimumWage = viewModel::enactMinimumWagePolicy,
              onAllocateBudget = viewModel::allocateDepartmentBudget,
              onApproveBudget = viewModel::approveAnnualBudget,
              onIssueDebt = viewModel::issueGovernmentDebt,
              onRepayDebt = viewModel::repayGovernmentDebt,
              onEstablishEnterprise = viewModel::establishPublicEnterprise,
              onAppointEnterpriseDirector = viewModel::appointEnterpriseDirector,
              onRecruitEnterpriseWorkforce = viewModel::recruitEnterpriseWorkforce,
              onInvestEnterpriseInfra = viewModel::investInEnterpriseInfrastructure,
              onLaunchIndustrialProgram = viewModel::launchIndustrialProgram,
              onEstablishIndustrialZone = viewModel::establishIndustrialZone,
              onLaunchSubsidyProgram = viewModel::launchSubsidyProgram,
              onCreatePpp = viewModel::createPublicPrivatePartnership,
              onPrivatizeEnterprise = viewModel::executePrivatization,
              onNationalizeBusiness = viewModel::executeNationalization,
              onRestructureEnterprise = viewModel::restructurePublicEnterprise,
            )
          }
          MainShellScreen(
            activeGame = activeGame,
            uiState = uiState,
            countries = allCountries,
            careerCallbacks = careerCallbacks,
            politicsCallbacks = politicsCallbacks,
            moreCallbacks = moreCallbacks,
            onSelectTab = viewModel::selectTab,
            onOpenMoreSubScreen = viewModel::openMoreSubScreen,
            onCloseMoreSubScreen = viewModel::closeMoreSubScreen,
            onAgeUp = viewModel::ageUp,
            onOpenActivities = { viewModel.setShowActivitiesSheet(true) },
            onDismissActivities = { viewModel.setShowActivitiesSheet(false) },
            onPerformActivity = viewModel::performActivity,
            onSelectPendingChoice = viewModel::chooseEventOption,
            onInspectEvent = viewModel::inspectEvent,
            onLoadMoreEvents = viewModel::loadMoreEvents,
            onSubmitExam = viewModel::submitExamAttempt,
            onDismissExamQuiz = viewModel::dismissExamQuiz,
            onDismissExamResult = viewModel::dismissExamResult,
            onStartNewLife = viewModel::openCharacterCreator,
            onBackToSlots = viewModel::backToSaveSlots,
            onContinueAsChild = viewModel::continueAsSuccessor,
            onAnswerInterview = viewModel::answerJobInterviewQuestion,
            onThemeModeChange = viewModel::setThemeMode,
            onSaveNow = viewModel::saveNow,
            onRunIntegrityCheck = {
              viewModel.runIntegrityCheck(activeGame.snapshot.world.saveSlotId)
            },
            onRestoreBackup = {
              viewModel.restoreBackup(activeGame.snapshot.world.saveSlotId)
            },
            onCheckForUpdate = { viewModel.checkForAppUpdate(silent = false) },
            onDownloadUpdate = viewModel::downloadAndInstallUpdate,
            onDismissError = viewModel::dismissError,
            onDismissStatus = viewModel::dismissStatus,
            onDismissHealthReport = viewModel::dismissHealthReport,
          )
        } else {
          Box(modifier = Modifier.fillMaxSize())
        }
      }
    },
  )
}
