package com.lifeverse

import androidx.navigation3.runtime.NavKey
import com.lifeverse.ui.MoreSubScreen
import kotlinx.serialization.Serializable

/** Top-level Navigation 3 destination keys for LIFEVERSE. */
@Serializable data object SaveSlotsKey : NavKey

@Serializable data object CharacterCreatorKey : NavKey

@Serializable data object GameShellKey : NavKey

/** Nested Navigation 3 keys for the MORE hub and its 10 detail screens. */
@Serializable data object MoreHubKey : NavKey

@Serializable data class MoreDetailKey(val subScreen: MoreSubScreen) : NavKey
