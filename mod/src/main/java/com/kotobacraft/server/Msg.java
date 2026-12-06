package com.kotobacraft.server;

import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.srs.ResultOutcome;
import com.kotobacraft.core.srs.Tier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Player-facing result strings (Japanese headline + Korean explanation). */
final class Msg {
    private Msg() {}

    static String passed(Tier tier, ResultOutcome o, ChallengeKind kind) {
        return passed(tier, o, kind, false);
    }

    static String passed(Tier tier, ResultOutcome o, ChallengeKind kind, boolean phrase) {
        StringBuilder sb = new StringBuilder(tier == Tier.PERFECT ? "完璧！ Perfect" : "合格！ Good");
        if (phrase) sb.append(" · 문장 보너스 (XP×2, 숙련 +2)");
        sb.append(" +").append(o.kotobaXpGained()).append(" 言霊XP");
        if (o.combo() > 1) sb.append(" · ").append(o.combo()).append("コンボ");
        if (o.feverTriggered() > 0) sb.append(" · 言霊フィーバー Lv.").append(o.feverTriggered()).append("! (언령의 방패 획득)");
        switch (kind) {
            case SHOUT -> sb.append(" · 언령 충격파!");
            case LUCKY -> sb.append(" · 보물 획득!");
            case HAGGLE -> sb.append(" · 마을의 영웅 (할인)!");
            case SEALED -> sb.append(" · 봉인 해제!");
            default -> { }
        }
        return sb.toString();
    }

    static String phraseMiss(Tier tier) {
        return (tier == Tier.TIMEOUT ? "시간 초과" : "아쉬워요") + " — 문장 도전이라 아이템은 지켰어요 (숙련 -1)";
    }

    static String lost(Tier tier, String itemName, int removed, int sealed) {
        String head = tier == Tier.TIMEOUT ? "時間切れ… " : "言葉の忘却… ";
        if (sealed > 0 && removed == 0) return head + itemName + " 봉인됨 — 손에 들고 말해서 해제하세요";
        if (removed > 0) return head + itemName + " ×" + removed + " 소멸" + (sealed > 0 ? " (인챈트 장비는 봉인)" : "");
        return head + "아이템이 이미 사라졌어요";
    }

    static String failedEvent(Tier tier, ChallengeKind kind) {
        String head = tier == Tier.TIMEOUT ? "時間切れ… " : "残念… ";
        return switch (kind) {
            case SHOUT -> head + "몬스터가 흥분했다!";
            case LUCKY -> head + "보물의 봉인이 닫혔어요";
            case HAGGLE -> head + "흥정 실패";
            case SEALED -> head + "봉인이 유지됩니다";
            default -> head;
        };
    }

    /** "정답: 林檎 (りんご) — 사과" line shown after a failed/timed-out challenge; null if nothing to show. */
    static Component answer(com.kotobacraft.core.lexicon.LexiconEntry e, boolean phrase, String shown) {
        String text = ChatFormatting.stripFormatting(shown);
        if (text.isBlank()) text = answerText(e, phrase);
        else if (text.codePointCount(0, text.length()) > 160) text = text.substring(0, text.offsetByCodePoints(0, 160));
        if (text == null) return null;
        return Component.literal("정답: ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal(text).withStyle(ChatFormatting.WHITE));
    }

    /** Pure-string body of {@link #answer} (without the "정답: " prefix); null if nothing to show. */
    static String answerText(com.kotobacraft.core.lexicon.LexiconEntry e, boolean phrase) {
        if (e == null) return null;
        StringBuilder sb = new StringBuilder();
        String ko = e.ko;
        if (e.hasJa()) {
            var js = e.ja.sentence;
            if (phrase && (js == null || js.kana == null || js.kana.isBlank())) {
                js = e.ja.phraseChoices().stream().findFirst().orElse(null);
            }
            if (phrase && js != null && js.kana != null && !js.kana.isBlank()) {
                String head = js.kanji != null && !js.kanji.isBlank() ? js.kanji : js.kana;
                sb.append(head);
                if (!head.equals(js.kana)) sb.append(" (").append(js.kana).append(")");
                if (js.ko != null && !js.ko.isBlank()) ko = js.ko;
            } else {
                String head = e.jaHeadline();
                sb.append(head);
                if (head != null && !head.equals(e.ja.kana)) sb.append(" (").append(e.ja.kana).append(")");
            }
        } else if (e.hasEn()) {
            if (phrase && e.en.sentence != null && e.en.sentence.text != null && !e.en.sentence.text.isBlank()) {
                sb.append(e.en.sentence.text);
                if (e.en.sentence.ko != null && !e.en.sentence.ko.isBlank()) ko = e.en.sentence.ko;
            } else {
                sb.append(e.en.word);
            }
        } else {
            return null;
        }
        if (ko != null && !ko.isBlank()) sb.append(" — ").append(ko);
        return sb.toString();
    }

    static String shield() {
        return "言葉の盾！ 방패가 실수를 막았어요 (아이템·콤보 유지)";
    }

    static Component mastered(com.kotobacraft.core.lexicon.LexiconEntry entry) {
        String word = answerText(entry, false);
        return word == null ? null : Component.literal("★ 마스터! " + word).withStyle(ChatFormatting.GOLD);
    }

    static Component masteryMilestone(String name, long count) {
        return Component.literal("[言霊] " + name + "님이 단어 " + count + "개를 마스터했습니다!");
    }

    static String skipped() {
        return "건너뜀 — 음성 엔진 오프라인 (아이템 유지)";
    }

    static Component challengeLocked(ItemStack stack) {
        return Component.literal("言霊: ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(stack.getHoverName().getString() + " — 챌린지 중에는 버리거나 옮길 수 없어요").withStyle(ChatFormatting.GRAY));
    }

    static Component sealedBlocked(ItemStack stack) {
        return Component.literal("言霊の封印: ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(Component.literal(stack.getHoverName().getString() + " — 이름을 말해야 사용할 수 있어요").withStyle(ChatFormatting.GRAY));
    }
}
