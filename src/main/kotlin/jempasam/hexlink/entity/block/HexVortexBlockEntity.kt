package jempasam.hexlink.entity.block

import com.mojang.serialization.Codec
import com.mojang.serialization.Dynamic

import jempasam.hexlink.SpiritCount
import jempasam.hexlink.block.SpiritContainerBlock
import jempasam.hexlink.recipe.vortex.BurningVortexHandler
import jempasam.hexlink.recipe.vortex.CompostingVortexHandler
import jempasam.hexlink.recipe.vortex.ColorVortexHandler
import jempasam.hexlink.recipe.vortex.SmeltingVortexHandler
import jempasam.hexlink.recipe.vortex.PatternVortexHandler
import jempasam.hexlink.recipe.vortex.SimpleVortexHandler
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.Tag
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.level.storage.loot.LootContext
import net.minecraft.world.level.storage.loot.LootParams
import net.minecraft.world.level.storage.loot.parameters.LootContextParams
import net.minecraft.util.context.ContextKeySet
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.loot.NeoForgeLootContextParams
import java.util.Optional

class HexVortexBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(SpiritContainerBlock.VORTEX_ENTITY.get(), pos, state) {

    private val input = mutableListOf<SpiritKey>()
    private val output = mutableListOf<SpiritKey>()
    private var loading = 0
    private var age = -40
    private var archivedQueues: ArchivedQueues? = null

    internal fun remaining() = if (archivedQueues == null) CAPACITY - input.size - output.size else 0
    internal fun count(spirit: SpiritKey) = input.count { it == spirit } + output.count { it == spirit }

    internal fun spirits(): List<SpiritCount> =
        (input + output).groupingBy { it }.eachCount().map { SpiritCount(it.key, it.value) }

    internal fun last(): SpiritKey? = output.lastOrNull() ?: input.lastOrNull()

    internal fun adjust(spirit: SpiritKey, amount: Int) {
        if (amount > 0) {
            check(amount <= remaining())
            repeat(amount) { input.add(spirit) }
            loading = 0
        } else {
            check(-amount <= count(spirit))
            repeat(-amount) { if (!removeNewest(output, spirit)) removeNewest(input, spirit) }
        }
        age = 0
        updated()
    }

    private fun removeNewest(queue: MutableList<SpiritKey>, spirit: SpiritKey): Boolean {
        val index = queue.indexOfLast { it == spirit }
        if (index < 0) return false
        queue.removeAt(index)
        return true
    }

    internal fun tick(level: ServerLevel, pos: BlockPos) {
        if (archivedQueues != null) return
        age++
        loading++
        if (age > 1200) {
            level.removeBlock(pos, false)
            return
        }
        if (loading > 20) {
            loading = 0
            val queue = input + output
            val recipes = level.recipeAccess().recipeMap()
            val burning = recipes.byType(BurningVortexHandler.TYPE.get()).firstNotNullOfOrNull { entry ->
                val recipe = entry.value()
                recipe.process(queue, this, level)?.let { recipe.ingredientCount to it }
            }
            val matched = burning
                ?: recipes.byType(CompostingVortexHandler.TYPE.get()).firstNotNullOfOrNull { it.value().process(queue, level) }
                ?: recipes.byType(SmeltingVortexHandler.TYPE.get()).firstNotNullOfOrNull { it.value().process(queue, level) }
                ?: recipes.byType(ColorVortexHandler.TYPE.get()).firstNotNullOfOrNull { it.value().process(queue) }
                ?: recipes.byType(PatternVortexHandler.TYPE.get()).firstNotNullOfOrNull { it.value().process(queue, level) }
                ?: recipes.byType(SimpleVortexHandler.TYPE.get())
                .firstOrNull { it.value().accepts(queue) }?.value()?.let { it.input.size to it.output }
            if (matched != null) {
                val (consumed, result) = matched
                val fromInput = minOf(consumed, input.size)
                input.subList(0, fromInput).clear()
                output.subList(0, consumed - fromInput).clear()
                output.addAll(result.take(remaining()))
                age = 0
                updated()
            }
            if (input.isEmpty() && output.isEmpty()) level.removeBlock(pos, false)
        }
        setChanged()
    }

    internal fun fuelContext(level: ServerLevel, stack: ItemStack): LootContext {
        val params = LootParams.Builder(level)
            .withParameter(LootContextParams.BLOCK_STATE, blockState)
            .withParameter(LootContextParams.BLOCK_ENTITY, this)
            .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(blockPos))
            .withParameter(NeoForgeLootContextParams.QUERIED_STACK, stack)
            .create(FUEL_CONTEXT)
        return LootContext.Builder(params).create(Optional.empty())
    }

    private fun updated() {
        setChanged()
        val current = level ?: return
        current.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putInt("loading", loading)
        output.putInt("age", age)
        val archived = archivedQueues
        if (archived == null) {
            output.store("input", SPIRITS, input)
            output.store("output", SPIRITS, this.output)
        } else {
            archived.input?.let { output.store("input", RAW_TAG, it) }
            archived.output?.let { output.store("output", RAW_TAG, it) }
        }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        loading = input.getIntOr("loading", 0).coerceIn(0, 20)
        age = input.getIntOr("age", -40).coerceIn(-40, 1200)
        this.input.clear()
        output.clear()
        val storedInput = input.read("input", RAW_TAG).orElse(null)
        val storedOutput = input.read("output", RAW_TAG).orElse(null)
        val parsedInput = readQueue(storedInput)
        val parsedOutput = readQueue(storedOutput)
        if (parsedInput == null || parsedOutput == null || parsedInput.size + parsedOutput.size > CAPACITY) {
            // Keep both queues in their original form. Processing one without the other could change the recipe.
            archivedQueues = ArchivedQueues(storedInput, storedOutput)
            return
        }
        archivedQueues = null
        this.input.addAll(parsedInput)
        output.addAll(parsedOutput)
    }

    private fun readQueue(raw: Tag?): List<SpiritKey>? {
        if (raw == null) return emptyList()
        SPIRITS.parse(NbtOps.INSTANCE, raw).result().orElse(null)?.let { return it }
        val runs = RUNS.parse(NbtOps.INSTANCE, raw).result().orElse(null) ?: return null
        if (runs.sumOf { it.count } > CAPACITY) return null
        return runs.flatMap { run -> List(run.count) { run.spirit } }
    }

    private data class ArchivedQueues(val input: Tag?, val output: Tag?)

    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
    override fun getUpdateTag(registries: HolderLookup.Provider) = saveWithoutMetadata(registries)

    companion object {
        internal const val CAPACITY = 60
        private val FUEL_CONTEXT = ContextKeySet.Builder()
            .required(LootContextParams.BLOCK_STATE)
            .required(LootContextParams.BLOCK_ENTITY)
            .required(LootContextParams.ORIGIN)
            .required(NeoForgeLootContextParams.QUERIED_STACK)
            .build()
        private val SPIRITS = SpiritKey.STORAGE_CODEC.sizeLimitedListOf(CAPACITY)
        private val RUNS = SpiritCount.CODEC.sizeLimitedListOf(CAPACITY)
        private val RAW_TAG: Codec<Tag> = Codec.PASSTHROUGH.xmap(
            { it.convert(NbtOps.INSTANCE).value },
            { Dynamic(NbtOps.INSTANCE, it) },
        )
    }
}
