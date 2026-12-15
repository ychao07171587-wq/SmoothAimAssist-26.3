package com.smoothaim;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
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
import java.util.Optional;

public class SmoothAimMod implements ClientModInitializer {
    private static KeyMapping toggleKey;
    private static float lastYaw = 0f;
    private static float lastPitch = 0f;

    // 凝视蓄力计时器：只有十字准星真正指在目标碰撞箱上并累计够时间，才会晋升为 lockedTarget
    private static int hoveringEntityId = -1;
    private static int hoverTicks = 0;

    // 正式锁定的唯一目标（锁定后才启用“无形圆圈”维持跟踪）
    private static LivingEntity lockedTarget = null;
    private static boolean lockedInAerialMode = false;

    // 鞘翅起飞保护计时器（刚起飞爬升的前 15 ticks 不锁敌，防止一头撞向地面敌人）
    private static int flightTicks = 0;

    @Override
    public void onInitializeClient() {
        SmoothAimConfig.load();

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("smoothaim", "main")
        );

        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.smoothaim.toggle",
                InputConstants.Type.KEYBOARD,
                SmoothAimConfig.INSTANCE.toggleKey,
                category
        ));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            syncKeyMappingFromConfig();
            clearAllLockState();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.consumeClick()) {
                SmoothAimConfig.INSTANCE.enabled = !SmoothAimConfig.INSTANCE.enabled;
                SmoothAimConfig.save();
                if (!SmoothAimConfig.INSTANCE.enabled) {
                    clearAllLockState();
                }
                sendEnabledMessage(client);
            }

            if (client.player == null || client.level == null || !client.mouseHandler.isMouseGrabbed()) {
                clearAllLockState();
                return;
            }

            applyGentleAimAssist(client, client.player);
        });
    }

    private static void clearAllLockState() {
        hoveringEntityId = -1;
        hoverTicks = 0;
        lockedTarget = null;
        lockedInAerialMode = false;
        flightTicks = 0;
    }

    public static void syncKeyMappingFromConfig() {
        if (toggleKey != null) {
            toggleKey.setKey(InputConstants.Type.KEYBOARD.getOrCreate(SmoothAimConfig.INSTANCE.toggleKey));
            KeyMapping.resetMapping();
        }
    }

    public static void sendEnabledMessage(Minecraft client) {
        if (client != null && client.player != null) {
            client.player.sendOverlayMessage(Component.literal(
                    "§b[Smooth Aim] §f" + (SmoothAimConfig.INSTANCE.enabled ? "§a已开启 (精准凝视延迟锁定)" : "§c已关闭")
            ));
        }
    }

    /**
     * 计算玩家当前距离下方实心方块的垂直高度（格）
     */
    private double getHeightAboveGround(LocalPlayer player) {
        if (player.onGround()) return 0.0;
        BlockPos pos = player.blockPosition();
        for (int i = 0; i <= 40; i++) {
            BlockPos check = pos.below(i);
            if (!player.level().getBlockState(check).isAir()) {
                return player.getY() - (check.getY() + 1.0);
            }
        }
        return 40.0;
    }

    /**
     * 判断是否进入高空鞘翅/重锤俯冲模式：
     * 必须满足起飞保护（已经飞离地面超过设定高度，且不是刚起飞的前 0.75 秒），
     * 防止刚点烟花起飞时把准星拉向地面敌人导致撞脸！
     */
    private boolean isAerialDiveReady(LocalPlayer player, SmoothAimConfig cfg) {
        if (!cfg.aerialBoostEnabled) return false;
        ItemStack mainHand = player.getMainHandItem();
        if (isSpearItem(mainHand)) {
            return false;
        }

        if (player.isFallFlying()) {
            flightTicks++;
        } else {
            flightTicks = 0;
        }

        double heightAboveGround = getHeightAboveGround(player);
        if (heightAboveGround < cfg.minTakeoffHeight) {
            return false;
        }

        // 刚起飞的前 15 ticks（0.75秒）处于爬升阶段，禁止触发高空锁敌
        if (player.isFallFlying() && flightTicks < 15) {
            return false;
        }

        boolean isGlidingHigh = player.isFallFlying();
        boolean isHighDrop = !player.onGround() && player.getDeltaMovement().y < -0.45;
        boolean holdingAerialWeaponHigh = !player.onGround()
                && (mainHand.is(Items.MACE) || mainHand.is(Items.TRIDENT) || mainHand.is(Items.FIREWORK_ROCKET));

        return isGlidingHigh || isHighDrop || holdingAerialWeaponHigh;
    }

    private void applyGentleAimAssist(Minecraft client, LocalPlayer player) {
        SmoothAimConfig cfg = SmoothAimConfig.INSTANCE;
        if (!cfg.enabled) {
            updateLastAngles(player);
            clearAllLockState();
            return;
        }

        boolean aerialMode = isAerialDiveReady(player, cfg);

        if (cfg.weaponOnly && !aerialMode && !isCombatWeapon(player.getMainHandItem())) {
            updateLastAngles(player);
            clearAllLockState();
            return;
        }

        float rawDeltaYaw = Mth.wrapDegrees(player.getYRot() - lastYaw);
        float rawDeltaPitch = player.getXRot() - lastPitch;
        float mouseMoveMag = (float) Math.hypot(rawDeltaYaw, rawDeltaPitch);

        // 只要玩家主动大幅甩动鼠标（超过 9 度），立刻释放锁定，绝不跟手抢控制权
        if (mouseMoveMag > 9.0f) {
            lockedTarget = null;
        }

        updateLastAngles(player);

        double activeRange = aerialMode ? cfg.aerialMaxRange : cfg.maxRange;
        double activeAuraRadius = aerialMode ? cfg.aerialAuraRadius : cfg.meleeAuraRadius;
        float activeSmooth = aerialMode ? cfg.aerialSmoothFactor : cfg.smoothFactor;
        int requiredDelayTicks = Math.max(0, Math.round((aerialMode ? cfg.aerialLockDelaySec : cfg.meleeLockDelaySec) * 20.0f));

        // 模式切换时重置锁定，避免地面与高空目标混淆
        if (lockedInAerialMode != aerialMode) {
            lockedTarget = null;
            hoveringEntityId = -1;
            hoverTicks = 0;
            lockedInAerialMode = aerialMode;
        }

        // 1. 第一阶段（未锁定状态）：只有当十字准星射线【真正指在目标物理碰撞箱上】且持续达到延迟时间，才触发锁定！
        //    （此时绝不使用大圆圈吸人，路过任何生物都不会偏转准星）
        LivingEntity crosshairEntity = findEntityDirectlyUnderCrosshair(player, cfg, activeRange);
        if (crosshairEntity != null) {
            if (crosshairEntity.getId() == hoveringEntityId) {
                hoverTicks++;
            } else {
                hoveringEntityId = crosshairEntity.getId();
                hoverTicks = 1;
            }

            // 只有凝视时间达到要求，才正式锁定这个目标！
            if (lockedTarget == null && hoverTicks >= requiredDelayTicks) {
                lockedTarget = crosshairEntity;
                lockedInAerialMode = aerialMode;
            }
        } else {
            // 准星移开实体碰撞箱后，凝视蓄力快速清零
            hoverTicks = Math.max(0, hoverTicks - 2);
            if (hoverTicks == 0) {
                hoveringEntityId = -1;
            }
        }

        // 2. 第二阶段（已正式锁定状态）：仅限在已锁定目标的“无形圆圈”范围内维持柔和跟随
        if (lockedTarget != null) {
            if (!isLockedTargetStillInsideAura(player, lockedTarget, cfg, activeRange, activeAuraRadius, aerialMode)) {
                lockedTarget = null;
                return;
            }
        } else {
            return;
        }

        // 3. 计算目标真实碰撞箱内部的最佳命中点，进行极其柔和的辅助跟踪
        Vec3 eyePos = player.getEyePosition();
        Vec3 targetHitPoint = computeExactHitboxAimPoint(player, lockedTarget, cfg, aerialMode);

        Vec3 diff = targetHitPoint.subtract(eyePos);
        double horizDist = Math.sqrt(diff.x * diff.x + diff.z * diff.z);

        float desiredYaw = (float) (Mth.atan2(diff.z, diff.x) * (180.0 / Math.PI)) - 90.0f;
        float desiredPitch = (float) (-(Mth.atan2(diff.y, horizDist) * (180.0 / Math.PI)));

        float yawError = Mth.wrapDegrees(desiredYaw - player.getYRot());
        float pitchError = desiredPitch - player.getXRot();

        // 如果玩家正在主动反向拉动鼠标想脱离目标，立刻减弱或让出控制权，保证随时轻松甩开
        if (mouseMoveMag > 1.2f) {
            boolean fightingYaw = (rawDeltaYaw * yawError) < 0 && Math.abs(rawDeltaYaw) > 1.5f;
            boolean fightingPitch = (rawDeltaPitch * pitchError) < 0 && Math.abs(rawDeltaPitch) > 1.5f;
            if (fightingYaw || fightingPitch) {
                lockedTarget = null;
                return;
            }
        }

        float deadzone = aerialMode ? 0.35f : 0.60f;
        if (Math.abs(yawError) < deadzone && Math.abs(pitchError) < deadzone) {
            return;
        }

        // 严格按照设定的 smoothFactor 执行，绝不暗中放大，保证手感细腻不生硬
        float stepYaw = yawError * activeSmooth;
        float stepPitch = pitchError * activeSmooth;

        player.setYRot(player.getYRot() + stepYaw);
        player.setXRot(Mth.clamp(player.getXRot() + stepPitch, -90.0f, 90.0f));
        updateLastAngles(player);
    }

    /**
     * 严格射线检测：只有十字准星真正指向目标的物理碰撞箱（仅略微放宽 0.12 格防网络延迟抖动）时才返回目标。
     * 绝不提前用大圆圈吸人！
     */
    private LivingEntity findEntityDirectlyUnderCrosshair(LocalPlayer player, SmoothAimConfig cfg, double maxRange) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();
        Vec3 endPos = eyePos.add(lookVec.scale(maxRange));

        AABB searchBox = player.getBoundingBox().expandTowards(lookVec.scale(maxRange)).inflate(1.0);
        List<Entity> candidates = player.level().getEntities(player, searchBox, e ->
                e instanceof LivingEntity living
                        && living.isAlive()
                        && !(living instanceof ArmorStand)
                        && !living.isInvisibleTo(player)
                        && player.hasLineOfSight(living)
                        && ((living instanceof Player && cfg.targetPlayers)
                        || (!(living instanceof Player) && cfg.targetMobs))
        );

        LivingEntity closestHit = null;
        double closestDist = maxRange;

        for (Entity entity : candidates) {
            LivingEntity living = (LivingEntity) entity;
            // 仅对真实碰撞箱做 0.12 格微小容差，确保准星真的指在人身上
            AABB hitBox = living.getBoundingBox().inflate(0.12);
            Optional<Vec3> hitPoint = hitBox.clip(eyePos, endPos);
            if (hitPoint.isPresent()) {
                double dist = eyePos.distanceTo(hitPoint.get());
                if (dist < closestDist) {
                    closestDist = dist;
                    closestHit = living;
                }
            }
        }
        return closestHit;
    }

    /**
     * 只有已经正式锁定的目标，才会检查其是否仍在“无形圆圈”范围内维持跟随
     */
    private boolean isLockedTargetStillInsideAura(LocalPlayer player, LivingEntity target, SmoothAimConfig cfg,
                                                  double maxRange, double auraRadius, boolean aerialMode) {
        if (target == null || !target.isAlive() || target.isRemoved()) return false;
        if (target.isInvisibleTo(player) || !player.hasLineOfSight(target)) return false;
        if (target instanceof Player && !cfg.targetPlayers) return false;
        if (!(target instanceof Player) && !cfg.targetMobs) return false;

        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();

        AABB box = target.getBoundingBox();
        double heightRatio = aerialMode ? 0.50 : 0.58;
        Vec3 center = new Vec3(
                (box.minX + box.maxX) * 0.5,
                box.minY + (box.maxY - box.minY) * heightRatio,
                (box.minZ + box.maxZ) * 0.5
        );

        Vec3 toTarget = center.subtract(eyePos);
        double dist = toTarget.length();
        if (dist > maxRange || dist < 0.05) return false;

        double forwardProj = toTarget.dot(lookVec);
        if (forwardProj <= 0.0) return false;

        Vec3 closestPointOnRay = eyePos.add(lookVec.scale(forwardProj));
        double perpDist = center.distanceTo(closestPointOnRay);
        return perpDist <= auraRadius;
    }

    private Vec3 computeExactHitboxAimPoint(LocalPlayer player, LivingEntity target, SmoothAimConfig cfg, boolean aerialMode) {
        AABB box = target.getBoundingBox();
        double centerX = (box.minX + box.maxX) * 0.5;
        double centerZ = (box.minZ + box.maxZ) * 0.5;

        double heightRatio = aerialMode ? 0.50 : 0.58;
        double aimY = Mth.clamp(
                box.minY + (box.maxY - box.minY) * heightRatio,
                box.minY + 0.15,
                box.maxY - 0.15
        );

        Vec3 aimPoint = new Vec3(centerX, aimY, centerZ);

        if (aerialMode && cfg.velocityPrediction > 0.0f) {
            Vec3 eyePos = player.getEyePosition();
            double dist = eyePos.distanceTo(aimPoint);
            double mySpeed = Math.max(0.85, player.getDeltaMovement().length());
            double ticksToImpact = Mth.clamp(dist / mySpeed, 0.0, 14.0);
            Vec3 targetVel = target.getDeltaMovement();
            aimPoint = aimPoint.add(
                    targetVel.x * ticksToImpact * cfg.velocityPrediction,
                    0.0,
                    targetVel.z * ticksToImpact * cfg.velocityPrediction
            );
        }

        return aimPoint;
    }

    private boolean isSpearItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null && id.getPath().contains("spear");
    }

    private boolean isCombatWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.MACE) || stack.is(Items.BOW) || stack.is(Items.CROSSBOW)
                || stack.is(Items.TRIDENT) || stack.is(Items.WIND_CHARGE)) {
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
