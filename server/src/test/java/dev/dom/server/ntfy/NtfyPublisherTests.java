package dev.dom.server.ntfy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.dom.server.config.DomProperties;
import org.junit.jupiter.api.Test;

class NtfyPublisherTests {

	@Test
	void publishesPendingApprovalWithBearerTokenAndJsonBody() throws Exception {
		AtomicReference<String> authorization = new AtomicReference<>();
		AtomicReference<String> path = new AtomicReference<>();
		AtomicReference<String> body = new AtomicReference<>();
		CountDownLatch received = new CountDownLatch(1);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/ntfy/", exchange -> {
			authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
			path.set(exchange.getRequestURI().getPath());
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			byte[] response = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, response.length);
			try (OutputStream output = exchange.getResponseBody()) {
				output.write(response);
			}
			received.countDown();
		});
		server.start();
		try {
			DomProperties properties = new DomProperties();
			properties.setNtfyBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/ntfy");
			properties.setNtfyTopic("dom-approvals");
			properties.setNtfyPublishToken("test-publish-token");
			properties.setPublicUrl("https://dom.example/");
			NtfyPublisher publisher = new NtfyPublisher(properties, new Gson());

			publisher.publishPendingApproval(UUID.randomUUID(), "host-a", "service.status",
				"查看服务", "检查状态", "dsh");

			assertTrue(received.await(5, TimeUnit.SECONDS));
			assertEquals("/ntfy/", path.get());
			assertEquals("Bearer test-publish-token", authorization.get());
			JsonObject json = JsonParser.parseString(body.get()).getAsJsonObject();
			assertEquals("dom-approvals", json.get("topic").getAsString());
			assertEquals("DOM 待审批", json.get("title").getAsString());
			assertEquals(4, json.get("priority").getAsInt());
			assertTrue(json.get("message").getAsString().contains("host-a"));
			assertTrue(json.get("message").getAsString().contains("service.status"));
			assertTrue(json.get("message").getAsString().contains("检查状态"));
			assertEquals("https://dom.example/?tab=approval", json.get("click").getAsString());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void retriesOnceOnServerError() throws Exception {
		AtomicInteger attempts = new AtomicInteger();
		CountDownLatch secondAttempt = new CountDownLatch(1);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/ntfy/", exchange -> {
			int attempt = attempts.incrementAndGet();
			exchange.getRequestBody().readAllBytes();
			if (attempt == 1) {
				exchange.sendResponseHeaders(500, -1);
				exchange.close();
				return;
			}
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
			secondAttempt.countDown();
		});
		server.start();
		try {
			NtfyPublisher publisher = new NtfyPublisher(properties(server), new Gson());
			publisher.publishPendingApproval(UUID.randomUUID(), "host-a", "service.status",
				"查看服务", "重试测试", "dsh");
			assertTrue(secondAttempt.await(5, TimeUnit.SECONDS));
			assertEquals(2, attempts.get());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void doesNotRetryClientError() throws Exception {
		AtomicInteger attempts = new AtomicInteger();
		CountDownLatch handled = new CountDownLatch(1);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/ntfy/", exchange -> {
			attempts.incrementAndGet();
			exchange.getRequestBody().readAllBytes();
			exchange.sendResponseHeaders(403, -1);
			exchange.close();
			handled.countDown();
		});
		server.start();
		try {
			NtfyPublisher publisher = new NtfyPublisher(properties(server), new Gson());
			publisher.publishPendingApproval(UUID.randomUUID(), "host-a", "service.status",
				"查看服务", "客户端错误测试", "dsh");
			assertTrue(handled.await(5, TimeUnit.SECONDS));
			assertEquals(1, attempts.get());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void warmUpUsesHealthEndpointWithoutAuthorization() throws Exception {
		AtomicReference<String> path = new AtomicReference<>();
		AtomicReference<String> authorization = new AtomicReference<>();
		AtomicInteger attempts = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/ntfy/", exchange -> {
			attempts.incrementAndGet();
			path.set(exchange.getRequestURI().getPath());
			authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		server.start();
		try {
			NtfyPublisher publisher = new NtfyPublisher(properties(server), new Gson());
			publisher.warmUp();
			assertEquals(1, attempts.get());
			assertEquals("/ntfy/v1/health", path.get());
			assertNull(authorization.get());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void warmUpRetriesOnceOnServerError() throws Exception {
		AtomicInteger attempts = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/ntfy/", exchange -> {
			int attempt = attempts.incrementAndGet();
			exchange.sendResponseHeaders(attempt == 1 ? 500 : 200, -1);
			exchange.close();
		});
		server.start();
		try {
			NtfyPublisher publisher = new NtfyPublisher(properties(server), new Gson());
			publisher.warmUp();
			assertEquals(2, attempts.get());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void warmUpIsNotLimitedByPublishTimeout() throws Exception {
		AtomicInteger attempts = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/ntfy/", exchange -> {
			attempts.incrementAndGet();
			try {
				Thread.sleep(5_200);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
			}
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		server.start();
		try {
			NtfyPublisher publisher = new NtfyPublisher(properties(server), new Gson());
			publisher.warmUp();
			assertEquals(1, attempts.get());
		} finally {
			server.stop(0);
		}
	}

	private DomProperties properties(HttpServer server) {
		DomProperties properties = new DomProperties();
		properties.setNtfyBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/ntfy");
		properties.setNtfyTopic("dom-approvals");
		properties.setNtfyPublishToken("test-publish-token");
		return properties;
	}
}
