package com.danielealbano.androidremotecontrolmcp.integration

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.FetchResult
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.FetchedBody
import com.danielealbano.androidremotecontrolmcp.mcp.oauth.OAuthHttpFetcher
import com.danielealbano.androidremotecontrolmcp.utils.textAsReceived
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import java.util.concurrent.CopyOnWriteArrayList

/**
 * In-memory [OAuthHttpFetcher] for tests: serves [bodies] by exact URL (a failed download for anything else, or for a
 * body over the limit) and records every URL asked for in [requested].
 */
class FakeOAuthHttpFetcher(
    private val bodies: Map<String, FetchedBody> = emptyMap(),
) : OAuthHttpFetcher {
    val requested = CopyOnWriteArrayList<String>()

    override suspend fun get(
        url: String,
        accept: String,
        maxBytes: Int,
    ): FetchResult {
        requested += url
        val body = bodies[url]
        return when {
            body == null -> FetchResult.Failed(textAsReceived(NOT_SERVED))
            body.bytes.size > maxBytes -> FetchResult.Failed(uiText(R.string.log_fetch_too_large, "$maxBytes"))
            else -> FetchResult.Fetched(body)
        }
    }

    companion object {
        /** The reason of a download this fake does not serve. */
        const val NOT_SERVED = "not served by the test"

        /** A body served as `application/json`. */
        fun json(body: String): FetchedBody = FetchedBody("application/json", body.encodeToByteArray())
    }
}
