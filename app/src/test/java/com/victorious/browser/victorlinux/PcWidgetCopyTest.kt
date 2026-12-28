package com.victorious.browser.victorlinux

import org.junit.Assert.assertEquals
import org.junit.Test

class PcWidgetCopyTest {
    @Test
    fun saysWhatToDoBeforeAnyCheck() {
        assertEquals("No PC added", PcWidgetCopy.lines(false, null, null, null, null, 0).state)
        val l = PcWidgetCopy.lines(true, "Desk", null, null, null, 0)
        assertEquals("Desk", l.title)
        assertEquals("Not checked yet", l.state)
    }

    @Test
    fun showsTheLastCheckAndItsAge() {
        val l = PcWidgetCopy.lines(true, "", "Bad key", PcStatus.Tone.DANGER, 0, 3 * 60_000)
        assertEquals("VictorLinux PC", l.title)
        assertEquals("Bad key", l.state)
        assertEquals(0xFFFF4D6A.toInt(), l.toneArgb)
        assertEquals("Checked 3 min ago · tap to check again", l.whenLine)
    }

    @Test
    fun agesReadPlainly() {
        assertEquals("just now", PcWidgetCopy.age(10_000))
        assertEquals("2 h ago", PcWidgetCopy.age(2 * 3_600_000L + 5))
        assertEquals("3 days ago", PcWidgetCopy.age(3 * 86_400_000L))
        assertEquals("just now", PcWidgetCopy.age(-5))
    }
}
