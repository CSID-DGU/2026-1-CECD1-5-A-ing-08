package com.readb.controller;

import com.readb.common.response.ApiResponse;
import com.readb.service.talk.TalkRatioService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/voice-profile")
@RequiredArgsConstructor
public class VoiceProfileController {
    private final TalkRatioService talkRatioService;

    @GetMapping
    public ApiResponse<Boolean> status(@AuthenticationPrincipal Long userId) {
        return ApiResponse.ok(talkRatioService.hasProfile(userId));
    }

    @DeleteMapping
    public ApiResponse<Void> delete(@AuthenticationPrincipal Long userId) {
        talkRatioService.deleteProfile(userId);
        return ApiResponse.ok();
    }
}
