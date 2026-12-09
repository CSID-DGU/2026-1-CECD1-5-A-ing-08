package com.readb.domain.talk;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.Arrays;

@Entity
@Table(name = "user_voice_profiles")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserVoiceProfile {
    public static final int FEATURE_VERSION = 2;

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "spectral_shape", nullable = false, columnDefinition = "text")
    private String spectralShape;

    @Column(name = "spectral_variance", columnDefinition = "text")
    private String spectralVariance;

    @Column(name = "log_pitch")
    private Double logPitch;

    @Column(name = "speech_ms", nullable = false)
    private long speechMs;

    @Column(name = "feature_version", nullable = false)
    private int featureVersion;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public UserVoiceProfile(Long userId, SpeakerProfile profile) {
        this.userId = userId;
        replace(profile);
    }

    public void replace(SpeakerProfile profile) {
        spectralShape = Arrays.toString(profile.mean());
        spectralVariance = Arrays.toString(profile.variance());
        logPitch = null;
        speechMs = profile.speechMs();
        featureVersion = FEATURE_VERSION;
    }

    public boolean isUsable() {
        return featureVersion == FEATURE_VERSION && spectralVariance != null;
    }

    public SpeakerProfile toSpeakerProfile() {
        if (!isUsable()) throw new IllegalStateException("Voice profile requires re-registration");
        return new SpeakerProfile(parseBands(spectralShape), parseBands(spectralVariance), speechMs);
    }

    private static double[] parseBands(String stored) {
        String[] parts = stored.substring(1, stored.length() - 1).split(", ");
        if (parts.length != 32) throw new IllegalStateException("Invalid voice feature length");
        double[] values = new double[parts.length];
        for (int i = 0; i < parts.length; i++) values[i] = Double.parseDouble(parts[i]);
        return values;
    }
}
