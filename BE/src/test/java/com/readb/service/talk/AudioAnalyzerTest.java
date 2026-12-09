package com.readb.service.talk;

import com.readb.domain.talk.ClassifiedSpeech;
import com.readb.domain.talk.SpeakerProfile;
import com.readb.domain.talk.UserVoiceProfile;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.*;

class AudioAnalyzerTest {
    private final AudioAnalyzer analyzer = new AudioAnalyzer();

    private byte[] tone(double amplitude, double hz, int durationMs) {
        int count = 16000 * durationMs / 1000;
        byte[] pcm = new byte[count * 2];
        for (int i = 0; i < count; i++) {
            short value = (short) (amplitude * Short.MAX_VALUE * Math.sin(2 * Math.PI * hz * i / 16000));
            pcm[i * 2] = (byte) value;
            pcm[i * 2 + 1] = (byte) (value >>> 8);
        }
        return pcm;
    }

    @Test
    void referenceNeedsAtLeastOneSecondOfSpeech() {
        assertThatThrownBy(() -> analyzer.extractProfile(new byte[16000 * 5 * 2]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void spectralFeaturesIgnoreLoudnessDifference() {
        SpeakerProfile leader = analyzer.extractProfile(tone(0.4, 180, 5000));
        SpeakerProfile member = analyzer.extractProfile(tone(0.4, 320, 5000));

        ClassifiedSpeech result = analyzer.classifyChunk(tone(0.08, 180, 3000), leader, member);

        assertThat(result.leaderMs()).isGreaterThan(2500);
        assertThat(result.memberMs()).isZero();
    }

    @Test
    void correctedFftPlacesToneNearOneKilohertz() {
        double[] signal = new double[512];
        for (int i = 0; i < 400; i++) {
            signal[i] = Math.sin(2 * Math.PI * 1000 * i / 16000)
                    * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / 399));
        }
        double[] power = VoiceFeatureAnalyzer.powerSpectrum(signal);
        int peak = 1;
        for (int i = 2; i < power.length; i++) if (power[i] > power[peak]) peak = i;
        assertThat(peak * 16000.0 / 512).isCloseTo(1000.0, within(32.0));
    }

    @Test
    void profileContainsThirtyTwoMeansAndVariances() {
        SpeakerProfile profile = analyzer.extractProfile(tone(0.4, 180, 5000));
        assertThat(profile.mean()).hasSize(32);
        assertThat(profile.variance()).hasSize(32);
        assertThat(Arrays.stream(profile.variance()).allMatch(v -> v >= 0 && Double.isFinite(v))).isTrue();
    }

    @Test
    void weightsDependOnBothMeetingSpeakersAndSumToThirtyTwo() {
        double[] a = new double[32], b = new double[32], c = new double[32];
        b[0] = 2;
        c[1] = 2;
        SpeakerProfile leader = new UserVoiceProfile(10L, new SpeakerProfile(a, new double[32], 5000)).toSpeakerProfile();
        SpeakerProfile firstMember = new UserVoiceProfile(20L, new SpeakerProfile(b, new double[32], 5000)).toSpeakerProfile();
        SpeakerProfile nextMember = new UserVoiceProfile(30L, new SpeakerProfile(c, new double[32], 5000)).toSpeakerProfile();
        double[] first = VoiceFeatureAnalyzer.weights(leader, firstMember);
        double[] second = VoiceFeatureAnalyzer.weights(leader, nextMember);
        assertThat(Arrays.stream(first).sum()).isCloseTo(32.0, within(1e-9));
        assertThat(first[0]).isGreaterThan(first[1]);
        assertThat(second[1]).isGreaterThan(second[0]);
    }

    @Test
    void shortReplyIsUnclassifiedRatherThanAssignedToLeader() {
        SpeakerProfile leader = analyzer.extractProfile(tone(0.4, 180, 5000));
        SpeakerProfile member = analyzer.extractProfile(tone(0.4, 320, 5000));

        ClassifiedSpeech result = analyzer.classifyChunk(tone(0.4, 320, 300), leader, member);

        assertThat(result.leaderMs()).isZero();
        assertThat(result.memberMs()).isZero();
        assertThat(result.unclassifiedMs()).isGreaterThan(0);
    }
}
