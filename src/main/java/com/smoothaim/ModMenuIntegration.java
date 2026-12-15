package com.smoothaim;

import com.mojang.blaze3d.platform.InputConstants;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.network.chat.Component;

public class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            SmoothAimConfig cfg = SmoothAimConfig.INSTANCE;
            ConfigBuilder builder = ConfigBuilder.create()
                    .setParentScreen(parent)
                    .setTitle(Component.literal("SmoothAim 自定义瞄准设置"));

            ConfigCategory melee = builder.getOrCreateCategory(Component.literal("近战与 Spear 朝向/距离锁定"));
            ConfigCategory aerial = builder.getOrCreateCategory(Component.literal("鞘翅/重锤高空凝视单目标锁定"));
            ConfigEntryBuilder eb = builder.entryBuilder();

            // ===== 近战与 Spear 朝向/距离锁定 =====
            melee.addEntry(eb.startBooleanToggle(Component.literal("辅助瞄准总开关"), cfg.enabled)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.enabled = val)
                    .build());

            melee.addEntry(eb.startKeyCodeField(
                            Component.literal("开关快捷键"),
                            InputConstants.Type.KEYBOARD.getOrCreate(cfg.toggleKey))
                    .setDefaultValue(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_NUMPAD5))
                    .setKeySaveConsumer(key -> {
                        cfg.toggleKey = key.getValue();
                        SmoothAimMod.syncKeyMappingFromConfig();
                    })
                    .build());

            melee.addEntry(eb.startBooleanToggle(Component.literal("仅手持武器时生效"), cfg.weaponOnly)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.weaponOnly = val)
                    .build());

            melee.addEntry(eb.startBooleanToggle(Component.literal("锁定玩家"), cfg.targetPlayers)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.targetPlayers = val)
                    .build());

            melee.addEntry(eb.startBooleanToggle(Component.literal("锁定生物"), cfg.targetMobs)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.targetMobs = val)
                    .build());

            melee.addEntry(eb.startDoubleField(Component.literal("近战/Spear 索敌最大距离 (格)"), cfg.maxRange)
                    .setDefaultValue(8.5)
                    .setMin(2.0).setMax(25.0)
                    .setSaveConsumer(val -> cfg.maxRange = val)
                    .build());

            melee.addEntry(eb.startDoubleField(Component.literal("敌人无形圆圈半径 (格，准星进入即吸)"), cfg.meleeAuraRadius)
                    .setDefaultValue(2.4)
                    .setMin(0.5).setMax(8.0)
                    .setSaveConsumer(val -> cfg.meleeAuraRadius = val)
                    .build());

            melee.addEntry(eb.startFloatField(Component.literal("近战/Spear 吸附力度 (0.02-0.6)"), cfg.smoothFactor)
                    .setDefaultValue(0.16f)
                    .setMin(0.02f).setMax(0.6f)
                    .setSaveConsumer(val -> cfg.smoothFactor = val)
                    .build());

            // ===== 鞘翅/重锤高空凝视单目标锁定 =====
            aerial.addEntry(eb.startBooleanToggle(Component.literal("启用鞘翅/重锤高空增强"), cfg.aerialBoostEnabled)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.aerialBoostEnabled = val)
                    .build());

            aerial.addEntry(eb.startDoubleField(Component.literal("高空俯冲索敌距离 (格)"), cfg.aerialMaxRange)
                    .setDefaultValue(55.0)
                    .setMin(10.0).setMax(120.0)
                    .setSaveConsumer(val -> cfg.aerialMaxRange = val)
                    .build());

            aerial.addEntry(eb.startDoubleField(Component.literal("高空俯冲敌人无形圆圈半径 (格)"), cfg.aerialAuraRadius)
                    .setDefaultValue(4.5)
                    .setMin(1.0).setMax(12.0)
                    .setSaveConsumer(val -> cfg.aerialAuraRadius = val)
                    .build());

            aerial.addEntry(eb.startFloatField(Component.literal("高空俯冲吸附力度 (0.05-0.6)"), cfg.aerialSmoothFactor)
                    .setDefaultValue(0.25f)
                    .setMin(0.05f).setMax(0.6f)
                    .setSaveConsumer(val -> cfg.aerialSmoothFactor = val)
                    .build());

            aerial.addEntry(eb.startFloatField(Component.literal("移动落点预判倍率 (0.0-2.0)"), cfg.velocityPrediction)
                    .setDefaultValue(1.15f)
                    .setMin(0.0f).setMax(2.0f)
                    .setSaveConsumer(val -> cfg.velocityPrediction = val)
                    .build());

            builder.setSavingRunnable(() -> {
                SmoothAimConfig.save();
                SmoothAimMod.sendEnabledMessage(net.minecraft.client.Minecraft.getInstance());
            });

            return builder.build();
        };
    }
}
