package dev.pohunek.companion.core.domain.newsession

import kotlin.time.Duration

/**
 * What looking a launch key up in `session.list` found. A create in progress is listed only once the daemon records it, so a lookup
 * that answered nothing right after the create is [Absent] only within the window the lookup polled.
 */
sealed interface LaunchLookup {
    /** A listed session carries the key, so the create was recorded as [sessionId], though it may still be starting. */
    data class Found(val sessionId: String) : LaunchLookup

    /** The daemon answered and no listed session carries the key; the create never reached the record. */
    data object Absent : LaunchLookup

    /** The lookup itself failed: the daemon could not be asked at all. [detail] is cleaned for display. */
    data class Failed(val detail: String) : LaunchLookup
}

/** What the form reports about a create whose own answer left the outcome unknown. */
sealed interface CreateResolution {
    /** The create is recorded as [sessionId]. */
    data class Created(val sessionId: String) : CreateResolution

    /** No session carries the launch key; the form can be submitted again. */
    data object NotCreated : CreateResolution

    /** The lookup could not answer; the outcome stays unknown and the form must not resend. [detail] is cleaned for display. */
    data class Unknown(val detail: String) : CreateResolution

    /**
     * Whether the form may be submitted again: only a lookup that found nothing proves the create did not happen. A recorded session
     * and an unknown outcome both keep Create disabled, so that it is never created twice.
     */
    val reopensForm: Boolean get() = this is NotCreated
}

/**
 * The offset from the start of the window at which the next launch key lookup asks, or null when the window is spent and the attempt
 * at [at] was the last. Attempts are one [interval] apart, and the deadline attempt always asks on [timeout], so the whole window is
 * searched. An attempt that ran so long that [elapsed] already passed the next slot jumps straight to the deadline attempt: a slow
 * daemon neither fires overdue attempts back to back nor loses the last one.
 */
fun nextLookup(at: Duration, elapsed: Duration, timeout: Duration, interval: Duration): Duration? {
    if (at >= timeout) return null
    val next = minOf(at + interval, timeout)
    return if (elapsed > next) timeout else next
}

/** The report of the launch key lookup for an outcome that the `session.new` answer left unknown. */
fun resolveCreate(lookup: LaunchLookup): CreateResolution = when (lookup) {
    is LaunchLookup.Found -> CreateResolution.Created(lookup.sessionId)
    LaunchLookup.Absent -> CreateResolution.NotCreated
    is LaunchLookup.Failed -> CreateResolution.Unknown(lookup.detail)
}
