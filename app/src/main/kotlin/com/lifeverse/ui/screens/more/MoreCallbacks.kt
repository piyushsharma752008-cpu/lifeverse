package com.lifeverse.ui.screens.more

import androidx.compose.runtime.Immutable
import com.lifeverse.core.engine.NpcInteractionType
import com.lifeverse.core.model.BusinessSector
import com.lifeverse.core.model.RelationshipType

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

/** Interactive callbacks for Family Tree & Relationships Hub. */
@Immutable
data class RelationshipCallbacks(
  val onInteractWithNpc: (Long, NpcInteractionType) -> Unit,
  val onMeetNewPerson: (RelationshipType) -> Unit,
)

/** Interactive callbacks for World Map relocation & Social Media posting. */
@Immutable
data class WorldSocialCallbacks(
  val onRelocateToCountry: (String, String) -> Unit,
  val onOpenExamsAndVisas: () -> Unit,
  val onPublishSocialPost: (String) -> Unit,
)

/** Unified bundle of Stage 3 & Stage 5 callbacks passed into the More navigation host. */
@Immutable
data class MoreModuleCallbacks(
  val financeProperty: FinancePropertyCallbacks,
  val business: BusinessCallbacks,
  val relationships: RelationshipCallbacks,
  val worldSocial: WorldSocialCallbacks,
)
