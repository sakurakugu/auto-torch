package com.sakurakugu.autotorch.network;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;

/** 照明任务的显示阶段；水下补光在史莱姆防生成和两轮陆地照明之后执行。 */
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

    public Component displayName() {
        return new TranslatableComponent(translationKey);
    }
}
