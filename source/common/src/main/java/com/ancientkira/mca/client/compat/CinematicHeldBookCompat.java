package com.ancientkira.mca.client.compat;

import com.ancientkira.mca.client.gui.ExtendedBookScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public final class CinematicHeldBookCompat {
    private CinematicHeldBookCompat() {}

    private static Field field(Class<?> clazz, String name) {
        try {
            Field f = clazz.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean handleClick(Object station, int button, boolean state) {
        if (button != 0 || station == null) return false;

        try {
            Field bookField = field(station.getClass(), "book");
            if (bookField == null) return false;
            Object openBook = bookField.get(station);
            if (openBook == null) return false;

            Field screenField = field(station.getClass(), "originalScreen");
            Screen screen = screenField != null ? (Screen) screenField.get(station) : null;

            Field originField = field(openBook.getClass(), "origin");
            Field aField = field(openBook.getClass(), "a");
            Field sField = field(openBook.getClass(), "s");
            Field nField = field(openBook.getClass(), "n");
            Field spreadField = field(openBook.getClass(), "spread");
            Field textField = field(openBook.getClass(), "text");
            if (originField == null || aField == null || sField == null || nField == null || spreadField == null) {
                return false;
            }

            Vec3 origin = (Vec3) originField.get(openBook);
            Vec3 a = (Vec3) aField.get(openBook);
            Vec3 s = (Vec3) sField.get(openBook);
            Vec3 n = (Vec3) nField.get(openBook);
            int spread = spreadField.getInt(openBook);

            @SuppressWarnings("unchecked")
            List<FormattedText> text = textField != null ? (List<FormattedText>) textField.get(openBook) : null;
            if (text == null || text.isEmpty()) {
                if (screen instanceof ExtendedBookScreen ext) {
                    text = new java.util.ArrayList<>(ext.getBook().writtenPages(true));
                }
            }
            if (text == null || text.isEmpty()) return false;

            Class<?> pickingClass = Class.forName("dev.dyslexic.cinematic.client.Picking");
            Method cursorOnPlane = pickingClass.getMethod("cursorOnPlane", Vec3.class, Vec3.class);
            Vec3 hit = (Vec3) cursorOnPlane.invoke(null, origin.add(n.scale(0.02)), n.normalize());
            if (hit == null) return false;

            Vec3 rel = hit.subtract(origin);
            double across = rel.dot(a) / a.lengthSqr();
            double slope = rel.dot(s) / s.lengthSqr();

            if (Math.abs(slope) > 0.280381679389313 || Math.abs(across) > 0.447) return false;

            boolean left = across < 0;
            int pageIndex = left ? (spread * 2 - 1) : (spread * 2);
            if (pageIndex < 0 || pageIndex >= text.size()) return false;

            double u = left ? ((across + 0.407) / 0.400) : ((across - 0.007) / 0.400);
            if (u < 0.0 || u > 1.0) return false;

            double v = (slope + 0.250381679389313) / 0.500763358778626;
            if (v < 0.0 || v > 1.0) return false;

            double pageX = u * 131.0;
            double pageY = v * 164.0;

            int textX = left ? 7 : 10;
            int textY = 22;
            int lineHeight = 9;
            int textW = 114;
            int maxLines = 14;

            FormattedText pageText = text.get(pageIndex);
            Font font = Minecraft.getInstance().font;
            List<FormattedCharSequence> lines = font.split(pageText, textW);

            ActiveTextCollector.ClickableStyleFinder finder = new ActiveTextCollector.ClickableStyleFinder(
                    font, (int) Math.round(pageX), (int) Math.round(pageY)
            );
            int count = Math.min(maxLines, lines.size());
            for (int m = 0; m < count; ++m) {
                finder.accept(textX, textY + m * lineHeight, lines.get(m));
            }

            Style style = finder.result();
            if (style != null && style.getClickEvent() != null) {
                return executeClick(station, screen, style.getClickEvent());
            }
        } catch (Throwable ignored) {}

        return false;
    }

    public static boolean handleKeyPressed(Object station, int key) {
        if (station == null) return false;

        // Key 'E' opens original screen if present
        if (key == 69) {
            return openOriginalScreen(station);
        }

        // Hotkeys 'Y' (89) for Yes and 'N' (78) for No
        if (key == 89 || key == 78) {
            try {
                Field bookField = field(station.getClass(), "book");
                if (bookField == null) return false;
                Object openBook = bookField.get(station);
                if (openBook == null) return false;

                Field screenField = field(station.getClass(), "originalScreen");
                Screen screen = screenField != null ? (Screen) screenField.get(station) : null;

                Field spreadField = field(openBook.getClass(), "spread");
                Field textField = field(openBook.getClass(), "text");
                if (spreadField == null) return false;

                int spread = spreadField.getInt(openBook);
                @SuppressWarnings("unchecked")
                List<FormattedText> text = textField != null ? (List<FormattedText>) textField.get(openBook) : null;
                if (text == null || text.isEmpty()) {
                    if (screen instanceof ExtendedBookScreen ext) {
                        text = new java.util.ArrayList<>(ext.getBook().writtenPages(true));
                    }
                }
                if (text == null || text.isEmpty()) return false;

                int[] pagesToCheck = new int[]{spread * 2 - 1, spread * 2};
                Font font = Minecraft.getInstance().font;

                for (int pageIdx : pagesToCheck) {
                    if (pageIdx < 0 || pageIdx >= text.size()) continue;
                    FormattedText pageText = text.get(pageIdx);
                    List<FormattedCharSequence> lines = font.split(pageText, 114);

                    AtomicReference<ClickEvent> matched = new AtomicReference<>();
                    for (FormattedCharSequence line : lines) {
                        line.accept((index, style, cp) -> {
                            ClickEvent ce = style.getClickEvent();
                            if (ce instanceof ClickEvent.RunCommand(String cmd)) {
                                String lower = cmd.toLowerCase();
                                boolean isYes = lower.contains(" yes") || lower.endsWith("yes") || lower.contains("/yes");
                                boolean isNo = lower.contains(" no") || lower.contains("/no") || (lower.endsWith("no") && !lower.endsWith("not"));
                                if (key == 89 && isYes) {
                                    matched.set(ce);
                                    return false;
                                }
                                if (key == 78 && isNo) {
                                    matched.set(ce);
                                    return false;
                                }
                            }
                            return true;
                        });
                        if (matched.get() != null) break;
                    }

                    if (matched.get() != null) {
                        return executeClick(station, screen, matched.get());
                    }
                }
            } catch (Throwable ignored) {}
        }

        return false;
    }

    public static boolean executeClick(Object station, Screen screen, ClickEvent clickEvent) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));

        switch (clickEvent) {
            case ClickEvent.ChangePage(int page) -> {
                try {
                    Field bookField = field(station.getClass(), "book");
                    if (bookField != null) {
                        Object openBook = bookField.get(station);
                        if (openBook != null) {
                            Method openAt = openBook.getClass().getDeclaredMethod("openAt", int.class);
                            openAt.setAccessible(true);
                            openAt.invoke(openBook, Math.max(0, (page + 1) / 2));
                            return true;
                        }
                    }
                } catch (Throwable ignored) {}
                return false;
            }
            case ClickEvent.RunCommand(String command) -> {
                dropScene();
                LocalPlayer player = minecraft.player;
                if (player != null) {
                    if (command.startsWith("/")) {
                        player.connection.sendCommand(command.substring(1));
                    } else {
                        player.connection.sendChat(command);
                    }
                }
                return true;
            }
            case ClickEvent.OpenUrl(URI url) -> {
                dropScene();
                Util.getPlatform().openUri(url);
                return true;
            }
            case ClickEvent.CopyToClipboard(String copyText) -> {
                minecraft.keyboardHandler.setClipboard(copyText);
                return true;
            }
            default -> {
                dropScene();
                return true;
            }
        }
    }

    public static void dropScene() {
        try {
            Class<?> sceneClass = Class.forName("dev.dyslexic.cinematic.client.Scene");
            Method dropMethod = sceneClass.getMethod("drop");
            dropMethod.invoke(null);
        } catch (Throwable ignored) {}
        Minecraft.getInstance().setScreen(null);
    }

    public static boolean openOriginalScreen(Object station) {
        try {
            Field screenField = field(station.getClass(), "originalScreen");
            if (screenField == null) return false;
            Screen screen = (Screen) screenField.get(station);
            if (screen != null) {
                Class<?> heldBooks = Class.forName("dev.dyslexic.cinematic.client.HeldBooks");
                Method editMethod = heldBooks.getDeclaredMethod("edit", Screen.class);
                editMethod.setAccessible(true);
                editMethod.invoke(null, screen);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
