package com.danielealbano.androidremotecontrolmcp.mcp.oauth

import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.data.repository.log
import com.danielealbano.androidremotecontrolmcp.utils.uiText

/**
 * Who is asking at `/authorize`: the name and logo to show, the host whose favicon stands in for a missing logo (the
 * document host for a CIMD client, whose redirect may be loopback; null for DCR, which uses its redirect host), and
 * the CIMD document (null for a DCR client).
 */
internal class AuthorizeRequester(
    val displayName: String,
    val logoUri: String?,
    val metadataDocument: ClientMetadataDocument?,
    val iconHost: String? = null,
) {
    /**
     * For a CIMD client whose document is on another domain than [redirectUri] (domain level), the document host; null
     * otherwise, and for a loopback redirect, which has its own warning instead.
     */
    fun otherDomainHost(redirectUri: String): String? {
        val documentHost = metadataDocument?.clientId?.let { host(it) }
        val redirectHost = host(redirectUri).orEmpty()
        return documentHost?.takeIf {
            !OAuthPolicy.isLoopbackRedirectUri(redirectUri) && !OAuthConnectors.sameAppDomain(it, redirectHost)
        }
    }
}

/** A DCR client: registered, with [redirectUri] among its registered URIs and still inside the allowlist. */
internal suspend fun registeredRequester(
    deps: OAuthRouteDeps,
    clientId: String,
    redirectUri: String,
): AuthorizeRequester? =
    deps.clientRepository
        .getClient(clientId)
        ?.takeIf { redirectUri in it.redirectUris && OAuthPolicy.isAllowedRedirectUri(redirectUri) }
        ?.let { client ->
            AuthorizeRequester(
                displayName = client.clientName ?: host(redirectUri) ?: clientId,
                logoUri = OAuthPolicy.displayLogoUri(clientId, client.logoUri),
                metadataDocument = null,
            )
        }

/**
 * A CIMD client: its document is downloaded from an app's domain on every login, and [redirectUri] must be listed in it
 * and allowed for that domain. Each refusal is logged with what the client sent, so a new app can be added once its
 * real document is known.
 */
internal suspend fun metadataDocumentRequester(
    deps: OAuthRouteDeps,
    clientId: String,
    redirectUri: String,
): AuthorizeRequester? =
    when (val result = checkMetadataDocument(deps, clientId, redirectUri)) {
        is ClientMetadataResult.Invalid -> {
            deps.serverLog.log(
                ServerLogEntry.Type.OAUTH,
                R.string.log_oauth_metadata_refused,
                loggable(clientId),
                result.reason,
            )
            null
        }

        is ClientMetadataResult.Valid -> {
            val document = result.document
            AuthorizeRequester(
                displayName = document.clientName,
                logoUri = OAuthPolicy.displayLogoUri(clientId, document.logoUri),
                metadataDocument = document,
                iconHost = host(clientId),
            )
        }
    }

/** The document at [clientId] when it may be used with [redirectUri], else why not. */
private suspend fun checkMetadataDocument(
    deps: OAuthRouteDeps,
    clientId: String,
    redirectUri: String,
): ClientMetadataResult {
    val documentHost = OAuthPolicy.metadataDocumentHost(clientId)
    val result =
        if (documentHost == null) {
            ClientMetadataResult.Invalid(uiText(R.string.log_metadata_unsupported_domain))
        } else {
            ClientMetadataDocuments.load(deps.httpFetcher, clientId)
        }
    val document = (result as? ClientMetadataResult.Valid)?.document
    return when {
        documentHost == null || document == null -> {
            result
        }

        !OAuthPolicy.isListedRedirectUri(redirectUri, document.redirectUris) -> {
            ClientMetadataResult.Invalid(uiText(R.string.log_metadata_redirect_uri_not_listed, loggable(redirectUri)))
        }

        !OAuthPolicy.isAllowedMetadataDocumentRedirect(documentHost, redirectUri) -> {
            ClientMetadataResult.Invalid(
                uiText(R.string.log_metadata_redirect_uri_not_allowed, loggable(redirectUri), documentHost),
            )
        }

        else -> {
            result
        }
    }
}
