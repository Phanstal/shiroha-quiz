package com.fufu.quiz.ai

import java.net.InetAddress
import java.net.ServerSocket
import org.junit.Assert.*
import org.junit.Test

class AiEndpointPolicyTest {
    @Test fun normalizesLocalPrivateAndPublicHttpEndpoints() {
        assertEquals("http://127.0.0.1:11434/v1/chat/completions", AiEndpointPolicy.endpoint("http://127.0.0.1:11434/").toString())
        assertEquals("http://192.168.1.2/v1/chat/completions", AiEndpointPolicy.endpoint("http://192.168.1.2/v1/").toString())
        assertEquals("http://api.example.com/v1/chat/completions", AiEndpointPolicy.endpoint("http://api.example.com/v1/").toString())
        assertEquals("http://8.8.8.8:8080/v1/chat/completions", AiEndpointPolicy.endpoint("http://8.8.8.8:8080/v1").toString())
        assertEquals("http://api.example.com/v1/chat/completions", AiEndpointPolicy.endpoint("http://api.example.com").toString())
        assertEquals("http://api.example.com/chat/completions", AiEndpointPolicy.endpoint("http://api.example.com/chat/completions/").toString())
        assertEquals("http://[2001:4860:4860::8888]/v1/chat/completions", AiEndpointPolicy.endpoint("http://[2001:4860:4860::8888]/v1").toString())
        assertEquals("https://api.deepseek.com/chat/completions", AiEndpointPolicy.endpoint("https://api.deepseek.com").toString())
        assertEquals("https://api.openai.com/v1/chat/completions", AiEndpointPolicy.endpoint("https://api.openai.com/v1/chat/completions/").toString())
    }

    @Test fun rejectsInvalidAddressesAndEmbeddedCredentials() {
        listOf(
            "",
            "not-a-url",
            "ftp://localhost",
            "http://0.0.0.0",
            "http://[::]",
            "https://user:pass@example.com",
            "http://user@example.com/v1",
            "https://example.com/?key=secret",
            "http://example.com/v1#fragment"
        ).forEach {
            assertThrows(it, IllegalStateException::class.java) { AiEndpointPolicy.endpoint(it) }
        }
    }

    @Test fun httpKeyIsOptionalButHttpsKeyIsRequired() {
        assertTrue(AiEndpointPolicy.isConfigured("http://api.example.com/v1", "", "model"))
        assertTrue(AiEndpointPolicy.isConfigured("http://8.8.8.8:8080/v1", "", "model"))
        assertFalse(AiEndpointPolicy.isConfigured("https://api.example.com/v1", "", "model"))
        assertTrue(AiEndpointPolicy.isConfigured("https://api.example.com/v1", "key", "model"))
        assertFalse(AiEndpointPolicy.isConfigured("http://api.example.com/v1", "", " "))
        val http = AiEndpointPolicy.endpoint("http://api.example.com/v1")
        assertNull(AiEndpointPolicy.request(http, " ").build().header("Authorization"))
        assertEquals("Bearer test-key", AiEndpointPolicy.request(http, "test-key").build().header("Authorization"))
        val https = AiEndpointPolicy.endpoint("https://api.example.com/v1")
        assertEquals("Bearer test-key", AiEndpointPolicy.request(https, "test-key").build().header("Authorization"))
    }

    @Test fun realHttpConnectionDoesNotFollowRedirect() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val worker = Thread {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { /* consume request headers */ }
                    socket.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: http://8.8.8.8/\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
            }.apply { isDaemon = true; start() }
            val url = AiEndpointPolicy.endpoint("http://127.0.0.1:${server.localPort}")
            val client = AiEndpointPolicy.client(5000)
            assertFalse(client.followRedirects)
            assertFalse(client.followSslRedirects)
            client.newCall(AiEndpointPolicy.request(url, "test-key").build()).execute().use { assertEquals(302, it.code) }
            worker.join(5000)
            assertFalse(worker.isAlive)
        }
    }
}
