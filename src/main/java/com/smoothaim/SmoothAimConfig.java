package com.smoothaim;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class SmoothAimConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final File CONFIG_FILE = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("smoothaim.json")
            .toFile();

    public static SmoothAimConfig INSTANCE = new SmoothAimConfig();

    // 基础开关与热键
    public boolean enabled = true;
    public int toggleKey = InputConstants.KEY_NUMPAD5;
    public int addHeldItemKey = InputConstants.KEY_NUMPAD6; // 一键将当前手持物品加入/移除自定义锁敌列表
    public boolean weaponOnly = true;
    public boolean targetPlayers = true;
    public boolean targetMobs = true;

    // 自定义触发锁敌物品列表（默认包含 wind_charge 风弹，支持填完整ID如 minecraft:wind_charge 或简写 wind_charge）
    public List<String> customTriggerItems = new ArrayList<>(List.of("wind_charge"));

    // 触发延迟条件（十字准星必须真正指在目标实体碰撞箱上持续这么久，才会激活锁定）
    public float meleeLockDelaySec = 0.35f;   // 地面近战凝视触发延迟（秒），0 = 指向即锁
    public float aerialLockDelaySec = 0.80f;  // 高空鞘翅/俯冲凝视触发延迟（秒），防止误锁路人

    // 地面近战参数（“无形圆圈”仅在锁定成功后作为维持跟随范围）
    public double maxRange = 7.5;             // 地面近战索敌距离（格）
    public double meleeAuraRadius = 2.0;      // 锁定后维持跟随的无形圆圈半径（格）
    public float smoothFactor = 0.045f;       // 地面近战平滑吸附力度（严格按设定值执行，不暗中倍增）

    // Elytra Mace / 高空俯冲参数
    public boolean aerialBoostEnabled = true;
    public double minTakeoffHeight = 6.0;     // 鞘翅起飞离地至少多少格才允许启动锁敌（防止起飞撞脸）
    public double aerialMaxRange = 55.0;      // 高空俯冲索敌距离（格）
    public double aerialAuraRadius = 3.8;     // 高空锁定后维持跟随的无形圆圈半径（格）
    public float aerialSmoothFactor = 0.08f;  // 高空俯冲平滑吸附力度
    public float velocityPrediction = 1.0f;   // 高空移动落点预判倍率

    public static void load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                SmoothAimConfig loaded = GSON.fromJson(reader, SmoothAimConfig.class);
                if (loaded != null) {
                    INSTANCE = loaded;
                    if (INSTANCE.toggleKey == 0) INSTANCE.toggleKey = InputConstants.KEY_NUMPAD5;
                    if (INSTANCE.addHeldItemKey == 0) INSTANCE.addHeldItemKey = InputConstants.KEY_NUMPAD6;
                    if (INSTANCE.customTriggerItems == null) {
                        INSTANCE.customTriggerItems = new ArrayList<>(List.of("wind_charge"));
                    }
                    if (INSTANCE.maxRange <= 0) INSTANCE.maxRange = 7.5;
                    if (INSTANCE.meleeAuraRadius <= 0) INSTANCE.meleeAuraRadius = 2.0;
                    if (INSTANCE.smoothFactor <= 0) INSTANCE.smoothFactor = 0.045f;
                    if (INSTANCE.minTakeoffHeight < 0) INSTANCE.minTakeoffHeight = 6.0;
                    if (INSTANCE.aerialMaxRange <= 0) INSTANCE.aerialMaxRange = 55.0;
                    if (INSTANCE.aerialAuraRadius <= 0) INSTANCE.aerialAuraRadius = 3.8;
                    if (INSTANCE.aerialSmoothFactor <= 0) INSTANCE.aerialSmoothFactor = 0.08f;
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        save();
    }

    public static void save() {
        try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
            GSON.toJson(INSTANCE, writer);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
