package com.readb.service.talk;

import com.readb.domain.talk.ClassifiedSpeech;
import com.readb.domain.talk.SpeakerProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Compares utterances by pair-weighted spectral shape, never by absolute loudness. */
final class VoiceFeatureAnalyzer {
    private static final int SAMPLE_RATE = 16000;
    private static final int ACTIVITY_SAMPLES = 800; // 50 ms
    private static final int FEATURE_SAMPLES = 400;  // 25 ms
    private static final int FEATURE_STEP = 160;     // 10 ms
    private static final int FFT_SIZE = 512;
    private static final int BANDS = 32;
    private static final double VAD_THRESHOLD = 0.01;
    private static final double[] MEL_CENTERS = melCenters();

    SpeakerProfile extractProfile(byte[] pcm) {
        short[] samples = decode(pcm);
        SpeakerProfile profile = features(samples, 0, samples.length);
        if (profile.speechMs() < 1000) {
            throw new IllegalArgumentException("기준 발화에 음성이 충분하지 않습니다.");
        }
        return profile;
    }

    ClassifiedSpeech classifyChunk(byte[] pcm, SpeakerProfile leader, SpeakerProfile member) {
        short[] samples = decode(pcm);
        boolean[] active = activity(samples);
        double[] weights = weights(leader, member);
        long leaderMs = 0, memberMs = 0, unclassifiedMs = 0;
        int start = -1, lastActive = -1;
        for (int frame = 0; frame <= active.length; frame++) {
            if (frame < active.length && active[frame]) {
                if (start < 0) start = frame;
                lastActive = frame;
            }
            if (start >= 0 && (frame == active.length || frame - lastActive > 3)) {
                long speechMs = activeDuration(active, start, lastActive + 1);
                if (speechMs < 600) {
                    unclassifiedMs += speechMs;
                } else {
                    SpeakerProfile candidate = features(samples, start * ACTIVITY_SAMPLES,
                            Math.min(samples.length, (lastActive + 1) * ACTIVITY_SAMPLES));
                    double leaderDistance = distance(candidate, leader, member, weights);
                    double memberDistance = distance(candidate, member, leader, weights);
                    double confidence = Math.abs(leaderDistance - memberDistance)
                            / Math.max(0.01, leaderDistance + memberDistance);
                    if (confidence < 0.05) unclassifiedMs += speechMs;
                    else if (leaderDistance < memberDistance) leaderMs += speechMs;
                    else memberMs += speechMs;
                }
                start = -1;
            }
        }
        return new ClassifiedSpeech(leaderMs, memberMs, unclassifiedMs);
    }

    private static short[] decode(byte[] pcm) {
        short[] samples = new short[pcm.length / 2];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (short) (((pcm[i * 2 + 1] & 0xff) << 8) | (pcm[i * 2] & 0xff));
        }
        return samples;
    }

    private static boolean[] activity(short[] samples) {
        boolean[] result = new boolean[samples.length / ACTIVITY_SAMPLES];
        for (int frame = 0; frame < result.length; frame++) {
            double sum = 0;
            int start = frame * ACTIVITY_SAMPLES;
            for (int i = 0; i < ACTIVITY_SAMPLES; i++) {
                double value = samples[start + i] / 32768.0;
                sum += value * value;
            }
            result[frame] = Math.sqrt(sum / ACTIVITY_SAMPLES) >= VAD_THRESHOLD;
        }
        return result;
    }

    private static long activeDuration(boolean[] active, int start, int end) {
        long ms = 0;
        for (int i = start; i < end; i++) if (active[i]) ms += 50;
        return ms;
    }

    private static SpeakerProfile features(short[] samples, int start, int end) {
        double[] mean = new double[BANDS];
        List<double[]> frames = new ArrayList<>();
        int count = 0;
        for (int offset = start; offset + FEATURE_SAMPLES <= end; offset += FEATURE_STEP) {
            double[] signal = new double[FFT_SIZE];
            double energy = 0;
            for (int i = 0; i < FEATURE_SAMPLES; i++) {
                double value = samples[offset + i] / 32768.0;
                energy += value * value;
                signal[i] = value * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (FEATURE_SAMPLES - 1)));
            }
            if (Math.sqrt(energy / FEATURE_SAMPLES) < VAD_THRESHOLD) continue;
            double[] power = powerSpectrum(signal);
            double total = Arrays.stream(power).sum() + 1e-12;
            double[] bands = new double[BANDS];
            for (int band = 0; band < BANDS; band++) {
                double value = 0;
                for (int bin = 1; bin < power.length; bin++) {
                    double hz = bin * (double) SAMPLE_RATE / FFT_SIZE;
                    value += power[bin] * triangle(hz, MEL_CENTERS[band],
                            MEL_CENTERS[band + 1], MEL_CENTERS[band + 2]);
                }
                bands[band] = Math.log((value + 1e-9) / total);
                mean[band] += bands[band];
            }
            frames.add(bands);
            count++;
        }
        if (count == 0) return new SpeakerProfile(mean, new double[BANDS], 0);
        for (int i = 0; i < BANDS; i++) mean[i] /= count;
        double[] variance = new double[BANDS];
        for (double[] frame : frames) {
            for (int i = 0; i < BANDS; i++) {
                double delta = frame[i] - mean[i];
                variance[i] += delta * delta / count;
            }
        }
        boolean[] active = activity(Arrays.copyOfRange(samples, start, end));
        return new SpeakerProfile(mean, variance, activeDuration(active, 0, active.length));
    }

    static double[] weights(SpeakerProfile leader, SpeakerProfile member) {
        double[] a = leader.mean(), b = member.mean();
        double[] av = leader.variance(), bv = member.variance();
        double[] weights = new double[BANDS];
        double sum = 0;
        for (int i = 0; i < BANDS; i++) {
            double difference = a[i] - b[i];
            weights[i] = difference * difference / (av[i] + bv[i] + 0.25);
            sum += weights[i];
        }
        double average = sum / BANDS;
        sum = 0;
        for (int i = 0; i < BANDS; i++) {
            weights[i] = Math.max(0.25, Math.min(4.0, weights[i] / Math.max(average, 1e-9)));
            sum += weights[i];
        }
        for (int i = 0; i < BANDS; i++) weights[i] *= BANDS / sum;
        return weights;
    }

    private static double distance(SpeakerProfile candidate, SpeakerProfile reference, SpeakerProfile other, double[] weights) {
        double[] c = candidate.mean();
        double[] r = reference.mean();
        double[] o = other.mean();
        double difference = 0, separation = 0;
        for (int i = 0; i < BANDS; i++) {
            double delta = c[i] - r[i], between = r[i] - o[i];
            difference += weights[i] * delta * delta;
            separation += weights[i] * between * between;
        }
        return Math.sqrt(difference / BANDS)
                / Math.max(0.6, Math.sqrt(separation / BANDS));
    }

    static double[] powerSpectrum(double[] signal) {
        double[] real = Arrays.copyOf(signal, FFT_SIZE);
        double[] imag = new double[FFT_SIZE];
        for (int i = 1, j = 0; i < FFT_SIZE; i++) {
            int bit = FFT_SIZE >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double temp = real[i]; real[i] = real[j]; real[j] = temp;
            }
        }
        for (int length = 2; length <= FFT_SIZE; length <<= 1) {
            double angle = -2 * Math.PI / length;
            for (int offset = 0; offset < FFT_SIZE; offset += length) {
                for (int j = 0; j < length / 2; j++) {
                    double cos = Math.cos(angle * j), sin = Math.sin(angle * j);
                    int left = offset + j, right = left + length / 2;
                    double tr = real[right] * cos - imag[right] * sin;
                    double ti = real[right] * sin + imag[right] * cos;
                    real[right] = real[left] - tr;
                    imag[right] = imag[left] - ti;
                    real[left] += tr;
                    imag[left] += ti;
                }
            }
        }
        double[] power = new double[FFT_SIZE / 2 + 1];
        for (int i = 0; i < power.length; i++) power[i] = real[i] * real[i] + imag[i] * imag[i];
        return power;
    }

    private static double[] melCenters() {
        double[] centers = new double[BANDS + 2];
        double maxMel = 2595 * Math.log10(1 + 6500.0 / 700);
        for (int i = 0; i < centers.length; i++) {
            double mel = maxMel * i / (centers.length - 1);
            centers[i] = 700 * (Math.pow(10, mel / 2595) - 1);
        }
        return centers;
    }

    private static double triangle(double hz, double left, double center, double right) {
        if (hz <= left || hz >= right) return 0;
        return hz < center ? (hz - left) / (center - left) : (right - hz) / (right - center);
    }
}
