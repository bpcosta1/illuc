package app.illuc.android.ui.state

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class StopBookingChangesTest {
    @Test
    fun `create and edit send only the intended links with the stop revision`() {
        val draft = StopDraft.forNew("trip", 7, "2027-05-15", null).copy(linkedBookingIds = setOf("tour"))
        assertEquals(listOf("tour"), draft.toCreateRequest().bookingChanges?.link)
        val edited = draft.copy(stopId = "stop", originalLinkedBookingIds = setOf("hotel"))
        val patch = edited.toUpdatePayload().toJsonObject(Json)
        assertEquals("7", patch.getValue("expectedRevision").toString())
        assertFalse(patch.containsKey("bookings"))
        val changes = patch.getValue("bookingChanges").jsonObject
        assertEquals("""["tour"]""", changes.getValue("link").toString())
        assertEquals("""["hotel"]""", changes.getValue("unlink").toString())
        val same = edited.copy(linkedBookingIds = setOf("hotel")).toUpdatePayload()
        assertFalse(same.toJsonObject(Json).containsKey("bookingChanges"))
    }
}
