CREATE TABLE IF NOT EXISTS public.user_voice_profiles (
    user_id         BIGINT PRIMARY KEY REFERENCES public.users (id) ON DELETE CASCADE,
    spectral_shape  TEXT NOT NULL,
    log_pitch       DOUBLE PRECISION,
    speech_ms       BIGINT NOT NULL,
    feature_version INTEGER NOT NULL,
    updated_at      TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE public.user_voice_profiles ENABLE ROW LEVEL SECURITY;
