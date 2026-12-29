package app.illuc.backend

import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.auth.TripRole
import app.illuc.backend.auth.UserDirectoryResponse
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.Location
import app.illuc.backend.maps.LocationMetadata
import app.illuc.backend.maps.RouteMode
import app.illuc.backend.maps.RouteRequest
import app.illuc.backend.maps.RouteWaypoint
import app.illuc.backend.maps.WriteSavedPlaceRequest
import app.illuc.backend.trips.AcceptTripInvitationResponse
import app.illuc.backend.trips.AddTripMemberRequest
import app.illuc.backend.trips.AllTripsSnapshotResponse
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TransferTripOwnershipRequest
import app.illuc.backend.trips.TripInvitationPreview
import app.illuc.backend.trips.TripListResponse
import app.illuc.backend.trips.TripMember
import app.illuc.backend.trips.TripMembersResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.UpdateTripMemberRequest
import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TripApiIntegrationTest : ApiIntegrationFixture() {
    @Test
    fun `trips CRUD, ETag conditional reads, validation, and stale edit conflict handling`() = withIllucApp { client ->
        val token = login(client).token

        // Validation failure on create.
        val invalidCreate = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "   ",
                    startDate = "2026-10-20",
                    endDate = "2026-10-10",
                    homeTimeZone = "Not/AZone",
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, invalidCreate.status)
        val validationError = invalidCreate.body<ApiErrorResponse>()
        assertEquals("validation_error", validationError.code)
        val errorFields = validationError.fields.orEmpty().map { it.field }.toSet()
        assertTrue("title" in errorFields)
        assertTrue("endDate" in errorFields)
        assertTrue("homeTimeZone" in errorFields)

        // Create trip.
        val createResp = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(
                CreateTripRequest(
                    title = "Japan Autumn",
                    description = "Tokyo and Kyoto",
                    startDate = "2026-10-10",
                    endDate = "2026-10-24",
                    homeTimeZone = "Europe/Lisbon",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, createResp.status)
        assertEquals("\"rev-1\"", createResp.headers[HttpHeaders.ETag])
        val created = createResp.body<TripSnapshot>()
        val tripId = created.trip.id
        assertEquals(1L, created.trip.revision)
        assertTrue(created.days.isEmpty())

        // Conditional GET returns 304 when unchanged.
        val notModified = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.IfNoneMatch, "\"rev-1\"")
        }
        assertEquals(HttpStatusCode.NotModified, notModified.status)

        // Partial PATCH clears description with explicit null while preserving startDate/endDate.
        val patchResp = client.patch("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 1, "title": "Japan Autumn 2026", "description": null}""")
        }
        assertEquals(HttpStatusCode.OK, patchResp.status)
        val patched = patchResp.body<TripSnapshot>()
        assertEquals(2L, patched.trip.revision)
        assertEquals("Japan Autumn 2026", patched.trip.title)
        assertNull(patched.trip.description)
        assertEquals("2026-10-10", patched.trip.startDate)
        assertEquals("2026-10-24", patched.trip.endDate)

        // Stale PATCH with revision 1 returns 409 Conflict with revision details.
        val stalePatch = client.patch("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 1, "title": "Stale Edit"}""")
        }
        assertEquals(HttpStatusCode.Conflict, stalePatch.status)
        val conflict = stalePatch.body<ApiErrorResponse>()
        assertEquals("stale_revision", conflict.code)
        assertEquals(1L, conflict.expectedRevision)
        assertEquals(2L, conflict.currentRevision)

        // Delete with stale revision fails with 409; missing revision fails with 400; current revision succeeds with 204.
        val missingRevDelete = client.delete("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.BadRequest, missingRevDelete.status)

        val staleDelete = client.delete("/api/v1/trips/$tripId?expectedRevision=1") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.Conflict, staleDelete.status)

        val okDelete = client.delete("/api/v1/trips/$tripId?expectedRevision=2") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NoContent, okDelete.status)

        val afterDelete = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NotFound, afterDelete.status)
        val notFoundBody = afterDelete.body<ApiErrorResponse>()
        assertEquals("not_found", notFoundBody.code)
        assertTrue(notFoundBody.message.contains(tripId))
    }

    @Test
    fun `trip destination persists in reads and supports legacy writes, replacements and clear`() = withIllucApp { client ->
        val bearer = "Bearer ${login(client).token}"
        val destination = Location(
            name = "Lisbon",
            address = "Portugal",
            latitude = 38.7223,
            longitude = -9.1393,
            metadata = LocationMetadata(
                timeZone = "Europe/Lisbon",
                source = "Fixture Gazetteer",
                sourceId = "lisbon",
                attribution = listOf("Fixture attribution"),
            ),
        )
        val legacy = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody("""{"title":"Legacy trip"}""")
        }
        assertEquals(HttpStatusCode.Created, legacy.status)
        assertFalse("destination" in AppJson.parseToJsonElement(legacy.bodyAsText()).jsonObject.getValue("trip").jsonObject)

        val created = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Portugal holiday", destination = destination))
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val snapshot = created.body<TripSnapshot>()
        val path = "/api/v1/trips/${snapshot.trip.id}"
        assertEquals(destination, snapshot.trip.destination)
        assertNull(snapshot.trip.homeTimeZone)
        assertTrue(snapshot.days.isEmpty())

        suspend fun read(path: String) = client.get(path) { header(HttpHeaders.Authorization, bearer) }
        suspend fun edit(body: String) = client.patch(path) {
            header(HttpHeaders.Authorization, bearer)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

        assertEquals(destination, read(path).body<TripSnapshot>().trip.destination)
        assertEquals(destination, read("$path/snapshot").body<TripSnapshot>().trip.destination)
        val offline = read("/api/v1/snapshot").body<AllTripsSnapshotResponse>()
        assertEquals(2, offline.snapshotVersion)
        assertEquals(destination, offline.trips.single { it.trip.id == snapshot.trip.id }.trip.destination)
        val summaries = read("/api/v1/trips").body<TripListResponse>().trips
        assertEquals(destination, summaries.single { it.id == snapshot.trip.id }.destination)
        assertNull(summaries.single { it.title == "Legacy trip" }.destination)

        val unrelated = edit("""{"expectedRevision":1,"title":"Updated by a legacy client"}""")
        assertEquals(HttpStatusCode.OK, unrelated.status)
        assertEquals(destination, unrelated.body<TripSnapshot>().trip.destination)

        val invalid = edit("""{"expectedRevision":2,"destination":{"name":"Unknown"}}""")
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
        assertTrue(invalid.body<ApiErrorResponse>().fields.orEmpty().any { it.field == "destination" })

        val replacement = Location(name = "Null Island", latitude = 0.0, longitude = 0.0)
        val replaced = edit("""{"expectedRevision":2,"destination":${AppJson.encodeToString(replacement)}}""")
        assertEquals(HttpStatusCode.OK, replaced.status)
        assertEquals(replacement, replaced.body<TripSnapshot>().trip.destination)
        assertEquals(HttpStatusCode.Conflict, edit("""{"expectedRevision":2,"destination":null}""").status)
        assertEquals(replacement, read(path).body<TripSnapshot>().trip.destination)

        val cleared = edit("""{"expectedRevision":3,"destination":null}""")
        assertEquals(HttpStatusCode.OK, cleared.status)
        assertEquals("\"rev-4\"", cleared.headers[HttpHeaders.ETag])
        val reloaded = AppJson.parseToJsonElement(read("$path/snapshot").bodyAsText()).jsonObject
        assertFalse("destination" in reloaded.getValue("trip").jsonObject)
    }

    @Test
    fun `trips are strictly private by default, admins cannot view unshared trips, and trip roles enforce permissions`() = withIllucApp { client ->
        val admin = setupAdmin(client, username = "admin")
        val aliceInfo = createUser(client, admin.token, username = "alice", displayName = "Alice", password = "alice-pass-123")
        val bobInfo = createUser(client, admin.token, username = "bob", displayName = "Bob", password = "bob-pass-123")
        val carolInfo = createUser(client, admin.token, username = "carol", displayName = "Carol", password = "carol-pass-123")

        val alice = login(client, username = "alice", password = "alice-pass-123")
        val bob = login(client, username = "bob", password = "bob-pass-123")
        val carol = login(client, username = "carol", password = "carol-pass-123")

        // User directory search finds active users by username or display name.
        val search = client.get("/api/v1/users?q=bo") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
        }.body<UserDirectoryResponse>().users
        assertEquals(listOf("bob"), search.map { it.username })

        // Alice creates a private trip.
        val aliceTrip = client.post("/api/v1/trips") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody(CreateTripRequest(title = "Alice Solo Iceland"))
        }.body<TripSnapshot>()
        val tripId = aliceTrip.trip.id
        assertEquals(TripRole.OWNER, aliceTrip.trip.role)
        assertEquals("alice", aliceTrip.trip.owner?.username)
        assertEquals(1, aliceTrip.trip.memberCount)

        // Neither Admin nor Bob can see Alice's private trip (404 on every endpoint, absent from lists/snapshots).
        for (outsiderToken in listOf(admin.token, bob.token)) {
            assertTrue(
                client.get("/api/v1/trips") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.body<TripListResponse>().trips.isEmpty(),
            )
            assertTrue(
                client.get("/api/v1/snapshot") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.body<AllTripsSnapshotResponse>().trips.isEmpty(),
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/trips/$tripId") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/trips/$tripId/members") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/v1/trips/$tripId/saved-places") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                }.status,
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.post("/api/v1/routes") {
                    header(HttpHeaders.Authorization, "Bearer $outsiderToken")
                    contentType(ContentType.Application.Json)
                    setBody(
                        RouteRequest(
                            mode = RouteMode.WALKING,
                            waypoints = listOf(RouteWaypoint(0.0, 0.0), RouteWaypoint(0.0, 1.0)),
                            tripId = tripId,
                            expectedRevision = 1,
                        ),
                    )
                }.status,
            )
        }

        // Direct add-member-by-username is disabled (even for owner/admin).
        assertEquals(
            HttpStatusCode.NotFound,
            client.post("/api/v1/trips/$tripId/members") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
                contentType(ContentType.Application.Json)
                setBody(AddTripMemberRequest(username = "bob", role = TripCollaboratorRole.VIEWER))
            }.status,
        )

        // Alice creates a shareable viewer invite link and Bob (an existing authenticated user) joins via that link.
        val bobInvite = client.post("/api/v1/trips/$tripId/invitations") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody("""{"expiresInDays":7}""")
        }.also { assertEquals(HttpStatusCode.Created, it.status) }.body<CreatedTripInvitationResponse>()
        assertEquals(TripCollaboratorRole.VIEWER, bobInvite.invitation.role)
        assertTrue(bobInvite.token.startsWith("illuc_trip_"))
        assertEquals("/join/${bobInvite.token}", bobInvite.invitePath)

        // Unauthenticated visitors cannot preview or accept a trip invite link (no registration allowed).
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/trip-invitations/${bobInvite.token}").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/v1/trip-invitations/${bobInvite.token}/accept").status)

        val bobPreview = client.get("/api/v1/trip-invitations/${bobInvite.token}") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripInvitationPreview>()
        assertTrue(bobPreview.valid)
        assertEquals(tripId, bobPreview.tripId)
        assertEquals(TripCollaboratorRole.VIEWER, bobPreview.role)
        assertFalse(bobPreview.alreadyMember)

        val bobJoined = client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }
        assertEquals(HttpStatusCode.OK, bobJoined.status)
        val bobJoinBody = bobJoined.body<AcceptTripInvitationResponse>()
        assertEquals(TripRole.VIEWER, bobJoinBody.role)
        assertFalse(bobJoinBody.alreadyMember)

        // Re-accepting as an existing member is idempotent and does not error.
        val bobRejoin = client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<AcceptTripInvitationResponse>()
        assertTrue(bobRejoin.alreadyMember)
        assertEquals(TripRole.VIEWER, bobRejoin.role)

        // Bob can read trip, snapshot, and members, and sees role=viewer & memberCount=2.
        val bobView = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripSnapshot>()
        assertEquals(TripRole.VIEWER, bobView.trip.role)
        assertEquals(2, bobView.trip.memberCount)
        assertEquals(2L, bobView.trip.revision)

        val bobMembers = client.get("/api/v1/trips/$tripId/members") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripMembersResponse>()
        assertEquals(TripRole.VIEWER, bobMembers.myRole)
        assertEquals(2, bobMembers.members.size)

        // Viewer gets 403 on all write operations (trip, stops, saved places, invite links, delete).
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patch("/api/v1/trips/$tripId") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody("""{"expectedRevision": 2, "title": "Hijacked"}""")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/stops") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateStopRequest(expectedRevision = 2, dayDate = "2026-10-10", title = "Nope"))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/saved-places") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(WriteSavedPlaceRequest(2, Location("Cafe", latitude = 64.14, longitude = -21.94)))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/api/v1/trips/$tripId?expectedRevision=2") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            }.status,
        )

        // Alice promotes Bob to editor.
        val promoted = client.patch("/api/v1/trips/$tripId/members/${bobInfo.id}") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody(UpdateTripMemberRequest(role = TripCollaboratorRole.EDITOR))
        }
        assertEquals(HttpStatusCode.OK, promoted.status)
        assertEquals(TripRole.EDITOR, promoted.body<TripMember>().role)

        // Bob (editor) can now edit trip and add stops/saved places, but still gets 403 on delete and invite creation.
        val bobEdit = client.patch("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            contentType(ContentType.Application.Json)
            setBody("""{"expectedRevision": 3, "title": "Iceland Ring Road"}""")
        }
        assertEquals(HttpStatusCode.OK, bobEdit.status)
        val rev4 = bobEdit.body<TripSnapshot>().trip.revision
        assertEquals(4L, rev4)

        val bobStop = client.post("/api/v1/trips/$tripId/stops") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            contentType(ContentType.Application.Json)
            setBody(CreateStopRequest(expectedRevision = rev4, dayDate = "2026-10-10", title = "Blue Lagoon"))
        }
        assertEquals(HttpStatusCode.Created, bobStop.status)
        val rev5 = bobStop.body<StopMutationResponse>().snapshot.trip.revision

        assertEquals(
            HttpStatusCode.Forbidden,
            client.delete("/api/v1/trips/$tripId?expectedRevision=$rev5") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/trips/$tripId/invitations") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
                contentType(ContentType.Application.Json)
                setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.EDITOR))
            }.status,
        )

        // Alice (owner) cannot leave without transferring ownership first (409).
        assertEquals(
            HttpStatusCode.Conflict,
            client.post("/api/v1/trips/$tripId/leave") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )

        // Carol joins via Alice's viewer invite link.
        assertEquals(
            HttpStatusCode.OK,
            client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer ${carol.token}")
            }.status,
        )
        // Removing Carol and revoking the active links is a single write.
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/trips/$tripId/members/${carolInfo.id}?revokeInvitations=true") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.Gone,
            client.post("/api/v1/trip-invitations/${bobInvite.token}/accept") {
                header(HttpHeaders.Authorization, "Bearer ${carol.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/api/v1/trips/$tripId") {
                header(HttpHeaders.Authorization, "Bearer ${carol.token}")
            }.status,
        )

        // Alice transfers ownership to Bob -> Bob is owner, Alice becomes editor and can leave.
        val transferred = client.post("/api/v1/trips/$tripId/transfer-ownership") {
            header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            contentType(ContentType.Application.Json)
            setBody(TransferTripOwnershipRequest(newOwnerUserId = bobInfo.id))
        }
        assertEquals(HttpStatusCode.OK, transferred.status)
        val transferredMembers = transferred.body<TripMembersResponse>()
        assertEquals(TripRole.EDITOR, transferredMembers.myRole)
        assertEquals(TripRole.OWNER, transferredMembers.members.first { it.user.id == bobInfo.id }.role)
        assertEquals(TripRole.EDITOR, transferredMembers.members.first { it.user.id == aliceInfo.id }.role)

        assertEquals(
            HttpStatusCode.NoContent,
            client.post("/api/v1/trips/$tripId/leave") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/api/v1/trips/$tripId") {
                header(HttpHeaders.Authorization, "Bearer ${alice.token}")
            }.status,
        )

        // Bob (new owner) can delete the trip.
        val latestRev = client.get("/api/v1/trips/$tripId") {
            header(HttpHeaders.Authorization, "Bearer ${bob.token}")
        }.body<TripSnapshot>().trip.revision
        assertEquals(
            HttpStatusCode.NoContent,
            client.delete("/api/v1/trips/$tripId?expectedRevision=$latestRev") {
                header(HttpHeaders.Authorization, "Bearer ${bob.token}")
            }.status,
        )
    }
}
