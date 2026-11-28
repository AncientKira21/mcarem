package com.ancientkira.mca.entity;

public interface Status {
    byte VILLAGER_HEARTS = 12;
    byte VILLAGER_ANGRY = 13;
    byte VILLAGER_HAPPY = 14;

    byte MCA_VILLAGER_NEG_INTERACTION = 15;
    byte MCA_VILLAGER_POS_INTERACTION = 16;
    byte MCA_VILLAGER_TRAGEDY = 17;
    byte MCA_VILLAGER_REVIVED = -120;
    byte MCA_VILLAGER_GREETING = -121;
    byte MCA_VILLAGER_HURT = -122;
    byte MCA_VILLAGER_SCREAM = -123;
    byte MCA_VILLAGER_GREETING_RELATIVE = -127;
    byte MCA_VILLAGER_WELCOME_BACK = -126;

    byte VILLAGER_POTION_SPLASH = 42;
    byte PLAYER_CLOUD_EFFECT = 43;

    byte MOB_SPAWN = 20;
}
