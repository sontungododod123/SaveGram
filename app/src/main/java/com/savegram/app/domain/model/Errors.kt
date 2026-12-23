package com.savegram.app.domain.model

enum class ErrorKind {
    BAD_LINK, DELETED, PRIVATE, LOGIN_REQUIRED, LOGGED_OUT, ACCOUNT_OFF, RATE_LIMITED, CHECKPOINT, VERIFY, NETWORK, NO_SPACE, STORAGE, NO_AUDIO, PARSE, UNKNOWN,
}

/** Another account, or the same one once more, may be let in. */
val LOGIN_HELPS = setOf(ErrorKind.LOGIN_REQUIRED, ErrorKind.LOGGED_OUT, ErrorKind.CHECKPOINT, ErrorKind.VERIFY, ErrorKind.PRIVATE)

/** Asking again would give the same answer. */
val HOPELESS = setOf(ErrorKind.BAD_LINK, ErrorKind.DELETED, ErrorKind.PRIVATE, ErrorKind.NO_AUDIO)

/** [retryAt] is when a pause ends, in epoch milliseconds, or 0. */
class AppException(val kind: ErrorKind, detail: String? = null, cause: Throwable? = null, val retryAt: Long = 0) :
    Exception(detail ?: kind.name, cause)
