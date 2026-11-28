package com.ancientkira.mca.resources.data.dialogue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ancientkira.mca.MCA;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.LongTermMemory;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.s2c.InteractionDialogueQuestionResponse;
import com.ancientkira.mca.network.s2c.InteractionDialogueResponse;
import com.ancientkira.mca.resources.Dialogues;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.GsonHelper;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

public class Actions {
    private static void closeDialogue(VillagerEntityMCA villager, ServerPlayer player) {
        villager.getInteractions().stopInteracting(false);
        Network.sendToPlayer(new com.ancientkira.mca.network.s2c.OpenGuiRequest(
                com.ancientkira.mca.network.s2c.OpenGuiRequest.Type.CLOSE, villager), player);
    }

    public static final Map<String, Factory<JsonElement>> TYPES = new HashMap<>();

    static {
        register("next", GsonHelper::convertToString, id -> (villager, player) -> {
            if (id != null) {
                Question newQuestion = Dialogues.getInstance().getQuestion(id);
                if (newQuestion != null) {
                    if (newQuestion.isAuto()) {
                        // fire an random answer automatically
                        Dialogues.getInstance().selectAnswer(villager, player, newQuestion.getName(), newQuestion.getRandomAnswer().getName());
                        return;
                    } else {
                        // a silent message might be a question the player asks one self and should not be spoken by the villager
                        MutableComponent text = villager.getTranslatable(player, Question.getTranslationKey(id));
                        Network.sendToPlayer(new InteractionDialogueResponse(newQuestion, player, villager), player);
                        Network.sendToPlayer(new InteractionDialogueQuestionResponse(text, newQuestion.isSilent()), player);
                    }
                } else {
                    // we send nevertheless and assume it's a final question
                    villager.sendChatMessage(player, Question.getTranslationKey(id));
                }

                // close screen
                if (newQuestion == null || newQuestion.isCloseScreen()) {
                    closeDialogue(villager, player);
                }
            } else {
                closeDialogue(villager, player);
            }
        });

        register("say", GsonHelper::convertToString, id -> (villager, player) -> {
            MutableComponent text = villager.getTranslatable(player, Question.getTranslationKey(id));
            Network.sendToPlayer(new InteractionDialogueQuestionResponse(text, false), player);
        });

        register("remember", GsonHelper::convertToJsonObject, json -> (villager, player) -> {
            String id = LongTermMemory.parseId(json, player);
            if (json.has("time")) {
                villager.getLongTermMemory().remember(id, json.get("time").getAsLong());
            } else {
                villager.getLongTermMemory().remember(id);
            }
        });

        register("quit", (a, b) -> a, id -> (villager, player) -> closeDialogue(villager, player));

        register("negative", GsonHelper::convertToInt, hearts -> (villager, player) -> {
            villager.getVillagerBrain().modifyMoodValue(-hearts);
            villager.getVillagerBrain().rewardHearts(player, -hearts);
        });

        register("positive", GsonHelper::convertToInt, hearts -> (villager, player) -> {
            villager.getVillagerBrain().modifyMoodValue(hearts);
            villager.getVillagerBrain().rewardHearts(player, hearts);
        });

        register("command", GsonHelper::convertToString, command -> (villager, player) ->
                villager.getInteractions().handle(player, command));
    }

    private final List<Action> actions;
    private final boolean positive;
    private final boolean negative;
    private final List<Action> penalties;

    private Actions(List<Action> actions, boolean positive, boolean negative, List<Action> penalties) {
        this.actions = actions;
        this.positive = positive;
        this.negative = negative;
        this.penalties = penalties;
    }

    public static <T> void register(String name, BiFunction<JsonElement, String, T> jsonParser, Factory<T> predicate) {
        TYPES.put(name, json -> predicate.parse(jsonParser.apply(json, name)));
    }

    public static Actions fromJson(JsonObject json) {
        List<Action> actions = new LinkedList<>();
        boolean positive = false;
        boolean negative = false;
        List<Action> penalties = new LinkedList<>();

        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            if (TYPES.containsKey(entry.getKey())) {
                Action parsed = TYPES.get(entry.getKey()).parse(entry.getValue());
                actions.add(parsed);

                if (entry.getKey().equals("positive")) {
                    positive = true;
                }
                if (entry.getKey().equals("negative")) {
                    negative = true;
                    penalties.add(parsed);
                }
                if (entry.getKey().equals("command") && entry.getValue().getAsString().equals("slap")) {
                    penalties.add(parsed);
                }
            } else {
                MCA.LOGGER.info("Unknown dialogue action {}", entry.getKey());
            }
        }

        if (!json.has("next")) {
            Action parsed = TYPES.get("quit").parse(json);
            actions.add(parsed);
        }

        return new Actions(actions, positive, negative, penalties);
    }

    public void trigger(VillagerEntityMCA villager, ServerPlayer player, boolean applyPenalty) {
        for (Action c : actions) {
            if (applyPenalty || !penalties.contains(c)) c.trigger(villager, player);
        }
    }

    public boolean isPositive() {
        return positive;
    }

    public boolean isNegative() {
        return negative;
    }

    public interface Factory<T> {
        Action parse(T value);
    }

    public interface Action {
        void trigger(VillagerEntityMCA villager, ServerPlayer player);
    }
}
