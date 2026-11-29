package com.kitkatvisuals.module;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.kitkatvisuals.emote.EmoteClip;
import com.kitkatvisuals.emote.EmotePose;
import com.kitkatvisuals.gui.EmoteWheelScreen;
import com.kitkatvisuals.gui.EmotesScreen;
import com.kitkatvisuals.link.FriendLink;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.command.CommandSource;
import net.minecraft.entity.EntityPose;
import net.minecraft.text.Text;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * Эмоции: анимации тела игрока (танцы, сидеть, лежать и т.д.). Включаются командой /emote &lt;имя&gt;, меню или клавишей.
 * Свою эмоцию видят все игроки с модом: она уходит на реле вместе с обычной синхронизацией друзей и отдаётся всем на том же
 * сервере (раз в ~3 секунды, поэтому у зрителей эмоция стартует с небольшой задержкой, но с поправкой на неё).
 * Модуль включён по умолчанию. Игрок прерывает эмоцию, когда двигается, прыгает или приседает.
 * Ничего не меняет в сущности игрока и на игровой сервер не отправляется.
 */
public final class EmotesModule extends Module {
    private final Setting.Bool showOthers = add(new Setting.Bool("show_others", "Show other players' emotes", true));
    private final Setting.Bool share = add(new Setting.Bool("share", "Share my emotes", true));
    /** Колесо: зажал клавишу, навёл на сектор, отпустил (на ПК). Тап по сектору работает всегда. */
    public final Setting.Bool holdSelect = add(new Setting.Bool("hold_select", "Select on key release", true));

    private record Remote(String id, int seq, long start) {}

    private volatile EmoteClip mine;
    private volatile long mineStart;
    private volatile int mineSeq;
    private volatile String lastId;           // последняя запущенная эмоция: её повторяет клавиша «быстрая эмоция»
    private final Map<UUID, Remote> remotes = new ConcurrentHashMap<>();
    /** Те же эмоции по нику (в нижнем регистре): на серверах в offline-режиме UUID сущности не равен UUID аккаунта, а ник совпадает. */
    private final Map<String, Remote> remotesByName = new ConcurrentHashMap<>();

    public EmotesModule() {
        super("emotes", "Emotes", "player");
        this.enabled = true;        // включён по умолчанию (сохранённый конфиг это перекроет)
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(literal("emote")
                .executes(ctx -> {
                    openMenu();
                    return 1;
                })
                .then(literal("stop").executes(ctx -> {
                    stop();
                    return 1;
                }))
                .then(argument("name", StringArgumentType.word())
                        .suggests((ctx, b) -> CommandSource.suggestMatching(EmoteClip.ids(), b))
                        .executes(ctx -> {
                            play(StringArgumentType.getString(ctx, "name"));
                            return 1;
                        }))));
    }

    // ------------------------------------------------------------------ управление

    private static void say(String key, Object... args) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(Text.translatable(key, args), false);
    }

    /** Колесо выбора эмоции (клавиша «Колесо эмоций» и кнопка в ClickGUI). */
    public void openWheel() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled()) {
            say("kitkatvisuals.emotes.disabled");
            return;
        }
        if (mc.player == null) return;
        mc.send(() -> mc.setScreen(new EmoteWheelScreen()));
    }

    /** Клавиша «быстрая эмоция»: играет сейчас, значит остановить; иначе повторить последнюю (если ещё не было, открыть колесо). */
    public void quick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled()) {
            say("kitkatvisuals.emotes.disabled");
            return;
        }
        if (mine != null) {
            stop();
        } else if (lastId == null) {
            openWheel();
        } else {
            play(lastId);
            if (mc.player != null) {
                mc.player.sendMessage(Text.translatable("kitkatvisuals.emotes.playing",
                        Text.translatable("kitkatvisuals.emote." + lastId)), true);
            }
        }
    }

    /** id играющей сейчас своей эмоции или null (колесо подсвечивает её). */
    public String currentId() {
        EmoteClip c = mine;
        return c == null ? null : c.id;
    }

    @Override
    public boolean hasExtraButton() {
        return true;
    }

    @Override
    public String extraButtonKey() {
        return "kitkatvisuals.ui.open_emotes";
    }

    @Override
    public net.minecraft.client.gui.screen.Screen extraScreen(net.minecraft.client.gui.screen.Screen parent) {
        // колесо работает только в мире (оно играет эмоцию на игроке), вне мира покажем обычный список
        return MinecraftClient.getInstance().player != null ? new EmoteWheelScreen() : new EmotesScreen();
    }

    public void openMenu() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled()) {
            say("kitkatvisuals.emotes.disabled");
            return;
        }
        mc.send(() -> mc.setScreen(new EmotesScreen()));       // открываем в следующем кадре: команда ещё закрывает чат
    }

    public void play(String id) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled()) {
            say("kitkatvisuals.emotes.disabled");
            return;
        }
        EmoteClip c = EmoteClip.get(id.toLowerCase(java.util.Locale.ROOT));
        if (c == null || mc.player == null) {
            say("kitkatvisuals.emotes.unknown", id);
            return;
        }
        mineSeq = mineSeq % 999_999 + 1;
        mineStart = System.currentTimeMillis();
        mine = c;
        lastId = c.id;
        FriendLink.syncSoon();
    }

    public void stop() {
        if (mine == null) return;
        mine = null;
        FriendLink.syncSoon();
    }

    @Override
    public void onDisable() {
        stop();
        remotes.clear();
        remotesByName.clear();
    }

    @Override
    public void tick(MinecraftClient mc) {
        EmoteClip c = mine;
        if (c == null) return;
        if (mc.player == null || mc.world == null) {
            mine = null;
            return;
        }
        long el = System.currentTimeMillis() - mineStart;
        var o = mc.options;
        boolean moved = el > 300 && (o.forwardKey.isPressed() || o.backKey.isPressed() || o.leftKey.isPressed()
                || o.rightKey.isPressed() || o.jumpKey.isPressed() || o.sneakKey.isPressed());
        boolean ended = !c.loop && el > (c.length + 0.3f) * 1000f;
        if (moved || ended || mc.player.hasVehicle() || mc.player.getPose() != EntityPose.STANDING) stop();
    }

    // ------------------------------------------------------------------ поза для рендера

    /** Поза этого игрока на текущий кадр или null, если эмоция не играет (или игрок не стоит спокойно на земле). */
    public EmotePose poseFor(AbstractClientPlayerEntity p) {
        if (!isEnabled()) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        EmoteClip clip;
        long start;
        if (p == mc.player) {
            clip = mine;
            start = mineStart;
            if (clip == null) return null;
        } else {
            if (!showOthers.value) return null;
            Remote r = remotes.get(p.getUuid());
            if (r == null) r = remotesByName.get(p.getName().getString().toLowerCase(java.util.Locale.ROOT));
            if (r == null) return null;
            clip = EmoteClip.get(r.id());
            start = r.start();
            if (clip == null) return null;
            if (p.getVelocity().horizontalLengthSquared() > 0.004) return null;   // идёт: показываем обычную походку
        }
        if (p.getPose() != EntityPose.STANDING || p.hasVehicle() || !p.isOnGround()) return null;
        float t = (System.currentTimeMillis() - start) / 1000f;
        if (!clip.loop && t > clip.length) return null;
        return clip.pose(t);
    }

    // ------------------------------------------------------------------ синхронизация через реле

    /** Добавляет свою эмоцию в тело запроса синхронизации (если она играет и отправка не отключена). */
    public void addToPresence(JsonObject body) {
        EmoteClip c = mine;
        if (c == null || !isEnabled() || !share.value) return;
        JsonObject e = new JsonObject();
        e.addProperty("id", c.id);
        e.addProperty("seq", mineSeq);
        e.addProperty("age", (int) Math.min(600_000L, Math.max(0L, System.currentTimeMillis() - mineStart)));
        body.add("emote", e);
    }

    /** Ответ реле: у кого из игроков на этом сервере сейчас играет эмоция. Вызывается из потока синхронизации. */
    public void onSync(JsonArray arr) {
        long now = System.currentTimeMillis();
        Set<UUID> seen = new HashSet<>();
        Set<String> seenNames = new HashSet<>();
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            try {
                JsonObject o = el.getAsJsonObject();
                UUID id = UUID.fromString(o.get("uuid").getAsString());
                String name = o.has("name") ? o.get("name").getAsString().toLowerCase(java.util.Locale.ROOT) : null;
                String eid = o.get("id").getAsString();
                int seq = o.get("seq").getAsInt();
                long age = Math.max(0L, Math.min(600_000L, o.get("age").getAsLong()));
                seen.add(id);
                Remote old = remotes.get(id);
                Remote r;
                if (old != null && old.id().equals(eid) && old.seq() == seq) {
                    r = old;                                                                 // та же эмоция: не перезапускаем
                } else {
                    r = new Remote(eid, seq, now - age);
                    remotes.put(id, r);
                }
                if (name != null && !name.isEmpty()) {
                    seenNames.add(name);
                    remotesByName.put(name, r);
                }
            } catch (RuntimeException ignored) {
                // кривая запись пропускается
            }
        }
        remotes.keySet().removeIf(u -> !seen.contains(u));
        remotesByName.keySet().removeIf(n -> !seenNames.contains(n));
    }
}
