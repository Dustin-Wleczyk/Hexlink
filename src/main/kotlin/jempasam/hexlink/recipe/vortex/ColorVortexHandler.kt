package jempasam.hexlink.recipe.vortex

import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import jempasam.hexlink.spirit.SpiritKey
import jempasam.hexlink.spirit.ColorSpirit
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.PlacementInfo
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeBookCategories
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.Level
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.registries.DeferredRegister

class ColorVortexHandler(val catalyzer: List<SpiritKey>, val output: List<SpiritKey>) : Recipe<SimpleVortexHandler.SpiritInput> {
    fun examples(): List<Pair<List<SpiritKey>, List<SpiritKey>>> = COLOR_EXAMPLES.map { (first, second) ->
        val input = catalyzer + listOf(SpiritKey.color(first), SpiritKey.color(second))
        input to checkNotNull(process(input)).second.take(HexVortexBlockEntity.CAPACITY)
    }

    internal fun process(queue: List<SpiritKey>): Pair<Int, List<SpiritKey>>? {
        val consumed = catalyzer.size + 2
        if (queue.size < consumed || queue.take(catalyzer.size) != catalyzer) return null
        val first = queue[catalyzer.size].rgb() ?: return null
        val second = queue[catalyzer.size + 1].rgb() ?: return null
        return consumed to (listOf(SpiritKey.color(ColorSpirit.mix(first, second))) + output)
    }

    override fun matches(input: SimpleVortexHandler.SpiritInput, level: Level) = process(input.spirits) != null
    override fun assemble(input: SimpleVortexHandler.SpiritInput): ItemStack =
        process(input.spirits)?.second?.first()?.let { Hexlink.SPIRIT.get().stackOf(it) } ?: ItemStack.EMPTY
    override fun getType() = TYPE.get()
    override fun getSerializer() = SERIALIZER.get()
    override fun showNotification() = false
    override fun group() = ""
    override fun isSpecial() = true
    override fun placementInfo() = PlacementInfo.NOT_PLACEABLE
    override fun recipeBookCategory() = RecipeBookCategories.CRAFTING_MISC

    companion object {
        private val COLOR_EXAMPLES = listOf(
            0xff0000 to 0x00ff00,
            0xff0000 to 0x0000ff,
            0xff0000 to 0x000000,
            0x0000ff to 0x00ff00,
        )
        private val CODEC = RecordCodecBuilder.mapCodec<ColorVortexHandler> { inst ->
            inst.group(
                SpiritKey.CODEC.listOf(0, 58).optionalFieldOf("catalyzer", emptyList()).forGetter { it.catalyzer },
                SpiritKey.CODEC.listOf(0, 60).optionalFieldOf("result", emptyList()).forGetter { it.output },
            ).apply(inst, ::ColorVortexHandler)
        }
        private val list: StreamCodec<RegistryFriendlyByteBuf, List<SpiritKey>> =
            SpiritKey.STREAM.apply(ByteBufCodecs.list(60)).cast()
        private val WIRE: StreamCodec<RegistryFriendlyByteBuf, ColorVortexHandler> = StreamCodec.composite(
            list, ColorVortexHandler::catalyzer, list, ColorVortexHandler::output, ::ColorVortexHandler,
        )
        private val types = DeferredRegister.create(Registries.RECIPE_TYPE, Hexlink.MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Hexlink.MOD_ID)
        @JvmField val TYPE = types.register("vortex_color") { -> RecipeType.simple<ColorVortexHandler>(Hexlink.id("vortex_color")) }
        private val SERIALIZER = serializers.register("color") { -> RecipeSerializer(CODEC, WIRE) }

        internal fun register(bus: IEventBus) {
            types.register(bus)
            serializers.register(bus)
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent -> event.sendRecipes(TYPE.get()) }
        }
    }
}
