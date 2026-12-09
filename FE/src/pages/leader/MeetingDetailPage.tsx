import { useState, useCallback, useEffect, useMemo, useRef } from "react";
import { useParams, useNavigate } from "react-router-dom";
import PageLayout from "@/components/layout/PageLayout";
import { useChunkedRecorder } from "@/features/meeting/useChunkedRecorder";
import { useTalkRatioStream } from "@/features/meeting/useTalkRatioStream";
import TalkRatioBadge from "@/components/meeting/TalkRatioBadge";
import { useUploadRecording } from "@/features/meeting/useUploadRecording";
import { useMeetingDetail } from "@/features/meeting/useMeetingDetail";
import StartMeetingModal, { type VoiceStartChoice } from "@/components/ui/StartMeetingModal";
import EndMeetingModal from "@/components/ui/EndMeetingModal";
import RecordingFloatingBar from "@/components/ui/RecordingFloatingBar";
import AnalysisLoading from "@/components/loading/AnalysisLoading";
import type { MeetingDetail } from "@/types/meeting";
import { updateMeeting } from "@/api/meetings";
import MeetingDateTimePicker, { getDefaultDate, getDefaultTime } from "@/components/ui/MeetingDateTimePicker";
import LeaderReportView from "@/components/report/LeaderReportView";
import IotPanel from "@/components/iot/IotPanel";
import PreBriefingCard from "@/components/meeting/PreBriefingCard";
import { usePreBriefing } from "@/features/meeting/usePreBriefing";
import { useSurveyCompletion } from "@/features/meeting/useSurveyCompletion";
import { useMemberChecklist } from "@/features/meeting/useMemberChecklist";
import type { MemberInsightActionPlan, MemberInsightPromise } from "@/types/memberInsight";
import apiClient from "@/api/client";

type LocalStatus = "pending" | "recording" | "uploading" | "analyzing" | "completed" | "error";

// 같은 라우트에서 :meetingId만 바뀌면 React가 컴포넌트를 재사용해 이전 미팅의 localStatus('completed' 등)가 남는다.
// key로 미팅마다 새로 마운트해 상태를 초기화한다.
export default function MeetingDetailPage() {
  const { meetingId } = useParams<{ meetingId: string }>();
  return <MeetingDetailContent key={meetingId} />;
}

function MeetingDetailContent() {
  const { meetingId } = useParams<{ meetingId: string }>();
  const navigate = useNavigate();
  const { meeting, loading, error, setInfo } = useMeetingDetail(meetingId);
  const { data: briefing, loading: briefingLoading, error: briefingError, retry: retryBriefing } = usePreBriefing(meetingId);
  const recorder = useChunkedRecorder(meetingId ? Number(meetingId) : 0);
  const { upload } = useUploadRecording();
  const [showStart, setShowStart] = useState(false);
  const [showEnd, setShowEnd] = useState(false);
  const [localStatus, setLocalStatus] = useState<LocalStatus>("pending");
  const { ratio, connected: ratioConnected } = useTalkRatioStream(localStatus === "recording" ? (meetingId ? Number(meetingId) : null) : null);
  const [uploadError, setUploadError] = useState<string | null>(null);
  const pendingUploadRef = useRef<{ blob: Blob; durationSec: number } | null>(null);
  const { completed: surveyCompleted } = useSurveyCompletion(
    meetingId,
    !loading && !error && localStatus === "pending",
  );
  const checklist = useMemberChecklist(meeting?.memberId);
  // 미팅 화면 진입 시점에 '미완료'였던 항목만 패널에 고정 노출 — 체크해도 사라지지 않고 완료 표시로 남는다.
  const checklistPlans = checklist.outstanding
    ? checklist.actionPlans.filter((p) => checklist.outstanding!.plans.has(p.planId))
    : [];
  const checklistPromises = checklist.outstanding
    ? checklist.promises.filter((p) => checklist.outstanding!.promises.has(p.promiseId))
    : [];

  useEffect(() => {
    if (meeting?.status === "ANALYZING" || meeting?.status === "TRANSCRIBING") {
      setLocalStatus("analyzing");
    }
    if (meeting?.status === "COMPLETED") {
      setLocalStatus("completed");
    }
  }, [meeting?.status]);

  const handleStartRecording = useCallback(async (choice: VoiceStartChoice) => {
    if (!meetingId) return;
    const response = await apiClient.post<{ data: { recordLeader: boolean; recordMember: boolean } }>(
      `/api/v1/meetings/${meetingId}/talk-ratio/session`, choice,
    );
    try {
      await recorder.start(response.data.data);
      setLocalStatus("recording");
    } catch (error) {
      await apiClient.delete(`/api/v1/meetings/${meetingId}/talk-ratio/session`).catch(() => undefined);
      throw error;
    }
  }, [meetingId, recorder]);

  const performUpload = useCallback(async (id: string, blob: Blob, durationSec: number) => {
    setLocalStatus("uploading");
    setUploadError(null);
    try {
      await upload(id, blob, durationSec);
      setLocalStatus("analyzing");
    } catch (e) {
      const msg = e instanceof Error ? e.message : '업로드에 실패했습니다.';
      setUploadError(msg);
      setLocalStatus("error");
    }
  }, [upload]);

  const handleEndMeeting = useCallback(async () => {
    if (!meetingId) return;
    setShowEnd(false);
    const { blob, durationSec } = await recorder.stop();
    pendingUploadRef.current = { blob, durationSec };
    await performUpload(meetingId, blob, durationSec);
  }, [meetingId, recorder, performUpload]);

  const handleRetry = useCallback(async () => {
    if (!meetingId || !pendingUploadRef.current) return;
    const { blob, durationSec } = pendingUploadRef.current;
    await performUpload(meetingId, blob, durationSec);
  }, [meetingId, performUpload]);

  if (loading) {
    return (
      <PageLayout>
        <div className="p-8 text-sm text-gray-400">불러오는 중...</div>
      </PageLayout>
    );
  }

  if (error || !meeting) {
    return (
      <PageLayout>
        <div className="p-8">
          <div className="flex flex-col gap-4 items-start">
            <h1 className="text-xl font-bold">1on1 미팅</h1>
            <p className="text-sm text-gray-500">
              {error ?? "요청하신 미팅을 찾을 수 없습니다. 목록으로 돌아가서 다시 선택해주세요."}
            </p>
            <button
              onClick={() => navigate('/leader/meetings')}
              className="rounded-lg bg-brand px-5 py-2.5 text-sm font-medium text-white hover:bg-brand-hover"
            >
              1on1 목록으로 이동
            </button>
          </div>
        </div>
      </PageLayout>
    );
  }

  if (localStatus === "uploading") {
    return (
      <PageLayout>
        <div className="flex flex-col h-full">
          <MeetingHeader meeting={meeting} onSaved={setInfo} />
          <div className="flex-1 flex flex-col items-center justify-center px-8 gap-4 pb-32">
            <div className="w-10 h-10 border-4 border-brand border-t-transparent rounded-full animate-spin" />
            <p className="text-sm text-gray-600">녹음 파일을 업로드 중입니다...</p>
          </div>
        </div>
      </PageLayout>
    );
  }

  if (localStatus === "error") {
    return (
      <PageLayout>
        <div className="flex flex-col">
          <MeetingHeader meeting={meeting} onSaved={setInfo} />
          <div className="flex-1 flex flex-col items-center justify-center px-8 gap-4">
            <p className="text-base font-semibold text-red-500">
              {uploadError ?? '오류가 발생했습니다.'}
            </p>
            <button
              onClick={handleRetry}
              className="px-5 py-2.5 rounded-lg bg-brand text-sm text-white font-medium hover:bg-brand-hover"
            >
              다시 시도
            </button>
            <button
              onClick={() => navigate('/leader/meetings')}
              className="px-5 py-2.5 rounded-lg border border-gray-300 text-sm text-gray-600 hover:bg-gray-50"
            >
              목록으로 돌아가기
            </button>
          </div>
        </div>
      </PageLayout>
    );
  }

  if (localStatus === "analyzing") {
    return (
      <PageLayout>
        <div className="flex flex-col">
          <MeetingHeader meeting={meeting} onSaved={setInfo} />
          <AnalysisLoading
            role="leader"
            recordingDuration={recorder.elapsed}
            meetingId={meetingId!}
            onCompleted={() => setLocalStatus("completed")}
          />
        </div>
      </PageLayout>
    );
  }

  if (localStatus === "completed") {
    return (
      <PageLayout>
        <div className="flex flex-col h-full">
          <MeetingHeader meeting={meeting} onSaved={setInfo} />
          <LeaderReportView meetingId={meetingId!} />
        </div>
      </PageLayout>
    );
  }

  const surveyDone = surveyCompleted || meeting.surveySubmitted === true;

  return (
    <PageLayout>
      <div className="flex h-full">
        <div className="flex-1 flex flex-col h-full">
          <MeetingHeader meeting={meeting} onSaved={setInfo} />

          {!recorder.isRecording && localStatus === "pending" && (
            <div className="flex-1 flex flex-col items-center justify-center gap-4 px-8 py-8 pb-32">
              {briefingLoading && (
                <div className="w-full max-w-[560px] rounded-xl border border-gray-100 bg-white px-6 py-5 shadow-sm">
                  <div className="h-5 w-40 rounded bg-gray-100" />
                  <div className="mt-4 grid grid-cols-2 gap-2.5">
                    <div className="h-20 rounded-lg bg-gray-100" />
                    <div className="h-20 rounded-lg bg-gray-100" />
                  </div>
                  <div className="mt-4 h-16 rounded-lg bg-gray-100" />
                  <p className="mt-4 text-center text-sm text-gray-500" role="status">
                    AI가 미팅 전 브리핑을 준비하고 있어요. 처음 생성할 때는 최대 3분까지 걸릴 수 있어요.
                  </p>
                </div>
              )}
              {!briefingLoading && briefing && <PreBriefingCard data={briefing} />}
              {!briefingLoading && briefingError && (
                <div className="w-full max-w-[560px] rounded-xl border border-red-100 bg-red-50 px-5 py-4 text-sm text-red-600">
                  <div className="flex items-center justify-between gap-4">
                    <span>{briefingError}</span>
                    <button
                      type="button"
                      onClick={retryBriefing}
                      className="shrink-0 rounded-lg bg-white px-3 py-1.5 text-xs font-medium text-red-600 hover:bg-red-100"
                    >
                      다시 시도
                    </button>
                  </div>
                </div>
              )}
              <div className={`text-center text-sm ${surveyDone ? 'text-brand' : 'text-gray-400'}`}>
                {surveyDone ? (
                  <>
                    <p className="font-medium">멤버의 사전 서베이가 완료되었습니다.</p>
                    <p>미팅을 시작할 수 있습니다.</p>
                  </>
                ) : (
                  <>
                    <p className="font-medium">멤버의 사전 서베이가 완료되지 않았습니다.</p>
                    <p>멤버의 사전 서베이가 완료된 후 미팅을 시작할 수 있습니다.</p>
                  </>
                )}
              </div>
              <button
                onClick={() => setShowStart(true)}
                disabled={!surveyDone}
                className={`px-8 py-3 rounded-full font-medium transition-all ${
                  surveyDone
                    ? 'text-white bg-brand hover:bg-brand-hover shadow-lg shadow-brand/30'
                    : 'text-gray-400 bg-gray-100 cursor-not-allowed'
                }`}
              >
                1on1 미팅 시작하기
              </button>
              {surveyDone && (
                <label className="mt-2 cursor-pointer px-6 py-2 rounded-full border border-dashed border-gray-400 text-sm text-gray-500 hover:border-brand hover:text-brand transition-colors">
                  파일 선택해서 업로드
                  <input
                    type="file"
                    accept="audio/*,.webm"
                    className="hidden"
                    onChange={(e) => {
                      const file = e.target.files?.[0];
                      if (file && meetingId) performUpload(meetingId, file, 0);
                    }}
                  />
                </label>
              )}
            </div>
          )}
          {localStatus === "recording" && (
            <div className="px-8 py-6 flex flex-col items-center gap-3">
              <TalkRatioBadge
                ratio={ratio}
                calibrationState={recorder.calibrationState}
                error={recorder.captureError}
                connected={ratioConnected}
                elapsedSeconds={recorder.elapsed}
                onStartCalibration={recorder.startCalibration}
              />
              <span className="text-sm font-medium text-brand">🎙 녹음 중입니다</span>
              <span className="text-xs text-gray-400">아래 플로팅 바에서 미팅을 종료할 수 있습니다.</span>
            </div>
          )}
        </div>

        <div className="w-[320px] border-l border-gray-200 p-6 flex flex-col gap-6 overflow-y-auto">
          <MeetingChecklist
            loading={checklist.loading}
            error={checklist.error}
            plans={checklistPlans}
            promises={checklistPromises}
            onTogglePlan={checklist.toggleActionPlan}
            onTogglePromise={checklist.togglePromise}
          />
          <MeetingNotes meetingId={meetingId!} />
          <IotPanel ratio={ratio} isRecording={localStatus === 'recording'} elapsedSeconds={recorder.elapsed} />
        </div>

        <StartMeetingModal isOpen={showStart} meetingId={Number(meetingId)} onClose={() => setShowStart(false)} onStart={handleStartRecording} />
        <EndMeetingModal isOpen={showEnd} onClose={() => setShowEnd(false)} onEnd={handleEndMeeting} />
        <RecordingFloatingBar
          isRecording={recorder.isRecording}
          elapsed={recorder.elapsed}
          audioLevel={0}
          isLeader={true}
          onEndClick={() => setShowEnd(true)}
        />
      </div>
    </PageLayout>
  );
}

interface RoundGroup {
  round: number;
  plans: MemberInsightActionPlan[];
  promises: MemberInsightPromise[];
}

function MeetingChecklist({
  loading,
  error,
  plans,
  promises,
  onTogglePlan,
  onTogglePromise,
}: {
  loading: boolean;
  error: string | null;
  plans: MemberInsightActionPlan[];
  promises: MemberInsightPromise[];
  onTogglePlan: (planId: number, nextCompleted: boolean) => void;
  onTogglePromise: (promiseId: number, nextDone: boolean) => void;
}) {
  // 미완료 액션 플랜 + 미이행 약속을 회차별로 묶고 최근 회차부터 정렬.
  const groups = useMemo<RoundGroup[]>(() => {
    const byRound = new Map<number, RoundGroup>();
    const ensure = (round: number) => {
      if (!byRound.has(round)) byRound.set(round, { round, plans: [], promises: [] });
      return byRound.get(round)!;
    };
    for (const p of plans) ensure(p.round).plans.push(p);
    for (const pr of promises) ensure(pr.round).promises.push(pr);
    return [...byRound.values()].sort((a, b) => b.round - a.round);
  }, [plans, promises]);

  const [topGroup, ...restGroups] = groups;

  return (
    <div>
      <h4 className="font-semibold text-sm mb-2">지난 미팅 체크</h4>
      <p className="text-xs text-gray-400 mb-3">이번 1on1에서 함께 확인하고 체크하세요.</p>

      {loading ? (
        <div className="space-y-2">
          <div className="h-9 rounded-lg bg-gray-100 animate-pulse" />
          <div className="h-9 rounded-lg bg-gray-100 animate-pulse" />
        </div>
      ) : error ? (
        <p className="text-xs text-gray-400">{error}</p>
      ) : groups.length === 0 ? (
        <p className="rounded-lg border border-dashed border-gray-200 bg-gray-50 px-3 py-4 text-center text-xs text-gray-400">
          확인할 액션 플랜이나 약속이 없습니다.
        </p>
      ) : (
        <div className="flex flex-col gap-2.5">
          <RoundBlock
            group={topGroup}
            isLatest
            collapsible={false}
            onTogglePlan={onTogglePlan}
            onTogglePromise={onTogglePromise}
          />
          {restGroups.map((g) => (
            <RoundBlock
              key={g.round}
              group={g}
              collapsible
              defaultOpen={false}
              onTogglePlan={onTogglePlan}
              onTogglePromise={onTogglePromise}
            />
          ))}
        </div>
      )}
    </div>
  );
}

function RoundBlock({
  group,
  isLatest = false,
  collapsible,
  defaultOpen = true,
  onTogglePlan,
  onTogglePromise,
}: {
  group: RoundGroup;
  isLatest?: boolean;
  collapsible: boolean;
  defaultOpen?: boolean;
  onTogglePlan: (planId: number, nextCompleted: boolean) => void;
  onTogglePromise: (promiseId: number, nextDone: boolean) => void;
}) {
  const [open, setOpen] = useState(defaultOpen);
  const isOpen = collapsible ? open : true;
  const count = group.plans.length + group.promises.length;

  return (
    <div className="rounded-lg border border-gray-100">
      <button
        type="button"
        onClick={() => collapsible && setOpen((v) => !v)}
        className={`flex w-full items-center gap-2 px-2.5 py-2 text-left ${collapsible ? "hover:bg-gray-50" : ""} ${isLatest ? "bg-brand/5" : ""}`}
      >
        {isLatest && (
          <span className="rounded-full bg-brand px-1.5 py-0.5 text-[10px] font-semibold text-white">
            직전 미팅
          </span>
        )}
        <span className="text-xs font-semibold text-gray-700">{group.round}회차</span>
        <span className="text-[11px] text-gray-400">{count}건</span>
        {collapsible && <span className="ml-auto text-[11px] text-gray-400">{isOpen ? "▲" : "▼"}</span>}
      </button>

      {isOpen && (
        <div className="flex flex-col gap-3 px-2 pb-2.5 pt-1">
          {group.plans.length > 0 && (
            <div>
              <p className="mb-1.5 flex items-center gap-1.5 text-[11px] font-bold text-emerald-600">
                <span className="inline-block h-1.5 w-1.5 rounded-full bg-emerald-500" />
                액션 플랜
              </p>
              <ul className="flex flex-col gap-1.5">
                {group.plans.map((p) => (
                  <ChecklistRow
                    key={`plan-${p.planId}`}
                    checked={p.isCompleted}
                    label={p.content}
                    onToggle={(next) => onTogglePlan(p.planId, next)}
                  />
                ))}
              </ul>
            </div>
          )}
          {group.promises.length > 0 && (
            <div className={group.plans.length > 0 ? "border-t border-gray-100 pt-2.5" : ""}>
              <p className="mb-1.5 flex items-center gap-1.5 text-[11px] font-bold text-brand">
                <span className="inline-block h-1.5 w-1.5 rounded-full bg-brand" />
                미이행 약속
              </p>
              <ul className="flex flex-col gap-1.5">
                {group.promises.map((p) => (
                  <ChecklistRow
                    key={`promise-${p.promiseId}`}
                    checked={p.status === "DONE"}
                    label={p.content}
                    caption={p.ownerType === "LEADER" ? "리더 약속" : "멤버 약속"}
                    onToggle={(next) => onTogglePromise(p.promiseId, next)}
                  />
                ))}
              </ul>
            </div>
          )}
        </div>
      )}
    </div>
  );
}

function ChecklistRow({
  checked,
  label,
  caption,
  onToggle,
}: {
  checked: boolean;
  label: string;
  caption?: string;
  onToggle: (next: boolean) => void;
}) {
  return (
    <li>
      <label className="flex cursor-pointer items-start gap-2 rounded-lg border border-gray-100 px-2.5 py-2 hover:bg-gray-50">
        <input
          type="checkbox"
          checked={checked}
          onChange={(e) => onToggle(e.target.checked)}
          className="mt-0.5 h-4 w-4 flex-shrink-0 accent-brand"
        />
        <span className="min-w-0">
          <span className={`block text-sm leading-snug ${checked ? "text-gray-400 line-through" : "text-gray-800"}`}>
            {label}
          </span>
          {caption && <span className="text-[11px] text-gray-400">{caption}</span>}
        </span>
      </label>
    </li>
  );
}

function MeetingNotes({ meetingId }: { meetingId: string }) {
  const storageKey = `meeting-note-${meetingId}`;
  const [note, setNote] = useState(() => localStorage.getItem(storageKey) ?? "");

  useEffect(() => {
    setNote(localStorage.getItem(storageKey) ?? "");
  }, [storageKey]);

  const handleChange = (value: string) => {
    setNote(value);
    localStorage.setItem(storageKey, value);
  };

  return (
    <div>
      <h4 className="font-semibold text-sm mb-2">나만의 노트</h4>
      <textarea
        value={note}
        onChange={(e) => handleChange(e.target.value)}
        className="w-full h-32 border border-gray-200 rounded-lg p-3 text-sm resize-none focus:outline-none focus:border-brand"
        placeholder="나만 볼 수 있는 메모입니다."
      />
    </div>
  );
}

type MeetingInfo = Pick<MeetingDetail, "title" | "scheduledAt">;

function MeetingHeader({ meeting, onSaved }: { meeting: MeetingDetail; onSaved: (info: MeetingInfo) => void }) {
  const dateStr = meeting.scheduledAt
    ? new Date(meeting.scheduledAt).toLocaleDateString("ko-KR", {
        year: "numeric",
        month: "long",
        day: "numeric",
      })
    : '일정 미정';
  const title = meeting.title || `${meeting.memberName}님과의 1on1`;
  const [editing, setEditing] = useState(false);

  return (
    <div className="px-8 pt-6 pb-4 border-b border-gray-200">
      <div className="flex items-baseline gap-3">
        <h1 className="text-2xl font-bold">{title}</h1>
        <span className="text-sm text-gray-400">{meeting.round}회차 · {dateStr}</span>
        <button
          onClick={() => setEditing(true)}
          className="ml-auto self-center rounded-lg border border-gray-200 px-3 py-1.5 text-sm text-gray-600 hover:bg-gray-50"
        >
          미팅 정보 수정
        </button>
      </div>
      {editing && (
        <EditMeetingModal
          meeting={meeting}
          initialTitle={title}
          onClose={() => setEditing(false)}
          onSaved={(info) => {
            onSaved(info);
            setEditing(false);
          }}
        />
      )}
      <div className="flex items-center gap-2 mt-2 text-sm text-gray-500">
        <span className="w-6 h-6 rounded-full bg-brand flex items-center justify-center text-white text-xs">
          {meeting.leaderName[0]}
        </span>
        <span>{meeting.leaderName} (리더)</span>
        <span className="text-gray-300">↔</span>
        <span className="w-6 h-6 rounded-full bg-pink-400 flex items-center justify-center text-white text-xs">
          {meeting.memberName[0]}
        </span>
        <span>{meeting.memberName}</span>
      </div>
    </div>
  );
}

// 멤버 변경은 아직 미지원 — 제목·일정만 수정
function EditMeetingModal({ meeting, initialTitle, onClose, onSaved }: {
  meeting: MeetingDetail;
  initialTitle: string;
  onClose: () => void;
  onSaved: (info: MeetingInfo) => void;
}) {
  const [title, setTitle] = useState(initialTitle);
  // scheduledAt "YYYY-MM-DDTHH:mm:ss" → 날짜/시간 분리. 일정 미정이면 생성 모달과 같은 기본값
  const [date, setDate] = useState(meeting.scheduledAt?.slice(0, 10) ?? getDefaultDate());
  const [time, setTime] = useState(meeting.scheduledAt?.slice(11, 16) ?? getDefaultTime());
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const canSave = title.trim() !== "" && !saving;

  const handleSave = async () => {
    const info = { title: title.trim(), scheduledAt: `${date}T${time}:00` };
    setSaving(true);
    setSaveError(null);
    try {
      await updateMeeting(meeting.meetingId, info);
      onSaved(info);
    } catch {
      setSaveError("미팅 정보 수정에 실패했습니다. 다시 시도해주세요.");
      setSaving(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40">
      <div role="dialog" aria-modal="true" aria-labelledby="edit-meeting-title"
        className="bg-white rounded-2xl shadow-xl w-[440px] p-8">
        <div className="flex justify-between items-center mb-6">
          <h2 id="edit-meeting-title" className="text-xl font-bold">미팅 정보 수정</h2>
          <button onClick={onClose} aria-label="닫기" className="text-gray-400 hover:text-gray-600 text-2xl">
            &times;
          </button>
        </div>
        <label className="block mb-4">
          <span className="block font-semibold mb-2 text-sm">미팅 제목</span>
          <input
            value={title}
            maxLength={100}
            onChange={(e) => setTitle(e.target.value)}
            className="w-full border border-gray-200 rounded-lg px-3 py-2 text-sm focus:outline-none focus:border-brand"
          />
        </label>
        <div className="mb-4">
          <p className="font-semibold mb-2 text-sm">미팅 일정</p>
          <MeetingDateTimePicker collapsible date={date} time={time} onDateChange={setDate} onTimeChange={setTime} />
        </div>
        <p className="text-xs text-gray-400 mb-4">미팅 상대: {meeting.memberName} (변경 불가)</p>
        {saveError && <p className="text-sm text-red-500 text-right mb-2">{saveError}</p>}
        <div className="flex justify-end gap-3">
          <button onClick={onClose} className="px-6 py-2.5 rounded-lg border border-gray-200 text-sm hover:bg-gray-50">
            취소
          </button>
          <button
            onClick={handleSave}
            disabled={!canSave}
            className={`px-6 py-2.5 rounded-lg text-sm text-white transition-colors ${
              canSave ? "bg-brand hover:bg-brand-hover" : "bg-gray-300 cursor-not-allowed"
            }`}
          >
            저장
          </button>
        </div>
      </div>
    </div>
  );
}
