package com.savegram.app.domain.model

enum class ErrorKind {
    BAD_LINK, DELETED, PRIVATE, LOGIN_REQUIRED, ACCOUNT_OFF, RATE_LIMITED, CHECKPOINT, VERIFY, NETWORK, NO_SPACE, NO_AUDIO, PARSE, UNKNOWN,
}

/** [retryAt] is when a pause ends, in epoch milliseconds, or 0. */
class AppException(val kind: ErrorKind, detail: String? = null, cause: Throwable? = null, val retryAt: Long = 0) :
    Exception(detail ?: kind.name, cause)
