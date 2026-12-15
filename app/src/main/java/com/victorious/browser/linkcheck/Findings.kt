package com.victorious.browser.linkcheck

/**
 * One thing the checker noticed, and the simple verdict built from all of them.
 * Pure Kotlin, unit-tested.
 */
enum class Severity(val weight: Int) {
    /** Worth knowing, does not change the verdict. */
    INFO(0),
    LOW(10),
    MEDIUM(25),
    HIGH(45),
    /** On its own enough to call the link dangerous. */
    CRITICAL(100),
}

enum class FindingGroup(val label: String) {
    STRUCTURE("Link shape (offline)"),
    REDIRECTS("Redirects"),
    CERTIFICATE("Certificate"),
    DOMAIN("Domain"),
    REPUTATION("Reputation"),
    HEADERS("Headers"),
}

data class Finding(
    val code: String,
    val severity: Severity,
    val title: String,
    val detail: String = "",
    val group: FindingGroup = FindingGroup.STRUCTURE,
)

enum class VerdictLevel(val label: String) {
    SAFE("Looks safe"),
    CAUTION("Caution"),
    DANGEROUS("Dangerous"),
}

data class Verdict(
    val level: VerdictLevel,
    val score: Int,
    /** Findings that drove the verdict, worst first. INFO items are left out. */
    val reasons: List<Finding>,
    /** True when only the offline checks have run so far. */
    val offlineOnly: Boolean,
)

object VerdictScorer {
    const val DANGEROUS_SCORE = 70
    const val CAUTION_SCORE = 25

    /**
     * Adds up the findings. Any CRITICAL finding, or a total of [DANGEROUS_SCORE],
     * makes the link Dangerous; a HIGH or MEDIUM finding, or [CAUTION_SCORE] total,
     * makes it Caution. Each finding code counts once (the worst instance).
     */
    fun score(findings: List<Finding>, offlineOnly: Boolean): Verdict {
        val worstPerCode = findings
            .filter { it.severity != Severity.INFO }
            .groupBy { it.code }
            .map { (_, list) -> list.maxBy { it.severity.weight } }
            .sortedByDescending { it.severity.weight }
        val total = worstPerCode.sumOf { it.severity.weight }.coerceAtMost(100)
        val level = when {
            worstPerCode.any { it.severity == Severity.CRITICAL } || total >= DANGEROUS_SCORE -> VerdictLevel.DANGEROUS
            worstPerCode.any { it.severity == Severity.HIGH || it.severity == Severity.MEDIUM } || total >= CAUTION_SCORE -> VerdictLevel.CAUTION
            else -> VerdictLevel.SAFE
        }
        return Verdict(level, total, worstPerCode, offlineOnly)
    }
}
