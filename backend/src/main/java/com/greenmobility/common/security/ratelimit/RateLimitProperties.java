package com.greenmobility.common.security.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "green-mobility.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;
    private int authMaxPerMinute = 20;
    private int shareMaxPerMinute = 60;
    private int copilotMaxPerMinute = 30;
    private int windowSeconds = 60;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getAuthMaxPerMinute() {
        return authMaxPerMinute;
    }

    public void setAuthMaxPerMinute(int authMaxPerMinute) {
        this.authMaxPerMinute = authMaxPerMinute;
    }

    public int getShareMaxPerMinute() {
        return shareMaxPerMinute;
    }

    public void setShareMaxPerMinute(int shareMaxPerMinute) {
        this.shareMaxPerMinute = shareMaxPerMinute;
    }

    public int getCopilotMaxPerMinute() {
        return copilotMaxPerMinute;
    }

    public void setCopilotMaxPerMinute(int copilotMaxPerMinute) {
        this.copilotMaxPerMinute = copilotMaxPerMinute;
    }

    public int getWindowSeconds() {
        return windowSeconds;
    }

    public void setWindowSeconds(int windowSeconds) {
        this.windowSeconds = windowSeconds;
    }
}
