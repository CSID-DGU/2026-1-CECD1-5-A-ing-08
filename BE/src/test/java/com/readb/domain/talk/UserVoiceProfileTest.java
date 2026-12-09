package com.readb.domain.talk;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class UserVoiceProfileTest {
    @Test
    void restoresThirtyTwoMeansAndVariancesForNextMeeting() {
        double[] mean = new double[32], variance = new double[32];
        for (int i = 0; i < 32; i++) {
            mean[i] = -i / 10.0;
            variance[i] = i / 100.0;
        }
        UserVoiceProfile saved = new UserVoiceProfile(10L, new SpeakerProfile(mean, variance, 5000));

        assertThat(saved.isUsable()).isTrue();
        assertThat(saved.getFeatureVersion()).isEqualTo(2);
        assertThat(saved.toSpeakerProfile().mean()).containsExactly(mean);
        assertThat(saved.toSpeakerProfile().variance()).containsExactly(variance);
    }
}
