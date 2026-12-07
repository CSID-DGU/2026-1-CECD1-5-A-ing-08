package com.readb.domain.talk;

import java.util.Arrays;

/** Per-band speech statistics; absolute loudness is deliberately excluded. */
public record SpeakerProfile(double[] mean, double[] variance, long speechMs) {
    public SpeakerProfile {
        if (mean == null || variance == null || mean.length != 32 || variance.length != 32) {
            throw new IllegalArgumentException("Voice profile requires 32 means and variances");
        }
        mean = Arrays.copyOf(mean, mean.length);
        variance = Arrays.copyOf(variance, variance.length);
    }

    @Override
    public double[] mean() {
        return Arrays.copyOf(mean, mean.length);
    }

    @Override
    public double[] variance() {
        return Arrays.copyOf(variance, variance.length);
    }
}
