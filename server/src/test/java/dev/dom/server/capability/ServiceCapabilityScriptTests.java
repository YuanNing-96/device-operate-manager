package dev.dom.server.capability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServiceCapabilityScriptTests {

	@TempDir
	Path temp;

	@Test
	void statusAndControlUseTheConfiguredSupervisor() throws Exception {
		Path config = configureSupervisor("""
			#!/bin/sh
			if [ "$1" = "-c" ]; then shift 2; fi
			if [ "$1" = "status" ]; then
			  printf 'dom-agent RUNNING pid 111, uptime 0:01:00\\nsshd RUNNING pid 222, uptime 0:02:00\\n'
			  exit 0
			fi
			if [ "$1" = "restart" ]; then
			  echo "sshd: stopped"
			  echo "sshd: started"
			  exit 0
			fi
			exit 1
			""");

		String status = run("service.status", "{\"all\":true}", config);
		assertTrue(status.contains("\"manager\": \"supervisor\""));
		assertTrue(status.contains("\"name\": \"dom-agent\""));
		assertTrue(status.contains("\"name\": \"sshd\""));

		String scoped = run("service.status", "{\"services\":[\"sshd\"]}", config);
		assertTrue(scoped.contains("\"name\": \"sshd\""));
		assertFalse(scoped.contains("\"name\": \"dom-agent\""));

		String control = run("service.control",
			"{\"service\":\"sshd\",\"action\":\"restart\"}", config);
		assertTrue(control.contains("\"action\": \"restart\""));
		assertTrue(control.contains("\"activeState\": \"active\""));
	}

	@Test
	void rejectsSupervisorTransportErrorsInsteadOfInventingServices() throws Exception {
		Path config = configureSupervisor("""
			#!/bin/sh
			if [ "$1" = "-c" ]; then shift 2; fi
			echo "unix:///run/supervisor.sock no such file"
			exit 3
			""");

		ProcessResult result = execute("service.status", "{\"all\":true}", config);
		assertEquals(2, result.exitCode());
		assertTrue(result.stderr().contains("unix:///run/supervisor.sock no such file"));
		assertTrue(result.stdout().isBlank());
	}

	@Test
	void statusIncludesListeningPortsForTheServiceProcess() throws Exception {
		Path config = configureSupervisor("""
			#!/bin/sh
			if [ "$1" = "-c" ]; then shift 2; fi
			if [ "$1" = "status" ]; then
			  printf 'dom-server RUNNING pid 4242, uptime 0:01:00\\n'
			  exit 0
			fi
			exit 1
			""");
		Path ss = Files.writeString(temp.resolve("ss"), """
			#!/bin/sh
			if [ "$1" = "-ltnp" ]; then
			  printf 'LISTEN 0 128 0.0.0.0:8080 0.0.0.0:* users:(("java",pid=4242,fd=3))\\n'
			  exit 0
			fi
			if [ "$1" = "-lunp" ]; then
			  exit 0
			fi
			exit 1
			""");
		assertTrue(ss.toFile().setExecutable(true));

		String json = run("service.status", "{\"all\":true}", config);
		assertTrue(json.contains("\"name\": \"dom-server\""));
		assertTrue(json.contains("\"port\": 8080"));
		assertTrue(json.contains("\"protocol\": \"tcp\""));
	}

	private Path configureSupervisor(String script) throws IOException {
		Path config = Files.writeString(temp.resolve("supervisord.conf"), "[supervisord]\n");
		Path supervisorctl = Files.writeString(temp.resolve("supervisorctl"), script);
		assertTrue(supervisorctl.toFile().setExecutable(true));
		return config;
	}

	private String run(String capability, String input, Path config) throws Exception {
		ProcessResult result = execute(capability, input, config);
		assertEquals(0, result.exitCode(), result.stderr());
		return result.stdout();
	}

	private ProcessResult execute(String capability, String input, Path config) throws Exception {
		Path script = Path.of(Objects.requireNonNull(
			getClass().getResource("/capabilities/" + capability + "/bin/run.sh")).toURI());
		String python = Files.isExecutable(Path.of("/usr/bin/python3")) ? "/usr/bin/python3" : "python3";
		ProcessBuilder builder = new ProcessBuilder(python, script.toString());
		builder.environment().put("DOM_SUPERVISOR_CONFIG", config.toString());
		builder.environment().put("PATH", temp.toString());
		Process process = builder.start();
		process.getOutputStream().write(input.getBytes(StandardCharsets.UTF_8));
		process.getOutputStream().close();
		String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
		return new ProcessResult(process.waitFor(), stdout, stderr);
	}

	private record ProcessResult(int exitCode, String stdout, String stderr) {
	}
}
