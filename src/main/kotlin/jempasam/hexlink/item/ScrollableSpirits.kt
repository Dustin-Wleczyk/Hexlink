package jempasam.hexlink.item

import net.minecraft.world.item.ItemStack

interface ScrollableSpirits {
    fun rotateSpirits(stack: ItemStack, forward: Boolean)
}
