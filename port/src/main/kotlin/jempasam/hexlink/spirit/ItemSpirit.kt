package jempasam.hexlink.spirit

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.TagKey
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

internal object ItemSpirit {
    data class ExtractionRule(val durabilityTag: TagKey<Item>?) {
        fun yield(stack: ItemStack): Int =
            if (durabilityTag != null && stack.`is`(durabilityTag)) maxOf(1, stack.maxDamage) else 1
    }

    fun parseExtraction(nodes: JsonArray): ExtractionRule? {
        // Original item extractor chooses the tagged durability branch first, then the plain item branch.
        val choice = nodes.singleOrNull() as? JsonArray ?: return null
        if (choice.size() != 3 || choice[0].asString != "ANY" || choice[2].asString != "hexlink:item") return null
        val branch = choice[1] as? JsonArray ?: return null
        if (branch.size() != 2) return null
        val predicate = branch[0] as? JsonObject ?: return null
        val extraction = branch[1] as? JsonObject ?: return null
        if (predicate.get("node")?.asString != "hexlink:item_predicate" ||
            extraction.get("node")?.asString != "hexlink:item") return null
        val id = predicate.get("tag")?.asString?.let(Identifier::tryParse) ?: return null
        val tag = TagKey.create(Registries.ITEM, id)
        return ExtractionRule(tag.takeIf { extraction.get("useDurability")?.asBoolean == true })
    }

    fun canManifest(key: SpiritKey, env: CastingEnvironment, at: Vec3, target: Entity?): Boolean =
        key.item() != null && (env.castingEntity as? ServerPlayer)?.isUsingItem == false &&
            (target != null || env.hasEditPermissionsAt(BlockPos.containing(at)))

    fun manifest(key: SpiritKey, env: CastingEnvironment, at: Vec3, target: Entity?, count: Int): Int {
        if (!canManifest(key, env, at, target)) return 0
        val player = env.castingEntity as ServerPlayer
        val item = key.item() ?: return 0
        val hand = InteractionHand.MAIN_HAND
        val previous = player.getItemInHand(hand)
        val stack = item.defaultInstance.copyWithCount(count)
        player.setItemInHand(hand, stack)
        try {
            when (target) {
                null -> {
                    val hit = BlockHitResult(at, Direction.UP, BlockPos.containing(at), true)
                    repeat(count) { item.useOn(UseOnContext(player, hand, hit)) }
                }
                player -> repeat(count) {
                    val animation = stack.useAnimation
                    val result = item.use(env.world, player, hand)
                    if (result.consumesAction() && animation != ItemUseAnimation.NONE && animation != ItemUseAnimation.BLOCK) {
                        item.releaseUsing(stack, env.world, player, 0)
                        item.finishUsingItem(stack, env.world, player)
                    }
                    if (player.isUsingItem) player.stopUsingItem()
                }
                else -> repeat(count) {
                    if (target is LivingEntity) item.interactLivingEntity(stack, player, target, hand)
                    target.interact(player, hand, Vec3.ZERO)
                }
            }
        } finally {
            if (player.isUsingItem) player.stopUsingItem()
            player.setItemInHand(hand, previous)
        }
        return count
    }
}
