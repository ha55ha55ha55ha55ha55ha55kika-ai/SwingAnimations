package com.kitkatvisuals.module;

/** Растянутый экран: множитель ширины картинки мира. 1.0 = как обычно. Применяется в AspectRatioMixin. */
public final class AspectRatioModule extends Module {
    public final Setting.Num stretch = add(new Setting.Num("stretch", "Stretch", 1.25f, 0.75f, 1.75f, 0.05f));

    public AspectRatioModule() {
        super("aspect_ratio", "AspectRatio", "render");
    }
}
