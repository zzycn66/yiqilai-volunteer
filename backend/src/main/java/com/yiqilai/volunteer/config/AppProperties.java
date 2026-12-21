package com.yiqilai.volunteer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.time.Duration;

@ConfigurationProperties(prefix = "app")
public class AppProperties {
    private String timeZone = "Asia/Shanghai";
    private Ai ai = new Ai();
    private Certificate certificate = new Certificate();
    private Storage storage = new Storage();
    private Security security = new Security();
    private Dev dev = new Dev();

    public static class Ai {
        private boolean enabled = false;
        private Duration pendingActionTtl = Duration.ofMinutes(10);
        private int maxToolCallsPerTurn = 6;
        private int historyTurns = 8;
        private int maxHistoryMessages = 16;
        private int maxToolResultItems = 5;
        private int maxOutputTokens = 1200;
        private int maxInputChars = 500;
        private int userMaxConcurrentChats = 1;
        private int userMaxChatsPerMinute = 10;
        private int userMaxChatsPerDay = 100;
        private int globalMaxConcurrent = 8;
        private int maxActiveSessions = 20;
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public Duration getPendingActionTtl() { return pendingActionTtl; }
        public void setPendingActionTtl(Duration pendingActionTtl) { this.pendingActionTtl = pendingActionTtl; }
        public int getMaxToolCallsPerTurn() { return maxToolCallsPerTurn; }
        public void setMaxToolCallsPerTurn(int v) { this.maxToolCallsPerTurn = v; }
        public int getHistoryTurns() { return historyTurns; }
        public void setHistoryTurns(int v) { this.historyTurns = v; }
        public int getMaxHistoryMessages() { return maxHistoryMessages; }
        public void setMaxHistoryMessages(int v) { this.maxHistoryMessages = v; }
        public int getMaxToolResultItems() { return maxToolResultItems; }
        public void setMaxToolResultItems(int v) { this.maxToolResultItems = v; }
        public int getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(int v) { this.maxOutputTokens = v; }
        public int getMaxInputChars() { return maxInputChars; }
        public void setMaxInputChars(int v) { this.maxInputChars = v; }
        public int getUserMaxConcurrentChats() { return userMaxConcurrentChats; }
        public void setUserMaxConcurrentChats(int v) { this.userMaxConcurrentChats = v; }
        public int getUserMaxChatsPerMinute() { return userMaxChatsPerMinute; }
        public void setUserMaxChatsPerMinute(int v) { this.userMaxChatsPerMinute = v; }
        public int getUserMaxChatsPerDay() { return userMaxChatsPerDay; }
        public void setUserMaxChatsPerDay(int v) { this.userMaxChatsPerDay = v; }
        public int getGlobalMaxConcurrent() { return globalMaxConcurrent; }
        public void setGlobalMaxConcurrent(int v) { this.globalMaxConcurrent = v; }
        public int getMaxActiveSessions() { return maxActiveSessions; }
        public void setMaxActiveSessions(int v) { this.maxActiveSessions = v; }
    }

    public static class Certificate {
        private int maxPeriodDays = 366;
        public int getMaxPeriodDays() { return maxPeriodDays; }
        public void setMaxPeriodDays(int v) { this.maxPeriodDays = v; }
    }

    public static class Storage {
        private String type = "local";
        private String localRoot = "./storage";
        public String getType() { return type; }
        public void setType(String type) { this.type = type; }
        public String getLocalRoot() { return localRoot; }
        public void setLocalRoot(String localRoot) { this.localRoot = localRoot; }
    }

    public static class Security {
        private String piiAesKey = "";
        private String piiBlindIndexKey = "";
        private Duration accessTokenTtl = Duration.ofMinutes(15);
        private Duration refreshTokenTtl = Duration.ofDays(7);
        private int loginMaxFailures = 5;
        private Duration loginLockDuration = Duration.ofMinutes(15);
        private String jwtPrivateKey = "";
        private String jwtPublicKey = "";
        private boolean cookieSecure = false;
        private String issuer = "yiqilai";
        public String getPiiAesKey() { return piiAesKey; }
        public void setPiiAesKey(String v) { this.piiAesKey = v; }
        public String getPiiBlindIndexKey() { return piiBlindIndexKey; }
        public void setPiiBlindIndexKey(String v) { this.piiBlindIndexKey = v; }
        public Duration getAccessTokenTtl() { return accessTokenTtl; }
        public void setAccessTokenTtl(Duration v) { this.accessTokenTtl = v; }
        public Duration getRefreshTokenTtl() { return refreshTokenTtl; }
        public void setRefreshTokenTtl(Duration v) { this.refreshTokenTtl = v; }
        public int getLoginMaxFailures() { return loginMaxFailures; }
        public void setLoginMaxFailures(int v) { this.loginMaxFailures = v; }
        public Duration getLoginLockDuration() { return loginLockDuration; }
        public void setLoginLockDuration(Duration v) { this.loginLockDuration = v; }
        public String getJwtPrivateKey() { return jwtPrivateKey; }
        public void setJwtPrivateKey(String v) { this.jwtPrivateKey = v; }
        public String getJwtPublicKey() { return jwtPublicKey; }
        public void setJwtPublicKey(String v) { this.jwtPublicKey = v; }
        public boolean isCookieSecure() { return cookieSecure; }
        public void setCookieSecure(boolean v) { this.cookieSecure = v; }
        public String getIssuer() { return issuer; }
        public void setIssuer(String v) { this.issuer = v; }
    }

    /** Local development conveniences only; disabled by default. */
    public static class Dev {
        private boolean demoSeed = false;
        private String seedPassword = "";
        public boolean isDemoSeed() { return demoSeed; }
        public void setDemoSeed(boolean v) { this.demoSeed = v; }
        public String getSeedPassword() { return seedPassword; }
        public void setSeedPassword(String v) { this.seedPassword = v; }
    }

    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public Ai getAi() { return ai; }
    public void setAi(Ai ai) { this.ai = ai; }
    public Certificate getCertificate() { return certificate; }
    public void setCertificate(Certificate certificate) { this.certificate = certificate; }
    public Storage getStorage() { return storage; }
    public void setStorage(Storage storage) { this.storage = storage; }
    public Security getSecurity() { return security; }
    public void setSecurity(Security security) { this.security = security; }
    public Dev getDev() { return dev; }
    public void setDev(Dev dev) { this.dev = dev; }
}
