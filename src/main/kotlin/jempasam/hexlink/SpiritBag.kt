package jempasam.hexlink

import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.NbtOps
import net.minecraft.network.chat.Component
import jempasam.hexlink.spirit.SpiritKey
import jempasam.hexlink.item.ScrollableSpirits
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.component.TooltipDisplay
import java.util.function.Consumer

class SpiritBag(properties: Properties, private val types: Int, private val capacity: Int) : Item(properties), ScrollableSpirits {
    private val legacyContents = SpiritCount.CODEC.sizeLimitedListOf(types)

    internal fun entries(stack: ItemStack): List<SpiritCount> = readableContents(stack).orEmpty()

    private fun readableContents(stack: ItemStack): List<SpiritCount>? {
        stack.get(Hexlink.souls.get())?.let { return it }
        val raw = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.get("souls") ?: return emptyList()
        val rows = legacyContents.parse(NbtOps.INSTANCE, raw).result().orElse(null) ?: return null
        return rows.takeIf { values ->
            values.all { it.count <= capacity } && values.map { it.spirit }.toSet().size == values.size
        }
    }

    internal fun count(stack: ItemStack, type: SpiritKey) =
        entries(stack).firstOrNull { it.spirit == type }?.count ?: 0

    internal fun space(stack: ItemStack, type: SpiritKey): Int {
        val contents = readableContents(stack) ?: return 0
        val existing = contents.firstOrNull { it.spirit == type }?.count ?: 0
        return if (existing == 0 && contents.size >= types) 0 else (capacity - existing).coerceAtLeast(0)
    }

    internal fun adjust(stack: ItemStack, type: SpiritKey, amount: Int) {
        val updated = readableContents(stack)?.toMutableList() ?: return
        val index = updated.indexOfFirst { it.spirit == type }
        val count = (updated.getOrNull(index)?.count ?: 0) + amount
        if (index >= 0) {
            if (count == 0) updated.removeAt(index) else updated[index] = SpiritCount(type, count)
        } else if (count > 0) updated.add(SpiritCount(type, count))

        storeContents(stack, updated.toList())
    }

    override fun rotateSpirits(stack: ItemStack, forward: Boolean) {
        val old = entries(stack)
        if (old.size <= 1) return
        val updated = if (forward) old.drop(1) + old.first() else listOf(old.last()) + old.dropLast(1)
        storeContents(stack, updated)
    }

    private fun storeContents(stack: ItemStack, contents: List<SpiritCount>) {
        val native = Hexlink.souls.get()
        val original = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()
        val hasOriginal = original?.contains("souls") == true
        val keepOriginal = hasOriginal && stack.has(native)
        if (hasOriginal && !keepOriginal && original != null) {
            original.remove("souls")
            if (original.isEmpty) stack.remove(DataComponents.CUSTOM_DATA)
            else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(original))
        }
        if (contents.isEmpty() && !keepOriginal) stack.remove(native)
        else stack.set(native, contents)
    }

    override fun getName(stack: ItemStack): Component {
        val spirit = entries(stack).lastOrNull()
        if (spirit == null) return Component.translatable(descriptionId + ".none")
        return Component.translatable(descriptionId, spirit.spirit.name())
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay,
        output: Consumer<Component>, flag: TooltipFlag) {
        for (entry in entries(stack)) {
            output.accept(entry.spirit.name().copy()
                .append(" (").append(entry.count.toString()).append(")"))
        }
    }

    override fun isBarVisible(stack: ItemStack) = entries(stack).size in 1 until types
    override fun getBarWidth(stack: ItemStack) = entries(stack).size * 13 / types
}
