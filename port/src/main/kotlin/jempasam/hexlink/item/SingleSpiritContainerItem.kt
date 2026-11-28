package jempasam.hexlink.item

import jempasam.hexlink.Hexlink
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

class SingleSpiritContainerItem(properties: Properties) : Item(properties) {
    fun spirit(stack: ItemStack): SpiritKey? = stack.get(Hexlink.SPIRIT_VALUE.get())

    fun type(stack: ItemStack): Identifier? = spirit(stack)?.takeIf { it.family == SpiritKey.Family.ENTITY }?.value

    fun stackOf(spirit: Identifier): ItemStack = stackOf(SpiritKey.entity(spirit))

    fun stackOf(spirit: SpiritKey): ItemStack = ItemStack(this).also {
        it.set(Hexlink.SPIRIT_VALUE.get(), spirit)
    }

    override fun getName(stack: ItemStack): Component {
        val spirit = spirit(stack) ?: return Component.translatable(descriptionId + ".none")
        return Component.translatable(descriptionId, spirit.name())
    }
}
