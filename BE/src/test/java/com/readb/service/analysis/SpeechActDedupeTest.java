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
    void 접속사나_어미가_조금_바뀐_실제_발화는_남기고_예시_문장은_버린다() {
        // 10회차 로그에서 완전 일치 비교로 잘못 버려졌던 실제 발화와 유출된 예시 문장
        String transcript = """
                [member]: 일단은 그때 주간 회의 때 바로 공유 드렸던 것처럼, 큰 회사들이 외부적으로도 그렇고 내부에서 쓰는 자기들만의 툴도 AI 개발을 많이 하고 있는 게 되게 인상적이었어요, 저는.
                [member]: 일단은 신청해놓은 거는 있어요. 다음 주 토요일에 가보려고요.
                [member]: 사실 [PROJECT_A] 말고도 지금 유저가 자연스럽게 인풋을 넣을 수 있는 게 굉장히 제한적이에요.
                [member]: 뭔가 섣불리 새로운 기능을 넣는 것보다는 있는 거를 잘 다듬는 게 더 좋을 수도 있겠다는 의견이에요.
                """.replaceAll("[^\\p{L}\\p{N}]+", "");

        assertThat(List.of(
                "일단은 그 주간 회의 때 바로 공유 드렸던 것처럼, 큰 회사들이 외부적으로도 그렇고 내부에서 쓰는 자기들만의 툴도 AI 개발을 많이 하고 있는 게 되게 인상적이었어요, 저는.",
                "그럼 일단은 신청해놓은 거는 있어요. 다음 주 토요일에 가보려고요.",
                "근데 [PROJECT_A] 말고도 지금 유저가 자연스럽게 인풋을 넣을 수 있는 게 굉장히 제한적이에요.",
                "뭔가 섣불리 새로운 기능을 넣는 것보다는 있는 거를 잘 다듬는 게 더 좋을 수도 있다는 의견이에요."))
                .allMatch(q -> AnalysisService.isQuotedIn(q, transcript));
        assertThat(List.of(
                "음 그것도 되긴 하는데, 비용이 계속 나가서 지금 단계에서는 직접 짜는 게 낫지 않을까 싶어요.",
                "다 넣어두면 오히려 메모리만 차고 효율적이진 않아 보여요.",
                "제가 먼저 만들어볼게요",
                "솔직히 정산 로직은 아직 잘 몰라서 막막해요."))
                .noneMatch(q -> AnalysisService.isQuotedIn(q, transcript));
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
