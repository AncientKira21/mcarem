package com.ancientkira.mca.entity.ai.chatAI;

import com.google.common.collect.ImmutableList;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.Chore;
import com.ancientkira.mca.entity.ai.MoveState;
import com.ancientkira.mca.entity.ai.brain.tasks.FarmerWorkTask;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

public class TriggerCommandInfos {
    public static final List<TriggerCommandInfo> triggerCommands = ImmutableList.of(
            new TriggerCommandInfo("repair-farmland", "Walk to and re-till damaged farmland near the player. Use when asked to repair a farm.",
                    FarmerWorkTask::requestRepair, FarmerWorkTask::canRequestRepair),
            new TriggerCommandInfo("follow-player", "Follow the player talking to you",
                    (p, v) -> v.getVillagerBrain().setMoveState(MoveState.FOLLOW, p),
                    (p, v) -> v.getVillagerBrain().getMoveState() != MoveState.FOLLOW),
            new TriggerCommandInfo("stay-here", "Stay here for a while",
                    (p, v) -> v.getVillagerBrain().setMoveState(MoveState.STAY, p),
                    (p, v) -> v.getVillagerBrain().getMoveState() != MoveState.STAY),
            new TriggerCommandInfo("move-freely", "Move freely when asked to leave, move, or done talking",
                    (p, v) -> v.getVillagerBrain().setMoveState(MoveState.MOVE, p),
                    (p, v) -> v.getVillagerBrain().getMoveState() != MoveState.MOVE),
            new TriggerCommandInfo("wear-armor", "Equip any armor you have",
                    (p, v) -> v.getVillagerBrain().setArmorWear(true),
                    (p, v) -> !v.getVillagerBrain().getArmorWear()),
            new TriggerCommandInfo("remove-armor", "Remove all the armor currently equipped",
                    (p, v) -> v.getVillagerBrain().setArmorWear(false),
                    (p, v) -> v.getVillagerBrain().getArmorWear()),
            new TriggerCommandInfo("try-go-home", "Try to go to your home in the village if possible",
                    (p, v) -> v.getResidency().goHome(p)),
            new TriggerCommandInfo("set-home", "Set your home to your current location when the player asks you to live or set home here",
                    (p, v) -> v.getResidency().setHome(p)),
            new TriggerCommandInfo("chop-wood", "Start chopping wood nearby as a chore",
                    (p, v) -> v.getVillagerBrain().assignJob(Chore.CHOP, p),
                    (p, v) -> v.getVillagerBrain().getCurrentJob() != Chore.CHOP),
            new TriggerCommandInfo("prospect-ore", "Start mining or prospecting ore nearby as a chore",
                    (p, v) -> v.getVillagerBrain().assignJob(Chore.PROSPECT, p),
                    (p, v) -> v.getVillagerBrain().getCurrentJob() != Chore.PROSPECT),
            new TriggerCommandInfo("harvest-crops", "Start harvesting crops nearby as a chore",
                    (p, v) -> v.getVillagerBrain().assignJob(Chore.HARVEST, p),
                    (p, v) -> v.getVillagerBrain().getCurrentJob() != Chore.HARVEST),
            new TriggerCommandInfo("hunt", "Start hunting animals nearby as a chore",
                    (p, v) -> v.getVillagerBrain().assignJob(Chore.HUNT, p),
                    (p, v) -> v.getVillagerBrain().getCurrentJob() != Chore.HUNT),
            new TriggerCommandInfo("fish", "Start fishing nearby as a chore",
                    (p, v) -> v.getVillagerBrain().assignJob(Chore.FISH, p),
                    (p, v) -> v.getVillagerBrain().getCurrentJob() != Chore.FISH),
            new TriggerCommandInfo("stop-chore", "Stop your current chore or job assignment when asked to take a break or stop working",
                    (p, v) -> v.getVillagerBrain().abandonJob(),
                    (p, v) -> v.getVillagerBrain().getCurrentJob() != Chore.NONE),
            new TriggerCommandInfo("open-trade-window", "Open the trade menu when the player is interested in trading, wants to check your prices or your inventory.",
                    (p, v) -> v.startTrading(p),
                    (p, v) -> v.hasTradeOffers())
    );

    public static Optional<TriggerCommandInfo> findCommand(String command, ServerPlayer player, VillagerEntityMCA villagerEntityMCA) {
        if (!com.ancientkira.mca.Config.getInstance().villagerChatAIUseTools) return Optional.empty();
        for (TriggerCommandInfo commandInfo : TriggerCommandInfos.triggerCommands) {
            if (command.equals(commandInfo.command)) {
                if (commandInfo.isActive != null && !commandInfo.isActive.test(player, villagerEntityMCA)) {
                    // not active or available now
                    continue;
                }
                return Optional.of(commandInfo);
            }
        }
        return Optional.empty();
    }
}
