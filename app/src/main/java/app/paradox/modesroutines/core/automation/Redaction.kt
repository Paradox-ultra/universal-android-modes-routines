package app.paradox.modesroutines.core.automation

import app.paradox.modesroutines.core.common.*

/** Masks secret values in anything persisted or shown as diagnostics. */
object Redactor {
    const val MASK = "••••"
    const val MAX_MESSAGE = 500

    private fun redact(text: String, secrets: Collection<String>): String {
        var out = text
        // Longest first so a secret containing another secret is fully masked.
        secrets.filter { it.length >= 4 }.sortedByDescending { it.length }.forEach { out = out.replace(it, MASK) }
        return if (out.length > MAX_MESSAGE) out.take(MAX_MESSAGE) + "…" else out
    }

    fun redact(r: ExecutionReport, secrets: Collection<String>): ExecutionReport = r.copy(
        trigger = redact(r.trigger, secrets),
        error = r.error?.let { redact(it, secrets) },
        conditionTrace = r.conditionTrace.map { redact(it, secrets) },
        steps = r.steps.map { s -> s.copy(action = redact(s.action, secrets), message = redact(s.message, secrets),
            suggestedFix = s.suggestedFix?.let { redact(it, secrets) }) },
    )

    /** True if [value] is a reference created by [sealSecrets] rather than a literal. */
    fun isSealed(value: String) = value.startsWith("{{secret:act-")

    /**
     * Replaces literal secret values in actions with a reference returned by [seal], so routine
     * definitions and persisted runs in the database never contain the plain value.
     */
    fun sealSecrets(actions: List<Action>, seal: (String) -> String): List<Action> = actions.map { a ->
        when (a) {
            is SetVariableAction -> if (a.secret && a.value.isNotBlank() && !isSealed(a.value)) a.copy(value = seal(a.value)) else a
            is BranchAction -> a.copy(thenActions = sealSecrets(a.thenActions, seal), elseActions = sealSecrets(a.elseActions, seal))
            is RepeatAction -> a.copy(actions = sealSecrets(a.actions, seal))
            else -> a
        }
    }

    /** Removes secret variable values from actions before export/backup. */
    fun stripSecrets(actions: List<Action>): List<Action> = actions.map { a ->
        when (a) {
            is SetVariableAction -> if (a.secret) a.copy(value = "") else a
            is BranchAction -> a.copy(thenActions = stripSecrets(a.thenActions), elseActions = stripSecrets(a.elseActions))
            is RepeatAction -> a.copy(actions = stripSecrets(a.actions))
            else -> a
        }
    }
}
