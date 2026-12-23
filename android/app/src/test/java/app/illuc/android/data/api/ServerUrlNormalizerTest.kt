package app.illuc.android.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlNormalizerTest {
    @Test
    fun `always defaults schemeless hosts to https including loopback and lan ips`() {
        assertEquals(
            ServerUrlValidation.Valid("https://trips.example.com"),
            ServerUrlNormalizer.normalize("  trips.example.com///  ", allowDebugLocalHttp = false),
        )
        assertEquals(
            ServerUrlValidation.Valid("https://localhost:8080"),
            ServerUrlNormalizer.normalize("localhost:8080", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("https://10.0.2.2:8080"),
            ServerUrlNormalizer.normalize("10.0.2.2:8080/", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("https://127.0.0.1:8080"),
            ServerUrlNormalizer.normalize("127.0.0.1:8080", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("https://192.168.1.42:8080/illuc"),
            ServerUrlNormalizer.normalize("192.168.1.42:8080/illuc/", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("https://[::1]:8080"),
            ServerUrlNormalizer.normalize("[::1]:8080", allowDebugLocalHttp = true),
        )
    }

    @Test
    fun `release policy rejects all http urls including loopback and emulator`() {
        assertTrue(ServerUrlNormalizer.normalize("http://trips.example.com", allowDebugLocalHttp = false) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://192.168.1.42:8080", allowDebugLocalHttp = false) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://localhost:8080", allowDebugLocalHttp = false) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://127.0.0.1:8080", allowDebugLocalHttp = false) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://10.0.2.2:8080", allowDebugLocalHttp = false) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://[::1]:8080", allowDebugLocalHttp = false) is ServerUrlValidation.Invalid)
    }

    @Test
    fun `debug policy allows explicit http only for loopback and emulator hosts`() {
        assertEquals(
            ServerUrlValidation.Valid("http://localhost:8080"),
            ServerUrlNormalizer.normalize("http://localhost:8080/", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("http://127.0.0.1:8080"),
            ServerUrlNormalizer.normalize("http://127.0.0.1:8080", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("http://10.0.2.2:8080/illuc"),
            ServerUrlNormalizer.normalize("http://10.0.2.2:8080/illuc/", allowDebugLocalHttp = true),
        )
        assertEquals(
            ServerUrlValidation.Valid("http://[::1]:8080"),
            ServerUrlNormalizer.normalize("http://[::1]:8080", allowDebugLocalHttp = true),
        )

        // Remote, LAN, and lookalike hosts must still use HTTPS even in debug builds
        assertTrue(ServerUrlNormalizer.normalize("http://trips.example.com", allowDebugLocalHttp = true) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://my-home-server.local:8080", allowDebugLocalHttp = true) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://192.168.1.42:8080", allowDebugLocalHttp = true) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://10.0.0.5:8080", allowDebugLocalHttp = true) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://localhost.evil.com:8080", allowDebugLocalHttp = true) is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("http://10.0.2.2.evil.com:8080", allowDebugLocalHttp = true) is ServerUrlValidation.Invalid)
    }

    @Test
    fun `preserves https scheme, lowercase host, custom port, and path`() {
        assertEquals(
            ServerUrlValidation.Valid("https://nas.home.arpa:8443/travel"),
            ServerUrlNormalizer.normalize("HTTPS://NAS.Home.Arpa:8443/travel/", allowDebugLocalHttp = false),
        )
    }

    @Test
    fun `rejects invalid urls, embedded credentials, query strings, and unsupported schemes`() {
        assertTrue(ServerUrlNormalizer.normalize("") is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("ftp://example.com") is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("https://user:pass@example.com") is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("https://example.com?foo=bar") is ServerUrlValidation.Invalid)
        assertTrue(ServerUrlNormalizer.normalize("https://example.com/path with spaces") is ServerUrlValidation.Invalid)
    }
}
