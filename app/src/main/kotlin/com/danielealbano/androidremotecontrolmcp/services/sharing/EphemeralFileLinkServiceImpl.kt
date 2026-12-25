package com.danielealbano.androidremotecontrolmcp.services.sharing

import com.danielealbano.androidremotecontrolmcp.data.model.Limit
import com.danielealbano.androidremotecontrolmcp.data.model.LimitsConfig
import com.danielealbano.androidremotecontrolmcp.data.repository.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory implementation of [EphemeralFileLinkService].
 *
 * All state — including the blob bytes — lives in a [Mutex]-guarded insertion-ordered map in RAM.
 * Nothing is written to disk and nothing is persisted across process death. Tokens/URLs are never logged.
 */
@Singleton
class EphemeralFileLinkServiceImpl
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
    ) : EphemeralFileLinkService {
        /** Test seam for the clock; defaults to the wall clock. */
        internal var clockMs: () -> Long = { System.currentTimeMillis() }

        private val mutex = Mutex()
        private val entries = LinkedHashMap<String, LinkEntry>()

        override suspend fun register(
            bytes: ByteArray,
            mimeType: String,
            fileName: String,
        ): String =
            mutex.withLock {
                val limits = settingsRepository.getServerConfig().limits
                val maxLinks = limits.limit(Limit.SHARE_LINK_COUNT)
                val maxTotalBytes = limits.limit(Limit.SHARE_LINK_TOTAL_MB)?.toLong()?.times(BYTES_PER_MB)
                val ttlMs = limits.limit(Limit.SHARE_LINK_TTL_MINUTES)?.toLong()?.times(MILLIS_PER_MINUTE)
                if (maxTotalBytes != null) {
                    require(bytes.size <= maxTotalBytes) {
                        "Blob (${bytes.size} bytes) exceeds the in-memory link budget of $maxTotalBytes bytes."
                    }
                }
                purgeExpiredLocked()
                val token = CapabilityToken.generate()
                // Evict oldest (FIFO) until the new blob fits within both the count and byte budgets.
                // Terminates: the new blob alone is ≤ maxTotalBytes, so evicting to empty always admits it.
                while (entries.isNotEmpty() && overBudget(maxLinks, maxTotalBytes, bytes.size)) {
                    entries.remove(
                        entries.entries
                            .iterator()
                            .next()
                            .key,
                    )
                }
                entries[token] =
                    LinkEntry(
                        token = token,
                        bytes = bytes,
                        mimeType = mimeType,
                        fileName = fileName,
                        expiresAtMs = ttlMs?.let { clockMs() + it } ?: Long.MAX_VALUE,
                    )
                token
            }

        override suspend fun resolve(token: String): LinkEntry? =
            mutex.withLock {
                // purgeExpiredLocked() already dropped every expired entry, so any survivor is live.
                purgeExpiredLocked()
                entries[token]
            }

        override suspend fun purgeExpired() = mutex.withLock { purgeExpiredLocked() }

        override fun pathFor(token: String): String = EphemeralFileLinkService.PATH_PREFIX + token

        private fun currentTotalBytesLocked(): Long = entries.values.sumOf { it.bytes.size.toLong() }

        private fun overBudget(
            maxLinks: Int?,
            maxTotalBytes: Long?,
            incomingBytes: Int,
        ): Boolean {
            val overCount = maxLinks != null && entries.size >= maxLinks
            val overBytes = maxTotalBytes != null && currentTotalBytesLocked() + incomingBytes > maxTotalBytes
            return overCount || overBytes
        }

        private fun purgeExpiredLocked() {
            val now = clockMs()
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                if (now >= iterator.next().value.expiresAtMs) {
                    iterator.remove()
                }
            }
        }

        private companion object {
            const val BYTES_PER_MB = 1024L * 1024L
            const val MILLIS_PER_MINUTE = 60_000L
        }
    }
