package com.danielealbano.androidremotecontrolmcp.mcp.oauth

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.log
import com.danielealbano.androidremotecontrolmcp.mcp.canonicalResource
import com.danielealbano.androidremotecontrolmcp.mcp.effectiveBaseUrl
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.URLBuilder
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/** `POST /token` — dispatches by `grant_type`. */
internal suspend fun ApplicationCall.handleToken(deps: OAuthRouteDeps) {
    val form = receiveParameters()
    when (form["grant_type"]) {
        "authorization_code" -> handleAuthorizationCodeGrant(deps, form)
        "refresh_token" -> handleRefreshTokenGrant(deps, form)
        else -> respondOAuthError(HttpStatusCode.BadRequest, "unsupported_grant_type")
    }
}

private suspend fun ApplicationCall.handleAuthorizationCodeGrant(
    deps: OAuthRouteDeps,
    form: Parameters,
) {
    val code = form["code"]?.let { deps.authorizationCodeStore.consume(it, deps.nowMs()) }
    val clientId = form["client_id"]
    val refusal = codeGrantRefusal(form, code, request.headers[HttpHeaders.Authorization] != null)
    if (refusal != null || code == null) {
        deps.serverLog.log(
            ServerLogEntry.Type.OAUTH,
            R.string.log_oauth_code_refused,
            clientId?.takeIf { it.isNotEmpty() }?.let(::loggable) ?: uiText(R.string.log_oauth_no_client_id),
            refusal?.reason ?: UNKNOWN_CODE,
        )
        respondOAuthError(HttpStatusCode.BadRequest, refusal?.error ?: "invalid_grant")
        return
    }
    val jti = UUID.randomUUID().toString()
    val grant = recordGrant(deps, code, jti)
    val displayName = grant.clientName ?: code.clientId
    deps.serverLog.log(ServerLogEntry.Type.OAUTH, R.string.log_oauth_tokens_issued, loggable(displayName))
    respondTokens(
        access = deps.tokenService.issueAccessToken(code.clientId, code.resource, grant.connectionId),
        refresh = deps.tokenService.issueRefreshToken(code.clientId, jti, code.resource, grant.connectionId),
    )
}

/** Why `/token` refuses a code: the OAuth [error], and the logged [reason], so a failed login can be diagnosed. */
private class CodeRefusal(
    val error: String,
    val reason: UiText,
)

/** The refusal of the code grant [form] for [code] (null when unknown, used or expired), or null when it is valid. */
private fun codeGrantRefusal(
    form: Parameters,
    code: AuthorizationCode?,
    authorizationHeaderSent: Boolean,
): CodeRefusal? {
    val clientId = form["client_id"]
    val resourceForm = form["resource"]
    return when {
        form["code"].isNullOrEmpty() -> {
            CodeRefusal("invalid_request", uiText(R.string.log_oauth_refusal_no_code))
        }

        code == null -> {
            CodeRefusal("invalid_grant", UNKNOWN_CODE)
        }

        form["redirect_uri"] != code.redirectUri -> {
            CodeRefusal("invalid_grant", uiText(R.string.log_oauth_refusal_redirect_uri))
        }

        clientId.isNullOrEmpty() -> {
            val reason =
                if (authorizationHeaderSent) {
                    R.string.log_oauth_refusal_no_client_id_header_sent
                } else {
                    R.string.log_oauth_refusal_no_client_id_header_absent
                }
            CodeRefusal("invalid_request", uiText(reason))
        }

        clientId != code.clientId -> {
            CodeRefusal("invalid_grant", uiText(R.string.log_oauth_refusal_client_id))
        }

        !resourceForm.isNullOrEmpty() && !OAuthPolicy.resourceMatches(resourceForm, code.resource) -> {
            CodeRefusal("invalid_grant", uiText(R.string.log_oauth_refusal_resource, loggable(resourceForm)))
        }

        !Pkce.verifyS256(form["code_verifier"].orEmpty(), code.codeChallenge) -> {
            CodeRefusal("invalid_grant", uiText(R.string.log_oauth_refusal_pkce))
        }

        else -> {
            null
        }
    }
}

private val UNKNOWN_CODE = uiText(R.string.log_oauth_refusal_unknown_code)

/** A recorded code grant: the CIMD connection its tokens carry (null for DCR), and the client's name. */
private class RecordedGrant(
    val connectionId: String?,
    val clientName: String?,
)

/**
 * Records the grant of [code] with refresh jti [jti]: a DCR client's own jti, or for a CIMD client a new connection
 * of its row (created on the first login) with the document read at `/authorize`; either way with the icon the
 * approval showed.
 */
private suspend fun recordGrant(
    deps: OAuthRouteDeps,
    code: AuthorizationCode,
    jti: String,
): RecordedGrant {
    val document = code.metadataDocument
    return if (document == null) {
        deps.clientRepository.recordGrant(code.clientId, jti, code.iconUrl, deps.nowMs())
        RecordedGrant(null, deps.clientRepository.getClient(code.clientId)?.clientName)
    } else {
        val connectionId = UUID.randomUUID().toString()
        deps.clientRepository.addConnection(
            document = document,
            iconUrl = code.iconUrl,
            connectionId = connectionId,
            refreshJti = jti,
            nowMs = deps.nowMs(),
        )
        RecordedGrant(connectionId, document.clientName)
    }
}

private suspend fun ApplicationCall.handleRefreshTokenGrant(
    deps: OAuthRouteDeps,
    form: Parameters,
) {
    val claims = deps.tokenService.verifyRefreshToken(form["refresh_token"].orEmpty())
    val clientIdForm = form["client_id"]
    val newJti = UUID.randomUUID().toString()
    // The compare and the rotation are one step, so a refresh token works once even when two requests race. A stale
    // or rotated token, a CIMD connection that ended, or a token of the other client kind is rejected — and only
    // rejected (do NOT revoke the client).
    val repository = deps.clientRepository
    val rotated =
        claims != null &&
            (clientIdForm.isNullOrEmpty() || clientIdForm == claims.clientId) &&
            repository.rotateRefreshJti(claims.clientId, claims.connectionId, claims.jti, newJti, deps.nowMs())
    if (!rotated) {
        respondOAuthError(HttpStatusCode.BadRequest, "invalid_grant")
        return
    }
    val resource = canonicalResource(effectiveBaseUrl(this, deps.publicUrlOverride))
    val clientName = deps.clientRepository.getClient(claims.clientId)?.clientName
    val name = clientName ?: claims.clientId
    deps.serverLog.log(ServerLogEntry.Type.OAUTH, R.string.log_oauth_token_refreshed, loggable(name))
    respondTokens(
        access = deps.tokenService.issueAccessToken(claims.clientId, resource, claims.connectionId),
        refresh = deps.tokenService.issueRefreshToken(claims.clientId, newJti, resource, claims.connectionId),
    )
}

internal suspend fun ApplicationCall.respondTokens(
    access: String,
    refresh: String,
) {
    response.header(HttpHeaders.CacheControl, "no-store")
    respondText(
        Json.encodeToString(
            buildJsonObject {
                put("access_token", access)
                put("token_type", "Bearer")
                put("expires_in", OAuthPolicy.ACCESS_TOKEN_TTL_SECONDS)
                put("refresh_token", refresh)
                put("scope", "mcp")
            },
        ),
        ContentType.Application.Json,
    )
}

internal suspend fun ApplicationCall.respondStatus(state: String) {
    respondText(
        Json.encodeToString(buildJsonObject { put("state", state) }),
        ContentType.Application.Json,
    )
}

internal suspend fun ApplicationCall.respondOAuthError(
    status: HttpStatusCode,
    error: String,
) {
    respondText(
        Json.encodeToString(buildJsonObject { put("error", error) }),
        ContentType.Application.Json,
        status,
    )
}

internal suspend fun ApplicationCall.respondAuthorizeError(message: String) {
    respondText(
        "<!DOCTYPE html><html><body><h1>Authorization error</h1><p>$message</p></body></html>",
        ContentType.Text.Html,
        HttpStatusCode.BadRequest,
    )
}

/** Redirects an authorization error to the client, with the RFC 9207 `iss` = [issuer]. */
internal suspend fun ApplicationCall.redirectWithError(
    redirectUri: String,
    error: String,
    state: String,
    issuer: String,
) {
    val url =
        URLBuilder(redirectUri)
            .apply {
                parameters.append("error", error)
                if (state.isNotEmpty()) parameters.append("state", state)
                parameters.append("iss", issuer)
            }.buildString()
    respondRedirect(url)
}
