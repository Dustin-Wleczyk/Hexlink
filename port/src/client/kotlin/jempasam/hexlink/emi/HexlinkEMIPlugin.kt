package jempasam.hexlink.emi

import dev.emi.emi.api.EmiEntrypoint
import dev.emi.emi.api.EmiPlugin
import dev.emi.emi.api.EmiRegistry
import dev.emi.emi.api.recipe.EmiRecipeCategory
import dev.emi.emi.api.stack.Comparison
import dev.emi.emi.api.stack.EmiStack
import jempasam.hexlink.Hexlink
import jempasam.hexlink.entity.block.HexVortexBlockEntity
import jempasam.hexlink.recipe.vortex.BurningVortexHandler
import jempasam.hexlink.recipe.vortex.CompostingVortexHandler
import jempasam.hexlink.recipe.vortex.ColorVortexHandler
import jempasam.hexlink.recipe.vortex.PatternVortexHandler
import jempasam.hexlink.recipe.vortex.SimpleVortexHandler
import jempasam.hexlink.recipe.vortex.SmeltingVortexHandler
import jempasam.hexlink.recipe.vortex.VortexViewerData
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.item.crafting.SingleRecipeInput
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey

@EmiEntrypoint
class HexlinkEMIPlugin : EmiPlugin {
    override fun register(registry: EmiRegistry) {
        val icon = EmiStack.of(Hexlink.VORTEX_ITEM.get())
        val category = EmiRecipeCategory(Hexlink.id("vortex"), icon)
        registry.addCategory(category)
        registry.addWorkstation(category, icon)
        registry.setDefaultComparison(EmiStack.of(Hexlink.SPIRIT.get()),
            Comparison.compareData { entry -> Hexlink.SPIRIT.get().spirit(entry.itemStack) })
        val recipes = registry.recipeMap.byType(SimpleVortexHandler.TYPE.get())
        recipes.asSequence().flatMap { it.value().output.asSequence() }.distinct()
            .forEach { registry.addEmiStack(stackOfSpirit(it)) }
        recipes.forEach { entry ->
            registry.addRecipe(VortexEmiRecipe(category, entry.id().identifier(), entry.value(), icon))
        }
        registerSmelting(registry, category, icon)
        registerPatterns(registry, category, icon)
        registerColors(registry, category, icon)
        registerFuelAndCompost(registry, category, icon)
    }

    private fun registerFuelAndCompost(registry: EmiRegistry, category: EmiRecipeCategory, icon: EmiStack) {
        val connection = Minecraft.getInstance().connection?.connection ?: return
        val indexed = linkedSetOf<SpiritKey>()
        for ((index, example) in VortexViewerData.current(connection).withIndex()) {
            if (example.count !in 1..HexVortexBlockEntity.CAPACITY || example.choices.isEmpty()) continue
            val recipe = registry.recipeMap.byKey(ResourceKey.create(Registries.RECIPE, example.handler))?.value()
            val id = Hexlink.id("/vortex_item_input/${example.handler.namespace}/${example.handler.path}/$index")
            val display = when (recipe) {
                is BurningVortexHandler -> {
                    val output = (List(example.count) { recipe.burningResult } + recipe.output).take(HexVortexBlockEntity.CAPACITY)
                    indexed.addAll(output)
                    VortexEmiRecipe(category, id, recipe.catalyzer, example.choices, output, icon)
                }
                is CompostingVortexHandler -> {
                    val output = (listOf(recipe.compostingResult) + recipe.output).take(HexVortexBlockEntity.CAPACITY)
                    indexed.addAll(output)
                    VortexEmiRecipe(category, id, recipe.catalyzer, example.choices, output, icon, example.count)
                }
                else -> continue
            }
            registry.addRecipe(display)
        }
        indexed.forEach { registry.addEmiStack(stackOfSpirit(it)) }
    }

    private fun registerColors(registry: EmiRegistry, category: EmiRecipeCategory, icon: EmiStack) {
        val indexed = linkedSetOf<SpiritKey>()
        for (handler in registry.recipeMap.byType(ColorVortexHandler.TYPE.get())) {
            val handlerId = handler.id().identifier()
            handler.value().examples().forEachIndexed { index, example ->
                val id = Hexlink.id("/vortex_color/${handlerId.namespace}/${handlerId.path}/$index")
                registry.addRecipe(VortexEmiRecipe(category, id, example, icon))
                indexed.addAll(example.second)
            }
        }
        indexed.forEach { registry.addEmiStack(stackOfSpirit(it)) }
    }

    private fun registerPatterns(registry: EmiRegistry, category: EmiRecipeCategory, icon: EmiStack) {
        val level = Minecraft.getInstance().level ?: return
        val map = registry.recipeMap
        val indexed = linkedSetOf<SpiritKey>()
        for (handler in map.byType(PatternVortexHandler.TYPE.get())) {
            val handlerId = handler.id().identifier()
            for (example in handler.value().examples(map, level)) {
                val recipeId = example.recipeId
                val id = Hexlink.id("/vortex_pattern/${handlerId.namespace}/${handlerId.path}/${recipeId.namespace}/${recipeId.path}")
                registry.addRecipe(VortexEmiRecipe(category, id, example, icon))
                indexed.addAll(example.output)
            }
        }
        indexed.forEach { registry.addEmiStack(stackOfSpirit(it)) }
    }

    private fun registerSmelting(registry: EmiRegistry, category: EmiRecipeCategory, icon: EmiStack) {
        val map = registry.recipeMap
        val indexed = linkedSetOf<SpiritKey>()
        for (handler in map.byType(SmeltingVortexHandler.TYPE.get())) {
            val catalyst = handler.value().catalyzer
            val handlerId = handler.id().identifier()
            for (entry in map.byType(RecipeType.SMELTING)) {
                val recipe = entry.value()
                val items = recipe.input().items().map { it.value() }.toList()
                if (items.isEmpty()) continue
                val result = recipe.assemble(SingleRecipeInput(items.first().defaultInstance))
                if (result.isEmpty) continue
                val options = items.map(SpiritKey::ofItem).distinct()
                val yielded = minOf(1, (result.count * handler.value().multiplier).toInt()).coerceAtLeast(0)
                val output = List(yielded) { SpiritKey.ofItem(result.item) } + handler.value().output
                val recipeId = entry.id().identifier()
                val id = Hexlink.id("/vortex_smelting/${handlerId.namespace}/${handlerId.path}/${recipeId.namespace}/${recipeId.path}")
                registry.addRecipe(VortexEmiRecipe(category, id, catalyst, options, output, icon))
                indexed.addAll(output)
            }
        }
        indexed.forEach { registry.addEmiStack(stackOfSpirit(it)) }
    }

    companion object {
        fun stackOfSpirit(spirit: SpiritKey, count: Int = 1): EmiStack =
            EmiStack.of(Hexlink.SPIRIT.get().stackOf(spirit), count.toLong())
    }
}
