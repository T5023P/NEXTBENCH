package com.nextbench.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudentLocationTest {
    @Test
    fun skippedLocationIsNeitherASchoolNorASearchFilter() {
        listOf(null, " ", "Not specified", " NOT SPECIFIED ").forEach { value ->
            assertNull(value.schoolOrNull())
            assertNull(value.cityOrNull())
        }
    }

    @Test
    fun suppliedLocationsStillWork() {
        assertEquals("South Campus", " South Campus ".schoolOrNull())
        assertEquals("Lucknow", " Lucknow ".cityOrNull())
    }
}
