package jempasam.hexlink.spirit

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.Vec3

internal object PotionSpirit {
    fun canManifest(key: SpiritKey, target: Entity?) =
        BuiltInRegistries.MOB_EFFECT.getOptional(key.value).isPresent && (target == null || target is LivingEntity)

    fun manifest(key: SpiritKey, env: CastingEnvironment, at: Vec3, target: Entity?, count: Int): Int {
        val effect = BuiltInRegistries.MOB_EFFECT.get(key.value).orElse(null) ?: return 0
        if (target != null) {
            val living = target as? LivingEntity ?: return 0
            living.addEffect(MobEffectInstance(effect, count * 200, count / 3))
            return count
        }
        val cloud = EntityTypes.AREA_EFFECT_CLOUD.create(env.world, EntitySpawnReason.MOB_SUMMONED) ?: return 0
        cloud.setPos(at)
        cloud.radius = count.toFloat()
        cloud.duration = count * 100
        cloud.addEffect(MobEffectInstance(effect, count * 100, count / 4))
        return if (env.world.addFreshEntity(cloud)) count else 0
    }
}
