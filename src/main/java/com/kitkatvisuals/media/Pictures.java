package com.kitkatvisuals.media;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.kitkatvisuals.KitKatVisualsClient;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Расставленные на экране картинки: импорт, сохранение, загрузка текстур и отрисовка. Всё, кроме декодирования, в клиентском потоке. */
public final class Pictures {
    /** file: имя в папке kitkat_pictures; x, y: доля экрана для левого верхнего угла; w: ширина в пикселях GUI. */
    public static final class Picture {
        public String file;
        public float x;
        public float y;
        public int w;

        Picture(String file, float x, float y, int w) {
            this.file = file;
            this.x = x;
            this.y = y;
            this.w = w;
        }
    }

    private static final class Loaded {
        final List<Identifier> ids = new ArrayList<>();
        final List<Integer> delays = new ArrayList<>();
        int width = 1;
        int height = 1;
        int total;
        boolean failed;
    }

    private static final Gson GSON = new Gson();
    private static final Map<String, Loaded> CACHE = new HashMap<>();
    private static List<Picture> placed;
    private static int textureCounter;

    private Pictures() {}

    public static Path folder() {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("kitkat_pictures");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            KitKatVisualsClient.LOGGER.warn("Pictures: не удалось создать папку: {}", e.toString());
        }
        return dir;
    }

    private static Path config() {
        return FabricLoader.getInstance().getConfigDir().resolve("kitkatvisuals_pictures.json");
    }

    public static List<Picture> placed() {
        if (placed == null) {
            placed = new ArrayList<>();
            try {
                if (Files.exists(config())) {
                    List<Picture> list = GSON.fromJson(Files.readString(config(), StandardCharsets.UTF_8),
                            new TypeToken<List<Picture>>() {}.getType());
                    if (list != null) for (Picture p : list) if (p != null && p.file != null) placed.add(p);
                }
            } catch (Exception e) {
                KitKatVisualsClient.LOGGER.warn("Pictures: список не прочитан: {}", e.toString());
            }
        }
        return placed;
    }

    public static void save() {
        try {
            Files.writeString(config(), GSON.toJson(placed()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            KitKatVisualsClient.LOGGER.warn("Pictures: список не сохранён: {}", e.toString());
        }
    }

    /** Копирует файл в папку мода и ставит картинку в центр экрана. */
    public static Picture add(Path source) throws IOException {
        String name = source.getFileName().toString();
        if (!ImageDecoder.supported(name)) throw new IOException("Нужен png, jpg, gif или bmp");
        Path target = folder().resolve(name);
        if (!(Files.exists(target) && Files.isSameFile(source, target))) {
            for (int i = 2; Files.exists(target); i++) target = folder().resolve(i + "_" + name);
            Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
        }
        Picture p = new Picture(target.getFileName().toString(), 0.4f, 0.3f, 80);
        placed().add(p);
        save();
        return p;
    }

    public static void remove(Picture p) {
        placed().remove(p);
        save();
        boolean used = placed().stream().anyMatch(o -> o.file.equals(p.file));
        Loaded l = used ? null : CACHE.remove(p.file);
        if (l != null) for (Identifier id : l.ids) MinecraftClient.getInstance().getTextureManager().destroyTexture(id);
    }

    private static Loaded load(String file) {
        Loaded l = CACHE.get(file);
        if (l != null) return l;
        Loaded fresh = new Loaded();
        CACHE.put(file, fresh);
        Path path = folder().resolve(file);
        CompletableFuture.supplyAsync(() -> {
            try {
                return ImageDecoder.decode(path.toFile());
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).whenComplete((decoded, error) -> MinecraftClient.getInstance().execute(() -> {
            if (CACHE.get(file) != fresh) return;               // пока грузили, картинку удалили
            if (error != null) {
                fresh.failed = true;
                KitKatVisualsClient.LOGGER.warn("Pictures: {} не загружена: {}", file, error.toString());
                return;
            }
            try {
                for (ImageDecoder.Frame f : decoded.frames()) {
                    NativeImage img = NativeImage.read(new ByteArrayInputStream(f.png()));
                    Identifier id = Identifier.of("kitkatvisuals", "pictures/" + (textureCounter++));
                    MinecraftClient.getInstance().getTextureManager().registerTexture(id, new NativeImageBackedTexture(img));
                    fresh.ids.add(id);
                    fresh.delays.add(f.delayMs());
                    fresh.total += f.delayMs();
                }
                fresh.width = decoded.width();
                fresh.height = decoded.height();
            } catch (IOException e) {
                fresh.failed = true;
                KitKatVisualsClient.LOGGER.warn("Pictures: {} не загружена: {}", file, e.toString());
            }
        }));
        return fresh;
    }

    /** Высота картинки в пикселях GUI при её ширине. */
    public static int height(Picture p) {
        Loaded l = load(p.file);
        return Math.max(1, Math.round(p.w * l.height / (float) l.width));
    }

    /** false, если текстуры ещё не готовы или файл не читается. */
    public static boolean draw(DrawContext ctx, Picture p, int x, int y) {
        Loaded l = load(p.file);
        if (l.failed || l.ids.isEmpty()) return false;
        int frame = 0;
        if (l.ids.size() > 1) {
            long t = System.currentTimeMillis() % l.total;
            while (frame < l.ids.size() - 1 && t >= l.delays.get(frame)) t -= l.delays.get(frame++);
        }
        int h = height(p);
        ctx.drawTexture(RenderLayer::getGuiTextured, l.ids.get(frame), x, y, 0f, 0f, p.w, h, l.width, l.height, l.width, l.height);
        return true;
    }
}
