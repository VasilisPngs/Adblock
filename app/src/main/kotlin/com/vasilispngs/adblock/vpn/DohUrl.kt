package com.vasilispngs.adblock.vpn

import java.net.URI
import java.util.Base64

internal fun dohUrl(text: String): String? {
    val url = text.trim()
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    val validPort = uri.port == -1 || uri.port in 1..65535
    if (!uri.scheme.equals("https", ignoreCase = true) || !validDohHost(host) || !validPort || uri.rawUserInfo != null || uri.rawFragment != null) {
        return null
    }
    return "https" + url.substring(HTTPS_SCHEME_LENGTH)
}

private fun validDohHost(host: String): Boolean {
    if (host.startsWith('[') && host.endsWith(']')) return host.length > 2
    val labels = host.trimEnd('.').split('.').map(String::toByteArray)
    return labels.all { it.size in 1..MAX_DNS_LABEL } && labels.sumOf { it.size + 1 } + 1 <= MAX_DNS_NAME
}

private fun isIpv4Literal(host: String): Boolean =
    host.isNotEmpty() && host.all { it in '0'..'9' || it == '.' }

internal fun dohRequest(url: String, message: ByteArray): String {
    val wire = if (message.size >= 2 && (message[0] != 0.toByte() || message[1] != 0.toByte())) {
        message.copyOf().apply {
            this[0] = 0
            this[1] = 0
        }
    } else {
        message
    }
    return url + (if ('?' in url) '&' else '?') + "dns=" + Base64.getUrlEncoder().withoutPadding().encodeToString(wire)
}

internal fun dohProbeQuery(server: String): ByteArray {
    val host = URI(server).host.orEmpty()
    return addressQuery(if (host.isEmpty() || host.startsWith('[') || isIpv4Literal(host)) PROBE_HOST else host)
}

private const val HTTPS_SCHEME_LENGTH = 5
private const val PROBE_HOST = "example.com"
