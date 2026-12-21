package com.lifeverse.ui.screens.more

import androidx.compose.runtime.Immutable
import com.lifeverse.core.engine.NpcInteractionType
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.DefenseCounselTier
import com.lifeverse.core.model.PrisonJobType
import com.lifeverse.core.model.PrisonProgramType
import com.lifeverse.core.model.PropertyInteriorStyle
import com.lifeverse.core.model.RelationshipType
import com.lifeverse.core.model.WillStrategy

/** Interactive callbacks for Finance & Real Estate sub-screens. */
@Immutable
data class FinancePropertyCallbacks(
  val onOpenOrDepositAccount: (String, Long) -> Unit,
  val onWithdrawFromAccount: (Long, Long) -> Unit,
  val onTakePersonalLoan: (String, Long, Int) -> Unit,
  val onRepayLoan: (Long, Long) -> Unit,
  val onBuyProperty: (String, Boolean) -> Unit,
  val onTogglePropertyRental: (Long) -> Unit,
  val onRenovateProperty: (Long) -> Unit,
  val onSellProperty: (Long) -> Unit,
  val onCustomizePropertyInterior: (Long, PropertyInteriorStyle) -> Unit = { _, _ -> },
)

/** Interactive callbacks for Entrepreneurship & Business P&L operations. */
@Immutable
data class BusinessCallbacks(
  val onFoundBusiness: (String, BusinessSector, Long) -> Unit,
  val onHireBusinessStaff: (Long, Int) -> Unit,
  val onLayoffBusinessStaff: (Long, Int) -> Unit,
  val onOpenBusinessBranch: (Long) -> Unit,
  val onTakeBusinessLoan: (Long, Long) -> Unit,
  val onRepayBusinessDebt: (Long, Long) -> Unit,
  val onIssueBusinessShares: (Long, Double) -> Unit,
  val onAcceptBuyoutOffer: (Long) -> Unit,
  val onSellOrCloseBusiness: (Long) -> Unit,
  val onSetBusinessWage: (Long, Long) -> Unit = { _, _ -> },
)

/** Interactive callbacks for Family Tree, Dynasty & Relationships Hub. */
@Immutable
data class RelationshipCallbacks(
  val onInteractWithNpc: (Long, NpcInteractionType) -> Unit,
  val onMeetNewPerson: (RelationshipType) -> Unit,
  val onSetWillStrategy: (WillStrategy, Long?) -> Unit = { _, _ -> },
  val onResolveFamilySecret: (String, Boolean) -> Unit = { _, _ -> },
)

/** Interactive callbacks for World Map relocation & Social Media posting. */
@Immutable
data class WorldSocialCallbacks(
  val onRelocateToCountry: (String, String) -> Unit,
  val onOpenExamsAndVisas: () -> Unit,
  val onPublishSocialPost: (String) -> Unit,
)

/** Interactive callbacks for Crime, Courtroom Trials & Prison gameplay. */
@Immutable
data class CrimePrisonCallbacks(
  val onJoinCriminalSyndicate: () -> Unit = {},
  val onCommitCrime: (String) -> Unit = {},
  val onHireDefenseAndBail: (DefenseCounselTier, Boolean) -> Unit = { _, _ -> },
  val onResolveTrial: (Boolean) -> Unit = {},
  val onAssignPrisonJob: (PrisonJobType) -> Unit = {},
  val onCompletePrisonProgram: (PrisonProgramType) -> Unit = {},
  val onInteractWithInmate: (Long, Boolean) -> Unit = { _, _ -> },
  val onRequestPrisonFamilyVisit: () -> Unit = {},
  val onPetitionParoleOrAppeal: () -> Unit = {},
  val onExpungeCriminalRecord: () -> Unit = {},
)

/** Interactive callbacks for Vehicles, Luxury Collectibles & Celebrity Fame. */
@Immutable
data class LifestyleFameCallbacks(
  val onBuyVehicle: (String) -> Unit = {},
  val onSellVehicle: (Long) -> Unit = {},
  val onServiceOrDriveVehicle: (Long, Boolean) -> Unit = { _, _ -> },
  val onBuyLuxuryAsset: (String) -> Unit = {},
  val onSellLuxuryAsset: (Long) -> Unit = {},
  val onGoViralOrInterview: (Boolean) -> Unit = {},
  val onSignBrandDeal: (String) -> Unit = {},
  val onResolveFameControversy: () -> Unit = {},
)

/** Unified bundle of Stage 3..6 callbacks passed into the More navigation host. */
@Immutable
data class MoreModuleCallbacks(
  val financeProperty: FinancePropertyCallbacks,
  val business: BusinessCallbacks,
  val relationships: RelationshipCallbacks,
  val worldSocial: WorldSocialCallbacks,
  val crimePrison: CrimePrisonCallbacks = CrimePrisonCallbacks(),
  val lifestyleFame: LifestyleFameCallbacks = LifestyleFameCallbacks(),
)
