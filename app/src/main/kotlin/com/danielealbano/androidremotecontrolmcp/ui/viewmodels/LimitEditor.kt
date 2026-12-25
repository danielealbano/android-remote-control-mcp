package com.danielealbano.androidremotecontrolmcp.ui.viewmodels

import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class LimitInputError {
    REQUIRED,
    NOT_A_NUMBER,
    OUT_OF_RANGE,
}

data class LimitField(
    val text: String,
    val error: LimitInputError? = null,
    val unlimited: Boolean = false,
)

class LimitEditor(
    private val store: suspend (Limit, Int) -> Boolean,
    private val storeUnlimited: suspend (Limit, Boolean) -> Boolean,
) {
    private val mutableFields = MutableStateFlow<Map<Limit, LimitField>>(emptyMap())
    val fields: StateFlow<Map<Limit, LimitField>> = mutableFields.asStateFlow()

    fun load(config: LimitsConfig) {
        mutableFields.value =
            Limit.entries.associateWith { limit ->
                LimitField(
                    text = (config.values[limit]?.takeIf(limit::isValid) ?: limit.defaultValue).toString(),
                    unlimited = config.isUnlimited(limit),
                )
            }
    }

    fun edit(
        limit: Limit,
        text: String,
    ): Int? {
        val value = text.trim().toIntOrNull()
        val error =
            when {
                text.isBlank() -> LimitInputError.REQUIRED
                value == null -> LimitInputError.NOT_A_NUMBER
                !limit.isValid(value) -> LimitInputError.OUT_OF_RANGE
                else -> null
            }
        set(limit, LimitField(text, error, unlimited = false))
        return value.takeIf { error == null }
    }

    suspend fun save(
        limit: Limit,
        value: Int,
    ) {
        if (store(limit, value)) {
            mutableFields.update { current ->
                val field = current[limit] ?: return@update current
                current + (limit to field.copy(unlimited = false, error = null))
            }
            return
        }
        markIfUnchanged(limit, value, LimitInputError.OUT_OF_RANGE)
    }

    suspend fun setUnlimited(
        limit: Limit,
        unlimited: Boolean,
    ) {
        if (storeUnlimited(limit, unlimited)) {
            mutableFields.update { current ->
                val field = current[limit] ?: return@update current
                current + (limit to field.copy(unlimited = unlimited, error = null))
            }
        } else {
            mutableFields.update { current ->
                val field = current[limit] ?: return@update current
                current + (limit to field.copy(error = LimitInputError.OUT_OF_RANGE))
            }
        }
    }

    private fun markIfUnchanged(
        limit: Limit,
        value: Int,
        error: LimitInputError,
    ) {
        mutableFields.update { current ->
            val latest = current[limit]
            if (latest != null && latest.text.trim().toIntOrNull() == value) {
                current + (limit to latest.copy(error = error))
            } else {
                current
            }
        }
    }

    private fun set(
        limit: Limit,
        field: LimitField,
    ) {
        mutableFields.update { it + (limit to field) }
    }
}
