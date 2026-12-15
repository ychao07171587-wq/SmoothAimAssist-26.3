package com.smoothaim;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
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

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class SmoothAimMod implements ClientModInitializer {
    private static KeyMapping toggleKey;
    private static float lastYaw = 0f;
    private static float lastPitch = 0f;

    // 同一时间严格只锁定一个目标（粘滞锁定，绝不乱跳）
    private static LivingEntity lockedTarget = null;
    private static boolean lockedInAerialMode = false;

    // 记录每个实体被准星圆圈盯住的持续时间（tick），用于高空俯冲时优先锁定凝视最久的目标
    private static final Map<Integer, Integer> gazeTicksMap = new HashMap<>();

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
            clearLockState();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.consumeClick()) {
                SmoothAimConfig.INSTANCE.enabled = !SmoothAimConfig.INSTANCE.enabled;
                SmoothAimConfig.save();
                if (!SmoothAimConfig.INSTANCE.enabled) {
                    clearLockState();
                }
                sendEnabledMessage(client);
            }

            if (client.player == null || client.level == null || !client.mouseHandler.isMouseGrabbed()) {
                clearLockState();
                return;
            }

            applyGentleAimAssist(client, client.player);
        });
    }

    private static void clearLockState() {
        lockedTarget = null;
        lockedInAerialMode = false;
        gazeTicksMap.clear();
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
                    "§b[Smooth Aim] §f" + (SmoothAimConfig.INSTANCE.enabled ? "§a已开启 (单目标锁定 + 鞘翅重锤增强)" : "§c已关闭")
            ));
        }
    }

    /**
     * 区分“高空鞘翅/重锤俯冲模式”与“地面近战/Spear冲刺模式”：
     * 注意：手持 Spear（长矛）时优先按近战/极速转身逻辑处理（基于准星朝向+距离），
     * 鞘翅滑翔或高空自由落体砸锤时按高空凝视锁定逻辑处理。
     */
    private boolean isAerialDiveState(LocalPlayer player, SmoothAimConfig cfg) {
        if (!cfg.aerialBoostEnabled) return false;
        ItemStack mainHand = player.getMainHandItem();
        if (isSpearItem(mainHand)) {
            return false; // Spear Mace 冲刺转向极快，走朝向+距离锁定模式
        }

        boolean isGliding = player.isFallFlying();
        boolean isHighFall = !player.onGround() && player.getDeltaMovement().y < -0.42;
        boolean holdingAerialWeaponInAir = !player.onGround()
                && (mainHand.is(Items.MACE) || mainHand.is(Items.TRIDENT) || mainHand.is(Items.FIREWORK_ROCKET));

        return isGliding || isHighFall || holdingAerialWeaponInAir;
    }

    private void applyGentleAimAssist(Minecraft client, LocalPlayer player) {
        SmoothAimConfig cfg = SmoothAimConfig.INSTANCE;
        if (!cfg.enabled) {
            updateLastAngles(player);
            clearLockState();
            return;
        }

        boolean aerialMode = isAerialDiveState(player, cfg);

        if (cfg.weaponOnly && !aerialMode && !isCombatWeapon(player.getMainHandItem())) {
            updateLastAngles(player);
            clearLockState();
            return;
        }

        float mouseDeltaYaw = Math.abs(Mth.wrapDegrees(player.getYRot() - lastYaw));
        float mouseDeltaPitch = Math.abs(player.getXRot() - lastPitch);

        // 玩家大幅度主动甩鼠标（例如 Spear Mace 180度急转身）时，主动解除旧目标锁定，立刻锁定转身后的新目标
        if (mouseDeltaYaw > 28.0f || mouseDeltaPitch > 25.0f) {
            lockedTarget = null;
        }

        boolean playerIsAiming = aerialMode
                || mouseDeltaYaw > 0.08f
                || mouseDeltaPitch > 0.08f
                || client.options.keyAttack.isDown()
                || client.options.keyUse.isDown();

        updateLastAngles(player);

        double activeRange = aerialMode ? cfg.aerialMaxRange : cfg.maxRange;
        double activeAuraRadius = aerialMode ? cfg.aerialAuraRadius : cfg.meleeAuraRadius;
        float activeSmooth = aerialMode ? cfg.aerialSmoothFactor : cfg.smoothFactor;

        // 实时更新所有候选目标的“凝视时长”
        List<LivingEntity> validCandidates = getValidCandidates(player, cfg, activeRange + activeAuraRadius);
        updateGazeTimers(player, validCandidates, activeRange, activeAuraRadius, aerialMode);

        if (!playerIsAiming) {
            return;
        }

        // 如果模式发生了切换（比如从高空落地转入地面近战），重新评估一次最佳目标
        if (lockedInAerialMode != aerialMode) {
            lockedTarget = null;
            lockedInAerialMode = aerialMode;
        }

        // 1. 先检查当前已锁定的单个目标是否依然有效且未脱离脱锁阈值（1.6倍圆圈防意外脱锁）
        if (lockedTarget != null) {
            if (!isTargetStillValid(player, lockedTarget, cfg, activeRange, activeAuraRadius * 1.65, aerialMode)) {
                lockedTarget = null;
            }
        }

        // 2. 只有当当前没有锁定目标时，才根据当前模式选取唯一的最佳目标
        if (lockedTarget == null) {
            lockedTarget = selectSingleTarget(player, validCandidates, activeRange, activeAuraRadius, aerialMode);
            lockedInAerialMode = aerialMode;
        }

        if (lockedTarget == null) {
            return;
        }

        // 3. 计算目标碰撞箱（Hitbox）内的精确必中瞄准点
        Vec3 eyePos = player.getEyePosition();
        Vec3 targetHitPoint = computeExactHitboxAimPoint(player, lockedTarget, cfg, aerialMode);

        Vec3 diff = targetHitPoint.subtract(eyePos);
        double dist3D = diff.length();
        double horizDist = Math.sqrt(diff.x * diff.x + diff.z * diff.z);

        float desiredYaw = (float) (Mth.atan2(diff.z, diff.x) * (180.0 / Math.PI)) - 90.0f;
        float desiredPitch = (float) (-(Mth.atan2(diff.y, horizDist) * (180.0 / Math.PI)));

        float yawError = Mth.wrapDegrees(desiredYaw - player.getYRot());
        float pitchError = desiredPitch - player.getXRot();

        // 极小死区保证准星稳稳落在实体碰撞箱内部
        float deadzone = aerialMode ? 0.30f : 0.50f;
        if (Math.abs(yawError) < deadzone && Math.abs(pitchError) < deadzone) {
            return;
        }

        float finalSmooth = activeSmooth;
        if (aerialMode && dist3D < 10.0) {
            finalSmooth = Mth.clamp(activeSmooth * 1.45f, 0.12f, 0.65f);
        } else if (!aerialMode && dist3D < 4.5) {
            finalSmooth = Mth.clamp(activeSmooth * 1.35f, 0.10f, 0.60f);
        }

        float stepYaw = yawError * finalSmooth;
        float stepPitch = pitchError * finalSmooth;

        player.setYRot(player.getYRot() + stepYaw);
        player.setXRot(Mth.clamp(player.getXRot() + stepPitch, -90.0f, 90.0f));
        updateLastAngles(player);
    }

    /**
     * 计算目标真实物理碰撞箱（AABB）内部的最佳攻击点，确保挥锤/刺矛/平砍都能实打实命中实体！
     */
    private Vec3 computeExactHitboxAimPoint(LocalPlayer player, LivingEntity target, SmoothAimConfig cfg, boolean aerialMode) {
        AABB box = target.getBoundingBox();
        double centerX = (box.minX + box.maxX) * 0.5;
        double centerZ = (box.minZ + box.maxZ) * 0.5;

        // 空中砸锤瞄准碰撞箱中下部（48%高度），地面近战/Spear瞄准胸口中心（58%高度），严格钳制在碰撞箱内部
        double heightRatio = aerialMode ? 0.48 : 0.58;
        double aimY = Mth.clamp(
                box.minY + (box.maxY - box.minY) * heightRatio,
                box.minY + 0.15,
                box.maxY - 0.15
        );

        Vec3 aimPoint = new Vec3(centerX, aimY, centerZ);

        // 空中高速俯冲时加入水平移动预判，使准星落在敌人即将到达的碰撞箱中心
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

    private List<LivingEntity> getValidCandidates(LocalPlayer player, SmoothAimConfig cfg, double searchRadius) {
        AABB searchBox = player.getBoundingBox().inflate(searchRadius);
        List<Entity> raw = player.level().getEntities(player, searchBox, e ->
                e instanceof LivingEntity living
                        && living.isAlive()
                        && !(living instanceof ArmorStand)
                        && !living.isInvisibleTo(player)
                        && player.hasLineOfSight(living)
                        && ((living instanceof Player && cfg.targetPlayers)
                        || (!(living instanceof Player) && cfg.targetMobs))
        );
        return raw.stream().map(e -> (LivingEntity) e).toList();
    }

    private void updateGazeTimers(LocalPlayer player, List<LivingEntity> candidates, double maxRange, double auraRadius, boolean aerialMode) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();

        Map<Integer, Boolean> seenThisTick = new HashMap<>();
        for (LivingEntity living : candidates) {
            double perpDist = getPerpDistanceToAura(eyePos, lookVec, living, maxRange, aerialMode);
            if (perpDist >= 0.0 && perpDist <= auraRadius) {
                int id = living.getId();
                seenThisTick.put(id, true);
                int prev = gazeTicksMap.getOrDefault(id, 0);
                gazeTicksMap.put(id, Math.min(prev + 1, 200));
            }
        }

        // 未被准星圆圈覆盖的目标，凝视计数快速衰减
        Iterator> it = gazeTicksMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Integer> entry = it.next();
            if (!seenThisTick.containsKey(entry.getKey())) {
                int next = entry.getValue() - 2;
                if (next <= 0) {
                    it.remove();
                } else {
                    entry.setValue(next);
                }
            }
        }
    }

    private boolean isTargetStillValid(LocalPlayer player, LivingEntity target, SmoothAimConfig cfg,
                                       double maxRange, double breakAuraRadius, boolean aerialMode) {
        if (target == null || !target.isAlive() || target.isRemoved()) return false;
        if (target.isInvisibleTo(player) || !player.hasLineOfSight(target)) return false;
        if (target instanceof Player && !cfg.targetPlayers) return false;
        if (!(target instanceof Player) && !cfg.targetMobs) return false;

        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();
        double perpDist = getPerpDistanceToAura(eyePos, lookVec, target, maxRange, aerialMode);
        return perpDist >= 0.0 && perpDist <= breakAuraRadius;
    }

    /**
     * 核心双模式选敌器：
     * - 空中模式（Elytra / Mace 俯冲）：优先选择准星凝视时间最长（gazeTicks 最高）的目标，避免地面杂兵抢锁；
     * - 地面近战 & Spear Mace 模式：根据准星朝向（贴近度）+ 距离最近锁定，180度转身瞬间锁定面前最近敌人。
     */
    private LivingEntity selectSingleTarget(LocalPlayer player, List<LivingEntity> candidates,
                                            double maxRange, double auraRadius, boolean aerialMode) {
        Vec3 eyePos = player.getEyePosition();
        Vec3 lookVec = player.getLookAngle().normalize();

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (LivingEntity living : candidates) {
            double perpDist = getPerpDistanceToAura(eyePos, lookVec, living, maxRange, aerialMode);
            if (perpDist < 0.0 || perpDist > auraRadius) {
                continue;
            }

            double dist = eyePos.distanceTo(living.getBoundingBox().getCenter());
            double playerBonus = (living instanceof Player) ? 0.72 : 1.0;

            double score;
            if (aerialMode) {
                // 高空模式：凝视时间越长，分数越低（越优先被锁定）；凝视时间相同时看准星贴近度
                int gazeTicks = gazeTicksMap.getOrDefault(living.getId(), 0);
                double gazeWeight = 1.0 / (1.0 + gazeTicks * 0.35);
                score = (perpDist / auraRadius) * gazeWeight * playerBonus;
            } else {
                // 地面近战 & Spear Mace 模式：70% 权重看距离最近 + 30% 权重看准星朝向贴近度
                double normDist = dist / maxRange;
                double normAngle = perpDist / auraRadius;
                score = (normDist * 0.70 + normAngle * 0.30) * playerBonus;
            }

            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private double getPerpDistanceToAura(Vec3 eyePos, Vec3 lookVec, LivingEntity living, double maxRange, boolean aerialMode) {
        AABB box = living.getBoundingBox();
        double heightRatio = aerialMode ? 0.48 : 0.58;
        Vec3 center = new Vec3(
                (box.minX + box.maxX) * 0.5,
                box.minY + (box.maxY - box.minY) * heightRatio,
                (box.minZ + box.maxZ) * 0.5
        );

        Vec3 toTarget = center.subtract(eyePos);
        double dist = toTarget.length();
        if (dist > maxRange || dist < 0.05) {
            return -1.0;
        }

        double forwardProj = toTarget.dot(lookVec);
        if (forwardProj <= 0.0) {
            return -1.0;
        }

        Vec3 closestPointOnRay = eyePos.add(lookVec.scale(forwardProj));
        return center.distanceTo(closestPointOnRay);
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
