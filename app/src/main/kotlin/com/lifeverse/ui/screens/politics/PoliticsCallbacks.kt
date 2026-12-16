package com.lifeverse.ui.screens.politics

import androidx.compose.runtime.Immutable
import com.lifeverse.core.engine.CampaignActionType
import com.lifeverse.core.engine.CivicPoliticalAction
import com.lifeverse.core.model.BudgetDepartment
import com.lifeverse.core.model.IndustrialProgramFocus
import com.lifeverse.core.model.OwnershipTransitionType
import com.lifeverse.core.model.PublicEnterpriseSector
import com.lifeverse.core.model.PublicOwnershipStructure
import com.lifeverse.core.model.PublicServiceCategory
import com.lifeverse.core.model.SubsidyCategory

/** Interactive callbacks for Core Politics and all Stage 4 Political Economy sub-systems. */
@Immutable
data class PoliticsCallbacks(
  // Core Politics: Parties, Civic Actions, Campaigns, Elections, Bills
  val onJoinParty: (String) -> Unit,
  val onLeaveParty: () -> Unit,
  val onPerformCivicAction: (CivicPoliticalAction, Long) -> Unit,
  val onStartCampaign: (String, String, Long) -> Unit,
  val onRunCampaignActivity: (CampaignActionType) -> Unit,
  val onResolveElection: () -> Unit,
  val onSeekAppointment: (String) -> Unit,
  val onStepDownOffice: () -> Unit,
  val onProposeBill: (String, String, Long, Int, String) -> Unit,
  // 1. Compensation & Public-Sector Salaries
  val onProposeSalaryAdjustment: (PublicServiceCategory, Double, Double) -> Unit,
  val onUpdatePensionPolicy: (Double, Double, Int) -> Unit,
  // 2. National Wage & Labour Policy
  val onEnactMinimumWage: (String?, String?, String?, Long, Double, Int, Double, Double, Int) -> Unit,
  // 3. Treasury & National Budget
  val onAllocateBudget: (BudgetDepartment, Long) -> Unit,
  val onApproveBudget: () -> Unit,
  val onIssueDebt: (Long, String) -> Unit,
  val onRepayDebt: (Long) -> Unit,
  // 4. State-Owned Enterprises (SOEs)
  val onEstablishEnterprise: (String, PublicEnterpriseSector, PublicOwnershipStructure, Long, String) -> Unit,
  val onAppointEnterpriseDirector: (Long, String, Int) -> Unit,
  val onRecruitEnterpriseWorkforce: (Long, Int, Long) -> Unit,
  val onInvestEnterpriseInfra: (Long, Long) -> Unit,
  // 5. Industrial Policy & Development Zones
  val onLaunchIndustrialProgram: (String, IndustrialProgramFocus, String, String?, Long, Int) -> Unit,
  val onEstablishIndustrialZone: (String, String?, String, Double) -> Unit,
  // 6. Subsidies, Grants & PPPs
  val onLaunchSubsidyProgram: (String, SubsidyCategory, String?, Long, Int, String) -> Unit,
  val onCreatePpp: (String, String?, PublicEnterpriseSector, String, Long, Long, Double, Int) -> Unit,
  // 7. Privatization & Nationalization
  val onPrivatizeEnterprise: (Long, OwnershipTransitionType, Double, String) -> Unit,
  val onNationalizeBusiness: (Long, String) -> Unit,
  val onRestructureEnterprise: (Long) -> Unit,
)
