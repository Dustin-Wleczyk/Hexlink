package jempasam.hexlink.recipe.vortex

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.PlacementInfo
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeBookCategories
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.Level
import net.minecraft.world.item.crafting.SingleRecipeInput
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.registries.DeferredRegister

class SmeltingVortexHandler(
    val catalyzer: List<SpiritKey>,
    val output: List<SpiritKey>,
    val multiplier: Float,
) : Recipe<SimpleVortexHandler.SpiritInput> {
    internal fun process(queue: List<SpiritKey>, level: ServerLevel): Pair<Int, List<SpiritKey>>? {
        if (queue.size <= catalyzer.size || queue.take(catalyzer.size) != catalyzer) return null
        val stack = queue[catalyzer.size].item()?.defaultInstance ?: return null
        val input = SingleRecipeInput(stack)
        val recipe = level.recipeAccess().getRecipeFor(RecipeType.SMELTING, input, level).orElse(null) ?: return null
        val smelted = recipe.value().assemble(input)
        if (smelted.isEmpty) return null
        val spirit = SpiritKey.ofItem(smelted.item)
        val count = minOf(1, (smelted.count * multiplier).toInt()).coerceAtLeast(0)
        return (catalyzer.size + 1) to (List(count) { spirit } + output)
    }

    override fun matches(input: SimpleVortexHandler.SpiritInput, level: Level): Boolean =
        level is ServerLevel && process(input.spirits, level) != null
    override fun assemble(input: SimpleVortexHandler.SpiritInput): ItemStack = ItemStack.EMPTY
    override fun getType() = TYPE.get()
    override fun getSerializer() = SERIALIZER.get()
    override fun showNotification() = false
    override fun group() = ""
    override fun isSpecial() = true
    override fun placementInfo() = PlacementInfo.NOT_PLACEABLE
    override fun recipeBookCategory() = RecipeBookCategories.CRAFTING_MISC

    companion object {
        private val CODEC = RecordCodecBuilder.mapCodec<SmeltingVortexHandler> { inst ->
            inst.group(
                SpiritKey.CODEC.listOf(0, 59).optionalFieldOf("catalyzer", emptyList()).forGetter { it.catalyzer },
                SpiritKey.CODEC.listOf(0, 60).optionalFieldOf("result", emptyList()).forGetter { it.output },
                Codec.FLOAT.optionalFieldOf("multiplier", 1f).forGetter { it.multiplier },
            ).apply(inst, ::SmeltingVortexHandler)
        }
        private val list: StreamCodec<RegistryFriendlyByteBuf, List<SpiritKey>> =
            SpiritKey.STREAM.apply(ByteBufCodecs.list(60)).cast()
        private val WIRE: StreamCodec<RegistryFriendlyByteBuf, SmeltingVortexHandler> = StreamCodec.composite(
            list, SmeltingVortexHandler::catalyzer, list, SmeltingVortexHandler::output,
            ByteBufCodecs.FLOAT, SmeltingVortexHandler::multiplier, ::SmeltingVortexHandler,
        )
        private val types = DeferredRegister.create(Registries.RECIPE_TYPE, Hexlink.MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Hexlink.MOD_ID)
        @JvmField val TYPE = types.register("vortex_smelting") { -> RecipeType.simple<SmeltingVortexHandler>(Hexlink.id("vortex_smelting")) }
        private val SERIALIZER = serializers.register("smelting") { -> RecipeSerializer(CODEC, WIRE) }

        internal fun register(bus: IEventBus) {
            types.register(bus)
            serializers.register(bus)
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent ->
                event.sendRecipes(TYPE.get(), RecipeType.SMELTING)
            }
        }
    }
}
