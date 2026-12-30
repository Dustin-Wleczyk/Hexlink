package jempasam.hexlink.spirit

import net.minecraft.core.Holder
import net.minecraft.core.component.DataComponents
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantment
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.item.enchantment.ItemEnchantments

internal object EnchantmentSpirit {
    fun find(stack: ItemStack, id: Identifier) =
        EnchantmentHelper.getEnchantmentsForCrafting(stack).keySet().any { it.id() == id }

    fun extract(stack: ItemStack): Extraction? {
        val enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack)
        val first = enchantments.entrySet().firstOrNull() ?: return null
        val id = first.key.id() ?: return null
        val units = units(first.intValue)
        return Extraction(SpiritKey(SpiritKey.Family.ENCHANTMENT, id), units) { count ->
            val remainingLevel = Integer.SIZE - Integer.numberOfLeadingZeros(units - count)
            val next = ItemEnchantments.Mutable(enchantments)
            next.set(first.key, remainingLevel)
            val updated = next.toImmutable()
            if (updated.isEmpty && stack.`is`(Items.ENCHANTED_BOOK)) {
                stack.transmuteCopy(Items.BOOK).also { it.remove(DataComponents.STORED_ENCHANTMENTS) }
            } else stack.copy().also { EnchantmentHelper.setEnchantments(it, updated) }
        }
    }

    fun prepare(stack: ItemStack, enchantment: Holder<Enchantment>, count: Int): Manifestation? {
        if (stack.isEmpty) return null
        val isBook = stack.`is`(Items.BOOK) || stack.`is`(Items.ENCHANTED_BOOK)
        if (isBook && stack.count != 1 || !isBook && !enchantment.value().isSupportedItem(stack)) return null
        val enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack)
        val level = minOf(Integer.SIZE - Integer.numberOfLeadingZeros(count), enchantment.value().maxLevel)
        if (level <= enchantments.getLevel(enchantment) ||
            enchantments.keySet().any { it != enchantment && !Enchantment.areCompatible(enchantment, it) }) return null

        val result = if (stack.`is`(Items.BOOK)) stack.transmuteCopy(Items.ENCHANTED_BOOK) else stack.copy()
        val next = ItemEnchantments.Mutable(enchantments)
        next.set(enchantment, level)
        EnchantmentHelper.setEnchantments(result, next.toImmutable())
        return Manifestation(units(level), result)
    }

    private fun units(level: Int) = 1 shl (level - 1).coerceIn(0, 30)
    private fun Holder<Enchantment>.id() = unwrapKey().orElse(null)?.identifier()

    data class Extraction(val key: SpiritKey, val count: Int, val consumed: (Int) -> ItemStack)
    data class Manifestation(val count: Int, val result: ItemStack)
}
