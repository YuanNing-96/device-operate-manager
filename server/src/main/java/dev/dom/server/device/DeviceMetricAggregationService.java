package dev.dom.server.device;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps second-level samples only for the current window and rolls completed
 * minutes/hours/days up into fixed buckets. Every rollup stores average,
 * maximum, and sample count so the raw samples can safely be discarded.
 */
@Service
public class DeviceMetricAggregationService {

	private static final Logger log = LoggerFactory.getLogger(DeviceMetricAggregationService.class);

	private final JdbcTemplate jdbc;

	public DeviceMetricAggregationService(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Scheduled(fixedDelay = 30000)
	@Transactional
	public void aggregate() {
		Instant now = Instant.now();
		Instant minuteCutoff = now.truncatedTo(ChronoUnit.MINUTES);
		Instant hourCutoff = now.truncatedTo(ChronoUnit.HOURS);
		Instant dayCutoff = now.truncatedTo(ChronoUnit.DAYS);
		upsertMinutes(minuteCutoff);
		jdbc.update("DELETE FROM device_metrics WHERE collected_at < ?", Timestamp.from(minuteCutoff));
		upsertHours(hourCutoff);
		jdbc.update("""
			DELETE FROM device_metric_rollups
			WHERE bucket_kind = 'minute' AND bucket_start < ?
			""", Timestamp.from(hourCutoff));
		upsertDays(dayCutoff);
		jdbc.update("""
			DELETE FROM device_metric_rollups
			WHERE bucket_kind = 'hour' AND bucket_start < ?
			""", Timestamp.from(dayCutoff));
	}

	private void upsertMinutes(Instant cutoff) {
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO device_metric_rollups(device_id, bucket_kind, bucket_start, cpu_avg, cpu_max,
			  mem_avg, mem_max, disk_avg, disk_max, samples, created_at, updated_at)
			SELECT device_id, 'minute', DATE_FORMAT(collected_at, '%Y-%m-%d %H:%i:00'),
			  AVG(cpu_percent), MAX(cpu_percent), AVG(mem_percent), MAX(mem_percent),
			  AVG(disk_percent), MAX(disk_percent), COUNT(*), ?, ?
			FROM device_metrics
			WHERE collected_at < ?
			GROUP BY device_id, DATE_FORMAT(collected_at, '%Y-%m-%d %H:%i:00')
			ON DUPLICATE KEY UPDATE cpu_avg = VALUES(cpu_avg), cpu_max = VALUES(cpu_max),
			  mem_avg = VALUES(mem_avg), mem_max = VALUES(mem_max),
			  disk_avg = VALUES(disk_avg), disk_max = VALUES(disk_max),
			  samples = VALUES(samples), updated_at = VALUES(updated_at)
			""", Timestamp.from(now), Timestamp.from(now), Timestamp.from(cutoff));
	}

	private void upsertHours(Instant cutoff) {
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO device_metric_rollups(device_id, bucket_kind, bucket_start, cpu_avg, cpu_max,
			  mem_avg, mem_max, disk_avg, disk_max, samples, created_at, updated_at)
			SELECT device_id, 'hour', DATE_FORMAT(bucket_start, '%Y-%m-%d %H:00:00'),
			  SUM(cpu_avg * samples) / NULLIF(SUM(samples), 0), MAX(cpu_max),
			  SUM(mem_avg * samples) / NULLIF(SUM(samples), 0), MAX(mem_max),
			  SUM(disk_avg * samples) / NULLIF(SUM(samples), 0), MAX(disk_max),
			  SUM(samples), ?, ?
			FROM device_metric_rollups
			WHERE bucket_kind = 'minute' AND bucket_start < ?
			GROUP BY device_id, DATE_FORMAT(bucket_start, '%Y-%m-%d %H:00:00')
			ON DUPLICATE KEY UPDATE cpu_avg = VALUES(cpu_avg), cpu_max = VALUES(cpu_max),
			  mem_avg = VALUES(mem_avg), mem_max = VALUES(mem_max),
			  disk_avg = VALUES(disk_avg), disk_max = VALUES(disk_max),
			  samples = VALUES(samples), updated_at = VALUES(updated_at)
			""", Timestamp.from(now), Timestamp.from(now), Timestamp.from(cutoff));
	}

	private void upsertDays(Instant cutoff) {
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO device_metric_rollups(device_id, bucket_kind, bucket_start, cpu_avg, cpu_max,
			  mem_avg, mem_max, disk_avg, disk_max, samples, created_at, updated_at)
			SELECT device_id, 'day', DATE_FORMAT(bucket_start, '%Y-%m-%d 00:00:00'),
			  SUM(cpu_avg * samples) / NULLIF(SUM(samples), 0), MAX(cpu_max),
			  SUM(mem_avg * samples) / NULLIF(SUM(samples), 0), MAX(mem_max),
			  SUM(disk_avg * samples) / NULLIF(SUM(samples), 0), MAX(disk_max),
			  SUM(samples), ?, ?
			FROM device_metric_rollups
			WHERE bucket_kind = 'hour' AND bucket_start < ?
			GROUP BY device_id, DATE_FORMAT(bucket_start, '%Y-%m-%d 00:00:00')
			ON DUPLICATE KEY UPDATE cpu_avg = VALUES(cpu_avg), cpu_max = VALUES(cpu_max),
			  mem_avg = VALUES(mem_avg), mem_max = VALUES(mem_max),
			  disk_avg = VALUES(disk_avg), disk_max = VALUES(disk_max),
			  samples = VALUES(samples), updated_at = VALUES(updated_at)
			""", Timestamp.from(now), Timestamp.from(now), Timestamp.from(cutoff));
	}
}
