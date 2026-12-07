package dev.yorozuya.app.core.search

import dev.yorozuya.app.core.cloud.CloudWebSearchProfileDto
import dev.yorozuya.app.core.security.SecretStore
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class WebSearchRepositoryTest {

    private class FakeSecretStore : SecretStore {
        private val map = mutableMapOf<String, String>()
        override fun putSecret(secretRef: String, plainSecret: String) {
            map[secretRef] = plainSecret
        }
        override fun getSecret(secretRef: String): String? = map[secretRef]
        override fun deleteSecret(secretRef: String) {
            map.remove(secretRef)
        }
        override fun hasSecret(secretRef: String): Boolean = map.containsKey(secretRef)
    }

    @Test
    fun `web search config store keeps api key in secret store and respects local default`() {
        val dir = createTempDirectory("web_search_store_test").toFile()
        try {
            val file = File(dir, "web_search_providers.json")
            val secrets = FakeSecretStore()
            val store = WebSearchConfigStore(file, secrets)

            val local = store.upsertLocalProfile(
                name = "My Brave",
                resultCount = 6,
                rawApiKey = "bsa-local-placeholder",
                isDefault = true,
            )
            assertTrue(local.secretRef.startsWith("ks:ws_"))
            assertFalse(file.readText().contains("bsa-local-placeholder"))
            assertEquals("bsa-local-placeholder", store.resolveApiKey(local))

            val synced = store.syncCloudManagedWebSearchProviders(
                listOf(
                    CloudWebSearchProfileDto(
                        cloudProfileId = "cloud-ws-1",
                        name = "Cloud Brave",
                        resultCount = 5,
                        apiKey = "bsa-cloud-placeholder",
                        isDefault = true,
                    ),
                ),
            )
            assertEquals(1, synced)
            val active = store.resolveActiveProfile()
            assertNotNull(active)
            assertEquals(local.id, active?.id)

            store.clearCloudManagedWebSearchProviders()
            assertEquals(1, store.getProfiles().size)
            assertNull(secrets.getSecret("ks:ws_cloud_cloudws1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `brave search client parses results and repository caches queries`() = runBlocking {
        val dir = createTempDirectory("web_search_repo_test").toFile()
        try {
            val store = WebSearchConfigStore(File(dir, "ws.json"), FakeSecretStore())
            store.upsertLocalProfile(
                name = "Test Brave",
                resultCount = 3,
                rawApiKey = "bsa-test-token",
                isDefault = true,
            )

            var networkCalls = 0
            val fakeClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    networkCalls++
                    val req = chain.request()
                    assertEquals("bsa-test-token", req.header("X-Subscription-Token"))
                    assertEquals("Tokyo", req.url.queryParameter("q"))
                    assertEquals("3", req.url.queryParameter("count"))
                    val body = """
                        {
                          "web": {
                            "results": [
                              {
                                "title": "Tokyo Official Guide",
                                "url": "https://example.jp/tokyo",
                                "description": "Travel info for Tokyo."
                              }
                            ]
                          }
                        }
                    """.trimIndent()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                .build()

            val repo = WebSearchRepository(store, BraveSearchClient(httpClient = fakeClient))
            val first = repo.search("Tokyo")
            assertFalse(first.fromCache)
            assertEquals(1, first.results.size)
            assertEquals("Tokyo Official Guide", first.results.first().title)
            assertEquals("https://example.jp/tokyo", first.results.first().url)

            val second = repo.search("Tokyo")
            assertTrue(second.fromCache)
            assertEquals(1, networkCalls)
        } finally {
            dir.deleteRecursively()
        }
    }
}
