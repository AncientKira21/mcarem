package com.ancientkira.mca.client.gui;

import com.ancientkira.mca.network.FamilyTreeSearchEntry;
import com.ancientkira.mca.util.compat.ButtonWidget;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.c2s.FamilyTreeUUIDLookup;
import com.ancientkira.mca.network.c2s.VillagerReviverActionMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.UUID;

public class VillagerReviverSearchScreen extends FamilyTreeSearchScreen {
    public VillagerReviverSearchScreen() {
        super(Component.translatable("gui.villager_reviver.title"));
    }

    private void reviveBatch(VillagerReviverActionMessage.Action action) {
        Network.sendToServer(new VillagerReviverActionMessage(new UUID(0, 0), action));
        onClose();
    }

    private void confirmBatch(VillagerReviverActionMessage.Action action, String title, String message) {
        Minecraft client = Minecraft.getInstance();
        client.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                reviveBatch(action);
            } else {
                client.setScreen(this);
            }
        }, Component.literal(title), Component.literal(message), CommonComponents.GUI_YES, CommonComponents.GUI_CANCEL));
    }

    private int refreshTicks;

    @Override
    public void init() {
        super.init();
        for (var child : children()) {
            if (child instanceof ButtonWidget button && button.getMessage().equals(Component.translatable("gui.done"))) {
                button.setX(width / 2 + 95);
                button.setWidth(75);
            }
        }
        addRenderableWidget(new ButtonWidget(width / 2 - 170, height / 2 + 82, 80, 20,
                Component.translatable("gui.villager_reviver.all"),
                button -> confirmBatch(VillagerReviverActionMessage.Action.REVIVE_ALL,
                        "Confirm Revive All",
                        "Revive EVERY deceased villager in the entire world?")));
        addRenderableWidget(new ButtonWidget(width / 2 - 86, height / 2 + 82, 80, 20,
                Component.translatable("gui.villager_reviver.village"),
                button -> confirmBatch(VillagerReviverActionMessage.Action.REVIVE_VILLAGE,
                        "Confirm Revive Village",
                        "Revive all deceased villagers belonging to this village?")));
        addRenderableWidget(new ButtonWidget(width / 2 - 2, height / 2 + 82, 93, 20,
                Component.translatable("gui.villager_reviver.outlaws"),
                button -> confirmBatch(VillagerReviverActionMessage.Action.REVIVE_VILLAGE_OUTLAWS,
                        "Confirm Revive Outlaws",
                        "Revive all deceased outlaws belonging to this village?")));
        addRenderableWidget(new ButtonWidget(width / 2 - 170, height / 2 + 106, 110, 20,
                Component.literal("Cancel Revival"), button -> reviveBatch(VillagerReviverActionMessage.Action.CANCEL)));
        addRenderableWidget(new ButtonWidget(width / 2 - 56, height / 2 + 106, 110, 20,
                Component.literal("Purge Village"),
                button -> confirmBatch(VillagerReviverActionMessage.Action.PURGE_VILLAGE,
                        "Confirm Purge Village",
                        "Permanently delete all deceased entries in this village (except ★ whitelisted villagers)?")));
        addRenderableWidget(new ButtonWidget(width / 2 + 58, height / 2 + 106, 112, 20,
                Component.literal("Purge All"),
                button -> confirmBatch(VillagerReviverActionMessage.Action.PURGE_ALL,
                        "Confirm Purge All",
                        "Permanently delete ALL deceased entries in the world (except ★ whitelisted villagers)?")));
        searchVillager(searchTerm);
    }

    @Override
    protected void renderRowExtra(GuiGraphicsExtractor context, FamilyTreeSearchEntry entry, int rowY) {
        int starX = width / 2 + DATA_WIDTH / 2 + 6;
        int starY = rowY + 4;
        boolean hover = isMouseWithin(starX - 2, starY - 2, 14, 14);
        int color = entry.whitelisted() ? 0xFFFFD700 : (hover ? 0xFFFFFFFF : 0xFF888888);
        context.text(font, entry.whitelisted() ? "★" : "☆", starX, starY, color);
    }

    @Override
    protected boolean mouseClickedExtra(MouseButtonEvent event) {
        if (event.button() != 0) return false;
        int starX = width / 2 + DATA_WIDTH / 2 + 6;
        for (int i = 0; i < RESULTS_PER_PAGE; i++) {
            int index = i + pageNumber * RESULTS_PER_PAGE;
            if (index >= list.size()) break;
            int rowY = height / 2 - 52 + (getSearchHint() == null ? 0 : 4) + i * (RESULT_ROW_HEIGHT + RESULT_ROW_GAP);
            int starY = rowY + 4;
            if (isMouseWithin(starX - 2, starY - 2, 14, 14)) {
                FamilyTreeSearchEntry entry = list.get(index);
                Network.sendToServer(new VillagerReviverActionMessage(entry.uuid(), VillagerReviverActionMessage.Action.TOGGLE_WHITELIST));
                var updated = new java.util.ArrayList<>(list);
                updated.set(index, new FamilyTreeSearchEntry(entry.uuid(), entry.name(), entry.father(), entry.mother(), !entry.whitelisted()));
                setList(updated);
                return true;
            }
        }
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (++refreshTicks >= 40) {
            refreshTicks = 0;
            searchVillager(searchTerm);
        }
    }

    @Override
    protected Component getSearchHint() {
        return Component.translatable("gui.villager_reviver.hint");
    }

    @Override
    public boolean acceptsDeceasedVillagersOnly() {
        return true;
    }

    @Override
    protected void searchVillager(String search) {
        searchTerm = search;
        Network.sendToServer(new FamilyTreeUUIDLookup(search, true));
    }

    @Override
    protected void selectVillager(String name, UUID villager) {
        Network.sendToServer(new VillagerReviverActionMessage(villager, VillagerReviverActionMessage.Action.REVIVE));
        onClose();
    }

    @Override
    protected boolean deleteVillager(FamilyTreeSearchEntry villager) {
        Minecraft client = Minecraft.getInstance();
        client.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                Network.sendToServer(new VillagerReviverActionMessage(
                        villager.uuid(), VillagerReviverActionMessage.Action.DELETE));
                removeSearchResult(villager.uuid());
            }
            client.setScreen(this);
        }, Component.translatable("gui.villager_reviver.delete.title"),
                Component.translatable("gui.villager_reviver.delete.confirm", villager.name()),
                Component.translatable("gui.villager_reviver.delete.yes"), CommonComponents.GUI_CANCEL));
        return true;
    }
}
