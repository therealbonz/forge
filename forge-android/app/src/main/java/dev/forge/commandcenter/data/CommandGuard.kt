package dev.forge.commandcenter.data

/**
 * Classifies shell commands that can mutate shared history, drop databases,
 * restart production services, or remove files recursively.
 */
object CommandGuard {
    private val destructivePatterns = listOf(
        Regex("\brm\s+(-[a-zA-Z]*r[a-zA-Z]*f|-[a-zA-Z]*f[a-zA-Z]*r|--recursive)\b", RegexOption.IGNORE_CASE),
        Regex("\bgit\s+push\b.*(--force|-f\b|--force-with-lease)", RegexOption.IGNORE_CASE),
        Regex("\bdrop\s+(table|database|schema)\b", RegexOption.IGNORE_CASE),
        Regex("\bsystemctl\s+(restart|stop|disable)\b", RegexOption.IGNORE_CASE),
        Regex("\bterraform\s+destroy\b", RegexOption.IGNORE_CASE),
        Regex("\bchmod\s+-R\s+777\b", RegexOption.IGNORE_CASE)
    )

    fun requiresApproval(command: String): Boolean {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return false
        return destructivePatterns.any { it.containsMatchIn(trimmed) }
    }
}

// Additional improvements can be made here, such as adding more patterns or optimizing the regex patterns.