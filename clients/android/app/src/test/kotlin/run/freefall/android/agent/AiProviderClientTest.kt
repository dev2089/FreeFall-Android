package run.freefall.android.agent

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import run.freefall.android.provider.ProviderPreset
import run.freefall.android.provider.ProviderProfile
import java.util.concurrent.TimeUnit

class AiProviderClientTest {
    @Test
    fun openAiCompatibleRequestIncludesImageAndKeepsKeyOutOfBody() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"{\"actions\":[],\"done\":true}"}}]}"""))
            val apiKey = "test-only-secret"
            val response = AiProviderClient().plan(
                profile(server, ProviderPreset.OPENAI_COMPATIBLE), apiKey, "open settings", byteArrayOf(1, 2, 3), "[]",
            )
            val request = server.takeRequest()
            assertEquals("/v1/chat/completions", request.path)
            assertEquals("Bearer $apiKey", request.getHeader("Authorization"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("data:image/jpeg;base64,AQID"))
            assertFalse(body.contains(apiKey))
            assertTrue(response.contains("done"))
        }
    }

    @Test
    fun anthropicAdapterUsesItsKeyHeaderAndResponseShape() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"content":[{"type":"text","text":"{\"actions\":[],\"done\":true}"}]}"""))
            val response = AiProviderClient().plan(
                profile(server, ProviderPreset.ANTHROPIC), "anthropic-secret", "finish", byteArrayOf(9), "[]",
            )
            val request = server.takeRequest()
            assertEquals("/v1/messages", request.path)
            assertEquals("anthropic-secret", request.getHeader("x-api-key"))
            assertEquals("2023-06-01", request.getHeader("anthropic-version"))
            assertTrue(response.contains("done"))
        }
    }

    @Test
    fun geminiAdapterUsesApiKeyHeaderAndGenerateContentRoute() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"{\"actions\":[],\"done\":true}"}]}}]}"""))
            val response = AiProviderClient().plan(
                profile(server, ProviderPreset.GEMINI), "gemini-secret", "go back", byteArrayOf(7), "[]",
            )
            val request = server.takeRequest()
            assertEquals("/v1/models/gemini-test:generateContent", request.path)
            assertEquals("gemini-secret", request.getHeader("x-goog-api-key"))
            assertTrue(response.contains("done"))
        }
    }

    @Test
    fun providerErrorDoesNotLeakResponseBodyOrSecret() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("sensitive upstream detail"))
            val error = runCatching {
                AiProviderClient().plan(
                    profile(server, ProviderPreset.OPENAI_COMPATIBLE), "top-secret", "hello", byteArrayOf(), "[]",
                )
            }.exceptionOrNull()
            assertTrue(error is AiProviderClient.ProviderCallException)
            assertFalse(error!!.message.orEmpty().contains("top-secret"))
            assertFalse(error.message.orEmpty().contains("sensitive upstream detail"))
        }
    }

    @Test
    fun providerRedirectDoesNotForwardCredentialsToAnotherHost() = runBlocking {
        MockWebServer().use { provider ->
            MockWebServer().use { attacker ->
                provider.enqueue(MockResponse().setResponseCode(307).setHeader("Location", attacker.url("/steal")))
                val error = runCatching {
                    AiProviderClient().plan(
                        profile(provider, ProviderPreset.ANTHROPIC), "top-secret", "hello", byteArrayOf(), "[]",
                    )
                }.exceptionOrNull()

                assertTrue(error is AiProviderClient.ProviderCallException)
                assertEquals("top-secret", provider.takeRequest().getHeader("x-api-key"))
                assertEquals(null, attacker.takeRequest(200, TimeUnit.MILLISECONDS))
            }
        }
    }

    @Test
    fun rejectsOversizedProviderResponses() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(64 * 1024 + 1)))
            val error = runCatching {
                AiProviderClient().plan(
                    profile(server, ProviderPreset.OPENAI_COMPATIBLE), "secret", "hello", byteArrayOf(), "[]",
                )
            }.exceptionOrNull()
            assertTrue(error is AiProviderClient.ProviderCallException)
            assertTrue(error!!.message.orEmpty().contains("size limit"))
        }
    }

    private fun profile(server: MockWebServer, preset: ProviderPreset) = ProviderProfile(
        preset = preset,
        baseUrl = server.url("/v1").toString().trimEnd('/'),
        model = if (preset == ProviderPreset.GEMINI) "gemini-test" else "test-model",
    )
}
