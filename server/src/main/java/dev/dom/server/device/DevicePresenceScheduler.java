package dev.dom.server.device;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import dev.dom.server.config.DomProperties;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DevicePresenceScheduler {

	private final JdbcTemplate jdbc;
	private final DomProperties properties;

	public DevicePresenceScheduler(JdbcTemplate jdbc, DomProperties properties) {
		this.jdbc = jdbc;
		this.properties = properties;
	}

	@EventListener(ApplicationReadyEvent.class)
	public void markAllOfflineOnStartup() {
		jdbc.update("UPDATE devices SET status = 'offline', updated_at = ? WHERE status = 'online'",
			Timestamp.from(Instant.now()));
	}

	@Scheduled(fixedDelay = 15000)
	public void markStaleDevicesOffline() {
		Instant now = Instant.now();
		Instant threshold = now.minus(properties.getOfflineAfterSeconds(), ChronoUnit.SECONDS);
		jdbc.update("""
			UPDATE devices SET status = 'offline', updated_at = ?
			WHERE status = 'online' AND (last_heartbeat_at IS NULL OR last_heartbeat_at < ?)
			""", Timestamp.from(now), Timestamp.from(threshold));
	}
}
