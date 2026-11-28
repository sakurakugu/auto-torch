package com.sakurakugu.autotorch.network;

import net.minecraft.util.IChatComponent;
import net.minecraft.util.ChatComponentTranslation;

/** 照明任务的显示阶段；史莱姆防生成先执行，水下补光暂时预留。 */
public enum LightingTaskPhase {
    FIRST_PASS("first_pass"),
    SECOND_PASS("second_pass"),
    SLIME_CHUNKS("slime_chunks"),
    UNDERWATER("underwater");

    public static final String PROGRESS_KEY = "message.autotorch.progress";

    private final String translationKey;

    LightingTaskPhase(String name) {
        translationKey = "message.autotorch.progress.phase." + name;
    }

    public String translationKey() {
        return translationKey;
    }

    public IChatComponent displayName() {
        return new ChatComponentTranslation(translationKey);
    }
}
