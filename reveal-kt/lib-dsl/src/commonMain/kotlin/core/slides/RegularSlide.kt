package dev.limebeck.revealkt.elements.slides

import dev.limebeck.revealkt.core.RevealKtElement
import dev.limebeck.revealkt.utils.ID
import dev.limebeck.revealkt.utils.UuidGenerator
import dev.limebeck.revealkt.utils.conditionalAttribute
import kotlinx.html.HtmlBlockTag
import kotlinx.html.section

data class RegularSlide(
    override val id: ID = UuidGenerator.generateId(),
    val autoanimate: Boolean,
    val elements: List<RevealKtElement>,
    val options: SlideOptions = SlideOptions(),
) : Slide {
    // Keep the constructor and copy (including default arguments) used by 1.2 JVM clients.
    @Deprecated("Binary compatibility with 1.2", level = DeprecationLevel.HIDDEN)
    constructor(
        id: ID = UuidGenerator.generateId(),
        autoanimate: Boolean,
        elements: List<RevealKtElement>,
    ) : this(id, autoanimate, elements, SlideOptions())

    @Deprecated("Binary compatibility with 1.2", level = DeprecationLevel.HIDDEN)
    fun copy(
        id: ID = this.id,
        autoanimate: Boolean = this.autoanimate,
        elements: List<RevealKtElement> = this.elements,
    ) = RegularSlide(id, autoanimate, elements, options)

    override fun render(tag: HtmlBlockTag) = with(tag) {
        section {
            conditionalAttribute("data-auto-animate", ::autoanimate)
            renderSlideOptions(options)
            for (element in elements) {
                element.render(this)
            }
        }
    }
}
