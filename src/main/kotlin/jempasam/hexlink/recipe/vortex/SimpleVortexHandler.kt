package jempasam.hexlink.recipe.vortex

import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.PlacementInfo
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeBookCategories
import net.minecraft.world.item.crafting.RecipeInput
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.Level
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.registries.DeferredRegister

class SimpleVortexHandler(val input: List<SpiritKey>, val output: List<SpiritKey>) : Recipe<SimpleVortexHandler.SpiritInput> {
    fun accepts(queue: List<SpiritKey>): Boolean =
        queue.size >= input.size && queue.subList(0, input.size) == input

    override fun matches(input: SpiritInput, level: Level) = accepts(input.spirits)
    override fun assemble(input: SpiritInput): ItemStack =
        output.firstOrNull()?.let { Hexlink.SPIRIT.get().stackOf(it) } ?: ItemStack.EMPTY
    override fun getType() = TYPE.get()
    override fun getSerializer() = SERIALIZER.get()
    override fun showNotification() = false
    override fun group() = ""
    override fun isSpecial() = true
    override fun placementInfo() = PlacementInfo.NOT_PLACEABLE
    override fun recipeBookCategory() = RecipeBookCategories.CRAFTING_MISC

    class SpiritInput(val spirits: List<SpiritKey>) : RecipeInput {
        override fun getItem(slot: Int): ItemStack = Hexlink.SPIRIT.get().stackOf(spirits[slot])
        override fun size() = spirits.size
    }

    companion object {
        private val CODEC = RecordCodecBuilder.mapCodec<SimpleVortexHandler> { inst ->
            inst.group(
                SpiritKey.CODEC.listOf(1, 60).fieldOf("input").forGetter(SimpleVortexHandler::input),
                SpiritKey.CODEC.listOf(0, 60).fieldOf("result").forGetter(SimpleVortexHandler::output)
            ).apply(inst, ::SimpleVortexHandler)
        }
        private val list: StreamCodec<RegistryFriendlyByteBuf, List<SpiritKey>> =
            SpiritKey.STREAM.apply(ByteBufCodecs.list(60)).cast()
        private val WIRE: StreamCodec<RegistryFriendlyByteBuf, SimpleVortexHandler> = StreamCodec.composite(
            list, SimpleVortexHandler::input, list, SimpleVortexHandler::output, ::SimpleVortexHandler
        )

        private val types = DeferredRegister.create(Registries.RECIPE_TYPE, Hexlink.MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Hexlink.MOD_ID)
        @JvmField val TYPE = types.register("vortex") { -> RecipeType.simple<SimpleVortexHandler>(Hexlink.id("vortex")) }
        private val SERIALIZER = serializers.register("simple") { -> RecipeSerializer(CODEC, WIRE) }

        internal fun register(bus: IEventBus) {
            types.register(bus)
            serializers.register(bus)
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent -> event.sendRecipes(TYPE.get()) }
        }
    }
}
