package jempasam.hexlink.recipe.vortex

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CookingFuel
import net.minecraft.world.item.crafting.PlacementInfo
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeBookCategories
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.registries.DeferredRegister

class BurningVortexHandler(
    val catalyzer: List<SpiritKey>,
    val output: List<SpiritKey>,
    val burningResult: SpiritKey,
    val multiplier: Float,
) : Recipe<SimpleVortexHandler.SpiritInput> {
    val ingredientCount: Int get() = catalyzer.size + 1

    private fun fuel(queue: List<SpiritKey>): ItemStack? {
        if (queue.size < ingredientCount || queue.subList(0, catalyzer.size) != catalyzer) return null
        return queue[catalyzer.size].item()?.defaultInstance?.takeIf { it.has(DataComponents.COOKING_FUEL) }
    }

    internal fun process(queue: List<SpiritKey>, vortex: HexVortexBlockEntity, level: ServerLevel): List<SpiritKey>? {
        val stack = fuel(queue) ?: return null
        val count = yieldFor(stack, vortex, level) ?: return null
        return List(count) { burningResult } + output
    }

    internal fun yieldFor(stack: ItemStack, vortex: HexVortexBlockEntity, level: ServerLevel): Int? {
        val ticks = ResolvableInt.getFromItem(stack, DataComponents.COOKING_FUEL,
            CookingFuel::burnTime, vortex.fuelContext(level, stack), 0)
        if (ticks <= 0) return null
        return ((ticks / 200) * multiplier).toInt().coerceIn(1, HexVortexBlockEntity.CAPACITY)
    }

    override fun matches(input: SimpleVortexHandler.SpiritInput, level: Level) = fuel(input.spirits) != null
    override fun assemble(input: SimpleVortexHandler.SpiritInput): ItemStack = Hexlink.SPIRIT.get().stackOf(burningResult)
    override fun getType() = TYPE.get()
    override fun getSerializer() = SERIALIZER.get()
    override fun showNotification() = false
    override fun group() = ""
    override fun isSpecial() = true
    override fun placementInfo() = PlacementInfo.NOT_PLACEABLE
    override fun recipeBookCategory() = RecipeBookCategories.CRAFTING_MISC

    companion object {
        private val CODEC = RecordCodecBuilder.mapCodec<BurningVortexHandler> { inst ->
            inst.group(
                SpiritKey.CODEC.listOf(0, 59).optionalFieldOf("catalyzer", emptyList()).forGetter { it.catalyzer },
                SpiritKey.CODEC.listOf(0, 60).optionalFieldOf("result", emptyList()).forGetter { it.output },
                SpiritKey.CODEC.fieldOf("burning_result").forGetter { it.burningResult },
                Codec.FLOAT.optionalFieldOf("multiplier", 1f).forGetter { it.multiplier },
            ).apply(inst, ::BurningVortexHandler)
        }
        private val list: StreamCodec<RegistryFriendlyByteBuf, List<SpiritKey>> =
            SpiritKey.STREAM.apply(ByteBufCodecs.list(60)).cast()
        private val WIRE: StreamCodec<RegistryFriendlyByteBuf, BurningVortexHandler> = StreamCodec.composite(
            list, BurningVortexHandler::catalyzer, list, BurningVortexHandler::output,
            SpiritKey.STREAM, BurningVortexHandler::burningResult,
            ByteBufCodecs.FLOAT, BurningVortexHandler::multiplier, ::BurningVortexHandler,
        )
        private val types = DeferredRegister.create(Registries.RECIPE_TYPE, Hexlink.MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Hexlink.MOD_ID)
        @JvmField val TYPE = types.register("vortex_burning") { -> RecipeType.simple<BurningVortexHandler>(Hexlink.id("vortex_burning")) }
        private val SERIALIZER = serializers.register("burning") { -> RecipeSerializer(CODEC, WIRE) }

        internal fun register(bus: IEventBus) {
            types.register(bus)
            serializers.register(bus)
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent -> event.sendRecipes(TYPE.get()) }
        }
    }
}
