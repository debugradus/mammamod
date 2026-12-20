package com.gradus.mamamod;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Сценарий звонков: вопросы мамы, варианты ответа и детектор вранья.
 * Мод сверяет ответ с реальным состоянием игрока.
 */
public final class Calls {
    private Calls() {}

    public enum Q { WHERE, ATE, HAT, WITH, HOME, HOMEWORK, DRAGON }

    public enum Punish { NONE, SLAP, CUTLETS, EAT_TIMER, SLOWNESS }

    public static final class Call {
        public final int id;
        public final Q q;
        public final String question;
        public final List<String> answers;
        public final List<String> names;
        public long ringStart;
        public int attempt = 1;

        Call(int id, Q q, String question, List<String> answers, List<String> names) {
            this.id = id;
            this.q = q;
            this.question = question;
            this.answers = answers;
            this.names = names;
        }
    }

    public static final class Result {
        public final int delta;
        public final String reply;
        public final boolean lie;
        public final Punish punish;

        Result(int delta, String reply, boolean lie, Punish punish) {
            this.delta = delta;
            this.reply = reply;
            this.lie = lie;
            this.punish = punish;
        }
    }

    private static Result ok(int delta, String reply) {
        return new Result(delta, reply, false, Punish.NONE);
    }

    private static Result ok(int delta, String reply, Punish punish) {
        return new Result(delta, reply, false, punish);
    }

    private static Result lie(int delta, String reply) {
        return new Result(delta, reply, true, Punish.NONE);
    }

    private static Result lie(int delta, String reply, Punish punish) {
        return new Result(delta, reply, true, punish);
    }

    private static final Q[] NORMAL = {Q.WHERE, Q.ATE, Q.HAT, Q.WITH, Q.HOME, Q.HOMEWORK};

    public static Call create(GameManager gm, ServerPlayer p, PlayerState s, int id, boolean dragon, Random rnd) {
        Q q;
        if (dragon) {
            q = Q.DRAGON;
        } else {
            do {
                q = NORMAL[rnd.nextInt(NORMAL.length)];
            } while (q == s.lastQuestion);
        }

        List<String> names = new ArrayList<>();
        if (q == Q.WITH) {
            names = gm.otherPlayerNames(p, 3, rnd);
            if (names.isEmpty()) {
                q = Q.HOME;
            }
        }
        s.lastQuestion = q;

        return switch (q) {
            case WHERE -> new Call(id, q, "Ты где?", List.of("Дома", "У друга", "В шахте, мам"), names);
            case ATE -> new Call(id, q, "Ты поел?", List.of("Да", "Нет", "Потом поем"), names);
            case HAT -> new Call(id, q, "Шапку надел?", List.of("Да", "Мне не холодно", "Я уже взрослый"), names);
            case WITH -> new Call(id, q, "С кем гуляешь?", new ArrayList<>(names), names);
            case HOME -> new Call(id, q, "Когда домой?", List.of("Скоро", "Через час", "Мам, я занят"), names);
            case HOMEWORK -> new Call(id, q, "Ты уроки сделал?", List.of("Да", "Почти", "Какие уроки?"), names);
            case DRAGON -> new Call(id, q, "Ты где опять?! Что там у тебя рычит?!",
                    List.of("Мама, я на работе!", "Я дома", "Я перезвоню"), names);
        };
    }

    public static Result resolve(GameManager gm, ServerPlayer p, PlayerState s, Call c, int idx) {
        int i = Math.max(0, Math.min(idx, c.answers.size() - 1));
        switch (c.q) {
            case WHERE -> {
                if (i == 0) {
                    return gm.isHome(p)
                            ? ok(5, "Ну хорошо. Сиди дома и никуда не ходи.")
                            : lie(-20, "Дома? А мне соседка говорит, тебя дома нет! Врун!");
                }
                if (i == 1) {
                    return gm.isNearOtherPlayer(p, 30)
                            ? ok(5, "У какого ещё друга? Ладно, привет ему передавай.")
                            : lie(-15, "У друга? Да ты там совсем один! Не ври матери!");
                }
                boolean underground = p.level().dimension() == Level.OVERWORLD && p.getY() < 50;
                return underground
                        ? ok(-10, "В какой ещё шахте?! А ну вылезай оттуда немедленно!")
                        : lie(-20, "В шахте? Ты мне ещё и врёшь!");
            }
            case ATE -> {
                if (i == 0) {
                    return p.getFoodData().getFoodLevel() >= 10
                            ? ok(5, "Умничка. Я так и знала.")
                            : lie(-15, "Да? А я отсюда слышу, как у тебя в животе урчит! Чтобы через две минуты поел!", Punish.EAT_TIMER);
                }
                if (i == 1) {
                    return ok(-5, "Как это не ел?! Сейчас котлеток передам!", Punish.CUTLETS);
                }
                return ok(-10, "Потом?! Чтобы через две минуты поел, я проверю!", Punish.EAT_TIMER);
            }
            case HAT -> {
                if (i == 0) {
                    return gm.hasHelmet(p)
                            ? ok(5, "Вот и молодец, не простудишься.")
                            : lie(-15, "Какое «да»?! Я же вижу, что ты без шапки!");
                }
                if (i == 1) {
                    return gm.hasHelmet(p)
                            ? ok(-5, "Не холодно ему! Потом с соплями будешь лежать.")
                            : ok(-5, "Не холодно ему! Потом с соплями будешь лежать.", Punish.SLOWNESS);
                }
                return ok(-25, "Взрослый он! Я тебе сейчас покажу, какой ты взрослый!", Punish.SLAP);
            }
            case WITH -> {
                String friend = c.names.isEmpty() ? "" : c.names.get(i);
                Integer friendMood = gm.moodOf(friend);
                if (friendMood != null && friendMood < 25) {
                    return ok(-10, "С " + friend + "?! С этим не дружи, он на тебя плохо влияет!");
                }
                return gm.isNearPlayerNamed(p, friend, 50)
                        ? ok(5, "Ну ладно, " + friend + " хороший мальчик. Привет маме его передавай.")
                        : lie(-15, "Не ври мне! " + friend + " сейчас вообще не с тобой!");
            }
            case HOME -> {
                if (i == 0) {
                    return ok(0, "Смотри мне. Не задерживайся.");
                }
                if (i == 1) {
                    return ok(-5, "Через час?! Чтобы через полчаса был дома!");
                }
                return gm.inCombat(p)
                        ? ok(5, "Ой, ну ладно, занят так занят. Только осторожнее там!")
                        : lie(-15, "Занят он! Чем ты там занят, в игрушки свои играешь?!");
            }
            case HOMEWORK -> {
                if (i == 0) {
                    return gm.recentAdvancement(s)
                            ? ok(5, "Молодец! Потом покажешь.")
                            : lie(-15, "Сделал? А где тогда пятёрки? Врун!");
                }
                if (i == 1) {
                    return ok(-3, "«Почти» не считается!");
                }
                return ok(-15, "Какие уроки?! Я тебе сейчас покажу, какие уроки!");
            }
            case DRAGON -> {
                if (i == 0) {
                    return ok(5, "Ой, работаешь... Ну давай, сынок, только шапку надень.");
                }
                if (i == 1) {
                    return lie(-20, "Дома?! А почему у тебя там кто-то рычит?!");
                }
                return ok(-5, "Перезвонит он... Это я тебе сейчас перезвоню!");
            }
        }
        return ok(0, "Ладно, потом поговорим.");
    }
}
