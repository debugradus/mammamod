package com.gradus.mamamod;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Всё, что мама знает про одного игрока. Время хранится в игровых тиках мода (20 тиков = 1 секунда). */
public class PlayerState {
    public final UUID id;
    public String name;

    public int mood;
    public long moodSum;
    public long moodSamples;

    // Звонки
    public Calls.Call call;
    public Calls.Q lastQuestion;
    public long nextCallTick;
    public long declineReadyTick;

    // Заморозка (во время звонка и от наказаний)
    public long frozenUntil;
    public Vec3 frozenPos;
    public ResourceKey<Level> frozenDim;

    // Мама лично
    public UUID mamaEntity;
    public long mamaDespawnTick = -1;
    public long rageUntil = -1;
    public long nextRageSlap;

    // Еда
    public long eatDeadline = -1;
    public long cutletLockUntil;
    public long soupDeadline = -1;
    public long nextSoupTick;

    // Бонусы и правила
    public long nextGiftTick;
    public long nextColdMsgTick;
    public long curfewTicks;
    public boolean wasDay = true;
    public boolean dimPermission;
    public long nextCleanTick;
    public BlockPos closetPos;
    public long lastAdvancementTick = -1_000_000;
    public long phoneReadyTick;
    public long arrestUntil;

    // Внуки
    public long nextKidTick = -1;
    public final List<Kid> kids = new ArrayList<>();

    public PlayerState(UUID id, String name, int mood) {
        this.id = id;
        this.name = name;
        this.mood = mood;
    }

    public String status() {
        if (mood >= 80) return "Гордится";
        if (mood >= 50) return "Нормально";
        if (mood >= 25) return "Недовольна";
        return "В ярости";
    }

    public double averageMood() {
        return moodSamples == 0 ? mood : (double) moodSum / moodSamples;
    }

    public static class Kid {
        public UUID entityId;
        public long fedUntil;
        public long nextCryTick;
        public boolean warned;

        public Kid(UUID entityId, long fedUntil) {
            this.entityId = entityId;
            this.fedUntil = fedUntil;
        }
    }
}
