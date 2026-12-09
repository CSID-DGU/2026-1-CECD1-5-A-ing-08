import { useEffect, useState } from "react";
import apiClient from "@/api/client";

type Mode = 'REUSE' | 'RECORD';
interface ProfileStatus { leaderRegistered: boolean; memberRegistered: boolean }
export interface VoiceStartChoice { leaderMode: Mode; memberMode: Mode; saveForFuture: boolean }

interface Props {
  isOpen: boolean;
  meetingId: number;
  onClose: () => void;
  onStart: (choice: VoiceStartChoice) => Promise<void>;
}

export default function StartMeetingModal({ isOpen, meetingId, onClose, onStart }: Props) {
  const [consent, setConsent] = useState(false);
  const [saveForFuture, setSaveForFuture] = useState(false);
  const [status, setStatus] = useState<ProfileStatus | null>(null);
  const [leaderMode, setLeaderMode] = useState<Mode>('RECORD');
  const [memberMode, setMemberMode] = useState<Mode>('RECORD');
  const [starting, setStarting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!isOpen) return;
    let active = true;
    setStatus(null);
    setError(null);
    setConsent(false);
    setSaveForFuture(false);
    apiClient.get<{ data: ProfileStatus }>(`/api/v1/meetings/${meetingId}/voice-profiles/status`)
      .then(({ data }) => {
        if (!active) return;
        setStatus(data.data);
        setLeaderMode(data.data.leaderRegistered ? 'REUSE' : 'RECORD');
        setMemberMode(data.data.memberRegistered ? 'REUSE' : 'RECORD');
      })
      .catch(() => { if (active) setError('기준 음성 등록 상태를 불러오지 못했습니다. 다시 열어 주세요.'); });
    return () => { active = false; };
  }, [isOpen, meetingId]);

  const handleStart = async () => {
    setStarting(true);
    setError(null);
    try {
      await onStart({ leaderMode, memberMode, saveForFuture });
      onClose();
    } catch {
      setError('미팅을 시작하지 못했습니다. 마이크 권한과 연결 상태를 확인해 주세요.');
    } finally {
      setStarting(false);
    }
  };

  if (!isOpen) return null;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40">
      <div className="bg-white rounded-2xl shadow-xl w-[480px] p-8">
        <div className="flex justify-between items-center mb-4">
          <h2 className="text-lg font-bold">미팅을 시작하시겠습니까?</h2>
          <button onClick={onClose} className="text-gray-400 hover:text-gray-600 text-xl">
            &times;
          </button>
        </div>

        <p className="text-sm text-gray-500 mb-6">
          미팅이 끝나면 회의록과 내용 요약을 자동으로 생성해드려요.
        </p>

        <div className="flex items-center justify-between mb-3">
          <div className="flex items-center gap-2">
            <span className="text-lg">🎙️</span>
            <span className="font-medium text-sm">녹음 기능</span>
          </div>
          <div className="bg-brand text-white text-xs font-bold px-3 py-1 rounded-full">
            ON
          </div>
        </div>
        
        <label className="flex items-center gap-2 mb-6 cursor-pointer">
          <input
            type="checkbox"
            checked={consent}
            onChange={(e) => setConsent(e.target.checked)}
            className="accent-brand w-4 h-4"
          />
          <span className="text-sm text-gray-600">상대방의 녹음 동의를 구했어요.</span>
        </label>
        {status ? (
          <div className="mb-5 space-y-3 rounded-xl border border-gray-200 p-4 text-sm">
            <p className="font-medium">실시간 발화 비율 기준 음성</p>
            {([
              { label: '리더', registered: status.leaderRegistered, mode: leaderMode, setMode: setLeaderMode },
              { label: '멤버', registered: status.memberRegistered, mode: memberMode, setMode: setMemberMode },
            ] as const).map(({ label, registered, mode, setMode }) => (
              <div key={label} className="flex items-center justify-between gap-3">
                <span>{label} · {registered ? '등록됨' : '미등록'}</span>
                {registered ? (
                  <select aria-label={`${label} 기준 음성 선택`} value={mode}
                    onChange={(e) => setMode(e.target.value as Mode)} className="rounded border border-gray-300 px-2 py-1">
                    <option value="REUSE">저장된 음성 사용</option>
                    <option value="RECORD">다시 등록</option>
                  </select>
                ) : <span className="text-gray-500">새로 등록</span>}
              </div>
            ))}
            {(leaderMode === 'RECORD' || memberMode === 'RECORD') && (
              <label className="flex items-start gap-2 pt-2 text-gray-700">
                <input type="checkbox" checked={saveForFuture} onChange={(e) => setSaveForFuture(e.target.checked)} className="mt-1 accent-brand" />
                <span>두 사람의 기준 음성 특징을 다음 미팅에도 저장해 사용하는 데 동의합니다. 선택하지 않으면 이번 미팅에서만 사용합니다.</span>
              </label>
            )}
          </div>
        ) : !error && <p className="mb-5 text-sm text-gray-500">기준 음성 상태를 확인하는 중...</p>}
        {error && <p className="mb-4 text-sm text-red-600" role="alert">{error}</p>}

        <div className="flex justify-end gap-3">
          <button
            onClick={onClose}
            className="px-6 py-2.5 rounded-lg border border-gray-200 text-sm hover:bg-gray-50"
          >
            취소
          </button>
          <button
            onClick={handleStart}
            disabled={!consent || !status || starting}
            className={`px-6 py-2.5 rounded-lg text-sm text-white transition-colors ${
              consent ? "bg-brand hover:bg-brand-hover" : "bg-gray-300 cursor-not-allowed"
            }`}
          >
            {starting ? '시작 중...' : '미팅 시작'}
          </button>
        </div>
      </div>
    </div>
  );
}
