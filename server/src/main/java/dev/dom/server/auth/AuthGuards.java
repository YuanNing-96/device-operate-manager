package dev.dom.server.auth;

import dev.dom.server.common.ApiException;
import org.springframework.security.core.Authentication;

public final class AuthGuards {

	private AuthGuards() {
	}

	public static AuthPrincipal human(Authentication authentication) {
		return require(authentication, AuthPrincipal.Kind.HUMAN);
	}

	public static AuthPrincipal machine(Authentication authentication) {
		return require(authentication, AuthPrincipal.Kind.MACHINE);
	}

	private static AuthPrincipal require(Authentication authentication, AuthPrincipal.Kind kind) {
		if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)
				|| principal.kind() != kind) {
			throw ApiException.unauthorized("unauthorized", "当前身份无权访问");
		}
		return principal;
	}
}
