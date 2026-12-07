package com.readb.service.talk;

import com.readb.common.exception.BusinessException;
import com.readb.common.exception.ErrorCode;
import com.readb.domain.talk.TalkSession;
import com.readb.domain.talk.ClassifiedSpeech;
import com.readb.domain.talk.UserVoiceProfile;
import com.readb.domain.talk.SpeakerProfile;
import com.readb.domain.meeting.Meeting;
import com.readb.domain.meeting.MeetingStatus;
import com.readb.dto.talk.StartTalkRatioRequest;
import com.readb.dto.talk.StartTalkRatioResponse;
import com.readb.dto.talk.VoiceProfileStatusResponse;
import com.readb.repository.UserVoiceProfileRepository;
import com.readb.dto.talk.ActiveTalkRatioResponse;
import com.readb.dto.talk.TalkRatioEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class TalkRatioService {

    // 마지막 청크 이후 이 시간이 지나면 '진행 중 아님'으로 간주 (청크는 5초 주기로 들어옴)
    private static final long ACTIVE_STALE_MS = 15_000;

    private final AudioAnalyzer audioAnalyzer;
    private final SseEmitterRegistry sseEmitterRegistry;
    private final UserVoiceProfileRepository voiceProfileRepository;
    private final Map<Long, TalkSession> sessions = new ConcurrentHashMap<>();

    // 가장 최근에 청크가 들어온(=현재 진행 중인) 세션 — IoT 디바이스가 미팅 ID 없이 폴링하기 위함.
    // 두 필드를 항상 함께(원자적으로) 갱신/초기화/조회해야 하므로 전용 락으로 보호.
    private final Object activeSessionLock = new Object();
    private Long activeMeetingId;
    private long activeUpdatedAtMs;

    public VoiceProfileStatusResponse profileStatus(Meeting meeting) {
        return new VoiceProfileStatusResponse(usable(meeting.getLeaderId()) != null,
                usable(meeting.getMemberId()) != null);
    }

    private UserVoiceProfile usable(Long userId) {
        return voiceProfileRepository.findById(userId).filter(UserVoiceProfile::isUsable).orElse(null);
    }

    public StartTalkRatioResponse startSession(Meeting meeting, StartTalkRatioRequest request) {
        if (meeting.getStatus() != MeetingStatus.CREATED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        if (request == null || request.leaderMode() == null || request.memberMode() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        UserVoiceProfile leader = usable(meeting.getLeaderId());
        UserVoiceProfile member = usable(meeting.getMemberId());
        if (request.leaderMode() == StartTalkRatioRequest.Mode.REUSE && leader == null
                || request.memberMode() == StartTalkRatioRequest.Mode.REUSE && member == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        TalkSession session = new TalkSession();
        boolean recordLeader = request.leaderMode() == StartTalkRatioRequest.Mode.RECORD;
        boolean recordMember = request.memberMode() == StartTalkRatioRequest.Mode.RECORD;
        if (!recordLeader) session.setLeaderProfile(leader.toSpeakerProfile());
        if (!recordMember) session.setMemberProfile(member.toSpeakerProfile());
        session.configure(request.saveForFuture(), recordLeader, recordMember);
        if (sessions.putIfAbsent(meeting.getId(), session) != null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT);
        }
        return new StartTalkRatioResponse(recordLeader, recordMember);
    }

    public void calibrateLeader(Meeting meeting, MultipartFile audio) throws IOException {
        TalkSession session = sessions.get(meeting.getId());
        if (session == null || !session.needsLeaderRecording()) throw new BusinessException(ErrorCode.INVALID_INPUT);
        byte[] pcm = audioAnalyzer.toPcm(audio);
        try {
            SpeakerProfile profile = audioAnalyzer.extractProfile(pcm);
            synchronized (session) {
                if (!session.needsLeaderRecording()) throw new BusinessException(ErrorCode.INVALID_INPUT);
                if (session.isSaveForFuture()) saveProfile(meeting.getLeaderId(), profile);
                session.setLeaderProfile(profile);
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.ANALYSIS_FAILED);
        }
    }

    public void calibrateMember(Meeting meeting, MultipartFile audio) throws IOException {
        TalkSession session = sessions.get(meeting.getId());
        if (session == null || !session.needsMemberRecording()) throw new BusinessException(ErrorCode.INVALID_INPUT);
        byte[] pcm = audioAnalyzer.toPcm(audio);
        try {
            SpeakerProfile profile = audioAnalyzer.extractProfile(pcm);
            synchronized (session) {
                if (!session.needsMemberRecording()) throw new BusinessException(ErrorCode.INVALID_INPUT);
                if (session.isSaveForFuture()) saveProfile(meeting.getMemberId(), profile);
                session.setMemberProfile(profile);
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.ANALYSIS_FAILED);
        }
    }

    private void saveProfile(Long userId, SpeakerProfile profile) {
        UserVoiceProfile stored = voiceProfileRepository.findById(userId).orElse(null);
        if (stored == null) voiceProfileRepository.save(new UserVoiceProfile(userId, profile));
        else {
            stored.replace(profile);
            voiceProfileRepository.save(stored);
        }
    }

    public void deleteProfile(Long userId) {
        voiceProfileRepository.deleteById(userId);
    }

    public boolean hasProfile(Long userId) {
        return usable(userId) != null;
    }

    public void processChunk(Long meetingId, MultipartFile audio, Integer sequence) throws IOException {
        TalkSession session = sessions.get(meetingId);
        if (session == null || !session.isCalibrated()) {
            throw new BusinessException(ErrorCode.ANALYSIS_FAILED);
        }
        synchronized (session) {
            if (sequence != null && session.alreadyProcessed(sequence)) return;
            byte[] pcm = audioAnalyzer.toPcm(audio);
            ClassifiedSpeech result = audioAnalyzer.classifyChunk(pcm, session.getLeaderProfile(), session.getMemberProfile());
            session.addSpeech(result);
            if (sequence != null) session.markProcessed(sequence);
            sseEmitterRegistry.push(meetingId, TalkRatioEvent.of(session));
        }

        // 현재 진행 중인 세션 갱신 (IoT 디바이스 폴링용)
        synchronized (activeSessionLock) {
            activeMeetingId = meetingId;
            activeUpdatedAtMs = System.currentTimeMillis();
        }
    }

    public void endSession(Long meetingId) {
        sessions.remove(meetingId);
        sseEmitterRegistry.complete(meetingId);
        // 종료하려는 미팅이 '현재 활성'일 때만 해제 — 그 사이 다른 미팅이 활성이 됐다면 건드리지 않음
        synchronized (activeSessionLock) {
            if (Objects.equals(meetingId, activeMeetingId)) {
                activeMeetingId = null;
            }
        }
    }

    public TalkSession getSession(Long meetingId) {
        return sessions.get(meetingId);
    }

    /** 미팅 ID 없이 현재 진행 중인 세션의 발화 비율 — ESP32 등 IoT 디바이스 폴링용. */
    public ActiveTalkRatioResponse getActiveRatio() {
        Long id;
        long updatedAtMs;
        synchronized (activeSessionLock) {
            id = activeMeetingId;
            updatedAtMs = activeUpdatedAtMs;
        }
        if (id == null || System.currentTimeMillis() - updatedAtMs > ACTIVE_STALE_MS) {
            return ActiveTalkRatioResponse.inactive();
        }
        TalkSession session = sessions.get(id);
        if (session == null || !session.isCalibrated()) {
            return ActiveTalkRatioResponse.inactive();
        }
        return ActiveTalkRatioResponse.of(id, session.leaderRatio());
    }
}
