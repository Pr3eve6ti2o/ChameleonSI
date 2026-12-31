package com.chameleonsi.wallet.swap

import com.chameleonsi.wallet.net.HttpStatusException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.AssumptionViolatedException
import org.junit.Test
import java.io.IOException

/** REMAINS055 offline proof: external outage skips, real
 *  failures still fail, success passes through. */
class LiveExternalGuardTest {

    @Test fun successPassesThrough() = runBlocking {
        assertEquals(7, LiveExternalGuard.orSkip("STON.fi") { 7 })
    }

    @Test fun http503SkipsNotPasses() = runBlocking {
        var skipped = false
        try {
            LiveExternalGuard.orSkip("STON.fi") {
                throw HttpStatusException(503, null, "api.ston.fi")
            }
        } catch (e: AssumptionViolatedException) {
            skipped = true
            assertTrue(e.message!!.contains("503"))
        }
        assertTrue(skipped)
    }

    @Test fun ioSkips() = runBlocking {
        var skipped = false
        try {
            LiveExternalGuard.orSkip("STON.fi") { throw IOException("down") }
        } catch (e: AssumptionViolatedException) {
            skipped = true
        }
        assertTrue(skipped)
    }

    @Test fun http400StillFails() = runBlocking {
        var failed = false
        try {
            LiveExternalGuard.orSkip("STON.fi") {
                throw HttpStatusException(400, null, "api.ston.fi")
            }
        } catch (e: HttpStatusException) {
            failed = e.code == 400
        }
        assertTrue(failed)
    }

    @Test fun refusedQuoteStillFails() = runBlocking {
        var failed = false
        try {
            LiveExternalGuard.orSkip("STON.fi") {
                throw IllegalStateException("STON.fi quote refused: no ask units")
            }
        } catch (e: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
    }
}
