package com.smoothaim;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;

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
    public boolean weaponOnly = true;
    public boolean targetPlayers = true;
    public boolean targetMobs = true;

    // 地面近战 & Spear Mace 参数（基于当前准星朝向 + 最近距离锁定）
    public double maxRange = 8.5;          // 地面近战与 Spear 冲刺索敌距离（格）
    public double meleeAuraRadius = 2.4;   // 敌人周围无形圆圈半径（格）：准星进入即触发
    public float smoothFactor = 0.16f;     // 地面近战 / Spear 转向吸附力度

    // Elytra Mace / 高空俯冲参数（优先锁定凝视最久的目标 + 粘滞单目标锁）
    public boolean aerialBoostEnabled = true;
    public double aerialMaxRange = 55.0;
    public double aerialAuraRadius = 4.5;  // 高空俯冲时敌人周围无形圆圈半径（格）
    public float aerialSmoothFactor = 0.25f;
    public float velocityPrediction = 1.15f;

    public static void load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                SmoothAimConfig loaded = GSON.fromJson(reader, SmoothAimConfig.class);
                if (loaded != null) {
                    INSTANCE = loaded;
                    if (INSTANCE.toggleKey == 0) INSTANCE.toggleKey = InputConstants.KEY_NUMPAD5;
                    if (INSTANCE.maxRange <= 0) INSTANCE.maxRange = 8.5;
                    if (INSTANCE.meleeAuraRadius <= 0) INSTANCE.meleeAuraRadius = 2.4;
                    if (INSTANCE.smoothFactor <= 0) INSTANCE.smoothFactor = 0.16f;
                    if (INSTANCE.aerialMaxRange <= 0) INSTANCE.aerialMaxRange = 55.0;
                    if (INSTANCE.aerialAuraRadius <= 0) INSTANCE.aerialAuraRadius = 4.5;
                    if (INSTANCE.aerialSmoothFactor <= 0) INSTANCE.aerialSmoothFactor = 0.25f;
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
