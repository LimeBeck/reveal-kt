import dev.limebeck.revealkt.dsl.AssetLoader
import dev.limebeck.revealkt.dsl.RevealKtBuilder
import dev.limebeck.revealkt.elements.slides.RegularSlide
import dev.limebeck.revealkt.elements.slides.SlideOptions
import dev.limebeck.revealkt.scripts.RevealKtScriptLoader.LoadResult
import kotlin.test.Test
import kotlin.test.assertEquals

/** Look up the JVM descriptors used by clients compiled before the new default arguments. */
class JvmCompatibilityTest {
    @Test
    fun `1_2 constructors and copy methods remain callable`() {
        val string = String::class.java
        val list = List::class.java
        val marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker")
        val loader = AssetLoader::class.java.getConstructor(string).newInstance("assets")
        assertEquals("assets", loader.assetPath)

        val slide = RegularSlide::class.java
        val original = slide.getConstructor(string, Boolean::class.java, list, marker)
            .newInstance("id", false, emptyList<Any>(), null)
        assertEquals(SlideOptions(), original.options)
        slide.getConstructor(string, Boolean::class.java, list, Int::class.java, marker)
        slide.getMethod("copy-FEgjbgI", string, Boolean::class.java, list)
        val copy = slide.getMethod(
            "copy-FEgjbgI\$default", slide, string, Boolean::class.java, list, Int::class.java, Any::class.java
        )
        assertEquals(original, copy.invoke(null, original, null, true, null, 7, null))

        for ((type, parameter) in listOf(
            LoadResult.Success::class.java to RevealKtBuilder::class.java,
            LoadResult.Error::class.java to list,
        )) {
            type.getConstructor(parameter)
            type.getMethod("copy", parameter)
            type.getMethod("copy\$default", type, parameter, Int::class.java, Any::class.java)
        }
    }
}
