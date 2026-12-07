package dev.yorozuya.app.core.places

import dev.yorozuya.app.core.cloud.CloudMapProfileDto
import dev.yorozuya.app.core.security.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class PlaceRepositoryTest {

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
    fun `map config store keeps api key in secret store and respects local default`() {
        val dir = createTempDirectory("map_store_test").toFile()
        try {
            val file = File(dir, "map_providers.json")
            val secrets = FakeSecretStore()
            val store = MapProviderConfigStore(file, secrets)

            val local = store.upsertLocalProfile(
                name = "My Places",
                providerType = MapProviderType.GOOGLE_PLACES_NEW,
                fieldTier = PlaceFieldTier.PRO,
                fallbackToOsm = true,
                rawApiKey = "test-placeholder-secret",
                isDefault = true,
            )
            assertTrue(local.secretRef.startsWith("ks:map_"))
            assertFalse(file.readText().contains("test-placeholder-secret"))
            assertEquals("test-placeholder-secret", store.resolveApiKey(local))

            val synced = store.syncCloudManagedMapProviders(
                listOf(
                    CloudMapProfileDto(
                        cloudProfileId = "cloud-1",
                        name = "Cloud Places",
                        apiKey = "cloud-placeholder-secret",
                        isDefault = true,
                    ),
                ),
            )
            assertEquals(1, synced)
            val active = store.resolveActiveProfile()
            assertNotNull(active)
            assertEquals(local.id, active?.id)

            store.clearCloudManagedMapProviders()
            assertNull(secrets.getSecret("ks:map_cloud_cloud1"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
