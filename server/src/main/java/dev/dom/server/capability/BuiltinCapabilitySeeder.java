package dev.dom.server.capability;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * Publishes signed built-in capability packages from the server distribution.
 * Versioning is explicit: an existing key/version is never overwritten, and
 * a new version can be shipped as a new descriptor/resource.
 */
@Component
public class BuiltinCapabilitySeeder implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(BuiltinCapabilitySeeder.class);

	private final CapabilityService capabilityService;
	private final Gson gson;
	private final ResourceLoader resourceLoader;

	public BuiltinCapabilitySeeder(CapabilityService capabilityService, Gson gson,
			ResourceLoader resourceLoader) {
		this.capabilityService = capabilityService;
		this.gson = gson;
		this.resourceLoader = resourceLoader;
	}

	@Override
	public void run(ApplicationArguments args) {
		Resource catalog = resourceLoader.getResource("classpath:capabilities/catalog.json");
		if (!catalog.exists()) {
			return;
		}
		try (InputStream input = catalog.getInputStream();
			InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
			JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
			for (JsonElement element : root.getAsJsonArray("packages")) {
				try {
					seed(element.getAsString());
				}
				catch (Exception ex) {
					log.error("Cannot seed built-in capability {}: {}", element.getAsString(),
						ex.getMessage());
				}
			}
		}
		catch (Exception ex) {
			log.error("Cannot read built-in capability catalog: {}", ex.getMessage());
		}
	}

	private void seed(String descriptorPath) throws Exception {
		Resource descriptorResource = resourceLoader.getResource("classpath:" + descriptorPath);
		JsonObject descriptor;
		try (InputStreamReader reader = new InputStreamReader(descriptorResource.getInputStream(),
				StandardCharsets.UTF_8)) {
			descriptor = JsonParser.parseReader(reader).getAsJsonObject();
		}
		String key = descriptor.get("key").getAsString();
		String version = descriptor.get("version").getAsString();
		if (capabilityService.hasVersion(key, version)) {
			return;
		}
		Map<String, Object> manifest = gson.fromJson(descriptor.get("manifest"),
			new TypeToken<Map<String, Object>>() { }.getType());
		List<CapabilityService.PackageFileRequest> files = new ArrayList<>();
		for (JsonElement element : descriptor.getAsJsonArray("files")) {
			JsonObject file = element.getAsJsonObject();
			String resourcePath = file.get("resource").getAsString();
			Resource content = resourceLoader.getResource("classpath:" + resourcePath);
			byte[] bytes;
			try (InputStream input = content.getInputStream()) {
				bytes = input.readAllBytes();
			}
			files.add(new CapabilityService.PackageFileRequest(
				file.get("path").getAsString(),
				Base64.getEncoder().encodeToString(bytes),
				file.has("executable") && file.get("executable").getAsBoolean()));
		}
		capabilityService.publishVersion(new CapabilityService.CapabilityVersionRequest(
			key,
			descriptor.get("name").getAsString(),
			descriptor.has("summary") ? descriptor.get("summary").getAsString() : null,
			version,
			descriptor.has("source") ? descriptor.get("source").getAsString() : "builtin",
			descriptor.has("queryMode") ? descriptor.get("queryMode").getAsString() : "single",
			descriptor.has("mutatesState") && descriptor.get("mutatesState").getAsBoolean(),
			descriptor.has("requiresSudo") && descriptor.get("requiresSudo").getAsBoolean(),
			manifest,
			files), null);
		log.info("Published built-in capability {} {}", key, version);
	}
}
