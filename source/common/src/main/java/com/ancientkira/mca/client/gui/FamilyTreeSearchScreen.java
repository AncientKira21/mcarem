package com.ancientkira.mca.client.gui;

import com.ancientkira.mca.MCA;
import com.ancientkira.mca.network.FamilyTreeSearchEntry;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.c2s.FamilyTreeUUIDLookup;
import com.ancientkira.mca.util.compat.ButtonWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.NonNull;

import java.util.LinkedList;
import java.util.List;
import java.util.UUID;

public class FamilyTreeSearchScreen extends Screen {
    static final int DATA_WIDTH = 120;
    protected static final int RESULT_ROW_HEIGHT = 20;
    protected static final int RESULT_ROW_GAP = 1;
    protected static final int RESULTS_PER_PAGE = 5;

    protected List<FamilyTreeSearchEntry> list = new LinkedList<>();
    private ButtonWidget buttonPage;
    protected int pageNumber;
    protected String searchTerm = "";

    private FamilyTreeSearchEntry selectedVillager;

    private int mouseX;
    private int mouseY;

    public FamilyTreeSearchScreen() {
        this(Component.translatable("gui.family_tree.title"));
    }

    protected FamilyTreeSearchScreen(Component title) {
        super(title);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void init() {
        EditBox field = addRenderableWidget(new EditBox(this.font, width / 2 - DATA_WIDTH / 2, height / 2 - 80, DATA_WIDTH, 18, Component.translatable("structure_block.structure_name")));
        field.setMaxLength(32);
        field.setResponder(this::searchVillager);
        field.setValue(searchTerm);
        field.setFocused(true);
        setFocused(field);

        addRenderableWidget(new ButtonWidget(width / 2 - 44, height / 2 + 82, 88, 20, Component.translatable("gui.done"), sender -> {
            onClose();
        }));

        addRenderableWidget(new ButtonWidget(width / 2 - 24 - 20, height / 2 + 60, 20, 20, Component.literal("<"), (b) -> {
            if (pageNumber > 0) {
                pageNumber--;
            }
        }));
        addRenderableWidget(new ButtonWidget(width / 2 + 24, height / 2 + 60, 20, 20, Component.literal(">"), (b) -> {
            if (pageNumber < pageCount() - 1) {
                pageNumber++;
            }
        }));
        buttonPage = addRenderableWidget(new ButtonWidget(width / 2 - 24, height / 2 + 60, 48, 20, Component.literal("1/1"), (b) -> {
        }));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(context, mouseX, mouseY, partialTick);
        context.fill(width / 2 - DATA_WIDTH / 2 - 10, height / 2 - 110, width / 2 + DATA_WIDTH / 2 + 10, height / 2 + 110, 0x66000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.extractRenderState(context, mouseX, mouseY, delta);

        this.mouseX = mouseX;
        this.mouseY = mouseY;

        renderVillagers(context);

        Component searchHint = getSearchHint();
        if (searchHint != null) {
            context.centeredText(font, searchHint, width / 2, height / 2 - 60, 0xffaaaaaa);
        }
        context.centeredText(font, getTitle(), width / 2, height / 2 - 100, 16777215);
    }

    private void renderVillagers(GuiGraphicsExtractor context) {
        int maxPages = pageCount();
        pageNumber = Math.min(pageNumber, maxPages - 1);
        buttonPage.setMessage(Component.literal((pageNumber + 1) + "/" + maxPages));

        selectedVillager = null;
        for (int i = 0; i < RESULTS_PER_PAGE; i++) {
            int index = i + pageNumber * RESULTS_PER_PAGE;
            if (index < list.size()) {
                int y = height / 2 - 52 + (getSearchHint() == null ? 0 : 4)
                        + i * (RESULT_ROW_HEIGHT + RESULT_ROW_GAP);
                boolean hover = isMouseWithin(width / 2 - DATA_WIDTH / 2, y - 1, DATA_WIDTH, RESULT_ROW_HEIGHT);
                FamilyTreeSearchEntry entry = list.get(index);

                if (hover) {
                    selectedVillager = entry;
                }

                List<FormattedCharSequence> lines = font.split(relationshipLabel(entry), DATA_WIDTH);
                int textY = y + Math.max(1, (RESULT_ROW_HEIGHT - Math.min(2, lines.size()) * font.lineHeight) / 2);
                for (int lineIndex = 0; lineIndex < Math.min(2, lines.size()); lineIndex++) {
                    context.centeredText(font, lines.get(lineIndex), width / 2, textY + lineIndex * font.lineHeight, hover ? 0xFFD7D784 : 0xFFFFFFFF);
                }
                renderRowExtra(context, entry, y);
            } else {
                break;
            }
        }
    }

    protected void searchVillager(String v) {
        searchTerm = v;
        if (!MCA.isBlankString(v)) {
            Network.sendToServer(new FamilyTreeUUIDLookup(v, false));
        } else {
            setList(List.of());
        }
    }

    public void setList(List<FamilyTreeSearchEntry> list) {
        this.list = list;
        pageNumber = Math.min(pageNumber, pageCount() - 1);
    }

    protected void removeSearchResult(UUID villager) {
        setList(list.stream().filter(entry -> !entry.uuid().equals(villager)).toList());
    }

    protected boolean deleteVillager(FamilyTreeSearchEntry villager) {
        return false;
    }

    protected Component getSearchHint() {
        return null;
    }

    public boolean acceptsDeceasedVillagersOnly() {
        return false;
    }

    protected boolean isMouseWithin(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    protected void renderRowExtra(GuiGraphicsExtractor context, FamilyTreeSearchEntry entry, int rowY) {
    }

    protected boolean mouseClickedExtra(MouseButtonEvent event) {
        return false;
    }

    @Override
    public boolean mouseClicked(@NonNull MouseButtonEvent event, boolean doubleClick) {
        if (mouseClickedExtra(event)) {
            return true;
        }
        if (selectedVillager != null && event.button() == 0) {
            selectVillager(selectedVillager.name(), selectedVillager.uuid());
            return true;
        } else if (selectedVillager != null && event.button() == 1) {
            return deleteVillager(selectedVillager);
        }

        return super.mouseClicked(event, doubleClick);
    }

    protected void selectVillager(String name, UUID villager) {
        minecraft.setScreen(new FamilyTreeScreen(villager));
    }

    private int pageCount() {
        return Math.max(1, (int) Math.ceil(list.size() / (double) RESULTS_PER_PAGE));
    }

    private Component relationshipLabel(FamilyTreeSearchEntry entry) {
        return Component.literal(entry.name()).append(" - ").append(childOfLabel(entry));
    }

    private Component childOfLabel(FamilyTreeSearchEntry entry) {
        if (MCA.isBlankString(entry.mother()) && MCA.isBlankString(entry.father())) {
            return Component.translatable("gui.family_tree.child_of_0");
        } else if (MCA.isBlankString(entry.mother())) {
            return Component.translatable("gui.family_tree.child_of_1", entry.father());
        } else if (MCA.isBlankString(entry.father())) {
            return Component.translatable("gui.family_tree.child_of_1", entry.mother());
        } else {
            return Component.translatable("gui.family_tree.child_of_2", entry.father(), entry.mother());
        }
    }
}
