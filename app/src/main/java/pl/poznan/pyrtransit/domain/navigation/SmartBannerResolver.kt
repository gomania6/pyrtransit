package pl.poznan.pyrtransit.domain.navigation

import androidx.compose.runtime.Immutable

/**
 * Единая контекстная плашка (Smart Banner) на экране навигации «Еду».
 * В любой момент времени отображается не более одного приоритетного уведомления.
 */
@Immutable
sealed interface SmartBanner {
    data class RerouteAlert(val proposal: RerouteProposal) : SmartBanner
    data class WalkPace(val status: WalkPaceStatus, val marginSeconds: Int) : SmartBanner
    data class EarlyIntercept(val proposal: EarlyInterceptProposal) : SmartBanner
    data object ScheduleFallback : SmartBanner
}

object SmartBannerResolver {

    fun resolve(state: NavigationState): SmartBanner? {
        if (!state.isActive || state.phase == TripPhase.COMPLETED) return null

        val proposal = state.rerouteProposal?.takeIf { it.reason != RerouteTriggerReason.MANUAL_REQUEST }
        if (proposal != null && proposal.isCritical) {
            return SmartBanner.RerouteAlert(proposal)
        }

        val isWalkingToBoard = state.phase == TripPhase.WALKING_TO_STOP || state.phase == TripPhase.TRANSFER_WALK
        if (isWalkingToBoard && state.walkPaceStatus == WalkPaceStatus.LATE) {
            return SmartBanner.WalkPace(
                status = WalkPaceStatus.LATE,
                marginSeconds = state.walkMarginSeconds ?: -60
            )
        }

        state.earlyIntercept?.let { intercept ->
            return SmartBanner.EarlyIntercept(intercept)
        }

        if (proposal != null) {
            return SmartBanner.RerouteAlert(proposal)
        }

        if (state.isScheduleFallback) {
            return SmartBanner.ScheduleFallback
        }

        val pace = state.walkPaceStatus
        if (isWalkingToBoard && pace != null) {
            return SmartBanner.WalkPace(
                status = pace,
                marginSeconds = state.walkMarginSeconds ?: 0
            )
        }

        return null
    }
}
