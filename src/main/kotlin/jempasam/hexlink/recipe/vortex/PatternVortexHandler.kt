package jempasam.hexlink.recipe.vortex

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import jempasam.hexlink.Hexlink
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.PlacementInfo
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeBookCategories
import net.minecraft.world.item.crafting.RecipeMap
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.item.crafting.display.RecipeDisplay
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay
import net.minecraft.world.item.crafting.display.SlotDisplay
import net.minecraft.world.item.crafting.display.SlotDisplayContext
import net.minecraft.world.level.Level
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.OnDatapackSyncEvent
import net.neoforged.neoforge.registries.DeferredRegister

/** The original catalyst and slot binding over the active native crafting registry. */
class PatternVortexHandler private constructor(
    private val catalyzer: List<SpiritKey>,
    private val output: List<SpiritKey>,
    private val pattern: List<List<Slot>>,
    private val useDurability: Boolean,
    private val multiplier: Float,
) : Recipe<SimpleVortexHandler.SpiritInput> {
    private val slots = pattern.flatten()
    private val ingredientCount = slots.filterIsInstance<Slot.Input>().maxOfOrNull { it.index + 1 } ?: 0
    private val bindingGroups by lazy {
        val groups = mutableListOf<List<IndexedValue<Slot.Input>>>()
        for ((position, slot) in slots.withIndex()) {
            if (slot !is Slot.Input) continue
            val related = groups.filter { group -> group.any { it.value.index == slot.index || it.value.material == slot.material } }
            groups.removeAll(related.toSet())
            groups.add(related.flatten() + IndexedValue(position, slot))
        }
        groups
    }

    internal fun process(queue: List<SpiritKey>, level: ServerLevel): Pair<Int, List<SpiritKey>>? {
        val consumed = catalyzer.size + ingredientCount
        if (queue.size < consumed || queue.take(catalyzer.size) != catalyzer) return null

        // The upstream matcher requires the entire post-catalyst queue to carry item or block spirits.
        val items = queue.drop(catalyzer.size).map { it.item() ?: return null }
        val input = craftingInput(items) ?: return null
        val recipe = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).orElse(null) ?: return null
        return consumed to (craftedSpirits(recipe.value().assemble(input)) ?: return null)
    }

    private fun craftingInput(items: List<Item>): CraftingInput? {
        val materials = arrayOfNulls<Item>(9)
        val stacks = slots.map { slot ->
            when (slot) {
                is Slot.Input -> {
                    val item = items[slot.index]
                    val bound = materials[slot.material]
                    if (bound != null && bound != item) return null
                    materials[slot.material] = item
                    item.defaultInstance
                }
                is Slot.Fixed -> slot.stack.withCount(1).create()
                Slot.Empty -> ItemStack.EMPTY
            }
        }
        return CraftingInput.ofPositioned(pattern.first().size, pattern.size, stacks).input()
    }

    private fun craftedSpirits(crafted: ItemStack): List<SpiritKey>? {
        if (crafted.isEmpty) return null

        val count = maxOf(1, (crafted.count * multiplier).toInt()).toLong()
        val durability = if (useDurability) maxOf(1, crafted.maxDamage) else 1
        val produced = (count * durability).coerceAtMost(HexVortexBlockEntity.CAPACITY.toLong()).toInt()
        val spirit = SpiritKey.ofItem(crafted.item)
        return List(produced) { spirit } + output
    }

    data class Example(val recipeId: Identifier, val input: List<SpiritKey>, val output: List<SpiritKey>)

    fun examples(recipes: RecipeMap, level: Level): Sequence<Example> {
        val context = SlotDisplayContext.fromLevel(level)
        return recipes.byType(RecipeType.CRAFTING).asSequence().mapNotNull { row ->
            row.value().display().asSequence().mapNotNull displayLoop@ { display ->
                val ingredients = displaySlots(display) ?: return@displayLoop null
                val items = exampleItems(ingredients.map { slot -> slot.resolveForStacks(context) }) ?: return@displayLoop null
                val input = craftingInput(items) ?: return@displayLoop null
                val actual = recipes.getRecipesFor(RecipeType.CRAFTING, input, level).findFirst().orElse(null)
                if (actual?.id() != row.id()) return@displayLoop null
                val result = craftedSpirits(actual.value().assemble(input)) ?: return@displayLoop null
                Example(actual.id().identifier(), catalyzer + items.map(SpiritKey::ofItem), result.take(HexVortexBlockEntity.CAPACITY))
            }.firstOrNull()
        }
    }

    private fun displaySlots(display: RecipeDisplay): List<SlotDisplay>? = when (display) {
        is ShapedCraftingRecipeDisplay ->
            display.ingredients().takeIf { display.width() == pattern.first().size && display.height() == pattern.size }
        is ShapelessCraftingRecipeDisplay ->
            display.ingredients().takeIf { it.size <= slots.size }?.let { it + List(slots.size - it.size) { SlotDisplay.Empty.INSTANCE } }
        else -> null
    }

    private fun exampleItems(choices: List<List<ItemStack>>): List<Item>? {
        for ((position, slot) in slots.withIndex()) {
            val allowed = choices[position]
            if (slot == Slot.Empty && allowed.any { !it.isEmpty }) return null
            if (slot is Slot.Fixed && allowed.none { it.item == slot.stack.create().item }) return null
        }
        val inputs = arrayOfNulls<Item>(ingredientCount)
        for (group in bindingGroups) {
            val allowed = group.map { entry -> choices[entry.index].filterNot(ItemStack::isEmpty).map(ItemStack::getItem).toSet() }
            val item = allowed.reduce { left, right -> left intersect right }.firstOrNull() ?: return null
            for (entry in group) inputs[entry.value.index] = item
        }
        // Unused input indices still need a concrete item spirit to fill the consumed queue.
        val fallback = inputs.firstNotNullOfOrNull { it }
        return inputs.map { it ?: fallback ?: return null }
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

    private sealed interface Slot {
        data class Input(val index: Int, val material: Int) : Slot
        data class Fixed(val stack: ItemStackTemplate) : Slot
        data object Empty : Slot
    }

    companion object {
        private val inputSlot = RecordCodecBuilder.create<Slot.Input> { inst ->
            inst.group(
                Codec.intRange(0, 8).fieldOf("input").forGetter(Slot.Input::index),
                Codec.intRange(0, 8).optionalFieldOf("mat", 0).forGetter(Slot.Input::material),
            ).apply(inst) { index, material -> Slot.Input(index, material) }
        }
        private val emptySlot = Codec.unboundedMap(Codec.STRING, Codec.PASSTHROUGH).comapFlatMap(
            { fields ->
                if (fields.isEmpty()) DataResult.success(Slot.Empty)
                else DataResult.error { "A pattern slot needs an input index, an item stack, or an empty object" }
            },
            { emptyMap() },
        )
        private val slot: Codec<Slot> = Codec.either(inputSlot, Codec.either(ItemStackTemplate.CODEC, emptySlot)).xmap(
            { value -> value.map({ it }, { slot -> slot.map({ Slot.Fixed(it) }, { it }) }) },
            { value ->
                when (value) {
                    is Slot.Input -> Either.left(value)
                    is Slot.Fixed -> Either.right(Either.left(value.stack))
                    Slot.Empty -> Either.right(Either.right(Slot.Empty))
                }
            },
        )
        private val grid = slot.listOf(1, 3).listOf(1, 3).validate { rows ->
            if (rows.all { it.size == rows.first().size }) DataResult.success(rows)
            else DataResult.error { "Pattern Vortex grid must be rectangular" }
        }
        private val multiplierCodec = Codec.FLOAT.validate { factor ->
            if (factor.isFinite()) DataResult.success(factor)
            else DataResult.error { "Pattern Vortex multiplier must be finite" }
        }
        private val codec = RecordCodecBuilder.mapCodec<PatternVortexHandler> { inst ->
            inst.group(
                SpiritKey.CODEC.listOf(0, 59).optionalFieldOf("catalyzer", emptyList()).forGetter { it.catalyzer },
                SpiritKey.CODEC.listOf(0, 60).optionalFieldOf("result", emptyList()).forGetter { it.output },
                grid.fieldOf("pattern").forGetter { it.pattern },
                Codec.BOOL.optionalFieldOf("use_durability", false).forGetter { it.useDurability },
                multiplierCodec.optionalFieldOf("multiplier", 1f).forGetter { it.multiplier },
            ).apply(inst, ::PatternVortexHandler)
        }.validate { recipe ->
            if (recipe.catalyzer.size + recipe.ingredientCount in 1..HexVortexBlockEntity.CAPACITY)
                DataResult.success(recipe)
            else DataResult.error { "Pattern Vortex must consume between 1 and 60 spirits" }
        }
        private val types = DeferredRegister.create(Registries.RECIPE_TYPE, Hexlink.MOD_ID)
        private val serializers = DeferredRegister.create(Registries.RECIPE_SERIALIZER, Hexlink.MOD_ID)
        @JvmField val TYPE = types.register("vortex_pattern") { -> RecipeType.simple<PatternVortexHandler>(Hexlink.id("vortex_pattern")) }
        private val SERIALIZER = serializers.register("pattern") { ->
            RecipeSerializer(codec, ByteBufCodecs.fromCodecWithRegistries(codec.codec()))
        }

        internal fun register(bus: IEventBus) {
            types.register(bus)
            serializers.register(bus)
            NeoForge.EVENT_BUS.addListener { event: OnDatapackSyncEvent ->
                event.sendRecipes(TYPE.get(), RecipeType.CRAFTING)
            }
        }
    }
}
