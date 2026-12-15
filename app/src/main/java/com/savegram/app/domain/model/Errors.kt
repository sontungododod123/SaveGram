package com.savegram.app.domain.model

enum class ErrorKind {
    BAD_LINK, DELETED, PRIVATE, LOGIN_REQUIRED, RATE_LIMITED, CHECKPOINT, VERIFY, NETWORK, NO_SPACE, NO_AUDIO, PARSE, UNKNOWN,
}

class AppException(val kind: ErrorKind, detail: String? = null, cause: Throwable? = null) :
    Exception(detail ?: kind.name, cause)
