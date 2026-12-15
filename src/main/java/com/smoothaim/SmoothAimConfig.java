package com.smoothaim;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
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

    public boolean enabled = true;
    public double maxRange = 4.8;
    public float maxFovDegrees = 24.0f;
    public float smoothFactor = 0.07f;
    public boolean weaponOnly = true;
    public boolean targetPlayers = true;
    public boolean targetMobs = true;

    public static void load() {
        if (CONFIG_FILE.exists()) {
            try (FileReader reader = new FileReader(CONFIG_FILE)) {
                SmoothAimConfig loaded = GSON.fromJson(reader, SmoothAimConfig.class);
                if (loaded != null) {
                    INSTANCE = loaded;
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
