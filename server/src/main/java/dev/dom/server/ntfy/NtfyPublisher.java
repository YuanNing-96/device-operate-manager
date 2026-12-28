package dev.dom.server.ntfy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import dev.dom.server.config.DomProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Publishes pending-approval notifications to the configured ntfy server.
 * Notifications are best-effort: a push failure never blocks the approval flow.
 */
@Service
public class NtfyPublisher {

	private static final Logger log = LoggerFactory.getLogger(NtfyPublisher.class);

	private static final int MAX_ATTEMPTS = 2;
	private static final Duration PUBLISH_CONNECT_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration PUBLISH_REQUEST_TIMEOUT = Duration.ofSeconds(5);
	private static final Duration WARMUP_CONNECT_TIMEOUT = Duration.ofSeconds(30);
	private static final Duration WARMUP_REQUEST_TIMEOUT = Duration.ofSeconds(60);
	private static final long RETRY_BACKOFF_MILLIS = 250;

	private final DomProperties properties;
	private final Gson gson;
	private final HttpClient http;

	public NtfyPublisher(DomProperties properties, Gson gson) {
		this.properties = properties;
		this.gson = gson;
		this.http = HttpClient.newBuilder().connectTimeout(PUBLISH_CONNECT_TIMEOUT).build();
	}

	/**
	 * Best-effort JVM/TLS/HttpClient warm-up. The warm-up client intentionally has its own
	 * generous timeouts: the first Java HTTPS handshake can take far longer than an approval
	 * notification should wait, especially on a loaded single-core host.
	 */
	@EventListener(ApplicationReadyEvent.class)
	public void warmUpOnStartup() {
		if (!enabled()) {
			return;
		}
		Thread thread = new Thread(this::warmUp, "ntfy-warmup");
		thread.setDaemon(true);
		thread.start();
	}

	void warmUp() {
		if (!enabled()) {
			return;
		}
		long started = System.nanoTime();
		String url = healthUrl();
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				HttpClient warmupClient = HttpClient.newBuilder()
					.connectTimeout(WARMUP_CONNECT_TIMEOUT)
					.build();
				HttpRequest request = HttpRequest.newBuilder(URI.create(url))
					.timeout(WARMUP_REQUEST_TIMEOUT)
					.GET()
					.build();
				HttpResponse<Void> response = warmupClient.send(request,
					HttpResponse.BodyHandlers.discarding());
				if (response.statusCode() / 100 == 2) {
					log.info("ntfy warm-up completed in {} ms (attempt {})", elapsedMillis(started), attempt);
					return;
				}
				log.warn("ntfy warm-up failed with HTTP {} (attempt {})", response.statusCode(), attempt);
				if (response.statusCode() / 100 == 4) {
					return;
				}
			} catch (InterruptedException caught) {
				Thread.currentThread().interrupt();
				log.warn("ntfy warm-up interrupted");
				return;
			} catch (Exception caught) {
				log.warn("ntfy warm-up failed (attempt {}): {}", attempt, caught.getClass().getSimpleName());
			}
			if (!sleepBeforeRetry()) {
				return;
			}
		}
		log.warn("ntfy warm-up failed after {} attempts", MAX_ATTEMPTS);
	}

	public void publishPendingApproval(UUID operationId, String deviceName, String capabilityKey,
			String capabilityName, String purpose, String requester) {
		if (!enabled()) {
			return;
		}
		StringBuilder message = new StringBuilder();
		message.append("设备 ").append(deviceName).append(" 请求执行 ")
			.append(capabilityName).append("（").append(capabilityKey).append("）");
		if (purpose != null && !purpose.isBlank()) {
			message.append("；用途：").append(purpose);
		}
		if (requester != null && !requester.isBlank()) {
			message.append("；申请人：").append(requester);
		}
		String title = "DOM 待审批";
		String click = clickUrl();
		publish(operationId, title, message.toString(), click);
	}

	private boolean enabled() {
		return !properties.getNtfyBaseUrl().isBlank()
			&& !properties.getNtfyPublishToken().isBlank()
			&& !properties.getNtfyTopic().isBlank();
	}

	private String clickUrl() {
		String publicUrl = properties.getPublicUrl();
		if (publicUrl.isBlank()) {
			return null;
		}
		String base = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
		return base + "/?tab=approval";
	}

	private String healthUrl() {
		String base = properties.getNtfyBaseUrl();
		String trimmed = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
		return trimmed + "/v1/health";
	}

	private long elapsedMillis(long started) {
		return (System.nanoTime() - started) / 1_000_000L;
	}

	private void publish(UUID operationId, String title, String message, String click) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			if (attempt > 1 && !sleepBeforeRetry()) {
				return;
			}
			try {
				HttpRequest request = publishRequest(title, message, click);
				HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
				int status = response.statusCode();
				if (status / 100 == 2) {
					log.debug("ntfy approval notification published for operation {}", operationId);
					return;
				}
				if (status / 100 == 4) {
					log.warn("ntfy approval notification failed for operation {}: HTTP {}", operationId, status);
					return;
				}
				log.warn("ntfy approval notification failed for operation {}: HTTP {} (attempt {}/{})", operationId,
					status, attempt, MAX_ATTEMPTS);
			} catch (InterruptedException caught) {
				Thread.currentThread().interrupt();
				log.warn("ntfy approval notification interrupted for operation {}", operationId);
				return;
			} catch (Exception caught) {
				log.warn("ntfy approval notification failed for operation {}: {} (attempt {}/{})", operationId,
					caught.getClass().getSimpleName(), attempt, MAX_ATTEMPTS);
			}
		}
		log.warn("ntfy approval notification failed for operation {} after {} attempts", operationId, MAX_ATTEMPTS);
	}

	private HttpRequest publishRequest(String title, String message, String click) {
		String base = properties.getNtfyBaseUrl();
		String url = (base.endsWith("/") ? base : base + "/");
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("topic", properties.getNtfyTopic());
		body.put("title", title);
		body.put("message", message);
		body.put("priority", 4);
		if (click != null && !click.isBlank()) {
			body.put("click", click);
		}
		return HttpRequest.newBuilder(URI.create(url))
			.timeout(PUBLISH_REQUEST_TIMEOUT)
			.header("Authorization", "Bearer " + properties.getNtfyPublishToken())
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8))
			.build();
	}

	private boolean sleepBeforeRetry() {
		try {
			Thread.sleep(RETRY_BACKOFF_MILLIS);
			return true;
		} catch (InterruptedException caught) {
			Thread.currentThread().interrupt();
			return false;
		}
	}
}
