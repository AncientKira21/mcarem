package com.ancientkira.mca.client.render;

import net.minecraft.client.renderer.entity.state.ZombieRenderState;

public class VillagerRenderState extends ZombieRenderState {
    public java.util.UUID mcaAnimationId;
    public boolean mcaRunning, mcaClimbing, mcaInWater, mcaFalling, mcaSleeping, mcaSwinging;
    public boolean mcaHurtFace, mcaScaredFace, mcaProcreating;
    public boolean mcaCorpse;
    public int mcaConsumePose;
    public boolean mcaConsumeLeft;
    public boolean isVillageDancing;
    public int danceStyle;
    public float dancePhase;
    public boolean isCastingSpell;
    public boolean isKidnapped;
    public boolean mcaNoEmotes;
    public float panicAnimationProgress;
    public net.minecraft.world.item.ItemStack mcaMainHandItem = net.minecraft.world.item.ItemStack.EMPTY;
    public net.minecraft.world.item.ItemStack mcaOffHandItem = net.minecraft.world.item.ItemStack.EMPTY;
    public float mcaAttackProgress;
    public float mcaForward, mcaBackward, mcaStrafeLeft, mcaStrafeRight;
    public boolean mcaJumping, mcaHurt, mcaAttacking;
}
