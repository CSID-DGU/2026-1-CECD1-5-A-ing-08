package com.readb.service.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readb.adapter.llm.GeminiAdapter;
import com.readb.adapter.llm.LlmAdapter;
import com.readb.domain.analysis.Analysis;
import com.readb.domain.meeting.Meeting;
import com.readb.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BlockerKeywordWindowTest {
    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final AnalysisRepository analyses = mock(AnalysisRepository.class);
    private AnalysisService service;

    @BeforeEach
    void setUp() {
        service = new AnalysisService(
                analyses, meetings, mock(SurveyRepository.class), mock(RecordingRepository.class),
                mock(PromiseRepository.class), mock(UserRepository.class), mock(CareerEventRepository.class),
                mock(TeamRepository.class), mock(ActionPlanRepository.class),
                mock(TeamCoachingCacheRepository.class), mock(TeamBlockerCacheRepository.class),
                mock(GeneratedGuideService.class), mock(GeminiAdapter.class), mock(LlmAdapter.class),
                new ObjectMapper(), mock(PlatformTransactionManager.class));
    }

    @Test
    void recentTeamKeywordsExcludeCurrentMeetingAndDeduplicateExactText() {
        Meeting current = meeting(3, 7, 10);
        when(meetings.findByTeamIdAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(eq(7L), any()))
                .thenReturn(List.of(current, meeting(2, 7, 11), meeting(1, 7, 12)));
        when(analyses.findByMeetingIdIn(List.of(2L, 1L))).thenReturn(List.of(
                analysis(2, Arrays.asList("QA 인력 부족", "  QA 인력 부족  ", null, " ")),
                analysis(1, List.of("QA 리소스 부족", "API 명세 불명확"))));

        List<String> result = service.loadRecentTeamBlockerKeywords(current);

        assertThat(result).containsExactly("QA 인력 부족", "QA 리소스 부족", "API 명세 불명확");
        verify(analyses).findByMeetingIdIn(List.of(2L, 1L));
        assertThat(AnalysisService.buildStep2Input("테스트 인력이 부족합니다", result))
                .contains("[팀 기존 블로커 키워드", "- QA 인력 부족", "- QA 리소스 부족",
                        "[분석할 전사본]\n테스트 인력이 부족합니다");
    }

    @Test
    void bothQueriesUseSixMonthCutoff() {
        Meeting current = meeting(3, 7, 10);
        LocalDateTime before = LocalDateTime.now().minusMonths(6);
        when(meetings.findByTeamIdAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(eq(7L), any()))
                .thenReturn(List.of(current));

        assertThat(service.loadRecentTeamBlockerKeywords(current)).isEmpty();
        assertThat(service.getBlockerData(7L).blockerKeywords()).isEmpty();

        var cutoff = org.mockito.ArgumentCaptor.forClass(LocalDateTime.class);
        verify(meetings, times(2)).findByTeamIdAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(
                eq(7L), cutoff.capture());
        assertThat(cutoff.getAllValues()).allSatisfy(value ->
                assertThat(value).isBetween(before, LocalDateTime.now().minusMonths(6)));
        verify(analyses).findByMeetingIdIn(List.of(3L));
    }

    @Test
    void pyramidCountsOnlyMeetingsReturnedByRecentWindow() {
        Meeting recent = meeting(2, 7, 11);
        when(meetings.findByTeamIdAndCreatedAtGreaterThanEqualOrderByCreatedAtDesc(eq(7L), any()))
                .thenReturn(List.of(recent));
        when(analyses.findByMeetingIdIn(List.of(2L)))
                .thenReturn(List.of(analysis(2, List.of("코드 리뷰 병목"))));

        var result = service.getBlockerData(7L);

        assertThat(result.blockerKeywords()).hasSize(1);
        assertThat(result.blockerKeywords().get(0).keyword()).isEqualTo("코드 리뷰 병목");
        assertThat(result.blockerKeywords().get(0).count()).isEqualTo(1);
        verify(analyses).findByMeetingIdIn(List.of(2L));
    }

    @Test
    void emptyKeywordHistoryLeavesTranscriptUnchanged() {
        assertThat(AnalysisService.buildStep2Input("전사본", List.of())).isEqualTo("전사본");
    }

    private Meeting meeting(long id, long teamId, long memberId) {
        return Meeting.builder().id(id).teamId(teamId).memberId(memberId).build();
    }

    private Analysis analysis(long meetingId, List<String> keywords) {
        return Analysis.builder().meetingId(meetingId).blockerKeywords(keywords).build();
    }
}
