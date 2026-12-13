package com.ancientkira.mca.compat;

import com.ancientkira.mca.MCA;
import com.ancientkira.mca.client.model.VillagerEntityBaseModelMCA;
import com.ancientkira.mca.client.render.VillagerRenderState;
import com.ancientkira.mca.client.render.VillagerStateHolder;
import com.ancientkira.mca.client.render.VillagerVisuals;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Optional client bridge for Punchy! Moves (modid: punchy_moves).
 * Uses reflection only so MCArem has zero hard dependency and bundles no third-party assets.
 */
public final class PunchyMovesCompat {
    private static final String MOD_ID = "punchy_moves";
    private static boolean initialized;
    private static boolean available;

    private static Field animationsField;

    private static Method libEmotesMethod;
    private static Method libClipMethod;
    private static Method libActionMethod;
    private static Method libClipForMethod;
    private static Method libHandedClipForMethod;
    private static Method libHandedActionMethod;
    private static Method libLocomotionMethod;
    private static Method handedAnimationClipMethod;
    private static Method handedAnimationMirrorMethod;
    private static Method locomotionClipClipMethod;
    private static Method locomotionClipMultiplierMethod;
    private static Method locomotionClipAddMethod;
    private static Method locomotionClipReverseMethod;
    private static Method catalogEntriesMethod;
    private static Method emoteIdMethod;
    private static Method emoteDisplayNameMethod;
    private static Method emoteAnimationMethod;
    private static Method emoteFaceMethod;
    private static Method clipLengthMethod;
    private static Method clipLoopMethod;
    private static Method clipSampleMethod;
    private static Method clipBonesMethod;
    private static Method posePositionMethod;
    private static Method poseRotationMethod;
    private static Method poseScaleMethod;

    private static final Map<Integer, ActiveEmote> ACTIVE_EMOTES = new ConcurrentHashMap<>();
    private static final Map<Integer, EmoteRef> DANCE_CHOICES = new ConcurrentHashMap<>();

    private record EmoteRef(String clipName, String faceName) {}
    private record HandedClip(Object clip, boolean mirror) {}
    private record ActiveEmote(String clipName, String faceName, long startMs, long durationMs) {}
    public record FacePose(float leftLid, float rightLid, float pupilX, float pupilY) {}
    private record Playback(String clipName, Object clip, String faceName, float timeSec, boolean forceLoop) {}

    private PunchyMovesCompat() {}

    public static boolean isLoaded() {
        return MCA.platformHelper.isModLoaded(MOD_ID);
    }

    private static boolean ensureInit() {
        if (initialized) return available;
        initialized = true;
        if (!isLoaded()) {
            available = false;
            return false;
        }
        try {
            Class<?> engineCls = Class.forName("punchymoves.client.PlayerAnimationEngine");
            animationsField = engineCls.getDeclaredField("animations");
            animationsField.setAccessible(true);

            Class<?> libCls = Class.forName("punchymoves.client.animation.AnimationLibrary");
            libEmotesMethod = libCls.getMethod("emotes");
            libClipMethod = libCls.getMethod("clip", String.class);
            try {
                libActionMethod = libCls.getMethod("action", String.class);
                libClipForMethod = libCls.getMethod("clipFor", net.minecraft.world.item.ItemStack.class, String.class);
                libHandedClipForMethod = libCls.getMethod("handedClipFor", net.minecraft.world.item.ItemStack.class, String.class, boolean.class);
                libHandedActionMethod = libCls.getMethod("handedAction", String.class, boolean.class);
                libLocomotionMethod = libCls.getMethod("locomotion", String.class, Map.class);
            } catch (NoSuchMethodException ignored) {
                // Older Moves versions can still provide emotes even when their clip-binding API differs.
            }

            Class<?> catalogCls = Class.forName("punchymoves.client.animation.AnimationLibrary$EmoteCatalog");
            catalogEntriesMethod = catalogCls.getMethod("entries");

            Class<?> emoteCls = Class.forName("punchymoves.client.animation.AnimationLibrary$Emote");
            emoteIdMethod = emoteCls.getMethod("id");
            emoteDisplayNameMethod = emoteCls.getMethod("displayName");
            emoteAnimationMethod = emoteCls.getMethod("animation");
            emoteFaceMethod = emoteCls.getMethod("face");

            Class<?> clipCls = Class.forName("punchymoves.client.animation.AnimationLibrary$Clip");
            try {
                handedAnimationClipMethod = Class.forName("punchymoves.client.animation.AnimationLibrary$HandedAnimation").getMethod("clip");
                handedAnimationMirrorMethod = Class.forName("punchymoves.client.animation.AnimationLibrary$HandedAnimation").getMethod("mirror");
                Class<?> locomotionClipCls = Class.forName("punchymoves.client.animation.AnimationLibrary$LocomotionClip");
                locomotionClipClipMethod = locomotionClipCls.getMethod("clip");
                locomotionClipMultiplierMethod = locomotionClipCls.getMethod("multiplier");
                locomotionClipAddMethod = locomotionClipCls.getMethod("add");
                locomotionClipReverseMethod = locomotionClipCls.getMethod("reverse");
            } catch (ReflectiveOperationException ignored) {
                // Optional full-body player-animation bridge; retain the existing emote bridge.
            }
            clipLengthMethod = clipCls.getMethod("length");
            clipLoopMethod = clipCls.getMethod("loop");
            clipSampleMethod = clipCls.getMethod("sample", String.class, float.class);
            clipBonesMethod = clipCls.getMethod("bones");

            Class<?> poseCls = Class.forName("punchymoves.client.animation.AnimationLibrary$Pose");
            posePositionMethod = poseCls.getMethod("position");
            poseRotationMethod = poseCls.getMethod("rotation");
            poseScaleMethod = poseCls.getMethod("scale");

            available = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            available = false;
        }
        return available;
    }

    private static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "").trim();
    }

    private static EmoteRef findEmote(Object lib, String... targetNames) {
        try {
            Object catalog = libEmotesMethod.invoke(lib);
            if (catalog == null) return null;
            Object entriesObj = catalogEntriesMethod.invoke(catalog);
            if (!(entriesObj instanceof List<?> entries)) return null;
            for (String target : targetNames) {
                String normTarget = normalize(target);
                for (Object entry : entries) {
                    String id = normalize((String) emoteIdMethod.invoke(entry));
                    String display = normalize((String) emoteDisplayNameMethod.invoke(entry));
                    if (id.equals(normTarget) || display.equals(normTarget)
                            || id.contains(normTarget) || display.contains(normTarget)) {
                        String anim = (String) emoteAnimationMethod.invoke(entry);
                        String face = (String) emoteFaceMethod.invoke(entry);
                        if (anim != null && !anim.isBlank()) {
                            return new EmoteRef(anim, face == null ? "" : face);
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    /**
     * Triggers Punchy! Moves's "Hello" (non-relative) or "Hello Both Arms" (relative) emote on a villager.
     */
    public static void triggerGreetingEmote(int villagerId, boolean relative) {
        if (villagerId < 0 || !ensureInit()) return;
        try {
            Object lib = animationsField.get(null);
            if (lib == null) return;
            EmoteRef ref = relative
                    ? findEmote(lib, "Hello Both Arms", "hello_both_arms", "Hello")
                    : findEmote(lib, "Hello", "hello");
            if (ref == null) return;
            Object clip = libClipMethod.invoke(lib, ref.clipName());
            if (clip == null) return;
            float len = ((Number) clipLengthMethod.invoke(clip)).floatValue();
            long durationMs = (long) Math.max(2000.0F, Math.min(len * 1000.0F, 5000.0F));
            ACTIVE_EMOTES.put(villagerId, new ActiveEmote(ref.clipName(), ref.faceName(), System.currentTimeMillis(), durationMs));
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static EmoteRef getOrPickDanceEmote(Object lib, int villagerId) {
        EmoteRef cached = DANCE_CHOICES.get(villagerId);
        if (cached != null) return cached;
        try {
            Object catalog = libEmotesMethod.invoke(lib);
            Object entriesObj = catalog == null ? null : catalogEntriesMethod.invoke(catalog);
            if (entriesObj instanceof List<?> entries) {
                List<EmoteRef> candidates = new java.util.ArrayList<>();
                for (Object entry : entries) {
                    String id = normalize((String) emoteIdMethod.invoke(entry));
                    String display = normalize((String) emoteDisplayNameMethod.invoke(entry));
                    String label = id + " " + display;
                    if (!(label.contains("dance") || label.contains("shuffle") || label.contains("groove"))
                            || label.contains("shuuba") || label.contains("shuba")) continue;
                    String animation = (String) emoteAnimationMethod.invoke(entry);
                    if (animation == null || animation.isBlank()) continue;
                    String face = (String) emoteFaceMethod.invoke(entry);
                    candidates.add(new EmoteRef(animation, face == null ? "" : face));
                }
                if (!candidates.isEmpty()) {
                    EmoteRef chosen = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
                    DANCE_CHOICES.put(villagerId, chosen);
                    return chosen;
                }
            }
            // The common example pack only includes this dance. Keep it available as a
            // fallback, but only while MCA has explicitly put a non-hostile villager
            // into its jukebox dance state.
            EmoteRef shuuba = findEmote(lib, "Shuuba Dance", "shuuba_dance", "shuuba");
            if (shuuba != null) DANCE_CHOICES.put(villagerId, shuuba);
            return shuuba;
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static boolean shouldDance(VillagerRenderState state) {
        return state != null && !state.mcaNoEmotes && state.isVillageDancing && !state.isKidnapped && !state.isPassenger
                && state.panicAnimationProgress <= 0.0F;
    }

    public static boolean isDancingWithEmote(VillagerRenderState state) {
        if (!shouldDance(state) || !ensureInit()) return false;
        try {
            Object lib = animationsField.get(null);
            if (lib == null) return false;
            VillagerVisuals visuals = VillagerStateHolder.require(state).mca$getVisuals();
            if (visuals == null) return false;
            return getOrPickDanceEmote(lib, visuals.entityId()) != null;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    public static String getActiveFaceExpression(VillagerRenderState state) {
        if (state == null || state.mcaNoEmotes || !ensureInit()) return "";
        VillagerVisuals visuals = VillagerStateHolder.require(state).mca$getVisuals();
        if (visuals == null) return "";
        int id = visuals.entityId();
        ActiveEmote active = ACTIVE_EMOTES.get(id);
        if (active != null && System.currentTimeMillis() - active.startMs() < active.durationMs()) {
            return active.faceName();
        }
        if (shouldDance(state)) {
            EmoteRef dance = DANCE_CHOICES.get(id);
            if (dance != null) return dance.faceName();
        } else {
            DANCE_CHOICES.remove(id);
        }
        return "";
    }

    /** Encodes the eye channels of the current Punchy clip for MCA's layered face renderer. */
    public static String getFaceExpressionKey(VillagerRenderState state) {
        FacePose pose = getFacePose(state);
        if (pose == null) return "";
        int left = Math.round(pose.leftLid() * 8.0F);
        int right = Math.round(pose.rightLid() * 8.0F);
        int x = Math.round(pose.pupilX() * 2.0F);
        int y = Math.round(pose.pupilY() * 2.0F);
        return "pm_" + left + "_" + right + "_" + signed(x) + "_" + signed(y);
    }

    private static String signed(int value) { return value < 0 ? "n" + -value : "p" + value; }

    public static FacePose parseFaceExpressionKey(String key) {
        if (key == null || !key.startsWith("pm_")) return null;
        try {
            String[] parts = key.substring(3).split("_");
            if (parts.length != 4) return null;
            return new FacePose(Integer.parseInt(parts[0]) / 8.0F, Integer.parseInt(parts[1]) / 8.0F,
                    parseSigned(parts[2]) / 2.0F, parseSigned(parts[3]) / 2.0F);
        } catch (NumberFormatException ignored) { return null; }
    }

    private static int parseSigned(String value) {
        if (value.length() < 2) throw new NumberFormatException();
        int magnitude = Integer.parseInt(value.substring(1));
        return value.charAt(0) == 'n' ? -magnitude : magnitude;
    }

    private static FacePose getFacePose(VillagerRenderState state) {
        if (state == null || state.isPassenger || !ensureInit()) return null;
        VillagerVisuals visuals = VillagerStateHolder.require(state).mca$getVisuals();
        if (visuals == null || visuals.sleeping() || state.mcaCorpse) return null;
        try {
            Object lib = animationsField.get(null);
            if (lib == null) return null;
            Playback playback = playback(state, lib, visuals.entityId());
            if (playback == null) return null;
            Object clip = playback.clip() != null ? playback.clip()
                    : (playback.clipName() == null ? null : libClipMethod.invoke(lib, playback.clipName()));
            if (clip == null) return null;
            float length = ((Number) clipLengthMethod.invoke(clip)).floatValue();
            float time = playback.timeSec();
            boolean loop = playback.forceLoop() || (Boolean) clipLoopMethod.invoke(clip);
            if (loop && length > 0.0F) time = time % length;
            else if (length > 0.0F && time > length) return null;

            String face = normalize(playback.faceName());
            float left = 0.0F, right = 0.0F;
            if (face.equals("winkleft") || face.equals("wink_left")) left = 1.0F;
            if (face.equals("winkright") || face.equals("wink_right")) right = 1.0F;
            if (face.equals("sleepy") || face.equals("tired")) left = right = 0.45F;
            if (face.equals("closed") || face.equals("eyesclosed")) left = right = 1.0F;

            Vector3f lids = sampleFacePosition(clip, "face_lids", time);
            Vector3f leftLid = sampleFacePosition(clip, "face_lid_left", time);
            Vector3f rightLid = sampleFacePosition(clip, "face_lid_right", time);
            Vector3f pupils = sampleFacePosition(clip, "face_pupils", time);
            boolean hasLidChannels = hasFaceBone(clip, "face_lids")
                    || hasFaceBone(clip, "face_lid_left") || hasFaceBone(clip, "face_lid_right");
            boolean hasPupilChannel = hasFaceBone(clip, "face_pupils");
            float eyeTime = time + Math.floorMod(visuals.entityId(), 101) * 0.021F;
            float fallbackBlink = blinkAt(eyeTime);
            if (lids != null && hasFaceBone(clip, "face_lids")) left = right = Math.max(left, lids.y);
            else if (!hasLidChannels) left = right = Math.max(left, fallbackBlink);
            if (leftLid != null && hasFaceBone(clip, "face_lid_left")) left = Math.max(left, leftLid.y);
            if (rightLid != null && hasFaceBone(clip, "face_lid_right")) right = Math.max(right, rightLid.y);
            float pupilX = hasPupilChannel && pupils != null ? pupils.x : Mth.sin(eyeTime * 1.7F) * 0.5F;
            float pupilY = hasPupilChannel && pupils != null ? pupils.y : Mth.sin(eyeTime * 0.83F) * 0.25F;
            return new FacePose(Mth.clamp(left, 0.0F, 1.0F), Mth.clamp(right, 0.0F, 1.0F),
                    Mth.clamp(pupilX, -2.0F, 2.0F), Mth.clamp(pupilY, -2.0F, 2.0F));
        } catch (ReflectiveOperationException | LinkageError ignored) { return null; }
    }

    private static Vector3f sampleFacePosition(Object clip, String bone, float time) throws ReflectiveOperationException {
        Object pose = clipSampleMethod.invoke(clip, bone, time);
        if (pose == null) return null;
        return (Vector3f) posePositionMethod.invoke(pose);
    }

    private static boolean hasFaceBone(Object clip, String bone) throws ReflectiveOperationException {
        Object channels = clipBonesMethod.invoke(clip);
        return channels instanceof Map<?, ?> map && map.containsKey(bone);
    }

    private static float blinkAt(float time) {
        float phase = time - Mth.floor(time / 3.7F) * 3.7F;
        if (phase >= 0.16F) return 0.0F;
        return Mth.sin(Mth.PI * phase / 0.16F);
    }

    private static Playback playback(VillagerRenderState state, Object lib, int id) throws ReflectiveOperationException {
        long now = System.currentTimeMillis();
        ActiveEmote active = ACTIVE_EMOTES.get(id);
        if (active != null && now - active.startMs() < active.durationMs()) {
            return new Playback(active.clipName(), null, active.faceName(), (now - active.startMs()) / 1000.0F, false);
        }
        if (active != null) ACTIVE_EMOTES.remove(id);
        if (shouldDance(state)) {
            EmoteRef dance = getOrPickDanceEmote(lib, id);
            if (dance != null) return new Playback(dance.clipName(), null, dance.faceName(), state.ageInTicks / 20.0F, true);
        } else DANCE_CHOICES.remove(id);
        return resolveBodyFacePlayback(state, lib);
    }

    private static Playback resolveBodyFacePlayback(VillagerRenderState state, Object lib) throws ReflectiveOperationException {
        if (state.isKidnapped || state.isCastingSpell
                || state.hasPose(net.minecraft.world.entity.Pose.SLEEPING)) return null;
        float time = state.ageInTicks / 20.0F;
        Object clip = null;
        if (state.mcaHurt) clip = resolveActionClip(lib, "hurt_forward", "hurt");
        else if (state.mcaClimbing) clip = resolveActionClip(lib, "climbing", "climb");
        else if (state.isVisuallySwimming || state.mcaInWater) clip = resolveActionClip(lib, "swimming", "swim");
        else if (state.mcaFalling) clip = resolveActionClip(lib, "falling", "fall");
        else if (state.mcaJumping) clip = resolveActionClip(lib, "jump");
        else if (state.isCrouching) clip = resolveActionClip(lib, "crouch", "sneak");
        if (clip == null) {
            float speed = Math.max(0.0F, state.walkAnimationSpeed);
            if (speed > 0.02F) {
                Map<String, Float> vars = buildLocomotionVariables(state);
                List<?> loco = resolveLocomotion(lib, vars,
                        state.mcaRunning ? "sprinting" : state.isCrouching ? "crouching" : "walking",
                        "walking");
                if (loco != null && !loco.isEmpty() && locomotionClipClipMethod != null) {
                    clip = locomotionClipClipMethod.invoke(loco.get(0));
                }
                if (clip == null) {
                    String fallback = state.mcaStrafeLeft > state.mcaStrafeRight ? "sidestep_left"
                            : state.mcaStrafeRight > state.mcaStrafeLeft ? "sidestep_right" : "normal_forward";
                    clip = resolveActionClip(lib, fallback);
                }
            } else {
                clip = resolveActionClip(lib, "idle");
            }
        }
        return clip == null ? null : new Playback(null, clip, "", time, false);
    }

    private static Map<String, Float> buildLocomotionVariables(VillagerRenderState state) {
        Map<String, Float> variables = new java.util.HashMap<>();
        float speed = Math.max(0.0F, state.walkAnimationSpeed);
        float crouch = state.isCrouching ? 1.0F : 0.0F;
        float sprint = state.mcaRunning ? 1.0F : 0.0F;
        float swimming = (state.isVisuallySwimming || state.mcaInWater) ? 1.0F : 0.0F;
        variables.put("limb_speed", speed);
        variables.put("ground_speed", speed);
        variables.put("crouch_modifier", crouch);
        variables.put("is_crouching", crouch);
        variables.put("is_sneaking", crouch);
        variables.put("sprint_weight", sprint);
        variables.put("is_sprinting", sprint);
        variables.put("is_swimming", swimming);
        variables.put("in_water", state.mcaInWater ? 1.0F : 0.0F);
        variables.put("is_falling", state.mcaFalling ? 1.0F : 0.0F);
        variables.put("is_jumping", state.mcaJumping ? 1.0F : 0.0F);
        variables.put("is_climbing", state.mcaClimbing ? 1.0F : 0.0F);
        variables.put("is_on_ground", (!state.mcaFalling && !state.mcaJumping && !state.mcaClimbing) ? 1.0F : 0.0F);
        variables.put("rare_run", 0.0F);
        variables.put("sprint_elapsed", 0.0F);
        variables.put("locomotion_phase", state.walkAnimationPos);
        variables.put("stride_distance", state.walkAnimationPos);
        variables.put("forward", state.mcaForward);
        variables.put("backward", state.mcaBackward);
        variables.put("left", state.mcaStrafeLeft);
        variables.put("right", state.mcaStrafeRight);
        variables.put("direction_weight", Math.min(1.0F, speed));
        variables.put("age", state.ageInTicks / 20.0F);
        return variables;
    }

    private static Object resolveActionClip(Object lib, String... names) throws ReflectiveOperationException {
        for (String name : names) {
            if (name == null || name.isBlank()) continue;
            if (libActionMethod != null) {
                Object clip = libActionMethod.invoke(lib, name);
                if (clip != null) return clip;
            }
            if (libClipMethod != null) {
                Object clip = libClipMethod.invoke(lib, name);
                if (clip != null) return clip;
            }
        }
        return null;
    }

    private static List<?> resolveLocomotion(Object lib, Map<String, Float> variables, String... states) throws ReflectiveOperationException {
        if (libLocomotionMethod == null) return List.of();
        for (String stateName : states) {
            if (stateName == null || stateName.isBlank()) continue;
            Object clips = libLocomotionMethod.invoke(lib, stateName, variables);
            if (clips instanceof List<?> list && !list.isEmpty()) return list;
        }
        return List.of();
    }

    private static HandedClip resolveHandedItemClip(Object lib, net.minecraft.world.item.ItemStack stack,
                                                    boolean leftArm, String... actions) throws ReflectiveOperationException {
        for (String action : actions) {
            if (libHandedClipForMethod != null && handedAnimationClipMethod != null && handedAnimationMirrorMethod != null) {
                HandedClip handed = resolveHanded(libHandedClipForMethod.invoke(lib, stack, action, leftArm));
                if (handed != null && handed.clip() != null) return handed;
            }
            if (libClipForMethod != null) {
                Object clip = libClipForMethod.invoke(lib, stack, action);
                if (clip != null) return new HandedClip(clip, false);
            }
        }
        return null;
    }

    /** Applies Punchy! Moves' player clip bindings (including packs like Fluid & Foolish) to MCA's matching humanoid pose. */
    private static void applyPunchyPlayerAnimations(VillagerEntityBaseModelMCA model, VillagerRenderState state,
                                                    Object lib) throws ReflectiveOperationException {
        if (libActionMethod == null && libLocomotionMethod == null && libClipMethod == null) return;
        VillagerVisuals visuals = VillagerStateHolder.require(state).mca$getVisuals();
        if (visuals == null || visuals.baby()) return;
        if (state.isPassenger || state.isKidnapped || state.isCastingSpell
                || state.hasPose(net.minecraft.world.entity.Pose.SLEEPING) || state.isVillageDancing) return;

        Map<String, Float> variables = buildLocomotionVariables(state);
        float speed = Math.max(0.0F, state.walkAnimationSpeed);
        boolean moving = speed > 0.005F;
        float time = state.ageInTicks / 20.0F;

        // Pick one primary full-body pose so position/rotation offsets are never double-applied.
        if (state.mcaClimbing) {
            applyTimedClip(model, resolveActionClip(lib, "climbing", "climb"), time, 1.0F, false, false, true);
        } else if (state.isVisuallySwimming || state.mcaInWater) {
            applyTimedClip(model, resolveActionClip(lib, "swimming", "swim"), time, 1.0F, false, false, true);
        } else if (state.mcaFalling) {
            applyTimedClip(model, resolveActionClip(lib, "falling", "fall"), time, 1.0F, false, false, true);
        } else if (state.mcaJumping) {
            applyTimedClip(model, resolveActionClip(lib, "jump"), time, 1.0F, false, false, true);
        } else if (moving) {
            String primaryState = state.mcaRunning ? "sprinting"
                    : state.isCrouching ? "crouching" : "walking";
            List<?> locomotion = resolveLocomotion(lib, variables, primaryState, "walking");
            boolean applied = applyBlendedLocomotion(model, locomotion, time);
            if (!applied) {
                String direction = state.mcaStrafeLeft > state.mcaStrafeRight ? "sidestep_left"
                        : state.mcaStrafeRight > state.mcaStrafeLeft ? "sidestep_right"
                        : state.mcaRunning ? "sprint"
                        : state.isCrouching ? "crouch_walk" : "normal_forward";
                Object moveClip = resolveActionClip(lib, direction, "normal_forward", "walk");
                applyTimedClip(model, moveClip, time, 1.0F, false, false, true);
                if (state.mcaRunning) applyTimedClip(model, resolveActionClip(lib, "sprint_add"), time, 1.0F, false);
            }
            if (state.isCrouching && !"crouching".equals(primaryState)) {
                applyTimedClip(model, resolveActionClip(lib, "crouch", "sneak"), time, 0.5F, false, false, false);
            }
        } else if (state.isCrouching) {
            applyTimedClip(model, resolveActionClip(lib, "crouch", "sneak"), time, 1.0F, false, false, true);
        } else {
            Object idleClip = resolveActionClip(lib, "idle");
            if (idleClip != null) {
                applyTimedClip(model, idleClip, time, 1.0F, false, false, true);
            } else {
                applyBlendedLocomotion(model, resolveLocomotion(lib, variables, "idle"), time);
            }
        }

        if (state.mcaHurt) applyTimedClip(model, resolveActionClip(lib, "hurt_forward", "hurt"), time, 1.0F, false, false, false);

        boolean leftArmAction = state.mainArm == net.minecraft.world.entity.HumanoidArm.LEFT;
        net.minecraft.world.item.ItemStack hand = state.mcaMainHandItem;
        if (!state.isUsingItem) {
            if (!hand.isEmpty()) {
                HandedClip hold = resolveHandedItemClip(lib, hand, leftArmAction, "hold", "idle");
                if (hold != null) applyArmOnlyClip(model, hold.clip(), time, leftArmAction, hold.mirror());
            }
            if (!state.mcaOffHandItem.isEmpty()) {
                HandedClip offHold = resolveHandedItemClip(lib, state.mcaOffHandItem, !leftArmAction, "hold", "idle");
                if (offHold != null) applyArmOnlyClip(model, offHold.clip(), time, !leftArmAction, offHold.mirror());
            }
        } else {
            boolean useLeftArm = (state.mainArm == net.minecraft.world.entity.HumanoidArm.LEFT)
                    == (state.useItemHand == net.minecraft.world.InteractionHand.MAIN_HAND);
            net.minecraft.world.item.ItemStack usedStack = state.useItemHand == net.minecraft.world.InteractionHand.OFF_HAND
                    ? state.mcaOffHandItem : hand;
            HandedClip use = resolveHandedItemClip(lib, usedStack, useLeftArm, "use", "charge", "hold");
            if (use == null && libHandedActionMethod != null) {
                use = new HandedClip(libHandedActionMethod.invoke(lib, "use", useLeftArm), false);
            }
            if (use != null && use.clip() != null) applyArmOnlyClip(model, use.clip(), time, useLeftArm, use.mirror());
        }

        if (state.mcaSwinging && state.mcaAttackProgress > 0.0F) {
            Object attack = null;
            boolean mirror = false;
            String combatAction = state.mcaAttacking ? "attack" : "mining";
            String fallbackAction = state.mcaAttacking ? "mining" : "attack";
            for (String action : List.of("throw", "release", combatAction, fallbackAction)) {
                HandedClip handedAttack = resolveHandedItemClip(lib, hand, leftArmAction, action);
                if (handedAttack != null && handedAttack.clip() != null) {
                    attack = handedAttack.clip();
                    mirror = handedAttack.mirror();
                    break;
                }
                if (libHandedActionMethod != null) attack = libHandedActionMethod.invoke(lib, action, leftArmAction);
                if (attack == null) attack = resolveActionClip(lib, action);
                if (attack != null) break;
            }
            if (attack != null) {
                float attackTime = ((Number) clipLengthMethod.invoke(attack)).floatValue()
                        * Mth.clamp(state.mcaAttackProgress, 0.0F, 1.0F);
                applyArmOnlyClip(model, attack, attackTime, leftArmAction, mirror);
            }
        }
    }

    private static boolean applyBlendedLocomotion(VillagerEntityBaseModelMCA model, List<?> locomotion,
                                                  float baseTime) throws ReflectiveOperationException {
        if (locomotion == null || locomotion.isEmpty()
                || locomotionClipClipMethod == null || locomotionClipMultiplierMethod == null
                || locomotionClipAddMethod == null || locomotionClipReverseMethod == null) {
            return false;
        }
        float totalWeight = 0.0F;
        for (Object resolved : locomotion) {
            Object clip = locomotionClipClipMethod.invoke(resolved);
            float w = ((Number) locomotionClipMultiplierMethod.invoke(resolved)).floatValue();
            if (clip != null && w > 0.0001F) totalWeight += w;
        }
        if (totalWeight <= 0.0001F) return false;

        // Normalize weights and blend each bone from its rest pose in a single pass.
        List<Object> clips = new java.util.ArrayList<>(locomotion.size());
        List<Float> times = new java.util.ArrayList<>(locomotion.size());
        List<Float> weights = new java.util.ArrayList<>(locomotion.size());
        List<Object> additives = new java.util.ArrayList<>();
        List<Float> additiveWeights = new java.util.ArrayList<>();
        for (Object resolved : locomotion) {
            Object clip = locomotionClipClipMethod.invoke(resolved);
            float w = ((Number) locomotionClipMultiplierMethod.invoke(resolved)).floatValue();
            if (clip == null || w <= 0.0001F) continue;
            float normW = w / totalWeight;
            float t = clipTime(clip, baseTime, false);
            if ((Boolean) locomotionClipReverseMethod.invoke(resolved)) {
                float length = ((Number) clipLengthMethod.invoke(clip)).floatValue();
                if (length > 0.0F) t = length - t;
            }
            clips.add(clip);
            times.add(t);
            weights.add(normW);
            Object add = locomotionClipAddMethod.invoke(resolved);
            if (add != null) {
                additives.add(add);
                additiveWeights.add(normW);
            }
        }
        if (clips.isEmpty()) return false;

        blendBone(clips, times, weights, "root", model.root(), false);
        blendBone(clips, times, weights, "head", model.head, true);
        blendBody(clips, times, weights, model.body);
        blendBone(clips, times, weights, "right_arm", model.rightArm, false);
        blendBone(clips, times, weights, "left_arm", model.leftArm, false);
        blendBone(clips, times, weights, "right_leg", model.rightLeg, false);
        blendBone(clips, times, weights, "left_leg", model.leftLeg, false);

        for (int i = 0; i < additives.size(); i++) {
            applyTimedClip(model, additives.get(i), baseTime, additiveWeights.get(i), false, false, false);
        }
        return true;
    }

    private static float clipTime(Object clip, float timeSec, boolean forceLoop) throws ReflectiveOperationException {
        float length = ((Number) clipLengthMethod.invoke(clip)).floatValue();
        if (length > 0.0F) {
            if (forceLoop || (Boolean) clipLoopMethod.invoke(clip)) return timeSec % length;
            return Math.min(timeSec, length);
        }
        return timeSec;
    }

    private static void blendBody(List<Object> clips, List<Float> times, List<Float> weights,
                                  ModelPart body) throws ReflectiveOperationException {
        boolean anyWaist = false;
        for (Object clip : clips) {
            if (((Map<?, ?>) clipBonesMethod.invoke(clip)).containsKey("waist")) {
                anyWaist = true;
                break;
            }
        }
        if (anyWaist) {
            blendBone(clips, times, weights, "waist", body, false);
            for (int i = 0; i < clips.size(); i++) {
                applyBonePose(clips.get(i), "body", body, times.get(i), weights.get(i), false, false);
            }
        } else {
            blendBone(clips, times, weights, "body", body, false);
        }
    }

    private static void blendBone(List<Object> clips, List<Float> times, List<Float> weights,
                                  String bone, ModelPart part, boolean preserveLook) throws ReflectiveOperationException {
        float posX = 0.0F, posY = 0.0F, posZ = 0.0F;
        float rotX = 0.0F, rotY = 0.0F, rotZ = 0.0F;
        float scaleX = 0.0F, scaleY = 0.0F, scaleZ = 0.0F;
        float usedWeight = 0.0F;
        for (int i = 0; i < clips.size(); i++) {
            Object clip = clips.get(i);
            if (!((Map<?, ?>) clipBonesMethod.invoke(clip)).containsKey(bone)) continue;
            Object pose = clipSampleMethod.invoke(clip, bone, times.get(i));
            if (pose == null) continue;
            float w = weights.get(i);
            usedWeight += w;
            Vector3f pos = (Vector3f) posePositionMethod.invoke(pose);
            Vector3f rot = (Vector3f) poseRotationMethod.invoke(pose);
            Vector3f scale = (Vector3f) poseScaleMethod.invoke(pose);
            if (pos != null) { posX += pos.x * w; posY += pos.y * w; posZ += pos.z * w; }
            if (rot != null) { rotX += rot.x * w; rotY += rot.y * w; rotZ += rot.z * w; }
            if (scale != null) { scaleX += (scale.x - 1.0F) * w; scaleY += (scale.y - 1.0F) * w; scaleZ += (scale.z - 1.0F) * w; }
        }
        if (usedWeight <= 0.0001F) return;
        part.x += posX;
        part.y += posY;
        part.z += posZ;
        if (preserveLook) {
            part.xRot += rotX * Mth.DEG_TO_RAD;
            part.yRot += rotY * Mth.DEG_TO_RAD;
            part.zRot += rotZ * Mth.DEG_TO_RAD;
        } else {
            var base = part.getInitialPose();
            float targetXRot = base.xRot() + rotX * Mth.DEG_TO_RAD;
            float targetYRot = base.yRot() + rotY * Mth.DEG_TO_RAD;
            float targetZRot = base.zRot() + rotZ * Mth.DEG_TO_RAD;
            part.xRot += (targetXRot - part.xRot) * usedWeight;
            part.yRot += (targetYRot - part.yRot) * usedWeight;
            part.zRot += (targetZRot - part.zRot) * usedWeight;
        }
        part.xScale *= 1.0F + scaleX;
        part.yScale *= 1.0F + scaleY;
        part.zScale *= 1.0F + scaleZ;
    }

    private static void applyArmOnlyClip(VillagerEntityBaseModelMCA model, Object clip, float timeSec,
                                         boolean leftArm, boolean mirror) throws ReflectiveOperationException {
        if (clip == null) return;
        float t = clipTime(clip, timeSec, false);
        String bone = leftArm ? "left_arm" : "right_arm";
        ModelPart armPart = leftArm ? model.leftArm : model.rightArm;
        applyBonePose(clip, bone, armPart, t, 1.0F, mirror, true);
    }

    private static HandedClip resolveHanded(Object value) throws ReflectiveOperationException {
        return value == null ? null : new HandedClip(handedAnimationClipMethod.invoke(value),
                (Boolean) handedAnimationMirrorMethod.invoke(value));
    }

    private static void applyTimedClip(VillagerEntityBaseModelMCA model, Object clip, float timeSec,
                                       float weight, boolean forceLoop) throws ReflectiveOperationException {
        applyTimedClip(model, clip, timeSec, weight, forceLoop, false);
    }

    private static void applyTimedClip(VillagerEntityBaseModelMCA model, Object clip, float timeSec,
                                       float weight, boolean forceLoop, boolean mirror) throws ReflectiveOperationException {
        applyTimedClip(model, clip, timeSec, weight, forceLoop, mirror, false);
    }

    private static void applyTimedClip(VillagerEntityBaseModelMCA model, Object clip, float timeSec,
                                       float weight, boolean forceLoop, boolean mirror, boolean replace) throws ReflectiveOperationException {
        if (clip == null || weight <= 0.0001F) return;
        float length = ((Number) clipLengthMethod.invoke(clip)).floatValue();
        if (length > 0.0F) {
            if (forceLoop || (Boolean) clipLoopMethod.invoke(clip)) timeSec = timeSec % length;
            else timeSec = Math.min(timeSec, length);
        }
        applyBonePose(clip, "root", model.root(), timeSec, weight, mirror, replace);
        applyBonePose(clip, "head", model.head, timeSec, weight, mirror, replace);
        boolean waistTrack = ((Map<?, ?>) clipBonesMethod.invoke(clip)).containsKey("waist");
        if (waistTrack) {
            applyBonePose(clip, "waist", model.body, timeSec, weight, mirror, replace);
            applyBonePose(clip, "body", model.body, timeSec, weight, mirror, false);
        } else {
            applyBonePose(clip, "body", model.body, timeSec, weight, mirror, replace);
        }
        applyBonePose(clip, "right_arm", model.rightArm, timeSec, weight, mirror, replace);
        applyBonePose(clip, "left_arm", model.leftArm, timeSec, weight, mirror, replace);
        applyBonePose(clip, "right_leg", model.rightLeg, timeSec, weight, mirror, replace);
        applyBonePose(clip, "left_leg", model.leftLeg, timeSec, weight, mirror, replace);
    }

    /**
     * Applies Punchy! Moves emote animation to an MCA villager model for greetings or dancing.
     */
    public static void applyVillagerEmote(VillagerEntityBaseModelMCA model, VillagerRenderState state) {
        if (!ensureInit() || state.isPassenger) return;

        VillagerVisuals visuals = VillagerStateHolder.require(state).mca$getVisuals();
        if (visuals == null || visuals.sleeping()) return;
        int id = visuals.entityId();

        try {
            Object lib = animationsField.get(null);
            if (lib == null) return;

            applyPunchyPlayerAnimations(model, state, lib);
            if (state.mcaNoEmotes) {
                ACTIVE_EMOTES.remove(id);
                DANCE_CHOICES.remove(id);
                return;
            }

            long now = System.currentTimeMillis();
            ActiveEmote active = ACTIVE_EMOTES.get(id);
            String clipName = null;
            float timeSec = 0.0F;
            boolean forceLoop = false;

            if (active != null && now - active.startMs() < active.durationMs()) {
                clipName = active.clipName();
                timeSec = (now - active.startMs()) / 1000.0F;
            } else {
                ACTIVE_EMOTES.remove(id);
                if (shouldDance(state)) {
                    EmoteRef dance = getOrPickDanceEmote(lib, id);
                    if (dance != null) {
                        clipName = dance.clipName();
                        timeSec = state.ageInTicks / 20.0F;
                        forceLoop = true;
                    }
                } else {
                    DANCE_CHOICES.remove(id);
                }
            }

            if (clipName == null) return;
            Object clip = libClipMethod.invoke(lib, clipName);
            if (clip == null) return;

            boolean loop = forceLoop || (Boolean) clipLoopMethod.invoke(clip);
            float len = ((Number) clipLengthMethod.invoke(clip)).floatValue();
            if (loop && len > 0.0F) {
                timeSec = timeSec % len;
            } else if (!loop && len > 0.0F && timeSec > len) {
                ACTIVE_EMOTES.remove(id);
                return;
            }

            applyBonePose(clip, "root", model.root(), timeSec);
            applyBonePose(clip, "head", model.head, timeSec);
            applyBonePose(clip, "waist", model.body, timeSec);
            applyBonePose(clip, "body", model.body, timeSec);
            applyBonePose(clip, "right_arm", model.rightArm, timeSec);
            applyBonePose(clip, "left_arm", model.leftArm, timeSec);
            applyBonePose(clip, "right_leg", model.rightLeg, timeSec);
            applyBonePose(clip, "left_leg", model.leftLeg, timeSec);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyBonePose(Object clip, String bone, ModelPart part, float timeSec) throws ReflectiveOperationException {
        applyBonePose(clip, bone, part, timeSec, 1.0F);
    }

    private static void applyBonePose(Object clip, String bone, ModelPart part, float timeSec, float weight) throws ReflectiveOperationException {
        applyBonePose(clip, bone, part, timeSec, weight, false);
    }

    private static void applyBonePose(Object clip, String bone, ModelPart part, float timeSec, float weight, boolean mirror) throws ReflectiveOperationException {
        applyBonePose(clip, bone, part, timeSec, weight, mirror, false);
    }

    private static void applyBonePose(Object clip, String bone, ModelPart part, float timeSec, float weight,
                                     boolean mirror, boolean replace) throws ReflectiveOperationException {
        String sourceBone = mirror && bone.equals("right_arm") ? "left_arm"
                : mirror && bone.equals("left_arm") ? "right_arm" : bone;
        if (replace && !((Map<?, ?>) clipBonesMethod.invoke(clip)).containsKey(sourceBone)) return;
        Object pose = clipSampleMethod.invoke(clip, sourceBone, timeSec);
        if (pose == null) return;
        Vector3f pos = (Vector3f) posePositionMethod.invoke(pose);
        Vector3f rot = (Vector3f) poseRotationMethod.invoke(pose);
        Vector3f scale = (Vector3f) poseScaleMethod.invoke(pose);
        if (replace) {
            var base = part.getInitialPose();
            float targetX = part.x + (pos == null ? 0.0F : pos.x * (mirror ? -1.0F : 1.0F));
            float targetY = part.y + (pos == null ? 0.0F : pos.y);
            float targetZ = part.z + (pos == null ? 0.0F : pos.z);
            float targetXRot = base.xRot() + (rot == null ? 0.0F : rot.x * Mth.DEG_TO_RAD);
            float targetYRot = base.yRot() + (rot == null ? 0.0F : rot.y * Mth.DEG_TO_RAD * (mirror ? -1.0F : 1.0F));
            float targetZRot = base.zRot() + (rot == null ? 0.0F : rot.z * Mth.DEG_TO_RAD * (mirror ? -1.0F : 1.0F));
            part.x += (targetX - part.x) * weight;
            part.y += (targetY - part.y) * weight;
            part.z += (targetZ - part.z) * weight;
            part.xRot += (targetXRot - part.xRot) * weight;
            part.yRot += (targetYRot - part.yRot) * weight;
            part.zRot += (targetZRot - part.zRot) * weight;
            if (scale != null) {
                part.xScale *= 1.0F + (scale.x - 1.0F) * weight;
                part.yScale *= 1.0F + (scale.y - 1.0F) * weight;
                part.zScale *= 1.0F + (scale.z - 1.0F) * weight;
            }
            return;
        }
        if (pos != null) {
            part.x += pos.x * (mirror ? -1.0F : 1.0F) * weight;
            part.y += pos.y * weight;
            part.z += pos.z * weight;
        }
        if (rot != null) {
            // Punchy clip rotations are expressed in degrees; ModelPart uses radians.
            part.xRot += rot.x * Mth.DEG_TO_RAD * weight;
            part.yRot += rot.y * Mth.DEG_TO_RAD * weight * (mirror ? -1.0F : 1.0F);
            part.zRot += rot.z * Mth.DEG_TO_RAD * weight * (mirror ? -1.0F : 1.0F);
        }
        if (scale != null) {
            part.xScale *= 1.0F + (scale.x - 1.0F) * weight;
            part.yScale *= 1.0F + (scale.y - 1.0F) * weight;
            part.zScale *= 1.0F + (scale.z - 1.0F) * weight;
        }
    }
}
