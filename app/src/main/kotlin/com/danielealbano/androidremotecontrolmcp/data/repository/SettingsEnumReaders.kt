package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.preferences.core.Preferences
import com.danielealbano.androidremotecontrolmcp.data.model.BindingAddress
import com.danielealbano.androidremotecontrolmcp.data.model.CertificateSource
import com.danielealbano.androidremotecontrolmcp.data.model.CloudflareTunnelMode
import com.danielealbano.androidremotecontrolmcp.data.model.TunnelProviderType

internal fun readBindingAddress(prefs: Preferences): BindingAddress {
    val name = prefs[BINDING_ADDRESS_KEY] ?: BindingAddress.LOCALHOST.name
    return BindingAddress.entries.firstOrNull { it.name == name } ?: BindingAddress.LOCALHOST
}

internal fun readCertificateSource(prefs: Preferences): CertificateSource {
    val name = prefs[CERTIFICATE_SOURCE_KEY] ?: CertificateSource.AUTO_GENERATED.name
    return CertificateSource.entries.firstOrNull { it.name == name } ?: CertificateSource.AUTO_GENERATED
}

internal fun readTunnelProvider(prefs: Preferences): TunnelProviderType {
    val name = prefs[TUNNEL_PROVIDER_KEY] ?: TunnelProviderType.ARC_TUNNEL.name
    return TunnelProviderType.entries.firstOrNull { it.name == name } ?: TunnelProviderType.ARC_TUNNEL
}

internal fun readCloudflareTunnelMode(prefs: Preferences): CloudflareTunnelMode {
    val name = prefs[CLOUDFLARE_TUNNEL_MODE_KEY] ?: CloudflareTunnelMode.FREE.name
    return CloudflareTunnelMode.entries.firstOrNull { it.name == name } ?: CloudflareTunnelMode.FREE
}
