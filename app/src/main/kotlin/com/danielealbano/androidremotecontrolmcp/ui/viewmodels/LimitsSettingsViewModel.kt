package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val FLOW_TIMEOUT_MS = 5_000L

@HiltViewModel
class LimitsSettingsViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        val limits: StateFlow<LimitsConfig> =
            settingsRepository.serverConfig
                .map { it.limits }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(FLOW_TIMEOUT_MS), LimitsConfig())

        private val editor =
            LimitEditor(
                store = { limit, value -> settingsRepository.updateLimit(limit, value).isSuccess },
                storeUnlimited = { limit, unlimited ->
                    settingsRepository.updateLimitUnlimited(limit, unlimited)
                    true
                },
            )
        val limitFields: StateFlow<Map<Limit, LimitField>> = editor.fields

        private val changes = Channel<LimitChange>(Channel.UNLIMITED)

        init {
            viewModelScope.launch(ioDispatcher) {
                for (change in changes) {
                    when (change) {
                        is LimitChange.Value -> editor.save(change.limit, change.value)
                        is LimitChange.Unlimited -> editor.setUnlimited(change.limit, change.unlimited)
                    }
                }
            }
            refresh()
        }

        fun updateLimit(
            limit: Limit,
            text: String,
        ) {
            editor.edit(limit, text)?.let { changes.trySend(LimitChange.Value(limit, it)) }
        }

        fun updateLimitUnlimited(
            limit: Limit,
            unlimited: Boolean,
        ) {
            changes.trySend(LimitChange.Unlimited(limit, unlimited))
        }

        fun refresh() {
            viewModelScope.launch(ioDispatcher) { editor.load(settingsRepository.getServerConfig().limits) }
        }

        override fun onCleared() {
            changes.close()
        }

        private sealed interface LimitChange {
            data class Value(
                val limit: Limit,
                val value: Int,
            ) : LimitChange

            data class Unlimited(
                val limit: Limit,
                val unlimited: Boolean,
            ) : LimitChange
        }
    }
