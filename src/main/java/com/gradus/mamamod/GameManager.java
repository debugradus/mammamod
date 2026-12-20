package com.gradus.mamamod;

import net.minecraft.ChatFormatting;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Вся логика мамы. Работает только на сервере, клиентам ничего рисовать не нужно. */
public final class GameManager {
    private static final GameManager INSTANCE = new GameManager();

    public static GameManager get() {
        return INSTANCE;
    }

    public static final String TAG = "mama";
    public static final String NPC_TAG = "mama_npc";
    public static final String KID_TAG = "mama_kid";
    private static final String OBJECTIVE = "mama_mood";

    private static final String[] RAGE_LINES = {
            "Я тебе что говорила?!",
            "Вот будут свои дети — поймёшь!",
            "Мне соседка всё рассказала!",
            "Ты мне не груби!",
            "Я тебя рожала двенадцать часов!",
            "Опять со своими друзьями сидишь?!",
            "А ну иди сюда!"
    };

    private static final String[] VISIT_LINES = {
            "Я тут мимо проходила. Шапку надел?",
            "Сюрприз! Мама пришла проверить, чем ты занимаешься.",
            "Я на минутку. Ты поел вообще?",
            "Мне соседка сказала, что ты тут. Решила зайти."
    };

    private final Map<UUID, PlayerState> states = new HashMap<>();
    private final Random rnd = new Random();
    private boolean running;
    private boolean paused;
    private long now;
    private int phaseOverride;
    private int lastPhase = 1;
    private long nextGossipTick;
    private int callIds;

    private GameManager() {}

    // ---------------------------------------------------------------- общее

    public boolean isRunning() {
        return running;
    }

    public boolean isPaused() {
        return paused;
    }

    private static int sec(int seconds) {
        return seconds * 20;
    }

    public int phase() {
        if (phaseOverride > 0) return phaseOverride;
        long minutes = now / 1200;
        if (minutes < MamaConfig.PHASE2_START_MIN.get()) return 1;
        if (minutes < MamaConfig.PHASE3_START_MIN.get()) return 2;
        return 3;
    }

    private static String phaseName(int phase) {
        return switch (phase) {
            case 1 -> "Мама на работе";
            case 2 -> "Мама пришла домой";
            default -> "Родительское собрание";
        };
    }

    public PlayerState state(ServerPlayer p) {
        PlayerState s = states.get(p.getUUID());
        if (s == null) {
            s = new PlayerState(p.getUUID(), p.getScoreboardName(), MamaConfig.START_MOOD.get());
            s.nextCallTick = now + sec(45 + rnd.nextInt(60));
            s.nextSoupTick = now + sec(MamaConfig.SOUP_INTERVAL.get());
            s.nextCleanTick = now + sec(MamaConfig.CLEAN_INTERVAL.get());
            s.wasDay = true;
            states.put(p.getUUID(), s);
            if (!hasTagged(p, "phone")) givePhone(p);
        }
        s.name = p.getScoreboardName();
        return s;
    }

    private PlayerState peek(ServerPlayer p) {
        return states.get(p.getUUID());
    }

    // ---------------------------------------------------------------- старт / стоп / админка

    public void start(MinecraftServer server) {
        cleanupNpcs(server);
        states.clear();
        running = true;
        paused = false;
        now = 0;
        phaseOverride = 0;
        lastPhase = 1;
        nextGossipTick = sec(MamaConfig.PHASE2_START_MIN.get() * 60 + 60);
        setupScoreboard(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            state(p);
            title(p, lit("МОД НА МАМУ", ChatFormatting.LIGHT_PURPLE), lit("Убей дракона и не расстраивай маму!", ChatFormatting.WHITE));
            sendRules(p);
        }
        broadcast(server, lit("Игра началась! Мама уже набирает номер...", ChatFormatting.LIGHT_PURPLE));
    }

    public void stop(MinecraftServer server, boolean removeBoard) {
        running = false;
        paused = false;
        cleanupNpcs(server);
        for (PlayerState s : states.values()) {
            s.call = null;
            s.frozenPos = null;
            s.kids.clear();
            s.mamaEntity = null;
        }
        if (removeBoard) removeScoreboard(server);
    }

    public void setPaused(boolean value) {
        paused = value;
        if (value) {
            for (PlayerState s : states.values()) s.frozenPos = null;
        }
    }

    public void setPhase(int phase) {
        phaseOverride = phase;
    }

    public void setMood(ServerPlayer p, int value) {
        PlayerState s = state(p);
        int delta = value - s.mood;
        if (delta == 0) return;
        int old = s.mood;
        s.mood = Math.max(0, Math.min(100, value));
        if (old >= 25 && s.mood < 25 && s.rageUntil < now) startRage(p, s);
    }

    public void forceCall(ServerPlayer p) {
        if (!running) return;
        PlayerState s = state(p);
        if (s.call == null) startCall(p, s);
    }

    public String statusText() {
        StringBuilder sb = new StringBuilder();
        sb.append(running ? (paused ? "Игра на паузе" : "Игра идёт") : "Игра не запущена");
        sb.append(", минута ").append(now / 1200).append(", фаза ").append(phase());
        for (PlayerState s : states.values()) {
            sb.append("\n").append(s.name).append(": ").append(s.mood).append(" (").append(s.status()).append(")");
        }
        return sb.toString();
    }

    private void sendRules(ServerPlayer p) {
        p.sendSystemMessage(lit("=== МОД НА МАМУ ===", ChatFormatting.LIGHT_PURPLE));
        p.sendSystemMessage(lit("Цель — первым убить дракона. Мама будет звонить: отвечай кнопками в чате.", ChatFormatting.WHITE));
        p.sendSystemMessage(lit("Мама проверяет, врёшь ты или нет. Справа — табло её настроения.", ChatFormatting.WHITE));
        p.sendSystemMessage(lit("Телефон (часы) — ПКМ, чтобы пожаловаться маме друга или прикрыть его.", ChatFormatting.WHITE));
        p.sendSystemMessage(lit("Мамина шапка: 5 кожи и белая шерсть сверху. В Незер и Энд — только с разрешения мамы.", ChatFormatting.WHITE));
    }

    private void cleanupNpcs(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<Entity> remove = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e.getTags().contains(NPC_TAG)) remove.add(e);
            }
            for (Entity e : remove) e.discard();
        }
    }

    // ---------------------------------------------------------------- главный цикл

    public void tick(MinecraftServer server) {
        if (!running || paused) return;
        now++;

        int phase = phase();
        if (phase != lastPhase) {
            onPhaseChange(server, phase);
            lastPhase = phase;
        }

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSpectator() || !p.isAlive()) continue;
            tickPlayer(server, p, state(p), phase);
        }

        if (phase >= 2 && now >= nextGossipTick) {
            gossip(server);
            nextGossipTick = now + sec(MamaConfig.GOSSIP_INTERVAL.get());
        }

        if (now % 20 == 0) updateScoreboard(server);
    }

    private void tickPlayer(MinecraftServer server, ServerPlayer p, PlayerState s, int phase) {
        // Звонок
        if (s.call != null) {
            long ringing = now - s.call.ringStart;
            if (ringing % 20 == 0) {
                p.playNotifySound(SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.MASTER, 1.0f, 1.2f);
                p.displayClientMessage(lit("☎ МАМА ЗВОНИТ — ответь в чате!", ChatFormatting.LIGHT_PURPLE), true);
            }
            if (ringing >= sec(MamaConfig.ANSWER_TIMEOUT.get())) {
                missedCall(server, p, s);
            }
        } else if (now >= s.nextCallTick) {
            startCall(p, s);
        }

        // Заморозка во время звонка и наказаний
        if (s.call != null || now < s.frozenUntil) {
            enforceFreeze(p, s);
        } else {
            s.frozenPos = null;
        }

        tickMama(server, p, s);

        if (now % 10 == 0) tickKidsFollow(p, s);

        if (now % 20 != 0) return;

        // Раз в секунду
        s.moodSum += s.mood;
        s.moodSamples++;

        if (inDragonFight(p) && s.call == null && s.nextCallTick - now > sec(MamaConfig.CALL_INTERVAL_DRAGON.get())) {
            s.nextCallTick = now + sec(MamaConfig.CALL_INTERVAL_DRAGON.get());
        }

        if (!p.isCreative()) {
            p.causeFoodExhaustion(MamaConfig.EXTRA_EXHAUSTION.get().floatValue());
        }

        // Еда
        if (s.eatDeadline > 0 && now >= s.eatDeadline) {
            s.eatDeadline = -1;
            mamaSays(p, "Раз сам не ешь — вот тебе котлеты! И попробуй только выбросить!");
            giveCutlets(p, s);
        }
        if (now >= s.nextSoupTick && s.soupDeadline < 0) {
            giveSoup(p, s);
            s.nextSoupTick = now + sec(MamaConfig.SOUP_INTERVAL.get());
        }
        if (s.soupDeadline > 0 && now >= s.soupDeadline) {
            s.soupDeadline = -1;
            removeTagged(p, "soup");
            mamaSays(p, "Я старалась, варила, а ты! Суп остыл!");
            changeMood(p, s, -15);
        }

        // Шапка и холод
        if (now % 200 == 0 && !hasHelmet(p) && isColdHere(p)) {
            p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 240, 0, false, true));
            if (!p.isCreative()) p.hurt(p.damageSources().freeze(), 2.0f);
            if (now >= s.nextColdMsgTick) {
                mamaSays(p, "Шапку надень, уши отморозишь!");
                s.nextColdMsgTick = now + sec(40);
            }
        }
        if (now % 1200 == 0 && hasMamaHat(p)) {
            changeMoodSilent(p, s, 1);
        }

        // Мама гордится
        if (s.mood >= 80) {
            if (now % 200 == 0) p.addEffect(new MobEffectInstance(MobEffects.LUCK, 240, 0, false, false));
            if (now >= s.nextGiftTick) {
                giveGift(p);
                s.nextGiftTick = now + sec(300);
            }
        }

        // Фаза 2+: комендантский час и уборка
        if (phase >= 2) {
            tickCurfew(server, p, s);
            if (now >= s.nextCleanTick) {
                cleanInventory(server, p, s);
                s.nextCleanTick = now + sec(MamaConfig.CLEAN_INTERVAL.get());
            }
        }

        // Фаза 3: внуки
        boolean kidCrying = false;
        if (phase >= 3) {
            if (s.nextKidTick < 0) s.nextKidTick = now + sec(20);
            if (now >= s.nextKidTick) {
                spawnKid(p, s);
                s.nextKidTick = now + sec(MamaConfig.KID_INTERVAL.get());
            }
            kidCrying = tickKidsNeeds(p, s);
        }

        // Домашний арест
        if (now < s.arrestUntil) {
            if (p.level().dimension() == Level.OVERWORLD) {
                BlockPos home = homePos(server, p);
                if (p.blockPosition().distSqr(home) > 100) {
                    teleportHome(server, p, s);
                    p.displayClientMessage(lit("Ты под домашним арестом!", ChatFormatting.GOLD), true);
                }
            } else {
                s.frozenUntil = Math.max(s.frozenUntil, now + 20);
            }
        }

        if (now % 100 == 0 && !hasTagged(p, "phone")) givePhone(p);

        if (s.call == null && !kidCrying) {
            p.displayClientMessage(statusLine(s, phase), true);
        }
    }

    private void onPhaseChange(MinecraftServer server, int phase) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (phase == 2) {
                title(p, lit("МАМА ПРИШЛА ДОМОЙ", ChatFormatting.GOLD), lit("Комендантский час, уборка, разрешение на Незер", ChatFormatting.WHITE));
            } else if (phase == 3) {
                title(p, lit("РОДИТЕЛЬСКОЕ СОБРАНИЕ", ChatFormatting.RED), lit("Звонки чаще. Мама хочет внуков", ChatFormatting.WHITE));
            } else {
                title(p, lit("МАМА НА РАБОТЕ", ChatFormatting.GREEN), lit("Пока звонит не так часто", ChatFormatting.WHITE));
            }
            p.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.MASTER, 1.0f, 0.8f);
        }
        broadcast(server, lit("Фаза " + phase + ": " + phaseName(phase), ChatFormatting.LIGHT_PURPLE));
    }

    private Component statusLine(PlayerState s, int phase) {
        ChatFormatting color = s.mood >= 80 ? ChatFormatting.GREEN
                : s.mood >= 50 ? ChatFormatting.YELLOW
                : s.mood >= 25 ? ChatFormatting.GOLD
                : ChatFormatting.RED;
        return Component.literal("❤ Мама: " + s.status() + " (" + s.mood + ")").withStyle(color)
                .append(Component.literal("   •   Фаза " + phase + ": " + phaseName(phase)).withStyle(ChatFormatting.GRAY));
    }

    // ---------------------------------------------------------------- звонки

    private void startCall(ServerPlayer p, PlayerState s) {
        if (s.call != null) return;
        Calls.Call c = Calls.create(this, p, s, ++callIds, inDragonFight(p), rnd);
        if (c == null) {
            scheduleNextCall(p, s);
            return;
        }
        c.ringStart = now;
        s.call = c;
        s.frozenPos = null;
        title(p, lit("☎ МАМА ЗВОНИТ", ChatFormatting.LIGHT_PURPLE), lit("«" + c.question + "»", ChatFormatting.WHITE));
        sendCallMenu(p, s, c);
    }

    private void sendCallMenu(ServerPlayer p, PlayerState s, Calls.Call c) {
        p.sendSystemMessage(Component.literal("☎ ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal("Мама: ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
                .append(Component.literal("«" + c.question + "»").withStyle(ChatFormatting.WHITE)));
        MutableComponent line = Component.literal("   ");
        for (int i = 0; i < c.answers.size(); i++) {
            line.append(button(c.answers.get(i), "/mama answer " + c.id + " " + i, ChatFormatting.AQUA)).append("  ");
        }
        if (now >= s.declineReadyTick) {
            line.append(button("Сбросить", "/mama decline " + c.id, ChatFormatting.DARK_GRAY));
        }
        p.sendSystemMessage(line);
    }

    private void missedCall(MinecraftServer server, ServerPlayer p, PlayerState s) {
        Calls.Call c = s.call;
        if (c.attempt >= 3) {
            s.call = null;
            s.frozenPos = null;
            broadcast(server, lit(p.getScoreboardName() + " не взял трубку три раза. Мама выехала...", ChatFormatting.GRAY));
            Entity mama = summonMama(p, s, sec(5));
            mamaSays(p, "Ты почему трубку не берёшь?! Я тут с ума схожу!");
            if (mama instanceof LivingEntity le) slap(p, le, MamaConfig.SLAP_DAMAGE.get().floatValue());
            changeMood(p, s, -20);
            scheduleNextCall(p, s);
            return;
        }
        c.attempt++;
        c.ringStart = now;
        p.sendSystemMessage(lit("Пропущенный вызов: Мама (" + (c.attempt - 1) + ")", ChatFormatting.RED));
        title(p, lit("☎ МАМА ЗВОНИТ СНОВА", ChatFormatting.LIGHT_PURPLE), lit("Попытка " + c.attempt + " из 3", ChatFormatting.WHITE));
        sendCallMenu(p, s, c);
    }

    public int answer(ServerPlayer p, int callId, int idx) {
        PlayerState s = peek(p);
        if (!running || s == null || s.call == null || s.call.id != callId) {
            p.sendSystemMessage(lit("Этот звонок уже закончился.", ChatFormatting.GRAY));
            return 0;
        }
        Calls.Call c = s.call;
        s.call = null;
        s.frozenPos = null;

        int i = Math.max(0, Math.min(idx, c.answers.size() - 1));
        String answerText = c.answers.isEmpty() ? "..." : c.answers.get(i);
        p.sendSystemMessage(Component.literal("Ты: ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal("«" + answerText + "»").withStyle(ChatFormatting.WHITE)));

        Calls.Result r = Calls.resolve(this, p, s, c, i);
        mamaSays(p, r.reply);
        MinecraftServer server = p.getServer();
        if (r.lie && server != null) {
            broadcast(server, lit(p.getScoreboardName() + " соврал маме, и она это поняла.", ChatFormatting.GRAY));
        }
        applyPunish(p, s, r.punish);
        changeMood(p, s, r.delta);
        scheduleNextCall(p, s);

        if (phase() >= 3 && s.rageUntil < now && rnd.nextInt(100) < MamaConfig.RANDOM_VISIT_CHANCE.get()) {
            randomVisit(p, s);
        }
        return 1;
    }

    public int decline(ServerPlayer p, int callId) {
        PlayerState s = peek(p);
        if (!running || s == null || s.call == null || s.call.id != callId) {
            p.sendSystemMessage(lit("Этот звонок уже закончился.", ChatFormatting.GRAY));
            return 0;
        }
        if (now < s.declineReadyTick) {
            p.sendSystemMessage(lit("Сбрасывать можно только раз в " + MamaConfig.DECLINE_COOLDOWN.get() / 60 + " мин. Придётся отвечать!", ChatFormatting.GOLD));
            return 0;
        }
        s.call = null;
        s.frozenPos = null;
        s.declineReadyTick = now + sec(MamaConfig.DECLINE_COOLDOWN.get());
        s.nextCallTick = now + sec(30);
        mamaSays(p, "Ты что, сбросил?! Перезвони мне!");
        return 1;
    }

    private void applyPunish(ServerPlayer p, PlayerState s, Calls.Punish punish) {
        switch (punish) {
            case SLAP -> {
                Entity mama = summonMama(p, s, sec(5));
                if (mama instanceof LivingEntity le) slap(p, le, MamaConfig.SLAP_DAMAGE.get().floatValue());
            }
            case CUTLETS -> giveCutlets(p, s);
            case EAT_TIMER -> s.eatDeadline = now + sec(120);
            case SLOWNESS -> p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, sec(30), 0));
            default -> {
            }
        }
    }

    private void scheduleNextCall(ServerPlayer p, PlayerState s) {
        boolean dragon = inDragonFight(p);
        int base;
        if (dragon) {
            base = MamaConfig.CALL_INTERVAL_DRAGON.get();
        } else {
            base = switch (phase()) {
                case 1 -> MamaConfig.CALL_INTERVAL_PHASE1.get();
                case 2 -> MamaConfig.CALL_INTERVAL_PHASE2.get();
                default -> MamaConfig.CALL_INTERVAL_PHASE3.get();
            };
            if (s.mood >= 25 && s.mood < 50) base -= 30;
        }
        int jitter = dragon ? 0 : MamaConfig.CALL_JITTER.get();
        int seconds = base + (jitter > 0 ? rnd.nextInt(jitter * 2 + 1) - jitter : 0);
        s.nextCallTick = now + sec(Math.max(15, seconds));
    }

    // ---------------------------------------------------------------- настроение

    public void changeMood(ServerPlayer p, PlayerState s, int delta) {
        changeMoodInternal(p, s, delta, true);
    }

    private void changeMoodSilent(ServerPlayer p, PlayerState s, int delta) {
        changeMoodInternal(p, s, delta, false);
    }

    private void changeMoodInternal(ServerPlayer p, PlayerState s, int delta, boolean show) {
        if (!running || delta == 0) return;
        if (delta < 0 && s.mood >= 25 && s.mood < 50) {
            delta = (int) Math.round(delta * 1.5);
        }
        int old = s.mood;
        s.mood = Math.max(0, Math.min(100, old + delta));
        if (show && old != s.mood) {
            ChatFormatting color = delta > 0 ? ChatFormatting.GREEN : ChatFormatting.GOLD;
            p.sendSystemMessage(lit("(настроение мамы " + old + " → " + s.mood + ")", color));
        }
        if (old >= 25 && s.mood < 25 && s.rageUntil < now) {
            startRage(p, s);
        }
        if (old < 80 && s.mood >= 80) {
            mamaSays(p, "Вот это мой сыночек! Я тобой горжусь!");
            s.nextGiftTick = now + sec(10);
        }
    }

    private void startRage(ServerPlayer p, PlayerState s) {
        s.rageUntil = now + sec(120);
        s.nextRageSlap = now + sec(3);
        Entity mama = summonMama(p, s, sec(120));
        if (mama != null) mama.setGlowingTag(true);
        title(p, lit("МАМА В ЯРОСТИ", ChatFormatting.RED), lit("Она приехала лично. Бежать бесполезно", ChatFormatting.WHITE));
        MinecraftServer server = p.getServer();
        if (server != null) {
            broadcast(server, lit("Мама " + p.getScoreboardName() + " в ярости и выехала лично!", ChatFormatting.RED));
        }
    }

    // ---------------------------------------------------------------- мама лично

    private void tickMama(MinecraftServer server, ServerPlayer p, PlayerState s) {
        if (s.mamaEntity == null) return;
        Entity mama = findEntity(server, s.mamaEntity);
        boolean rage = now < s.rageUntil;

        if (!rage && now >= s.mamaDespawnTick) {
            if (mama != null) mama.discard();
            s.mamaEntity = null;
            s.mamaDespawnTick = -1;
            if (s.rageUntil > 0) {
                s.rageUntil = -1;
                if (s.mood < 40) s.mood = 40;
                mamaSays(p, "Ладно. Остыла. Но я всё помню!");
            }
            return;
        }

        if (rage) {
            if (now % 20 == 0) mama = moveMamaNear(p, s, mama);
            if (now >= s.nextRageSlap && mama instanceof LivingEntity le) {
                mamaSays(p, RAGE_LINES[rnd.nextInt(RAGE_LINES.length)]);
                slap(p, le, MamaConfig.RAGE_SLAP_DAMAGE.get().floatValue());
                s.nextRageSlap = now + sec(30);
            }
        }
    }

    private Entity summonMama(ServerPlayer p, PlayerState s, int lifeTicks) {
        MinecraftServer server = p.getServer();
        Entity mama = server != null ? findEntity(server, s.mamaEntity) : null;
        mama = moveMamaNear(p, s, mama);
        s.mamaDespawnTick = Math.max(s.mamaDespawnTick, now + lifeTicks);
        return mama;
    }

    private Entity moveMamaNear(ServerPlayer p, PlayerState s, Entity mama) {
        ServerLevel level = p.serverLevel();
        if (mama != null && mama.level() != level) {
            mama.discard();
            mama = null;
        }
        if (mama == null) {
            Witch w = EntityType.WITCH.create(level);
            if (w == null) return null;
            w.setNoAi(true);
            w.setInvulnerable(true);
            w.setPersistenceRequired();
            w.addTag(NPC_TAG);
            w.setCustomName(Component.literal("Мама " + p.getScoreboardName()).withStyle(ChatFormatting.LIGHT_PURPLE));
            w.setCustomNameVisible(true);
            w.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.LEATHER_BOOTS));
            Vec3 pos = spotNear(p, 1.8);
            w.moveTo(pos.x, pos.y, pos.z, 0.0f, 0.0f);
            level.addFreshEntity(w);
            mama = w;
            s.mamaEntity = w.getUUID();
            level.playSound(null, p.blockPosition(), SoundEvents.WITCH_AMBIENT, SoundSource.HOSTILE, 1.0f, 1.0f);
        } else if (mama.distanceToSqr(p) > 9) {
            Vec3 pos = spotNear(p, 1.8);
            mama.teleportTo(pos.x, pos.y, pos.z);
        }
        face(mama, p);
        return mama;
    }

    private void randomVisit(ServerPlayer p, PlayerState s) {
        Entity mama = summonMama(p, s, sec(6));
        mamaSays(p, VISIT_LINES[rnd.nextInt(VISIT_LINES.length)]);
        if (s.mood < 50 && mama instanceof LivingEntity le) {
            slap(p, le, MamaConfig.SLAP_DAMAGE.get().floatValue() / 2.0f);
        }
    }

    private void slap(ServerPlayer p, LivingEntity mama, float damage) {
        if (!p.isCreative() && damage > 0) {
            p.hurt(p.damageSources().mobAttack(mama), damage);
        }
        p.knockback(1.6, mama.getX() - p.getX(), mama.getZ() - p.getZ());
        p.hurtMarked = true;
        mama.swing(InteractionHand.MAIN_HAND);
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.2f, 0.8f);
        p.displayClientMessage(lit("ШЛЁП! Тапком!", ChatFormatting.GOLD), true);
    }

    private static Vec3 spotNear(ServerPlayer p, double distance) {
        Vec3 look = p.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z);
        if (flat.lengthSqr() < 1.0E-4) flat = new Vec3(1, 0, 0);
        return p.position().add(flat.normalize().scale(distance));
    }

    private static void face(Entity e, ServerPlayer p) {
        if (e == null) return;
        double dx = p.getX() - e.getX();
        double dz = p.getZ() - e.getZ();
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        e.setYRot(yaw);
        e.setYHeadRot(yaw);
        if (e instanceof LivingEntity le) le.yBodyRot = yaw;
    }

    private static Entity findEntity(MinecraftServer server, UUID id) {
        if (id == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity e = level.getEntity(id);
            if (e != null) return e;
        }
        return null;
    }

    private void enforceFreeze(ServerPlayer p, PlayerState s) {
        if (s.frozenPos == null || s.frozenDim != p.level().dimension()) {
            s.frozenPos = p.position();
            s.frozenDim = p.level().dimension();
        }
        if (p.position().distanceToSqr(s.frozenPos) > 0.04) {
            p.connection.teleport(s.frozenPos.x, s.frozenPos.y, s.frozenPos.z, p.getYRot(), p.getXRot());
        }
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
    }

    // ---------------------------------------------------------------- правила

    private void tickCurfew(MinecraftServer server, ServerPlayer p, PlayerState s) {
        boolean day = server.overworld().isDay();
        if (s.wasDay && !day) {
            mamaSays(p, "Уже поздно, домой! Чтобы через три минуты был дома!");
        }
        s.wasDay = day;

        boolean violating = !day && !isHome(p);
        if (!violating) {
            s.curfewTicks = 0;
            return;
        }
        s.curfewTicks += 20;
        if (s.curfewTicks % 200 == 0) changeMoodSilent(p, s, -2);
        if (s.curfewTicks >= sec(180)) {
            s.curfewTicks = 0;
            Entity mama = summonMama(p, s, sec(5));
            mamaSays(p, "Я что, по всему району тебя искать должна?! Домой!");
            if (mama instanceof LivingEntity le) slap(p, le, MamaConfig.SLAP_DAMAGE.get().floatValue());
            teleportHome(server, p, s);
            changeMood(p, s, -10);
        }
    }

    private boolean isColdHere(ServerPlayer p) {
        if (p.level().dimension() != Level.OVERWORLD) return false;
        ServerLevel level = p.serverLevel();
        BlockPos pos = p.blockPosition();
        return !level.isDay() || level.isRainingAt(pos.above()) || level.getBiome(pos).value().coldEnoughToSnow(pos);
    }

    private void cleanInventory(MinecraftServer server, ServerPlayer p, PlayerState s) {
        Inventory inv = p.getInventory();
        Set<Item> distinct = new HashSet<>();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inv.items.size(); i++) {
            ItemStack st = inv.items.get(i);
            if (st.isEmpty() || isTagged(st, "phone")) continue;
            distinct.add(st.getItem());
            if (i != inv.selected) slots.add(i);
        }
        if (distinct.size() <= MamaConfig.MESS_THRESHOLD.get()) return;

        Collections.shuffle(slots, rnd);
        for (int i = 0; i < slots.size() && i < 5; i++) {
            int slot = slots.get(i);
            ItemStack st = inv.items.get(slot).copy();
            inv.items.set(slot, ItemStack.EMPTY);
            toCloset(server, p, s, st);
        }
        mamaSays(p, "Я у тебя в комнате прибралась! Вещи лежат в кладовке у кровати.");
    }

    public void onDimensionChange(ServerPlayer p, ResourceKey<Level> to) {
        if (!running) return;
        PlayerState s = state(p);
        s.frozenPos = null;
        if ((to == Level.NETHER || to == Level.END) && !s.dimPermission) {
            mamaSays(p, to == Level.NETHER
                    ? "В АД?! Ты в своём уме?! Кто тебе разрешил?!"
                    : "Куда ты полез?! Это что ещё за край света?!");
            changeMood(p, s, -30);
            p.sendSystemMessage(Component.literal("   Разрешение мамы: ").withStyle(ChatFormatting.GRAY)
                    .append(button("Помыть посуду (сдать 16 земли)", "/mama chore", ChatFormatting.AQUA)));
        }
    }

    public int chore(ServerPlayer p) {
        if (!running) return 0;
        PlayerState s = state(p);
        if (s.dimPermission) {
            p.sendSystemMessage(lit("Мама уже разрешила тебе ходить в Незер и Энд.", ChatFormatting.GRAY));
            return 0;
        }
        Inventory inv = p.getInventory();
        int have = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.DIRT)) have += st.getCount();
        }
        if (have < 16) {
            mamaSays(p, "Помыть посуду — это принести мне 16 блоков земли. Иди собирай!");
            return 0;
        }
        int need = 16;
        for (int i = 0; i < inv.getContainerSize() && need > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.DIRT)) {
                int take = Math.min(need, st.getCount());
                st.shrink(take);
                need -= take;
            }
        }
        s.dimPermission = true;
        mamaSays(p, "Ну вот, другое дело. Иди уже, только недолго! И шапку надень.");
        changeMood(p, s, 5);
        return 1;
    }

    // ---------------------------------------------------------------- «сын маминой подруги»

    private void gossip(MinecraftServer server) {
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.isSpectator()) players.add(p);
        }
        if (players.size() < 2) return;

        ServerPlayer leader = null;
        ServerPlayer last = null;
        int best = Integer.MIN_VALUE;
        int worst = Integer.MAX_VALUE;
        for (ServerPlayer p : players) {
            int score = progress(server, p);
            if (score > best) {
                best = score;
                leader = p;
            }
            if (score < worst) {
                worst = score;
                last = p;
            }
        }
        if (leader == null || last == null || best == worst) return;

        String brag = brag(leader);
        for (ServerPlayer p : players) {
            if (p != leader) mamaSays(p, "А вот " + leader.getScoreboardName() + " " + brag + ", а ты где?");
        }
        mamaSays(leader, "Мамы на работе тобой хвастаются. Молодец!");
        changeMood(leader, state(leader), 10);

        last.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, sec(120), 0));
        mamaSays(last, "Стыдно мне за тебя! Все дети как дети...");
    }

    private int progress(MinecraftServer server, ServerPlayer p) {
        int n = 0;
        for (Advancement a : server.getAdvancements().getAllAdvancements()) {
            if (a.getDisplay() == null) continue;
            if (p.getAdvancements().getOrStartProgress(a).isDone()) n++;
        }
        if (p.level().dimension() == Level.NETHER) n += 20;
        if (p.level().dimension() == Level.END) n += 50;
        return n;
    }

    private static String brag(ServerPlayer p) {
        if (p.level().dimension() == Level.END) return "уже в Энде";
        if (p.level().dimension() == Level.NETHER) return "уже в Незере";
        return "уже столько всего сделал";
    }

    // ---------------------------------------------------------------- внуки

    private void spawnKid(ServerPlayer p, PlayerState s) {
        Villager v = createKidEntity(p);
        if (v == null) return;
        s.kids.add(new PlayerState.Kid(v.getUUID(), now + sec(MamaConfig.KID_FEED_INTERVAL.get())));
        mamaSays(p, "Когда внуки?! А, вот же он! Присмотри за ним, корми печеньем или морковкой.");
        title(p, lit("У ТЕБЯ ВНУК", ChatFormatting.LIGHT_PURPLE),
                lit("Корми его каждые " + Math.max(1, MamaConfig.KID_FEED_INTERVAL.get() / 60) + " мин: ПКМ печеньем или морковкой", ChatFormatting.WHITE));
    }

    private Villager createKidEntity(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        Villager v = EntityType.VILLAGER.create(level);
        if (v == null) return null;
        v.setAge(-24000);
        v.setNoAi(true);
        v.setInvulnerable(true);
        v.setPersistenceRequired();
        v.addTag(NPC_TAG);
        v.addTag(KID_TAG);
        v.setCustomName(Component.literal("Внук " + p.getScoreboardName()).withStyle(ChatFormatting.YELLOW));
        v.setCustomNameVisible(true);
        Vec3 pos = spotNear(p, -1.5);
        v.moveTo(pos.x, pos.y, pos.z, p.getYRot(), 0.0f);
        level.addFreshEntity(v);
        return v;
    }

    private void tickKidsFollow(ServerPlayer p, PlayerState s) {
        MinecraftServer server = p.getServer();
        if (s.kids.isEmpty() || server == null) return;
        for (PlayerState.Kid kid : s.kids) {
            Entity e = findEntity(server, kid.entityId);
            if (e == null || e.level() != p.level()) {
                if (e != null) e.discard();
                Villager v = createKidEntity(p);
                if (v != null) kid.entityId = v.getUUID();
                continue;
            }
            if (e.distanceToSqr(p) > 9) {
                Vec3 pos = spotNear(p, -1.5);
                e.teleportTo(pos.x, pos.y, pos.z);
            }
            if (e instanceof Villager v && v.getAge() > -20000) v.setAge(-24000);
        }
    }

    /** @return true, если какой-то внук сейчас плачет */
    private boolean tickKidsNeeds(ServerPlayer p, PlayerState s) {
        MinecraftServer server = p.getServer();
        boolean crying = false;
        for (PlayerState.Kid kid : s.kids) {
            if (now < kid.fedUntil) continue;
            crying = true;
            if (!kid.warned) {
                kid.warned = true;
                mamaSays(p, "Внук плачет! Ты его вообще кормишь?!");
            }
            if (now >= kid.nextCryTick) {
                kid.nextCryTick = now + sec(3);
                Entity e = server != null ? findEntity(server, kid.entityId) : null;
                BlockPos at = e != null ? e.blockPosition() : p.blockPosition();
                p.serverLevel().playSound(null, at, SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1.5f, 1.6f);
                for (Monster m : p.serverLevel().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(32))) {
                    if (!m.getTags().contains(NPC_TAG)) m.setTarget(p);
                }
                p.displayClientMessage(lit("Внук плачет! Покорми его: ПКМ печеньем или морковкой", ChatFormatting.GOLD), true);
            }
        }
        return crying;
    }

    public boolean onEntityInteract(ServerPlayer p, Entity target, ItemStack held) {
        if (!target.getTags().contains(NPC_TAG)) return false;
        if (!running || !target.getTags().contains(KID_TAG)) return true;
        for (PlayerState s : states.values()) {
            for (PlayerState.Kid kid : s.kids) {
                if (!kid.entityId.equals(target.getUUID())) continue;
                if (held.is(Items.COOKIE) || held.is(Items.CARROT)) {
                    if (!p.isCreative()) held.shrink(1);
                    kid.fedUntil = now + sec(MamaConfig.KID_FEED_INTERVAL.get());
                    kid.warned = false;
                    p.serverLevel().playSound(null, target.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1.0f, 1.6f);
                    p.displayClientMessage(lit("Внук накормлен!", ChatFormatting.GREEN), true);
                } else {
                    p.displayClientMessage(lit("Внук хочет печенье или морковку", ChatFormatting.YELLOW), true);
                }
                return true;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- телефон

    public boolean onRightClickItem(ServerPlayer p, ItemStack st) {
        if (!isTagged(st, "phone")) return false;
        openPhone(p);
        return true;
    }

    private void openPhone(ServerPlayer p) {
        if (!running) {
            p.sendSystemMessage(lit("Игра ещё не началась.", ChatFormatting.GRAY));
            return;
        }
        PlayerState s = state(p);
        if (now < s.phoneReadyTick) {
            p.sendSystemMessage(lit("Телефон разряжен ещё " + (s.phoneReadyTick - now) / 20 + " сек.", ChatFormatting.GRAY));
            return;
        }
        MinecraftServer server = p.getServer();
        if (server == null) return;
        List<ServerPlayer> others = new ArrayList<>();
        for (ServerPlayer o : server.getPlayerList().getPlayers()) {
            if (o != p && !o.isSpectator()) others.add(o);
        }
        if (others.isEmpty()) {
            p.sendSystemMessage(lit("Звонить некому — ты играешь один.", ChatFormatting.GRAY));
            return;
        }
        p.sendSystemMessage(lit("☎ Кому позвонить? Выбери, что сказать его маме:", ChatFormatting.AQUA));
        for (ServerPlayer o : others) {
            String n = o.getScoreboardName();
            MutableComponent line = Component.literal(" " + n + ": ").withStyle(ChatFormatting.WHITE);
            line.append(button("Двойка", "/mama phone grade " + n, ChatFormatting.RED)).append(" ")
                    .append(button("Без шапки", "/mama phone hat " + n, ChatFormatting.GOLD)).append(" ")
                    .append(button("Нагрубил", "/mama phone rude " + n, ChatFormatting.RED)).append(" ")
                    .append(button("Прикрыть", "/mama phone cover " + n, ChatFormatting.GREEN));
            if (!s.kids.isEmpty()) {
                line.append(" ").append(button("Подкинуть внука", "/mama phone kid " + n, ChatFormatting.YELLOW));
            }
            p.sendSystemMessage(line);
        }
    }

    public int phoneAction(ServerPlayer p, String action, ServerPlayer target) {
        if (!running) return 0;
        if (target == p) {
            p.sendSystemMessage(lit("На себя жаловаться нельзя.", ChatFormatting.GRAY));
            return 0;
        }
        PlayerState s = state(p);
        PlayerState t = state(target);
        if (now < s.phoneReadyTick) {
            p.sendSystemMessage(lit("Телефон разряжен ещё " + (s.phoneReadyTick - now) / 20 + " сек.", ChatFormatting.GRAY));
            return 0;
        }
        MinecraftServer server = p.getServer();
        if (server == null) return 0;
        String me = p.getScoreboardName();
        String them = target.getScoreboardName();

        switch (action) {
            case "grade" -> {
                mamaSays(target, "Мне тут " + me + " сказал, что ты двойку получил! А ну покажи дневник!");
                changeMood(target, t, -15);
                t.frozenUntil = now + sec(10);
                broadcast(server, lit(me + " пожаловался маме " + them + ": «Он получил двойку»", ChatFormatting.GRAY));
            }
            case "hat" -> {
                mamaSays(target, "Мне сказали, что ты без шапки гуляешь! Шапку забираю в кладовку!");
                changeMood(target, t, -10);
                ItemStack head = target.getItemBySlot(EquipmentSlot.HEAD);
                if (!head.isEmpty()) {
                    ItemStack copy = head.copy();
                    target.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                    toCloset(server, target, t, copy);
                }
                broadcast(server, lit(me + " пожаловался маме " + them + ": «Он гулял без шапки»", ChatFormatting.GRAY));
            }
            case "rude" -> {
                mamaSays(target, "Ты почему грубишь?! Домашний арест!");
                changeMood(target, t, -20);
                t.arrestUntil = now + sec(30);
                if (target.level().dimension() == Level.OVERWORLD) {
                    teleportHome(server, target, t);
                }
                broadcast(server, lit(me + " пожаловался маме " + them + ": «Он мне нагрубил»", ChatFormatting.GRAY));
            }
            case "cover" -> {
                boolean violating = (!hasHelmet(target) && isColdHere(target)) || t.curfewTicks > 0;
                if (violating) {
                    mamaSays(target, "Мне " + me + " говорит, что вы вместе уроки делаете? А соседка другое видела! Оба наказаны!");
                    changeMood(target, t, -15);
                    changeMood(p, s, -15);
                } else {
                    mamaSays(target, "Мне " + me + " сказал, что вы вместе уроки делаете. Молодцы!");
                    changeMood(target, t, 10);
                }
                broadcast(server, lit(me + " прикрыл " + them + " перед мамой", ChatFormatting.GRAY));
            }
            case "kid" -> {
                if (s.kids.isEmpty()) {
                    p.sendSystemMessage(lit("У тебя нет внука, чтобы его подкинуть.", ChatFormatting.GRAY));
                    return 0;
                }
                PlayerState.Kid kid = s.kids.remove(0);
                t.kids.add(kid);
                Entity e = findEntity(server, kid.entityId);
                if (e != null) {
                    e.setCustomName(Component.literal("Внук " + them).withStyle(ChatFormatting.YELLOW));
                }
                mamaSays(target, "Тебе тут внука подкинули. Присмотри за ним!");
                broadcast(server, lit(me + " подкинул внука игроку " + them, ChatFormatting.GRAY));
            }
            default -> {
                p.sendSystemMessage(lit("Такой жалобы нет.", ChatFormatting.GRAY));
                return 0;
            }
        }
        s.phoneReadyTick = now + sec(MamaConfig.PHONE_COOLDOWN.get());
        return 1;
    }

    // ---------------------------------------------------------------- события

    public void onFinishUse(ServerPlayer p, ItemStack st) {
        if (!running) return;
        PlayerState s = state(p);
        if (st.isEdible()) s.eatDeadline = -1;
        if (isTagged(st, "cutlet")) {
            changeMood(p, s, 5);
        } else if (isTagged(st, "soup")) {
            s.soupDeadline = -1;
            mamaSays(p, "Вкусно? То-то же.");
            changeMood(p, s, 5);
        } else if (isTagged(st, "thermos")) {
            p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, sec(30), 0));
        }
    }

    /** @return true, если выбрасывание нужно отменить */
    public boolean onToss(ServerPlayer p, ItemStack st) {
        if (isTagged(st, "phone")) {
            p.displayClientMessage(lit("Телефон не выбрасывай — мама звонить будет!", ChatFormatting.GOLD), true);
            return true;
        }
        if (!running) return false;
        PlayerState s = peek(p);
        if (s != null && isTagged(st, "cutlet") && now < s.cutletLockUntil) {
            mamaSays(p, "Я тебе выброшу! Ешь давай!");
            return true;
        }
        return false;
    }

    public void onAdvancement(ServerPlayer p) {
        if (!running) return;
        state(p).lastAdvancementTick = now;
    }

    public void onLogin(ServerPlayer p) {
        if (running) state(p);
    }

    public void onDragonDeath(EnderDragon dragon, DamageSource source) {
        if (!running) return;
        MinecraftServer server = dragon.getServer();
        if (server == null) return;

        ServerPlayer winner = null;
        if (source.getEntity() instanceof ServerPlayer sp) {
            winner = sp;
        } else {
            Player near = dragon.level().getNearestPlayer(dragon, 300);
            if (near instanceof ServerPlayer sp) winner = sp;
        }

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerState s = state(p);
            s.call = null;
            s.frozenPos = null;
            title(p, lit("ДРАКОН ПОВЕРЖЕН", ChatFormatting.GOLD),
                    lit(winner != null ? "Победитель: " + winner.getScoreboardName() : "Мама довольна... наверное", ChatFormatting.WHITE));
        }

        if (winner != null) {
            PlayerState ws = state(winner);
            if (ws.mood >= 80) {
                mamaSays(winner, "Молодец, сынок. Я всегда в тебя верила!");
            } else if (ws.mood >= 25) {
                mamaSays(winner, "Дракона убил, а шапку надел?");
            } else {
                mamaSays(winner, "Какой ещё дракон?! Быстро домой!");
                teleportHome(server, winner, ws);
            }
            winner.serverLevel().playSound(null, winner.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.MASTER, 1.0f, 1.0f);
        }

        PlayerState best = null;
        PlayerState worst = null;
        for (PlayerState s : states.values()) {
            if (best == null || s.averageMood() > best.averageMood()) best = s;
            if (worst == null || s.averageMood() < worst.averageMood()) worst = s;
        }
        broadcast(server, lit("=== ИТОГИ ===", ChatFormatting.LIGHT_PURPLE));
        if (winner != null) {
            broadcast(server, lit("Убил дракона: " + winner.getScoreboardName(), ChatFormatting.GOLD));
        }
        if (best != null) {
            broadcast(server, lit("Любимый сын: " + best.name + " (в среднем " + Math.round(best.averageMood()) + ")", ChatFormatting.GREEN));
        }
        if (worst != null && worst != best) {
            broadcast(server, lit("Позор семьи: " + worst.name + " (в среднем " + Math.round(worst.averageMood()) + ")", ChatFormatting.RED));
        }

        running = false;
        cleanupNpcs(server);
    }

    // ---------------------------------------------------------------- проверки для детектора вранья

    public BlockPos homePos(MinecraftServer server, ServerPlayer p) {
        BlockPos respawn = p.getRespawnPosition();
        if (respawn != null && p.getRespawnDimension() == Level.OVERWORLD) return respawn;
        return server.overworld().getSharedSpawnPos();
    }

    public boolean isHome(ServerPlayer p) {
        MinecraftServer server = p.getServer();
        if (server == null || p.level().dimension() != Level.OVERWORLD) return false;
        int r = MamaConfig.HOME_RADIUS.get();
        return p.blockPosition().distSqr(homePos(server, p)) <= (double) r * r;
    }

    public boolean isNearOtherPlayer(ServerPlayer p, double distance) {
        MinecraftServer server = p.getServer();
        if (server == null) return false;
        for (ServerPlayer o : server.getPlayerList().getPlayers()) {
            if (o != p && !o.isSpectator() && o.level() == p.level() && o.distanceToSqr(p) <= distance * distance) return true;
        }
        return false;
    }

    public boolean isNearPlayerNamed(ServerPlayer p, String name, double distance) {
        MinecraftServer server = p.getServer();
        if (server == null) return false;
        ServerPlayer o = server.getPlayerList().getPlayerByName(name);
        return o != null && o != p && o.level() == p.level() && o.distanceToSqr(p) <= distance * distance;
    }

    public Integer moodOf(String name) {
        for (PlayerState s : states.values()) {
            if (s.name.equals(name)) return s.mood;
        }
        return null;
    }

    public List<String> otherPlayerNames(ServerPlayer p, int max, Random random) {
        List<String> names = new ArrayList<>();
        MinecraftServer server = p.getServer();
        if (server == null) return names;
        for (ServerPlayer o : server.getPlayerList().getPlayers()) {
            if (o != p && !o.isSpectator()) names.add(o.getScoreboardName());
        }
        Collections.shuffle(names, random);
        return names.size() > max ? new ArrayList<>(names.subList(0, max)) : names;
    }

    public boolean hasHelmet(ServerPlayer p) {
        return !p.getItemBySlot(EquipmentSlot.HEAD).isEmpty();
    }

    private boolean hasMamaHat(ServerPlayer p) {
        return isTagged(p.getItemBySlot(EquipmentSlot.HEAD), "hat");
    }

    public boolean inCombat(ServerPlayer p) {
        return p.getLastHurtByMob() != null && p.tickCount - p.getLastHurtByMobTimestamp() < 200
                || p.getLastHurtMob() != null && p.tickCount - p.getLastHurtMobTimestamp() < 200;
    }

    public boolean recentAdvancement(PlayerState s) {
        return now - s.lastAdvancementTick < sec(300);
    }

    public boolean inDragonFight(ServerPlayer p) {
        return p.level().dimension() == Level.END && !p.serverLevel().getDragons().isEmpty();
    }

    // ---------------------------------------------------------------- предметы

    private static boolean isTagged(ItemStack st, String kind) {
        return !st.isEmpty() && st.getTag() != null && kind.equals(st.getTag().getString(TAG));
    }

    private static ItemStack tagged(Item item, String kind, String name, ChatFormatting color) {
        ItemStack st = new ItemStack(item);
        st.getOrCreateTag().putString(TAG, kind);
        st.setHoverName(Component.literal(name).withStyle(style -> style.withColor(color).withItalic(false)));
        return st;
    }

    private static void give(ServerPlayer p, ItemStack st) {
        if (!p.getInventory().add(st)) p.drop(st, false);
    }

    private static boolean hasTagged(ServerPlayer p, String kind) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isTagged(inv.getItem(i), kind)) return true;
        }
        return false;
    }

    private static void removeTagged(ServerPlayer p, String kind) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (isTagged(inv.getItem(i), kind)) inv.setItem(i, ItemStack.EMPTY);
        }
    }

    private static void givePhone(ServerPlayer p) {
        give(p, tagged(Items.CLOCK, "phone", "Телефон (ПКМ — позвонить маме друга)", ChatFormatting.AQUA));
    }

    private void giveCutlets(ServerPlayer p, PlayerState s) {
        for (int i = 0; i < 5; i++) {
            ItemStack st = tagged(Items.COOKED_BEEF, "cutlet", "Мамина котлета", ChatFormatting.GOLD);
            st.getOrCreateTag().putInt("n", rnd.nextInt(1_000_000));
            give(p, st);
        }
        s.cutletLockUntil = now + sec(60);
        p.displayClientMessage(lit("Пакет с котлетами! Выбросить нельзя ещё минуту", ChatFormatting.GOLD), true);
    }

    private void giveSoup(ServerPlayer p, PlayerState s) {
        give(p, tagged(Items.MUSHROOM_STEW, "soup", "Мамин супчик", ChatFormatting.GOLD));
        s.soupDeadline = now + sec(60);
        mamaSays(p, "Я тебе супчик передала. Чтобы через минуту съел!");
    }

    private void giveGift(ServerPlayer p) {
        switch (rnd.nextInt(3)) {
            case 0 -> {
                give(p, tagged(Items.HONEY_BOTTLE, "thermos", "Мамин термос с чаем", ChatFormatting.LIGHT_PURPLE));
                mamaSays(p, "Держи термос, чаёк горячий. Выпьешь — сил прибавится.");
            }
            case 1 -> {
                ItemStack money = tagged(Items.EMERALD, "money", "Карманные деньги", ChatFormatting.GREEN);
                money.setCount(2);
                give(p, money);
                mamaSays(p, "Вот тебе на карманные расходы. Только на ерунду не трать!");
            }
            default -> {
                give(p, tagged(Items.PUMPKIN_PIE, "pie", "Мамин пирожок", ChatFormatting.GOLD));
                mamaSays(p, "Пирожок испекла, кушай, сынок.");
            }
        }
        p.playNotifySound(SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.8f, 1.4f);
    }

    // ---------------------------------------------------------------- кладовка и дом

    private BlockPos closet(MinecraftServer server, ServerPlayer p, PlayerState s) {
        ServerLevel level = server.overworld();
        if (s.closetPos != null && level.getBlockState(s.closetPos).is(Blocks.CHEST)) return s.closetPos;
        BlockPos home = homePos(server, p);
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy = 0; dy <= 1; dy++) {
                        BlockPos c = home.offset(dx, dy, dz);
                        BlockPos below = c.below();
                        if (level.getBlockState(c).isAir() && level.getBlockState(below).isSolidRender(level, below)) {
                            level.setBlock(c, Blocks.CHEST.defaultBlockState(), 3);
                            s.closetPos = c;
                            return c;
                        }
                    }
                }
            }
        }
        BlockPos c = home.above(2);
        level.setBlock(c, Blocks.CHEST.defaultBlockState(), 3);
        s.closetPos = c;
        return c;
    }

    private void toCloset(MinecraftServer server, ServerPlayer p, PlayerState s, ItemStack stack) {
        if (stack.isEmpty()) return;
        BlockPos pos = closet(server, p, s);
        ServerLevel level = server.overworld();
        if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
            for (int i = 0; i < chest.getContainerSize() && !stack.isEmpty(); i++) {
                if (chest.getItem(i).isEmpty()) {
                    chest.setItem(i, stack.copy());
                    stack.setCount(0);
                }
            }
            chest.setChanged();
        }
        if (!stack.isEmpty()) Block.popResource(level, pos.above(), stack.copy());
    }

    private void teleportHome(MinecraftServer server, ServerPlayer p, PlayerState s) {
        BlockPos home = homePos(server, p);
        p.teleportTo(server.overworld(), home.getX() + 0.5, home.getY() + 1, home.getZ() + 0.5, p.getYRot(), p.getXRot());
        s.frozenPos = null;
    }

    // ---------------------------------------------------------------- табло

    private void setupScoreboard(MinecraftServer server) {
        ServerScoreboard sb = server.getScoreboard();
        Objective old = sb.getObjective(OBJECTIVE);
        if (old != null) sb.removeObjective(old);
        Objective o = sb.addObjective(OBJECTIVE, ObjectiveCriteria.DUMMY,
                Component.literal("Настроение мамы").withStyle(ChatFormatting.LIGHT_PURPLE), ObjectiveCriteria.RenderType.INTEGER);
        sb.setDisplayObjective(Scoreboard.DISPLAY_SLOT_SIDEBAR, o);
        sb.setDisplayObjective(Scoreboard.DISPLAY_SLOT_BELOW_NAME, o);
    }

    private void updateScoreboard(MinecraftServer server) {
        ServerScoreboard sb = server.getScoreboard();
        Objective o = sb.getObjective(OBJECTIVE);
        if (o == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerState s = peek(p);
            if (s != null) sb.getOrCreatePlayerScore(p.getScoreboardName(), o).setScore(s.mood);
        }
    }

    private void removeScoreboard(MinecraftServer server) {
        ServerScoreboard sb = server.getScoreboard();
        Objective o = sb.getObjective(OBJECTIVE);
        if (o != null) sb.removeObjective(o);
    }

    // ---------------------------------------------------------------- текст

    private static MutableComponent lit(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(color);
    }

    private static MutableComponent button(String text, String command, ChatFormatting color) {
        return Component.literal("[" + text + "]").withStyle(style -> style
                .withColor(color)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Нажми, чтобы выбрать"))));
    }

    private static void mamaSays(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal("Мама: ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
                .append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
        title(p, Component.empty(), Component.literal(text).withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private static void title(ServerPlayer p, Component title, Component subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 50, 10));
        if (subtitle != null) p.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        p.connection.send(new ClientboundSetTitleTextPacket(title));
    }

    private static void broadcast(MinecraftServer server, Component message) {
        server.getPlayerList().broadcastSystemMessage(message, false);
    }
}
