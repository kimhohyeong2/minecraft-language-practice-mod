package com.kotobacraft.core.challenge;

/** Why a challenge was started. Determines HUD title and consequences. */
public enum ChallengeKind {
    /** Item picked up / crafted / added to inventory while Lv.0 or due. */
    PICKUP("言霊チャレンジ！", "새 단어!", true),
    /** Due word held in hand or used. */
    REFRESHER("復習タイム！", "복습 타임!", true),
    /** Sealed enchanted item: speak to unseal. */
    SEALED("言霊の封印", "봉인 해제", true),
    /** Hostile mob approaching: shout to blast it back. */
    SHOUT("あぶない！", "몬스터 습격!", false),
    /** Rare golden challenge from ore / chest / fishing. */
    LUCKY("言霊の宝", "황금 챌린지", false),
    /** Villager trade discount challenge. */
    HAGGLE("村人との取引", "주민 흥정", false),
    EVERYDAY("日常の一言", "생활 표현", false),
    /** Companion conversation practice: answer the companion's line (a miss never costs anything). */
    COMPANION("おしゃべり", "대화 연습", false);

    public final String titleJa;
    public final String titleKo;
    /** Item challenges risk the item and update its SRS record. */
    public final boolean itemBound;

    ChallengeKind(String titleJa, String titleKo, boolean itemBound) {
        this.titleJa = titleJa;
        this.titleKo = titleKo;
        this.itemBound = itemBound;
    }

    public static ChallengeKind fromName(String s) {
        try {
            return valueOf(s);
        } catch (Exception e) {
            return PICKUP;
        }
    }
}
