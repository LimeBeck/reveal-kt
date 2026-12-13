import dev.limebeck.revealkt.core.RevealKt
import dev.limebeck.revealkt.server.ConfigurationDto
import dev.limebeck.revealkt.server.configurationJsonMapper
import kotlin.test.Test
import kotlin.test.assertEquals

class SerializationTest {
    @Test
    fun `Default configuration survives a JSON round trip`() {
        val configuration = ConfigurationDto(RevealKt.Configuration())
        val json = configurationJsonMapper.encodeToString(configuration)
        assertEquals(configuration, configurationJsonMapper.decodeFromString<ConfigurationDto>(json))
    }
}
