package com.ancientkira.mca.server;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.server.world.data.Village;
import com.ancientkira.mca.server.world.data.VillageManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BellBlock;

import java.util.Map;
import java.util.WeakHashMap;

public final class VillageAlarm {
    private static final Map<Village, Long> ALARMS = new WeakHashMap<>();

    private VillageAlarm() { }

    public static void ring(ServerLevel world, BlockPos bell) {
        VillageManager.get(world).findNearestVillage(bell, 0)
                .ifPresent(village -> ALARMS.put(village, world.getGameTime() + 200));
    }

    public static boolean active(VillagerEntityMCA person) {
        if (ALARMS.isEmpty()) return false;
        long now = person.level().getGameTime();
        return person.getResidency().getHomeVillage().or(() -> Village.findNearest(person))
                .map(village -> ALARMS.getOrDefault(village, 0L) > now).orElse(false);
    }

    public static boolean raidActive(VillagerEntityMCA person) {
        if (!(person.level() instanceof ServerLevel world)) return false;
        var raid = world.getRaidAt(person.blockPosition());
        if (raid == null) {
            var village = person.getResidency().getHomeVillage();
            if (village.isPresent()) {
                var center = village.get().getCenter();
                raid = world.getRaidAt(new BlockPos(center.getX(), center.getY(), center.getZ()));
            }
        }
        return raid != null && !raid.isStopped() && !raid.isOver();
    }

    public static void warnNearby(VillagerEntityMCA person, ServerLevel world) {
        if (active(person)) return;
        for (BlockPos pos : BlockPos.betweenClosed(person.blockPosition().offset(-3, -2, -3),
                person.blockPosition().offset(3, 2, 3))) {
            if (!pos.closerToCenterThan(person.position(), 3)) continue;
            if (world.getBlockState(pos).getBlock() instanceof BellBlock bell
                    && bell.attemptToRing(world, pos.immutable(), null)) return;
        }
    }
}
