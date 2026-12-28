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

	@Scheduled(fixedDelay = 1000)
	public void markStaleDevicesOffline() {
		Instant now = Instant.now();
		Instant offlineThreshold = now.minus(properties.getOfflineAfterSeconds(), ChronoUnit.SECONDS);
		Instant warningThreshold = now.minus(properties.getWarningAfterSeconds(), ChronoUnit.SECONDS);
		jdbc.update("""
			UPDATE devices
			SET status = CASE
				WHEN last_heartbeat_at IS NULL OR last_heartbeat_at < ? THEN 'offline'
				WHEN last_heartbeat_at < ? THEN 'warning'
				ELSE 'online'
				END,
			    updated_at = CASE
				WHEN status <> CASE
					WHEN last_heartbeat_at IS NULL OR last_heartbeat_at < ? THEN 'offline'
					WHEN last_heartbeat_at < ? THEN 'warning'
					ELSE 'online'
					END THEN ?
				ELSE updated_at
				END
			WHERE status <> CASE
				WHEN last_heartbeat_at IS NULL OR last_heartbeat_at < ? THEN 'offline'
				WHEN last_heartbeat_at < ? THEN 'warning'
				ELSE 'online'
				END
			""", Timestamp.from(offlineThreshold), Timestamp.from(warningThreshold),
			Timestamp.from(offlineThreshold), Timestamp.from(warningThreshold), Timestamp.from(now),
			Timestamp.from(offlineThreshold), Timestamp.from(warningThreshold));
	}
}
