package com.victorious.browser.victorlinux

/** The widget's three lines. Pure, so wording and ages are unit-tested. */
object PcWidgetCopy {
    data class Lines(val title: String, val state: String, val toneArgb: Int, val whenLine: String)

    private const val OK = 0xFF28E07B.toInt()
    private const val WARN = 0xFFFFB020.toInt()
    private const val DANGER = 0xFFFF4D6A.toInt()
    private const val MUTED = 0xFF9AA3B5.toInt()

    fun lines(paired: Boolean, label: String?, headline: String?, tone: PcStatus.Tone?, atMs: Long?, nowMs: Long): Lines =
        when {
            !paired -> Lines("VictorLinux PC", "No PC added", MUTED, "Tap to add your PC")
            headline == null || tone == null || atMs == null -> Lines(label?.ifBlank { null } ?: "VictorLinux PC", "Not checked yet", MUTED, "Tap to check your PC")
            else ->
                Lines(
                    label?.ifBlank { null } ?: "VictorLinux PC",
                    headline,
                    when (tone) {
                        PcStatus.Tone.OK -> OK
                        PcStatus.Tone.WARN -> WARN
                        PcStatus.Tone.DANGER -> DANGER
                    },
                    "Checked ${age(nowMs - atMs)} · tap to check again",
                )
        }

    fun age(ms: Long): String {
        val min = (ms.coerceAtLeast(0) / 60_000)
        return when {
            min < 1 -> "just now"
            min < 60 -> "$min min ago"
            min < 48 * 60 -> "${min / 60} h ago"
            else -> "${min / (24 * 60)} days ago"
        }
    }
}
