package dev.dom.server.common;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small, dependency-free version comparison for capability and agent releases. */
public final class Versions {

	private static final Pattern PART = Pattern.compile("\\d+|[A-Za-z]+");

	private Versions() {
	}

	public static int compare(String left, String right) {
		if (left == null && right == null) {
			return 0;
		}
		if (left == null) {
			return -1;
		}
		if (right == null) {
			return 1;
		}
		List<String> a = parts(left);
		List<String> b = parts(right);
		int size = Math.max(a.size(), b.size());
		for (int i = 0; i < size; i++) {
			String x = i < a.size() ? a.get(i) : "0";
			String y = i < b.size() ? b.get(i) : "0";
			int compared;
			if (isNumber(x) && isNumber(y)) {
				compared = new java.math.BigInteger(x).compareTo(new java.math.BigInteger(y));
			}
			else {
				compared = x.compareToIgnoreCase(y);
			}
			if (compared != 0) {
				return compared;
			}
		}
		return 0;
	}

	public static String nextPatch(String version) {
		if (version == null || version.isBlank()) {
			return "1.0.0";
		}
		String[] segments = version.split("\\.");
		for (int i = segments.length - 1; i >= 0; i--) {
			Matcher matcher = Pattern.compile("^(\\d+)(.*)$").matcher(segments[i]);
			if (matcher.matches()) {
				segments[i] = (Long.parseLong(matcher.group(1)) + 1) + matcher.group(2);
				return String.join(".", segments);
			}
		}
		return version + ".1";
	}

	private static List<String> parts(String version) {
		List<String> parts = new ArrayList<>();
		Matcher matcher = PART.matcher(version.trim());
		while (matcher.find()) {
			parts.add(matcher.group());
		}
		return parts;
	}

	private static boolean isNumber(String value) {
		return !value.isEmpty() && value.chars().allMatch(Character::isDigit);
	}
}
