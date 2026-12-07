import { useEffect, useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import axios from 'axios';
import PageLayout from '@/components/layout/PageLayout';
import Button from '@/components/ui/Button';
import Input from '@/components/ui/Input';
import { useMe } from '@/features/auth/useMe';
import { useAuthStore } from '@/stores/authStore';
import { changePassword, deleteProfileImage, updateProfile, uploadProfileImage } from '@/api/user';
import UserAvatar from '@/features/user/UserAvatar';
import { bumpProfileImage, useProfileImage } from '@/features/user/useProfileImage';
import { resizeProfileImage } from '@/utils/resizeImage';
import apiClient from '@/api/client';

// 회원가입(SignupRequest)과 같은 규칙
const PASSWORD_RULE = /^(?=.*[A-Za-z])(?=.*\d)(?=.*[@$!%*#?&])[A-Za-z\d@$!%*#?&]{8,}$/;

function serverMessage(err: unknown, fallback: string) {
  if (axios.isAxiosError(err)) {
    const msg = (err.response?.data as { message?: string } | undefined)?.message;
    if (msg) return msg;
  }
  return fallback;
}

function Field({ label, hint, children }: { label: string; hint?: string; children: React.ReactNode }) {
  return (
    <div>
      <label className="mb-1 block text-xs font-medium text-gray-500">{label}</label>
      {children}
      {hint && <p className="mt-1 text-[11px] text-gray-400">{hint}</p>}
    </div>
  );
}

function ProfileSection() {
  const user = useMe();
  const token = useAuthStore((s) => s.token);
  const setAuth = useAuthStore((s) => s.setAuth);

  const [name, setName] = useState('');
  const [jobTitle, setJobTitle] = useState('');
  const [bio, setBio] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    if (!user) return;
    setName(user.name);
    setJobTitle(user.jobTitle ?? '');
    setBio(user.bio ?? '');
  }, [user]);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const trimmedName = name.trim();
    if (trimmedName.length < 2 || trimmedName.length > 20) {
      setError('이름은 2~20자로 입력해주세요.');
      return;
    }
    setSaving(true);
    setError(null);
    setSaved(false);
    try {
      // 빈 값은 그대로 보내 서버에서 지우도록 한다.
      const updated = await updateProfile(trimmedName, jobTitle.trim(), bio.trim());
      setAuth(updated, token ?? '');
      setSaved(true);
    } catch (err) {
      setError(serverMessage(err, '저장에 실패했습니다. 다시 시도해주세요.'));
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="rounded-xl border border-gray-200 p-5">
      <h2 className="text-base font-semibold text-gray-900">프로필</h2>
      <p className="mt-0.5 text-xs text-gray-400">팀원에게 보이는 내 정보입니다.</p>
      <form onSubmit={handleSubmit} className="mt-4 flex flex-col gap-3">
        <Field label="이메일">
          <Input value={user?.email ?? ''} disabled className="bg-gray-50 text-gray-500" />
        </Field>
        <Field label="이름">
          <Input value={name} onChange={(e) => { setName(e.target.value); setSaved(false); }} maxLength={20} />
        </Field>
        <Field label="직책" hint="예) 백엔드 개발자, 프로덕트 디자이너">
          <Input value={jobTitle} onChange={(e) => { setJobTitle(e.target.value); setSaved(false); }} maxLength={50} />
        </Field>
        <Field label="한 줄 소개" hint={`${bio.length}/100`}>
          <Input
            value={bio}
            onChange={(e) => { setBio(e.target.value); setSaved(false); }}
            maxLength={100}
            placeholder="나를 한 줄로 소개해주세요"
          />
        </Field>
        {error && <p className="text-xs text-red-500">{error}</p>}
        {saved && <p className="text-xs text-green-600">저장했습니다.</p>}
        <div className="flex justify-end">
          <Button type="submit" disabled={saving || !user}>{saving ? '저장 중...' : '저장'}</Button>
        </div>
      </form>
    </section>
  );
}

function ProfileImageSection() {
  const user = useMe();
  const currentUrl = useProfileImage(user?.id);
  const inputRef = useRef<HTMLInputElement>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleFile(e: ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    e.target.value = ''; // 같은 파일을 다시 골라도 change가 일어나도록
    if (!file || !user) return;
    setBusy(true);
    setError(null);
    try {
      const resized = await resizeProfileImage(file);
      await uploadProfileImage(resized);
      bumpProfileImage(user.id);
    } catch (err) {
      setError(err instanceof Error && !axios.isAxiosError(err)
        ? err.message
        : serverMessage(err, '이미지를 올리지 못했습니다. 다시 시도해주세요.'));
    } finally {
      setBusy(false);
    }
  }

  async function handleDelete() {
    if (!user) return;
    setBusy(true);
    setError(null);
    try {
      await deleteProfileImage();
      bumpProfileImage(user.id);
    } catch (err) {
      setError(serverMessage(err, '이미지를 삭제하지 못했습니다. 다시 시도해주세요.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="rounded-xl border border-gray-200 p-5">
      <h2 className="text-base font-semibold text-gray-900">프로필 이미지</h2>
      <div className="mt-4 flex items-center gap-5">
        <UserAvatar userId={user?.id} name={user?.name} className="h-24 w-24 bg-emerald-500 text-3xl" />
        <div className="flex flex-col gap-2">
          <div className="flex gap-2">
            <Button type="button" size="sm" disabled={busy || !user} onClick={() => inputRef.current?.click()}>
              {busy ? '처리 중...' : '사진 변경'}
            </Button>
            {currentUrl && (
              <Button type="button" size="sm" variant="secondary" disabled={busy} onClick={handleDelete}>
                삭제
              </Button>
            )}
          </div>
          <p className="text-[11px] text-gray-400">JPG·PNG·WebP. 가운데를 정사각형으로 잘라 256×256으로 저장해요.</p>
          {error && <p className="text-xs text-red-500">{error}</p>}
        </div>
        <input
          ref={inputRef}
          type="file"
          accept="image/png,image/jpeg,image/webp"
          className="hidden"
          onChange={handleFile}
        />
      </div>
    </section>
  );
}

function PasswordSection() {
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setDone(false);
    if (!current) { setError('현재 비밀번호를 입력해주세요.'); return; }
    if (!PASSWORD_RULE.test(next)) { setError('비밀번호는 8자 이상, 영문·숫자·특수문자를 포함해야 합니다.'); return; }
    if (next !== confirm) { setError('새 비밀번호가 서로 일치하지 않습니다.'); return; }
    setSaving(true);
    setError(null);
    try {
      await changePassword(current, next);
      setCurrent('');
      setNext('');
      setConfirm('');
      setDone(true);
    } catch (err) {
      setError(serverMessage(err, '비밀번호 변경에 실패했습니다. 다시 시도해주세요.'));
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="rounded-xl border border-gray-200 p-5">
      <h2 className="text-base font-semibold text-gray-900">비밀번호 변경</h2>
      <form onSubmit={handleSubmit} className="mt-4 flex flex-col gap-3">
        <Field label="현재 비밀번호">
          <Input type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} />
        </Field>
        <Field label="새 비밀번호" hint="8자 이상, 영문·숫자·특수문자(@$!%*#?&) 포함">
          <Input type="password" autoComplete="new-password" value={next} onChange={(e) => setNext(e.target.value)} />
        </Field>
        <Field label="새 비밀번호 확인">
          <Input type="password" autoComplete="new-password" value={confirm} onChange={(e) => setConfirm(e.target.value)} />
        </Field>
        {error && <p className="text-xs text-red-500">{error}</p>}
        {done && <p className="text-xs text-green-600">비밀번호를 변경했습니다.</p>}
        <div className="flex justify-end">
          <Button type="submit" disabled={saving}>{saving ? '변경 중...' : '비밀번호 변경'}</Button>
        </div>
      </form>
    </section>
  );
}

export default function SettingsPage() {
  return (
    <PageLayout>
      <div className="mx-auto max-w-[640px] p-6">
        <h1 className="text-xl font-bold text-gray-900">설정</h1>
        <p className="mt-1 text-sm text-gray-500">내 프로필과 계정 정보를 관리합니다.</p>
        <div className="mt-5 flex flex-col gap-4">
          <ProfileImageSection />
          <ProfileSection />
          <PasswordSection />
          <VoiceProfileSection />
        </div>
      </div>
    </PageLayout>
  );
}

function VoiceProfileSection() {
  const [registered, setRegistered] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    apiClient.get<{ data: boolean }>('/api/v1/users/me/voice-profile')
      .then(({ data }) => setRegistered(data.data))
      .catch(() => setError('기준 음성 상태를 확인하지 못했습니다.'));
  }, []);

  const remove = async () => {
    if (!window.confirm('저장된 기준 음성을 삭제하시겠습니까? 다음 미팅에서 다시 등록해야 합니다.')) return;
    setBusy(true);
    setError(null);
    try {
      await apiClient.delete('/api/v1/users/me/voice-profile');
      setRegistered(false);
    } catch {
      setError('기준 음성을 삭제하지 못했습니다. 다시 시도해 주세요.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="rounded-xl border border-gray-200 bg-white p-5">
      <h2 className="font-semibold text-gray-900">기준 음성</h2>
      <p className="mt-2 text-sm text-gray-500">등록과 재등록은 미팅 시작 화면에서 할 수 있습니다.</p>
      <p className="mt-2 text-sm">{registered === null ? '상태 확인 중' : registered ? '등록됨' : '미등록'}</p>
      {registered && <button type="button" onClick={remove} disabled={busy}
        className="mt-3 rounded-lg border border-red-200 px-3 py-2 text-sm text-red-600 hover:bg-red-50 disabled:opacity-50">
        {busy ? '삭제 중...' : '저장된 기준 음성 삭제'}
      </button>}
      {error && <p role="alert" className="mt-2 text-sm text-red-600">{error}</p>}
    </section>
  );
}
