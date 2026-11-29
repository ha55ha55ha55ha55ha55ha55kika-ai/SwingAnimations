package com.kitkatvisuals.breasts;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectUtil;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.passive.PigEntity;
import net.minecraft.entity.vehicle.AbstractMinecartEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Физика груди. Порт BreastPhysics из Wildfire's Female Gender Mod (LGPL-3.0, (c) WildfireRomeo)
 * под Minecraft 1.21.4 / Yarn. Упрощено: нет брони с сопротивлением и отдельной физики левой/правой
 * (всегда «uniboob»). Тикать ровно один раз за игровой тик (см. BreastsModule.update).
 */
public final class BreastPhysics {
    private float bounceVelX, targetBounceX, velocityX, positionX, prePositionX;
    private float bounceVel, targetBounceY, velocity, positionY, prePositionY;
    private float bounceRotVel, targetRotVel, rotVelocity, bounceRotation, preBounceRotation;
    private float breastSize, preBreastSize;

    private EntityPose lastPose;
    private int lastSwingDuration = 6, lastSwingTick = 0;
    private Vec3d prePos;
    private int randomB = 1;
    private double lastVerticalMoveVelocity;
    /** Тик сущности, на котором физика обновлялась в последний раз (защита от двойного тика за кадр). */
    public int lastAge = Integer.MIN_VALUE;

    private static boolean vehicleSuppressesRotation(Entity vehicle) {
        return vehicle instanceof net.minecraft.entity.passive.ChickenEntity
                || (vehicle instanceof AbstractHorseEntity h && !h.isSaddled());
    }

    private float calcRotation(LivingEntity e, float bounceIntensity) {
        Entity vehicle = e.getVehicle();
        if (vehicle != null) {
            if (vehicleSuppressesRotation(vehicle)) return 0f;
            if (vehicle.hasControllingPassenger() || vehicle instanceof BoatEntity) {
                return -((vehicle.getYaw() - vehicle.prevYaw) / 15f) * bounceIntensity;
            }
        }
        return -((e.bodyYaw - e.prevBodyYaw) / 15f) * bounceIntensity;
    }

    public void update(LivingEntity e, float targetSizeCfg, float bounceMul, float floppiness, boolean physicsOn) {
        prePositionY = positionY;
        prePositionX = positionX;
        preBounceRotation = bounceRotation;
        preBreastSize = breastSize;

        if (prePos == null) {
            prePos = e.getPos();
            breastSize = targetSizeCfg;
            preBreastSize = breastSize;
            return;
        }

        float targetBreastSize = targetSizeCfg;
        float breastWeight = targetBreastSize * 1.25f;
        breastSize += (breastSize < targetBreastSize) ? Math.abs(breastSize - targetBreastSize) / 2f
                : -Math.abs(breastSize - targetBreastSize) / 2f;

        Vec3d motion = e.getPos().subtract(prePos);
        prePos = e.getPos();
        if (!physicsOn) {
            // без физики: плавно возвращаем всё в покой
            targetBounceY = breastWeight;
            targetBounceX = 0;
            targetRotVel = 0;
            finishTick(floppiness);
            return;
        }

        float bounceIntensity = targetBreastSize * 3f * Math.round(bounceMul * 3 * 100) / 100f;

        tickMovement(e, motion, bounceIntensity, breastWeight);
        tickPose(e, bounceIntensity);
        tickVehicle(e, bounceIntensity, breastWeight);
        tickArmSwing(e, bounceIntensity);
        finishTick(floppiness);
    }

    private void tickMovement(LivingEntity e, Vec3d motion, float bounceIntensity, float breastWeight) {
        double vert = e.getVelocity().y;
        if ((lastVerticalMoveVelocity <= 0 && vert > 0) || (lastVerticalMoveVelocity < 0 && vert == 0)) {
            randomB = ThreadLocalRandom.current().nextBoolean() ? -1 : 1;
        }
        lastVerticalMoveVelocity = vert;

        targetBounceY = (float) motion.y * bounceIntensity;
        targetBounceY += breastWeight;

        targetRotVel = calcRotation(e, bounceIntensity);
        targetRotVel += (float) motion.y * bounceIntensity * randomB;

        targetBounceX = -calcRotation(e, bounceIntensity) / 10f;

        float speedValue = (float) e.getVelocity().lengthSquared() / 0.2F;
        speedValue = speedValue * speedValue * speedValue;
        if (speedValue < 1.0F) speedValue = 1.0F;
        targetBounceY += MathHelper.cos(e.limbAnimator.getPos() * 0.6662F + (float) Math.PI) * 0.5F
                * e.limbAnimator.getSpeed() * 0.5F / speedValue;
    }

    private void tickPose(LivingEntity e, float bounceIntensity) {
        EntityPose pose = e.getPose();
        if (pose != lastPose) {
            if (pose == EntityPose.CROUCHING || lastPose == EntityPose.CROUCHING) {
                targetBounceY += bounceIntensity;
            } else if (pose == EntityPose.SLEEPING || lastPose == EntityPose.SLEEPING) {
                targetBounceY = bounceIntensity;
            }
            lastPose = pose;
        }
    }

    private void tickVehicle(LivingEntity e, float bounceIntensity, float breastWeight) {
        Entity v = e.getVehicle();
        if (v == null) return;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        float speed = (float) v.getVelocity().lengthSquared();
        if (v instanceof AbstractMinecartEntity) {
            if (speed > 0.2F && rnd.nextDouble() * speed < 0.5F) {
                targetBounceY = (rnd.nextBoolean() ? -bounceIntensity : bounceIntensity) / 6f;
                targetBounceY += breastWeight;
            }
        } else if (v instanceof AbstractHorseEntity) {
            if (v.age % clampMovement(speed) == 5 && speed > 0.05f) {
                targetBounceY = bounceIntensity / 4f;
                targetBounceY += breastWeight;
            }
        } else if (v instanceof PigEntity) {
            if (v.age % clampMovement(speed) == 5 && speed > 0.002f) {
                targetBounceY = (bounceIntensity * MathHelper.clamp(speed * 75, 0.1f, 1f)) / 4f;
                targetBounceY += breastWeight;
            }
        }
    }

    private static int clampMovement(float movement) {
        return Math.max((int) (10 - 2 * movement), 1);
    }

    /** Длительность взмаха с учётом спешки/усталости (как в ванили). */
    private static int swingDuration(LivingEntity e) {
        if (StatusEffectUtil.hasHaste(e)) return 6 - (1 + StatusEffectUtil.getHasteAmplifier(e));
        if (e.hasStatusEffect(StatusEffects.MINING_FATIGUE)) {
            return 6 + (1 + e.getStatusEffect(StatusEffects.MINING_FATIGUE).getAmplifier()) * 2;
        }
        return 6;
    }

    private void tickArmSwing(LivingEntity e, float bounceIntensity) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        boolean swinging = e.handSwinging;
        int duration = Math.max(swingDuration(e), 1);
        int tick = e.handSwingTicks;
        Arm mainArm = e.getMainArm();
        Arm arm = e.preferredHand == net.minecraft.util.Hand.MAIN_HAND ? mainArm : mainArm.getOpposite();

        float rawAmp;
        if (duration < 6) rawAmp = 0.15f * (6 - duration);
        else if (duration > 6) rawAmp = -0.055f * (duration - 6);
        else rawAmp = 0f;
        float reduced = rawAmp < 0 ? 1 + (rawAmp / 1.5f) : (float) Math.pow(1 + rawAmp, -0.65);
        float xAmp = MathHelper.clamp(reduced, 0.25f, 1.225f);

        if ((duration > 1 || lastSwingDuration > 1) && e.getPose() != EntityPose.SLEEPING) {
            float amplifier = MathHelper.clamp(1 + rawAmp, 0.6f, 1.3f);
            int swingTickDelta = tick - lastSwingTick;
            float swingProgress = distanceFromMedian(0, lastSwingDuration, MathHelper.clamp(lastSwingTick, 0, lastSwingDuration));
            Arm toward = swingProgress > -0.2f ? arm.getOpposite() : arm;

            int everyNth = MathHelper.clamp(duration - 1, 1, 5);
            if (swinging && e.age % everyNth == 0) {
                targetBounceY += (rnd.nextBoolean() ? -0.25f : 0.25f) * amplifier * bounceIntensity;
                targetBounceX = 0.325f * xAmp * bounceIntensity * (arm == Arm.RIGHT ? -1f : 1f);
            }
            if (swingTickDelta < 0 && lastSwingTick != lastSwingDuration - 1) {
                targetRotVel += (arm == Arm.RIGHT ? -4f : 4f) * Math.abs(swingProgress) * bounceIntensity;
            } else if (swinging && duration > 1) {
                targetRotVel += (toward == Arm.RIGHT ? -0.2f : 0.2f) * amplifier * bounceIntensity;
            }
            lastSwingTick = tick;
        }
        if (!swinging) lastSwingTick = 0;
        lastSwingDuration = duration;
    }

    private void finishTick(float percent) {
        float bounceAmount = 0.45f * (1f - percent) + 0.15f;
        bounceAmount = MathHelper.clamp(bounceAmount, 0.15f, 0.6f);
        float delta = 2.25f - bounceAmount;

        float distanceFromMin = Math.abs(bounceVel + 1.5f) * 0.5f;
        float distanceFromMax = Math.abs(bounceVel - 2.65f) * 0.5f;
        if (bounceVel < -0.5f) targetBounceY += distanceFromMin;
        if (bounceVel > 2.5f) targetBounceY -= distanceFromMax;

        targetBounceY = MathHelper.clamp(targetBounceY, -1.5f, 2.5f);
        targetRotVel = MathHelper.clamp(targetRotVel, -25f, 25f);

        velocity = MathHelper.lerp(bounceAmount, velocity, (targetBounceY - bounceVel) * delta);
        bounceVel += velocity * percent * 1.1625f;

        velocityX = MathHelper.lerp(bounceAmount, velocityX, (targetBounceX - bounceVelX) * delta);
        bounceVelX += velocityX * percent;

        rotVelocity = MathHelper.lerp(bounceAmount, rotVelocity, (targetRotVel - bounceRotVel) * delta);
        bounceRotVel += rotVelocity * percent;

        bounceRotation = bounceRotVel;
        positionX = bounceVelX;
        positionY = bounceVel;

        if (positionY < -0.5f) positionY = -0.5f;
        if (positionY > 1.5f) {
            positionY = 1.5f;
            velocity = 0;
        }
    }

    private static float distanceFromMedian(int p1, int p2, float point) {
        if (point == p1 || point == p2) return 0;
        float median = (p2 - p1) / 2f;
        point -= p1;
        if (point > median) point = -(median - (point - median));
        return point / median;
    }

    // --- значения с интерполяцией между тиками ---
    public float posY(float t) { return MathHelper.lerp(t, prePositionY, positionY); }
    public float posX(float t) { return MathHelper.lerp(t, prePositionX, positionX); }
    public float rot(float t) { return MathHelper.lerp(t, preBounceRotation, bounceRotation); }
    public float size(float t) { return MathHelper.lerp(t, preBreastSize, breastSize); }
}
