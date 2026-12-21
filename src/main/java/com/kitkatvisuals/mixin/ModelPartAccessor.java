package com.kitkatvisuals.mixin;

import net.minecraft.client.model.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** Доступ к приватным полям ModelPart: кубоиды и дочерние части. Нужен, чтобы разобрать модель на части при смерти. */
@Mixin(ModelPart.class)
public interface ModelPartAccessor {
    @Accessor("cuboids")
    List<ModelPart.Cuboid> kitkat$cuboids();

    @Accessor("children")
    Map<String, ModelPart> kitkat$children();
}
