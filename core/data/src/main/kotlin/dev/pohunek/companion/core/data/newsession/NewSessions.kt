package dev.pohunek.companion.core.data.newsession

import dev.pohunek.companion.core.data.commands.display
import dev.pohunek.companion.core.data.live.ListPaging
import dev.pohunek.companion.core.data.log.logCode
import dev.pohunek.companion.core.domain.log.AppLog
import dev.pohunek.companion.core.domain.log.LogField
import dev.pohunek.companion.core.domain.log.error
import dev.pohunek.companion.core.domain.log.info
import dev.pohunek.companion.core.domain.log.warn
import dev.pohunek.companion.core.domain.newsession.CreateOutcome
import dev.pohunek.companion.core.domain.newsession.LAUNCH_METADATA_KEY
import dev.pohunek.companion.core.domain.newsession.LaunchLookup
import dev.pohunek.companion.core.domain.newsession.NewSessionChoices
import dev.pohunek.companion.core.domain.newsession.ProjectChoice
import dev.pohunek.companion.core.domain.newsession.PromptDelivery
import dev.pohunek.companion.core.domain.newsession.Recipe
import dev.pohunek.companion.core.domain.newsession.TemplateError
import dev.pohunek.companion.core.domain.newsession.TemplateStep
import dev.pohunek.companion.core.domain.newsession.agentChoices
import dev.pohunek.companion.core.domain.newsession.classifyCreateFailure
import dev.pohunek.companion.core.domain.newsession.createdOutcome
import dev.pohunek.companion.core.domain.newsession.nextLookup
import dev.pohunek.companion.core.domain.newsession.projectChoices
import dev.pohunek.companion.core.domain.newsession.recipeFromAction
import dev.pohunek.companion.core.domain.newsession.templateNames
import dev.pohunek.companion.protocol.ClientConfig
import dev.pohunek.companion.protocol.HostRoute
import dev.pohunek.companion.protocol.LineFramer
import dev.pohunek.companion.protocol.PohunekConnection
import dev.pohunek.companion.protocol.ProjectInfo
import dev.pohunek.companion.protocol.ProtocolClientException
import dev.pohunek.companion.protocol.Requests
import dev.pohunek.companion.protocol.SessionFilter
import dev.pohunek.companion.protocol.SessionInfo
import dev.pohunek.companion.protocol.SessionNewParams
import dev.pohunek.companion.protocol.WalkBounds
import dev.pohunek.companion.protocol.listAllPages
import dev.pohunek.companion.protocol.projectListWalk
import dev.pohunek.companion.protocol.sessionListWalk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration
import kotlin.time.TimeSource

/** What reading the choices of one host has produced so far. */
sealed interface ChoicesUpdate {
    /** `project.list` answered; the agents are still being read. */
    data class Projects(val projects: List<ProjectChoice>) : ChoicesUpdate

    data class Loaded(val choices: NewSessionChoices) : ChoicesUpdate

    /** [detail] is the daemon's text or the transport failure, cleaned for display. */
    data class Failed(val detail: String) : ChoicesUpdate
}

/** How the launch key lookup of an unknown create searches: [timeout] bounds the whole search, [interval] is the wait between two tries. */
class LaunchLookupPolicy(val timeout: Duration, val interval: Duration) {
    init {
        require(timeout.isPositive()) { "timeout must be positive" }
        require(interval.isPositive()) { "interval must be positive" }
    }
}

/**
 * Reads what a host offers for a new session and starts one. Every call has a connection of its own, so neither waits on the live
 * loop of the host. A session is created by exactly one `session.new` that is never repeated.
 */
class NewSessions(
    private val client: () -> ClientConfig,
    private val createClient: () -> ClientConfig,
    private val listPaging: () -> ListPaging,
    private val lookupPolicy: () -> LaunchLookupPolicy,
    private val ioDispatcher: CoroutineDispatcher,
    private val log: AppLog,
) {
    /** The projects as soon as `project.list` answers, then the projects with the agents, or the failure; the flow ends after either. */
    fun choices(route: HostRoute): Flow<ChoicesUpdate> = flow {
        val fields = listOf(log.hostKeyField(route))
        try {
            PohunekConnection.open(route, client(), ioDispatcher).use { connection ->
                val projects = projectChoices(listProjects(connection))
                emit(ChoicesUpdate.Projects(projects))
                val capabilities = connection.inspectHost()
                val agents = agentChoices(capabilities.runtimes, capabilities.sessionNewAgentOptionsSupported)
                emit(ChoicesUpdate.Loaded(NewSessionChoices(projects, agents, capabilities.gitAvailable, capabilities.worktreeSupported)))
                val counts = listOf(LogField.number("projects", projects.size.toLong()), LogField.number("agents", agents.size.toLong()))
                log.info("new_session.choices_loaded", fields + counts)
            }
        } catch (e: ProtocolClientException) {
            log.warn("new_session.choices_failed", fields + LogField.errorCode(e.logCode()))
            emit(ChoicesUpdate.Failed(e.display()))
        }
    }

    /** The names of [project]'s static templates on [route], or why they could not be read. */
    suspend fun templates(route: HostRoute, project: String): TemplateStep<List<String>> {
        val fields = listOf(log.hostKeyField(route), LogField.method("project.actions"))
        return try {
            val names = PohunekConnection.open(route, client(), ioDispatcher).use { templateNames(it.listProjectActions(project)) }
            log.info("new_session.templates_loaded", fields + LogField.number("templates", names.size.toLong()))
            TemplateStep.Applied(names)
        } catch (e: ProtocolClientException) {
            log.warn("new_session.templates_failed", fields + LogField.errorCode(e.logCode()))
            TemplateStep.Failed(TemplateError.Daemon(e.display()))
        }
    }

    /** The recipe of the template [name] of [project] on [route]; a prompt with variables is a [TemplateError.Variables]. */
    suspend fun recipe(route: HostRoute, project: String, name: String): TemplateStep<Recipe> {
        val fields = listOf(log.hostKeyField(route), LogField.method("project.action"))
        return try {
            val result = PohunekConnection.open(route, client(), ioDispatcher).use { it.projectAction(project, name) }
            recipeFromAction(name, result).also { step ->
                if (step is TemplateStep.Failed) log.warn("new_session.template_refused", fields) else log.info("new_session.template_loaded", fields)
            }
        } catch (e: ProtocolClientException) {
            log.warn("new_session.template_failed", fields + LogField.errorCode(e.logCode()))
            TemplateStep.Failed(TemplateError.Daemon(e.display()))
        }
    }

    /**
     * Sends one `session.new` to [route] and classifies how it ended. A request too large for a control line is refused before a
     * connection opens; once the request left, no failure is retried, because a retry could create a second session.
     */
    suspend fun create(route: HostRoute, params: SessionNewParams): CreateOutcome {
        val fields = listOf(log.hostKeyField(route), LogField.method("session.new"))
        if (!fitsOneLine(params)) {
            log.warn("new_session.create_refused", fields + LogField.errorCode("request_too_large"))
            return CreateOutcome.NotSent(REQUEST_TOO_LARGE)
        }
        log.info("new_session.create", fields)
        return try {
            val result = PohunekConnection.open(route, createClient(), ioDispatcher).use { it.newSession(params) }
            createdOutcome(result, sentPrompt = params.input != null).also { outcome ->
                val created = fields + LogField.sessionId(result.session.id)
                when (outcome.prompt) {
                    PromptDelivery.Delivered -> log.info("new_session.created", created)
                    PromptDelivery.Held -> log.info("new_session.prompt_pending", created)
                    PromptDelivery.Unconfirmed -> log.warn("new_session.prompt_unconfirmed", created)
                }
            }
        } catch (e: ProtocolClientException) {
            log.error("new_session.create_failed", fields + LogField.errorCode(e.logCode()))
            classifyCreateFailure(e)
        }
    }

    /**
     * Looks [launchKey] up in [route]'s session list, filtered by `metadata_eq` and walking its pages, until a session carries the
     * key or the configured window ends. A create in progress is listed only once the daemon records it, so this polls: attempts are
     * scheduled from the start time one interval apart, the last one on the deadline, and a slow answer neither fires overdue attempts
     * back to back nor skips that last attempt. A lookup whose last attempt failed leaves the outcome unknown, never "not created".
     */
    suspend fun lookupLaunch(route: HostRoute, launchKey: String): LaunchLookup {
        val policy = lookupPolicy()
        val fields = listOf(log.hostKeyField(route), LogField.method("session.list"))
        val started = TimeSource.Monotonic.markNow()
        var lastAnswered = false
        var lastFailure: ProtocolClientException? = null
        var at = Duration.ZERO
        while (true) {
            val wait = at - started.elapsedNow()
            if (wait.isPositive()) delay(wait)
            val found = try {
                lastAnswered = true
                findLaunch(route, launchKey)
            } catch (e: ProtocolClientException) {
                lastAnswered = false
                lastFailure = e
                null
            }
            if (found != null) {
                log.info("new_session.launch_found", fields + LogField.sessionId(found.id))
                return LaunchLookup.Found(found.id)
            }
            at = nextLookup(at, started.elapsedNow(), policy.timeout, policy.interval) ?: break
        }
        return if (lastAnswered) {
            log.info("new_session.launch_absent", fields)
            LaunchLookup.Absent
        } else {
            val failure = checkNotNull(lastFailure) { "a lookup without an answer failed" }
            log.warn("new_session.launch_lookup_failed", fields + LogField.errorCode(failure.logCode()))
            LaunchLookup.Failed(failure.display())
        }
    }

    /** One filtered `session.list` walk; the daemon filters before paging, and the match is confirmed on the record. */
    private suspend fun findLaunch(route: HostRoute, launchKey: String): SessionInfo? {
        val paging = listPaging()
        return PohunekConnection.open(route, client(), ioDispatcher).use { connection ->
            val sessions = listAllPages(sessionListWalk(paging.pageSize), WalkBounds(paging.maxItems, paging.maxBytes)) { limit, cursor ->
                connection.listSessions(listOf(SessionFilter.metadataEq(LAUNCH_METADATA_KEY, launchKey)), limit, cursor)
            }
            sessions.firstOrNull { it.metadata?.get(LAUNCH_METADATA_KEY) == launchKey }
        }
    }

    private suspend fun listProjects(connection: PohunekConnection): List<ProjectInfo> {
        val paging = listPaging()
        return listAllPages(projectListWalk(paging.pageSize), WalkBounds(paging.maxItems, paging.maxBytes)) { limit, cursor ->
            connection.listProjects(limit = limit, cursor = cursor)
        }
    }

    private fun fitsOneLine(params: SessionNewParams): Boolean = try {
        LineFramer.encode(Requests.sessionNew(SIZE_PROBE_ID, params).toLine())
        true
    } catch (_: ProtocolClientException.Framing) {
        false
    }

    private companion object {
        const val SIZE_PROBE_ID = "android-size-probe"
        const val REQUEST_TOO_LARGE = "The prompt is too long to send."
    }
}
