package com.smoothaim;

import com.mojang.blaze3d.platform.InputConstants;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            SmoothAimConfig cfg = SmoothAimConfig.INSTANCE;
            ConfigBuilder builder = ConfigBuilder.create()
                    .setParentScreen(parent)
                    .setTitle(Component.literal("SmoothAim 精准延迟锁定设置"));

            ConfigCategory melee = builder.getOrCreateCategory(Component.literal("地面近战与凝视延迟"));
            ConfigCategory aerial = builder.getOrCreateCategory(Component.literal("鞘翅/重锤高空保护与锁定"));
            ConfigEntryBuilder eb = builder.entryBuilder();

            // ===== 地面近战与凝视延迟 =====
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

            melee.addEntry(eb.startKeyCodeField(
                            Component.literal("一键添加/移除当前手持物品快捷键"),
                            InputConstants.Type.KEYBOARD.getOrCreate(cfg.addHeldItemKey))
                    .setDefaultValue(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_NUMPAD6))
                    .setKeySaveConsumer(key -> {
                        cfg.addHeldItemKey = key.getValue();
                        SmoothAimMod.syncKeyMappingFromConfig();
                    })
                    .build());

            melee.addEntry(eb.startBooleanToggle(Component.literal("仅手持武器或自定义物品时生效"), cfg.weaponOnly)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.weaponOnly = val)
                    .build());

            String currentCustomItemsStr = (cfg.customTriggerItems == null || cfg.customTriggerItems.isEmpty())
                    ? "wind_charge"
                    : String.join(", ", cfg.customTriggerItems);

            melee.addEntry(eb.startStrField(
                            Component.literal("自定义触发锁敌物品列表 (英文逗号分隔，如: wind_charge, ender_pearl)"),
                            currentCustomItemsStr)
                    .setDefaultValue("wind_charge")
                    .setTooltip(
                            Component.literal("填写物品ID（如 wind_charge、ender_pearl、snowball）"),
                            Component.literal("多个物品用英文逗号隔开；也可在游戏中按快捷键直接添加手持物品")
                    )
                    .setSaveConsumer(val -> {
                        List<String> parsed = new ArrayList<>();
                        if (val != null && !val.isBlank()) {
                            for (String part : val.split(",")) {
                                String cleaned = part.trim().toLowerCase(Locale.ROOT);
                                if (!cleaned.isEmpty() && !parsed.contains(cleaned)) {
                                    parsed.add(cleaned);
                                }
                            }
                        }
                        cfg.customTriggerItems = parsed;
                    })
                    .build());

            melee.addEntry(eb.startBooleanToggle(Component.literal("锁定玩家"), cfg.targetPlayers)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.targetPlayers = val)
                    .build());

            melee.addEntry(eb.startBooleanToggle(Component.literal("锁定生物"), cfg.targetMobs)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.targetMobs = val)
                    .build());

            melee.addEntry(eb.startFloatField(Component.literal("地面近战准星凝视触发延迟 (秒，指住实体多久才锁)"), cfg.meleeLockDelaySec)
                    .setDefaultValue(0.35f)
                    .setMin(0.0f).setMax(5.0f)
                    .setSaveConsumer(val -> cfg.meleeLockDelaySec = val)
                    .build());

            melee.addEntry(eb.startDoubleField(Component.literal("地面近战最大距离 (格)"), cfg.maxRange)
                    .setDefaultValue(7.5)
                    .setMin(2.0).setMax(25.0)
                    .setSaveConsumer(val -> cfg.maxRange = val)
                    .build());

            melee.addEntry(eb.startDoubleField(Component.literal("锁定后维持跟踪的圆圈半径 (格)"), cfg.meleeAuraRadius)
                    .setDefaultValue(2.0)
                    .setMin(0.5).setMax(6.0)
                    .setSaveConsumer(val -> cfg.meleeAuraRadius = val)
                    .build());

            melee.addEntry(eb.startFloatField(Component.literal("地面平滑吸附力度 (0.005-0.4，越小越柔和)"), cfg.smoothFactor)
                    .setDefaultValue(0.045f)
                    .setMin(0.005f).setMax(0.4f)
                    .setSaveConsumer(val -> cfg.smoothFactor = val)
                    .build());

            // ===== 鞘翅/重锤高空保护与锁定 =====
            aerial.addEntry(eb.startBooleanToggle(Component.literal("启用鞘翅/重锤高空增强"), cfg.aerialBoostEnabled)
                    .setDefaultValue(true)
                    .setSaveConsumer(val -> cfg.aerialBoostEnabled = val)
                    .build());

            aerial.addEntry(eb.startDoubleField(Component.literal("起飞保护高度 (离地至少多少格才锁，防撞脸)"), cfg.minTakeoffHeight)
                    .setDefaultValue(6.0)
                    .setMin(0.0).setMax(30.0)
                    .setSaveConsumer(val -> cfg.minTakeoffHeight = val)
                    .build());

            aerial.addEntry(eb.startFloatField(Component.literal("高空准星凝视触发延迟 (秒，指住实体多久才锁)"), cfg.aerialLockDelaySec)
                    .setDefaultValue(0.80f)
                    .setMin(0.0f).setMax(5.0f)
                    .setSaveConsumer(val -> cfg.aerialLockDelaySec = val)
                    .build());

            aerial.addEntry(eb.startDoubleField(Component.literal("高空俯冲最大距离 (格)"), cfg.aerialMaxRange)
                    .setDefaultValue(55.0)
                    .setMin(10.0).setMax(120.0)
                    .setSaveConsumer(val -> cfg.aerialMaxRange = val)
                    .build());

            aerial.addEntry(eb.startDoubleField(Component.literal("高空锁定后维持跟踪的圆圈半径 (格)"), cfg.aerialAuraRadius)
                    .setDefaultValue(3.8)
                    .setMin(1.0).setMax(10.0)
                    .setSaveConsumer(val -> cfg.aerialAuraRadius = val)
                    .build());

            aerial.addEntry(eb.startFloatField(Component.literal("高空俯冲平滑吸附力度 (0.01-0.4)"), cfg.aerialSmoothFactor)
                    .setDefaultValue(0.08f)
                    .setMin(0.01f).setMax(0.4f)
                    .setSaveConsumer(val -> cfg.aerialSmoothFactor = val)
                    .build());

            aerial.addEntry(eb.startFloatField(Component.literal("移动落点预判倍率 (0.0-2.0)"), cfg.velocityPrediction)
                    .setDefaultValue(1.0f)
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
