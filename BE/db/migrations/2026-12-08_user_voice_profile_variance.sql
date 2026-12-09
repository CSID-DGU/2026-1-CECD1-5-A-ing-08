ALTER TABLE public.user_voice_profiles
ADD COLUMN IF NOT EXISTS spectral_variance TEXT;
