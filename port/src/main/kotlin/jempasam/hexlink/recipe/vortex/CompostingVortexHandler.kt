package jempasam.hexlink.recipe.vortex

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.component.DataComponents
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
import net.minecraft.world.level.storage.loot.providers.number.ints.ConstantValue
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProvider
import net.minecraft.world.level.storage.loot.providers.number.ints.NumberDispatcher
import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt
import net.minecraft.world.level.storage.loot.providers.number.ints.WeightedListValue
import kotlin.math.ceil
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.registries.DeferredRegister

class CompostingVortexHandler(
    val catalyzer: List<SpiritKey>,
    val output: List<SpiritKey>,
    val compostingResult: SpiritKey,
    val multiplier: Float,
) : Recipe<SimpleVortexHandler.SpiritInput> {
    private fun input(queue: List<SpiritKey>): ItemStack? {
        if (queue.size <= catalyzer.size || queue.take(catalyzer.size) != catalyzer) return null
        return queue[catalyzer.size].item()?.defaultInstance?.takeIf { it.has(DataComponents.COMPOSTABLE) }
    }

    internal fun process(queue: List<SpiritKey>, level: ServerLevel): Pair<Int, List<SpiritKey>>? {
        val input = input(queue) ?: return null
        val count = requiredFor(input, level) ?: return null
        val consumed = catalyzer.size + count.toLong()
        if (consumed > queue.size ||
            queue.subList(catalyzer.size, consumed.toInt()).any { it.item() != input.item }) return null
        return consumed.toInt() to (listOf(compostingResult) + output)
    }

    internal fun requiredFor(stack: ItemStack, level: ServerLevel): Int? {
        val layers = stack.get(DataComponents.COMPOSTABLE)?.layers() ?: return null
        val expected = when (layers) {
            is ResolvableInt.Constant -> layers.value.toFloat()
            is ResolvableInt.Reference -> level.server.reloadableRegistries().lookup().get(layers.key).orElse(null)
                ?.value()?.let(::expectedLayers)
            else -> null
        }?.takeIf { it.isFinite() && it > 0 } ?: return null
        return ceil(1f / expected * 7).toInt()
    }

    override fun matches(input: SimpleVortexHandler.SpiritInput, level: Level): Boolean =
        level is ServerLevel && process(input.spirits, level) != null
    override fun assemble(input: SimpleVortexHandler.SpiritInput): ItemStack =
        Hexlink.SPIRIT.get().stackOf(compostingResult)
    override fun getType() = TYPE.get()
    override fun getSerializer() = SERIALIZER.get()
    override fun showNotification() = false
    override fun group() = ""
    override fun isSpecial() = true
    override fun placementInfo() = PlacementInfo.NOT_PLACEABLE
    override fun recipeBookCategory() = RecipeBookCategories.CRAFTING_MISC

    companion object {
        private fun expectedLayers(provider: ContextIntProvider): Float? {
            // The first layer gets a guaranteed bonus in vanilla. The original Vortex uses the ordinary chance.
            val ordinary = if (provider is NumberDispatcher) provider.defaultValue.value() else provider
            return when (ordinary) {
                is ConstantValue -> ordinary.value.toFloat()
                is WeightedListValue -> {
                    val entries = ordinary.distribution.unwrap()
                    var total = 0L
                    var layers = 0L
                    for (entry in entries) {
                        val value = entry.value.value() as? ConstantValue ?: return null
                        total += entry.weight
                        layers += value.value.toLong() * entry.weight
                    }
                    if (total > 0) layers.toFloat() / total else null
                }
                else -> null
            }
        }

        private val CODEC = RecordCodecBuilder.mapCodec<CompostingVortexHandler> { inst ->
            inst.group(
                SpiritKey.CODEC.listOf(0, 59).optionalFieldOf("catalyzer", emptyList()).forGetter { it.catalyzer },
                SpiritKey.CODEC.listOf(0, 60).optionalFieldOf("result", emptyList()).forGetter { it.output },
                SpiritKey.CODEC.fieldOf("composting_result").forGetter { it.compostingResult },
                Codec.FLOAT.optionalFieldOf("multiplier", 1f).forGetter { it.multiplier },
            ).apply(inst, ::CompostingVortexHandler)
        }
        private val list: StreamCodec<RegistryFriendlyByteBuf, List<SpiritKey>> =
            SpiritKey.STREAM.apply(ByteBufCodecs.list(60)).cast()
        private val WIRE: StreamCodec<RegistryFriendlyByteBuf, CompostingVortexHandler> = StreamCodec.composite(
            list, CompostingVortexHandler::catalyzer, list, CompostingVortexHandler::output,
            SpiritKey.STREAM, CompostingVortexHandler::compostingResult,
            ByteBufCodecs.FLOAT, CompostingVortexHandler::multiplier, ::CompostingVortexHandler,
        )
        private val types = DeferredRegister.create(Registries.RECIPE_TYPE, Hexlink.MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Hexlink.MOD_ID)
        @JvmField val TYPE = types.register("vortex_composting") { -> RecipeType.simple<CompostingVortexHandler>(Hexlink.id("vortex_composting")) }
        private val SERIALIZER = serializers.register("composting") { -> RecipeSerializer(CODEC, WIRE) }

        internal fun register(bus: IEventBus) {
            types.register(bus)
            serializers.register(bus)
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent -> event.sendRecipes(TYPE.get()) }
        }
    }
}
