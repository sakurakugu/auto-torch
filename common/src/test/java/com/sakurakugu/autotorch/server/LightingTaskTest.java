package com.sakurakugu.autotorch.server;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class LightingTaskTest {
    @Test
    void formatsFirstPassProgressBarForLegacyOverlay() {
        assertEquals(
                ChatFormatting.GRAY + "|||||"
                        + ChatFormatting.DARK_GRAY + "|||||||||||||||"
                        + ChatFormatting.RESET,
                LightingTask.formattedProgressBar(0, 5));
    }

    @Test
    void formatsSecondPassProgressBarForLegacyOverlay() {
        assertEquals(
                ChatFormatting.GREEN + "||||||||||||"
                        + ChatFormatting.GRAY + "||||||||"
                        + ChatFormatting.RESET,
                LightingTask.formattedProgressBar(1, 12));
    }

    @Test
    void formatsSlimeProgressBarForLegacyOverlay() {
        assertEquals(
                ChatFormatting.LIGHT_PURPLE + "|||||"
                        + ChatFormatting.DARK_GRAY + "|||||||||||||||"
                        + ChatFormatting.RESET,
                LightingTask.formattedSlimeProgressBar(5));
    }

    @Test
    void formatsUnderwaterProgressBarForLegacyOverlay() {
        assertEquals(
                ChatFormatting.AQUA + "||||||||||||||||"
                        + ChatFormatting.DARK_GRAY + "||||"
                        + ChatFormatting.RESET,
                LightingTask.formattedUnderwaterProgressBar(16));
    }

    @Test
    void preservesFormattingCodesThroughTextComponentSerialization() {
        String bar = LightingTask.formattedProgressBar(1, 12);
        TranslatableComponent message = new TranslatableComponent(
                "message.autotorch.progress", bar, 75, 16);

        Component decoded = Component.Serializer.fromJson(
                Component.Serializer.toJson(message));

        TranslatableComponent decodedTranslation = assertInstanceOf(TranslatableComponent.class, decoded);
        assertEquals(bar, decodedTranslation.getArgs()[0]);
    }
}
