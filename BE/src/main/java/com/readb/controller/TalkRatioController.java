package com.readb.controller;

import com.readb.common.response.ApiResponse;
import com.readb.common.exception.BusinessException;
import com.readb.common.exception.ErrorCode;
import com.readb.domain.meeting.Meeting;
import com.readb.domain.talk.TalkSession;
import com.readb.dto.talk.TalkRatioEvent;
import com.readb.dto.talk.StartTalkRatioRequest;
import com.readb.dto.talk.StartTalkRatioResponse;
import com.readb.dto.talk.VoiceProfileStatusResponse;
import com.readb.repository.MeetingRepository;
import com.readb.service.talk.SseEmitterRegistry;
import com.readb.service.talk.TalkRatioService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

@RestController
@RequestMapping("/api/v1/meetings/{meetingId}")
@RequiredArgsConstructor
public class TalkRatioController {

    private final TalkRatioService talkRatioService;
    private final SseEmitterRegistry sseEmitterRegistry;
    private final MeetingRepository meetingRepository;

    @GetMapping("/voice-profiles/status")
    public ApiResponse<VoiceProfileStatusResponse> profileStatus(
            @PathVariable Long meetingId, @AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(talkRatioService.profileStatus(requireLeader(meetingId, userId)));
    }

    @PostMapping("/talk-ratio/session")
    public ApiResponse<StartTalkRatioResponse> startSession(
            @PathVariable Long meetingId, @AuthenticationPrincipal Long userId,
            @RequestBody StartTalkRatioRequest request) {
        return ApiResponse.ok(talkRatioService.startSession(requireLeader(meetingId, userId), request));
    }

    @DeleteMapping("/talk-ratio/session")
    public ApiResponse<Void> stopSession(@PathVariable Long meetingId, @AuthenticationPrincipal Long userId) {
        requireLeader(meetingId, userId);
        talkRatioService.endSession(meetingId);
        return ApiResponse.ok();
    }

    @PostMapping("/calibrate/leader")
    public ApiResponse<Void> calibrateLeader(
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Long userId,
            @RequestParam("audio") MultipartFile audio) throws IOException {
        Meeting meeting = requireLeader(meetingId, userId);
        talkRatioService.calibrateLeader(meeting, audio);
        return ApiResponse.ok();
    }

    @PostMapping("/calibrate/member")
    public ApiResponse<Void> calibrateMember(
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Long userId,
            @RequestParam("audio") MultipartFile audio) throws IOException {
        Meeting meeting = requireLeader(meetingId, userId);
        talkRatioService.calibrateMember(meeting, audio);
        return ApiResponse.ok();
    }

    @PostMapping("/audio-chunk")
    public ApiResponse<Void> processChunk(
            @PathVariable Long meetingId,
            @AuthenticationPrincipal Long userId,
            @RequestParam("audio") MultipartFile audio,
            @RequestParam(value = "sequence", required = false) Integer sequence) throws IOException {
        requireLeader(meetingId, userId);
        talkRatioService.processChunk(meetingId, audio, sequence);
        return ApiResponse.ok();
    }

    @GetMapping(value = "/talk-ratio/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable Long meetingId, @AuthenticationPrincipal Long userId) {
        requireParticipant(meetingId, userId);
        return sseEmitterRegistry.register(meetingId);
    }

    /**
     * ESP32 IoT 디바이스 폴링용 엔드포인트.
     * 현재 진행 중인 미팅의 실시간 발화 비율을 반환한다.
     */
    @GetMapping("/talk-ratio/current")
    public ApiResponse<TalkRatioEvent> currentRatio(@PathVariable Long meetingId, @AuthenticationPrincipal Long userId) {
        requireParticipant(meetingId, userId);
        TalkSession session = talkRatioService.getSession(meetingId);
        if (session == null || !session.isCalibrated()) {
            return ApiResponse.ok(TalkRatioEvent.empty());
        }
        return ApiResponse.ok(TalkRatioEvent.of(session));
    }

    private Meeting requireLeader(Long meetingId, Long userId) {
        Meeting meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEETING_NOT_FOUND));
        if (!meeting.getLeaderId().equals(userId)) throw new BusinessException(ErrorCode.FORBIDDEN);
        return meeting;
    }

    private void requireParticipant(Long meetingId, Long userId) {
        Meeting meeting = meetingRepository.findById(meetingId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEETING_NOT_FOUND));
        if (!meeting.getLeaderId().equals(userId) && !meeting.getMemberId().equals(userId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
