package app.ranobesdl.core.network

import java.io.IOException

/** The site showed its security check; the caller should let the person solve it in a WebView. */
class ChallengeException(val url: String) : Exception("Security check at $url")

/** HTTP 429 / 503 without a check: a WebView can't fix this, waiting can. */
class RateLimitException(val url: String) : Exception("Rate limited at $url")

/** The person closed the security check window without finishing it. */
class CaptchaCancelled : IOException("Security check cancelled")

/** Device has no active network connection or host is unreachable. */
class NoInternetException(cause: Throwable? = null) : IOException("No internet connection", cause)

/** Device storage is full while writing cache or EPUB. */
class StorageFullException(cause: Throwable? = null) : IOException("Not enough storage space", cause)
