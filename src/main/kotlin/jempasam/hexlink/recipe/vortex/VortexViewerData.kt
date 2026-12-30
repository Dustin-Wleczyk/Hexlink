package jempasam.hexlink.recipe.vortex

import jempasam.hexlink.Hexlink
import jempasam.hexlink.block.SpiritContainerBlock
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.Connection
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.registration.NetworkRegistry
import java.lang.ref.WeakReference

data class VortexViewerData(val examples: List<Example>) : CustomPacketPayload {
    data class Example(val handler: Identifier, val count: Int, val choices: List<SpiritKey>) {
        companion object {
            val STREAM: StreamCodec<RegistryFriendlyByteBuf, Example> = StreamCodec.composite(
                Identifier.STREAM_CODEC, Example::handler,
                ByteBufCodecs.VAR_INT, Example::count,
                SpiritKey.STREAM.apply(ByteBufCodecs.list(4096)), Example::choices,
                ::Example,
            )
        }
    }

    override fun type() = TYPE

    companion object {
        @JvmField val TYPE = CustomPacketPayload.Type<VortexViewerData>(Hexlink.id("vortex_viewer_data"))
        @JvmField val STREAM: StreamCodec<RegistryFriendlyByteBuf, VortexViewerData> =
            Example.STREAM.apply(ByteBufCodecs.list(4096)).map(::VortexViewerData, VortexViewerData::examples)

        @Volatile
        private var received: Pair<WeakReference<Connection>, VortexViewerData>? = null

        internal fun register(bus: IEventBus) {
            bus.addListener { event: RegisterPayloadHandlersEvent ->
                event.registrar("1").optional().playToClient(TYPE, STREAM) { data, context ->
                    received = WeakReference(context.connection()) to data
                }
            }
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent ->
                val viewers = event.relevantPlayers.filter { player -> NetworkRegistry.hasChannel(player.connection, TYPE.id()) }.toList()
                if (viewers.isNotEmpty()) {
                    val data = collect(event.playerList.server.overworld())
                    viewers.forEach { player -> PacketDistributor.sendToPlayer(player, data) }
                }
            }
        }

        fun current(connection: Connection): List<Example> =
            received?.takeIf { it.first.get() === connection }?.second?.examples.orEmpty()

        @JvmStatic
        fun collect(level: ServerLevel): VortexViewerData {
            val recipes = level.recipeAccess().recipeMap()
            val vortex = HexVortexBlockEntity(BlockPos.ZERO, SpiritContainerBlock.VORTEX.get().defaultBlockState())
            val stacks = BuiltInRegistries.ITEM.stream().filter { it.isEnabled(level.enabledFeatures()) }
                .map { it.defaultInstance }.toList()
            val fuels = stacks.filter { it.has(DataComponents.COOKING_FUEL) }
            val compostables = stacks.filter { it.has(DataComponents.COMPOSTABLE) }
            val examples = buildList {
                for (row in recipes.byType(BurningVortexHandler.TYPE.get())) {
                    val handler = row.value()
                    addAll(group(row.id().identifier(), fuels) { stack -> handler.yieldFor(stack, vortex, level) })
                }
                for (row in recipes.byType(CompostingVortexHandler.TYPE.get())) {
                    val handler = row.value()
                    addAll(group(row.id().identifier(), compostables) { stack ->
                        handler.requiredFor(stack, level)?.takeIf { it <= HexVortexBlockEntity.CAPACITY - handler.catalyzer.size }
                    })
                }
            }
            return VortexViewerData(examples)
        }

        private fun group(id: Identifier, stacks: List<ItemStack>, countFor: (ItemStack) -> Int?): List<Example> =
            stacks.mapNotNull { stack -> countFor(stack)?.let { it to SpiritKey.ofItem(stack.item) } }
                .groupBy({ it.first }, { it.second }).toSortedMap().flatMap { (count, choices) ->
                    choices.distinct().chunked(4096).map { Example(id, count, it) }
                }
    }
}
