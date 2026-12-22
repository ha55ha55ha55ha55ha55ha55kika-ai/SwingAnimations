package com.kitkatvisuals.module;

import com.kitkatvisuals.event.AttackEvent;
import com.kitkatvisuals.event.EventBus;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.entity.LivingEntity;
import net.minecraft.sound.SoundEvents;

/** Звук при ударе по живой цели (ванильные звуки, слышишь только ты). */
public final class HitSoundModule extends Module {
    private final Setting.Mode sound = add(new Setting.Mode("sound", "Sound", "Orb", "Arrow", "Chime", "Click", "Pling"));
    private final Setting.Num pitch = add(new Setting.Num("pitch", "Pitch", 1.2f, 0.5f, 2f, 0.05f));

    public HitSoundModule() {
        super("hit_sound", "HitSounds", "player");
        EventBus.on(AttackEvent.class, e -> {
            if (isEnabled() && e.target() instanceof LivingEntity le && le.hurtTime <= 0) play();
        });
    }

    private void play() {
        var sounds = MinecraftClient.getInstance().getSoundManager();
        float p = pitch.value;
        switch (sound.get()) {
            case "Arrow" -> sounds.play(PositionedSoundInstance.master(SoundEvents.ENTITY_ARROW_HIT_PLAYER, p));
            case "Chime" -> sounds.play(PositionedSoundInstance.master(SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, p));
            case "Click" -> sounds.play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, p));
            case "Pling" -> sounds.play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_PLING, p));
            default -> sounds.play(PositionedSoundInstance.master(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, p));
        }
    }
}
