// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.api

/** What went wrong with a request, for the app to put into words. */
sealed class MemilloException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** The sign-in is missing, or was ended; or when signing in, the password or code is wrong. */
    class NotAllowed : MemilloException("not allowed")

    /** The server refused; [message] is its reason, in English. */
    class Refused(val status: Int, message: String) : MemilloException(message)

    /** No answer: offline, a wrong address, or too slow. */
    class Unreachable(cause: Throwable) : MemilloException(cause.message ?: "unreachable", cause)

    /** An answer that isn't Memillo's. */
    class Unreadable(cause: Throwable?) : MemilloException("unreadable answer", cause)
}
