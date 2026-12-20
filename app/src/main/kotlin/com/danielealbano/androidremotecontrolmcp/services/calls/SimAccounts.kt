package com.danielealbano.androidremotecontrolmcp.services.calls

import com.danielealbano.androidremotecontrolmcp.data.model.SimAccount

/**
 * The SIM accounts: the active subscriptions that have a call-capable `PhoneAccountHandle`, ordered by slot, with
 * `account_id` = the subscription id.
 */
internal class SimAccounts(
    private val platform: CallsPlatform,
) {
    suspend fun list(): List<SimAccount> {
        val data = platform.simData()
        return data.subscriptions
            .mapNotNull { subscription ->
                data.handles.firstOrNull { it.subscriptionId == subscription.subscriptionId }?.let { handle ->
                    SimAccount(
                        accountId = subscription.subscriptionId,
                        simSlot = subscription.slot,
                        displayName = subscription.displayName,
                        carrierName = subscription.carrierName,
                        defaultForCalls = subscription.subscriptionId == data.defaultVoiceSubscriptionId,
                        handleId = handle.id,
                        handleComponent = handle.component,
                    )
                }
            }.sortedWith(compareBy({ it.simSlot }, { it.accountId }))
    }

    /** The account with [accountId] among [accounts], compared as a `Long`; none is [CallsError.AccountNotFound]. */
    fun find(
        accounts: List<SimAccount>,
        accountId: Long,
    ): SimAccount =
        accounts.firstOrNull { it.accountId.toLong() == accountId }
            ?: callsFailure(CallsError.AccountNotFound())

    /** The account a call log row's handle id and component belong to, or null. */
    fun forHandle(
        accounts: List<SimAccount>,
        handleId: String?,
        handleComponent: String?,
    ): SimAccount? = accounts.firstOrNull { it.handleId == handleId && it.handleComponent == handleComponent }
}
