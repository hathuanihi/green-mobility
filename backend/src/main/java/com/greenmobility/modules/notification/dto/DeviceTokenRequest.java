package com.greenmobility.modules.notification.dto;

import jakarta.validation.constraints.NotBlank;

public class DeviceTokenRequest {

    @NotBlank(message = "FCM token không được để trống")
    private String fcmToken;

    private String platform = "WEB"; // ANDROID, IOS, WEB
    private String deviceName;

    public DeviceTokenRequest() {}

    public String getFcmToken() { return fcmToken; }
    public void setFcmToken(String fcmToken) { this.fcmToken = fcmToken; }

    public String getPlatform() { return platform; }
    public void setPlatform(String platform) { this.platform = platform; }

    public String getDeviceName() { return deviceName; }
    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }
}
