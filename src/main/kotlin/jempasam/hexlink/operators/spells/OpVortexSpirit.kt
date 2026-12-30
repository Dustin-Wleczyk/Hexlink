package jempasam.hexlink.operators.spells

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadBlock
import jempasam.hexlink.block.SpiritContainerBlock
import net.minecraft.world.phys.Vec3

internal object OpVortexSpirit : SpellAction {
    override val argc = 1

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val pos = args.getBlockPos(0, argc)
        env.assertPosInRangeForEditing(pos)
        val block = SpiritContainerBlock.VORTEX.get()
        val state = env.world.getBlockState(pos)
        if (!state.isAir && !state.`is`(block)) throw MishapBadBlock.of(pos, "replaceable")
        return SpellAction.Result(object : RenderedSpell {
            override fun cast(env: CastingEnvironment) {
                if (env.world.getBlockState(pos).isAir) env.world.setBlockAndUpdate(pos, block.defaultBlockState())
            }
        }, 10, listOf(ParticleSpray.burst(Vec3.atCenterOf(pos), 0.5, 6)))
    }
}
