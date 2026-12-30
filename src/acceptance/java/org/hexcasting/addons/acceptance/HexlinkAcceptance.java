package org.hexcasting.addons.acceptance;

import at.petrak.hexcasting.api.HexAPI;
import at.petrak.hexcasting.api.HexRegistries;
import at.petrak.hexcasting.api.casting.ActionRegistryEntry;
import at.petrak.hexcasting.api.casting.eval.env.StaffCastEnv;
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage;
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM;
import at.petrak.hexcasting.api.casting.iota.DoubleIota;
import at.petrak.hexcasting.api.casting.iota.Iota;
import at.petrak.hexcasting.api.casting.iota.PatternIota;
import at.petrak.hexcasting.api.utils.TreeList;
import at.petrak.hexcasting.common.items.magic.ItemMediaHolder;
import at.petrak.hexcasting.common.lib.HexItems;
import jempasam.hexlink.Hexlink;
import jempasam.hexlink.LevelRanks;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import jempasam.hexlink.EntitySpiritIota;
import at.petrak.hexcasting.api.casting.iota.EntityIota;
import at.petrak.hexcasting.api.casting.iota.Vec3Iota;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.phys.Vec3;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mod("hexlink_acceptance")
public final class HexlinkAcceptance {
    private static final Logger LOG = LoggerFactory.getLogger(HexlinkAcceptance.class);
    private static final BlockPos STORAGE = new BlockPos(6, 82, 6);
    private static final long FUND = 30_000_000;
    private ServerPlayer player;
    private CastingVM lastCast;

    public HexlinkAcceptance() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            var level = event.getServer().overworld();
            level.setChunkForced(0, 0, true);
            level.getChunk(0, 0);
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            if (event.getServer().getTickCount() != 25) return;
            try {
                run(event.getServer().overworld());
            } catch (Throwable failure) {
                LOG.error("HEXLINK ACCEPTANCE FAIL", failure);
            } finally {
                event.getServer().halt(false);
            }
        });
    }

    private static void check(boolean success, String reason) {
        if (!success) throw new AssertionError(reason);
    }

    @SuppressWarnings("unchecked")
    private boolean cast(String action, Iota... args) {
        var registry = (Registry<ActionRegistryEntry>) BuiltInRegistries.REGISTRY.getValue(HexRegistries.ACTION.identifier());
        var entry = registry.getValue(Identifier.parse("hexlink:" + action));
        var image = new CastingImage(TreeList.from(List.of(args)), 0, TreeList.empty(), false, false, 0, Map.of());
        lastCast = new CastingVM(image, new StaffCastEnv(player, InteractionHand.MAIN_HAND));
        return lastCast.queueExecuteAndWrapIota(new PatternIota(entry.prototype()), player.level()).getResolutionType().getSuccess();
    }

    private long media() {
        return HexAPI.instance().findMediaHolder(player.getInventory().getItem(10)).withdrawMedia(-1, true);
    }

    private void run(ServerLevel world) throws Exception {
        var dir = FMLPaths.GAMEDIR.get();
        boolean restoring = Files.exists(dir.resolve("captured.txt"));
        player = new ServerPlayer(world.getServer(), world, new GameProfile(new UUID(491, 918), "SpiritProbe"),
                ClientInformation.createDefault());
        player.connection = FakePlayerFactory.getMinecraft(world).connection;
        player.connection.markClientLoaded();
        player.setPos(5.5, 82, 6.5);
        world.addNewPlayer(player);
        player.getInventory().setItem(10, ItemMediaHolder.withMedia(new ItemStack(HexItems.BATTERY.get()), FUND, FUND));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(HexItems.STAFF_OAK.get()));
        if (restoring) restore(world);
        else {
            capture(world);
            Files.writeString(dir.resolve("captured.txt"), "original entity extract, transfer, manifestation, and residual spirit");
        }
        verifyRankCommands(world, restoring);
        LOG.info(restoring ? "HEXLINK RESTART PASS" : "HEXLINK CAPTURE PASS");
        Files.writeString(dir.resolve("acceptance-result.txt"), "PASS " + Files.readString(dir.resolve("expected-token.txt")));
    }

    private static final BlockPos OUTPUT = STORAGE.north(3);

    private ItemStack craft(ServerLevel world, String id, CraftingInput input) {
        var key = ResourceKey.create(Registries.RECIPE, Identifier.parse("hexlink:" + id));
        var recipe = (CraftingRecipe) world.recipeAccess().recipeMap().byKey(key).value();
        check(recipe.matches(input, world), "real native shaped recipe matches " + id);
        return recipe.assemble(input);
    }

    private ItemEntity drop(ServerLevel world, ItemStack stack, BlockPos pos) {
        var item = new ItemEntity(world, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack);
        check(world.addFreshEntity(item), "spawn real item endpoint");
        return item;
    }

    private Pig pig(ServerLevel world, BlockPos pos) {
        var pig = EntityTypes.PIG.create(world, EntitySpawnReason.COMMAND);
        pig.setNoAi(true);
        pig.setPos(Vec3.atBottomCenterOf(pos));
        check(world.addFreshEntity(pig), "spawn entity donor");
        return pig;
    }

    private double count(ItemEntity endpoint, Iota spirit) {
        check(cast("spirit_transfer_count", new EntityIota(endpoint), spirit), "registered native spirit count succeeds");
        return ((DoubleIota) lastCast.getImage().getStack().get(0)).getDouble();
    }

    private void capture(ServerLevel world) {
        var tablet = craft(world, "tablet", CraftingInput.of(3, 2, List.of(ItemStack.EMPTY,
                new ItemStack(HexItems.AMETHYST_DUST.get()), ItemStack.EMPTY,
                new ItemStack(Items.STONE), new ItemStack(Items.STONE), new ItemStack(Items.STONE))));
        check(tablet.is(Hexlink.TABLET.get()), "original recipe produced real tablet");
        var leather = new ItemStack(Items.LEATHER);
        var small = craft(world, "small_bag", CraftingInput.of(3, 3, List.of(ItemStack.EMPTY,
                new ItemStack(HexItems.CHARGED_AMETHYST.get()), ItemStack.EMPTY, leather, tablet.copy(), leather,
                leather, leather, leather)));
        check(small.is(Hexlink.SMALL_BAG.get()), "original recipe produced real bag");

        var crystalStack = new ItemStack(Hexlink.CRYSTAL.get());
        // Match the original creative tab's configured entity extractor stack.
        crystalStack.set(Hexlink.EXTRACTOR.get(), Identifier.parse("hexlink:entity"));
        var crystal = drop(world, crystalStack, STORAGE.west());
        var source = drop(world, tablet, STORAGE.east());
        var target = drop(world, small, STORAGE.south());
        var donor = pig(world, STORAGE.south(2));
        check(!cast("spirit_extraction", new EntityIota(donor), new EntityIota(crystal), new EntityIota(source))
                && donor.isAlive(), "healthy entity cannot be extracted");
        donor.setHealth(4);
        check(!cast("spirit_extraction", new EntityIota(donor), new EntityIota(crystal), new EntityIota(crystal))
                && donor.isAlive(), "invalid target preserves exact viable donor");

        long before = media();
        check(cast("spirit_extraction", new EntityIota(donor), new EntityIota(crystal), new EntityIota(source))
                && donor.isRemoved() && before - media() == 2, "real extractor consumes one weakened entity and exact native media units");
        check(cast("spirit_transfer_look", new EntityIota(source)), "read native typed spirit from actual tablet");
        var spirit = lastCast.getImage().getStack().get(0);
        check(spirit instanceof EntitySpiritIota entity && entity.getEntityType().equals(Identifier.parse("minecraft:pig"))
                && count(source, spirit) == 1, "native value is the actual donor entity type");

        before = media();
        check(!cast("spirit_transfer", spirit, new DoubleIota(1), new EntityIota(source), new EntityIota(source))
                && count(source, spirit) == 1, "same endpoint cannot consume its own soul");
        before = media();
        check(cast("spirit_transfer", spirit, new DoubleIota(9), new EntityIota(source), new EntityIota(target))
                && count(source, spirit) == 0 && count(target, spirit) == 1 && before - media() == 1,
                "transfer clamps to available stock and conserves exactly one spirit between real items");

        var second = pig(world, STORAGE.south(3));
        second.setHealth(3);
        check(cast("spirit_extraction", new EntityIota(second), new EntityIota(crystal), new EntityIota(target))
                && second.isRemoved() && count(target, spirit) == 2, "second originally eligible donor fills one additional spirit");
        player.setItemInHand(InteractionHand.OFF_HAND, target.getItem().copy());
        before = media();
        check(cast("spirit_self_manifestation", spirit, new DoubleIota(1), new Vec3Iota(Vec3.atBottomCenterOf(OUTPUT)))
                && world.getEntitiesOfClass(Pig.class, new AABB(OUTPUT).inflate(1), Pig::isAlive).size() == 1
                && before - media() == 5, "actual self manifestation produced one live matching entity");
        check(cast("spirit_self_transfer_count", spirit) && ((DoubleIota) lastCast.getImage().getStack().get(0)).getDouble() == 1,
                "self manifestation consumes exactly one stored spirit");
        target.discard();

        world.setBlockAndUpdate(STORAGE, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) world.getBlockEntity(STORAGE);
        var focus = new ItemStack(HexItems.FOCUS.get());
        check(HexAPI.instance().findIotaHolder(focus).writeIota(spirit, false), "native focus stores the actual entity spirit");
        chest.setItem(0, player.getOffhandItem().copy());
        chest.setItem(1, focus);
    }

    private void restore(ServerLevel world) {
        var chest = (ChestBlockEntity) world.getBlockEntity(STORAGE);
        var bag = chest.getItem(0).copy();
        var spirit = HexAPI.instance().findIotaHolder(chest.getItem(1)).readIota();
        check(spirit instanceof EntitySpiritIota type && type.getEntityType().equals(Identifier.parse("minecraft:pig")),
                "typed source spirit survives disk serialization");
        var bytes = new RegistryFriendlyByteBuf(Unpooled.buffer(), world.registryAccess());
        try {
            ItemStack.STREAM_CODEC.encode(bytes, bag);
            bag = ItemStack.STREAM_CODEC.decode(bytes);
        } finally {
            bytes.release();
        }
        var restored = drop(world, bag, STORAGE.south());
        check(restored.getItem().is(Hexlink.SMALL_BAG.get()) && count(restored, spirit) == 1,
                "actual bag count survives chest and native stream codecs");
        var before = world.getEntitiesOfClass(Pig.class, new AABB(OUTPUT).inflate(1), Pig::isAlive).size();
        long beforeMedia = media();
        check(cast("spirit_manifestation", new EntityIota(restored), spirit, new DoubleIota(1),
                    new Vec3Iota(Vec3.atBottomCenterOf(OUTPUT)))
                && count(restored, spirit) == 0
                && world.getEntitiesOfClass(Pig.class, new AABB(OUTPUT).inflate(1), Pig::isAlive).size() == before + 1
                && beforeMedia - media() == 5, "restored stored spirit manifests exactly once through the external source pattern");
    }

    private void verifyRankCommands(ServerLevel world, boolean restoring) throws CommandSyntaxException {
        var source = world.getServer().createCommandSourceStack().withLevel(world).withEntity(player);
        var dispatcher = world.getServer().getCommands().getDispatcher();
        var ranks = LevelRanks.get(world);
        var rank = LevelRanks.TEST_RANK;
        var set = "magicrank rank hexlink:testrank owner set @s";
        var lookup = "magicrank rank hexlink:testrank owner get";
        var clear = "magicrank rank hexlink:testrank owner clear";
        try {
            dispatcher.execute(set, source.withPermission(LevelBasedPermissionSet.forLevel(PermissionLevel.ALL)));
            throw new AssertionError("unprivileged rank mutation was accepted");
        } catch (CommandSyntaxException denied) {
            // The command tree hides the operator-only branch.
        }

        var second = new ServerPlayer(world.getServer(), world, new GameProfile(new UUID(368, 911), "SecondMage"),
                ClientInformation.createDefault());
        if (!restoring) {
            dispatcher.execute(set, source);
            check(player.getUUID().equals(ranks.owner(rank)) && rank.equals(ranks.rank(player.getUUID())),
                    "original command populates both maps");
            dispatcher.execute(set, source.withEntity(second));
            check(second.getUUID().equals(ranks.owner(rank)) && ranks.rank(player.getUUID()) == null
                    && rank.equals(ranks.rank(second.getUUID())) && dispatcher.execute(lookup, source) == 1,
                    "reassignment removes previous reverse mapping and resolves new owner");
        } else {
            check(second.getUUID().equals(ranks.owner(rank)) && rank.equals(ranks.rank(second.getUUID()))
                    && ranks.rank(player.getUUID()) == null && dispatcher.execute(lookup, source) == 1,
                    "saved world rank survives independently in both directions");
            dispatcher.execute(clear, source);
            check(ranks.owner(rank) == null && ranks.rank(second.getUUID()) == null,
                    "original clear command removes both indices");
        }
        var nether = world.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
        check(LevelRanks.get(nether).owner(rank) == null, "owned rank storage is scoped to its level");
    }

}
