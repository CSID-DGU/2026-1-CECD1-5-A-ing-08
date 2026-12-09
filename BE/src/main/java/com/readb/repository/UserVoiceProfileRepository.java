package com.readb.repository;

import com.readb.domain.talk.UserVoiceProfile;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserVoiceProfileRepository extends JpaRepository<UserVoiceProfile, Long> {
}
