package jempasam.hexlink.item.functionnality

import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.casting.iota.ListIota
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.neoforged.neoforge.server.ServerLifecycleHooks

/** Item extension for programs stored as a list of native, typed iotas. */
interface SpellHolderItem {
    fun getSpellNbt(stack: ItemStack): ListTag?

    fun setSpellNbt(stack: ItemStack, list: ListTag)

    fun hasSpell(stack: ItemStack): Boolean = getSpellNbt(stack) != null

    fun getSpell(stack: ItemStack, level: ServerLevel): List<Iota> =
        getSpellNbt(stack)?.let { decodeSpell(it, level.registryAccess()) }.orEmpty()

    fun setSpell(stack: ItemStack, spell: List<Iota>) {
        val registries = ServerLifecycleHooks.getCurrentServer()?.registryAccess()
        val stored = encodeSpell(spell, registries) ?: throw IllegalArgumentException("Spell cannot be serialized")
        setSpellNbt(stack, stored)
    }

    fun appendSpellTooltip(stack: ItemStack, world: Level?, tooltip: MutableList<Component>, context: Item.TooltipContext) {
        val stored = getSpellNbt(stack) ?: return
        val spell = decodeSpell(stored, world?.registryAccess() ?: context.registries())
        tooltip.add(spell?.let { ListIota(it).display() } ?: IotaType.brokenIota())
    }
}

private val spellCodec = IotaType.TYPED_CODEC.listOf()

internal fun encodeSpell(spell: List<Iota>, registries: HolderLookup.Provider?): ListTag? {
    if (IotaType.isTooLargeToSerialize(spell)) return null
    val ops = registries?.createSerializationContext(NbtOps.INSTANCE) ?: NbtOps.INSTANCE
    return spellCodec.encodeStart(ops, spell).result().orElse(null) as? ListTag
}

private fun decodeSpell(stored: ListTag, registries: HolderLookup.Provider?): List<Iota>? {
    val ops = registries?.createSerializationContext(NbtOps.INSTANCE) ?: NbtOps.INSTANCE
    return spellCodec.parse(ops, stored).result().orElse(null)
}
