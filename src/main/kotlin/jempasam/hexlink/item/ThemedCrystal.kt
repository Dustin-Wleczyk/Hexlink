package jempasam.hexlink.item

import jempasam.hexlink.Hexlink
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.util.RandomSource
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.levelgen.RandomSupport
import java.util.function.Consumer

class ThemedCrystal(properties: Properties, internal val haunted: Boolean) : Item(properties), ScrollableSpirits {
    fun spirits(stack: ItemStack): List<SpiritKey> {
        stack.get(Hexlink.CRYSTAL_SPIRITS.get())?.let { return it }
        val legacy = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getListOrEmpty("spirits") ?: return emptyList()
        return legacy.asSequence().take(MAX_SPIRITS).mapNotNull { tag: Tag ->
            SpiritKey.STORAGE_CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(null)
        }.toList()
    }

    fun remaining(stack: ItemStack): Int = if (haunted) (stack.maxDamage - stack.damageValue).coerceAtLeast(0) else Int.MAX_VALUE

    fun visibleSpirits(stack: ItemStack, seconds: Long): List<SpiritKey> {
        val all = spirits(stack)
        if (!haunted || all.isEmpty()) return all
        return listOf(all[RandomSource.create(RandomSupport.mixStafford13(seconds)).nextInt(all.size)])
    }

    fun store(stack: ItemStack, type: SpiritKey) {
        val current = spirits(stack)
        if (current.isNotEmpty() && current.size < MAX_SPIRITS) stack.set(Hexlink.CRYSTAL_SPIRITS.get(), current + type)
    }

    fun withdraw(stack: ItemStack, quantity: Int) {
        if (!haunted) return
        val remaining = remaining(stack)
        if (quantity >= remaining) stack.shrink(1)
        else stack.damageValue += quantity
    }

    override fun rotateSpirits(stack: ItemStack, forward: Boolean) {
        val old = spirits(stack)
        if (old.size <= 1) return
        val updated = if (forward) old.drop(1) + old.first() else listOf(old.last()) + old.dropLast(1)
        stack.set(Hexlink.CRYSTAL_SPIRITS.get(), updated)
    }

    override fun getName(stack: ItemStack): Component =
        spirits(stack).firstOrNull()?.let { Component.translatable(descriptionId, it.name()) }
            ?: Component.translatable("$descriptionId.none")

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay,
        output: Consumer<Component>, flag: TooltipFlag) {
        for (spirit in spirits(stack)) output.accept(spirit.name())
    }

    companion object {
        const val MAX_SPIRITS = 1024
    }
}
