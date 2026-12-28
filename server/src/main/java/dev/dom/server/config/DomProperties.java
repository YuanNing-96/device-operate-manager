package dev.dom.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "dom")
public class DomProperties {

	private int protocolVersion = 1;
	private String setupTokenFile = "./data/setup-token";
	private long humanSessionTtlMinutes = 720;
	private long pairingCodeTtlSeconds = 600;
	private long approvalWindowSeconds = 600;
	private long offlineAfterSeconds = 10;
	private long warningAfterSeconds = 5;
	private String signingKeyDir = "./data/signing";
	private long permitTtlSeconds = 300;
	private int sessionLimitWeb = 1;
	private int sessionLimitPhone = 1;
	private int sessionLimitDesktop = 1;
	private String totpKeyFile = "./data/totp.key";
	private String ntfyBaseUrl = "";
	private String ntfyTopic = "dom-approvals";
	private String ntfyPublishToken = "";
	private String publicUrl = "";

	public int getProtocolVersion() {
		return protocolVersion;
	}

	public void setProtocolVersion(int protocolVersion) {
		this.protocolVersion = protocolVersion;
	}

	public String getSetupTokenFile() {
		return setupTokenFile;
	}

	public void setSetupTokenFile(String setupTokenFile) {
		this.setupTokenFile = setupTokenFile;
	}

	public long getHumanSessionTtlMinutes() {
		return humanSessionTtlMinutes;
	}

	public void setHumanSessionTtlMinutes(long humanSessionTtlMinutes) {
		this.humanSessionTtlMinutes = humanSessionTtlMinutes;
	}

	public long getPairingCodeTtlSeconds() {
		return pairingCodeTtlSeconds;
	}

	public void setPairingCodeTtlSeconds(long pairingCodeTtlSeconds) {
		this.pairingCodeTtlSeconds = pairingCodeTtlSeconds;
	}

	public long getApprovalWindowSeconds() {
		return approvalWindowSeconds;
	}

	public void setApprovalWindowSeconds(long approvalWindowSeconds) {
		this.approvalWindowSeconds = approvalWindowSeconds;
	}

	public long getOfflineAfterSeconds() {
		return offlineAfterSeconds;
	}

	public void setOfflineAfterSeconds(long offlineAfterSeconds) {
		this.offlineAfterSeconds = offlineAfterSeconds;
	}

	public long getWarningAfterSeconds() {
		return warningAfterSeconds;
	}

	public void setWarningAfterSeconds(long warningAfterSeconds) {
		this.warningAfterSeconds = warningAfterSeconds;
	}

	public String getSigningKeyDir() {
		return signingKeyDir;
	}

	public void setSigningKeyDir(String signingKeyDir) {
		this.signingKeyDir = signingKeyDir;
	}

	public long getPermitTtlSeconds() {
		return permitTtlSeconds;
	}

	public void setPermitTtlSeconds(long permitTtlSeconds) {
		this.permitTtlSeconds = permitTtlSeconds;
	}

	public int getSessionLimitWeb() {
		return sessionLimitWeb;
	}

	public void setSessionLimitWeb(int sessionLimitWeb) {
		this.sessionLimitWeb = Math.max(0, sessionLimitWeb);
	}

	public int getSessionLimitPhone() {
		return sessionLimitPhone;
	}

	public void setSessionLimitPhone(int sessionLimitPhone) {
		this.sessionLimitPhone = Math.max(0, sessionLimitPhone);
	}

	public int getSessionLimitDesktop() {
		return sessionLimitDesktop;
	}

	public void setSessionLimitDesktop(int sessionLimitDesktop) {
		this.sessionLimitDesktop = Math.max(0, sessionLimitDesktop);
	}

	public int sessionLimitFor(String clientType) {
		return switch (clientType) {
			case "web" -> sessionLimitWeb;
			case "phone" -> sessionLimitPhone;
			case "desktop" -> sessionLimitDesktop;
			default -> 1;
		};
	}

	public String getTotpKeyFile() {
		return totpKeyFile;
	}

	public void setTotpKeyFile(String totpKeyFile) {
		this.totpKeyFile = totpKeyFile;
	}

	public String getNtfyBaseUrl() {
		return ntfyBaseUrl;
	}

	public void setNtfyBaseUrl(String ntfyBaseUrl) {
		this.ntfyBaseUrl = ntfyBaseUrl == null ? "" : ntfyBaseUrl.trim();
	}

	public String getNtfyTopic() {
		return ntfyTopic;
	}

	public void setNtfyTopic(String ntfyTopic) {
		this.ntfyTopic = ntfyTopic == null || ntfyTopic.isBlank() ? "dom-approvals" : ntfyTopic.trim();
	}

	public String getNtfyPublishToken() {
		return ntfyPublishToken;
	}

	public void setNtfyPublishToken(String ntfyPublishToken) {
		this.ntfyPublishToken = ntfyPublishToken == null ? "" : ntfyPublishToken.trim();
	}

	public String getPublicUrl() {
		return publicUrl;
	}

	public void setPublicUrl(String publicUrl) {
		this.publicUrl = publicUrl == null ? "" : publicUrl.trim();
	}
}
