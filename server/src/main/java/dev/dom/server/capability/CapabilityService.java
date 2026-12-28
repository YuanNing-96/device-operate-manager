package dev.dom.server.capability;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import dev.dom.server.agent.AgentConnectionRegistry;
import dev.dom.server.audit.AuditService;
import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.common.ApiException;
import dev.dom.server.common.Versions;
import dev.dom.server.signing.CanonicalJson;
import dev.dom.server.signing.SigningPayloads;
import dev.dom.server.signing.SigningService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CapabilityService {

	private static final Pattern KEY_PATTERN = Pattern.compile("[a-z][a-z0-9._-]{0,63}");
	private static final Pattern VERSION_PATTERN = Pattern.compile("[0-9A-Za-z._-]{1,64}");
	private static final Pattern FILE_PATH_PATTERN =
		Pattern.compile("[A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)*");
	private static final int MAX_PACKAGE_FILES = 64;
	private static final int MAX_FILE_BYTES = 1024 * 1024;
	private static final long MAX_PACKAGE_BYTES = 8L * 1024 * 1024;
	private static final String VERSION_COLUMNS = """
		id, capability_key, version, source, query_mode, mutates_state, requires_sudo,
		manifest, manifest_canonical, package_sha512, signature, signing_key_id, status,
		published_at, created_at
		""";

	private final JdbcTemplate jdbc;
	private final Gson gson;
	private final AuditService audit;
	private final SigningService signingService;
	private final AgentConnectionRegistry registry;

	public CapabilityService(JdbcTemplate jdbc, Gson gson, AuditService audit,
			SigningService signingService, AgentConnectionRegistry registry) {
		this.jdbc = jdbc;
		this.gson = gson;
		this.audit = audit;
		this.signingService = signingService;
		this.registry = registry;
	}

	public record CapabilityVersionRequest(
		String key,
		String name,
		String summary,
		String version,
		String source,
		String queryMode,
		Boolean mutatesState,
		Boolean requiresSudo,
		Map<String, Object> manifest,
		List<PackageFileRequest> files) {
	}

	public record PackageFileRequest(String path, String contentBase64, Boolean executable) {
	}

	public record PackageFileView(String path, String sha512, long size, boolean executable) {
	}

	public record PackageFileContent(String path, String sha512, long size, boolean executable,
		String contentBase64) {
	}

	public record GroupRequest(String name, String description) {
	}

	public record GroupMemberRequest(UUID deviceId) {
	}

	public record CapabilityPolicyRequest(String effect, Map<String, Object> parameterPolicy) {
	}

	public record CapabilityVersionView(
		UUID id,
		String version,
		String source,
		String queryMode,
		boolean mutatesState,
		boolean requiresSudo,
		boolean sandbox,
		Map<String, Object> manifest,
		List<PackageFileView> files,
		String packageSha512,
		String signature,
		String signingKeyId,
		String status,
		Instant publishedAt,
		Instant createdAt) {
	}

	public record CapabilityPackageView(
		String key,
		String version,
		String source,
		String queryMode,
		boolean mutatesState,
		boolean requiresSudo,
		String manifest,
		String manifestSha512,
		String packageSha512,
		String signature,
		String signingKeyId,
		List<PackageFileContent> files) {
	}

	public record CapabilityView(
		String key,
		String name,
		String summary,
		List<CapabilityVersionView> versions) {
	}

	public record PolicyView(
		String capabilityKey,
		String effect,
		Map<String, Object> parameterPolicy,
		Instant updatedAt) {
	}

	public record GroupView(
		UUID id,
		String name,
		String description,
		List<UUID> deviceIds,
		List<PolicyView> capabilities,
		Instant createdAt,
		Instant updatedAt) {
	}

	public record EffectiveCapabilityView(
		String capabilityKey,
		String version,
		String source,
		String queryMode,
		boolean mutatesState,
		boolean requiresSudo,
		boolean sandbox,
		Map<String, Object> manifest,
		Map<String, Object> parameterPolicy) {
	}

	public record PolicySource(
		String sourceType,
		UUID sourceId,
		String sourceName,
		String effect) {
	}

	public record DeviceCapabilityInfo(
		String capabilityKey,
		String name,
		String summary,
		String version,
		String origin,
		String queryMode,
		boolean mutatesState,
		boolean requiresSudo,
		Map<String, Object> manifest,
		boolean effective,
		List<PolicySource> sources) {
	}

	private record VersionRow(UUID id, String capabilityKey, String version, String source,
		String queryMode, boolean mutatesState, boolean requiresSudo, Map<String, Object> manifest,
		String manifestJson, String packageSha512, String signature, String signingKeyId,
		String status, Instant publishedAt, Instant createdAt) {
	}

	private record StoredFile(String path, String sha512, long size, boolean executable, byte[] content) {
	}

	@Transactional(readOnly = true)
	public List<CapabilityView> listCapabilities() {
		Map<String, List<CapabilityVersionView>> versions = new HashMap<>();
		jdbc.query("""
			SELECT v.id, v.capability_key, v.version, v.source, v.query_mode, v.mutates_state,
			  v.requires_sudo, v.manifest, v.manifest_canonical, v.package_sha512, v.signature,
			  v.signing_key_id, v.status, v.published_at, v.created_at
			FROM capability_versions v
			JOIN capabilities c ON c.capability_key = v.capability_key
			WHERE c.deleted_at IS NULL
			ORDER BY v.capability_key, v.published_at DESC, v.created_at DESC
			""", (rs, rowNum) -> {
			VersionRow row = readVersion(rs);
			versions.computeIfAbsent(row.capabilityKey(), ignored -> new ArrayList<>())
				.add(toVersionView(row));
			return null;
		});
		return jdbc.query("""
			SELECT capability_key, name, summary FROM capabilities
			WHERE deleted_at IS NULL ORDER BY capability_key
			""",
			(rs, rowNum) -> new CapabilityView(
				rs.getString("capability_key"),
				rs.getString("name"),
				rs.getString("summary"),
				versions.getOrDefault(rs.getString("capability_key"), List.of())));
	}

	@Transactional(readOnly = true)
	public CapabilityView getCapability(String key) {
		List<CapabilityView> rows = jdbc.query(
			"SELECT capability_key, name, summary FROM capabilities"
				+ " WHERE capability_key = ? AND deleted_at IS NULL",
			(rs, rowNum) -> {
				List<CapabilityVersionView> versions = jdbc.query(
					"SELECT " + VERSION_COLUMNS + " FROM capability_versions WHERE capability_key = ?"
						+ " ORDER BY published_at DESC, created_at DESC",
					(vrs, vRowNum) -> toVersionView(readVersion(vrs)), key);
				return new CapabilityView(rs.getString("capability_key"), rs.getString("name"),
					rs.getString("summary"), versions);
			}, key);
		if (rows.isEmpty()) {
			throw ApiException.notFound("capability_not_found", "能力不存在");
		}
		return rows.getFirst();
	}

	@Transactional(readOnly = true)
	public boolean hasVersion(String key, String version) {
		Integer count = jdbc.queryForObject(
			"SELECT COUNT(*) FROM capability_versions WHERE capability_key = ? AND version = ?",
			Integer.class, key, version);
		return count != null && count > 0;
	}

	@Transactional(readOnly = true)
	public CapabilityVersionView getVersion(String key, String version) {
		List<VersionRow> rows = jdbc.query("SELECT " + VERSION_COLUMNS
			+ " FROM capability_versions WHERE capability_key = ? AND version = ?",
			(rs, rowNum) -> readVersion(rs), key, version);
		if (rows.isEmpty()) {
			throw ApiException.notFound("capability_version_not_found", "能力版本不存在");
		}
		return toVersionView(rows.getFirst());
	}

	@Transactional
	public CapabilityView publishVersion(CapabilityVersionRequest request, AuthPrincipal principal) {
		if (request == null) {
			throw ApiException.badRequest("invalid_capability", "能力版本不能为空");
		}
		String key = trim(request.key(), "能力 key 不能为空", 64);
		if (!KEY_PATTERN.matcher(key).matches()) {
			throw ApiException.badRequest("invalid_capability_key", "能力 key 只能包含小写字母、数字、. _ -");
		}
		String name = trim(request.name(), "能力名称不能为空", 128);
		String version = trim(request.version(), "能力版本不能为空", 64);
		if (!VERSION_PATTERN.matcher(version).matches()) {
			throw ApiException.badRequest("invalid_capability_version", "能力版本格式不正确");
		}
		String source = request.source() == null ? "" : request.source().trim();
		if (!"builtin".equals(source) && !"hotload".equals(source)) {
			throw ApiException.badRequest("invalid_capability_source", "source 只能是 builtin 或 hotload");
		}
		String queryMode = request.queryMode() == null ? "single" : request.queryMode().trim();
		if (!"single".equals(queryMode) && !"composite".equals(queryMode)) {
			throw ApiException.badRequest("invalid_query_mode", "queryMode 只能是 single 或 composite");
		}
		if (request.manifest() == null) {
			throw ApiException.badRequest("invalid_manifest", "manifest 必须是 JSON 对象");
		}
		boolean mutatesState = Boolean.TRUE.equals(request.mutatesState());
		boolean requiresSudo = Boolean.TRUE.equals(request.requiresSudo());
		Map<String, Object> manifest = new LinkedHashMap<>(request.manifest());
		boolean sandbox;
		try {
			sandbox = CapabilitySandbox.normalize(mutatesState, manifest);
		}
		catch (IllegalArgumentException ex) {
			throw ApiException.badRequest("invalid_manifest", ex.getMessage());
		}
		try {
			CapabilityResultConfigSpec.fromManifest(manifest);
		}
		catch (IllegalArgumentException ex) {
			throw ApiException.badRequest("invalid_result_config", ex.getMessage());
		}
		String summary = request.summary() == null ? null : request.summary().trim();
		if (summary != null && summary.length() > 255) {
			throw ApiException.badRequest("invalid_summary", "summary 不能超过 255 个字符");
		}
		List<StoredFile> packageFiles = decodePackageFiles(request.files());
		List<SigningPayloads.PackageFileEntry> fileEntries = packageFiles.stream()
			.map(file -> new SigningPayloads.PackageFileEntry(file.path(), file.sha512(), file.size(),
				file.executable()))
			.toList();
		String packageSha512 = CanonicalJson.sha512Hex(SigningPayloads.fileListing(fileEntries));
		String manifestJson = CanonicalJson.canonicalize(gson, manifest);
		String manifestSha512 = CanonicalJson.sha512Hex(manifestJson);
		String signingPayload = SigningPayloads.packagePayload(signingService.keyId(), key, version,
			source, queryMode, mutatesState, requiresSudo, manifestSha512, packageSha512);
		String signature = signingService.sign(signingPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Instant now = Instant.now();
		Integer existing = jdbc.queryForObject(
			"SELECT COUNT(*) FROM capability_versions WHERE capability_key = ? AND version = ?",
			Integer.class, key, version);
		if (existing != null && existing > 0) {
			throw ApiException.conflict("capability_version_exists", "这个能力版本已经存在");
		}
		List<String> deletedRows = jdbc.query(
			"SELECT capability_key FROM capabilities WHERE capability_key = ? AND deleted_at IS NOT NULL",
			(rs, rowNum) -> rs.getString("capability_key"), key);
		if (!deletedRows.isEmpty()) {
			throw ApiException.conflict("capability_deleted", "这个能力已删除，不能重新发布；请使用新的 key");
		}
		Integer definitions = jdbc.queryForObject(
			"SELECT COUNT(*) FROM capabilities WHERE capability_key = ?", Integer.class, key);
		if (definitions != null && definitions > 0) {
			String latestVersion = jdbc.queryForObject("""
				SELECT version FROM capability_versions WHERE capability_key = ?
				ORDER BY published_at DESC, created_at DESC LIMIT 1
				""", String.class, key);
			if (latestVersion != null && Versions.compare(version, latestVersion) <= 0) {
				throw ApiException.conflict("capability_version_not_newer",
					"新版本号必须大于当前版本 " + latestVersion);
			}
		}
		if (definitions == null || definitions == 0) {
			jdbc.update("""
				INSERT INTO capabilities(capability_key, name, summary, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?)
				""", key, name, summary, Timestamp.from(now), Timestamp.from(now));
		} else {
			jdbc.update("UPDATE capabilities SET name = ?, summary = ?, updated_at = ? WHERE capability_key = ?",
				name, summary, Timestamp.from(now), key);
		}
		UUID versionId = UUID.randomUUID();
		jdbc.update("""
			INSERT INTO capability_versions(id, capability_key, version, source, query_mode,
				mutates_state, requires_sudo, manifest, manifest_canonical, package_sha512, signature,
				signing_key_id, status, published_at, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', ?, ?, ?)
			""", versionId.toString(), key, version, source, queryMode, mutatesState, requiresSudo,
			manifestJson, manifestJson, packageSha512, signature, signingService.keyId(),
			Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
		for (StoredFile file : packageFiles) {
			jdbc.update("""
			INSERT INTO capability_package_files(capability_version_id, path, sha512, size_bytes,
				executable, content, created_at)
			VALUES (?, ?, ?, ?, ?, ?, ?)
			""", versionId.toString(), file.path(), file.sha512(), file.size(), file.executable(),
			file.content(), Timestamp.from(now));
		}
		int inheritedResultConfigs = inheritResultConfigs(key, version, manifest);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("key", key);
		details.put("version", version);
		details.put("source", source);
		details.put("mutatesState", mutatesState);
		details.put("requiresSudo", requiresSudo);
		details.put("sandbox", sandbox);
		details.put("packageSha512", packageSha512);
		details.put("fileCount", packageFiles.size());
		details.put("signingKeyId", signingService.keyId());
		details.put("inheritedResultConfigs", inheritedResultConfigs);
		audit(principal, "capability.version.published", "capability", key, details);
		return getCapability(key);
	}

	/**
	 * Parses an externally prepared capability zip. The zip must contain a
	 * root-level {@code manifest.json} and the files referenced by the manifest
	 * entrypoint. A single top-level wrapper directory is accepted.
	 */
	@Transactional
	public CapabilityView publishZip(byte[] archive, String versionOverride, AuthPrincipal principal) {
		if (archive == null || archive.length == 0) {
			throw ApiException.badRequest("empty_capability_zip", "能力包不能为空");
		}
		if (archive.length > MAX_PACKAGE_BYTES + 1024 * 1024) {
			throw ApiException.badRequest("package_too_large", "能力包 zip 超过 9 MiB");
		}
		Map<String, byte[]> entries = readZipEntries(archive);
		Map<String, byte[]> files = new LinkedHashMap<>(entries);
		files.remove("manifest.json");
		byte[] manifestBytes = entries.get("manifest.json");
		if (manifestBytes == null) {
			throw ApiException.badRequest("missing_manifest", "能力包 zip 根目录缺少 manifest.json");
		}
		JsonObject descriptor;
		try {
			descriptor = JsonParser.parseString(new String(manifestBytes, StandardCharsets.UTF_8))
				.getAsJsonObject();
		}
		catch (RuntimeException ex) {
			throw ApiException.badRequest("invalid_manifest", "manifest.json 不是有效的 JSON 对象");
		}
		JsonElement nested = descriptor.get("manifest");
		JsonObject manifestJson;
		if (nested != null && nested.isJsonObject()) {
			manifestJson = nested.getAsJsonObject();
		}
		else {
			manifestJson = descriptor.deepCopy();
			manifestJson.remove("key");
			manifestJson.remove("name");
			manifestJson.remove("summary");
			manifestJson.remove("version");
			manifestJson.remove("source");
			manifestJson.remove("queryMode");
			manifestJson.remove("mutatesState");
			manifestJson.remove("requiresSudo");
		}
		String key = text(descriptor, "key");
		if (key == null) {
			throw ApiException.badRequest("invalid_capability_key", "manifest.json 缺少能力 key");
		}
		String name = text(descriptor, "name");
		String summary = text(descriptor, "summary");
		if (name == null) {
			List<Map<String, Object>> existing = jdbc.query(
				"SELECT name, summary FROM capabilities WHERE capability_key = ? AND deleted_at IS NULL",
				(rs, rowNum) -> {
					Map<String, Object> map = new LinkedHashMap<>();
					map.put("name", rs.getString("name"));
					map.put("summary", rs.getString("summary"));
					return map;
				}, key);
			if (!existing.isEmpty()) {
				name = String.valueOf(existing.getFirst().get("name"));
				if (summary == null) {
					summary = existing.getFirst().get("summary") == null ? null
						: String.valueOf(existing.getFirst().get("summary"));
				}
			}
		}
		String version = versionOverride == null || versionOverride.isBlank()
			? text(descriptor, "version") : versionOverride.trim();
		if (version == null || version.isBlank()) {
			String latest = latestVersion(key);
			if (latest == null) {
				throw ApiException.badRequest("invalid_capability_version", "新能力必须填写版本号");
			}
			version = Versions.nextPatch(latest);
		}
		String queryMode = text(descriptor, "queryMode");
		boolean mutatesState = bool(descriptor, "mutatesState");
		boolean requiresSudo = bool(descriptor, "requiresSudo");
		Map<String, Object> manifest = gson.fromJson(manifestJson,
			new TypeToken<Map<String, Object>>() { }.getType());
		Object entrypointValue = manifest.get("entrypoint");
		String entrypoint = entrypointValue == null ? null : String.valueOf(entrypointValue);
		if (entrypoint == null || !files.containsKey(entrypoint)) {
			throw ApiException.badRequest("missing_entrypoint", "manifest.json 的 entrypoint 不在能力包文件中");
		}
		List<CapabilityService.PackageFileRequest> packageFiles = new ArrayList<>();
		for (Map.Entry<String, byte[]> entry : files.entrySet()) {
			packageFiles.add(new CapabilityService.PackageFileRequest(entry.getKey(),
				Base64.getEncoder().encodeToString(entry.getValue()),
				entry.getKey().equals(entrypoint) || entry.getKey().startsWith("bin/")));
		}
		return publishVersion(new CapabilityVersionRequest(key, name, summary, version,
			"hotload", queryMode, mutatesState, requiresSudo, manifest, packageFiles), principal);
	}

	@Transactional
	public void deleteCapability(String key, AuthPrincipal principal) {
		if (key == null || !KEY_PATTERN.matcher(key).matches()) {
			throw ApiException.badRequest("invalid_capability_key", "能力 key 格式不正确");
		}
		Integer exists = jdbc.queryForObject(
			"SELECT COUNT(*) FROM capabilities WHERE capability_key = ? AND deleted_at IS NULL",
			Integer.class, key);
		if (exists == null || exists == 0) {
			throw ApiException.notFound("capability_not_found", "能力不存在");
		}
		Instant now = Instant.now();
		int cancelled = jdbc.update("""
			UPDATE capability_operations SET status = 'cancelled', updated_at = ?
			WHERE capability_key = ? AND status IN ('pending', 'queued')
			""", Timestamp.from(now), key);
		jdbc.update("UPDATE capabilities SET deleted_at = ?, updated_at = ? WHERE capability_key = ?",
			Timestamp.from(now), Timestamp.from(now), key);
		jdbc.update("UPDATE capability_versions SET status = 'deleted', updated_at = ? WHERE capability_key = ?",
			Timestamp.from(now), key);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("key", key);
		details.put("cancelledOperations", cancelled);
		audit(principal, "capability.deleted", "capability", key, details);
		registry.sendAll(gson.toJson(Map.of(
			"type", "capability_deleted",
			"capability_key", key)));
	}

	@Transactional(readOnly = true)
	public List<String> deletedCapabilityKeys() {
		return jdbc.query(
			"SELECT capability_key FROM capabilities WHERE deleted_at IS NOT NULL ORDER BY capability_key",
			(rs, rowNum) -> rs.getString("capability_key"));
	}

	@Transactional(readOnly = true)
	public CapabilityPackageView getSignedPackage(String key, String version) {
		List<VersionRow> rows = jdbc.query("SELECT " + VERSION_COLUMNS
			+ " FROM capability_versions WHERE capability_key = ? AND version = ?"
			+ " AND EXISTS (SELECT 1 FROM capabilities c WHERE c.capability_key = capability_versions.capability_key"
			+ " AND c.deleted_at IS NULL)",
			(rs, rowNum) -> readVersion(rs), key, version);
		if (rows.isEmpty()) {
			throw ApiException.notFound("capability_version_not_found", "能力版本不存在");
		}
		VersionRow row = rows.getFirst();
		if (row.signature() == null || row.packageSha512() == null || row.signingKeyId() == null) {
			throw ApiException.conflict("capability_package_unsigned", "这个能力版本没有签名能力包");
		}
		String manifest = row.manifestJson();
		List<PackageFileContent> files = jdbc.query("""
			SELECT path, sha512, size_bytes, executable, content
			FROM capability_package_files WHERE capability_version_id = ? ORDER BY path
			""", (rs, rowNum) -> new PackageFileContent(
				rs.getString("path"), rs.getString("sha512"), rs.getLong("size_bytes"),
				rs.getBoolean("executable"),
				Base64.getEncoder().encodeToString(rs.getBytes("content"))), row.id().toString());
		return new CapabilityPackageView(key, version, row.source(), row.queryMode(),
			row.mutatesState(), row.requiresSudo(), manifest, CanonicalJson.sha512Hex(manifest),
			row.packageSha512(), row.signature(), row.signingKeyId(), files);
	}

	private List<StoredFile> decodePackageFiles(List<PackageFileRequest> requests) {
		List<PackageFileRequest> requested = requests == null ? List.of() : requests;
		if (requested.size() > MAX_PACKAGE_FILES) {
			throw ApiException.badRequest("package_too_many_files", "能力包文件数量超过限制");
		}
		Set<String> paths = new HashSet<>();
		List<StoredFile> files = new ArrayList<>();
		long totalBytes = 0;
		for (PackageFileRequest request : requested) {
			if (request == null || request.path() == null || request.path().isBlank()) {
				throw ApiException.badRequest("invalid_package_file", "能力包文件路径不能为空");
			}
			String path = request.path();
			if (path.length() > 255 || !FILE_PATH_PATTERN.matcher(path).matches()
					|| path.contains("//") || path.startsWith("/") || path.endsWith("/")) {
				throw ApiException.badRequest("invalid_package_file_path", "能力包文件路径格式不正确: " + path);
			}
			for (String segment : path.split("/")) {
				if (".".equals(segment) || "..".equals(segment)) {
					throw ApiException.badRequest("invalid_package_file_path", "能力包文件路径不能包含 . 或 ..");
				}
			}
			if (!paths.add(path)) {
				throw ApiException.badRequest("duplicate_package_file", "能力包文件路径重复: " + path);
			}
			if (request.contentBase64() == null) {
				throw ApiException.badRequest("missing_package_file_content", "能力包文件缺少内容: " + path);
			}
			byte[] content;
			try {
				content = Base64.getDecoder().decode(request.contentBase64());
			}
			catch (IllegalArgumentException ex) {
				throw ApiException.badRequest("invalid_package_file_content", "能力包文件不是有效的 Base64: " + path);
			}
			if (content.length > MAX_FILE_BYTES) {
				throw ApiException.badRequest("package_file_too_large", "能力包文件超过 1 MiB: " + path);
			}
			totalBytes += content.length;
			if (totalBytes > MAX_PACKAGE_BYTES) {
				throw ApiException.badRequest("package_too_large", "能力包总大小超过 8 MiB");
			}
			files.add(new StoredFile(path, CanonicalJson.sha512Hex(content), content.length,
				Boolean.TRUE.equals(request.executable()), content));
		}
		return files;
	}

	@Transactional(readOnly = true)
	public List<GroupView> listGroups() {
		return jdbc.query("SELECT id, name, description, created_at, updated_at FROM device_groups"
			+ " ORDER BY created_at", (rs, rowNum) -> toGroupView(rs));
	}

	@Transactional(readOnly = true)
	public GroupView getGroup(UUID groupId) {
		List<GroupView> rows = jdbc.query(
			"SELECT id, name, description, created_at, updated_at FROM device_groups WHERE id = ?",
			(rs, rowNum) -> toGroupView(rs), groupId.toString());
		if (rows.isEmpty()) {
			throw ApiException.notFound("device_group_not_found", "设备组不存在");
		}
		return rows.getFirst();
	}

	@Transactional
	public GroupView createGroup(GroupRequest request, AuthPrincipal principal) {
		if (request == null) {
			throw ApiException.badRequest("invalid_group", "设备组不能为空");
		}
		String name = trim(request.name(), "设备组名称不能为空", 128);
		String description = request.description() == null ? null : request.description().trim();
		if (description != null && description.length() > 255) {
			throw ApiException.badRequest("invalid_group_description", "设备组描述不能超过 255 个字符");
		}
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM device_groups WHERE name = ?",
			Integer.class, name);
		if (count != null && count > 0) {
			throw ApiException.conflict("device_group_exists", "设备组名称已存在");
		}
		UUID id = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO device_groups(id, name, description, created_at, updated_at)
			VALUES (?, ?, ?, ?, ?)
			""", id.toString(), name, description, Timestamp.from(now), Timestamp.from(now));
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("name", name);
		audit(principal, "device_group.created", "device_group", id.toString(), details);
		return getGroup(id);
	}

	@Transactional
	public void deleteGroup(UUID groupId, AuthPrincipal principal) {
		GroupView group = getGroup(groupId);
		jdbc.update("DELETE FROM group_capability_policies WHERE group_id = ?", groupId.toString());
		jdbc.update("DELETE FROM device_group_members WHERE group_id = ?", groupId.toString());
		jdbc.update("DELETE FROM device_groups WHERE id = ?", groupId.toString());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("name", group.name());
		details.put("memberCount", group.deviceIds().size());
		details.put("policyCount", group.capabilities().size());
		audit(principal, "device_group.deleted", "device_group", groupId.toString(), details);
	}

	@Transactional
	public GroupView addGroupMember(UUID groupId, UUID deviceId, AuthPrincipal principal) {
		getGroup(groupId);
		ensureDevice(deviceId);
		Integer count = jdbc.queryForObject(
			"SELECT COUNT(*) FROM device_group_members WHERE group_id = ? AND device_id = ?",
			Integer.class, groupId.toString(), deviceId.toString());
		if (count == null || count == 0) {
			jdbc.update("INSERT INTO device_group_members(group_id, device_id, created_at) VALUES (?, ?, ?)",
				groupId.toString(), deviceId.toString(), Timestamp.from(Instant.now()));
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("deviceId", deviceId.toString());
			audit(principal, "device_group.member.added", "device_group", groupId.toString(), details);
		}
		return getGroup(groupId);
	}

	@Transactional
	public GroupView removeGroupMember(UUID groupId, UUID deviceId, AuthPrincipal principal) {
		getGroup(groupId);
		int removed = jdbc.update(
			"DELETE FROM device_group_members WHERE group_id = ? AND device_id = ?",
			groupId.toString(), deviceId.toString());
		if (removed > 0) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("deviceId", deviceId.toString());
			audit(principal, "device_group.member.removed", "device_group", groupId.toString(), details);
		}
		return getGroup(groupId);
	}

	@Transactional
	public GroupView putGroupPolicy(UUID groupId, String capabilityKey, CapabilityPolicyRequest request,
			AuthPrincipal principal) {
		getGroup(groupId);
		validatePolicyRequest(capabilityKey, request);
		String parameterJson = request.parameterPolicy() == null ? null : gson.toJson(request.parameterPolicy());
		Instant now = Instant.now();
		Integer count = jdbc.queryForObject(
			"SELECT COUNT(*) FROM group_capability_policies WHERE group_id = ? AND capability_key = ?",
			Integer.class, groupId.toString(), capabilityKey);
		if (count == null || count == 0) {
			jdbc.update("""
				INSERT INTO group_capability_policies(id, group_id, capability_key, effect,
					parameter_policy, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID().toString(), groupId.toString(), capabilityKey,
				request.effect(), parameterJson, Timestamp.from(now), Timestamp.from(now));
		} else {
			jdbc.update("""
				UPDATE group_capability_policies SET effect = ?, parameter_policy = ?, updated_at = ?
				WHERE group_id = ? AND capability_key = ?
				""", request.effect(), parameterJson, Timestamp.from(now), groupId.toString(), capabilityKey);
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("capabilityKey", capabilityKey);
		details.put("effect", request.effect());
		audit(principal, "capability.group_policy.set", "device_group", groupId.toString(), details);
		return getGroup(groupId);
	}

	@Transactional
	public GroupView removeGroupPolicy(UUID groupId, String capabilityKey, AuthPrincipal principal) {
		getGroup(groupId);
		int removed = jdbc.update(
			"DELETE FROM group_capability_policies WHERE group_id = ? AND capability_key = ?",
			groupId.toString(), capabilityKey);
		if (removed > 0) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("capabilityKey", capabilityKey);
			audit(principal, "capability.group_policy.removed", "device_group", groupId.toString(), details);
		}
		return getGroup(groupId);
	}

	@Transactional(readOnly = true)
	public List<PolicyView> listDevicePolicies(UUID deviceId) {
		ensureDevice(deviceId);
		return jdbc.query("""
			SELECT capability_key, effect, parameter_policy, updated_at
			FROM device_capability_policies WHERE device_id = ? ORDER BY capability_key
			""", (rs, rowNum) -> policyView(rs), deviceId.toString());
	}

	@Transactional
	public PolicyView putDevicePolicy(UUID deviceId, String capabilityKey, CapabilityPolicyRequest request,
			AuthPrincipal principal) {
		ensureDevice(deviceId);
		validatePolicyRequest(capabilityKey, request);
		String parameterJson = request.parameterPolicy() == null ? null : gson.toJson(request.parameterPolicy());
		Instant now = Instant.now();
		Integer count = jdbc.queryForObject(
			"SELECT COUNT(*) FROM device_capability_policies WHERE device_id = ? AND capability_key = ?",
			Integer.class, deviceId.toString(), capabilityKey);
		if (count == null || count == 0) {
			jdbc.update("""
				INSERT INTO device_capability_policies(id, device_id, capability_key, effect,
					parameter_policy, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID().toString(), deviceId.toString(), capabilityKey,
				request.effect(), parameterJson, Timestamp.from(now), Timestamp.from(now));
		} else {
			if (request.parameterPolicy() == null) {
				// The authorization page edits only the allow/deny effect. Input
				// limits are owned by the separate capability-limits endpoint.
				jdbc.update("""
					UPDATE device_capability_policies SET effect = ?, updated_at = ?
					WHERE device_id = ? AND capability_key = ?
					""", request.effect(), Timestamp.from(now), deviceId.toString(), capabilityKey);
			}
			else {
				jdbc.update("""
					UPDATE device_capability_policies SET effect = ?, parameter_policy = ?, updated_at = ?
					WHERE device_id = ? AND capability_key = ?
					""", request.effect(), parameterJson, Timestamp.from(now), deviceId.toString(),
					capabilityKey);
			}
		}
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("capabilityKey", capabilityKey);
		details.put("effect", request.effect());
		audit(principal, "capability.device_policy.set", "device", deviceId.toString(), details);
		return jdbc.queryForObject("""
			SELECT capability_key, effect, parameter_policy, updated_at
			FROM device_capability_policies WHERE device_id = ? AND capability_key = ?
			""", (rs, rowNum) -> policyView(rs), deviceId.toString(), capabilityKey);
	}

	@Transactional
	public void removeDevicePolicy(UUID deviceId, String capabilityKey, AuthPrincipal principal) {
		ensureDevice(deviceId);
		int removed = jdbc.update(
			"DELETE FROM device_capability_policies WHERE device_id = ? AND capability_key = ?",
			deviceId.toString(), capabilityKey);
		if (removed > 0) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("capabilityKey", capabilityKey);
			audit(principal, "capability.device_policy.removed", "device", deviceId.toString(), details);
		}
	}

	@Transactional(readOnly = true)
	public List<EffectiveCapabilityView> effectiveCapabilities(UUID deviceId) {
		ensureDevice(deviceId);
		List<CapabilityPolicyResolver.PolicyRow> rows = jdbc.query("""
			SELECT p.capability_key, p.effect, NULL AS parameter_policy
			FROM group_capability_policies p
			JOIN device_group_members m ON m.group_id = p.group_id
			WHERE m.device_id = ?
			UNION ALL
			SELECT capability_key, effect, parameter_policy
			FROM device_capability_policies WHERE device_id = ?
			""", (rs, rowNum) -> new CapabilityPolicyResolver.PolicyRow(
				rs.getString("capability_key"), rs.getString("effect"), rs.getString("parameter_policy")),
			deviceId.toString(), deviceId.toString());
		Map<String, JsonObject> resolved = CapabilityPolicyResolver.resolve(rows);
		if (resolved.isEmpty()) {
			return List.of();
		}
		Map<String, VersionRow> latest = new HashMap<>();
		jdbc.query("""
			SELECT v.id, v.capability_key, v.version, v.source, v.query_mode, v.mutates_state,
			  v.requires_sudo, v.manifest, v.manifest_canonical, v.package_sha512, v.signature,
			  v.signing_key_id, v.status, v.published_at, v.created_at
			FROM capability_versions v
			JOIN capabilities c ON c.capability_key = v.capability_key
			WHERE v.status = 'active' AND c.deleted_at IS NULL
			ORDER BY v.capability_key, v.published_at DESC, v.created_at DESC
			""", (rs, rowNum) -> {
			VersionRow row = readVersion(rs);
			latest.putIfAbsent(row.capabilityKey(), row);
			return null;
		});
		List<EffectiveCapabilityView> result = new ArrayList<>();
		for (Map.Entry<String, JsonObject> entry : resolved.entrySet()) {
			VersionRow version = latest.get(entry.getKey());
			if (version == null) {
				continue;
			}
			result.add(new EffectiveCapabilityView(entry.getKey(), version.version(), version.source(),
				version.queryMode(), version.mutatesState(), version.requiresSudo(),
				CapabilitySandbox.isSandboxed(version.mutatesState(), version.manifest()),
				version.manifest(),
				map(entry.getValue().toString())));
		}
		return result;
	}

	@Transactional(readOnly = true)
	public CapabilityVersionView latestActiveVersion(String capabilityKey) {
		List<VersionRow> rows = jdbc.query("SELECT " + VERSION_COLUMNS
			+ " FROM capability_versions WHERE capability_key = ? AND status = 'active'"
			+ " AND EXISTS (SELECT 1 FROM capabilities c WHERE c.capability_key = capability_versions.capability_key"
			+ " AND c.deleted_at IS NULL)"
			+ " ORDER BY published_at DESC, created_at DESC LIMIT 1",
			(rs, rowNum) -> readVersion(rs), capabilityKey);
		if (rows.isEmpty()) {
			throw ApiException.notFound("capability_version_not_found", "能力版本不存在");
		}
		return toVersionView(rows.getFirst());
	}

	@Transactional(readOnly = true)
	public List<DeviceCapabilityInfo> listDeviceCapabilities(UUID deviceId) {
		ensureDevice(deviceId);
		Map<String, VersionRow> latest = new HashMap<>();
		jdbc.query("""
			SELECT v.id, v.capability_key, v.version, v.source, v.query_mode, v.mutates_state,
			  v.requires_sudo, v.manifest, v.manifest_canonical, v.package_sha512, v.signature,
			  v.signing_key_id, v.status, v.published_at, v.created_at
			FROM capability_versions v
			JOIN capabilities c ON c.capability_key = v.capability_key
			WHERE v.status = 'active' AND c.deleted_at IS NULL
			ORDER BY v.capability_key, v.published_at DESC, v.created_at DESC
			""", (rs, rowNum) -> {
			VersionRow row = readVersion(rs);
			latest.putIfAbsent(row.capabilityKey(), row);
			return null;
		});
		Set<String> effective = new HashSet<>();
		for (EffectiveCapabilityView item : effectiveCapabilities(deviceId)) {
			effective.add(item.capabilityKey());
		}
		Map<String, String[]> definitions = new HashMap<>();
		jdbc.query("SELECT capability_key, name, summary FROM capabilities WHERE deleted_at IS NULL",
			(rs, rowNum) -> {
			definitions.put(rs.getString("capability_key"),
				new String[] { rs.getString("name"), rs.getString("summary") });
			return null;
		});
		Map<String, List<PolicySource>> sources = new HashMap<>();
		jdbc.query("""
			SELECT p.capability_key, p.effect, g.id AS group_id, g.name AS group_name
			FROM group_capability_policies p
			JOIN device_group_members m ON m.group_id = p.group_id
			JOIN device_groups g ON g.id = p.group_id
			WHERE m.device_id = ? ORDER BY g.name, p.capability_key
			""", (rs, rowNum) -> {
			sources.computeIfAbsent(rs.getString("capability_key"), ignored -> new ArrayList<>())
				.add(new PolicySource("group", UUID.fromString(rs.getString("group_id")),
					rs.getString("group_name"), rs.getString("effect")));
			return null;
		}, deviceId.toString());
		jdbc.query("""
			SELECT capability_key, effect FROM device_capability_policies
			WHERE device_id = ? ORDER BY capability_key
			""", (rs, rowNum) -> {
			sources.computeIfAbsent(rs.getString("capability_key"), ignored -> new ArrayList<>())
				.add(new PolicySource("device", deviceId, "本设备", rs.getString("effect")));
			return null;
		}, deviceId.toString());
		List<DeviceCapabilityInfo> result = new ArrayList<>();
		for (Map.Entry<String, VersionRow> entry : new TreeMap<>(latest).entrySet()) {
			VersionRow row = entry.getValue();
			String[] definition = definitions.getOrDefault(entry.getKey(), new String[] { entry.getKey(), null });
			result.add(new DeviceCapabilityInfo(entry.getKey(), definition[0], definition[1],
				row.version(), row.source(), row.queryMode(), row.mutatesState(), row.requiresSudo(),
				row.manifest(), effective.contains(entry.getKey()),
				List.copyOf(sources.getOrDefault(entry.getKey(), List.of()))));
		}
		return result;
	}

	@Transactional(readOnly = true)
	public EffectiveCapabilityView authorize(UUID deviceId, String capabilityKey, String capabilityVersion,
			Map<String, Object> params) {
		if (capabilityKey == null || capabilityKey.isBlank()) {
			throw ApiException.badRequest("invalid_capability_key", "能力 key 不能为空");
		}
		if (capabilityVersion == null || capabilityVersion.isBlank()) {
			throw ApiException.badRequest("invalid_capability_version", "能力版本不能为空");
		}
		Map<String, Object> safeParams = params == null ? Map.of() : params;
		EffectiveCapabilityView capability = effectiveCapabilities(deviceId).stream()
			.filter(item -> capabilityKey.equals(item.capabilityKey()))
			.findFirst()
			.orElseThrow(() -> ApiException.forbidden("capability_not_effective", "该能力未对这台设备生效"));
		if (!capabilityVersion.equals(capability.version())) {
			throw ApiException.forbidden("capability_version_mismatch", "能力版本已变化，请重新获取能力目录");
		}
		CapabilityInputSchema.validate(capability.manifest(), safeParams);
		CapabilityParameterPolicy.validate(capability.manifest(), capability.parameterPolicy(), safeParams);
		return capability;
	}

	private GroupView toGroupView(java.sql.ResultSet rs) throws java.sql.SQLException {
		UUID id = UUID.fromString(rs.getString("id"));
		List<UUID> deviceIds = jdbc.query(
			"SELECT device_id FROM device_group_members WHERE group_id = ? ORDER BY device_id",
			(mrs, rowNum) -> UUID.fromString(mrs.getString("device_id")), id.toString());
		List<PolicyView> policies = jdbc.query("""
			SELECT capability_key, effect, parameter_policy, updated_at
			FROM group_capability_policies WHERE group_id = ? ORDER BY capability_key
			""", (prs, rowNum) -> policyView(prs), id.toString());
		return new GroupView(id, rs.getString("name"), rs.getString("description"), deviceIds, policies,
			instant(rs, "created_at"), instant(rs, "updated_at"));
	}

	private PolicyView policyView(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new PolicyView(rs.getString("capability_key"), rs.getString("effect"),
			map(rs.getString("parameter_policy")), instant(rs, "updated_at"));
	}

	private VersionRow readVersion(java.sql.ResultSet rs) throws java.sql.SQLException {
		String manifestJson = rs.getString("manifest_canonical");
		if (manifestJson == null) {
			manifestJson = rs.getString("manifest");
		}
		return new VersionRow(UUID.fromString(rs.getString("id")), rs.getString("capability_key"),
			rs.getString("version"), rs.getString("source"), rs.getString("query_mode"),
			rs.getBoolean("mutates_state"), rs.getBoolean("requires_sudo"),
			map(manifestJson), manifestJson, rs.getString("package_sha512"), rs.getString("signature"),
			rs.getString("signing_key_id"), rs.getString("status"), instant(rs, "published_at"),
			instant(rs, "created_at"));
	}

	private CapabilityVersionView toVersionView(VersionRow row) {
		List<PackageFileView> files = jdbc.query("""
			SELECT path, sha512, size_bytes, executable FROM capability_package_files
			WHERE capability_version_id = ? ORDER BY path
			""", (rs, rowNum) -> new PackageFileView(rs.getString("path"), rs.getString("sha512"),
				rs.getLong("size_bytes"), rs.getBoolean("executable")), row.id().toString());
		return new CapabilityVersionView(row.id(), row.version(), row.source(), row.queryMode(),
			row.mutatesState(), row.requiresSudo(),
			CapabilitySandbox.isSandboxed(row.mutatesState(), row.manifest()), row.manifest(),
			files, row.packageSha512(),
			row.signature(), row.signingKeyId(), row.status(), row.publishedAt(), row.createdAt());
	}

	private void validatePolicyRequest(String capabilityKey, CapabilityPolicyRequest request) {
		if (capabilityKey == null || !KEY_PATTERN.matcher(capabilityKey).matches()) {
			throw ApiException.badRequest("invalid_capability_key", "能力 key 格式不正确");
		}
		if (request == null || request.effect() == null
				|| (!"allow".equals(request.effect()) && !"deny".equals(request.effect()))) {
			throw ApiException.badRequest("invalid_policy_effect", "effect 只能是 allow 或 deny");
		}
		if (request.parameterPolicy() != null && request.parameterPolicy() instanceof Map) {
			// Parameter policy is intentionally stored as an opaque JSON object for M3.
			// Its per-parameter allow/deny unions are evaluated in CapabilityPolicyResolver.
		} else if (request.parameterPolicy() != null) {
			throw ApiException.badRequest("invalid_parameter_policy", "parameterPolicy 必须是 JSON 对象");
		}
		Integer count = jdbc.queryForObject(
			"SELECT COUNT(*) FROM capabilities WHERE capability_key = ?", Integer.class, capabilityKey);
		if (count == null || count == 0) {
			throw ApiException.notFound("capability_not_found", "能力不存在");
		}
	}

	private void ensureDevice(UUID deviceId) {
		if (deviceId == null) {
			throw ApiException.badRequest("invalid_device", "设备 ID 不能为空");
		}
		Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM devices WHERE id = ?",
			Integer.class, deviceId.toString());
		if (count == null || count == 0) {
			throw ApiException.notFound("device_not_found", "设备不存在");
		}
	}

	private String trim(String value, String message, int max) {
		if (value == null || value.trim().isEmpty()) {
			throw ApiException.badRequest("invalid_field", message);
		}
		String trimmed = value.trim();
		if (trimmed.length() > max) {
			throw ApiException.badRequest("invalid_field", "字段长度不能超过 " + max);
		}
		return trimmed;
	}

	@SuppressWarnings("unchecked")
	private Map<String, Object> map(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		return gson.fromJson(json, new TypeToken<Map<String, Object>>() { }.getType());
	}

	private Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
		Timestamp value = rs.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	private void audit(AuthPrincipal principal, String action, String targetType, String targetId,
			Map<String, Object> details) {
		audit.log("user", principal == null ? null : principal.id().toString(), action, targetType,
			targetId, details, null);
	}

	private Map<String, byte[]> readZipEntries(byte[] archive) {
		Map<String, byte[]> entries = new LinkedHashMap<>();
		long total = 0;
		try (ZipInputStream zip = new ZipInputStream(
				new java.io.ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
			ZipEntry entry;
			while ((entry = zip.getNextEntry()) != null) {
				if (entry.isDirectory()) {
					continue;
				}
				String path = normalizeZipPath(entry.getName());
				if (path == null) {
					throw ApiException.badRequest("invalid_package_file_path",
						"能力包包含不安全的文件路径: " + entry.getName());
				}
				if (entries.containsKey(path)) {
					throw ApiException.badRequest("duplicate_package_file", "能力包文件路径重复: " + path);
				}
				ByteArrayOutputStream output = new ByteArrayOutputStream();
				byte[] buffer = new byte[8192];
				int read;
				while ((read = zip.read(buffer)) >= 0) {
					output.write(buffer, 0, read);
					total += read;
					if (output.size() > MAX_FILE_BYTES || total > MAX_PACKAGE_BYTES) {
						throw ApiException.badRequest("package_too_large", "能力包文件超过大小限制");
					}
				}
				entries.put(path, output.toByteArray());
				if (entries.size() > MAX_PACKAGE_FILES + 1) {
					throw ApiException.badRequest("package_too_many_files", "能力包文件数量超过限制");
				}
			}
		}
		catch (IOException ex) {
			throw ApiException.badRequest("invalid_capability_zip", "无法读取能力包 zip: " + ex.getMessage());
		}
		if (entries.isEmpty()) {
			throw ApiException.badRequest("empty_capability_zip", "能力包 zip 为空");
		}
		if (!entries.containsKey("manifest.json")) {
			List<String> manifests = entries.keySet().stream()
				.filter(path -> path.endsWith("/manifest.json"))
				.toList();
			if (manifests.size() != 1) {
				throw ApiException.badRequest("missing_manifest",
					"能力包 zip 根目录缺少 manifest.json");
			}
			String prefix = manifests.getFirst().substring(0,
				manifests.getFirst().length() - "manifest.json".length());
			if (entries.keySet().stream().anyMatch(path -> !path.startsWith(prefix))) {
				throw ApiException.badRequest("invalid_package_layout",
					"能力包 zip 只能包含一个根目录");
			}
			Map<String, byte[]> stripped = new LinkedHashMap<>();
			for (Map.Entry<String, byte[]> item : entries.entrySet()) {
				stripped.put(item.getKey().substring(prefix.length()), item.getValue());
			}
			entries = stripped;
		}
		return entries;
	}

	private String normalizeZipPath(String name) {
		if (name == null || name.isBlank() || name.contains("\\") || name.startsWith("/")) {
			return null;
		}
		String path = name.startsWith("./") ? name.substring(2) : name;
		if (path.endsWith("/") || path.contains("//")) {
			return null;
		}
		for (String segment : path.split("/")) {
			if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)
					|| !segment.matches("[A-Za-z0-9._-]+")) {
				return null;
			}
		}
		if (path.length() > 255) {
			return null;
		}
		return path;
	}

	private String text(JsonObject object, String field) {
		JsonElement value = object == null ? null : object.get(field);
		if (value == null || !value.isJsonPrimitive()) {
			return null;
		}
		String text = value.getAsString();
		return text.isBlank() ? null : text.trim();
	}

	private boolean bool(JsonObject object, String field) {
		JsonElement value = object == null ? null : object.get(field);
		return value != null && value.isJsonPrimitive() && value.getAsBoolean();
	}

	private String latestVersion(String key) {
		List<String> rows = jdbc.query("""
			SELECT version FROM capability_versions WHERE capability_key = ?
			ORDER BY published_at DESC, created_at DESC LIMIT 1
			""", (rs, rowNum) -> rs.getString("version"), key);
		return rows.isEmpty() ? null : rows.getFirst();
	}

	private int inheritResultConfigs(String key, String newVersion, Map<String, Object> newManifest) {
		CapabilityResultConfigSpec.Spec newSpec = null;
		try {
			newSpec = CapabilityResultConfigSpec.fromManifest(newManifest);
		}
		catch (IllegalArgumentException ignored) {
			// The caller already validated the manifest.
		}
		if (newSpec == null) {
			return 0;
		}
		List<ResultConfigRow> rows = jdbc.query("""
			SELECT device_id, capability_version, config FROM device_capability_result_configs
			WHERE capability_key = ? ORDER BY created_at
			""", (rs, rowNum) -> new ResultConfigRow(rs.getString("device_id"),
				rs.getString("capability_version"), rs.getString("config")), key);
		Map<String, CapabilityResultConfigSpec.Spec> cache = new HashMap<>();
		java.util.HashSet<String> copiedDevices = new java.util.HashSet<>();
		Instant now = Instant.now();
		int copied = 0;
		for (ResultConfigRow row : rows) {
			CapabilityResultConfigSpec.Spec oldSpec = cache.computeIfAbsent(row.capabilityVersion(),
				version -> {
					try {
						return CapabilityResultConfigSpec.fromManifest(
							getVersion(key, version).manifest());
					}
					catch (RuntimeException ignored) {
						return null;
					}
				});
			if (!sameResultField(oldSpec, newSpec) || !copiedDevices.add(row.deviceId())) {
				continue;
			}
			Integer existing = jdbc.queryForObject("""
				SELECT COUNT(*) FROM device_capability_result_configs
				WHERE device_id = ? AND capability_key = ? AND capability_version = ?
				""", Integer.class, row.deviceId(), key, newVersion);
			if (existing != null && existing > 0) {
				continue;
			}
			jdbc.update("""
				INSERT INTO device_capability_result_configs(id, device_id, capability_key,
					capability_version, config, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				""", UUID.randomUUID().toString(), row.deviceId(), key, newVersion,
				row.config(), Timestamp.from(now), Timestamp.from(now));
			copied++;
		}
		return copied;
	}

	private boolean sameResultField(CapabilityResultConfigSpec.Spec oldSpec,
			CapabilityResultConfigSpec.Spec newSpec) {
		if (oldSpec == null || newSpec == null) {
			return false;
		}
		return Objects.equals(oldSpec.type(), newSpec.type())
			&& Objects.equals(oldSpec.mode(), newSpec.mode())
			&& Objects.equals(oldSpec.itemsPath(), newSpec.itemsPath())
			&& Objects.equals(oldSpec.valueField(), newSpec.valueField())
			&& Objects.equals(oldSpec.labelField(), newSpec.labelField())
			&& Objects.equals(oldSpec.includeField(), newSpec.includeField());
	}

	private record ResultConfigRow(String deviceId, String capabilityVersion, String config) {
	}
}
