package dev.cartmod;

import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Runs one action per game tick (20 per second), using the same calls as normal clicks. */
public class CartRunner {
    /** Ticks the bow is drawn. Smaller = faster, but the arrow flies shorter. */
    private static final int BOW_DRAW_TICKS = 7;
    private static final double REACH = 4.5;

    private final ArrayDeque<BooleanSupplier> steps = new ArrayDeque<>();
    private int previousSlot;

    public boolean busy() {
        return !steps.isEmpty();
    }

    public void tick(Minecraft mc) {
        // Stop if a menu was opened or the player died.
        if (mc.player == null || !mc.player.isAlive() || !mc.mouseHandler.isMouseGrabbed()) {
            stop(mc);
            return;
        }
        BooleanSupplier step = steps.poll();
        if (step == null) return;
        if (!step.getAsBoolean() || steps.isEmpty()) stop(mc);
    }

    private void stop(Minecraft mc) {
        steps.clear();
        mc.options.keyUse.setDown(false);
        if (mc.player != null) mc.player.getInventory().setSelectedSlot(previousSlot);
    }

    public void startInsta(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        int bow = find(player, s -> s.getItem() == Items.BOW);
        int rail = find(player, CartRunner::isRail);
        int cart = find(player, s -> s.getItem() == Items.TNT_MINECART);
        if (bow < 0 || rail < 0 || cart < 0) {
            say(player, "cartmod.no_items");
            return;
        }
        // Rail goes where the arrow is going to land.
        BlockHitResult hit = predictArrow(mc, BOW_DRAW_TICKS);
        if (!usable(mc, hit)) {
            say(player, "cartmod.bad_target");
            return;
        }
        BlockPos railPos = hit.getBlockPos().above();
        previousSlot = player.getInventory().getSelectedSlot();

        steps.add(() -> {
            select(mc, bow);
            mc.options.keyUse.setDown(true);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            return mc.player.isUsingItem();
        });
        for (int i = 1; i < BOW_DRAW_TICKS; i++) {
            steps.add(() -> mc.player.isUsingItem());
        }
        steps.add(() -> {
            mc.options.keyUse.setDown(false);
            mc.gameMode.releaseUsingItem(mc.player);
            return true;
        });
        steps.add(() -> placeRail(mc, rail, railPos));
        steps.add(() -> clickTop(mc, cart, railPos));
        tick(mc);
    }

    public void startXbow(Minecraft mc) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;
        int rail = find(player, CartRunner::isRail);
        int cart = find(player, s -> s.getItem() == Items.TNT_MINECART);
        int flint = find(player, s -> s.getItem() == Items.FLINT_AND_STEEL);
        int xbow = find(player, s -> s.getItem() == Items.CROSSBOW && CrossbowItem.isCharged(s));
        if (rail < 0 || cart < 0 || flint < 0 || xbow < 0) {
            say(player, "cartmod.no_items");
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || !usable(mc, hit)) {
            say(player, "cartmod.bad_target");
            return;
        }
        BlockPos railPos = hit.getBlockPos().above();
        BlockPos firePos = fireSpot(player.getEyePosition(), hit.getLocation(), railPos);
        if (firePos == null
                || !mc.level.getBlockState(firePos).canBeReplaced()
                || !mc.level.getBlockState(firePos.below()).isFaceSturdy(mc.level, firePos.below(), Direction.UP)
                || player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(firePos))) {
            say(player, "cartmod.bad_target");
            return;
        }
        previousSlot = player.getInventory().getSelectedSlot();

        steps.add(() -> placeRail(mc, rail, railPos));
        steps.add(() -> clickTop(mc, cart, railPos));
        steps.add(() -> clickTop(mc, flint, firePos.below()));
        steps.add(() -> {
            select(mc, xbow);
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
            mc.player.swing(InteractionHand.MAIN_HAND);
            return true;
        });
        tick(mc);
    }

    /** First block on the arrow's way back from the cart to the player. */
    private static BlockPos fireSpot(Vec3 eye, Vec3 aim, BlockPos railPos) {
        Vec3 back = eye.subtract(aim);
        for (int i = 1; i <= 100; i++) {
            Vec3 p = aim.add(back.scale(i / 100.0));
            int x = (int) Math.floor(p.x);
            int z = (int) Math.floor(p.z);
            if (x != railPos.getX() || z != railPos.getZ()) {
                // The arrow must pass inside the fire block, not above it.
                return p.y < railPos.getY() + 1 ? new BlockPos(x, railPos.getY(), z) : null;
            }
        }
        return null;
    }

    /** Approximate arrow flight for the current look direction. */
    private static BlockHitResult predictArrow(Minecraft mc, int drawTicks) {
        float f = drawTicks / 20.0F;
        double speed = Math.min((f * f + f * 2) / 3, 1.0F) * 3.0;
        Vec3 pos = mc.player.getEyePosition().subtract(0, 0.1, 0);
        Vec3 velocity = mc.player.getLookAngle().scale(speed);
        for (int i = 0; i < 40; i++) {
            Vec3 next = pos.add(velocity);
            BlockHitResult hit = mc.level.clip(new ClipContext(
                    pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.BLOCK) return hit;
            pos = next;
            velocity = velocity.scale(0.99).subtract(0, 0.05, 0);
        }
        return null;
    }

    private static boolean usable(Minecraft mc, BlockHitResult hit) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP) {
            return false;
        }
        BlockPos above = hit.getBlockPos().above();
        return mc.level.getBlockState(above).canBeReplaced()
                && mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(above)) <= REACH;
    }

    private static boolean placeRail(Minecraft mc, int slot, BlockPos railPos) {
        clickTop(mc, slot, railPos.below());
        // Do not continue if the rail was not placed.
        return mc.level.getBlockState(railPos).getBlock() instanceof BaseRailBlock;
    }

    private static boolean clickTop(Minecraft mc, int slot, BlockPos pos) {
        select(mc, slot);
        Vec3 point = new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
        if (mc.level.getBlockState(pos).getBlock() instanceof BaseRailBlock) {
            point = new Vec3(point.x, pos.getY() + 0.125, point.z);
        }
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(point, Direction.UP, pos, false));
        mc.player.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    private static boolean isRail(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof BaseRailBlock;
    }

    private static int find(LocalPlayer player, Predicate<ItemStack> wanted) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && wanted.test(stack)) return slot;
        }
        return -1;
    }

    private static void select(Minecraft mc, int slot) {
        mc.player.getInventory().setSelectedSlot(slot);
    }

    private static void say(LocalPlayer player, String key) {
        player.sendOverlayMessage(Component.translatable(key));
    }
}
