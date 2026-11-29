package com.kitkatvisuals.render;

import com.kitkatvisuals.emote.EmotePose;

/** Поза эмоции в состоянии рендера игрока (реализуется миксином EmoteStateMixin). */
public interface EmoteAccess {
    EmotePose kitkat$getEmote();

    void kitkat$setEmote(EmotePose p);
}
