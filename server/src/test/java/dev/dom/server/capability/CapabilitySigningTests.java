package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.dom.server.auth.AuthPrincipal;
import dev.dom.server.auth.Tokens;
import dev.dom.server.common.ApiException;
import dev.dom.server.signing.CanonicalJson;
import dev.dom.server.signing.SigningPayloads;
import dev.dom.server.signing.SigningService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class CapabilitySigningTests {

	@Autowired
	private CapabilityService capabilityService;

	@Autowired
	private CapabilityOperationService operationService;

	@Autowired
	private CapabilityPermitService permitService;

	@Autowired
	private SigningService signingService;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void signsPackageWithSha512FileDigestsAndManifest() {
		AuthPrincipal principal = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "test");
		String suffix = suffix();
		String key = "it.signed." + suffix;
		byte[] first = "#!/bin/sh\nsystemctl is-active \"$1\"\n".getBytes(StandardCharsets.UTF_8);
		byte[] second = "{\"arg\":\"service\"}".getBytes(StandardCharsets.UTF_8);

		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Signed test capability", "test", "1.0.0", "hotload", "single", true, true,
			Map.of("schema", Map.of("type", "object"), "kind", "write"),
			List.of(
				new CapabilityService.PackageFileRequest("bin/run.sh",
					Base64.getEncoder().encodeToString(first), true),
				new CapabilityService.PackageFileRequest("manifest.json",
					Base64.getEncoder().encodeToString(second), false))), principal);

		CapabilityService.CapabilityPackageView pkg = capabilityService.getSignedPackage(key, "1.0.0");
		assertEquals(signingService.keyId(), pkg.signingKeyId());
		assertNotNull(pkg.signature());
		assertEquals(CanonicalJson.sha512Hex(pkg.manifest()), pkg.manifestSha512());
		assertEquals(2, pkg.files().size());
		assertEquals("bin/run.sh", pkg.files().getFirst().path());
		assertTrue(pkg.files().getFirst().executable());
		assertEquals(CanonicalJson.sha512Hex(first), pkg.files().getFirst().sha512());
		assertEquals(first.length, Base64.getDecoder().decode(pkg.files().getFirst().contentBase64()).length);

		List<SigningPayloads.PackageFileEntry> entries = pkg.files().stream()
			.map(file -> new SigningPayloads.PackageFileEntry(file.path(), file.sha512(), file.size(),
				file.executable()))
			.toList();
		assertEquals(CanonicalJson.sha512Hex(SigningPayloads.fileListing(entries)), pkg.packageSha512());
		String payload = SigningPayloads.packagePayload(pkg.signingKeyId(), pkg.key(), pkg.version(),
			pkg.source(), pkg.queryMode(), pkg.mutatesState(), pkg.requiresSudo(), pkg.manifestSha512(),
			pkg.packageSha512());
		assertTrue(signingService.verify(payload.getBytes(StandardCharsets.UTF_8), pkg.signature()));
		assertTrue(!signingService.verify((payload + "extra").getBytes(StandardCharsets.UTF_8),
			pkg.signature()));

		assertThrows(ApiException.class, () -> capabilityService.publishVersion(
			new CapabilityService.CapabilityVersionRequest(
				key, "Bad path", "test", "1.0.1", "hotload", "single", true, true,
				Map.of("kind", "write"),
				List.of(new CapabilityService.PackageFileRequest("../escape.sh",
					Base64.getEncoder().encodeToString(first), true))), principal));
		assertThrows(ApiException.class, () -> capabilityService.publishVersion(
			new CapabilityService.CapabilityVersionRequest(
				key, "Bad base64", "test", "1.0.2", "hotload", "single", true, true,
				Map.of("kind", "write"),
				List.of(new CapabilityService.PackageFileRequest("run.sh", "***", true))), principal));
	}

	@Test
	void issuesSignedPermitsOnlyForQueuedOperations() {
		AuthPrincipal human = new AuthPrincipal(AuthPrincipal.Kind.HUMAN, UUID.randomUUID(), null, "human");
		AuthPrincipal machine = new AuthPrincipal(AuthPrincipal.Kind.MACHINE, UUID.randomUUID(), null,
			"machine");
		String suffix = suffix();
		String key = "it.permit." + suffix;
		UUID deviceId = UUID.randomUUID();
		Instant now = Instant.now();
		jdbc.update("""
			INSERT INTO devices(id, name, platform, hostname, ssh_port, status, device_token_hash,
				created_at, updated_at)
			VALUES (?, ?, 'linux', 'it-host', 22, 'online', ?, ?, ?)
			""", deviceId.toString(), "it-device-" + suffix, Tokens.sha256Hex("it-" + suffix),
			Timestamp.from(now), Timestamp.from(now));
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key, "Permit test capability", "test", "1.0.0", "builtin", "single", false, false,
			Map.of("kind", "query"), null), human);
		CapabilityService.GroupView group = capabilityService.createGroup(
			new CapabilityService.GroupRequest("it-permit-group-" + suffix, "permit test"), human);
		capabilityService.addGroupMember(group.id(), deviceId, human);
		capabilityService.putGroupPolicy(group.id(), key,
			new CapabilityService.CapabilityPolicyRequest("allow", null), human);

		CapabilityOperationService.OperationView pending = operationService.createMachineOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId, key, "1.0.0",
				Map.of("target", "a"), "machine request"), machine);
		assertEquals("pending", pending.status());
		assertNull(permitService.latest(pending.id()));

		CapabilityOperationService.OperationView approved = operationService.approve(pending.id(),
			new CapabilityOperationService.ApprovalRequest("single", null, "ok"), human);
		assertEquals("queued", approved.status());
		CapabilityPermitService.SignedPermit permit = permitService.latest(pending.id());
		assertNotNull(permit);
		assertEquals(deviceId, permit.deviceId());
		assertEquals(key, permit.capabilityKey());
		assertEquals(signingService.keyId(), permit.signingKeyId());
		assertTrue(permit.expiresAt().isAfter(now));
		assertTrue(signingService.verify(permit.payload().getBytes(StandardCharsets.UTF_8),
			permit.signature()));
		assertTrue(permit.payload().contains("operationId=" + pending.id()));
		assertTrue(permit.payload().contains("deviceId=" + deviceId));
		assertTrue(permit.payload().contains("paramsSha512=" + permit.paramsSha512()));

		CapabilityOperationService.OperationView direct = operationService.createHumanOperation(
			new CapabilityOperationService.OperationCreateRequest(deviceId, key, "1.0.0",
				Map.of("target", "b"), "direct"), human);
		CapabilityPermitService.SignedPermit directPermit = permitService.latest(direct.id());
		assertNotNull(directPermit);
		assertEquals(CanonicalJson.sha512Hex("{\"target\":\"b\"}"), directPermit.paramsSha512());
		assertTrue(!directPermit.paramsSha512().equals(permit.paramsSha512()));
		assertEquals("{\"extra\":1,\"target\":\"a\"}", CanonicalJson.canonicalize(
			new com.google.gson.Gson(), Map.of("target", "a", "extra", 1)));
	}

	private String suffix() {
		return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
	}
}
