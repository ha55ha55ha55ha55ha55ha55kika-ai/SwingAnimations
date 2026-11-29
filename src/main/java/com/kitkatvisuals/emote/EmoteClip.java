package com.kitkatvisuals.emote;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kitkatvisuals.KitKatVisualsClient;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Одна эмоция: анимация костей из assets/kitkatvisuals/emotes/&lt;id&gt;.json (получается из .bbmodel скриптом
 * tools/bbmodel_to_emote.py). Значения между ключами считаются как в Blockbench: линейно или плавно (Catmull-Rom).
 */
public final class EmoteClip {
    public static final String[] IDS = {"dab", "cool_dance", "hopak", "twerk", "purr", "yawn_stretch", "meditate",
            "sit_cute", "sit_stocking", "lie_cute", "katana_chop",
            "blow_kiss", "beckon", "hair_flip", "hip_sway", "catwalk", "heart_hands"};
    private static final String[] BONES = {"root", "head", "body", "right_arm", "left_arm", "right_leg", "left_leg"};
    private static final Map<String, EmoteClip> CACHE = new ConcurrentHashMap<>();
    private static final EmoteClip MISSING = new EmoteClip("", 0f, false);

    public final String id;
    public final float length;
    public final boolean loop;
    private final Track[] rot = new Track[7];
    private final Track[] pos = new Track[7];

    private static final class Track {
        final float[] t;
        final float[] v;
        final boolean[] smooth;

        Track(int n) {
            t = new float[n];
            v = new float[n * 3];
            smooth = new boolean[n];
        }
    }

    private EmoteClip(String id, float length, boolean loop) {
        this.id = id;
        this.length = length;
        this.loop = loop;
    }

    public static List<String> ids() {
        return Arrays.asList(IDS);
    }

    /** Эмоция по имени или null, если такой нет или файл не читается. */
    public static EmoteClip get(String id) {
        if (id == null || id.isEmpty()) return null;
        EmoteClip c = CACHE.computeIfAbsent(id, EmoteClip::load);
        return c == MISSING ? null : c;
    }

    private static EmoteClip load(String id) {
        if (!id.matches("[a-z0-9_]{1,24}")) return MISSING;
        try (InputStream in = EmoteClip.class.getResourceAsStream("/assets/kitkatvisuals/emotes/" + id + ".json")) {
            if (in == null) return MISSING;
            JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            EmoteClip c = new EmoteClip(id, o.get("length").getAsFloat(), o.get("loop").getAsBoolean());
            JsonObject bones = o.getAsJsonObject("bones");
            for (int b = 0; b < BONES.length; b++) {
                if (!bones.has(BONES[b])) continue;
                JsonObject e = bones.getAsJsonObject(BONES[b]);
                c.rot[b] = track(e.getAsJsonArray("r"));
                c.pos[b] = track(e.getAsJsonArray("p"));
            }
            return c;
        } catch (Exception e) {
            KitKatVisualsClient.LOGGER.warn("Emotes: не удалось прочитать {} ({})", id, e.toString());
            return MISSING;
        }
    }

    private static Track track(JsonArray rows) {
        if (rows == null || rows.isEmpty()) return null;
        Track tr = new Track(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            JsonArray r = rows.get(i).getAsJsonArray();
            tr.t[i] = r.get(0).getAsFloat();
            for (int k = 0; k < 3; k++) tr.v[i * 3 + k] = r.get(1 + k).getAsFloat();
            tr.smooth[i] = r.get(4).getAsInt() == 1;
        }
        return tr;
    }

    /** Поза через time секунд после начала. У циклических эмоций время закольцовывается. */
    public EmotePose pose(float time) {
        float t = loop && length > 0f ? time % length : Math.min(time, length);
        EmotePose p = new EmotePose();
        for (int b = 0; b < 7; b++) {
            sample(rot[b], t, p.rot, b * 3);
            sample(pos[b], t, p.pos, b * 3);
        }
        return p;
    }

    private static void sample(Track tr, float t, float[] out, int o) {
        if (tr == null) return;
        int n = tr.t.length;
        if (t <= tr.t[0]) {
            System.arraycopy(tr.v, 0, out, o, 3);
            return;
        }
        if (t >= tr.t[n - 1]) {
            System.arraycopy(tr.v, (n - 1) * 3, out, o, 3);
            return;
        }
        int lo = 0;
        int hi = n - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (tr.t[mid] <= t) lo = mid;
            else hi = mid;
        }
        float t0 = tr.t[lo];
        float t1 = tr.t[hi];
        float dt = t1 - t0;
        float a = dt > 1e-6f ? (t - t0) / dt : 0f;
        boolean smooth = tr.smooth[lo] || tr.smooth[hi];      // как в Blockbench: плавно, если плавный любой из концов отрезка
        for (int k = 0; k < 3; k++) {
            float p0 = tr.v[lo * 3 + k];
            float p1 = tr.v[hi * 3 + k];
            if (!smooth) {
                out[o + k] = p0 + (p1 - p0) * a;
                continue;
            }
            float pm = lo > 0 ? tr.v[(lo - 1) * 3 + k] : p0;
            float tm = lo > 0 ? tr.t[lo - 1] : t0;
            float pn = hi < n - 1 ? tr.v[(hi + 1) * 3 + k] : p1;
            float tn = hi < n - 1 ? tr.t[hi + 1] : t1;
            float m0 = t1 > tm ? (p1 - pm) / (t1 - tm) * dt : 0f;     // касательные Catmull-Rom (по времени)
            float m1 = tn > t0 ? (pn - p0) / (tn - t0) * dt : 0f;
            float a2 = a * a;
            float a3 = a2 * a;
            out[o + k] = (2 * a3 - 3 * a2 + 1) * p0 + (a3 - 2 * a2 + a) * m0 + (-2 * a3 + 3 * a2) * p1 + (a3 - a2) * m1;
        }
    }
}
