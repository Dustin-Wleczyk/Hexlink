package jempasam.hexlink.recipe

import jempasam.hexlink.Hexlink
import jempasam.hexlink.item.MixedPigment
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.DyeItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.ShapelessRecipe
import net.minecraft.world.level.Level

class MixedPigmentRecipe(private val recipe: ShapelessRecipe) : CraftingRecipe by recipe {
    override fun matches(input: CraftingInput, level: Level): Boolean =
        recipe.matches(input, level) && colors(input).size in 1..2

    override fun assemble(input: CraftingInput): ItemStack {
        val result = recipe.assemble(input)
        val colors = colors(input)
        if (result.item is MixedPigment && colors.isNotEmpty())
            result.set(Hexlink.PIGMENT_COLORS.get(), MixedPigment.Palette(colors.first(), colors.getOrElse(1) { colors.first() }))
        return result
    }

    override fun getSerializer() = Hexlink.mixedPigmentRecipe.get()

    override fun display() = recipe.display()

    companion object {
        private fun colors(input: CraftingInput): List<Int> = input.items().mapNotNull { stack ->
            if (stack.item is DyeItem) stack.get(DataComponents.DYE)?.fireworkColor else null
        }

        val CODEC = ShapelessRecipe.MAP_CODEC.xmap(::MixedPigmentRecipe, MixedPigmentRecipe::recipe)
        val STREAM = ShapelessRecipe.STREAM_CODEC.map(::MixedPigmentRecipe, MixedPigmentRecipe::recipe)
    }
}
