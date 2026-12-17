package com.zonekocu.phone

import org.junit.Assert.assertEquals
import org.junit.Test

class RunTest {
    @Test
    fun parsesWatchPayload() {
        val r = Run.parse(
            """{"title":"Zone Koçu · Serbest","start":1000,"end":61000,"meters":250.5,"hr":[[2000,120],[7000,131]],"zoneMs":[0,0,45000,15000,0,0]}""",
        )
        assertEquals("Zone Koçu · Serbest", r.title)
        assertEquals(60_000, r.end.toEpochMilli() - r.start.toEpochMilli())
        assertEquals(2, r.hr.size)
        assertEquals(131L, r.hr[1].second)
        assertEquals("zones:0,0,45,15,0,0", r.notes())
    }
}
