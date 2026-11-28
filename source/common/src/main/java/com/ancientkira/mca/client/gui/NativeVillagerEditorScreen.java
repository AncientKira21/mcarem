package com.ancientkira.mca.client.gui;

import com.ancientkira.mca.MCAClient;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.c2s.VillagerEditorSyncRequest;
import com.ancientkira.mca.util.compat.ButtonWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;

import java.util.List;
import java.util.Objects;

public final class NativeVillagerEditorScreen extends VillagerEditorScreen {
    private final LivingEntity entity;

    public NativeVillagerEditorScreen(LivingEntity entity) {
        super(
                entity.getUUID(),
                Objects.requireNonNull(Minecraft.getInstance().player).getUUID(),
                MCAClient.isPlayerRendererAllowed(),
                MCAClient.isVillagerRendererAllowed()
        );
        this.entity = entity;
    }

    public void setNativeData(CompoundTag data) {
        setVillagerData(data);
    }

    @Override
    protected boolean isPageTabEnabled(String pageName) {
        return !"body".equals(pageName);
    }

    @Override
    protected boolean shouldShowAgeSlider() {
        return !(entity instanceof IronGolem);
    }

    @Override
    protected boolean shouldShowPresetsAndExportButtons() {
        return false;
    }

    @Override
    protected boolean canChangeProfession(VillagerProfession profession) {
        return entity instanceof Villager;
    }

    @Override
    protected void onProfessionSelected(VillagerProfession p, List<ButtonWidget> professionButtons, net.minecraft.client.gui.components.Button clicked) {
        if (!(entity instanceof Villager)) {
            return;
        }
        villager.setProfession(p);
        CompoundTag compound = new CompoundTag();
        String profId = BuiltInRegistries.VILLAGER_PROFESSION.getKey(p).toString();
        compound.putString("profession", profId);
        compound.putString("NativeProfession", profId);
        syncVillagerData();
        Network.sendToServer(new VillagerEditorSyncRequest("profession", villagerUUID, compound));
        professionButtons.forEach(button -> button.active = true);
        clicked.active = false;
    }

    @Override
    protected LivingEntity getPreviewEntity() {
        if (entity instanceof AgeableMob ageable) {
            ageable.setAge(villager.getAge());
        } else if (entity instanceof Piglin piglin) {
            piglin.setBaby(villager.getAge() < 0);
        }
        return entity;
    }
}
