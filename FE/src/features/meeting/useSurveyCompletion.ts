import axios from 'axios';
import { useEffect, useRef, useState } from 'react';
import { fetchSurvey } from '@/api/meetings';

// 3초 폴링이 백엔드 부하를 키워 30초로 늘리고, 숨긴 탭에서는 건너뛰되 탭 복귀 시 즉시 확인한다.
const POLL_INTERVAL_MS = 30_000;

interface ApiErrorBody {
  code?: string;
}

function isSurveyMissing(err: unknown) {
  if (!axios.isAxiosError<ApiErrorBody>(err)) return false;
  return err.response?.status === 404 || err.response?.data?.code === 'SURVEY_NOT_FOUND';
}

export function useSurveyCompletion(meetingId: string | undefined, active: boolean) {
  const [completed, setCompleted] = useState(false);
  const [checking, setChecking] = useState(false);
  const intervalRef = useRef<ReturnType<typeof setInterval> | null>(null);

  useEffect(() => {
    if (!meetingId || !active) {
      setChecking(false);
      return;
    }

    let cancelled = false;
    setChecking(true);
    setCompleted(false);

    const clearPoll = () => {
      if (intervalRef.current) {
        clearInterval(intervalRef.current);
        intervalRef.current = null;
      }
    };

    const check = async () => {
      try {
        await fetchSurvey(meetingId);
        if (cancelled) return;
        setCompleted(true);
        setChecking(false);
        clearPoll();
      } catch (err) {
        if (cancelled) return;
        if (isSurveyMissing(err)) {
          setCompleted(false);
          setChecking(false);
          return;
        }
        setChecking(false);
      }
    };

    const checkIfVisible = () => {
      // 완료 확인 후엔 clearPoll로 intervalRef가 비므로 탭 전환에도 더 호출하지 않는다
      if (intervalRef.current && document.visibilityState === 'visible') check();
    };

    check();
    intervalRef.current = setInterval(checkIfVisible, POLL_INTERVAL_MS);
    document.addEventListener('visibilitychange', checkIfVisible);

    return () => {
      cancelled = true;
      clearPoll();
      document.removeEventListener('visibilitychange', checkIfVisible);
    };
  }, [meetingId, active]);

  return { completed, checking };
}
