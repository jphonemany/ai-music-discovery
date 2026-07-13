package com.aimusicdiscovery.backend.dto;

public record AuthStatusResponse(boolean authenticated, UserSummaryDto user) {
    public static AuthStatusResponse anonymous() {
        return new AuthStatusResponse(false, null);
    }

    public static AuthStatusResponse of(UserSummaryDto user) {
        return new AuthStatusResponse(true, user);
    }
}
