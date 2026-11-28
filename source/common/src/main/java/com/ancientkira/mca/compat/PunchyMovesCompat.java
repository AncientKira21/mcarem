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
    private record ActiveEmote(String clipName, String faceName, long startMs, long durationMs) {}
    public record FacePose(float leftLid, float rightLid, float pupilX, float pupilY) {}
    private record Playback(String clipName, String faceName, float timeSec, boolean forceLoop) {}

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

            Class<?> catalogCls = Class.forName("punchymoves.client.animation.AnimationLibrary$EmoteCatalog");
            catalogEntriesMethod = catalogCls.getMethod("entries");

            Class<?> emoteCls = Class.forName("punchymoves.client.animation.AnimationLibrary$Emote");
            emoteIdMethod = emoteCls.getMethod("id");
            emoteDisplayNameMethod = emoteCls.getMethod("displayName");
            emoteAnimationMethod = emoteCls.getMethod("animation");
            emoteFaceMethod = emoteCls.getMethod("face");

            Class<?> clipCls = Class.forName("punchymoves.client.animation.AnimationLibrary$Clip");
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
        EmoteRef shuuba = findEmote(lib, "Shuuba Dance", "shuuba_dance", "shuuba");
        EmoteRef staticDance = findEmote(lib, "Static", "static");
        EmoteRef chosen;
        if (shuuba != null && staticDance != null) {
            chosen = ThreadLocalRandom.current().nextInt(4) == 0 ? staticDance : shuuba;
        } else {
            chosen = shuuba != null ? shuuba : staticDance;
        }
        if (chosen != null) {
            DANCE_CHOICES.put(villagerId, chosen);
        }
        return chosen;
    }

    public static boolean isDancingWithEmote(VillagerRenderState state) {
        if (state == null || state.danceStyle <= 0 || !ensureInit()) return false;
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
        if (state == null || !ensureInit()) return "";
        VillagerVisuals visuals = VillagerStateHolder.require(state).mca$getVisuals();
        if (visuals == null) return "";
        int id = visuals.entityId();
        ActiveEmote active = ACTIVE_EMOTES.get(id);
        if (active != null && System.currentTimeMillis() - active.startMs() < active.durationMs()) {
            return active.faceName();
        }
        if (state.danceStyle > 0) {
            EmoteRef dance = DANCE_CHOICES.get(id);
            if (dance != null) return dance.faceName();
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
            Object clip = libClipMethod.invoke(lib, playback.clipName());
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
            return new Playback(active.clipName(), active.faceName(), (now - active.startMs()) / 1000.0F, false);
        }
        if (active != null) ACTIVE_EMOTES.remove(id);
        if (state.danceStyle > 0) {
            EmoteRef dance = getOrPickDanceEmote(lib, id);
            if (dance != null) return new Playback(dance.clipName(), dance.faceName(), state.ageInTicks / 20.0F, true);
        } else DANCE_CHOICES.remove(id);
        return null;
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
                if (state.danceStyle > 0) {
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
            applyBonePose(clip, "body", model.body, timeSec);
            applyBonePose(clip, "right_arm", model.rightArm, timeSec);
            applyBonePose(clip, "left_arm", model.leftArm, timeSec);
            applyBonePose(clip, "right_leg", model.rightLeg, timeSec);
            applyBonePose(clip, "left_leg", model.leftLeg, timeSec);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private static void applyBonePose(Object clip, String bone, ModelPart part, float timeSec) throws ReflectiveOperationException {
        Object pose = clipSampleMethod.invoke(clip, bone, timeSec);
        if (pose == null) return;
        Vector3f pos = (Vector3f) posePositionMethod.invoke(pose);
        Vector3f rot = (Vector3f) poseRotationMethod.invoke(pose);
        Vector3f scale = (Vector3f) poseScaleMethod.invoke(pose);
        if (pos != null) {
            part.x += pos.x;
            part.y += pos.y;
            part.z += pos.z;
        }
        if (rot != null) {
            // Punchy clip rotations are expressed in degrees; ModelPart uses radians.
            part.xRot += rot.x * Mth.DEG_TO_RAD;
            part.yRot += rot.y * Mth.DEG_TO_RAD;
            part.zRot += rot.z * Mth.DEG_TO_RAD;
        }
        if (scale != null) {
            part.xScale *= scale.x;
            part.yScale *= scale.y;
            part.zScale *= scale.z;
        }
    }
}
