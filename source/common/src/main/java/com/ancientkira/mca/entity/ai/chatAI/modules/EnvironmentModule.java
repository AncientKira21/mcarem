package com.ancientkira.mca.entity.ai.chatAI.modules;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public class EnvironmentModule {
    public static void apply(List<String> input, VillagerEntityMCA villager, ServerPlayer player) {
        input.add("Current location: " + villager.level().dimension().identifier() + ", "
                + villager.blockPosition().toShortString() + ". ");
        var nearby = villager.level().getEntitiesOfClass(VillagerEntityMCA.class,
                villager.getBoundingBox().inflate(16), other -> other != villager && other.isAlive());
        var names = nearby.stream().sorted(java.util.Comparator.comparingDouble(villager::distanceToSqr))
                .limit(12).map(other -> other.getName().getString()).toList();
        input.add("Nearby villagers: " + (names.isEmpty() ? "none" : String.join(", ", names)) + ". ");
        if (villager.level().isRaining()) {
            input.add("It is raining. ");
        }
        if (villager.level().isThundering()) {
            input.add("It is thundering. ");
        }
        long dayTime = villager.level().getOverworldClockTime() % 24000L;
        int totalMinutes = (int) (((dayTime + 6000L) % 24000L) * 1440L / 24000L);
        int hour24 = totalMinutes / 60;
        int minute = totalMinutes % 60;
        int hour12 = hour24 % 12 == 0 ? 12 : hour24 % 12;
        String amPm = hour24 < 12 ? "AM" : "PM";
        String phase = dayTime < 1000L ? "morning (after sunrise)"
                : dayTime < 5000L ? "late morning"
                : dayTime < 7000L ? "noon (midday)"
                : dayTime < 12000L ? "afternoon"
                : dayTime < 13000L ? "sunset / dusk"
                : dayTime < 18000L ? "evening / night"
                : dayTime < 19000L ? "midnight"
                : dayTime < 23000L ? "late night"
                : "dawn (sunrise)";
        input.add(String.format(java.util.Locale.ROOT, "Current time of day: %d:%02d %s (%s). ",
                hour12, minute, amPm, phase));
    }
}
