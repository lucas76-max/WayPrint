package dev.wayprint.client

import dev.wayprint.client.net.UpdateChecker
import dev.wayprint.client.print.PrinterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    @Test
    fun versionComparison() {
        assertTrue(UpdateChecker.isNewer("1.2", "1.1"))
        assertTrue(UpdateChecker.isNewer("1.10", "1.9"))
        assertTrue(UpdateChecker.isNewer("2.0.0", "1.9.9"))
        assertFalse(UpdateChecker.isNewer("1.1", "1.1"))
        assertFalse(UpdateChecker.isNewer("1.0", "1.1"))
    }

    @Test
    fun statusValues() {
        val status = PrinterStatus.parse("SV=1.19,VOLT=4.1,DPI=576,SN:CTP800BD24170355")
        assertEquals(576, status.dpi)
        assertEquals(4.1, status.voltage!!, 0.001)
        assertEquals("CTP800BD24170355", status.serial)
        assertEquals(90, status.batteryPercent)
    }

    @Test
    fun errorNames() {
        val status = PrinterStatus.parse("err:10")
        assertTrue(status.errors.contains("No paper"))
        assertFalse(status.paperOk ?: true)
    }

    @Test
    fun unknownStatus() {
        val status = PrinterStatus.parse("")
        assertEquals(null, status.dpi)
        assertTrue(status.errors.isEmpty())
    }
}
