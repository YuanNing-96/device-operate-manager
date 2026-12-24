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
	private long offlineAfterSeconds = 45;
	private String signingKeyDir = "./data/signing";
	private long permitTtlSeconds = 300;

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
}
