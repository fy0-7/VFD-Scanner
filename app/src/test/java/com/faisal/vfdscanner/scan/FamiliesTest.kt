package com.faisal.vfdscanner.scan

import com.faisal.vfdscanner.data.UpdateCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamiliesTest {
    private val g1 = "DLIFT-N1000G1 (NICE-L-H)"

    @Test fun families() {
        assertEquals(g1, Families.sheetFor("DLIFT-N1000G1-055-4"))
        assertEquals(g1, Families.sheetFor("DLIFT-N1000G1-075"))
        assertEquals(g1, Families.sheetFor("NICE-L-H-4015"))
        assertEquals(g1, Families.sheetFor("NICE-L-H4015"))
        assertEquals(g1, Families.sheetFor("DLIFT-N1OOOG1-110-4"))   // OCR read 0 as O
        assertEquals("DLIFT-N1000G2", Families.sheetFor("DLIFT-N1000G2-055-4"))
        assertEquals("ME320-V320", Families.sheetFor("ME320-4T0055"))
        assertEquals("ME320-V320", Families.sheetFor("V320-4011"))
        assertEquals("ME500-V500", Families.sheetFor("ME500L-4015"))
        assertEquals("ME500-V500", Families.sheetFor("V500-4022"))
        assertNull(Families.sheetFor("NICE-L-C-4015"))
        assertNull(Families.sheetFor("MCTC-BL-A"))
        assertEquals("MCTC-BL-A", Families.sheetOrModel("MCTC-BL-A"))
    }

    @Test fun updateCode() {
        val c = UpdateCode("01.23", "4.5", "12.00")
        assertTrue(c.isComplete)
        assertEquals("V01.23-F4.5-L12.00", c.joined())
        assertEquals(c, UpdateCode.parse("V01.23-F4.5-L12.00"))
        assertEquals(c, UpdateCode.parse("v01.23 - f4.5 - l12.00"))
        assertTrue(UpdateCode().isValid)
        assertEquals("", UpdateCode().joined())
        assertFalse(UpdateCode("1.2", "", "3").isValid)
        assertFalse(UpdateCode("1..2", "1", "1").isValid)
    }
}
