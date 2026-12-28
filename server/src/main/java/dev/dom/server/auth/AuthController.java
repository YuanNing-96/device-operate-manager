package dev.dom.server.auth;

import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.time.ZoneId;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AuthService authService;

	public AuthController(AuthService authService) {
		this.authService = authService;
	}

	@GetMapping("/status")
	public Map<String, Object> status() {
		return Map.of(
			"setupRequired", authService.setupRequired(),
			"serverTime", Instant.now().toString(),
			"serverTimeZone", ZoneId.systemDefault().getId());
	}

	@PostMapping("/setup")
	public Map<String, Object> setup(@RequestBody SetupRequest request, HttpServletRequest http) {
		AuthService.AuthResult result = authService.setup(request.setupToken(), request.username(),
			request.password(), http.getRemoteAddr(), http.getHeader("User-Agent"));
		return Map.of("token", result.token(), "user", Map.of("id", result.userId(), "username", result.username()));
	}

	@PostMapping("/login")
	public Map<String, Object> login(@RequestBody LoginRequest request, HttpServletRequest http) {
		AuthService.AuthResult result = authService.login(request.username(), request.password(),
			request.totpCode(), request.clientType(), http.getRemoteAddr(), http.getHeader("User-Agent"));
		return Map.of("token", result.token(), "user", Map.of("id", result.userId(), "username", result.username()));
	}

	@PostMapping("/logout")
	public ResponseEntity<?> logout(Authentication authentication, HttpServletRequest http) {
		AuthPrincipal principal = requireHuman(authentication);
		authService.logout(principal.sessionId(), http.getRemoteAddr(), principal.name());
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/me")
	public Map<String, Object> me(Authentication authentication) {
		AuthPrincipal principal = requireHuman(authentication);
		return Map.of(
			"id", principal.id(),
			"username", principal.name(),
			"totpEnabled", authService.isTotpEnabled(principal.id()));
	}

	@PostMapping("/totp/setup")
	public AuthService.TotpSetup totpSetup(Authentication authentication, HttpServletRequest http) {
		AuthPrincipal principal = requireHuman(authentication);
		return authService.startTotpSetup(principal.id(), principal.name(), http.getRemoteAddr());
	}

	@PostMapping("/totp/confirm")
	public ResponseEntity<?> totpConfirm(@RequestBody TotpCodeRequest request, Authentication authentication,
			HttpServletRequest http) {
		AuthPrincipal principal = requireHuman(authentication);
		authService.confirmTotp(principal.id(), request.code(), http.getRemoteAddr());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/totp/disable")
	public ResponseEntity<?> totpDisable(@RequestBody TotpCodeRequest request, Authentication authentication,
			HttpServletRequest http) {
		AuthPrincipal principal = requireHuman(authentication);
		authService.disableTotp(principal.id(), request.code(), http.getRemoteAddr());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/password")
	public ResponseEntity<?> changePassword(@RequestBody PasswordChangeRequest request,
			Authentication authentication, HttpServletRequest http) {
		AuthPrincipal principal = requireHuman(authentication);
		authService.changePassword(principal.id(), request.currentPassword(), request.newPassword(),
			http.getRemoteAddr());
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/sessions")
	public List<AuthService.SessionView> sessions(Authentication authentication) {
		AuthPrincipal principal = requireHuman(authentication);
		return authService.listSessions(principal.id(), principal.sessionId());
	}

	@DeleteMapping("/sessions/{sessionId}")
	public ResponseEntity<?> revokeSession(@PathVariable UUID sessionId, Authentication authentication,
			HttpServletRequest http) {
		AuthPrincipal principal = requireHuman(authentication);
		authService.revokeSession(principal.id(), sessionId, principal.sessionId(), http.getRemoteAddr());
		return ResponseEntity.noContent().build();
	}

	@GetMapping("/login-history")
	public List<AuthService.LoginHistoryView> loginHistory(
			@RequestParam(defaultValue = "50") int limit, Authentication authentication) {
		AuthPrincipal principal = requireHuman(authentication);
		return authService.loginHistory(principal.id(), principal.name(), limit);
	}

	private AuthPrincipal requireHuman(Authentication authentication) {
		if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)
				|| principal.kind() != AuthPrincipal.Kind.HUMAN) {
			throw dev.dom.server.common.ApiException.unauthorized("unauthorized", "需要登录");
		}
		return principal;
	}

	public record SetupRequest(String setupToken, String username, String password) {
	}

	public record LoginRequest(String username, String password, String clientType, String totpCode) {
	}

	public record TotpCodeRequest(String code) {
	}

	public record PasswordChangeRequest(String currentPassword, String newPassword) {
	}
}
