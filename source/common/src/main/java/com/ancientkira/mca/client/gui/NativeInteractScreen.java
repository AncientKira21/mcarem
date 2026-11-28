package com.ancientkira.mca.client.gui;

import com.ancientkira.mca.entity.VillagerEntityMCA;

public final class NativeInteractScreen extends InteractScreen {
    private final boolean merchant;

    public NativeInteractScreen(VillagerEntityMCA profile, boolean merchant) {
        super(profile);
        this.merchant = merchant;
    }

    @Override
    public void setLayout(String layout) {
        super.setLayout(layout.equals("interact") || layout.equals("native_interact")
                ? "native_interact" : merchant ? "native_merchant" : "native_social");
    }
}
