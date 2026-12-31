package app.illuc.backend

import app.illuc.backend.auth.InitialSetupRequest
import app.illuc.backend.auth.LoginResponse
import app.illuc.backend.auth.TripCollaboratorRole
import app.illuc.backend.config.AppConfig
import app.illuc.backend.db.Database
import app.illuc.backend.http.ApiErrorResponse
import app.illuc.backend.itinerary.BookingCategory
import app.illuc.backend.itinerary.CreateStopRequest
import app.illuc.backend.itinerary.DayOrigin
import app.illuc.backend.itinerary.DayOriginMode
import app.illuc.backend.itinerary.InlineBooking
import app.illuc.backend.itinerary.Location
import app.illuc.backend.itinerary.PlannerProgress
import app.illuc.backend.itinerary.StayMutationResponse
import app.illuc.backend.itinerary.StopBookingChanges
import app.illuc.backend.itinerary.StopCategory
import app.illuc.backend.itinerary.TransportMode
import app.illuc.backend.itinerary.TransportMutationResponse
import app.illuc.backend.itinerary.TravelLegMode
import app.illuc.backend.itinerary.WriteDayOriginRequest
import app.illuc.backend.itinerary.WriteDayRequest
import app.illuc.backend.itinerary.WriteStayRequest
import app.illuc.backend.itinerary.WriteTransportRequest
import app.illuc.backend.itinerary.WriteTransportSegmentRequest
import app.illuc.backend.itinerary.WriteTravelLegPreferenceRequest
import app.illuc.backend.tickets.TicketListResponse
import app.illuc.backend.tickets.TicketRelevance
import app.illuc.backend.tickets.WriteTicketRequest
import app.illuc.backend.trips.CreateTripInvitationRequest
import app.illuc.backend.trips.CreateTripRequest
import app.illuc.backend.trips.CreatedTripInvitationResponse
import app.illuc.backend.trips.StopMutationResponse
import app.illuc.backend.trips.TripSnapshot
import app.illuc.backend.trips.WriteBookingRequest
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

class TripEventsAndMigrationTest {
    companion object {
        private val postgres = PostgreSQLContainer("postgres:17-alpine")
            .withDatabaseName("illuc_v9_test")
            .withUsername("illuc")
            .withPassword("illuc")

        @JvmStatic
        @BeforeAll
        fun startDb() {
            postgres.start()
        }

        @JvmStatic
        @AfterAll
        fun stopDb() {
            postgres.stop()
        }
    }

    @Test
    fun `flyway V9 migrates populated v0 fixture preserving ids, links, ticket grants and incomplete stays`() {
        val dbName = "illuc_mig_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        postgres.createConnection("").use { conn ->
            conn.createStatement().use { it.execute("CREATE DATABASE $dbName") }
        }
        val jdbcUrl = postgres.jdbcUrl.replace("/illuc_v9_test", "/$dbName")

        // 1. Migrate up to V8 (pre-issue-#3 schema).
        Flyway.configure()
            .dataSource(jdbcUrl, postgres.username, postgres.password)
            .locations("classpath:db/migration")
            .target("8")
            .load()
            .migrate()

        val ownerId = UUID.randomUUID()
        val companionId = UUID.randomUUID()
        val tripId = UUID.randomUUID()
        val otherStopId = UUID.randomUUID()
        val activityStopId = UUID.randomUUID()
        val completeStayStopId = UUID.randomUUID()
        val incompleteStayStopId = UUID.randomUUID()
        val flightStopId = UUID.randomUUID()
        val transitStopId = UUID.randomUUID()
        val multiBookingId = UUID.randomUUID()
        val stayBookingId = UUID.randomUUID()
        val ticketFlightId = UUID.randomUUID()
        val ticketStayId = UUID.randomUUID()

        val db = Database.connect(
            AppConfig(
                host = "127.0.0.1",
                port = 0,
                jdbcDatabaseUrl = jdbcUrl,
                dbUser = postgres.username,
                dbPassword = postgres.password,
                dbMaxPoolSize = 4,
                setupToken = "setup-token",
                sessionTtlDays = 30,
                webDir = Path.of("build/nonexistent"),
                trustForwardedHeaders = false,
                updateChecksEnabled = false,
            ),
        )

        try {
            db.inTransaction { conn ->
                conn.createStatement().use { stmt ->
                    stmt.execute(
                        """
                        INSERT INTO users (id, username, display_name, password_hash, role)
                        VALUES ('$ownerId', 'alice', 'Alice', 'hash', 'admin'),
                               ('$companionId', 'bob', 'Bob', 'hash', 'user');
                        INSERT INTO trips (id, title, owner_id, start_date, end_date, home_time_zone, revision)
                        VALUES ('$tripId', 'Legacy Lisbon', '$ownerId', DATE '2026-05-14', DATE '2026-05-18', 'Europe/Lisbon', 3);
                        INSERT INTO trip_members (trip_id, user_id, role, added_by_user_id)
                        VALUES ('$tripId', '$companionId', 'viewer', '$ownerId');

                        INSERT INTO itinerary_stops (
                            id, trip_id, day_date, position, category, title,
                            start_date, start_time, start_time_zone,
                            end_date, end_time, end_time_zone,
                            location_name, location_address, location_latitude, location_longitude,
                            arrival_location_name, arrival_location_address, arrival_location_latitude, arrival_location_longitude,
                            notes
                        ) VALUES
                        ('$flightStopId', '$tripId', DATE '2026-05-14', 0, 'flight', 'LIS to JFK',
                         DATE '2026-05-14', TIME '11:00', 'Europe/Lisbon',
                         DATE '2026-05-14', TIME '14:15', 'America/New_York',
                         'Lisbon Airport', 'LIS Terminal 1', 38.7742, -9.1342,
                         'JFK Airport', 'Queens, NY', 40.6413, -73.7781,
                         'Window seat'),
                        ('$otherStopId', '$tripId', DATE '2026-05-14', 1, 'other', 'Pick up metro card',
                         NULL, NULL, NULL, NULL, NULL, NULL,
                         NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL,
                         'Buy at kiosk'),
                        ('$completeStayStopId', '$tripId', DATE '2026-05-14', 2, 'lodging', 'Hotel Midtown',
                         DATE '2026-05-14', TIME '15:00', 'America/New_York',
                         DATE '2026-05-18', TIME '11:00', 'America/New_York',
                         'Hotel Midtown', '123 W 45th St', 40.7580, -73.9855,
                         NULL, NULL, NULL, NULL,
                         'High floor'),
                        ('$activityStopId', '$tripId', DATE '2026-05-14', 3, 'activity', 'Bryant Park walk',
                         DATE '2026-05-14', TIME '17:00', 'America/New_York',
                         NULL, NULL, NULL,
                         'Bryant Park', 'New York', 40.7536, -73.9832,
                         NULL, NULL, NULL, NULL,
                         NULL),
                        ('$transitStopId', '$tripId', DATE '2026-05-15', 0, 'transit', 'Regional rail',
                         DATE '2026-05-15', TIME '09:00', 'America/New_York',
                         DATE '2026-05-15', TIME '10:30', 'America/New_York',
                         'Penn Station', NULL, NULL, NULL,
                         'Beacon Station', NULL, NULL, NULL,
                         'Off-peak ticket'),
                        ('$incompleteStayStopId', '$tripId', DATE '2026-05-18', 0, 'lodging', 'Airport Inn (no checkout)',
                         DATE '2026-05-18', TIME '16:00', 'America/New_York',
                         NULL, NULL, NULL,
                         'Airport Inn', NULL, NULL, NULL,
                         NULL, NULL, NULL, NULL,
                         'Confirm checkout');

                        INSERT INTO trip_bookings (id, trip_id, title, category, provider, reference_code)
                        VALUES ('$multiBookingId', '$tripId', 'Travel Bundle', 'flight', 'TAP', 'REF-FLT-1'),
                               ('$stayBookingId', '$tripId', 'Hotel Midtown Booking', 'lodging', 'Direct', 'REF-HTL-1');

                        INSERT INTO trip_booking_stops (booking_id, stop_id, stop_position, booking_position)
                        VALUES ('$multiBookingId', '$flightStopId', 0, 0),
                               ('$multiBookingId', '$transitStopId', 1, 0),
                               ('$multiBookingId', '$activityStopId', 2, 0),
                               ('$stayBookingId', '$completeStayStopId', 0, 0);

                        INSERT INTO tickets (id, trip_id, booking_id, uploader_id, label, holder_ids, recipient_ids, url, stop_id)
                        VALUES ('$ticketFlightId', '$tripId', '$multiBookingId', '$ownerId', 'Boarding pass',
                                ARRAY['$ownerId'::uuid], ARRAY['$companionId'::uuid], 'https://airline.example.com/pass', '$flightStopId'),
                               ('$ticketStayId', '$tripId', '$stayBookingId', '$ownerId', 'Hotel voucher',
                                ARRAY['$ownerId'::uuid, '$companionId'::uuid], ARRAY['$companionId'::uuid], 'https://hotel.example.com/voucher', '$completeStayStopId');
                        """.trimIndent(),
                    )
                }
            }

            // 2. Run Flyway to latest (V9).
            db.migrate()

            // 3. Verify migrated snapshot and ticket associations.
            val tripRepo = app.illuc.backend.trips.TripRepository()
            val snapshot = db.inTransaction(readOnly = true) { conn ->
                tripRepo.loadTripSnapshot(conn, tripId, ownerId, Instant.now())
            }

            // Revision bumped cleanly.
            assertEquals(4L, snapshot.trip.revision)
            assertEquals(2, snapshot.snapshotVersion)

            // Remaining itinerary stops: only activityStop + migrated otherStop (mapped to activity), compacted to positions 0, 1.
            val allStops = snapshot.days.flatMap { it.stops }
            assertEquals(2, allStops.size)
            assertTrue(allStops.all { it.progress == PlannerProgress.PLANNED && it.departureTime == null })
            val migratedOther = allStops.first { it.id == otherStopId.toString() }
            assertEquals(StopCategory.ACTIVITY, migratedOther.category)
            assertEquals(0, migratedOther.position)
            assertNull(migratedOther.start)
            assertNull(migratedOther.location)
            val keptActivity = allStops.first { it.id == activityStopId.toString() }
            assertEquals(1, keptActivity.position)

            // Migrated stays: both preserved with original UUIDs, complete stay has dates/times, incomplete stay has needsReview=true and NO invented checkout.
            assertEquals(2, snapshot.stays.size)
            val completeStay = snapshot.stays.first { it.id == completeStayStopId.toString() }
            assertEquals("2026-05-14", completeStay.checkInDate)
            assertEquals("15:00", completeStay.checkInTime)
            assertEquals("2026-05-18", completeStay.checkOutDate)
            assertEquals("11:00", completeStay.checkOutTime)
            assertEquals("America/New_York", completeStay.timeZone)
            assertFalse(completeStay.needsReview)
            assertEquals("Hotel Midtown", completeStay.location?.name)

            val incompleteStay = snapshot.stays.first { it.id == incompleteStayStopId.toString() }
            assertEquals("2026-05-18", incompleteStay.checkInDate)
            assertEquals("16:00", incompleteStay.checkInTime)
            assertNull(incompleteStay.checkOutDate)
            assertNull(incompleteStay.checkOutTime)
            assertTrue(incompleteStay.needsReview)

            // Migrated transports: flight -> plane, transit -> unspecified, both visible on itinerary with original IDs & endpoints.
            assertEquals(2, snapshot.transports.size)
            val migratedFlight = snapshot.transports.first { it.id == flightStopId.toString() }
            assertEquals(TransportMode.PLANE, migratedFlight.mode)
            assertTrue(migratedFlight.showOnItinerary)
            assertEquals(1, migratedFlight.segments.size)
            assertEquals(flightStopId.toString(), migratedFlight.segments.single().id)
            assertEquals("Lisbon Airport", migratedFlight.segments.single().departureLocation?.name)
            assertEquals("JFK Airport", migratedFlight.segments.single().arrivalLocation?.name)
            assertEquals("America/New_York", migratedFlight.segments.single().arrivalTimeZone)

            val migratedTransit = snapshot.transports.first { it.id == transitStopId.toString() }
            assertEquals(TransportMode.UNSPECIFIED, migratedTransit.mode)
            assertTrue(migratedTransit.showOnItinerary)
            assertEquals("Penn Station", migratedTransit.segments.single().departureLocation?.name)
            assertEquals("Beacon Station", migratedTransit.segments.single().arrivalLocation?.name)

            // Bookings migrated to separate BookingCategory with all multi-event links intact.
            val multiBooking = snapshot.bookings.first { it.id == multiBookingId.toString() }
            assertEquals(BookingCategory.TRANSPORT, multiBooking.category)
            assertEquals(listOf(activityStopId.toString()), multiBooking.stopIds)
            assertEquals(listOf(flightStopId.toString(), transitStopId.toString()), multiBooking.transportIds)
            assertTrue(multiBooking.stayIds.isEmpty())

            val stayBooking = snapshot.bookings.first { it.id == stayBookingId.toString() }
            assertEquals(BookingCategory.STAY, stayBooking.category)
            assertEquals(listOf(completeStayStopId.toString()), stayBooking.stayIds)
            assertTrue(stayBooking.stopIds.isEmpty())

            // Ticket grants and migrated event links preserved for companion.
            val ticketService = app.illuc.backend.tickets.TicketService(db, Clock.systemUTC())
            val companionTickets = ticketService.list(tripId, companionId).tickets
            assertEquals(2, companionTickets.size)
            val flightTicket = companionTickets.first { it.id == ticketFlightId.toString() }
            assertNull(flightTicket.stopId)
            assertEquals(flightStopId.toString(), flightTicket.transportId)
            assertEquals(flightStopId.toString(), flightTicket.transportSegmentId)
            assertEquals(listOf(ownerId.toString()), flightTicket.holderIds)
            assertEquals(listOf(companionId.toString()), flightTicket.recipientIds)

            val stayTicket = companionTickets.first { it.id == ticketStayId.toString() }
            assertNull(stayTicket.stopId)
            assertEquals(completeStayStopId.toString(), stayTicket.stayId)
            assertEquals(listOf(ownerId.toString(), companionId.toString()), stayTicket.holderIds)
        } finally {
            db.close()
        }
    }

    @Test
    fun `stays, multi-segment transports, day origins, booking links, DST and deletion survival work end to end`() {
        val dbName = "illuc_evt_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        postgres.createConnection("").use { conn ->
            conn.createStatement().use { it.execute("CREATE DATABASE $dbName") }
        }
        val jdbcUrl = postgres.jdbcUrl.replace("/illuc_v9_test", "/$dbName")
        val config = AppConfig(
            host = "127.0.0.1",
            port = 0,
            jdbcDatabaseUrl = jdbcUrl,
            dbUser = postgres.username,
            dbPassword = postgres.password,
            dbMaxPoolSize = 4,
            setupToken = "setup-token-events",
            sessionTtlDays = 30,
            webDir = Path.of("build/nonexistent"),
            trustForwardedHeaders = false,
            updateChecksEnabled = false,
        )
        val db = Database.connect(config)
        db.migrate()

        try {
            testApplication {
                application {
                    illucModule(
                        config = config,
                        database = db,
                        clock = Clock.fixed(Instant.parse("2026-05-01T10:00:00Z"), ZoneOffset.UTC),
                    )
                }
                val client = createClient {
                    install(ContentNegotiation) { json(AppJson) }
                }

                // Setup owner & viewer.
                val ownerLogin = client.post("/api/v1/auth/setup") {
                    contentType(ContentType.Application.Json)
                    setBody(InitialSetupRequest("setup-token-events", "owner", "Owner", "super-secret-pass"))
                }.body<LoginResponse>()
                val ownerBearer = "Bearer ${ownerLogin.token}"

                val tripSnap = client.post("/api/v1/trips") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateTripRequest(
                            title = "NYC May Trip",
                            startDate = "2026-05-14",
                            endDate = "2026-05-18",
                            homeTimeZone = "America/New_York",
                        ),
                    )
                }.body<TripSnapshot>()
                val tripId = tripSnap.trip.id
                val base = "/api/v1/trips/$tripId"

                // Create viewer via invite + accept to test authorization.
                val viewerInvite = client.post("$base/invitations") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(CreateTripInvitationRequest(role = TripCollaboratorRole.VIEWER))
                }.body<CreatedTripInvitationResponse>()
                val regInvite = client.post("/api/v1/admin/invitations") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(app.illuc.backend.auth.CreateInvitationRequest())
                }.body<app.illuc.backend.auth.CreatedInvitationResponse>()
                val viewerLogin = client.post("/api/v1/invitations/${regInvite.token}/accept") {
                    contentType(ContentType.Application.Json)
                    setBody(app.illuc.backend.auth.AcceptInvitationRequest("viewer", "Viewer", "viewer-pass-123"))
                }.body<app.illuc.backend.auth.AcceptInvitationResponse>()
                val viewerBearer = "Bearer ${viewerLogin.token}"
                assertEquals(
                    HttpStatusCode.OK,
                    client.post("/api/v1/trip-invitations/${viewerInvite.token}/accept") {
                        header(HttpHeaders.Authorization, viewerBearer)
                    }.status,
                )

                // Reload trip revision after member joined.
                var rev = client.get("$base/snapshot") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TripSnapshot>().trip.revision

                // 1. Create untimed, unlocated stop with legacy category OTHER -> normalized to ACTIVITY.
                val visitRes = client.post("$base/stops") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        CreateStopRequest(
                            expectedRevision = rev,
                            dayDate = "2026-05-15",
                            category = StopCategory.OTHER,
                            title = "Flexible neighborhood stroll",
                            notes = "No fixed time yet",
                        ),
                    )
                }.body<StopMutationResponse>()
                assertEquals(StopCategory.ACTIVITY, visitRes.stop.category)
                assertNull(visitRes.stop.start)
                assertNull(visitRes.stop.location)
                rev = visitRes.snapshot.trip.revision

                // 2. Stay validation: DST spring-forward gap rejected; viewer forbidden; stale revision -> 409.
                assertEquals(
                    HttpStatusCode.Forbidden,
                    client.post("$base/stays") {
                        header(HttpHeaders.Authorization, viewerBearer)
                        contentType(ContentType.Application.Json)
                        setBody(WriteStayRequest(expectedRevision = rev, title = "Blocked", checkInDate = "2026-05-14", checkOutDate = "2026-05-18"))
                    }.status,
                )
                assertEquals(
                    HttpStatusCode.Conflict,
                    client.post("$base/stays") {
                        header(HttpHeaders.Authorization, ownerBearer)
                        contentType(ContentType.Application.Json)
                        setBody(WriteStayRequest(expectedRevision = rev - 1, title = "Stale", checkInDate = "2026-05-14", checkOutDate = "2026-05-18"))
                    }.status,
                )
                assertEquals(
                    HttpStatusCode.BadRequest,
                    client.post("$base/stays") {
                        header(HttpHeaders.Authorization, ownerBearer)
                        contentType(ContentType.Application.Json)
                        setBody(
                            WriteStayRequest(
                                expectedRevision = rev,
                                title = "DST Gap Hotel",
                                checkInDate = "2026-03-08",
                                checkInTime = "02:30",
                                checkOutDate = "2026-03-09",
                                timeZone = "America/New_York",
                            ),
                        )
                    }.status,
                )

                // Create date-only stay May 14-18 with inline booking.
                val stayRes = client.post("$base/stays") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteStayRequest(
                            expectedRevision = rev,
                            title = "Ace Hotel Brooklyn",
                            checkInDate = "2026-05-14",
                            checkOutDate = "2026-05-18",
                            timeZone = "America/New_York",
                            location = Location("Ace Hotel Brooklyn", "252 Schermerhorn St", 40.6889, -73.9844),
                            bookingChanges = StopBookingChanges(
                                create = listOf(InlineBooking(provider = "Ace", referenceCode = "ACE-514")),
                            ),
                        ),
                    )
                }.body<StayMutationResponse>()
                assertEquals("2026-05-14", stayRes.stay.checkInDate)
                assertNull(stayRes.stay.checkInTime)
                assertEquals("2026-05-18", stayRes.stay.checkOutDate)
                assertFalse(stayRes.stay.needsReview)
                val stayBooking = stayRes.snapshot.bookings.single()
                assertEquals(BookingCategory.STAY, stayBooking.category)
                assertEquals(listOf(stayRes.stay.id), stayBooking.stayIds)
                rev = stayRes.snapshot.trip.revision

                // Create tentative stay without dates.
                val tentativeRes = client.post("$base/stays") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(WriteStayRequest(expectedRevision = rev, title = "Backup Boutique Hotel", tentative = true))
                }.body<StayMutationResponse>()
                assertTrue(tentativeRes.stay.tentative)
                assertFalse(tentativeRes.stay.needsReview)
                assertNull(tentativeRes.stay.checkInDate)
                rev = tentativeRes.snapshot.trip.revision

                // 3. Create multi-segment overnight transportation (filed from Bookings -> showOnItinerary = false).
                val transportRes = client.post("$base/transports") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteTransportRequest(
                            expectedRevision = rev,
                            title = "Lisbon to New York",
                            mode = TransportMode.PLANE,
                            showOnItinerary = false,
                            segments = listOf(
                                WriteTransportSegmentRequest(
                                    carrier = "TAP Air Portugal",
                                    serviceNumber = "TP 209",
                                    departureDate = "2026-05-13",
                                    departureTime = "22:30",
                                    departureTimeZone = "Europe/Lisbon",
                                    arrivalDate = "2026-05-14",
                                    arrivalTime = "01:45",
                                    arrivalTimeZone = "America/New_York",
                                    departureLocation = Location("Lisbon Airport", "LIS", 38.7742, -9.1342),
                                    arrivalLocation = Location("JFK Airport", "JFK", 40.6413, -73.7781),
                                ),
                                WriteTransportSegmentRequest(
                                    mode = TransportMode.TRAIN,
                                    carrier = "LIRR",
                                    serviceNumber = "City Terminal",
                                    departureDate = "2026-05-14",
                                    departureTime = "03:00",
                                    departureTimeZone = "America/New_York",
                                    arrivalDate = "2026-05-14",
                                    arrivalTime = "03:45",
                                    arrivalTimeZone = "America/New_York",
                                    departureLocation = Location("Jamaica Station", "Queens"),
                                    arrivalLocation = Location("Atlantic Terminal", "Brooklyn"),
                                ),
                            ),
                        ),
                    )
                }.body<TransportMutationResponse>()
                assertFalse(transportRes.transport.showOnItinerary)
                assertEquals(2, transportRes.transport.segments.size)
                val seg1Id = transportRes.transport.segments[0].id
                val seg2Id = transportRes.transport.segments[1].id
                rev = transportRes.snapshot.trip.revision

                // 4. Multi-event booking linking stop + stay + transport, plus a ticket bound to segment 1.
                val multiBookingSnap = client.post("$base/bookings") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteBookingRequest(
                            expectedRevision = rev,
                            title = "Full Package",
                            category = BookingCategory.TRANSPORT,
                            stopIds = listOf(visitRes.stop.id),
                            stayIds = listOf(stayRes.stay.id),
                            transportIds = listOf(transportRes.transport.id),
                            referenceCode = "PKG-999",
                        ),
                    )
                }.body<TripSnapshot>()
                val pkgBooking = multiBookingSnap.bookings.first { it.referenceCode == "PKG-999" }
                assertEquals(listOf(visitRes.stop.id), pkgBooking.stopIds)
                assertEquals(listOf(stayRes.stay.id), pkgBooking.stayIds)
                assertEquals(listOf(transportRes.transport.id), pkgBooking.transportIds)
                rev = multiBookingSnap.trip.revision

                val legacyBookingUpdate = client.put("$base/bookings/${pkgBooking.id}") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteBookingRequest(
                            expectedRevision = rev,
                            title = "Full Package",
                            category = BookingCategory.TRANSPORT,
                            stopIds = pkgBooking.stopIds,
                            referenceCode = "PKG-999",
                        ),
                    )
                }.body<TripSnapshot>()
                assertEquals(pkgBooking.stayIds, legacyBookingUpdate.bookings.first { it.id == pkgBooking.id }.stayIds)
                assertEquals(pkgBooking.transportIds, legacyBookingUpdate.bookings.first { it.id == pkgBooking.id }.transportIds)
                rev = legacyBookingUpdate.trip.revision

                // Attach ticket bound specifically to segment 1.
                val ticketSnap = client.post("$base/bookings/${pkgBooking.id}/tickets") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteTicketRequest(
                            expectedRevision = rev,
                            label = "Outbound boarding pass",
                            holderIds = listOf(ownerLogin.user.id),
                            recipientIds = emptyList(),
                            url = "https://tap.example.com/bp",
                            relevance = TicketRelevance(transportSegmentId = seg1Id),
                        ),
                    )
                }.body<TripSnapshot>()
                rev = ticketSnap.trip.revision

                val ticketBeforeLegacyEdit = client.get("$base/tickets") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TicketListResponse>().tickets.single()
                val legacyTicketUpdate = client.put("$base/tickets/${ticketBeforeLegacyEdit.id}") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteTicketRequest(
                            expectedRevision = rev,
                            label = ticketBeforeLegacyEdit.label,
                            holderIds = ticketBeforeLegacyEdit.holderIds,
                            recipientIds = ticketBeforeLegacyEdit.recipientIds,
                            relevance = TicketRelevance(),
                        ),
                    )
                }.body<TripSnapshot>()
                rev = legacyTicketUpdate.trip.revision

                // Update transport keeping seg1Id and changing showOnItinerary=true; verify ticket still references seg1Id!
                val updatedTransport = client.put("$base/transports/${transportRes.transport.id}") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteTransportRequest(
                            expectedRevision = rev,
                            title = "Lisbon to New York (Updated)",
                            mode = TransportMode.PLANE,
                            showOnItinerary = true,
                            segments = listOf(
                                WriteTransportSegmentRequest(
                                    id = seg1Id,
                                    carrier = "TAP Air Portugal",
                                    serviceNumber = "TP 209",
                                    departureDate = "2026-05-13",
                                    departureTime = "22:30",
                                    departureTimeZone = "Europe/Lisbon",
                                    arrivalDate = "2026-05-14",
                                    arrivalTime = "01:45",
                                    arrivalTimeZone = "America/New_York",
                                ),
                                WriteTransportSegmentRequest(
                                    id = seg2Id,
                                    mode = TransportMode.TRAIN,
                                    departureDate = "2026-05-14",
                                ),
                            ),
                        ),
                    )
                }.body<TransportMutationResponse>()
                assertTrue(updatedTransport.transport.showOnItinerary)
                rev = updatedTransport.snapshot.trip.revision

                val ticketsAfterEdit = client.get("$base/tickets") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TicketListResponse>().tickets
                assertEquals(seg1Id, ticketsAfterEdit.single().transportSegmentId)
                assertEquals(transportRes.transport.id, ticketsAfterEdit.single().transportId)

                // 5. Day origin override preserves day title/notes and vice versa.
                val dayTitleSnap = client.put("$base/days/2026-05-15") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(WriteDayRequest(expectedRevision = rev, title = "Brooklyn Day", notes = "Walk the bridge"))
                }.body<TripSnapshot>()
                rev = dayTitleSnap.trip.revision

                val originSetSnap = client.put("$base/days/2026-05-15/origin") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        WriteDayOriginRequest(
                            expectedRevision = rev,
                            origin = DayOrigin(
                                mode = DayOriginMode.CUSTOM,
                                location = Location("Brooklyn Roasters", "25 Jay St", 40.7033, -73.9866),
                            ),
                        ),
                    )
                }.body<TripSnapshot>()
                val day15 = originSetSnap.days.first { it.date == "2026-05-15" }
                assertEquals("Brooklyn Day", day15.title)
                assertEquals("Walk the bridge", day15.notes)
                assertEquals(DayOriginMode.CUSTOM, day15.origin?.mode)
                assertEquals("Brooklyn Roasters", day15.origin?.location?.name)
                rev = originSetSnap.trip.revision

                // Editing day title without origin field preserves origin!
                val dayTitleEditSnap = client.put("$base/days/2026-05-15") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(WriteDayRequest(expectedRevision = rev, title = "DUMBO & Brooklyn", notes = "Walk the bridge"))
                }.body<TripSnapshot>()
                assertEquals(DayOriginMode.CUSTOM, dayTitleEditSnap.days.first { it.date == "2026-05-15" }.origin?.mode)
                rev = dayTitleEditSnap.trip.revision

                for (endpoint in listOf("stay:${stayRes.stay.id}", "arrival:$seg1Id")) {
                    val saved = client.put("$base/travel-legs") {
                        header(HttpHeaders.Authorization, ownerBearer)
                        contentType(ContentType.Application.Json)
                        setBody(WriteTravelLegPreferenceRequest(rev, endpoint, "stop:${visitRes.stop.id}", TravelLegMode.DRIVING))
                    }.body<TripSnapshot>()
                    rev = saved.trip.revision
                }

                // 6. Deleting stay and transport removes links but preserves confirmations and tickets!
                val afterDelStay = client.delete("$base/stays/${stayRes.stay.id}?expectedRevision=$rev") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TripSnapshot>()
                assertTrue(afterDelStay.stays.none { it.id == stayRes.stay.id })
                assertNotNull(afterDelStay.bookings.firstOrNull { it.id == stayBooking.id })
                assertTrue(afterDelStay.bookings.first { it.id == stayBooking.id }.stayIds.isEmpty())
                assertEquals("arrival:$seg1Id", afterDelStay.travelLegPreferences.single().fromEndpoint)
                rev = afterDelStay.trip.revision

                val afterDelTransport = client.delete("$base/transports/${transportRes.transport.id}?expectedRevision=$rev") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TripSnapshot>()
                assertTrue(afterDelTransport.transports.isEmpty())
                assertTrue(afterDelTransport.travelLegPreferences.isEmpty())
                val survivedPkg = afterDelTransport.bookings.first { it.id == pkgBooking.id }
                assertTrue(survivedPkg.transportIds.isEmpty())
                assertEquals(listOf(visitRes.stop.id), survivedPkg.stopIds)
                // Ticket survived transport deletion with transport_id/segment_id safely cleared.
                val ticketsAfterDel = client.get("$base/tickets") {
                    header(HttpHeaders.Authorization, ownerBearer)
                }.body<TicketListResponse>().tickets
                assertEquals(1, ticketsAfterDel.size)
                assertNull(ticketsAfterDel.single().transportId)
                assertNull(ticketsAfterDel.single().transportSegmentId)

                // Legacy booking category wire value ("lodging") still accepted and normalized to "stay".
                val legacyBookingRes = client.post("$base/bookings") {
                    header(HttpHeaders.Authorization, ownerBearer)
                    contentType(ContentType.Application.Json)
                    setBody(
                        """{"expectedRevision":${afterDelTransport.trip.revision},"title":"Legacy Client Hotel","category":"lodging","stopIds":[]}""",
                    )
                }
                assertEquals(HttpStatusCode.OK, legacyBookingRes.status)
                val legacySnap = legacyBookingRes.body<TripSnapshot>()
                assertEquals(BookingCategory.STAY, legacySnap.bookings.first { it.title == "Legacy Client Hotel" }.category)
            }
        } finally {
            db.close()
        }
    }
}
