package jempasam.hexlink.entity.block

import jempasam.hexlink.SpiritCount
import jempasam.hexlink.block.SpiritContainerBlock
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

class BigTabletBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(SpiritContainerBlock.BIG_TABLET_ENTITY.get(), pos, state) {
    private data class Run(val spirit: SpiritKey?, var amount: Int, val unrecognized: CompoundTag? = null)

    private val content = mutableListOf<Run>()

    internal fun remaining() = (CAPACITY - content.sumOf(Run::amount)).coerceAtLeast(0)

    internal fun count(spirit: SpiritKey) = content.sumOf { if (it.spirit == spirit) it.amount else 0 }

    internal fun spirits(): List<SpiritCount> {
        val counts = linkedMapOf<SpiritKey, Int>()
        for (run in content) run.spirit?.let { counts.merge(it, run.amount, Int::plus) }
        return counts.map { (key, amount) -> SpiritCount(key, amount) }
    }

    internal fun last(): SpiritKey? = content.lastOrNull { it.spirit != null }?.spirit

    internal fun adjust(spirit: SpiritKey, amount: Int) {
        if (amount > 0) {
            check(amount <= remaining())
            val previous = content.lastOrNull()
            if (previous?.spirit == spirit) previous.amount += amount else content.add(Run(spirit, amount))
        } else {
            var needed = -amount
            check(needed <= count(spirit))
            val order = content.asReversed().listIterator()
            while (needed > 0 && order.hasNext()) {
                val run = order.next()
                if (run.spirit != spirit) continue
                val removed = minOf(needed, run.amount)
                needed -= removed
                run.amount -= removed
                if (run.amount == 0) order.remove()
            }
        }
        setChanged()
        level?.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.store("content", CONTENT, content.map { run ->
            run.unrecognized?.copy() ?: CompoundTag().apply {
                put("spirit", SpiritKey.CODEC.encodeStart(NbtOps.INSTANCE, run.spirit!!).getOrThrow())
                putInt("count", run.amount)
            }
        })
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        content.clear()
        for (tag in input.read("content", CONTENT).orElse(emptyList())) {
            val amount = tag.getIntOr("count", 1).coerceIn(1, CAPACITY)
            val known = SpiritKey.CODEC.parse(NbtOps.INSTANCE, tag.getCompoundOrEmpty("spirit")).result().orElse(null)
            if (known == null || amount > remaining()) {
                // Unrecognized old spirit forms retain their original payload and occupy available space.
                content.add(Run(null, minOf(amount, remaining()), tag.copy()))
            } else {
                content.add(Run(known, amount))
            }
        }
    }

    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider) = saveWithoutMetadata(registries)

    companion object {
        private const val CAPACITY = 1000
        private val CONTENT = CompoundTag.CODEC.listOf()
    }
}
