package app.illuc.android.data.api

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IllucApiClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: IllucApiClient
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        client = IllucApiClient()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `updateTrip omits unchanged fields and explicitly sends null for cleared fields`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("ETag", "\"rev-2\"")
                .body(
                    """
                    {
                      "trip": {
                        "id": "trip-1",
                        "title": "Updated Title",
                        "description": null,
                        "startDate": "2026-10-10",
                        "endDate": "2026-10-15",
                        "homeTimeZone": "Europe/Lisbon",
                        "revision": 2,
                        "createdAt": "2026-10-01T10:00:00Z",
                        "updatedAt": "2026-10-02T10:00:00Z"
                      },
                      "days": [],
                      "snapshotVersion": 1,
                      "generatedAt": "2026-10-02T10:00:00Z"
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = client.updateTrip(
            serverUrl = baseUrl,
            token = "secret-token",
            tripId = "trip-1",
            payload = UpdateTripPayload(
                expectedRevision = 1,
                title = PatchValue.Set("Updated Title"),
                description = PatchValue.Clear,
                startDate = PatchValue.Unchanged,
            ),
        )

        assertTrue(result is ApiResult.Success)
        val recorded = server.takeRequest()
        assertEquals("PATCH", recorded.method)
        assertEquals("/api/v1/trips/trip-1", recorded.target)
        assertEquals("Bearer secret-token", recorded.headers["Authorization"])

        val bodyJson = Json.parseToJsonElement(recorded.body!!.utf8()).jsonObject
        assertEquals(1L, bodyJson["expectedRevision"]!!.jsonPrimitive.content.toLong())
        assertEquals("Updated Title", bodyJson["title"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, bodyJson["description"])
        assertFalse(bodyJson.containsKey("startDate"))
        assertFalse(bodyJson.containsKey("homeTimeZone"))
    }

    @Test
    fun `getTripSnapshot sends If-None-Match and handles 304 Not Modified`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(304)
                .addHeader("ETag", "\"rev-4\"")
                .build(),
        )

        val result = client.getTripSnapshot(
            serverUrl = baseUrl,
            token = "tok",
            tripId = "trip-42",
            ifNoneMatch = "\"rev-4\"",
        )

        assertTrue(result is ApiResult.Success)
        val fetch = (result as ApiResult.Success).data
        assertTrue(fetch is TripFetchResult.NotModified)
        val recorded = server.takeRequest()
        assertEquals("\"rev-4\"", recorded.headers["If-None-Match"])
    }

    @Test
    fun `parses 409 stale_revision conflict with expected and current revisions`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(409)
                .body(
                    """
                    {
                      "code": "stale_revision",
                      "message": "Trip was modified since revision 2 (current revision is 4).",
                      "expectedRevision": 2,
                      "currentRevision": 4
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = client.deleteStop(
            serverUrl = baseUrl,
            token = "tok",
            tripId = "trip-1",
            stopId = "stop-1",
            expectedRevision = 2,
        )

        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error
        assertTrue(err is ApiError.StaleRevision)
        val stale = err as ApiError.StaleRevision
        assertEquals(2L, stale.expectedRevision)
        assertEquals(4L, stale.currentRevision)

        val recorded = server.takeRequest()
        assertEquals("DELETE", recorded.method)
        assertEquals("/api/v1/trips/trip-1/stops/stop-1?expectedRevision=2", recorded.target)
        assertEquals("\"rev-2\"", recorded.headers["If-Match"])
    }

    @Test
    fun `parses 400 validation errors with per-field messages`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(400)
                .body(
                    """
                    {
                      "code": "validation_error",
                      "message": "Request validation failed.",
                      "fields": [
                        { "field": "title", "message": "Must not be blank." },
                        { "field": "start.timeZone", "message": "Unknown IANA time zone." }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = client.createTrip(
            serverUrl = baseUrl,
            token = "tok",
            requestDto = CreateTripRequestDto(title = ""),
        )

        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error as ApiError.Validation
        assertEquals("Must not be blank.", err.fieldErrors["title"])
        assertEquals("Unknown IANA time zone.", err.fieldErrors["start.timeZone"])
    }

    @Test
    fun `refuses cleartext login before sending credentials when debug local http is disabled`() = runTest {
        val strictClient = IllucApiClient(allowDebugLocalHttp = false)
        val result = strictClient.login(
            serverUrl = baseUrl,
            password = "super-secret-password",
            deviceName = "Pixel",
        )

        assertTrue(result is ApiResult.Failure)
        val err = (result as ApiResult.Failure).error
        assertTrue(err is ApiError.ConnectionFailed)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `refuses cleartext requests to non-loopback hosts even when debug local http is enabled`() = runTest {
        val debugClient = IllucApiClient(allowDebugLocalHttp = true)
        val result = debugClient.login(
            serverUrl = "http://192.168.1.42:8080",
            password = "super-secret-password",
            deviceName = "Pixel",
        )

        assertTrue(result is ApiResult.Failure)
        assertTrue((result as ApiResult.Failure).error is ApiError.ConnectionFailed)
        assertFalse(IllucApiClient.defaultOkHttpClient().followSslRedirects)
    }
}
