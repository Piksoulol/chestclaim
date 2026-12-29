package me.chestclaim;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;

public class ChestClaimMod implements ModInitializer {
    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTING.register(Claims::load);

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            BlockPos pos = hit.getBlockPos();
            ItemStack held = sp.getItemInHand(hand);

            // Stop strangers placing hoppers that could drain a claimed chest.
            if (held.is(Items.HOPPER)
                    && (nearForeignClaim(sp, level, pos) || nearForeignClaim(sp, level, pos.relative(hit.getDirection())))) {
                return deny(sp, "You can't place a hopper next to someone's claimed chest.");
            }

            if (!(level.getBlockState(pos).getBlock() instanceof ChestBlock)) return InteractionResult.PASS;
            Claims.Claim claim = Claims.get(level, pos);

            if (held.is(ItemTags.SHOVELS) && sp.isShiftKeyDown() && !sp.isSpectator()) {
                if (claim == null || claim.owner.equals(sp.getUUID())) {
                    ClaimMenu.open(sp, pos, false);
                } else if (isOp(sp)) {
                    ClaimMenu.open(sp, pos, true);
                } else {
                    return deny(sp, "This chest is claimed by " + claim.ownerName + ".");
                }
                return InteractionResult.SUCCESS;
            }

            if (claim != null && !canUse(sp, claim)) {
                return deny(sp, "This chest is claimed by " + claim.ownerName + ".");
            }
            return InteractionResult.PASS;
        });

        // Only the owner can break a claimed chest.
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            Claims.Claim claim = Claims.get(level, pos);
            if (claim == null) return true;
            if (!claim.owner.equals(player.getUUID())) {
                message(player, "This chest is claimed by " + claim.ownerName + ".");
                return false;
            }
            Claims.put(level, pos, claim); // keep the other half claimed
            return true;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (state.getBlock() instanceof ChestBlock) Claims.removeBroken(level, pos);
        });
    }

    private static boolean canUse(ServerPlayer player, Claims.Claim claim) {
        return claim.owner.equals(player.getUUID())
                || claim.allowed.contains(player.getScoreboardName().toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean nearForeignClaim(ServerPlayer player, Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            Claims.Claim c = Claims.get(level, pos.relative(d));
            if (c != null && !canUse(player, c)) return true;
        }
        return false;
    }

    static boolean isOp(ServerPlayer player) {
        return player.level().getServer().getPlayerList().isOp(player.nameAndId());
    }

    static void message(Player player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    private static InteractionResult deny(ServerPlayer player, String text) {
        message(player, text);
        player.containerMenu.sendAllDataToRemote(); // resync the client's hand
        return InteractionResult.FAIL;
    }
}
