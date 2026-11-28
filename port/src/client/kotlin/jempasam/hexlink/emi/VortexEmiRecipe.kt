package jempasam.hexlink.emi

import dev.emi.emi.api.recipe.BasicEmiRecipe
import dev.emi.emi.api.recipe.EmiRecipeCategory
import dev.emi.emi.api.stack.EmiIngredient
import dev.emi.emi.api.stack.EmiStack
import dev.emi.emi.api.widget.WidgetHolder
import jempasam.hexlink.recipe.vortex.PatternVortexHandler
import jempasam.hexlink.recipe.vortex.SimpleVortexHandler
import jempasam.hexlink.spirit.SpiritKey
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier

class VortexEmiRecipe private constructor(
    category: EmiRecipeCategory,
    id: Identifier,
    private val inGroups: List<Group>,
    private val outGroups: List<Group>,
    private val vortex: EmiStack,
) : BasicEmiRecipe(category, id, WIDTH, height(inGroups, outGroups)) {
    constructor(category: EmiRecipeCategory, id: Identifier, recipe: SimpleVortexHandler, vortex: EmiStack) :
        this(category, id, adjacent(recipe.input), adjacent(recipe.output), vortex)

    constructor(category: EmiRecipeCategory, id: Identifier, example: PatternVortexHandler.Example, vortex: EmiStack) :
        this(category, id, adjacent(example.input), adjacent(example.output), vortex)

    internal constructor(category: EmiRecipeCategory, id: Identifier, example: Pair<List<SpiritKey>, List<SpiritKey>>, vortex: EmiStack) :
        this(category, id, adjacent(example.first), adjacent(example.second), vortex)

    internal constructor(category: EmiRecipeCategory, id: Identifier, catalyst: List<SpiritKey>,
        ingredient: List<SpiritKey>, output: List<SpiritKey>, vortex: EmiStack, count: Int = 1) :
        this(category, id, adjacent(catalyst) + Group(ingredient, count), adjacent(output), vortex)

    init {
        inputs.addAll(inGroups.map { group -> group.ingredient(group.count) })
        outputs.addAll(outGroups.map { HexlinkEMIPlugin.stackOfSpirit(it.types.single(), it.count) })
    }

    override fun supportsRecipeTree() = false

    override fun addWidgets(widgets: WidgetHolder) {
        val inputRows = draw(widgets, inGroups, 1, false)
        val y = inputRows * ROW_GAP + 2
        widgets.addDrawable((WIDTH - SLOT) / 2, y, SLOT, SLOT) { graphics, _, _, delta ->
            vortex.render(graphics, 0, 0, delta)
        }
        draw(widgets, outGroups, y + SLOT + 1, true)
    }

    private fun draw(widgets: WidgetHolder, groups: List<Group>, y: Int, output: Boolean): Int {
        val rows = groups.chunked(PER_ROW)
        rows.forEachIndexed { row, entries ->
            val offset = (WIDTH - entries.size * CELL) / 2
            entries.forEachIndexed { index, group ->
                val x = offset + index * CELL
                val top = y + row * ROW_GAP
                val slot = widgets.addSlot(group.ingredient(1), x, top)
                if (output) slot.recipeContext(this)
                widgets.addText(Component.literal(group.count.toString()), x + SLOT, top, 0xFFFFFF, true)
            }
        }
        return maxOf(rows.size, 1)
    }

    private data class Group(val types: List<SpiritKey>, var count: Int) {
        fun ingredient(amount: Int): EmiIngredient =
            if (types.size == 1) HexlinkEMIPlugin.stackOfSpirit(types.single(), amount)
            else EmiIngredient.of(types.map { HexlinkEMIPlugin.stackOfSpirit(it) }, amount.toLong())
    }

    companion object {
        private const val WIDTH = 144
        private const val SLOT = 18
        private const val CELL = 28
        private const val PER_ROW = 5
        private const val ROW_GAP = 20

        private fun adjacent(spirits: List<SpiritKey>): List<Group> {
            val grouped = mutableListOf<Group>()
            for (spirit in spirits) {
                val tail = grouped.lastOrNull()
                if (tail?.types?.singleOrNull() == spirit) tail.count++ else grouped.add(Group(listOf(spirit), 1))
            }
            return grouped
        }

        private fun height(input: List<Group>, output: List<Group>): Int =
            (maxOf(input.chunked(PER_ROW).size, 1)
                + maxOf(output.chunked(PER_ROW).size, 1) + 1) * ROW_GAP
    }
}
