package com.danielealbano.androidremotecontrolmcp.services.sharing

import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory implementation of [SharedContentInbox].
 *
 * State — including blob bytes — lives in a [Mutex]-guarded insertion-ordered map in RAM; nothing is
 * written to disk or persisted.
 */
@Singleton
class SharedContentInboxImpl
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
    ) : SharedContentInbox {
        /** Test seam for the clock; defaults to the wall clock. */
        internal var clockMs: () -> Long = { System.currentTimeMillis() }

        private val mutex = Mutex()
        private val items = LinkedHashMap<String, SharedItem>()

        override suspend fun add(item: SharedItem): Boolean {
            val limits = settingsRepository.getServerConfig().limits
            val maxFileBytes =
                limits.limit(Limit.SHARED_INBOX_FILE_MB)?.toLong()?.times(SharedContentInbox.BYTES_PER_MB)
            if (maxFileBytes != null && item.sizeBytes > maxFileBytes) {
                return false
            }
            val maxItems = limits.limit(Limit.SHARED_INBOX_ITEMS)
            val maxTotalBytes =
                limits.limit(Limit.SHARED_INBOX_TOTAL_MB)?.toLong()?.times(SharedContentInbox.BYTES_PER_MB)
            mutex.withLock {
                purgeExpiredLocked()
                while (overBudget(maxItems, maxTotalBytes, item.sizeBytes)) {
                    if (items.isEmpty()) break
                    items.remove(
                        items.entries
                            .iterator()
                            .next()
                            .key,
                    )
                }
                items[item.id] = item
            }
            return true
        }

        override suspend fun drainAll(): List<SharedItem> =
            mutex.withLock {
                purgeExpiredLocked()
                val snapshot = items.values.toList()
                items.clear()
                snapshot
            }

        override suspend fun purgeExpired() = mutex.withLock { purgeExpiredLocked() }

        private fun currentTotalBytesLocked(): Long = items.values.sumOf { it.sizeBytes }

        private fun overBudget(
            maxItems: Int?,
            maxTotalBytes: Long?,
            incomingBytes: Long,
        ): Boolean {
            val overCount = maxItems != null && items.size >= maxItems
            val overBytes = maxTotalBytes != null && currentTotalBytesLocked() + incomingBytes > maxTotalBytes
            return overCount || overBytes
        }

        private fun purgeExpiredLocked() {
            val now = clockMs()
            val iterator = items.entries.iterator()
            while (iterator.hasNext()) {
                if (now >= iterator.next().value.expiresAtMs) {
                    iterator.remove()
                }
            }
        }
    }
