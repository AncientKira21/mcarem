package com.ancientkira.mca.entity.ai;

import com.ancientkira.mca.ClientProxy;
import com.ancientkira.mca.Config;
import com.ancientkira.mca.MCA;
import com.ancientkira.mca.entity.EntityWrapper;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.relationship.Personality;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.s2c.VillagerMessage;
import com.ancientkira.mca.resources.API;
import com.ancientkira.mca.server.world.data.FamilyTree;
import com.ancientkira.mca.server.world.data.FamilyTreeNode;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.util.Locale;

public interface Messenger extends EntityWrapper {
    TargetingConditions CAN_RECEIVE = TargetingConditions.forNonCombat();

    static void sendEventMessage(Level world, Component message) {
        world.players().forEach(player -> player.sendSystemMessage(message));
    }

    default boolean isSpeechImpaired() {
        return false;
    }

    default boolean isToYoungToSpeak() {
        return false;
    }

    default void playSpeechEffect() {

    }

    default DialogueType getDialogueType(Player receiver) {
        return DialogueType.UNASSIGNED;
    }

    static String getName(ServerPlayer target) {
        if (target.level() instanceof ServerLevel world) {
            return FamilyTree.get(world)
                    .getOrEmpty(target.getUUID())
                    .map(FamilyTreeNode::getName)
                    .filter(n -> !MCA.isBlankString(n))
                    .orElse(target.getName().getString());
        } else {
            return target.getName().getString();
        }
    }

    static String familyRejection(String phrase, boolean scared) {
        return switch (phrase) {
            case "dialogue.hug.fail", "dialogue.kiss.fail", "dialogue.flirt.fail",
                    "dialogue.chat.fail", "dialogue.greet.short.fail", "dialogue.greet.kind.fail",
                    "dialogue.shake_hand.fail", "dialogue.apologize.fail", "dialogue.story.fail",
                    "dialogue.story.exploring.fail", "dialogue.story.nether.fail",
                    "dialogue.story.enderdragon.fail", "dialogue.story.wither.fail",
                    "dialogue.joke.creative.failed", "dialogue.joke.animal.failed",
                    "dialogue.joke.monster.failed" -> "family." + phrase;
            case "dialogue.kiss.slap" -> "family.dialogue.kiss.fail";
            case "dialogue.flirt.slap" -> "family.dialogue.flirt.fail";
            case "dialogue.busy", "dialogue.goaway" -> scared ? "family.dialogue.scared" : "family.dialogue.negative";
            default -> phrase;
        };
    }

    default MutableComponent getTranslatable(Player target, String phraseId, Object... params) {
        if ((phraseId.contains(".fail") || phraseId.endsWith(".slap")
                || phraseId.equals("dialogue.busy") || phraseId.equals("dialogue.goaway"))
                && asEntity() instanceof VillagerEntityMCA person && target instanceof ServerPlayer player
                && (Relationship.IS_ROMANTIC_PARTNER.test(person, player) || Relationship.IS_FAMILY.test(person, player))) {
            phraseId = familyRejection(phraseId, person.isTooBusyToTalk());
        }
        String genderString = "";

        String targetName;
        if (target instanceof ServerPlayer serverPlayer) {
            targetName = getName(serverPlayer);

            //player gender
            genderString = "#G" + PlayerSaveData.get(serverPlayer).getGender().name().toLowerCase(Locale.ROOT) + ".";
        } else {
            targetName = target.getName().getString();
        }
        Object[] newParams = new Object[params.length + 1];
        System.arraycopy(params, 0, newParams, 1, params.length);
        newParams[0] = targetName;

        //also pass profession
        String professionString = "";
        if (!asEntity().isBaby() && asEntity() instanceof VillagerEntityMCA v) {
            professionString = "#P" + BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getProfession()).getPath() + ".";
        }

        //and personality
        String personalityString = "";
        if (asEntity() instanceof VillagerEntityMCA v) {
            personalityString = "#E" + Personality.encodeDialogueId(
                    v.getVillagerBrain().getPersonalityId()
            ) + ".";
        }

        String residentContext = "";
        if (asEntity() instanceof VillagerEntityMCA speaker && speaker.level() instanceof ServerLevel) {
            String name = speaker.getResidency().getHomeVillage()
                    .flatMap(v -> v.randomResidentName(speaker.getRandom())).orElse(speaker.getName().getString());
            residentContext = "#R" + java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".";
        }
        return Component.translatable(residentContext + genderString + personalityString + professionString + "#T" + getDialogueType(target).name() + "." + phraseId, newParams);
    }

    default void sendChatToAllAround(MutableComponent phrase) {
        if (asEntity() instanceof VillagerEntityMCA person) {
            com.ancientkira.mca.entity.ai.chatAI.NearbySpeech.record(person, phrase);
        }
        for (Player player : asEntity().level().getEntitiesOfClass(Player.class, asEntity().getBoundingBox().inflate(20))) {
            float dist = player.distanceTo(asEntity());
            sendChatMessage(phrase.withStyle(dist < 10 ? ChatFormatting.WHITE : ChatFormatting.GRAY), player);
        }
    }

    default void sendChatToAllAround(String phrase, Object... params) {
        if ("villager.scream".equals(phrase) && asEntity() instanceof VillagerEntityMCA person) person.markScreaming();
        for (Player player : asEntity().level().getEntitiesOfClass(Player.class, asEntity().getBoundingBox().inflate(20))) {
            float dist = player.distanceTo(asEntity());
            sendChatMessage(getTranslatable(player, phrase, params).withStyle(dist < 10 ? ChatFormatting.WHITE : ChatFormatting.GRAY), player);
        }
    }

    default void sendChatMessage(Player target, String phraseId, Object... params) {
        sendChatMessage(getTranslatable(target, phraseId, params), target);
    }

    default Component transformMessage(Component message) {
        if (isSpeechImpaired()) {
            return message; // Garble after the receiving client has localized the sentence.
        } else if (isToYoungToSpeak()) {
            return Component.literal(API.getRandomSentence("baby", message.getString()));
        }
        return message;
    }

    default Component sendChatMessage(Component message, Entity receiver) {
        if (receiver instanceof ServerPlayer player && com.ancientkira.mca.server.FirstJoinSetup.active(player)) return message;
        message = transformMessage(message);

        MutableComponent prefix = Component.literal(Config.getInstance().villagerChatPrefix)
                .append(asEntity().getDisplayName())
                .append(": ");

        //use custom packet to have access to sender UUID, and maybe future extra information
        VillagerMessage msg = new VillagerMessage(prefix, message, asEntity().getUUID(), isSpeechImpaired(), java.util.concurrent.ThreadLocalRandom.current().nextLong());
        if (receiver instanceof ServerPlayer serverPlayer) {
            Network.sendToPlayer(msg, serverPlayer);
        } else {
            ClientProxy.getNetworkHandler().handleVillagerMessage(msg);
        }

        playSpeechEffect();

        return message;
    }

    default void sendEventMessage(Component message, Player receiver) {
        receiver.sendSystemMessage(message);
    }

    default void sendEventMessage(Component message) {
        if (!(this instanceof Entity)) {
            return; // Can't tell all
        }
        sendEventMessage(((Entity) this).level(), message);
    }
}
