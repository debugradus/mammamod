package com.gradus.mamamod;

import net.minecraftforge.common.ForgeConfigSpec;

/** Все цифры баланса. Файл появится в config/mamamod-common.toml после первого запуска. */
public final class MamaConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.IntValue START_MOOD;
    public static final ForgeConfigSpec.IntValue CALL_INTERVAL_PHASE1;
    public static final ForgeConfigSpec.IntValue CALL_INTERVAL_PHASE2;
    public static final ForgeConfigSpec.IntValue CALL_INTERVAL_PHASE3;
    public static final ForgeConfigSpec.IntValue CALL_INTERVAL_DRAGON;
    public static final ForgeConfigSpec.IntValue CALL_JITTER;
    public static final ForgeConfigSpec.IntValue ANSWER_TIMEOUT;
    public static final ForgeConfigSpec.IntValue DECLINE_COOLDOWN;
    public static final ForgeConfigSpec.IntValue PHASE2_START_MIN;
    public static final ForgeConfigSpec.IntValue PHASE3_START_MIN;
    public static final ForgeConfigSpec.IntValue HOME_RADIUS;
    public static final ForgeConfigSpec.IntValue MESS_THRESHOLD;
    public static final ForgeConfigSpec.IntValue PHONE_COOLDOWN;
    public static final ForgeConfigSpec.IntValue KID_INTERVAL;
    public static final ForgeConfigSpec.IntValue KID_FEED_INTERVAL;
    public static final ForgeConfigSpec.IntValue SOUP_INTERVAL;
    public static final ForgeConfigSpec.IntValue GOSSIP_INTERVAL;
    public static final ForgeConfigSpec.IntValue CLEAN_INTERVAL;
    public static final ForgeConfigSpec.DoubleValue SLAP_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue RAGE_SLAP_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue EXTRA_EXHAUSTION;
    public static final ForgeConfigSpec.IntValue RANDOM_VISIT_CHANCE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Настройки мода на маму. Время указано в секундах, если не сказано иное.").push("mama");

        START_MOOD = b.comment("Стартовое настроение мамы (0-100)").defineInRange("startMood", 70, 0, 100);
        CALL_INTERVAL_PHASE1 = b.comment("Интервал звонков в фазе 1").defineInRange("callIntervalPhase1", 240, 20, 3600);
        CALL_INTERVAL_PHASE2 = b.comment("Интервал звонков в фазе 2").defineInRange("callIntervalPhase2", 180, 20, 3600);
        CALL_INTERVAL_PHASE3 = b.comment("Интервал звонков в фазе 3").defineInRange("callIntervalPhase3", 120, 20, 3600);
        CALL_INTERVAL_DRAGON = b.comment("Интервал звонков во время боя с драконом").defineInRange("callIntervalDragon", 60, 10, 3600);
        CALL_JITTER = b.comment("Случайный разброс времени звонка, +- секунд").defineInRange("callJitter", 60, 0, 600);
        ANSWER_TIMEOUT = b.comment("Сколько секунд даётся на ответ").defineInRange("answerTimeout", 20, 5, 120);
        DECLINE_COOLDOWN = b.comment("Сбросить звонок можно раз в N секунд").defineInRange("declineCooldown", 600, 0, 3600);
        PHASE2_START_MIN = b.comment("Минута начала фазы 2 «Мама пришла домой»").defineInRange("phase2StartMinutes", 8, 1, 120);
        PHASE3_START_MIN = b.comment("Минута начала фазы 3 «Родительское собрание»").defineInRange("phase3StartMinutes", 16, 2, 240);
        HOME_RADIUS = b.comment("Радиус «дома» вокруг кровати, блоков").defineInRange("homeRadius", 30, 5, 500);
        MESS_THRESHOLD = b.comment("Сколько разных предметов в инвентаре считается бардаком").defineInRange("messThreshold", 30, 5, 36);
        PHONE_COOLDOWN = b.comment("Перезарядка телефона для жалоб").defineInRange("phoneCooldown", 300, 0, 3600);
        KID_INTERVAL = b.comment("Как часто появляется внук в фазе 3").defineInRange("kidInterval", 600, 30, 3600);
        KID_FEED_INTERVAL = b.comment("Как часто внука нужно кормить").defineInRange("kidFeedInterval", 120, 20, 3600);
        SOUP_INTERVAL = b.comment("Как часто мама присылает супчик").defineInRange("soupInterval", 600, 60, 3600);
        GOSSIP_INTERVAL = b.comment("Как часто мама сравнивает с «сыном маминой подруги»").defineInRange("gossipInterval", 240, 30, 3600);
        CLEAN_INTERVAL = b.comment("Как часто мама проверяет бардак").defineInRange("cleanInterval", 300, 30, 3600);
        SLAP_DAMAGE = b.comment("Урон от тапка (2 = одно сердце)").defineInRange("slapDamage", 6.0, 0.0, 40.0);
        RAGE_SLAP_DAMAGE = b.comment("Урон от тапка в режиме «В ярости»").defineInRange("rageSlapDamage", 4.0, 0.0, 40.0);
        EXTRA_EXHAUSTION = b.comment("Дополнительное истощение в секунду (голод тратится быстрее)").defineInRange("extraExhaustionPerSecond", 0.05, 0.0, 4.0);
        RANDOM_VISIT_CHANCE = b.comment("Шанс в % что мама придёт лично после звонка в фазе 3").defineInRange("randomVisitChance", 10, 0, 100);

        b.pop();
        SPEC = b.build();
    }

    private MamaConfig() {}
}
