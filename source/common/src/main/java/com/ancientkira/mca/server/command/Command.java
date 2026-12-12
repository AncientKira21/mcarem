package com.ancientkira.mca.server.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.ancientkira.mca.Config;
import com.ancientkira.mca.MCA;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.chatAI.ChatAI;
import com.ancientkira.mca.entity.ai.chatAI.ChatAIContext;
import com.ancientkira.mca.entity.ai.chatAI.OpenAIChatAI;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.s2c.ChatAIContextResponse;
import com.ancientkira.mca.network.s2c.OpenGuiRequest;
import com.ancientkira.mca.server.ServerInteractionManager;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import com.ancientkira.mca.server.world.data.Village;
import com.ancientkira.mca.server.world.data.VillageManager;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class Command {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(MCA.MOD_ID)
                .then(register("propose").then(Commands.argument("target", EntityArgument.player()).executes(Command::propose)))
                .then(register("accept").then(Commands.argument("target", EntityArgument.player()).executes(Command::accept)))
                .then(register("proposals", Command::displayProposal))
                .then(register("procreate", Command::procreate))
                .then(register("separate", Command::separate))
                .then(register("reject").then(Commands.argument("target", EntityArgument.player()).executes(Command::reject)))
                .then(register("editor", Command::editor).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
                .then(register("destiny", Command::destiny))
                .then(register("mail", Command::mail))
                .then(register("clutch").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("yes").then(Commands.argument("villager",net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c->com.ancientkira.mca.server.WaterBucketClutch.respond(c.getSource().getPlayerOrException(),net.minecraft.commands.arguments.UuidArgument.getUuid(c,"villager"),true))))
                        .then(Commands.literal("no").then(Commands.argument("villager",net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c->com.ancientkira.mca.server.WaterBucketClutch.respond(c.getSource().getPlayerOrException(),net.minecraft.commands.arguments.UuidArgument.getUuid(c,"villager"),false)))))
                .then(register("horseLoan")
                        .then(Commands.literal("yes").then(Commands.argument("villager", net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c -> com.ancientkira.mca.server.HorseHelp.respond(c.getSource().getPlayerOrException(), net.minecraft.commands.arguments.UuidArgument.getUuid(c, "villager"), true))))
                        .then(Commands.literal("no").then(Commands.argument("villager", net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c -> com.ancientkira.mca.server.HorseHelp.respond(c.getSource().getPlayerOrException(), net.minecraft.commands.arguments.UuidArgument.getUuid(c, "villager"), false)))))
                .then(register("hangout")
                        .then(Commands.literal("yes").then(Commands.argument("sender", net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c -> com.ancientkira.mca.server.VillagerHangouts.respond(c.getSource().getPlayerOrException(), net.minecraft.commands.arguments.UuidArgument.getUuid(c, "sender"), true))))
                        .then(Commands.literal("no").then(Commands.argument("sender", net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c -> com.ancientkira.mca.server.VillagerHangouts.respond(c.getSource().getPlayerOrException(), net.minecraft.commands.arguments.UuidArgument.getUuid(c, "sender"), false)))))
                .then(register("raidergolem").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("summon").executes(ctx -> {
                            var world = ctx.getSource().getLevel();
                            var golem = EntityType.IRON_GOLEM.create(world, EntitySpawnReason.COMMAND);
                            if (golem == null) return 0;
                            var pos = ctx.getSource().getPosition();
                            golem.snapTo(pos.x, pos.y, pos.z);
                            golem.addTag(com.ancientkira.mca.server.GolemAllies.RAIDER);
                            golem.setCustomName(Component.translatable("entity.mca.raider_golem").withStyle(net.minecraft.ChatFormatting.RED));
                            world.addFreshEntity(golem);
                            return 1;
                        })))
                .then(register("raid").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("start").executes(Command::startRaid))
                        .then(Commands.literal("end").executes(Command::endRaid)))
                .then(register("danceparty").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("start").executes(context -> danceParty(context, true)))
                        .then(Commands.literal("end").executes(context -> danceParty(context, false))))
                .then(register("warDecision")
                        .then(warDecision("yes", true))
                        .then(warDecision("no", false)))
                .then(register("familyRequest")
                        .then(familyRequest("divorce"))
                        .then(familyRequest("adopt")))
                .then(register("villagerProposal")
                        .then(Commands.literal("yes").then(Commands.argument("sender", net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c -> com.ancientkira.mca.server.VillagerProposals.respond(c.getSource().getPlayerOrException(), net.minecraft.commands.arguments.UuidArgument.getUuid(c, "sender"), true))))
                        .then(Commands.literal("no").then(Commands.argument("sender", net.minecraft.commands.arguments.UuidArgument.uuid())
                                .executes(c -> com.ancientkira.mca.server.VillagerProposals.respond(c.getSource().getPlayerOrException(), net.minecraft.commands.arguments.UuidArgument.getUuid(c, "sender"), false)))))
                .then(register("verify").then(Commands.argument("email", StringArgumentType.greedyString()).executes(Command::verify)))
                .then(register("chatAI")
                        .executes(Command::chatAIHelp)
                        .then(Commands.literal("context").requires(Commands.hasPermission(Commands.LEVEL_ALL)).executes(Command::openChatAIContext))
                        .then(Commands.literal("disable")
                                .requires(Commands.hasPermission(Commands.LEVEL_ALL))
                                .executes(Command::disableChatAI))
                        .then(Commands.literal("default")
                                .requires(Commands.hasPermission(Commands.LEVEL_ALL))
                                .executes(c -> Command.enableChatAI(c, "default", (new Config()).villagerChatAIEndpoint, "")))
                        .then(Commands.literal("player2")
                                .requires(Commands.hasPermission(Commands.LEVEL_ALL))
                                .executes(Command::setupPlayer2))
                        .then(register("inworldAI")
                                .requires(Commands.hasPermission(Commands.LEVEL_ALL))
                                .then(register("keys")
                                        .then(Commands.argument("api_key", StringArgumentType.string())
                                                .executes(c -> Command.inworldAIKey(c, c.getArgument("api_key", String.class)))))
                                .then(register("addCharacter")
                                        .then(Commands.argument("villager_name", StringArgumentType.string())
                                                .then(Commands.argument("character_endpoint", StringArgumentType.string())
                                                        .executes(c -> Command.inworldAICharacter(c, c.getArgument("villager_name", String.class), c.getArgument("character_endpoint", String.class)))
                                                )
                                        )
                                )
                        )
                        .then(Commands.argument("model", StringArgumentType.string())
                                .requires(Commands.hasPermission(Commands.LEVEL_ALL))
                                .executes(c -> Command.enableChatAI(c, c.getArgument("model", String.class), (new Config()).villagerChatAIEndpoint, ""))
                                .then(Commands.argument("endpoint", StringArgumentType.string())
                                        .executes(c -> Command.enableChatAI(c, c.getArgument("model", String.class), c.getArgument("endpoint", String.class), ""))
                                        .then(Commands.argument("token", StringArgumentType.string())
                                                .executes(c -> Command.enableChatAI(c, c.getArgument("model", String.class), c.getArgument("endpoint", String.class), c.getArgument("token", String.class)))))))
                .then(register("tts")
                        .requires(Commands.hasPermission(Commands.LEVEL_ALL))
                        .then(Commands.literal("default").executes(ctx -> ttsEnable(ctx, "default")))
                        .then(Commands.literal("elevenlabs").executes(ctx -> ttsEnable(ctx, "elevenlabs"))
                                .then(Commands.argument("api_key", StringArgumentType.string()).executes(ctx -> {
                                    Config.getInstance().elevenlabsPrivateAPIkey = StringArgumentType.getString(ctx, "api_key").strip();
                                    return ttsEnable(ctx, "elevenlabs");
                                })))
                        .then(Commands.literal("voicebox").executes(ctx -> ttsEnable(ctx, "voicebox")))
                        .then(Commands.literal("realtime").executes(ctx -> ttsEnable(ctx, "realtime")))
                        .then(Commands.literal("disable").executes(Command::ttsDisable))
                )
        );
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> familyRequest(String type) {
        return Commands.literal(type)
                .then(Commands.literal("yes").then(Commands.argument("sender", net.minecraft.commands.arguments.UuidArgument.uuid())
                        .executes(context -> com.ancientkira.mca.server.FamilyRequests.respond(context.getSource().getPlayerOrException(), type,
                                net.minecraft.commands.arguments.UuidArgument.getUuid(context, "sender"), true))))
                .then(Commands.literal("no").then(Commands.argument("sender", net.minecraft.commands.arguments.UuidArgument.uuid())
                        .executes(context -> com.ancientkira.mca.server.FamilyRequests.respond(context.getSource().getPlayerOrException(), type,
                                net.minecraft.commands.arguments.UuidArgument.getUuid(context, "sender"), false))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> warDecision(String name, boolean accept) {
        return Commands.literal(name).then(Commands.argument("proposal", net.minecraft.commands.arguments.UuidArgument.uuid())
                .executes(context -> com.ancientkira.mca.server.VillageDiplomacy.respond(context.getSource().getPlayerOrException(),
                        net.minecraft.commands.arguments.UuidArgument.getUuid(context, "proposal"), accept)));
    }

    private static int endRaid(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var world = player.level();
        Village village = VillageManager.get(world).findNearestVillage(player).orElse(null);
        var raid = world.getRaids().getNearbyRaid(player.blockPosition(), 128 * 128);
        if (village != null) {
            com.ancientkira.mca.server.AutomaticVillageConflicts.get(world).cancelRaidWarning(village.getId());
            if (raid == null) {
                for (var building : village.getBuildings().values()) {
                    raid = world.getRaids().getNearbyRaid(building.getSourceBlock(), 128 * 128);
                    if (raid != null) break;
                }
            }
        }
        if (raid == null) {
            player.sendSystemMessage(Component.translatable("command.mca.raid.none"));
            return 0;
        }
        raid.stop();
        com.ancientkira.mca.server.PillagerRaids.update(raid, world);
        world.getRaids().setDirty();
        if (village != null) village.getCivilRegistry().ifPresent(registry -> registry.addText(
                Component.translatable("command.mca.raid.ended")));
        player.sendSystemMessage(Component.translatable("command.mca.raid.ended"));
        return 1;
    }

    private static int danceParty(CommandContext<CommandSourceStack> context, boolean start) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        Village village = VillageManager.get((net.minecraft.server.level.ServerLevel) player.level())
                .findNearestVillage(player).orElse(null);
        if (village == null) {
            player.sendSystemMessage(Component.translatable("command.mca.danceparty.no_village"));
            return 0;
        }
        net.minecraft.world.item.ItemStack disc = player.getMainHandItem();
        if (!com.ancientkira.mca.compat.DiscCordMusic.playable(disc)) disc = player.getOffhandItem();
        boolean success = start ? village.getMusic().start(player.blockPosition(), disc) : village.getMusic().end(player.blockPosition());
        player.sendSystemMessage(Component.translatable("command.mca.danceparty." +
                (start ? (success ? "started" : village.getMusic().getStartFailure()) : (success ? "ended" : "not_active"))));
        return success ? 1 : 0;
    }

    private static int startRaid(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        var world = player.level();
        Village village = VillageManager.get(world).findNearestVillage(player).orElse(null);
        if (village == null && !world.isVillage(player.blockPosition())) {
            player.sendSystemMessage(Component.translatable("command.mca.raid.no_village"));
            return 0;
        }
        if (world.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) {
            player.sendSystemMessage(Component.translatable("command.mca.raid.peaceful"));
            return 0;
        }
        net.minecraft.core.BlockPos center = village == null ? player.blockPosition()
                : new net.minecraft.core.BlockPos(village.getCenter().getX(), village.getCenter().getY(), village.getCenter().getZ());
        if (world.getRaids().getNearbyRaid(center, 128 * 128) != null) {
            player.sendSystemMessage(Component.translatable("command.mca.raid.already_active"));
            return 0;
        }
        var raid = com.ancientkira.mca.server.RaidStarter.start(player, village);
        if (raid == null) {
            player.sendSystemMessage(Component.translatable("command.mca.raid.disabled"));
            return 0;
        }
        if (village != null) {
            com.ancientkira.mca.server.AutomaticVillageConflicts.get(world).cancelRaidWarning(village.getId());
            village.getCivilRegistry().ifPresent(registry -> registry.addText(
                    Component.translatable("mca.conflict.raid_started", village.getName())));
        }
        player.sendSystemMessage(Component.translatable("command.mca.raid.started"));
        return 1;
    }

    private static boolean canAccessLocalAiCommands(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || isSingleplayer(source);
    }

    private static boolean isSingleplayer(CommandSourceStack source) {
        return source.getServer() != null && source.getServer().isSingleplayer();
    }

    private static int chatAIHelp(CommandContext<CommandSourceStack> ctx) {
        if (!canAccessLocalAiCommands(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        return enableChatAI(ctx, (new Config()).villagerChatAIModel, (new Config()).villagerChatAIEndpoint, (new Config()).villagerChatAIToken);
    }

    private static int openChatAIContext(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!ChatAIContext.canEdit(player)) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Optional<VillagerEntityMCA> villager = ChatAI.findClosestVillager(player);
        Optional<Village> village = villager.flatMap(Village::findNearest);
        if (village.isEmpty()) village = VillageManager.get(player.level()).findNearestVillage(player);
        Network.sendToPlayer(new ChatAIContextResponse(
                player.level().dimension(), villager.isPresent(), villager.map(VillagerEntityMCA::getUUID).orElse(Util.NIL_UUID),
                villager.map(v -> v.getName().getString()).orElse(""), villager.map(VillagerEntityMCA::getChatAIPrompt).orElse(""),
                villager.map(v -> v.getNickname(player.getUUID())).orElse(""),
                player.getName().getString(), PlayerSaveData.get(player).getChatAIPrompt(), village.isPresent(),
                village.map(Village::getId).orElse(-1), village.map(Village::getName).orElse(""),
                village.map(Village::getChatAIPrompt).orElse(""), Config.getInstance().villagerChatAISystemPrompt
        ), player);
        return 1;
    }

    private static int inworldAIKey(CommandContext<CommandSourceStack> ctx, String apiKey) {
        if (!canAccessLocalAiCommands(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Config.getInstance().inworldAIToken = apiKey;
        Config.getInstance().save();
        return 0;
    }

    private static int inworldAICharacter(CommandContext<CommandSourceStack> ctx, String name, String endpoint) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null || !canAccessLocalAiCommands(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Optional<VillagerEntityMCA> optionalVillager = ChatAI.findVillagerInArea(player, name);
        optionalVillager.ifPresent(v -> {
            Config.getInstance().inworldAIResourceNames.put(v.getUUID(), endpoint);
            ChatAI.clearStrategy(v.getUUID());
            Config.getInstance().save();
        });
        return 0;
    }

    private static int enableChatAI(CommandContext<CommandSourceStack> ctx, String model, String endpoint, String token) {
        if (!canAccessLocalAiCommands(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Config.getInstance().enableVillagerChatAI = true;
        Config.getInstance().villagerChatAIModel = model;
        Config.getInstance().villagerChatAIEndpoint = endpoint;
        Config.getInstance().villagerChatAIToken = token;
        Config.getInstance().save();

        if (model.equals("default")) {
            sendMessage(ctx, Component.translatable("mca.ai_help").withStyle(s -> s
                    .withClickEvent(new ClickEvent.OpenUrl(URI.create("https://ancientkira21.github.io/mcaihelp.html")))
            ));
        } else {
            sendMessage(ctx, "command.chat_ai.enabled");
        }
        return 0;
    }

    private static int disableChatAI(CommandContext<CommandSourceStack> c) {
        if (!canAccessLocalAiCommands(c.getSource())) {
            sendMessage(c, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Config.getInstance().enableVillagerChatAI = false;
        Config.getInstance().save();
        sendMessage(c, "command.chat_ai.disabled");
        return 0;
    }

    private static int setupPlayer2(CommandContext<CommandSourceStack> ctx) {
        if (!canAccessLocalAiCommands(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        // Use player2s endpoint
        Config.getInstance().enableVillagerChatAI = true;
        Config.getInstance().villagerChatAIModel = "player2";
        Config.getInstance().villagerChatAIEndpoint = "http://127.0.0.1:4315/v1/chat/completions";
        Config.getInstance().villagerChatAIToken = "";
        Config.getInstance().villagerChatAIUseTools = true;

        // And turn on TTS
        Config.getInstance().enableOnlineTTS = true;
        Config.getInstance().onlineTTSModel = "player2";

        Config.getInstance().save();

        sendMessage(ctx, Component.translatable("command.chat_ai.player2").withStyle(s -> s
                .withClickEvent(new ClickEvent.OpenUrl(URI.create("https://player2.game/")))));
        return 0;
    }

    private static int ttsEnable(CommandContext<CommandSourceStack> ctx, String model) {
        if (!isSingleplayer(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Config.getInstance().enableOnlineTTS = true;
        Config.getInstance().onlineTTSModel = model;
        Config.getInstance().save();
        sendMessage(ctx, Component.translatable("command.tts.enabled." + model));
        return 0;
    }

    private static int ttsDisable(CommandContext<CommandSourceStack> ctx) {
        if (!isSingleplayer(ctx.getSource())) {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 0;
        }
        Config.getInstance().enableOnlineTTS = false;
        Config.getInstance().save();

        return 0;
    }

    private static int editor(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return 1;
        }
        if (ctx.getSource().permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || Config.getInstance().allowFullPlayerEditor) {
            Network.sendToPlayer(new OpenGuiRequest(OpenGuiRequest.Type.VILLAGER_EDITOR, player), player);
            return 0;
        } else if (Config.getInstance().allowLimitedPlayerEditor) {
            Network.sendToPlayer(new OpenGuiRequest(OpenGuiRequest.Type.LIMITED_VILLAGER_EDITOR, player), player);
            return 0;
        } else {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 1;
        }
    }

    private static int destiny(CommandContext<CommandSourceStack> ctx) {
        if (ctx.getSource().permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || Config.getInstance().allowDestinyCommandOnce) {
            ServerPlayer player = ctx.getSource().getPlayer();
            if (player != null && !PlayerSaveData.get(player).isEntityDataSet() || Config.getInstance().allowDestinyCommandMoreThanOnce) {
                ServerInteractionManager.launchDestiny(player);
                return 0;
            } else {
                sendMessage(ctx, Component.translatable("command.only_one_destiny").withStyle(ChatFormatting.RED));
                return 1;
            }
        } else {
            sendMessage(ctx, Component.translatable("command.no_permission").withStyle(ChatFormatting.RED));
            return 1;
        }
    }

    private static int mail(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return 1;
        }
        PlayerSaveData data = PlayerSaveData.get(player);
        if (data.hasMail()) {
            int collected = 0;
            while (data.hasMail() && collected++ < 3 && player.getInventory().getFreeSlot() >= 0) {
                player.getInventory().placeItemBackInInventory(data.getMail());
            }
        } else {
            sendMessage(ctx, "command.no_mail");
        }
        return 0;
    }

    private static int verify(CommandContext<CommandSourceStack> ctx) {
        sendMessage(ctx, "No premium tiers allowed.");
        return 0;
    }

    private static int propose(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
        ServerInteractionManager.getInstance().sendProposal(ctx.getSource().getPlayer(), target);

        return 0;
    }

    private static int accept(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
        ServerInteractionManager.getInstance().acceptProposal(ctx.getSource().getPlayer(), target);
        return 0;
    }

    private static int displayProposal(CommandContext<CommandSourceStack> ctx) {
        ServerInteractionManager.getInstance().listProposals(ctx.getSource().getPlayer());

        return 0;
    }

    private static int procreate(CommandContext<CommandSourceStack> ctx) {
        ServerInteractionManager.getInstance().procreate(ctx.getSource().getPlayer());
        return 0;
    }

    private static int separate(CommandContext<CommandSourceStack> ctx) {
        ServerInteractionManager.getInstance().endMarriage(ctx.getSource().getPlayer());
        return 0;
    }

    private static int reject(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
        ServerInteractionManager.getInstance().rejectProposal(ctx.getSource().getPlayer(), target);
        return 0;
    }


    private static ArgumentBuilder<CommandSourceStack, ?> register(String name, com.mojang.brigadier.Command<CommandSourceStack> cmd) {
        return Commands.literal(name).requires(Commands.hasPermission(Commands.LEVEL_ALL)).executes(cmd);
    }

    private static ArgumentBuilder<CommandSourceStack, ?> register(String name) {
        return Commands.literal(name).requires(Commands.hasPermission(Commands.LEVEL_ALL));
    }

    private static void sendMessage(CommandContext<CommandSourceStack> ctx, String message) {
        sendMessage(ctx, Component.translatable(message));
    }

    private static void sendMessage(CommandContext<CommandSourceStack> ctx, Component message) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player != null) {
            player.sendSystemMessage(message);
        }
    }
}
