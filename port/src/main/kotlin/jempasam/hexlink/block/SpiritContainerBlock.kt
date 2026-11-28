package jempasam.hexlink.block

import jempasam.hexlink.Hexlink
import jempasam.hexlink.entity.block.BigTabletBlockEntity
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.shapes.CollisionContext
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.registries.DeferredRegister
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredBlock
import java.util.function.Supplier

internal class SpiritContainerBlock(properties: Properties) : BaseEntityBlock(properties) {
    override fun newBlockEntity(pos: BlockPos, state: BlockState) = HexVortexBlockEntity(pos, state)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext) =
        SHAPE

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level is ServerLevel) createTickerHelper(type, VORTEX_ENTITY.get()) { world, pos, _, vortex ->
            if (world is ServerLevel) vortex.tick(world, pos)
        } else null

    companion object {
        private val SHAPE = Block.box(1.6, 0.0, 1.6, 14.4, 16.0, 14.4)
        private val blocks = DeferredRegister.createBlocks(Hexlink.MOD_ID)
        private val entities = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Hexlink.MOD_ID)
        val VORTEX: DeferredBlock<SpiritContainerBlock> = blocks.registerBlock("vortex", ::SpiritContainerBlock, Supplier {
            Properties.of().noOcclusion().noLootTable().lightLevel { 6 }.emissiveRendering { true }.sound(SoundType.AMETHYST)
        })
        val VORTEX_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<HexVortexBlockEntity>> = entities.register("hex_vortex") { ->
            BlockEntityType(BlockEntityType.BlockEntitySupplier(::HexVortexBlockEntity), VORTEX.get())
        }

        val BIG_TABLET: DeferredBlock<BigTabletBlock> = blocks.registerBlock("big_tablet", ::BigTabletBlock, Supplier {
            Properties.of().noOcclusion().noLootTable().sound(SoundType.STONE)
        })
        val BIG_TABLET_ENTITY: DeferredHolder<BlockEntityType<*>, BlockEntityType<BigTabletBlockEntity>> =
            entities.register("big_tablet", Supplier {
                BlockEntityType(BlockEntityType.BlockEntitySupplier(::BigTabletBlockEntity), BIG_TABLET.get())
            })

        fun register(bus: IEventBus) {
            blocks.register(bus)
            entities.register(bus)
        }
    }
}
