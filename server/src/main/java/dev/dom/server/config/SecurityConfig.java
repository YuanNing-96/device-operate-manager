package dev.dom.server.config;

import dev.dom.server.auth.AuthService;
import dev.dom.server.auth.TokenAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http, AuthService authService) throws Exception {
		TokenAuthenticationFilter tokenFilter = new TokenAuthenticationFilter(authService);
		http
			.csrf(AbstractHttpConfigurer::disable)
			.cors(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth
				.requestMatchers(HttpMethod.GET, "/healthz").permitAll()
				.requestMatchers(HttpMethod.GET, "/api/signing/public-key").permitAll()
				.requestMatchers("/api/auth/status", "/api/auth/setup", "/api/auth/login",
					"/api/agent/enroll", "/api/agent/updates/**", "/actuator/health",
					"/ws/agent", "/ws/events").permitAll()
				.requestMatchers("/api/dsh/**").hasAuthority("DSH")
				.requestMatchers("/api/realtime/**").hasAuthority("HUMAN")
				.requestMatchers("/api/devices/**",
					"/api/capabilities/**", "/api/device-groups/**",
					"/api/operations/**", "/api/consents/**",
					"/api/resources/**",
					"/api/agent-updates/**",
					"/api/dsh-tokens/**", "/api/pairing-codes/**", "/api/auth/me",
					"/api/auth/logout", "/api/auth/sessions", "/api/auth/sessions/**",
					"/api/auth/login-history", "/api/auth/totp/**", "/api/auth/password",
					"/api/audit/**").hasAuthority("HUMAN")
				.anyRequest().authenticated())
			.exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, authException) -> {
				response.setStatus(401);
				response.setContentType("application/json;charset=UTF-8");
				response.getWriter().write("{\"error\":\"unauthorized\",\"message\":\"需要登录\"}");
			}))
			.addFilterBefore(tokenFilter, UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}
}
