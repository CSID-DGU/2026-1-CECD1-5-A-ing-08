package com.readb.dto.talk;

public record StartTalkRatioRequest(Mode leaderMode, Mode memberMode, boolean saveForFuture) {
    public enum Mode { REUSE, RECORD }
}
