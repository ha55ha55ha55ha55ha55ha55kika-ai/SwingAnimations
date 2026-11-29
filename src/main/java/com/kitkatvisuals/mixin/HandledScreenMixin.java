package com.kitkatvisuals.mixin;

import com.kitkatvisuals.input.KeyBinds;
import com.kitkatvisuals.module.ItemScrollerModule;
import com.kitkatvisuals.module.LockSlotModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** LockSlot (блокировка слотов) и ItemScroller (shift-проводка по слотам). Все хуки с require = 0 и try/catch. */
@Mixin(HandledScreen.class)
public abstract class HandledScreenMixin {
    @Shadow protected Slot focusedSlot;

    @Shadow protected abstract Slot getSlotAt(double x, double y);

    @Shadow protected abstract void onMouseClick(Slot slot, int slotId, int button, SlotActionType actionType);

    @Inject(method = "onMouseClick(Lnet/minecraft/screen/slot/Slot;IILnet/minecraft/screen/slot/SlotActionType;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void swa$lock(Slot slot, int slotId, int button, SlotActionType type, CallbackInfo ci) {
        try {
            LockSlotModule m = ModuleManager.lockSlot;
            if (m == null || !m.isEnabled() || type == SlotActionType.CLONE) return;
            if (type == SlotActionType.SWAP && (button >= 0 && button < 9 || button == 40) && m.isLocked(button)) {
                ci.cancel();
                return;
            }
            if (slot != null && slot.inventory instanceof PlayerInventory && m.isLocked(slot.getIndex())) ci.cancel();
        } catch (Throwable ignored) {
            // косметика/удобство: при сбое просто не блокируем
        }
    }

    @Inject(method = "keyPressed(III)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void swa$lockKey(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        try {
            LockSlotModule m = ModuleManager.lockSlot;
            if (m == null || !m.isEnabled() || KeyBinds.LOCK == null || !KeyBinds.LOCK.matchesKey(keyCode, scanCode)) return;
            Slot s = focusedSlot;
            if (s != null && s.inventory instanceof PlayerInventory) {
                m.toggleLock(s.getIndex());
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
            // не критично
        }
    }

    @Inject(method = "drawSlot(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/screen/slot/Slot;)V",
            at = @At("TAIL"), require = 0)
    private void swa$drawLock(DrawContext ctx, Slot slot, CallbackInfo ci) {
        try {
            LockSlotModule m = ModuleManager.lockSlot;
            if (m == null || !m.isEnabled() || !(slot.inventory instanceof PlayerInventory) || !m.isLocked(slot.getIndex())) return;
            ctx.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, 0x55FF3030);
            ctx.fill(slot.x, slot.y, slot.x + 16, slot.y + 1, 0xCCFF5050);
            ctx.fill(slot.x, slot.y + 15, slot.x + 16, slot.y + 16, 0xCCFF5050);
            ctx.fill(slot.x, slot.y, slot.x + 1, slot.y + 16, 0xCCFF5050);
            ctx.fill(slot.x + 15, slot.y, slot.x + 16, slot.y + 16, 0xCCFF5050);
        } catch (Throwable ignored) {
            // не критично
        }
    }

    @Inject(method = "mouseDragged(DDIDD)Z", at = @At("HEAD"), require = 0)
    private void swa$scroll(double mx, double my, int button, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        try {
            ItemScrollerModule m = ModuleManager.itemScroller;
            if (m == null || !m.isEnabled() || button != 0 || !Screen.hasShiftDown()) return;
            Slot s = getSlotAt(mx, my);
            if (s == null || !s.hasStack() || s == m.lastSlot) return;
            if (Screen.hasControlDown()) {
                if (m.dragItem == null) m.dragItem = s.getStack().getItem();
                else if (s.getStack().getItem() != m.dragItem) return;
            }
            long now = System.currentTimeMillis();
            if (now - m.lastTime < m.delayMs()) return;
            m.lastSlot = s;
            m.lastTime = now;
            onMouseClick(s, s.id, 0, SlotActionType.QUICK_MOVE);
        } catch (Throwable ignored) {
            // не критично
        }
    }

    @Inject(method = "mouseReleased(DDI)Z", at = @At("HEAD"), require = 0)
    private void swa$scrollEnd(double mx, double my, int button, CallbackInfoReturnable<Boolean> cir) {
        ItemScrollerModule m = ModuleManager.itemScroller;
        if (m != null) {
            m.lastSlot = null;
            m.dragItem = null;
            m.stopHold();
        }
    }

    /** ItemScroller: Shift + ЛКМ на слоте запускает непрерывный перенос, пока кнопка зажата. */
    @Inject(method = "mouseClicked(DDI)Z", at = @At("HEAD"), require = 0)
    private void swa$holdStart(double mx, double my, int button, CallbackInfoReturnable<Boolean> cir) {
        try {
            ItemScrollerModule m = ModuleManager.itemScroller;
            if (m == null || !m.isEnabled() || button != 0 || (Object) this instanceof CreativeInventoryScreen) return;
            if (!Screen.hasShiftDown() || Screen.hasControlDown()) return;
            Slot s = getSlotAt(mx, my);
            if (s != null) m.startHold((HandledScreen<?>) (Object) this, s);
        } catch (Throwable ignored) {
            // не критично
        }
    }

    /** ItemScroller: каждый кадр продолжает перенос, пока зажаты Shift и ЛКМ. */
    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("HEAD"), require = 0)
    private void swa$holdTick(DrawContext ctx, int mx, int my, float delta, CallbackInfo ci) {
        try {
            ItemScrollerModule m = ModuleManager.itemScroller;
            if (m != null) m.tickHold((HandledScreen<?>) (Object) this);
        } catch (Throwable ignored) {
            // не критично
        }
    }

    /** ItemScroller: колесо над слотом переносит предметы между инвентарями. */
    @Inject(method = "mouseScrolled(DDDD)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void swa$itemScroll(double mx, double my, double h, double v, CallbackInfoReturnable<Boolean> cir) {
        try {
            ItemScrollerModule m = ModuleManager.itemScroller;
            if (m == null || !m.isEnabled() || (Object) this instanceof CreativeInventoryScreen) return;
            Slot s = focusedSlot;
            if (s != null && m.scroll((HandledScreen<?>) (Object) this, s, v)) cir.setReturnValue(true);
        } catch (Throwable ignored) {
            // удобство: при сбое колесо работает как в ванили
        }
    }

    /** ItemScroller: Ctrl + Shift + ЛКМ переносит все одинаковые предметы. */
    @Inject(method = "mouseClicked(DDI)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void swa$massMove(double mx, double my, int button, CallbackInfoReturnable<Boolean> cir) {
        try {
            ItemScrollerModule m = ModuleManager.itemScroller;
            if (m == null || !m.isEnabled() || button != 0 || (Object) this instanceof CreativeInventoryScreen) return;
            if (!Screen.hasControlDown() || !Screen.hasShiftDown()) return;
            Slot s = getSlotAt(mx, my);
            if (s != null && m.moveAllMatching((HandledScreen<?>) (Object) this, s)) {
                m.lastSlot = s;
                m.lastTime = System.currentTimeMillis();
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
            // не критично
        }
    }

    /** ItemScroller: Ctrl + Shift + Q выбрасывает все одинаковые предметы. */
    @Inject(method = "keyPressed(III)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void swa$dropMatching(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        try {
            ItemScrollerModule m = ModuleManager.itemScroller;
            if (m == null || !m.isEnabled() || (Object) this instanceof CreativeInventoryScreen) return;
            if (!Screen.hasControlDown() || !Screen.hasShiftDown()) return;
            if (!MinecraftClient.getInstance().options.dropKey.matchesKey(keyCode, scanCode)) return;
            Slot s = focusedSlot;
            if (s != null && m.dropAllMatching((HandledScreen<?>) (Object) this, s)) cir.setReturnValue(true);
        } catch (Throwable ignored) {
            // не критично
        }
    }
}
