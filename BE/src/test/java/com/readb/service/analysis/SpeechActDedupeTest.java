package com.readb.service.analysis;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SpeechActDedupeTest {

    @Test
    @SuppressWarnings("unchecked")
    void target이_없으면_유형별로_같은_turn은_한_번만_센다() {
        Map<String, Object> acts = new HashMap<>();
        acts.put("vulnerability", List.of(
                Map.of("text", "잘 몰라서 막막해요", "timestamp", 12),
                Map.of("text", "감도 안 와요", "timestamp", 12.0),
                Map.of("text", "몸이 무거워요", "timestamp", 40),
                Map.of("text", "타임스탬프 없음")));
        acts.put("initiative", List.of(Map.of("text", "스테이징에 먼저 띄워볼게요", "timestamp", 12)));
        Map<String, Object> step2 = new HashMap<>(Map.of("speechActs", acts));

        AnalysisService.dedupeSpeechActsByTarget(step2);

        List<Map<String, Object>> v = (List<Map<String, Object>>) acts.get("vulnerability");
        assertThat(v).extracting(m -> m.get("text"))
                .containsExactly("잘 몰라서 막막해요", "몸이 무거워요", "타임스탬프 없음");
        assertThat((List<?>) acts.get("initiative")).hasSize(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 같은_turn의_다른_사안은_각각_세고_다른_turn이라도_같은_사안은_한_번만_센다() {
        Map<String, Object> acts = new HashMap<>();
        acts.put("constructiveDissent", List.of(
                Map.of("text", "비용이 계속 나갈 것 같아요", "timestamp", 586, "target", "외부 라이브러리 도입"),
                Map.of("text", "이번 주 안에는 무리예요", "timestamp", 586, "target", "이번 주 일정"),
                Map.of("text", "그래도 비용이 걱정돼요", "timestamp", 640, "target", "외부라이브러리 도입")));
        Map<String, Object> step2 = new HashMap<>(Map.of("speechActs", acts));

        AnalysisService.dedupeSpeechActsByTarget(step2);

        List<Map<String, Object>> d = (List<Map<String, Object>>) acts.get("constructiveDissent");
        assertThat(d).extracting(m -> m.get("text"))
                .containsExactly("비용이 계속 나갈 것 같아요", "이번 주 안에는 무리예요");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 전사에_없는_인용은_버리고_개수를_돌려준다() {
        Map<String, Object> acts = new HashMap<>();
        acts.put("vulnerability", List.of(
                Map.of("text", "어떻게 해야 할지조차 몰랐어요.", "timestamp", 236),
                Map.of("text", "솔직히 쿠버네티스는 아직 잘 몰라서 막막해요.", "timestamp", 0)));
        Map<String, Object> step2 = new HashMap<>(Map.of("speechActs", acts));

        int dropped = AnalysisService.dropUnquotedSpeechActs(step2, "일단 제일 어려웠던 거는, 어떻게 해야  할지조차 몰랐어요. 그래서요.");

        assertThat(dropped).isEqualTo(1);
        assertThat((List<Map<String, Object>>) acts.get("vulnerability")).extracting(m -> m.get("text"))
                .containsExactly("어떻게 해야 할지조차 몰랐어요.");
    }

    @Test
    void 예시_경고_문구는_토글로_프롬프트에서_뺄_수_있다() {
        assertThat(AnalysisService.STEP2_SYSTEM).contains(AnalysisService.STEP2_EXAMPLE_WARNING);
        assertThat(AnalysisService.STEP2_SYSTEM.replace(AnalysisService.STEP2_EXAMPLE_WARNING, ""))
                .doesNotContain("예시 문장을 결과에 넣지 마세요").contains("[Few-shot 예시]\n\n예시 1");
    }

    @Test
    void 단계별_개수를_confidence별로_요약한다() {
        Map<String, Object> acts = new java.util.LinkedHashMap<>();
        acts.put("vulnerability", List.of(
                Map.of("text", "a", "confidence", "high"),
                Map.of("text", "b", "confidence", "medium"),
                Map.of("text", "c", "confidence", "medium")));
        acts.put("initiative", List.of());

        assertThat(AnalysisService.speechActStats(Map.of("speechActs", acts)))
                .isEqualTo("vulnerability=3(h1/m2) initiative=0(h0/m0)");
    }

    @Test
    void speechActs가_없으면_그대로_둔다() {
        Map<String, Object> step2 = new HashMap<>();
        AnalysisService.dedupeSpeechActsByTarget(step2);
        assertThat(step2).isEmpty();
    }
}
