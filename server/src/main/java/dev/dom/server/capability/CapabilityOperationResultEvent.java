package dev.dom.server.capability;

import java.util.UUID;

public record CapabilityOperationResultEvent(
	UUID operationId,
	UUID resourceId,
	boolean success,
	String error) {
}
