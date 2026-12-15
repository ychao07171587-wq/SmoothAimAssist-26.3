package com.smoothaim;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public class SmoothAimMod implements ClientModInitializer {
    private static KeyMapping toggleKey;
    private static float lastYaw = 0f;
    private static float lastPitch = 0f;

    @Override
    public void onInitializeClient() {
        SmoothAimConfig.load();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("smoothaim", "main")
        );

        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.smoothaim.toggle",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_NUMPAD5,
                category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.consumeClick()) {
                SmoothAimConfig.INSTANCE.enabled = !SmoothAimConfig.INSTANCE.enabled;
                SmoothAimConfig.save();
                if (client.player != null) {
                    client.player.sendOverlayMessage(Component.literal(
                            "§b[Smooth Aim] §f" + (SmoothAimConfig.INSTANCE.enabled ? "§a已开启" : "§c已关闭")
                    ));
                }
            }

            if (client.player == null || client.level == null || !client.mouseHandler.isMouseGrabbed()) {
                return;
            }

            applyGentleAimAssist(client, client.player);
        });
    }

    private void applyGentleAimAssist(Minecraft client, LocalPlayer player) {
        SmoothAimConfig cfg = SmoothAimConfig.INSTANCE;
        if (!cfg.enabled) {
            updateLastAngles(player);
            return;
        }

        if (cfg.weaponOnly && !isCombatWeapon(player.getMainHandItem())) {
            updateLastAngles(player);
            return;
        }

        float mouseDeltaYaw = Math.abs(Mth.wrapDegrees(player.getYRot() - lastYaw));
        float mouseDeltaPitch = Math.abs(player.getXRot() - lastPitch);
        boolean playerIsAiming = mouseDeltaYaw > 0.15f
                || mouseDeltaPitch > 0.15f
                || client.options.keyAttack.isDown()
                || client.options.keyUse.isDown();

        updateLastAngles(player);

        if (!playerIsAiming) {
            return;
        }

        LivingEntity target = findBestTarget(player, cfg);
        if (target == null) {
            return;
        }

        Vec3 eyePos = player.getEyePosition();
        Vec3 targetPos = target.position().add(0.0, target.getBbHeight() * 0.65, 0.0);
        Vec3 diff = targetPos.subtract(eyePos);

        double horizDist = Math.sqrt(diff.x * diff.x + diff.z * diff.z);
        float desiredYaw = (float) (Mth.atan2(diff.z, diff.x) * (180.0 / Math.PI)) - 90.0f;
        float desiredPitch = (float) (-(Mth.atan2(diff.y, horizDist) * (180.0 / Math.PI)));

        float yawError = Mth.wrapDegrees(desiredYaw - player.getYRot());
        float pitchError = desiredPitch - player.getXRot();

        if (Math.abs(yawError) < 1.5f && Math.abs(pitchError) < 1.5f) {
            return;
        }

        float stepYaw = yawError * cfg.smoothFactor;
        float stepPitch = pitchError * cfg.smoothFactor;

        player.setYRot(player.getYRot() + stepYaw);
        player.setXRot(Mth.clamp(player.getXRot() + stepPitch, -90.0f, 90.0f));
        updateLastAngles(player);
    }

    private LivingEntity findBestTarget(LocalPlayer player, SmoothAimConfig cfg) {
        double range = cfg.maxRange;
        AABB searchBox = player.getBoundingBox().inflate(range);
        List<Entity> candidates = player.level().getEntities(player, searchBox, e ->
                e instanceof LivingEntity living
                        && living.isAlive()
                        && !(living instanceof ArmorStand)
                        && !living.isInvisibleTo(player)
                        && player.hasLineOfSight(living)
                        && ((living instanceof Player && cfg.targetPlayers)
                        || (!(living instanceof Player) && cfg.targetMobs))
        );

        Vec3 eyePos = player.getEyePosition();
        LivingEntity best = null;
        float bestAngle = cfg.maxFovDegrees;

        for (Entity entity : candidates) {
            LivingEntity living = (LivingEntity) entity;
            if (eyePos.distanceTo(living.getBoundingBox().getCenter()) > range) {
                continue;
            }

            Vec3 center = living.position().add(0.0, living.getBbHeight() * 0.65, 0.0);
            Vec3 diff = center.subtract(eyePos);
            double horizDist = Math.sqrt(diff.x * diff.x + diff.z * diff.z);

            float targetYaw = (float) (Mth.atan2(diff.z, diff.x) * (180.0 / Math.PI)) - 90.0f;
            float targetPitch = (float) (-(Mth.atan2(diff.y, horizDist) * (180.0 / Math.PI)));

            float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - player.getYRot()));
            float pitchDiff = Math.abs(targetPitch - player.getXRot());
            float totalAngle = (float) Math.hypot(yawDiff, pitchDiff);

            if (totalAngle < bestAngle) {
                bestAngle = totalAngle;
                best = living;
            }
        }
        return best;
    }

    private boolean isCombatWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.MACE) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW) || stack.is(Items.TRIDENT)) {
            return true;
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        String path = id.getPath();
        return path.endsWith("_sword") || path.endsWith("_axe") || path.contains("spear");
    }

    private void updateLastAngles(LocalPlayer player) {
        lastYaw = player.getYRot();
        lastPitch = player.getXRot();
    }
}
