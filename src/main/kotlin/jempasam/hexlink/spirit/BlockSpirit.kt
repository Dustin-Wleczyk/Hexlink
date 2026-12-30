package jempasam.hexlink.spirit

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries

internal object BlockSpirit {
    fun available(key: SpiritKey, env: CastingEnvironment, start: BlockPos, requested: Int): Int {
        val block = BuiltInRegistries.BLOCK.getOptional(key.value).orElse(null) ?: return 0
        if (block.defaultBlockState().isAir) return 0
        return (0 until requested).takeWhile { offset ->
            val pos = start.above(offset)
            env.isVecInRange(net.minecraft.world.phys.Vec3.atCenterOf(pos)) &&
                env.hasEditPermissionsAt(pos) && env.world.getBlockState(pos).isAir
        }.size
    }

    fun manifest(key: SpiritKey, env: CastingEnvironment, start: BlockPos, count: Int): Int {
        val block = BuiltInRegistries.BLOCK.getOptional(key.value).orElse(null) ?: return 0
        var placed = 0
        for (offset in 0 until available(key, env, start, count)) {
            if (!env.world.setBlockAndUpdate(start.above(offset), block.defaultBlockState())) break
            placed++
        }
        return placed
    }
}
