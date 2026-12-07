package com.shamar.safechat

/**
 * Edit these before building.
 * SERVERS: your main server + edge relays in other countries (all HTTPS).
 * The app silently measures them and uses the fastest; users never see this list.
 */
object Config {
    val SERVERS = listOf(
        "https://chat.handloom.online",
    )

    /** "Web application" OAuth client ID from Google Cloud Console (same value as GOOGLE_CLIENT_ID on the server).
     *  Leave empty to hide Google sign-in. */
    const val GOOGLE_WEB_CLIENT_ID = ""

    /** biggest file / video you can send (server limit is 25 MB) */
    const val MAX_FILE = 25L * 1024 * 1024 - 1024

    /** biggest video status */
    const val MAX_STATUS_VIDEO = 16L * 1024 * 1024

    /** Statuses disappear after this long */
    const val STATUS_TTL_MS = 24L * 3600 * 1000
}
