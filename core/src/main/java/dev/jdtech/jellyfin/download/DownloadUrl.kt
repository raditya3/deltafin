package dev.jdtech.jellyfin.download

/**
 * Removes the address of the server, because the user can select another address for the same
 * server before the download is finished. Urls on other hosts are not changed.
 */
internal fun relativeUrl(url: String, baseUrl: String): String {
    val path = url.removePrefix(baseUrl)
    // Prevents that http://host:80 matches http://host:8096
    return if (baseUrl.isNotEmpty() && path.startsWith("/")) path else url
}

internal fun absoluteUrl(url: String, baseUrl: String): String {
    return if (url.startsWith("/")) baseUrl + url else url
}
