package com.scaleurl.dto.request;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record BulkDeleteRequest(
        @NotEmpty(message = "Select at least one link")
        @Size(max = 100, message = "At most 100 links can be deleted at once")
        List<UUID> ids) {
}
