package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.TrafficTick

sealed class MainServiceEvent {
    data object SubscriptionFailed : MainServiceEvent()
    data object SubscriptionsChanged : MainServiceEvent()
    data object StopUnconfirmed : MainServiceEvent()
    data object Recovering : MainServiceEvent()
    data object TunnelStalled : MainServiceEvent()
    data object StateRunning : MainServiceEvent()
    data object StateNotRunning : MainServiceEvent()
    data object StateStartSuccess : MainServiceEvent()
    data class StateStartFailure(val detail: String) : MainServiceEvent()
    data object StateStopSuccess : MainServiceEvent()
    data class Traffic(val tick: TrafficTick) : MainServiceEvent()
    data class MeasureDelayResult(val result: ConnectionTestResult, val requestId: String) : MainServiceEvent()
    data class MeasureDelayCancelled(val requestId: String) : MainServiceEvent()
    data class MeasureConfigSuccess(val result: RealPingResult, val requestId: String) : MainServiceEvent()
    data class MeasureConfigNotify(val progress: String, val requestId: String) : MainServiceEvent()
    data class MeasureConfigFinish(val requestId: String, val incomplete: Boolean = false) : MainServiceEvent()
    data class MeasureConfigCancelled(val requestId: String) : MainServiceEvent()
}
