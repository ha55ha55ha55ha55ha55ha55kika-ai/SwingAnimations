package com.kitkatvisuals.gui;

import com.kitkatvisuals.media.ImageDecoder;
import com.kitkatvisuals.media.Pictures;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Util;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Расстановка картинок: тащи пальцем или мышью, кнопки меняют размер и удаляют. «Добавить» открывает проводник.
 * На ПК файлы можно перетащить из папки или с рабочего стола прямо в окно игры, пока открыт этот экран.
 */
public final class PictureScreen extends Screen {
    private record Button(int x, int y, int w, int h, Runnable action) {}

    private final List<Button> buttons = new ArrayList<>();
    private Pictures.Picture selected;
    private boolean dragging;
    private double grabX, grabY;
    private boolean browsing;
    private File dir;
    private final List<File> entries = new ArrayList<>();
    private int page;
    private String message = "";

    public PictureScreen() {
        super(Text.literal("Pictures"));
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        buttons.clear();
        ctx.fill(0, 0, width, height, browsing ? 0xE00B0C10 : 0x66000000);
        if (browsing) browser(ctx, mx, my);
        else editor(ctx, mx, my);
        if (!message.isEmpty()) Hud.text(ctx, message, 6, height - 12, 0xFFFFD24A);
    }

    private void editor(DrawContext ctx, int mx, int my) {
        for (Pictures.Picture p : Pictures.placed()) {
            int x = Math.round(p.x * width);
            int y = Math.round(p.y * height);
            int h = Pictures.height(p);
            if (!Pictures.draw(ctx, p, x, y)) {
                ctx.fill(x, y, x + p.w, y + h, 0x80333333);
                Hud.text(ctx, "...", x + 4, y + 4, Ui.TEXT);
            }
            if (p == selected) Ui.outline(ctx, x - 1, y - 1, p.w + 2, h + 2, 1, 0xFFFFD24A);
        }
        button(ctx, mx, my, 6, 6, 70, 18, "Добавить", () -> openFolder(Pictures.folder().toFile(), true));
        if (selected != null) {
            button(ctx, mx, my, 80, 6, 22, 18, "-", () -> resize(-10));
            button(ctx, mx, my, 106, 6, 22, 18, "+", () -> resize(10));
            button(ctx, mx, my, 132, 6, 60, 18, "Удалить", () -> {
                Pictures.remove(selected);
                selected = null;
            });
        }
        Hud.text(ctx, "Тащи картинку. На ПК можно бросить файл в окно.", 6, 30, Ui.TEXT_DIM);
    }

    private void resize(int by) {
        if (selected == null) return;
        selected.w = Math.max(16, Math.min(width, selected.w + by));
        Pictures.save();
    }

    // ---------------------------------------------------------------- проводник

    private void openFolder(File folder, boolean show) {
        browsing = show;
        dir = folder;
        page = 0;
        entries.clear();
        File[] list = folder.listFiles(f -> !f.isHidden() && (f.isDirectory() || ImageDecoder.supported(f.getName())));
        if (list == null) {
            message = "Нет доступа к папке";
            return;
        }
        message = "";
        Arrays.sort(list, Comparator.<File, Boolean>comparing(f -> !f.isDirectory()).thenComparing(f -> f.getName().toLowerCase()));
        entries.addAll(Arrays.asList(list));
    }

    private void browser(DrawContext ctx, int mx, int my) {
        int x = 6;
        x = shortcut(ctx, mx, my, x, "Мод", Pictures.folder().toFile());
        String home = System.getProperty("user.home", ".");
        x = shortcut(ctx, mx, my, x, "Стол", new File(home, "Desktop"));
        x = shortcut(ctx, mx, my, x, "Загрузки", first(new File("/storage/emulated/0/Download"), new File(home, "Downloads")));
        x = shortcut(ctx, mx, my, x, "Фото", first(new File("/storage/emulated/0/DCIM"), new File(home, "Pictures")));
        x = shortcut(ctx, mx, my, x, "Дом", new File(home));
        button(ctx, mx, my, width - 56, 6, 50, 18, "Назад", () -> browsing = false);
        Hud.text(ctx, Ui.tr().trimToWidth(dir.getAbsolutePath(), width - 12), 6, 28, Ui.TEXT_DIM);

        int rows = Math.max(1, (height - 80) / 18);
        int pages = Math.max(1, (entries.size() + rows - 1) / rows);
        page = Math.min(page, pages - 1);
        for (int i = 0; i < rows && page * rows + i < entries.size(); i++) {
            File f = entries.get(page * rows + i);
            String label = (f.isDirectory() ? "[папка] " : "") + f.getName();
            button(ctx, mx, my, 6, 40 + i * 18, width - 12, 16, Ui.tr().trimToWidth(label, width - 20), () -> {
                if (f.isDirectory()) openFolder(f, true);
                else addFile(f.toPath());
            });
        }
        int y = height - 34;
        button(ctx, mx, my, 6, y, 40, 18, "<", () -> page = Math.max(0, page - 1));
        button(ctx, mx, my, 50, y, 40, 18, ">", () -> page++);
        button(ctx, mx, my, 94, y, 56, 18, "Вверх", () -> {
            if (dir.getParentFile() != null) openFolder(dir.getParentFile(), true);
        });
        button(ctx, mx, my, 154, y, 96, 18, "Открыть папку", () -> Util.getOperatingSystem().open(Pictures.folder().toFile()));
        Hud.text(ctx, (page + 1) + "/" + pages, 256, y + 5, Ui.TEXT_DIM);
    }

    private static File first(File a, File b) {
        return a.isDirectory() ? a : b;
    }

    private int shortcut(DrawContext ctx, int mx, int my, int x, String name, File target) {
        if (!target.isDirectory()) return x;
        int w = Hud.w(name) + 12;
        button(ctx, mx, my, x, 6, w, 18, name, () -> openFolder(target, true));
        return x + w + 4;
    }

    private void addFile(Path path) {
        try {
            selected = Pictures.add(path);
            browsing = false;
            message = "";
        } catch (Exception e) {
            message = "Не добавлено: " + e.getMessage();
        }
    }

    /** Файлы, брошенные мышью в окно игры. */
    @Override
    public void onFilesDropped(List<Path> paths) {
        for (Path p : paths) addFile(p);
    }

    private void button(DrawContext ctx, int mx, int my, int x, int y, int w, int h, String label, Runnable action) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        Ui.rect(ctx, x, y, w, h, 4, hover ? Ui.FIELD_HOVER : Ui.FIELD);
        Hud.text(ctx, label, x + (w - Hud.w(label)) / 2, y + (h - 8) / 2, Ui.TEXT);
        buttons.add(new Button(x, y, w, h, action));
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (Button b : buttons) {
            if (mx >= b.x() && mx < b.x() + b.w() && my >= b.y() && my < b.y() + b.h()) {
                b.action().run();
                return true;
            }
        }
        if (!browsing) {
            selected = null;
            List<Pictures.Picture> list = Pictures.placed();
            for (int i = list.size() - 1; i >= 0; i--) {          // верхняя картинка нарисована последней
                Pictures.Picture p = list.get(i);
                double x = p.x * width, y = p.y * height;
                if (mx >= x && my >= y && mx < x + p.w && my < y + Pictures.height(p)) {
                    selected = p;
                    dragging = true;
                    grabX = mx - x;
                    grabY = my - y;
                    break;
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!dragging || selected == null) return false;
        selected.x = (float) Math.max(0, Math.min(1 - 8.0 / width, (mx - grabX) / width));
        selected.y = (float) Math.max(0, Math.min(1 - 8.0 / height, (my - grabY) / height));
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragging) Pictures.save();
        dragging = false;
        return true;
    }
}
