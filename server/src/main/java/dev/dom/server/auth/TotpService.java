package dev.dom.server.auth;

import org.springframework.stereotype.Service;

@Service
public class TotpService {

	private final TotpSecretCipher cipher;

	public TotpService(TotpSecretCipher cipher) {
		this.cipher = cipher;
	}

	public String generateSecret() {
		return TotpAlgorithm.generateSecret();
	}

	public boolean verify(String secret, String code) {
		return TotpAlgorithm.verify(secret, code);
	}

	public String otpauthUri(String username, String secret) {
		return TotpAlgorithm.otpauthUri(username, secret);
	}

	public String encrypt(String secret) {
		return cipher.encrypt(secret);
	}

	public String decrypt(String stored) {
		return cipher.decrypt(stored);
	}
}
